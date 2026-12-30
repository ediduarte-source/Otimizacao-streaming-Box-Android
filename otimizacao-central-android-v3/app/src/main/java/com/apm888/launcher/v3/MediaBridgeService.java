package com.apm888.launcher.v3;

import android.app.ActivityManager;
import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ponte leve em tempo real para:
 * 1) Midia (Apple Music / Spotify / YouTube) com capa real + progresso interpolado exato
 * 2) Trajeto ao vivo do Waze e Google Maps (extras + RemoteViews via reflection + acessibilidade Waze)
 * 3) Alertas e status ao vivo do RadarBot (notificacoes + RemoteViews + overlay flutuante)
 */
public class MediaBridgeService extends NotificationListenerService {

    private static final String PKG_WAZE = "com.waze";
    private static final String PKG_MAPS = "com.google.android.apps.maps";
    private static final String PKG_RADAR_FREE = "com.vialsoft.radarbot_free";
    private static final String PKG_RADAR_PRO = "com.vialsoft.radarbot";
    private static final String PKG_APPLE_MUSIC = "com.apple.android.music";
    private static final String PKG_AMAZON_MUSIC = "com.amazon.mp3";
    private static final String PKG_YT_MUSIC = "com.google.android.apps.youtube.music";
    private static final String PKG_SPOTIFY = "com.spotify.music";
    private static final String PKG_YOUTUBE = "com.google.android.youtube";

    private static final String PREFS = "apm888_v3_prefs";
    private static final String KEY_LAST_PKG = "last_media_pkg";
    private static final String KEY_LAST_LABEL = "last_media_label";
    private static final String KEY_LAST_TITLE = "last_media_title";
    private static final String KEY_LAST_ARTIST = "last_media_artist";
    private static final String KEY_LAST_ALBUM = "last_media_album";
    private static final String KEY_LAST_DURATION = "last_media_duration";

    public static final class MediaSnapshot {
        public final String packageName;
        public final String appLabel;
        public final String title;
        public final String artist;
        public final String album;
        public final Bitmap artwork;
        public final boolean playing;
        public final long basePositionMs;
        public final long lastUpdateElapsedMs;
        public final float playbackSpeed;
        public final long durationMs;
        public final boolean connected;

        public MediaSnapshot(String packageName, String appLabel, String title, String artist,
                             String album, Bitmap artwork, boolean playing, long basePositionMs,
                             long lastUpdateElapsedMs, float playbackSpeed, long durationMs,
                             boolean connected) {
            this.packageName = packageName;
            this.appLabel = appLabel;
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.artwork = artwork;
            this.playing = playing;
            this.basePositionMs = basePositionMs;
            this.lastUpdateElapsedMs = lastUpdateElapsedMs;
            this.playbackSpeed = playbackSpeed;
            this.durationMs = durationMs;
            this.connected = connected;
        }

        public long computeLivePositionMs() {
            long pos = Math.max(0L, basePositionMs);
            if (playing && lastUpdateElapsedMs > 0L) {
                long delta = Math.max(0L, SystemClock.elapsedRealtime() - lastUpdateElapsedMs);
                float spd = playbackSpeed > 0f ? playbackSpeed : 1.0f;
                pos += (long) (delta * spd);
            }
            if (durationMs > 0L && pos > durationMs) {
                pos = durationMs;
            }
            return pos;
        }
    }

    public static final class NavSnapshot {
        public final boolean active;
        public final String sourceApp;
        public final String packageName;
        public final String primaryText;
        public final String secondaryText;

        public NavSnapshot(boolean active, String sourceApp, String packageName,
                           String primaryText, String secondaryText) {
            this.active = active;
            this.sourceApp = sourceApp;
            this.packageName = packageName;
            this.primaryText = primaryText;
            this.secondaryText = secondaryText;
        }
    }

    public static final class RadarSnapshot {
        public final boolean serviceRunning;
        public final boolean alertActive;
        public final String title;
        public final String detail;
        /** Limite de velocidade do radar em km/h, extraido do texto do alerta; 0 = nao informado. */
        public final int speedLimitKmh;

        public RadarSnapshot(boolean serviceRunning, boolean alertActive, String title, String detail) {
            this.serviceRunning = serviceRunning;
            this.alertActive = alertActive;
            this.title = cleanRadarBrand(title);
            this.detail = cleanRadarBrand(detail);
            this.speedLimitKmh = alertActive ? parseSpeedLimitKmh(this.title + " " + this.detail) : 0;
        }
    }

    /** O card fala do radar, nao da marca: remove "RadarBot" dos textos exibidos. */
    static String cleanRadarBrand(String text) {
        if (text == null) return "";
        String t = text.trim();
        if (t.equalsIgnoreCase("RadarBot") || t.equalsIgnoreCase("RadarBot ativo")
                || t.equalsIgnoreCase("RadarBot em espera")) {
            return "Monitorando radares";
        }
        return t.replaceAll("(?i)radarbot\\s*[•·\\-:]\\s*", "")
                .replaceAll("(?i)\\s*[•·\\-:]\\s*radarbot", "")
                .trim();
    }

    private static final Pattern SPEED_LIMIT_PATTERN =
            Pattern.compile("(?i)(?:limite(?:\\s+de\\s+velocidade)?\\s*(?:de|:)?\\s*)?(\\d{2,3})\\s*km/h");

    /**
     * Extrai o limite do radar do texto do alerta (notificacao/overlay), ex.:
     * "Radar fixo 60 km/h a 300 m", "Limite de 80 km/h". So aceita limites
     * plausiveis de via (20-120, multiplos de 10); sem numero no texto, 0.
     */
    static int parseSpeedLimitKmh(String text) {
        if (text == null) return 0;
        Matcher m = SPEED_LIMIT_PATTERN.matcher(text);
        while (m.find()) {
            try {
                int v = Integer.parseInt(m.group(1));
                if (v >= 20 && v <= 120 && v % 10 == 0) return v;
            } catch (Throwable ignored) {
            }
        }
        return 0;
    }

    public interface Listener {
        void onMediaUpdated(MediaSnapshot snapshot);
        void onNavUpdated(NavSnapshot snapshot);
        void onRadarUpdated(RadarSnapshot snapshot);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile MediaBridgeService sInstance;
    private static volatile Listener sListener;
    private static volatile MediaSnapshot sLastMedia = emptyMedia(false);
    private static volatile NavSnapshot sLastNav = emptyNav();
    private static volatile RadarSnapshot sLastRadar = emptyRadar();

    // Rota recente capturada diretamente da tela do Waze/Maps via Acessibilidade (quando app nao posta notif de curva)
    private static volatile NavSnapshot sExternalNav = null;
    private static volatile long sExternalNavTimeMs = 0L;
    private static final long EXTERNAL_NAV_TTL_MS = 10L * 60L * 1000L; // 10 min enquanto Waze estiver rodando

    // Alerta/status recente capturado diretamente da janela/overlay do RadarBot
    private static volatile RadarSnapshot sExternalRadar = null;
    private static volatile long sExternalRadarTimeMs = 0L;
    private static final long EXTERNAL_RADAR_ALERT_TTL_MS = 20000L;
    private static final long EXTERNAL_RADAR_IDLE_TTL_MS = 10L * 60L * 1000L;

    private final Map<String, Bitmap> mNotifArtworkCache = new HashMap<>();

    // ---- Arbitragem de audio: so UM app tocando por vez ----
    // Callbacks em TODAS as sessoes (nao so na ativa) para detectar a transicao
    // para PLAYING de outro pacote e pausar as demais via TransportControls.
    private final Map<MediaSession.Token, MediaController.Callback> mSessionCallbacks = new HashMap<>();
    private final Map<String, Boolean> mWasPlayingByPkg = new HashMap<>();
    private final Map<String, Long> mLastPauseSentMs = new HashMap<>();
    private boolean mArbitrating = false;

    // ---- Smart Resume: single-flight + cooldown (um play por retomada) ----
    private static volatile long sResumeStartedMs = 0L;
    private static volatile String sResumePkg = null;
    private static volatile long sLastPlayCommandMs = 0L;
    private static volatile int sResumeGeneration = 0;
    private static final long RESUME_COOLDOWN_MS = 10000L;
    private static final long PLAY_COMMAND_MIN_GAP_MS = 2500L;
    private MediaSessionManager mSessionManager;
    private MediaController mActiveController;

    private final MediaSessionManager.OnActiveSessionsChangedListener mSessionsListener =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override
                public void onActiveSessionsChanged(List<MediaController> controllers) {
                    bindBestController(controllers);
                }
            };

    private final MediaController.Callback mControllerCallback = new MediaController.Callback() {
        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            publishCurrentMedia();
        }

        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            publishCurrentMedia();
        }

        @Override
        public void onSessionDestroyed() {
            refreshSessions();
        }
    };

    private static MediaSnapshot emptyMedia(boolean connected) {
        return new MediaSnapshot(
                PKG_APPLE_MUSIC,
                "Apple Music",
                "Toque em ▶ para retomar",
                "Último app de mídia",
                "Streaming de Áudio",
                null,
                false,
                0L,
                0L,
                1.0f,
                0L,
                connected
        );
    }

    private static MediaSnapshot loadSavedOrEmptyMedia(Context ctx, boolean connected) {
        if (ctx != null) {
            try {
                SharedPreferences sp = ctx.getSharedPreferences(PREFS, MODE_PRIVATE);
                String pkg = sp.getString(KEY_LAST_PKG, null);
                String title = sp.getString(KEY_LAST_TITLE, null);
                if (pkg != null && !pkg.isEmpty() && title != null && !title.isEmpty()) {
                    String label = sp.getString(KEY_LAST_LABEL, resolveFriendlyAppNameStatic(pkg));
                    String artist = sp.getString(KEY_LAST_ARTIST, label);
                    String album = sp.getString(KEY_LAST_ALBUM, "Toque em ▶ para retomar");
                    long dur = sp.getLong(KEY_LAST_DURATION, 0L);
                    return new MediaSnapshot(
                            pkg, label, title, artist, album,
                            null, false, 0L, 0L, 1.0f, dur, connected
                    );
                }
            } catch (Throwable ignored) {
            }
        }
        return emptyMedia(connected);
    }

    private static void saveLastMedia(Context ctx, MediaSnapshot snap) {
        if (ctx == null || snap == null) return;
        if (snap.packageName == null || snap.packageName.isEmpty()) return;
        if (snap.title == null || snap.title.isEmpty()
                || snap.title.contains("Toque em")
                || snap.title.contains("Toque para")
                || snap.title.contains("Sem faixa")) {
            return;
        }
        try {
            ctx.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString(KEY_LAST_PKG, snap.packageName)
                    .putString(KEY_LAST_LABEL, snap.appLabel)
                    .putString(KEY_LAST_TITLE, snap.title)
                    .putString(KEY_LAST_ARTIST, snap.artist)
                    .putString(KEY_LAST_ALBUM, snap.album)
                    .putLong(KEY_LAST_DURATION, snap.durationMs)
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    private static NavSnapshot emptyNav() {
        return new NavSnapshot(
                false,
                "Waze / Google Maps",
                PKG_WAZE,
                "Nenhuma rota ativa",
                "Inicie uma rota no Waze ou Maps"
        );
    }

    private static RadarSnapshot emptyRadar() {
        return new RadarSnapshot(
                false,
                false,
                "Sem alerta no momento",
                "Toque para abrir alertas de radar"
        );
    }

    public static void setListener(Listener listener) {
        sListener = listener;
        final MediaSnapshot m = sLastMedia;
        final NavSnapshot n = sLastNav;
        final RadarSnapshot r = sLastRadar;
        if (listener != null) {
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    listener.onMediaUpdated(m);
                    listener.onNavUpdated(n);
                    listener.onRadarUpdated(r);
                }
            });
        }
        requestRefresh();
    }

    public static void requestRefresh() {
        MediaBridgeService svc = sInstance;
        if (svc != null) {
            svc.refreshSessions();
            svc.scanActiveNotifications();
        }
    }

    /**
     * Recebe dados de rota capturados diretamente da interface do Waze ou Google Maps.
     */
    public static void pushExternalNav(String sourceApp, String pkg, String primary, String secondary) {
        if (primary == null || primary.trim().isEmpty()) return;
        NavSnapshot snap = new NavSnapshot(
                true,
                firstNonEmpty(sourceApp, "Waze"),
                firstNonEmpty(pkg, PKG_WAZE),
                primary.trim(),
                firstNonEmpty(secondary, "Navegação em andamento")
        );
        sExternalNav = snap;
        sExternalNavTimeMs = SystemClock.elapsedRealtime();
        sLastNav = snap;

        final Listener listener = sListener;
        if (listener != null) {
            final NavSnapshot toSend = snap;
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    listener.onNavUpdated(toSend);
                }
            });
        }
    }

    /**
     * Recebe status/alertas capturados diretamente da janela ou overlay flutuante do RadarBot.
     */
    public static void pushExternalRadarAlert(boolean serviceRunning, boolean alertActive,
                                              String title, String detail) {
        RadarSnapshot snap = new RadarSnapshot(
                serviceRunning,
                alertActive,
                firstNonEmpty(title, alertActive ? "ALERTA DE RADAR" : "Monitorando radares"),
                firstNonEmpty(detail, alertActive ? "Reduza a velocidade" : "Monitorando radares")
        );
        sExternalRadar = snap;
        sExternalRadarTimeMs = SystemClock.elapsedRealtime();

        RadarSnapshot cur = sLastRadar;
        if (alertActive || cur == null || !cur.alertActive) {
            sLastRadar = snap;
            final Listener listener = sListener;
            if (listener != null) {
                final RadarSnapshot toSend = snap;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        listener.onRadarUpdated(toSend);
                    }
                });
            }
        }
    }

    public static MediaSnapshot getLastMedia() {
        return sLastMedia;
    }

    /**
     * Consulta diretamente o PlaybackState vivo do MediaController ativo para evitar
     * qualquer deriva/dessincronia na letra quando a faixa muda, pausa, da seek ou faz buffer.
     */
    public static long getRealLivePositionMs() {
        MediaBridgeService svc = sInstance;
        MediaSnapshot snap = sLastMedia;
        if (svc != null && svc.mActiveController != null) {
            try {
                PlaybackState ps = svc.mActiveController.getPlaybackState();
                if (ps != null) {
                    long pos = Math.max(0L, ps.getPosition());
                    boolean playingNow = ps.getState() == PlaybackState.STATE_PLAYING;
                    long lastUpd = ps.getLastPositionUpdateTime();
                    if (playingNow && lastUpd > 0L) {
                        long delta = Math.max(0L, SystemClock.elapsedRealtime() - lastUpd);
                        float spd = ps.getPlaybackSpeed() > 0f ? ps.getPlaybackSpeed() : 1.0f;
                        pos += (long) (delta * spd);
                    }
                    long dur = snap != null ? snap.durationMs : 0L;
                    if (dur > 0L && pos > dur) pos = dur;
                    return pos;
                }
            } catch (Throwable ignored) {
            }
        }
        return snap != null ? snap.computeLivePositionMs() : 0L;
    }

    public static boolean isCurrentlyPlaying() {
        MediaBridgeService svc = sInstance;
        if (svc != null && svc.mActiveController != null) {
            try {
                PlaybackState ps = svc.mActiveController.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    public static void togglePlayPause(final Context ctx) {
        final MediaBridgeService svc = sInstance;
        if (svc != null && svc.mActiveController != null) {
            try {
                PlaybackState st = svc.mActiveController.getPlaybackState();
                int state = st != null ? st.getState() : PlaybackState.STATE_NONE;
                if (state == PlaybackState.STATE_PLAYING) {
                    svc.mActiveController.getTransportControls().pause();
                    return;
                }
                final String ctrlPkg = svc.mActiveController.getPackageName();
                MediaMetadata meta = svc.mActiveController.getMetadata();
                boolean emptyStubSession = (meta == null)
                        || firstNonEmpty(
                                meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
                                meta.getString(MediaMetadata.METADATA_KEY_TITLE)
                        ).isEmpty();

                // Sessao vazia (stub apos reinicio, comum no Amazon/Apple Music):
                // NAO manda play aqui E na retomada (comandos duplicados faziam o
                // Apple Music pular faixas). Um unico caminho: a retomada.
                if (emptyStubSession) {
                    resumeLastMediaApp(ctx, ctrlPkg);
                    return;
                }
                if (!markPlayCommandSent()) return;
                svc.mActiveController.getTransportControls().play();
                {
                    MAIN.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (!isCurrentlyPlaying()) {
                                resumeLastMediaApp(ctx, ctrlPkg);
                            }
                        }
                    }, 1800L);
                }
                return;
            } catch (Throwable ignored) {
            }
        }
        // Sem sessao ativa (comum logo apos reiniciar a central): retoma o ultimo app de midia na faixa que tocava!
        resumeLastMediaApp(ctx, null);
    }

    private static volatile boolean sAutoReturnCancelled = false;

    public static void cancelAutoReturnHome() {
        sAutoReturnCancelled = true;
    }

    public static void allowAutoReturnHome() {
        sAutoReturnCancelled = false;
    }

    /**
     * Traz a pagina inicial (MainActivity) imediatamente de volta para frente sem animacao
     * e garantindo que nenhum overlay/tela cheia fique por cima.
     */
    public static void bringHomeToFront(Context ctx) {
        if (ctx == null) return;
        DockOverlayService.forceHide(ctx);
        try {
            Intent home = new Intent(ctx, MainActivity.class);
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            ctx.startActivity(home);
        } catch (Throwable ignored) {
        }
    }

    /**
     * So devolve para a Home se o usuario nao tiver aberto manualmente outro app na dock.
     */
    public static void bringHomeToFrontIfAllowed(Context ctx) {
        if (sAutoReturnCancelled) return;
        bringHomeToFront(ctx);
    }

    /**
     * Retoma o ultimo aplicativo de midia (musica ou video) exatamente na faixa em que estava tocando,
     * mantendo TUDO em segundo plano e sempre preservando a Pagina Inicial (Home) na tela:
     * 1) Tenta acordar o MediaButtonReceiver em 2o plano sem sair da Home
     * 2) Se o player ainda estiver frio apos reinicio da box, inicializa brevemente sem tela cheia,
     *    dispara Play e traz a Home de volta para frente automaticamente!
     */
    /** Registra um comando de play; false se outro saiu ha menos que o gap minimo. */
    private static synchronized boolean markPlayCommandSent() {
        long now = SystemClock.elapsedRealtime();
        if (now - sLastPlayCommandMs < PLAY_COMMAND_MIN_GAP_MS) return false;
        sLastPlayCommandMs = now;
        return true;
    }

    private static boolean isPackagePlaying(String pkg) {
        MediaBridgeService svc = sInstance;
        if (svc == null || pkg == null) return false;
        try {
            if (svc.mSessionManager != null) {
                ComponentName cn = new ComponentName(svc, MediaBridgeService.class);
                List<MediaController> all = svc.mSessionManager.getActiveSessions(cn);
                if (all != null) {
                    for (MediaController c : all) {
                        if (pkg.equals(c.getPackageName())) {
                            PlaybackState ps = c.getPlaybackState();
                            return ps != null && ps.getState() == PlaybackState.STATE_PLAYING;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public static void resumeLastMediaApp(final Context ctx, String preferredPkg) {
        if (ctx == null) return;
        allowAutoReturnHome();
        final Context appCtx = ctx.getApplicationContext();
        final String targetPkg = resolveResumePackage(appCtx, preferredPkg);
        if (targetPkg == null) return;
        if (isPackagePlaying(targetPkg)) return;

        // Single-flight + cooldown: retomadas repetidas para o mesmo app dentro
        // da janela sao ignoradas (era a fonte dos comandos de play em rajada).
        long now = SystemClock.elapsedRealtime();
        synchronized (MediaBridgeService.class) {
            if (targetPkg.equals(sResumePkg) && now - sResumeStartedMs < RESUME_COOLDOWN_MS) {
                return;
            }
            sResumePkg = targetPkg;
            sResumeStartedMs = now;
        }
        final int generation = ++sResumeGeneration;
        final String friendly = resolveFriendlyAppNameStatic(targetPkg);
        Toast.makeText(appCtx, "▶ Retomando " + friendly + " em 2º plano...", Toast.LENGTH_SHORT).show();

        // Passo 1: UM unico comando de play (controller OU broadcast dirigido,
        // nunca os dois e nunca a tecla global, que acerta o app errado).
        triggerPlayForPackage(appCtx, targetPkg);

        // Passo 2: Se nao estiver tocando apos 1.4s (ex: cold boot), inicializa o player brevemente,
        // dispara Play e devolve imediatamente o foco para a Pagina Inicial (Home)!
        MAIN.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (sAutoReturnCancelled || generation != sResumeGeneration) return;
                MediaBridgeService svc = sInstance;
                if (svc != null) svc.refreshSessions();
                if (isPackagePlaying(targetPkg)) return;

                try {
                    Intent launch = appCtx.getPackageManager().getLaunchIntentForPackage(targetPkg);
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                        appCtx.startActivity(launch);
                    }
                } catch (Throwable ignored) {
                }

                // Tenta Play assim que o player inicializar e retorna para a Home automaticamente!
                pollPlayAndReturnHome(appCtx, targetPkg, 0, generation);
            }
        }, 1400L);
    }

    private static void pollPlayAndReturnHome(final Context appCtx, final String targetPkg,
                                              final int attempt, final int generation) {
        final long delayMs = (attempt == 0) ? 1600L : 2200L;
        MAIN.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (sAutoReturnCancelled || generation != sResumeGeneration) return;
                if (isPackagePlaying(targetPkg)) {
                    bringHomeToFrontIfAllowed(appCtx);
                    return;
                }
                if (attempt >= 2) {
                    // Desiste sem rajada: no maximo 3 comandos espacados por retomada.
                    bringHomeToFrontIfAllowed(appCtx);
                    return;
                }
                triggerPlayForPackage(appCtx, targetPkg);
                pollPlayAndReturnHome(appCtx, targetPkg, attempt + 1, generation);
            }
        }, delayMs);
    }

    private static void triggerPlayForPackage(Context ctx, String targetPkg) {
        if (targetPkg == null || isPackagePlaying(targetPkg)) return;
        if (!markPlayCommandSent()) return;
        MediaBridgeService svc = sInstance;
        if (svc != null && svc.mSessionManager != null) {
            try {
                ComponentName cn = new ComponentName(svc, MediaBridgeService.class);
                List<MediaController> all = svc.mSessionManager.getActiveSessions(cn);
                if (all != null) {
                    for (MediaController c : all) {
                        if (targetPkg.equals(c.getPackageName())) {
                            c.getTransportControls().play();
                            return; // um comando so: nada de broadcast junto
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        // Sem sessao viva: acorda o receiver do app (dirigido, um receptor so).
        sendDirectedMediaPlay(ctx, targetPkg);
    }

    private static void sendDirectedMediaPlay(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent query = new Intent(Intent.ACTION_MEDIA_BUTTON);
            query.setPackage(pkg);
            List<ResolveInfo> receivers = pm.queryBroadcastReceivers(query, 0);
            if (receivers != null && !receivers.isEmpty()) {
                long now = SystemClock.uptimeMillis();
                for (ResolveInfo ri : receivers) {
                    if (ri.activityInfo == null) continue;
                    // Um receptor so: mandar para todos duplicava o comando.
                    ComponentName cn = new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name);
                    Intent down = new Intent(Intent.ACTION_MEDIA_BUTTON);
                    down.setComponent(cn);
                    down.putExtra(Intent.EXTRA_KEY_EVENT,
                            new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0));
                    ctx.sendBroadcast(down);

                    Intent up = new Intent(Intent.ACTION_MEDIA_BUTTON);
                    up.setComponent(cn);
                    up.putExtra(Intent.EXTRA_KEY_EVENT,
                            new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY, 0));
                    ctx.sendBroadcast(up);
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static String resolveResumePackage(Context ctx, String preferredPkg) {
        if (isPkgInstalled(ctx, preferredPkg)) return preferredPkg;
        try {
            String saved = ctx.getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_LAST_PKG, null);
            if (isPkgInstalled(ctx, saved)) return saved;
        } catch (Throwable ignored) {
        }
        String[] order = new String[]{PKG_APPLE_MUSIC, PKG_AMAZON_MUSIC, PKG_YT_MUSIC, PKG_SPOTIFY, PKG_YOUTUBE};
        for (String p : order) {
            if (isPkgInstalled(ctx, p)) return p;
        }
        return null;
    }

    private static boolean isPkgInstalled(Context ctx, String pkg) {
        if (ctx == null || pkg == null || pkg.isEmpty()) return false;
        try {
            ctx.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void skipNext(Context ctx) {
        MediaBridgeService svc = sInstance;
        if (svc != null && svc.mActiveController != null) {
            svc.mActiveController.getTransportControls().skipToNext();
            return;
        }
        sendMediaKey(ctx, KeyEvent.KEYCODE_MEDIA_NEXT);
    }

    public static void skipPrevious(Context ctx) {
        MediaBridgeService svc = sInstance;
        if (svc != null && svc.mActiveController != null) {
            svc.mActiveController.getTransportControls().skipToPrevious();
            return;
        }
        sendMediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
    }

    private static void sendMediaKey(Context ctx, int keyCode) {
        if (ctx == null) return;
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        long now = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        sInstance = this;
        try {
            mSessionManager = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (mSessionManager != null) {
                ComponentName cn = new ComponentName(this, MediaBridgeService.class);
                mSessionManager.addOnActiveSessionsChangedListener(mSessionsListener, cn);
                refreshSessions();
            }
        } catch (Throwable ignored) {
        }
        scanActiveNotifications();
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        cleanupController();
        if (mSessionManager != null) {
            try {
                mSessionManager.removeOnActiveSessionsChangedListener(mSessionsListener);
            } catch (Throwable ignored) {
            }
        }
        sInstance = null;
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null) return;
        cacheMediaNotifArtworkIfPresent(sbn);
        String pkg = sbn.getPackageName();
        if (PKG_WAZE.equals(pkg) || PKG_MAPS.equals(pkg)
                || PKG_RADAR_FREE.equals(pkg) || PKG_RADAR_PRO.equals(pkg)) {
            scanActiveNotifications();
        } else {
            // Notificacao de app de midia pode ser uma nova sessao tocando:
            // reavalia sessoes p/ arbitragem (pausar quem estava tocando).
            refreshSessions();
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn == null) return;
        String pkg = sbn.getPackageName();
        if (PKG_WAZE.equals(pkg) || PKG_MAPS.equals(pkg)
                || PKG_RADAR_FREE.equals(pkg) || PKG_RADAR_PRO.equals(pkg)) {
            if (PKG_WAZE.equals(pkg) && sExternalNav != null && PKG_WAZE.equals(sExternalNav.packageName)) {
                sExternalNav = null;
            }
            scanActiveNotifications();
        }
    }

    private void cacheMediaNotifArtworkIfPresent(StatusBarNotification sbn) {
        try {
            Notification n = sbn.getNotification();
            if (n == null) return;
            Bitmap bmp = extractLargeIconBitmap(n);
            if (bmp != null) {
                mNotifArtworkCache.put(sbn.getPackageName(), bmp);
            }
        } catch (Throwable ignored) {
        }
    }

    private Bitmap extractLargeIconBitmap(Notification n) {
        try {
            Icon large = n.getLargeIcon();
            if (large != null) {
                Drawable d = large.loadDrawable(this);
                if (d instanceof BitmapDrawable) {
                    return ((BitmapDrawable) d).getBitmap();
                }
                if (d != null && d.getIntrinsicWidth() > 0 && d.getIntrinsicHeight() > 0) {
                    Bitmap b = Bitmap.createBitmap(
                            Math.min(256, d.getIntrinsicWidth()),
                            Math.min(256, d.getIntrinsicHeight()),
                            Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(b);
                    d.setBounds(0, 0, c.getWidth(), c.getHeight());
                    d.draw(c);
                    return b;
                }
            }
            if (n.extras != null) {
                Object p = n.extras.getParcelable(Notification.EXTRA_PICTURE);
                if (p instanceof Bitmap) return (Bitmap) p;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * Extrai TODOS os textos de RemoteViews customizadas (Google Maps, Waze, RadarBot).
     * 1) Primeiro via reflection direta em RemoteViews.mActions (nunca falha com InflateException!)
     * 2) Fallback via rv.apply() caso mActions nao esteja disponivel.
     */
    private List<String> extractRemoteViewsTexts(Notification n, String pkg) {
        List<String> lines = new ArrayList<>();
        if (n == null) return lines;
        RemoteViews[] views = new RemoteViews[]{
                n.bigContentView, n.contentView, n.headsUpContentView
        };

        // Passo 1: Reflection direta em mActions (ultra-rapida e 100% imune a erro de tema/View customizada)
        for (RemoteViews rv : views) {
            if (rv == null) continue;
            extractActionsByReflection(rv, lines);
            if (!lines.isEmpty()) return lines;
        }

        // Passo 2: Fallback via inflacao padrao
        Context remoteCtx;
        try {
            remoteCtx = createPackageContext(pkg, Context.CONTEXT_IGNORE_SECURITY);
        } catch (Throwable ignored) {
            remoteCtx = this;
        }
        for (RemoteViews rv : views) {
            if (rv == null) continue;
            try {
                FrameLayout parent = new FrameLayout(remoteCtx);
                View inflated = rv.apply(remoteCtx, parent);
                collectViewTexts(inflated, lines, 0);
                if (!lines.isEmpty()) break;
            } catch (Throwable ignored) {
            }
        }
        return lines;
    }

    private void extractActionsByReflection(RemoteViews rv, List<String> out) {
        try {
            Field fActions = RemoteViews.class.getDeclaredField("mActions");
            fActions.setAccessible(true);
            Object raw = fActions.get(rv);
            if (!(raw instanceof List)) return;
            List<?> actions = (List<?>) raw;
            for (Object action : actions) {
                if (action == null) continue;
                Class<?> cls = action.getClass();
                // Verifica se e ReflectionAction (tem methodName e value)
                Field fMethod = findField(cls, "methodName");
                Field fValue = findField(cls, "value");
                if (fMethod != null && fValue != null) {
                    fMethod.setAccessible(true);
                    fValue.setAccessible(true);
                    Object mName = fMethod.get(action);
                    Object val = fValue.get(action);
                    if ("setText".equals(mName) && val instanceof CharSequence) {
                        addCleanRemoteText(out, val.toString());
                    }
                } else {
                    // Pode ser ViewGroupAction / nested RemoteViews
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
        } catch (Throwable ignored) {
        }
    }

    private static Field findField(Class<?> cls, String name) {
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            try {
                return cur.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    private static void addCleanRemoteText(List<String> out, String raw) {
        if (raw == null || out.size() >= 10) return;
        String s = raw.trim().replace('\n', ' ');
        if (s.length() == 0) return;
        String low = s.toLowerCase(Locale.ROOT);
        if (low.equals("desligar") || low.equals("sair da navegação")
                || low.equals("sair da navegacao") || low.equals("exit navigation")
                || low.equals("parar") || low.equals("stop")
                || low.equals("fechar") || low.equals("cancelar")) {
            return;
        }
        if (!containsIgnoreCase(out, s)) {
            out.add(s);
        }
    }

    private void collectViewTexts(View v, List<String> out, int depth) {
        if (v == null || depth > 12 || out.size() >= 10) return;
        if (v instanceof TextView) {
            CharSequence cs = ((TextView) v).getText();
            if (cs != null) addCleanRemoteText(out, cs.toString());
        } else if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            int count = vg.getChildCount();
            for (int i = 0; i < count; i++) {
                collectViewTexts(vg.getChildAt(i), out, depth + 1);
            }
        }
    }

    private static boolean containsIgnoreCase(List<String> list, String target) {
        for (String item : list) {
            if (item.equalsIgnoreCase(target)) return true;
        }
        return false;
    }

    public void scanActiveNotifications() {
        StatusBarNotification[] list;
        try {
            list = getActiveNotifications();
        } catch (Throwable t) {
            return;
        }
        if (list == null) return;

        NavSnapshot navFound = null;
        int navPriority = 0; // 2 = rota ativa real, 1 = app aberto em 2o plano sem rota
        boolean wazeNotifPresent = false;
        RadarSnapshot radarFound = null;

        for (StatusBarNotification sbn : list) {
            if (sbn == null || sbn.getNotification() == null) continue;
            cacheMediaNotifArtworkIfPresent(sbn);

            String pkg = sbn.getPackageName();
            if (!PKG_WAZE.equals(pkg) && !PKG_MAPS.equals(pkg)
                    && !PKG_RADAR_FREE.equals(pkg) && !PKG_RADAR_PRO.equals(pkg)) {
                continue;
            }

            Notification notif = sbn.getNotification();
            Bundle ex = notif.extras;

            String title = ex != null ? safeStr(ex.getCharSequence(Notification.EXTRA_TITLE)) : "";
            String titleBig = ex != null ? safeStr(ex.getCharSequence(Notification.EXTRA_TITLE_BIG)) : "";
            String text = ex != null ? safeStr(ex.getCharSequence(Notification.EXTRA_TEXT)) : "";
            String bigText = ex != null ? safeStr(ex.getCharSequence(Notification.EXTRA_BIG_TEXT)) : "";
            String subText = ex != null ? safeStr(ex.getCharSequence(Notification.EXTRA_SUB_TEXT)) : "";
            String infoText = ex != null ? safeStr(ex.getCharSequence(Notification.EXTRA_INFO_TEXT)) : "";
            String summary = ex != null ? safeStr(ex.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)) : "";
            String ticker = safeStr(notif.tickerText);

            String extraLines = "";
            if (ex != null) {
                CharSequence[] linesArr = ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
                if (linesArr != null && linesArr.length > 0) {
                    StringBuilder sb = new StringBuilder();
                    for (CharSequence c : linesArr) {
                        String s = safeStr(c);
                        if (s.length() > 0) {
                            if (sb.length() > 0) sb.append(" • ");
                            sb.append(s);
                        }
                    }
                    extraLines = sb.toString();
                }
            }

            List<String> rvTexts = extractRemoteViewsTexts(notif, pkg);
            String rvPrimary = rvTexts.size() >= 1 ? rvTexts.get(0) : "";
            String rvSecondary = "";
            if (rvTexts.size() >= 2) {
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i < Math.min(rvTexts.size(), 4); i++) {
                    if (sb.length() > 0) sb.append(" • ");
                    sb.append(rvTexts.get(i));
                }
                rvSecondary = sb.toString();
            }

            if (PKG_WAZE.equals(pkg) || PKG_MAPS.equals(pkg)) {
                if (PKG_WAZE.equals(pkg)) wazeNotifPresent = true;
                String appName = PKG_WAZE.equals(pkg) ? "Waze" : "Google Maps";

                boolean genericTitle = title.equalsIgnoreCase("Waze")
                        || title.equalsIgnoreCase("Maps")
                        || title.equalsIgnoreCase("Google Maps");
                boolean idleWazeText = text.toLowerCase(Locale.ROOT).contains("toque para abrir")
                        || text.toLowerCase(Locale.ROOT).contains("tap to open")
                        || text.toLowerCase(Locale.ROOT).contains("is running");

                String primary;
                String secondary;
                int prio;

                if (rvPrimary.length() > 0 && (genericTitle || title.isEmpty() || idleWazeText)) {
                    primary = rvPrimary;
                    secondary = firstNonEmpty(rvSecondary, subText, infoText, "Navegação em andamento");
                    prio = 2;
                } else if (!genericTitle && !idleWazeText && (title.length() > 0 || titleBig.length() > 0 || bigText.length() > 0)) {
                    primary = firstNonEmpty(titleBig, title, bigText, text, ticker);
                    secondary = firstNonEmpty(
                            joinNonEmpty(" • ",
                                    text.equals(primary) ? "" : text,
                                    subText, infoText, summary, extraLines),
                            bigText.equals(primary) ? "" : bigText,
                            "Navegação em andamento"
                    );
                    prio = 2;
                } else {
                    primary = appName + " ativo";
                    secondary = firstNonEmpty(text, "Defina um destino no " + appName);
                    prio = 1;
                }

                if (prio > navPriority || (prio == navPriority && PKG_MAPS.equals(pkg))) {
                    navPriority = prio;
                    navFound = new NavSnapshot(true, appName, pkg, primary, secondary);
                }
            } else if (PKG_RADAR_FREE.equals(pkg) || PKG_RADAR_PRO.equals(pkg)) {
                String allCombined = joinNonEmpty(" ",
                        title, titleBig, text, bigText, subText, infoText, extraLines, rvPrimary, rvSecondary, ticker);
                String combinedLower = allCombined.toLowerCase(Locale.ROOT);

                boolean isAlert = combinedLower.contains("km/h")
                        || combinedLower.contains("radar fixo")
                        || combinedLower.contains("radar móvel") || combinedLower.contains("radar movel")
                        || combinedLower.contains("radar de ")
                        || combinedLower.contains("câmera") || combinedLower.contains("camera")
                        || combinedLower.contains("polícia") || combinedLower.contains("policia")
                        || combinedLower.contains("lombada")
                        || combinedLower.contains("semáforo") || combinedLower.contains("semaforo")
                        || combinedLower.contains("velocidade")
                        || combinedLower.contains("alerta")
                        || combinedLower.contains("speed")
                        || combinedLower.matches(".*\\b[1-9][0-9]{1,3}\\s*m\\b.*");

                boolean isIdleService = (combinedLower.contains("segundo plano")
                        || combinedLower.contains("background")
                        || combinedLower.contains("executando")
                        || combinedLower.contains("execução")
                        || combinedLower.contains("execucao")
                        || combinedLower.contains("running")
                        || combinedLower.contains("conectado")
                        || combinedLower.contains("pronto")
                        || combinedLower.contains("ativo"))
                        && !combinedLower.contains("km/h")
                        && !combinedLower.matches(".*\\b[1-9][0-9]{1,3}\\s*m\\b.*");

                boolean alertNow = isAlert && !isIdleService;
                String rTitle = firstNonEmpty(
                        rvPrimary, titleBig, title,
                        alertNow ? "ALERTA DE RADAR" : "Monitorando radares");
                String rDetail = firstNonEmpty(
                        rvSecondary, bigText, text, subText, extraLines,
                        alertNow ? "Reduza a velocidade" : "Monitorando radares em 2º plano");

                if (radarFound == null || alertNow) {
                    radarFound = new RadarSnapshot(true, alertNow, rTitle, rDetail);
                }
            }
        }

        // Mescla rota capturada da tela do Waze (ja que Waze nao posta curva em notificacao!)
        NavSnapshot extNav = sExternalNav;
        if (extNav != null) {
            long age = SystemClock.elapsedRealtime() - sExternalNavTimeMs;
            if (age <= EXTERNAL_NAV_TTL_MS && (wazeNotifPresent || !PKG_WAZE.equals(extNav.packageName))) {
                if (navPriority < 2) {
                    navFound = extNav;
                    navPriority = 2;
                }
            } else if (age > EXTERNAL_NAV_TTL_MS) {
                sExternalNav = null;
            }
        }

        // Mescla com alerta/status recente capturado da janela/overlay flutuante do RadarBot
        RadarSnapshot extRadar = sExternalRadar;
        if (extRadar != null) {
            long age = SystemClock.elapsedRealtime() - sExternalRadarTimeMs;
            long ttl = extRadar.alertActive ? EXTERNAL_RADAR_ALERT_TTL_MS : EXTERNAL_RADAR_IDLE_TTL_MS;
            if (age <= ttl) {
                if (radarFound == null || (extRadar.alertActive && !radarFound.alertActive)) {
                    radarFound = extRadar;
                }
            } else {
                sExternalRadar = null;
            }
        }

        // Fallback leve: detecta se RadarBot ainda esta em execucao no processo mesmo sem notificacao visivel
        if (radarFound == null && isAnyProcessRunning(PKG_RADAR_FREE, PKG_RADAR_PRO)) {
            radarFound = new RadarSnapshot(true, false, "Monitorando radares", "Alertas de radar em 2º plano");
        }

        final NavSnapshot finalNav = navFound != null ? navFound : emptyNav();
        final RadarSnapshot finalRadar = radarFound != null ? radarFound : emptyRadar();
        sLastNav = finalNav;
        sLastRadar = finalRadar;

        final Listener listener = sListener;
        if (listener != null) {
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    listener.onNavUpdated(finalNav);
                    listener.onRadarUpdated(finalRadar);
                }
            });
        }
    }

    private boolean isAnyProcessRunning(String... pkgs) {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return false;
            List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
            if (procs == null) return false;
            for (ActivityManager.RunningAppProcessInfo p : procs) {
                if (p.pkgList == null) continue;
                for (String running : p.pkgList) {
                    for (String target : pkgs) {
                        if (target.equals(running)) return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public void refreshSessions() {
        if (mSessionManager == null) return;
        try {
            ComponentName cn = new ComponentName(this, MediaBridgeService.class);
            List<MediaController> list = mSessionManager.getActiveSessions(cn);
            bindBestController(list);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Arbitragem de audio: so um app tocando por vez. Quando uma sessao entra
     * em PLAYING (transicao detectada), pausa todas as outras que estejam
     * tocando. Se duas ja estiverem tocando sem transicao nova (ex.: servico
     * reiniciou), mantem a ativa atual (ou a primeira) e pausa o resto.
     * Retorna o pacote vencedor, ou null se ninguem estiver tocando.
     */
    private String arbitrateSinglePlaying(List<MediaController> controllers) {
        if (controllers == null || controllers.isEmpty() || mArbitrating) return null;
        List<MediaController> playing = new java.util.ArrayList<>();
        String newlyPlayingPkg = null;
        for (MediaController c : controllers) {
            String pkg = c.getPackageName();
            PlaybackState ps = c.getPlaybackState();
            boolean isPlaying = ps != null && ps.getState() == PlaybackState.STATE_PLAYING;
            Boolean was = mWasPlayingByPkg.get(pkg);
            if (isPlaying && (was == null || !was)) newlyPlayingPkg = pkg;
            mWasPlayingByPkg.put(pkg, isPlaying);
            if (isPlaying) playing.add(c);
        }
        if (playing.isEmpty()) return null;
        MediaController winner = null;
        if (newlyPlayingPkg != null) {
            for (MediaController c : playing) {
                if (newlyPlayingPkg.equals(c.getPackageName())) { winner = c; break; }
            }
        }
        if (winner == null && mActiveController != null) {
            for (MediaController c : playing) {
                if (c.getPackageName() != null
                        && c.getPackageName().equals(mActiveController.getPackageName())) {
                    winner = c; break;
                }
            }
        }
        if (winner == null) winner = playing.get(0);
        if (playing.size() > 1) {
            mArbitrating = true;
            try {
                long now = SystemClock.elapsedRealtime();
                for (MediaController c : playing) {
                    if (c == winner) continue;
                    String pkg = c.getPackageName();
                    Long last = mLastPauseSentMs.get(pkg);
                    if (last != null && now - last < 2000L) continue;
                    mLastPauseSentMs.put(pkg, now);
                    try {
                        c.getTransportControls().pause();
                        android.util.Log.i("MediaBridge", "Arbitragem: pausando " + pkg
                                + " (novo tocando: " + winner.getPackageName() + ")");
                    } catch (Throwable ignored) {
                    }
                }
            } finally {
                mArbitrating = false;
            }
        }
        return winner.getPackageName();
    }

    /** Callbacks em todas as sessoes vivas p/ detectar transicao p/ PLAYING. */
    private void syncSessionCallbacks(List<MediaController> controllers) {
        java.util.Set<MediaSession.Token> alive = new java.util.HashSet<>();
        if (controllers != null) {
            for (final MediaController c : controllers) {
                try {
                    MediaSession.Token token = c.getSessionToken();
                    if (token == null) continue;
                    alive.add(token);
                    if (!mSessionCallbacks.containsKey(token)) {
                        MediaController.Callback cb = new MediaController.Callback() {
                            @Override
                            public void onPlaybackStateChanged(PlaybackState state) {
                                refreshSessions();
                            }
                            @Override
                            public void onSessionDestroyed() {
                                refreshSessions();
                            }
                        };
                        c.registerCallback(cb, MAIN);
                        mSessionCallbacks.put(token, cb);
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        java.util.Iterator<Map.Entry<MediaSession.Token, MediaController.Callback>> it =
                mSessionCallbacks.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<MediaSession.Token, MediaController.Callback> e = it.next();
            if (!alive.contains(e.getKey())) it.remove();
        }
    }

    private void bindBestController(List<MediaController> controllers) {
        syncSessionCallbacks(controllers);
        String winnerPkg = arbitrateSinglePlaying(controllers);
        MediaController best = null;
        if (winnerPkg != null && controllers != null) {
            for (MediaController c : controllers) {
                if (winnerPkg.equals(c.getPackageName())) { best = c; break; }
            }
        }
        if (best == null && controllers != null && !controllers.isEmpty()) {
            for (MediaController c : controllers) {
                PlaybackState ps = c.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) {
                    best = c;
                    break;
                }
            }
            if (best == null) {
                String savedPkg = null;
                try {
                    savedPkg = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_LAST_PKG, null);
                } catch (Throwable ignored) {
                }
                if (savedPkg != null) {
                    for (MediaController c : controllers) {
                        if (savedPkg.equals(c.getPackageName())) {
                            best = c;
                            break;
                        }
                    }
                }
            }
            if (best == null) {
                for (MediaController c : controllers) {
                    if (PKG_APPLE_MUSIC.equals(c.getPackageName())) {
                        best = c;
                        break;
                    }
                }
            }
            if (best == null) {
                best = controllers.get(0);
            }
        }

        if (mActiveController != best) {
            cleanupController();
            mActiveController = best;
            if (mActiveController != null) {
                try {
                    mActiveController.registerCallback(mControllerCallback, MAIN);
                } catch (Throwable ignored) {
                }
            }
        }
        publishCurrentMedia();
    }

    private void cleanupController() {
        if (mActiveController != null) {
            try {
                mActiveController.unregisterCallback(mControllerCallback);
            } catch (Throwable ignored) {
            }
            mActiveController = null;
        }
    }

    private void publishCurrentMedia() {
        final MediaSnapshot snap;
        if (mActiveController == null) {
            snap = loadSavedOrEmptyMedia(this, true);
        } else {
            String pkg = mActiveController.getPackageName();
            if (pkg == null) pkg = PKG_APPLE_MUSIC;
            String label = resolveFriendlyAppName(pkg);

            MediaMetadata meta = mActiveController.getMetadata();
            PlaybackState ps = mActiveController.getPlaybackState();

            String title = meta != null ? firstNonEmpty(
                    meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
                    meta.getString(MediaMetadata.METADATA_KEY_TITLE),
                    "Sem faixa ativa"
            ) : "Sem faixa ativa";

            String artist = meta != null ? firstNonEmpty(
                    meta.getString(MediaMetadata.METADATA_KEY_ARTIST),
                    meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
                    meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
                    label
            ) : label;

            String album = meta != null ? firstNonEmpty(
                    meta.getString(MediaMetadata.METADATA_KEY_ALBUM),
                    meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION),
                    label
            ) : label;

            Bitmap art = null;
            if (meta != null) {
                art = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (art == null) art = meta.getBitmap(MediaMetadata.METADATA_KEY_ART);
                if (art == null) art = meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            }
            if (art == null) {
                art = mNotifArtworkCache.get(pkg);
            }

            boolean playing = ps != null && ps.getState() == PlaybackState.STATE_PLAYING;
            long pos = ps != null ? Math.max(0L, ps.getPosition()) : 0L;
            long updateTime = ps != null ? ps.getLastPositionUpdateTime() : 0L;
            if (updateTime <= 0L) {
                updateTime = SystemClock.elapsedRealtime();
            }
            float speed = ps != null && ps.getPlaybackSpeed() > 0f ? ps.getPlaybackSpeed() : 1.0f;
            long dur = meta != null ? Math.max(0L, meta.getLong(MediaMetadata.METADATA_KEY_DURATION)) : 0L;

            // Se a sessao estiver em modo "stub" vazia apos reinicio (ex: Amazon Music com metadata=null),
            // exibe a ultima faixa salva para que o usuario saiba exatamente o que sera retomado ao clicar Play!
            if (!playing && "Sem faixa ativa".equals(title)) {
                MediaSnapshot saved = loadSavedOrEmptyMedia(this, true);
                if (saved != null && !saved.title.contains("Toque em")) {
                    snap = new MediaSnapshot(pkg, label, saved.title, saved.artist,
                            "Toque em ▶ para retomar", art, false, 0L, 0L, 1.0f, saved.durationMs, true);
                } else {
                    snap = new MediaSnapshot(pkg, label, "Toque em ▶ para retomar", label,
                            "Último app utilizado", art, false, 0L, 0L, 1.0f, 0L, true);
                }
            } else {
                snap = new MediaSnapshot(pkg, label, title, artist, album, art,
                        playing, pos, updateTime, speed, dur, true);
                saveLastMedia(this, snap);
            }
        }

        sLastMedia = snap;
        final Listener listener = sListener;
        if (listener != null) {
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    listener.onMediaUpdated(snap);
                }
            });
        }
    }

    private String resolveFriendlyAppName(String pkg) {
        return resolveFriendlyAppNameStatic(pkg);
    }

    private static String resolveFriendlyAppNameStatic(String pkg) {
        if (PKG_APPLE_MUSIC.equals(pkg)) return "Apple Music";
        if (PKG_AMAZON_MUSIC.equals(pkg)) return "Amazon Music";
        if (PKG_SPOTIFY.equals(pkg)) return "Spotify";
        if (PKG_YOUTUBE.equals(pkg)) return "YouTube";
        if (PKG_YT_MUSIC.equals(pkg)) return "YouTube Music";
        return "Mídia";
    }

    private static String safeStr(CharSequence cs) {
        return cs == null ? "" : cs.toString().trim();
    }

    private static String joinNonEmpty(String sep, String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p != null && p.trim().length() > 0) {
                if (sb.length() > 0) sb.append(sep);
                sb.append(p.trim());
            }
        }
        return sb.toString();
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && v.trim().length() > 0) return v.trim();
        }
        return "";
    }
}
