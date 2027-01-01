package com.apm888.launcher.v4;

import android.util.Log;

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
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Letra sincronizada via LRCLIB (https://lrclib.net).
 * Busca em /api/search por titulo+artista e usa o primeiro resultado
 * com syncedLyrics, parseando os carimbos [mm:ss.xx] de cada linha.
 */
public final class Lyrics {

    private static final String TAG = "APM888-Lyrics";
    private static final Pattern STAMP =
            Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]");

    public static final class Line {
        public final long timeMs;
        public final String text;

        public Line(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }
    }

    public interface Callback {
        /** Chamado numa thread de fundo; lista vazia se nao achou letra. */
        void onResult(List<Line> lines);
    }

    private Lyrics() { }

    public static void fetch(final String title, final String artist,
                             final Callback callback) {
        new Thread(new Runnable() {
            @Override public void run() {
                List<Line> lines = new ArrayList<>();
                try {
                    String url = "https://lrclib.net/api/search?track_name="
                            + URLEncoder.encode(title, "UTF-8")
                            + "&artist_name="
                            + URLEncoder.encode(artist == null ? "" : artist, "UTF-8");
                    HttpURLConnection conn =
                            (HttpURLConnection) new URL(url).openConnection();
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(8000);
                    conn.setRequestProperty("User-Agent",
                            "APM888-Launcher-v4 (Android 9 car box)");
                    if (conn.getResponseCode() == 200) {
                        StringBuilder sb = new StringBuilder();
                        BufferedReader br = new BufferedReader(
                                new InputStreamReader(conn.getInputStream(), "UTF-8"));
                        String l;
                        while ((l = br.readLine()) != null) sb.append(l);
                        br.close();
                        JSONArray arr = new JSONArray(sb.toString());
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null) continue;
                            String synced = o.optString("syncedLyrics", "");
                            if (synced != null && synced.trim().length() > 0
                                    && !"null".equals(synced)) {
                                lines = parse(synced);
                                if (!lines.isEmpty()) break;
                            }
                        }
                    }
                    conn.disconnect();
                } catch (Exception e) {
                    Log.w(TAG, "LRCLIB falhou: " + e.getMessage());
                }
                callback.onResult(lines);
            }
        }, "lrclib").start();
    }

    /** Parseia LRC: cada linha pode ter um ou mais carimbos [mm:ss.xx]. */
    public static List<Line> parse(String lrc) {
        List<Line> out = new ArrayList<>();
        if (lrc == null) return out;
        for (String raw : lrc.split("\\r?\\n")) {
            Matcher m = STAMP.matcher(raw);
            List<Long> stamps = new ArrayList<>();
            int lastEnd = 0;
            while (m.find()) {
                long min = Long.parseLong(m.group(1));
                long sec = Long.parseLong(m.group(2));
                long frac = 0;
                String f = m.group(3);
                if (f != null) {
                    // .x = decimos, .xx = centesimos, .xxx = milesimos
                    frac = Long.parseLong(f);
                    if (f.length() == 1) frac *= 100;
                    else if (f.length() == 2) frac *= 10;
                }
                stamps.add((min * 60 + sec) * 1000 + frac);
                lastEnd = m.end();
            }
            if (stamps.isEmpty()) continue;
            String text = raw.substring(lastEnd).trim();
            for (long t : stamps) out.add(new Line(t, text));
        }
        Collections.sort(out, new Comparator<Line>() {
            @Override public int compare(Line a, Line b) {
                return Long.compare(a.timeMs, b.timeMs);
            }
        });
        return out;
    }

    /** Indice da linha atual para a posicao dada, ou -1 antes da primeira. */
    public static int indexFor(List<Line> lines, long positionMs) {
        int idx = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).timeMs <= positionMs) idx = i;
            else break;
        }
        return idx;
    }
}
