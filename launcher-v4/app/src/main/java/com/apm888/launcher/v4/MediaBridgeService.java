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
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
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
    private static final Pattern LIMIT =
            Pattern.compile("(\\d{2,3})\\s*km\\s*/\\s*h", Pattern.CASE_INSENSITIVE);

    private MediaSessionManager sessionManager;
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
        try {
            sessionManager = (MediaSessionManager)
                    getSystemService(Context.MEDIA_SESSION_SERVICE);
            ComponentName cn = new ComponentName(this, MediaBridgeService.class);
            sessionManager.addOnActiveSessionsChangedListener(sessionsListener, cn);
            refreshSessions();
        } catch (Exception e) {
            Log.w(TAG, "sessoes de midia indisponiveis: " + e.getMessage());
        }
        // Radar ja ativo quando o servico sobe.
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active != null) {
                for (StatusBarNotification sbn : active) handleNotification(sbn);
            }
        } catch (Exception ignored) { }
    }

    @Override
    public void onListenerDisconnected() {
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
        if (sbn != null && isRadarPackage(sbn.getPackageName())) {
            State.clearRadar();
        }
    }

    private boolean isRadarPackage(String pkg) {
        return pkg != null && pkg.toLowerCase(Locale.US).contains("radarbot");
    }

    private void handleNotification(StatusBarNotification sbn) {
        if (sbn == null) return;
        Notification n = sbn.getNotification();
        if (n == null || n.extras == null) return;
        Bundle ex = n.extras;
        String title = charSeq(ex.getCharSequence(Notification.EXTRA_TITLE));
        String text = charSeq(ex.getCharSequence(Notification.EXTRA_TEXT));
        String big = charSeq(ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
        String body = big.length() > text.length() ? big : text;
        String all = (title + " " + body).trim();
        String lower = all.toLowerCase(Locale.US);

        boolean fromRadarApp = isRadarPackage(sbn.getPackageName());
        if (!fromRadarApp && !lower.contains("radar")) return;

        // Promocoes nao sao alerta: gold, assinatura, ofertas etc.
        if (lower.contains("gold") || lower.contains("assinatura")
                || lower.contains("premium") || lower.contains("promo")
                || lower.contains("oferta") || lower.contains("desconto")
                || lower.contains("upgrade") || lower.contains("experimente")) {
            return;
        }

        int limit = extractLimit(all);
        boolean alert = limit > 0
                || lower.contains("alerta") || lower.contains("alert")
                || lower.contains("aproxim") || lower.contains("distância")
                || lower.contains("distancia")
                || lower.matches(".*\\b\\d+\\s*m\\b.*");

        State.radarAlert = alert;
        State.radarLimitKmh = limit;
        State.radarDetail = cleanBrand(all);
        State.radarAtElapsed = SystemClock.elapsedRealtime();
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

    /** Remove a marca do texto exibido: "Radarbot" vira "Radar". */
    static String cleanBrand(String text) {
        if (text == null) return "";
        return text.replaceAll("(?i)radarbot", "Radar").trim();
    }

    private static String charSeq(CharSequence cs) {
        return cs == null ? "" : cs.toString().trim();
    }
}
