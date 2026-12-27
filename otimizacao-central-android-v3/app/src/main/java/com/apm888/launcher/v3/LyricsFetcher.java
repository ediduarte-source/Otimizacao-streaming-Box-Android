package com.apm888.launcher.v3;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Buscador ultra-leve de letras sincronizadas (LRC) via API aberta LRCLIB.net.
 * - Casa exatamente por artista + faixa + album + duracao real (evita versoes Live/Remix fora de tempo!)
 * - Suporta tag [offset:+-ms], multiplos timestamps por linha e remove tags inline <mm:ss.xx>
 * - Cache LRU em memoria (30 faixas) para economizar 4G.
 */
public final class LyricsFetcher {

    public static final class LyricLine {
        public final long timeMs;
        public final String text;

        public LyricLine(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }
    }

    public static final class LyricsData {
        public final boolean synced;
        public final boolean instrumental;
        public final List<LyricLine> lines;

        public LyricsData(boolean synced, boolean instrumental, List<LyricLine> lines) {
            this.synced = synced;
            this.instrumental = instrumental;
            this.lines = lines;
        }

        public boolean isEmpty() {
            return !instrumental && (lines == null || lines.isEmpty());
        }

        public int findActiveIndex(long positionMs, long durationMs) {
            if (lines == null || lines.isEmpty()) return -1;
            if (synced) {
                // Pequeno adiantamento de +220ms compensa latencia visual e melhora leitura dirigindo
                long targetMs = Math.max(0L, positionMs + 220L);
                if (targetMs < lines.get(0).timeMs) {
                    return 0;
                }
                int lo = 0;
                int hi = lines.size() - 1;
                int best = 0;
                while (lo <= hi) {
                    int mid = (lo + hi) >>> 1;
                    if (lines.get(mid).timeMs <= targetMs) {
                        best = mid;
                        lo = mid + 1;
                    } else {
                        hi = mid - 1;
                    }
                }
                return best;
            }
            // Fallback proporcional para plainLyrics quando nao ha timestamps LRC
            if (durationMs > 0L && positionMs >= 0L) {
                float ratio = Math.min(1f, Math.max(0f, (float) positionMs / (float) durationMs));
                return Math.min(lines.size() - 1, (int) (ratio * lines.size()));
            }
            return 0;
        }
    }

    public interface Callback {
        void onLyricsLoaded(String cacheKey, LyricsData data);
    }

    private static final Pattern LRC_LINE = Pattern.compile("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern LRC_OFFSET = Pattern.compile("(?i)\\[offset:\\s*([+-]?\\d+)\\s*\\]");
    private static final Pattern INLINE_TIME = Pattern.compile("<\\d{1,2}:\\d{2}(?:[.:]\\d{1,3})?>");
    private static final Pattern CLEAN_TAGS = Pattern.compile(
            "(?i)\\s*[\\(\\[](official|video|audio|lyric|lyrics|hd|4k|remaster(ed)?|feat\\.|ft\\.|clipe|explicit|clean|deluxe|bonus)[^\\)\\]]*[\\)\\]]");

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final Map<String, LyricsData> CACHE = new LinkedHashMap<String, LyricsData>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, LyricsData> eldest) {
            return size() > 30;
        }
    };

    public static String makeKey(String artist, String title, long durationMs) {
        long durBucket = durationMs > 0L ? (Math.round(durationMs / 2000.0) * 2L) : 0L;
        return safe(artist).toLowerCase() + "|" + safe(title).toLowerCase() + "|" + durBucket;
    }

    public static void fetch(final String rawArtist, final String rawTitle,
                             final String rawAlbum, final long durationMs,
                             final Callback callback) {
        final String key = makeKey(rawArtist, rawTitle, durationMs);
        if (safe(rawTitle).isEmpty()
                || rawTitle.contains("Toque para")
                || rawTitle.contains("Sem faixa")) {
            deliver(callback, key, new LyricsData(false, false, Collections.<LyricLine>emptyList()));
            return;
        }

        synchronized (CACHE) {
            if (CACHE.containsKey(key)) {
                deliver(callback, key, CACHE.get(key));
                return;
            }
        }

        EXEC.execute(new Runnable() {
            @Override
            public void run() {
                String artist = cleanText(rawArtist);
                String title = cleanText(rawTitle);
                String album = cleanAlbum(rawAlbum);
                int durationSec = durationMs > 0L ? (int) Math.round(durationMs / 1000.0) : 0;
                LyricsData result = queryLrclib(artist, title, album, durationSec);
                synchronized (CACHE) {
                    CACHE.put(key, result);
                }
                deliver(callback, key, result);
            }
        });
    }

    private static void deliver(final Callback cb, final String key, final LyricsData data) {
        if (cb == null) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                cb.onLyricsLoaded(key, data);
            }
        });
    }

    private static LyricsData queryLrclib(String artist, String title, String album, int durationSec) {
        LyricsData fallbackSynced = null;
        double fallbackSyncedDiff = Double.MAX_VALUE;
        LyricsData plainFallback = null;

        try {
            // 1. Busca exata LRCLIB com duracao + album (maxima precisao de sincronia!)
            if (!artist.isEmpty() && !title.isEmpty()) {
                StringBuilder url = new StringBuilder("https://lrclib.net/api/get?artist_name=");
                url.append(URLEncoder.encode(artist, "UTF-8"));
                url.append("&track_name=").append(URLEncoder.encode(title, "UTF-8"));
                if (!album.isEmpty()) {
                    url.append("&album_name=").append(URLEncoder.encode(album, "UTF-8"));
                }
                if (durationSec > 10) {
                    url.append("&duration=").append(durationSec);
                }
                String body = httpGet(url.toString());
                if (body != null && body.startsWith("{")) {
                    JSONObject obj = new JSONObject(body);
                    LyricsData parsed = parseJsonObject(obj);
                    if (parsed != null && !parsed.isEmpty()) {
                        double candDur = obj.optDouble("duration", 0.0);
                        double diff = (durationSec > 10 && candDur > 10)
                                ? Math.abs(candDur - durationSec) : 0.0;
                        if (parsed.synced && diff <= 4.0) {
                            return parsed;
                        }
                        if (parsed.synced && diff < fallbackSyncedDiff) {
                            fallbackSynced = parsed;
                            fallbackSyncedDiff = diff;
                        } else if (plainFallback == null) {
                            plainFallback = parsed;
                        }
                    }
                }
            }

            // 2. Busca estruturada por track_name + artist_name (escolhe melhor duracao!)
            if (!title.isEmpty()) {
                StringBuilder searchUrl = new StringBuilder("https://lrclib.net/api/search?track_name=");
                searchUrl.append(URLEncoder.encode(title, "UTF-8"));
                if (!artist.isEmpty()) {
                    searchUrl.append("&artist_name=").append(URLEncoder.encode(artist, "UTF-8"));
                }
                String body = httpGet(searchUrl.toString());
                LyricsData best = pickBestFromSearch(body, durationSec, album);
                if (best != null && best.synced) {
                    return best;
                }
                if (best != null && plainFallback == null) {
                    plainFallback = best;
                }
            }

            // 3. Fallback livre (?q=...) para titulos variados (ex.: YouTube)
            String q = (artist + " " + title).trim();
            if (!q.isEmpty()) {
                String searchUrl = "https://lrclib.net/api/search?q=" + URLEncoder.encode(q, "UTF-8");
                String body = httpGet(searchUrl);
                LyricsData best = pickBestFromSearch(body, durationSec, album);
                if (best != null && best.synced) {
                    return best;
                }
                if (best != null && plainFallback == null) {
                    plainFallback = best;
                }
            }
        } catch (Throwable ignored) {
        }

        if (fallbackSynced != null && (durationSec <= 10 || fallbackSyncedDiff <= 10.0)) {
            return fallbackSynced;
        }
        if (plainFallback != null) {
            return plainFallback;
        }
        return new LyricsData(false, false, Collections.<LyricLine>emptyList());
    }

    /**
     * Escolhe o candidato sincronizado cuja duracao mais se aproxima da faixa real tocando.
     * Rejeita letras sincronizadas com diferenca > 10s (versoes ao vivo/remix fora de sincronia).
     */
    private static LyricsData pickBestFromSearch(String body, int targetDurationSec, String targetAlbum) {
        if (body == null || !body.startsWith("[")) return null;
        try {
            JSONArray arr = new JSONArray(body);
            LyricsData bestSynced = null;
            double bestScore = Double.MAX_VALUE;
            LyricsData bestPlain = null;
            String albumLower = targetAlbum != null ? targetAlbum.toLowerCase() : "";

            int limit = Math.min(arr.length(), 15);
            for (int i = 0; i < limit; i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) continue;
                LyricsData parsed = parseJsonObject(obj);
                if (parsed == null || parsed.isEmpty()) continue;

                double candDur = obj.optDouble("duration", 0.0);
                double diff = (targetDurationSec > 10 && candDur > 10)
                        ? Math.abs(candDur - targetDurationSec) : 5.0;

                if (parsed.synced) {
                    // Se sabemos a duracao real, evita escolher uma versao com >10s de diferenca
                    if (targetDurationSec > 10 && candDur > 10 && diff > 10.0) {
                        if (bestPlain == null) bestPlain = parsed;
                        continue;
                    }
                    double score = diff;
                    String candAlbum = safe(obj.optString("albumName", "")).toLowerCase();
                    if (!albumLower.isEmpty() && !candAlbum.isEmpty()
                            && (candAlbum.contains(albumLower) || albumLower.contains(candAlbum))) {
                        score -= 1.5; // Bonus por mesmo album
                    }
                    if (score < bestScore) {
                        bestScore = score;
                        bestSynced = parsed;
                    }
                } else if (bestPlain == null) {
                    bestPlain = parsed;
                }
            }
            if (bestSynced != null) return bestSynced;
            return bestPlain;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static LyricsData parseJsonObject(JSONObject obj) {
        if (obj.optBoolean("instrumental", false)) {
            return new LyricsData(false, true, Collections.<LyricLine>emptyList());
        }
        String synced = obj.optString("syncedLyrics", "");
        if (synced != null && synced.trim().length() > 0 && !"null".equals(synced)) {
            List<LyricLine> lrc = parseLrc(synced);
            if (!lrc.isEmpty()) {
                return new LyricsData(true, false, lrc);
            }
        }
        String plain = obj.optString("plainLyrics", "");
        if (plain != null && plain.trim().length() > 0 && !"null".equals(plain)) {
            List<LyricLine> list = new ArrayList<>();
            String[] split = plain.split("\\r?\\n");
            for (String s : split) {
                String trimmed = s.trim();
                if (!trimmed.isEmpty()) {
                    list.add(new LyricLine(0L, trimmed));
                }
            }
            if (!list.isEmpty()) {
                return new LyricsData(false, false, list);
            }
        }
        return null;
    }

    private static List<LyricLine> parseLrc(String lrcText) {
        List<LyricLine> out = new ArrayList<>();
        long globalOffsetMs = 0L;

        // Respeita a tag padrao [offset:+/-ms] quando presente no LRC
        Matcher offMatcher = LRC_OFFSET.matcher(lrcText);
        if (offMatcher.find()) {
            try {
                globalOffsetMs = Long.parseLong(offMatcher.group(1));
            } catch (Throwable ignored) {
            }
        }

        String[] rows = lrcText.split("\\r?\\n");
        for (String row : rows) {
            Matcher m = LRC_LINE.matcher(row);
            List<Long> stamps = new ArrayList<>();
            int lastEnd = 0;
            while (m.find()) {
                long min = Long.parseLong(m.group(1));
                long sec = Long.parseLong(m.group(2));
                String frac = m.group(3);
                long ms = 0L;
                if (frac != null) {
                    if (frac.length() == 1) ms = Long.parseLong(frac) * 100L;
                    else if (frac.length() == 2) ms = Long.parseLong(frac) * 10L;
                    else ms = Long.parseLong(frac.substring(0, 3));
                }
                long stamp = (min * 60L + sec) * 1000L + ms - globalOffsetMs;
                stamps.add(Math.max(0L, stamp));
                lastEnd = m.end();
            }
            if (!stamps.isEmpty()) {
                String lyric = INLINE_TIME.matcher(row.substring(lastEnd)).replaceAll("").trim();
                if (!lyric.isEmpty()) {
                    for (long t : stamps) {
                        out.add(new LyricLine(t, lyric));
                    }
                }
            }
        }
        Collections.sort(out, new Comparator<LyricLine>() {
            @Override
            public int compare(LyricLine a, LyricLine b) {
                return Long.compare(a.timeMs, b.timeMs);
            }
        });
        return out;
    }

    private static String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(urlStr);
            conn = (HttpURLConnection) u.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(5000);
            conn.setRequestProperty("User-Agent", "APM888-Launcher-v3/3.7.3");
            if (conn.getResponseCode() != 200) return null;
            BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
            br.close();
            return sb.toString();
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String cleanText(String s) {
        if (s == null) return "";
        String c = CLEAN_TAGS.matcher(s).replaceAll("");
        c = c.replace(" - Topic", "").replace("VEVO", "").trim();
        return c;
    }

    private static String cleanAlbum(String s) {
        if (s == null) return "";
        String t = s.trim();
        if (t.isEmpty() || t.contains("EQ") || t.contains("Toque em") || t.contains("Streaming")) {
            return "";
        }
        return CLEAN_TAGS.matcher(t).replaceAll("").trim();
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }
}
