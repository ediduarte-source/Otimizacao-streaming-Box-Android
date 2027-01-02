package com.apm888.launcher.v4;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.widget.RemoteViews;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ponte entre o sistema e o State compartilhado:
 *  - sessoes de midia ativas (titulo/artista/progresso/controles);
 *  - notificacoes de radar, com a marca removida do texto exibido
 *    ("radarbot" vira "Radar") e promocoes ignoradas.
 * Requer o acesso a notificacoes liberado pelo usuario nas configuracoes.
 */
public class MediaBridgeService extends NotificationListenerService {

    private static final String TAG = "APM888-Bridge";
    private static final String PKG_WAZE = "com.waze";
    private static final String PKG_MAPS = "com.google.android.apps.maps";
    private static final Pattern LIMIT =
            Pattern.compile("(\\d{2,3})\\s*km\\s*/\\s*h", Pattern.CASE_INSENSITIVE);
    /** Limite da via so com contexto explicito, pra nao confundir com
     *  velocidade atual, distancia ou ETA anunciados na notificacao. */
    private static final Pattern ROAD_LIMIT = Pattern.compile(
            "(?i)(?:limite(?:\\s+de\\s+velocidade)?|velocidade\\s+m[aá]xima|"
            + "speed\\s+limit|max(?:imum)?\\s+speed)\\D{0,16}(\\d{2,3})"
            + "(?:\\s*km\\s*/\\s*h)?"
            + "|(\\d{2,3})\\s*km\\s*/\\s*h\\D{0,16}"
            + "(?:limite|m[aá]xima|speed\\s+limit)");

    private MediaSessionManager sessionManager;
    /**
     * v4.2.2: polling leve das notificacoes ativas. Waze/Maps/RadarBot
     * em segundo plano atualizam a notificacao (Maps: manobra/distancia;
     * RadarBot: alerta/limite) sem gerar evento de tela; reler a cada
     * poucos segundos mantem o card fresco sem trazer o app pra frente.
     * Dedupe por postTime: notificacao identica e antiga NAO renova o
     * timestamp, entao o TTL curto do State expira dado velho.
     */
    private final Handler pollHandler = new Handler(Looper.getMainLooper());
    private final java.util.Map<String, Long> lastPostTime =
            new java.util.HashMap<>();
    private final Runnable pollNotifications = new Runnable() {
        @Override public void run() {
            try {
                StatusBarNotification[] active = getActiveNotifications();
                if (active != null) {
                    for (StatusBarNotification sbn : active) {
                        handleNotification(sbn);
                    }
                }
            } catch (Exception ignored) { }
            pollHandler.postDelayed(this, 4000L);
        }
    };
    /** URI de capa ja buscada/buscando, para nao repetir download. */
    private volatile String artworkUriFetched = "";
    private MediaController current;
    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata metadata) {
            updateFromController(current);
        }
        @Override public void onPlaybackStateChanged(PlaybackState state) {
            updateFromController(current);
        }
        @Override public void onSessionDestroyed() {
            refreshSessions();
        }
    };
    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override public void onActiveSessionsChanged(
                        List<MediaController> controllers) {
                    pickController(controllers);
                }
            };

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        State.init(this);
        try {
            sessionManager = (MediaSessionManager)
                    getSystemService(Context.MEDIA_SESSION_SERVICE);
            ComponentName cn = new ComponentName(this, MediaBridgeService.class);
            sessionManager.addOnActiveSessionsChangedListener(sessionsListener, cn);
            refreshSessions();
        } catch (Exception e) {
            Log.w(TAG, "sessoes de midia indisponiveis: " + e.getMessage());
        }
        // Radar ja ativo quando o servico sobe + polling em segundo plano.
        pollHandler.removeCallbacks(pollNotifications);
        pollHandler.post(pollNotifications);
    }

    @Override
    public void onListenerDisconnected() {
        pollHandler.removeCallbacks(pollNotifications);
        try {
            if (sessionManager != null) {
                sessionManager.removeOnActiveSessionsChangedListener(sessionsListener);
            }
        } catch (Exception ignored) { }
        super.onListenerDisconnected();
    }

    private void refreshSessions() {
        try {
            ComponentName cn = new ComponentName(this, MediaBridgeService.class);
            pickController(sessionManager.getActiveSessions(cn));
        } catch (Exception e) {
            Log.w(TAG, "getActiveSessions: " + e.getMessage());
        }
    }

    /** Prefere a sessao tocando; senao a primeira com metadados. */
    private void pickController(List<MediaController> controllers) {
        MediaController chosen = null;
        if (controllers != null) {
            for (MediaController c : controllers) {
                PlaybackState ps = c.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) {
                    chosen = c;
                    break;
                }
            }
            if (chosen == null) {
                for (MediaController c : controllers) {
                    if (c.getMetadata() != null) { chosen = c; break; }
                }
            }
            if (chosen == null && !controllers.isEmpty()) chosen = controllers.get(0);
        }
        if (chosen != current) {
            if (current != null) {
                try { current.unregisterCallback(callback); } catch (Exception ignored) { }
            }
            current = chosen;
            if (current != null) {
                try { current.registerCallback(callback); } catch (Exception ignored) { }
            }
        }
        State.controller = current;
        updateFromController(current);
    }

    private void updateFromController(MediaController c) {
        if (c == null) {
            State.title = "";
            State.artist = "";
            State.album = "";
            State.mediaPackage = "";
            State.artwork = null;
            State.playing = false;
            State.durationMs = 0;
            State.positionMs = 0;
            return;
        }
        try {
            State.mediaPackage = c.getPackageName();
            MediaMetadata md = c.getMetadata();
            if (md != null) {
                String t = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                if (t == null) t = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
                State.title = t == null ? "" : t;
                String a = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
                if (a == null) a = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
                State.artist = a == null ? "" : a;
                String al = md.getString(MediaMetadata.METADATA_KEY_ALBUM);
                State.album = al == null ? "" : al;
                State.durationMs = Math.max(0,
                        md.getLong(MediaMetadata.METADATA_KEY_DURATION));
                updateArtwork(md);
            }
            PlaybackState ps = c.getPlaybackState();
            if (ps != null) {
                State.playing = ps.getState() == PlaybackState.STATE_PLAYING;
                State.positionMs = Math.max(0, ps.getPosition());
                State.positionAtElapsed = SystemClock.elapsedRealtime();
            }
            // Retrato pra retomada ao iniciar (app/faixa/posicao).
            ResumeMedia.record(this);
        } catch (Exception e) {
            Log.w(TAG, "updateFromController: " + e.getMessage());
        }
    }

    /**
     * Capa do album: bitmap dos metadados (ALBUM_ART / ART / DISPLAY_ICON);
     * se so houver URI http(s), baixa uma vez por URI em thread separada.
     * Sem capa, State.artwork fica null e a UI usa o icone do app fonte.
     */
    private void updateArtwork(MediaMetadata md) {
        Bitmap bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (bmp == null) bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (bmp == null) bmp = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        if (bmp != null) {
            State.artwork = bmp;
            artworkUriFetched = "";
            return;
        }
        String uri = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI);
        if (uri == null) uri = md.getString(MediaMetadata.METADATA_KEY_ART_URI);
        if (uri == null) uri = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
        if (uri == null || !(uri.startsWith("http://") || uri.startsWith("https://"))) {
            State.artwork = null;
            artworkUriFetched = "";
            return;
        }
        if (uri.equals(artworkUriFetched)) return; // ja tem ou ja esta buscando
        artworkUriFetched = uri;
        State.artwork = null;
        final String fetchUri = uri;
        new Thread(new Runnable() {
            @Override public void run() {
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) new URL(fetchUri).openConnection();
                    conn.setConnectTimeout(5000);
                    conn.setReadTimeout(5000);
                    InputStream in = conn.getInputStream();
                    Bitmap downloaded = BitmapFactory.decodeStream(in);
                    in.close();
                    if (downloaded != null && fetchUri.equals(artworkUriFetched)) {
                        State.artwork = downloaded;
                    }
                } catch (Exception e) {
                    Log.w(TAG, "capa do album: " + e.getMessage());
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        }).start();
    }

    // ---------------- Radar via notificacao ----------------

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        handleNotification(sbn);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn == null) return;
        lastPostTime.remove(sbn.getKey());
        if (isRadarPackage(sbn.getPackageName())) {
            State.clearRadarIfOrigin("radarbot");
        }
        if (isNavPackage(sbn.getPackageName())
                && sbn.getPackageName().equals(State.navPackage)) {
            State.clearNav();
        }
    }

    private boolean isNavPackage(String pkg) {
        return PKG_WAZE.equals(pkg) || PKG_MAPS.equals(pkg);
    }

    private boolean isRadarPackage(String pkg) {
        return pkg != null && pkg.toLowerCase(Locale.US).contains("radarbot");
    }

    private void handleNotification(StatusBarNotification sbn) {
        if (sbn == null) return;
        String pkg0 = sbn.getPackageName();
        if (!isNavPackage(pkg0) && !isRadarPackage(pkg0)) return;
        long post = sbn.getPostTime();
        // Chave inclui a fonte escolhida: trocar Waze/RadarBot reprocessa.
        String dedupeKey = sbn.getKey() + "|" + State.radarSource + "|" + State.limitSource;
        Long seen = lastPostTime.get(dedupeKey);
        if (seen != null && post <= seen) return; // nada novo: nao renova TTL
        lastPostTime.put(dedupeKey, post);
        Notification n = sbn.getNotification();
        if (n == null || n.extras == null) return;
        if (isNavPackage(sbn.getPackageName())) {
            handleNavNotification(sbn, n);
            return;
        }
        Bundle ex = n.extras;
        String title = charSeq(ex.getCharSequence(Notification.EXTRA_TITLE));
        String text = charSeq(ex.getCharSequence(Notification.EXTRA_TEXT));
        String big = charSeq(ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
        String body = big.length() > text.length() ? big : text;
        String all = (title + " " + body).trim();
        String lower = all.toLowerCase(Locale.US);

        boolean fromRadarApp = isRadarPackage(sbn.getPackageName());
        if (!fromRadarApp && !lower.contains("radar")) return;
        // Fonte escolhida = Waze: notificacao do RadarBot nao alimenta o card.
        if (!"radarbot".equals(State.radarSource) && !"radarbot".equals(State.limitSource)) return;

        // Promocoes nao sao alerta: gold, assinatura, ofertas etc.
        if (lower.contains("gold") || lower.contains("assinatura")
                || lower.contains("premium") || lower.contains("promo")
                || lower.contains("oferta") || lower.contains("desconto")
                || lower.contains("upgrade") || lower.contains("experimente")) {
            return;
        }

        int limit = extractLimit(all);
        boolean alert = lower.contains("alerta") || lower.contains("alert")
                || lower.contains("aproxim") || lower.contains("distância")
                || lower.contains("distancia")
                || lower.contains("radar fixo") || lower.contains("radar móvel")
                || lower.contains("radar movel")
                || lower.matches(".*\\b\\d+\\s*m\\b.*");
        // Limite anunciado sem alerta = limite da via, nao alerta de radar.
        int roadLimit = extractRoadLimit(all);
        if (roadLimit == 0 && limit > 0 && !alert) roadLimit = limit;
        if (roadLimit > 0) State.pushRoadLimit(roadLimit, "radarbot");
        if (alert && limit > 0) State.pushRoadLimit(limit, "radarbot");
        if (alert) State.pushRadarAlert("radarbot", cleanBrand(all), limit);
        else State.clearRadarIfOrigin("radarbot");
        // Sem alerta, status do app nao vira detalhe (nem marca duplicada):
        // mostra so o limite da via, quando anunciado.
        if (!alert && roadLimit > 0 && "radarbot".equals(State.radarSource))
            State.radarDetail = "Limite da via: " + roadLimit + " km/h";
    }

    // ---------------- Navegacao via notificacao (Waze/Maps) ----------------

    /**
     * Le a notificacao de navegacao como a v3 lia: extras + textos das
     * RemoteViews customizadas. Rota ativa vira manobra/via + ETA/distancia
     * no State; app aberto sem rota marca navActive=false (UI mostra via
     * atual por GPS e "sem rota", nunca so o logo).
     */
    private void handleNavNotification(StatusBarNotification sbn, Notification n) {
        String pkg = sbn.getPackageName();
        String appName = PKG_WAZE.equals(pkg) ? "Waze" : "Google Maps";
        Bundle ex = n.extras;
        String title = charSeq(ex.getCharSequence(Notification.EXTRA_TITLE));
        String titleBig = charSeq(ex.getCharSequence(Notification.EXTRA_TITLE_BIG));
        String text = charSeq(ex.getCharSequence(Notification.EXTRA_TEXT));
        String big = charSeq(ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
        String sub = charSeq(ex.getCharSequence(Notification.EXTRA_SUB_TEXT));
        String info = charSeq(ex.getCharSequence(Notification.EXTRA_INFO_TEXT));
        String summary = charSeq(ex.getCharSequence(Notification.EXTRA_SUMMARY_TEXT));
        String lines = "";
        CharSequence[] arr = ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        if (arr != null) {
            StringBuilder sb = new StringBuilder();
            for (CharSequence c : arr) {
                String v = charSeq(c);
                if (v.length() > 0) {
                    if (sb.length() > 0) sb.append(" \u2022 ");
                    sb.append(v);
                }
            }
            lines = sb.toString();
        }
        List<String> rv = extractRemoteViewsTexts(n);
        String rvPrimary = rv.size() >= 1 ? rv.get(0) : "";
        String rvSecondary = "";
        if (rv.size() >= 2) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < Math.min(rv.size(), 4); i++) {
                if (sb.length() > 0) sb.append(" \u2022 ");
                sb.append(rv.get(i));
            }
            rvSecondary = sb.toString();
        }

        boolean genericTitle = title.equalsIgnoreCase("Waze")
                || title.equalsIgnoreCase("Maps")
                || title.equalsIgnoreCase("Google Maps");
        String lowText = text.toLowerCase(Locale.US);
        boolean idle = lowText.contains("toque para abrir")
                || lowText.contains("tap to open")
                || lowText.contains("is running")
                || lowText.contains("em execu");

        String primary, secondary;
        boolean active;
        if (rvPrimary.length() > 0 && (genericTitle || title.isEmpty() || idle)
                && !isIdleNavText(rvPrimary)) {
            primary = rvPrimary;
            secondary = firstNonEmpty(rvSecondary, sub, info, big, lines);
            active = true;
        } else if (!genericTitle && !idle
                && (title.length() > 0 || titleBig.length() > 0 || big.length() > 0)) {
            primary = firstNonEmpty(titleBig, title, big, text);
            secondary = joinNonEmpty(text.equals(primary) ? "" : text,
                    sub, info, summary, lines,
                    big.equals(primary) ? "" : big, rvSecondary);
            active = true;
        } else {
            // App aberto sem rota: nao inventa manobra.
            primary = "";
            secondary = "";
            active = false;
        }

        // Notificacao idle do Waze ("Ativo. Toque para abrir") nao apaga a
        // manobra capturada da tela via acessibilidade enquanto ela estiver
        // fresca (TTL curto de 2 min).
        if (!active && State.isExternalNavFresh()
                && pkg.equals(State.navPackage)) {
            return;
        }

        String allNav = title + " " + titleBig + " " + text + " " + big
                + " " + sub + " " + info + " " + summary + " " + lines
                + " " + rvPrimary + " " + rvSecondary;
        int roadLimit = extractRoadLimit(allNav);
        if (roadLimit > 0) State.pushRoadLimit(roadLimit, PKG_WAZE.equals(pkg) ? "waze" : "maps");
        // Fonte = Waze: alerta de radar/policia da notificacao de navegacao.
        if ((PKG_WAZE.equals(pkg)?"waze":"maps").equals(State.radarSource)) {
            String lowNav = allNav.toLowerCase(Locale.US);
            boolean radarAlert = lowNav.contains("radar")
                    || lowNav.contains("polícia") || lowNav.contains("policia")
                    || lowNav.contains("police") || lowNav.contains("câmera")
                    || lowNav.contains("camera");
            if (radarAlert) {
                int lim = extractLimit(allNav);
                State.pushRadarAlert(PKG_WAZE.equals(pkg)?"waze":"maps", cleanBrand(allNav.trim()), lim);
                if (lim > 0) State.pushRoadLimit(lim, PKG_WAZE.equals(pkg)?"waze":"maps");
            }
        }
        // Sem limite na notificacao nao apaga o ultimo valido (TTL 3 min).
        State.navActive = active;
        State.navApp = appName;
        State.navPackage = pkg;
        State.navPrimary = primary;
        State.navSecondary = secondary;
        State.navDistance = null;
        State.navEta = null;
        State.navFromAccessibility = false;
        State.externalNavAtElapsed = 0;
        State.navArrow = active ? arrowFor(primary) : "";
        State.navAtElapsed = SystemClock.elapsedRealtime();
    }

    private boolean isIdleNavText(String s) {
        String low = s.toLowerCase(Locale.US);
        return low.contains("toque para abrir") || low.contains("tap to open")
                || low.equals("waze") || low.equals("google maps");
    }

    /** Seta da manobra a partir das palavras anunciadas (pt/en). */
    static String arrowFor(String text) {
        String low = text == null ? "" : text.toLowerCase(Locale.US);
        if (low.contains("retorno") || low.contains("u-turn")
                || low.contains("u turn")) return "\u21a9";
        if (low.contains("rotat") || low.contains("roundabout")) return "\u27f3";
        boolean left = low.contains("esquerda") || low.contains("left");
        boolean right = low.contains("direita") || low.contains("right");
        if (left) return "\u2190";
        if (right) return "\u2192";
        if (low.contains("saia") || low.contains("saída") || low.contains("saida")
                || low.contains("exit")) return "\u2934";
        if (low.contains("chegou") || low.contains("destino")
                || low.contains("arriv")) return "\u2691";
        return "\u2191";
    }

    private static String firstNonEmpty(String... vals) {
        for (String v : vals) if (v != null && v.trim().length() > 0) return v.trim();
        return "";
    }

    private static String joinNonEmpty(String... vals) {
        StringBuilder sb = new StringBuilder();
        for (String v : vals) {
            if (v != null && v.trim().length() > 0
                    && sb.indexOf(v.trim()) < 0) {
                if (sb.length() > 0) sb.append(" \u2022 ");
                sb.append(v.trim());
            }
        }
        return sb.toString();
    }

    /**
     * Textos das RemoteViews customizadas (Maps/Waze) via reflection em
     * mActions, como na v3: sem inflar view, sem InflateException.
     */
    private List<String> extractRemoteViewsTexts(Notification n) {
        List<String> out = new ArrayList<>();
        RemoteViews[] views = {n.bigContentView, n.contentView, n.headsUpContentView};
        for (RemoteViews rv : views) {
            if (rv == null) continue;
            extractActionsByReflection(rv, out);
            if (!out.isEmpty()) break;
        }
        return out;
    }

    private void extractActionsByReflection(RemoteViews rv, List<String> out) {
        try {
            Field fActions = RemoteViews.class.getDeclaredField("mActions");
            fActions.setAccessible(true);
            Object raw = fActions.get(rv);
            if (!(raw instanceof List)) return;
            for (Object action : (List<?>) raw) {
                if (action == null) continue;
                Class<?> cls = action.getClass();
                Field fMethod = findField(cls, "methodName");
                Field fValue = findField(cls, "value");
                if (fMethod != null && fValue != null) {
                    fMethod.setAccessible(true);
                    fValue.setAccessible(true);
                    if ("setText".equals(fMethod.get(action))
                            && fValue.get(action) instanceof CharSequence) {
                        addCleanNavText(out, fValue.get(action).toString());
                    }
                } else {
                    Field fNested = findField(cls, "nestedViews");
                    if (fNested != null) {
                        fNested.setAccessible(true);
                        Object nested = fNested.get(action);
                        if (nested instanceof RemoteViews) {
                            extractActionsByReflection((RemoteViews) nested, out);
                        }
                    }
                }
            }
        } catch (Exception ignored) { }
    }

    private static Field findField(Class<?> cls, String name) {
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            try { return cur.getDeclaredField(name); }
            catch (NoSuchFieldException ignored) { cur = cur.getSuperclass(); }
        }
        return null;
    }

    private static void addCleanNavText(List<String> out, String raw) {
        if (raw == null || out.size() >= 10) return;
        String s = raw.trim().replace('\n', ' ');
        if (s.length() == 0) return;
        String low = s.toLowerCase(Locale.US);
        if (low.equals("desligar") || low.equals("sair da navegação")
                || low.equals("sair da navegacao") || low.equals("exit navigation")
                || low.equals("parar") || low.equals("stop")
                || low.equals("fechar") || low.equals("cancelar")) return;
        for (String item : out) if (item.equalsIgnoreCase(s)) return;
        out.add(s);
    }

    /** Limite so vale se anunciado em km/h, entre 20 e 120, multiplo de 10. */
    static int extractLimit(String text) {
        Matcher m = LIMIT.matcher(text);
        while (m.find()) {
            int v = Integer.parseInt(m.group(1));
            if (v >= 20 && v <= 120 && v % 10 == 0) return v;
        }
        return 0;
    }

    /** Limite da via com contexto explicito (20-120, multiplo de 10). */
    static int extractRoadLimit(String text) {
        if (text == null) return 0;
        Matcher m = ROAD_LIMIT.matcher(text);
        while (m.find()) {
            String g = m.group(1) != null ? m.group(1) : m.group(2);
            if (g == null) continue;
            int v = Integer.parseInt(g);
            if (v >= 20 && v <= 120 && v % 10 == 0) return v;
        }
        return 0;
    }

    /** Remove a marca do texto exibido: "Radarbot" vira "Radar". */
    static String cleanBrand(String text) {
        if (text == null) return "";
        return text.replaceAll("(?i)radarbot", "Radar").trim();
    }

    private static String charSeq(CharSequence cs) {
        return cs == null ? "" : cs.toString().trim();
    }
}
