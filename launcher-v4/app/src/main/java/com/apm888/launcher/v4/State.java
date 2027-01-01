package com.apm888.launcher.v4;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.SystemClock;

/**
 * Estado compartilhado entre o MediaBridgeService (quem escuta as sessoes
 * de midia e as notificacoes de radar) e a MainActivity (quem desenha).
 * Campos volatile: escritos na thread do servico, lidos na thread da UI.
 */
public final class State {

    private State() { }

    // ---- Midia ----
    public static volatile String title = "";
    public static volatile String artist = "";
    public static volatile String album = "";
    public static volatile String mediaPackage = "";
    /** Capa do album da sessao ativa (bitmap dos metadados), ou null. */
    public static volatile Bitmap artwork = null;
    public static volatile long durationMs = 0;
    public static volatile long positionMs = 0;
    public static volatile boolean playing = false;
    /** SystemClock.elapsedRealtime() de quando positionMs foi medido. */
    public static volatile long positionAtElapsed = 0;

    /** Controller da sessao ativa, para os controles de transporte. */
    public static volatile MediaController controller = null;

    // ---- Fonte dos radares (Configuracoes): "waze" ou "radarbot" ----
    public static volatile String radarSource = "radarbot";

    public static boolean radarFromWaze() { return "waze".equals(radarSource); }

    public static void setRadarSource(Context ctx, String source) {
        radarSource = "waze".equals(source) ? "waze" : "radarbot";
        clearRadar();
        if (ctx != null) {
            try {
                ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)
                        .edit().putString("radar_source", radarSource).apply();
            } catch (Throwable ignored) { }
        }
    }

    // ---- Radar (sem marca: detalhe ja vem limpo do servico) ----
    public static volatile boolean radarAlert = false;
    public static volatile String radarDetail = "";
    /** Limite anunciado em km/h (20-120, multiplo de 10) ou 0 se nao anunciado. */
    public static volatile int radarLimitKmh = 0;
    public static volatile long radarAtElapsed = 0;

    /** Posicao estimada agora, extrapolando enquanto toca. */
    public static long currentPositionMs() {
        long pos = positionMs;
        if (playing && positionAtElapsed > 0) {
            pos += SystemClock.elapsedRealtime() - positionAtElapsed;
        }
        if (durationMs > 0 && pos > durationMs) pos = durationMs;
        return Math.max(0, pos);
    }

    /**
     * Comando de transporte para a sessao ativa.
     * action e uma das constantes PlaybackState.ACTION_* (long).
     */
    public static void transport(long action) {
        MediaController c = controller;
        if (c == null) return;
        try {
            MediaController.TransportControls tc = c.getTransportControls();
            if (action == PlaybackState.ACTION_PLAY) {
                tc.play();
            } else if (action == PlaybackState.ACTION_PAUSE) {
                tc.pause();
            } else if (action == PlaybackState.ACTION_PLAY_PAUSE) {
                if (playing) tc.pause(); else tc.play();
            } else if (action == PlaybackState.ACTION_SKIP_TO_NEXT) {
                tc.skipToNext();
            } else if (action == PlaybackState.ACTION_SKIP_TO_PREVIOUS) {
                tc.skipToPrevious();
            } else if (action == PlaybackState.ACTION_STOP) {
                tc.stop();
            }
        } catch (Exception ignored) {
            // Sessao pode ter morrido entre o toque e o comando.
        }
    }

    /** Seek na sessao ativa (barra de progresso tocavel). */
    public static void seekTo(long positionMs) {
        MediaController c = controller;
        if (c == null || durationMs <= 0) return;
        long target = Math.max(0, Math.min(positionMs, durationMs));
        try {
            c.getTransportControls().seekTo(target);
            // Otimista: a UI ja mostra o novo ponto; o servico confirma
            // com o PlaybackState seguinte.
            State.positionMs = target;
            State.positionAtElapsed = SystemClock.elapsedRealtime();
        } catch (Exception ignored) {
            // Sessao pode ter morrido entre o toque e o comando.
        }
    }

    // ---- Navegacao (notificacao Waze/Maps + tela via acessibilidade) ----
    /** true so com rota ativa anunciada; app aberto sem rota = false. */
    public static volatile boolean navActive = false;
    public static volatile String navApp = "";
    public static volatile String navPackage = "";
    /** Proxima manobra / via, como anunciado (ex.: "Vire a direita na Rua B"). */
    public static volatile String navPrimary = "";
    /** Distancia + ETA / detalhe, como anunciado (ex.: "300 m • 12 min"). */
    public static volatile String navSecondary = "";
    /** Seta derivada do texto da manobra (← → ↑ ↩ ⟳...), ou "". */
    public static volatile String navArrow = "";
    /** Distancia ate a manobra (ex.: "300 m"), ou null. */
    public static volatile String navDistance = null;
    /** ETA / tempo restante (ex.: "12 min"), ou null. */
    public static volatile String navEta = null;
    /** true se veio da tela do Waze/Maps (acessibilidade), nao da notificacao. */
    public static volatile boolean navFromAccessibility = false;
    public static volatile long navAtElapsed = 0;
    /** TTL curto da rota capturada: sem leitura nova em 2 min, expira
     *  (dado velho nao pode parecer atual; v4.2.2). */
    public static final long EXTERNAL_NAV_TTL_MS = 120L * 1000L;
    /** Alerta de radar expira sem atualizacao nova (v4.2.2). */
    public static final long RADAR_TTL_MS = 90L * 1000L;
    public static volatile long externalNavAtElapsed = 0;

    /** Rota da tela ainda fresca (dentro do TTL)? */
    public static boolean isExternalNavFresh() {
        return navFromAccessibility && navActive && externalNavAtElapsed > 0
                && SystemClock.elapsedRealtime() - externalNavAtElapsed
                        <= EXTERNAL_NAV_TTL_MS;
    }

    /**
     * Recebe manobra capturada da tela do Waze/Maps pelo
     * NavAccessibilityService (porte do pushExternalNav da v3).
     */
    public static void pushExternalNav(String app, String pkg, String primary,
                                       String secondary, String distance,
                                       String eta, String arrow) {
        if (primary == null || primary.trim().isEmpty()) return;
        navActive = true;
        navApp = app != null ? app : "";
        navPackage = pkg != null ? pkg : "";
        navPrimary = primary.trim();
        navSecondary = secondary != null ? secondary : "";
        navDistance = distance;
        navEta = eta;
        navArrow = arrow != null ? arrow : "";
        navFromAccessibility = true;
        long now = SystemClock.elapsedRealtime();
        navAtElapsed = now;
        externalNavAtElapsed = now;
    }

    /** Expira a rota da tela apos o TTL: volta ao "sem rota" honesto. */
    public static void expireExternalNavIfStale() {
        if (navFromAccessibility && externalNavAtElapsed > 0
                && SystemClock.elapsedRealtime() - externalNavAtElapsed
                        > EXTERNAL_NAV_TTL_MS) {
            clearNav();
        }
    }
    /** Limite da via anunciado por Waze/Maps/radar (km/h) ou 0. */
    public static volatile int roadLimitKmh = 0;
    public static volatile long roadLimitAtElapsed = 0;
    public static volatile String roadLimitSource = "";
    /** Ultimo limite valido vale 3 min sem fonte nova, depois '--'
     *  (antes 15 min mostrava limite de outra via; v4.2.2). */
    public static final long ROAD_LIMIT_TTL_MS = 180L * 1000L;
    private static volatile Context appContext = null;

    /** Carrega o ultimo limite persistido (se ainda dentro do TTL). */
    public static void init(Context ctx) {
        if (ctx == null) return;
        appContext = ctx.getApplicationContext();
        try {
            String src = appContext.getSharedPreferences(
                    "launcher", Context.MODE_PRIVATE)
                    .getString("radar_source", "radarbot");
            radarSource = "waze".equals(src) ? "waze" : "radarbot";
        } catch (Throwable ignored) { }
        try {
            SharedPreferences p = appContext.getSharedPreferences(
                    "road_limit", Context.MODE_PRIVATE);
            int v = p.getInt("kmh", 0);
            long wall = p.getLong("wall", 0);
            long age = System.currentTimeMillis() - wall;
            if (v >= 20 && v <= 120 && v % 10 == 0
                    && wall > 0 && age >= 0 && age < ROAD_LIMIT_TTL_MS) {
                roadLimitKmh = v;
                roadLimitSource = p.getString("source", "");
                roadLimitAtElapsed = SystemClock.elapsedRealtime() - age;
            }
        } catch (Throwable ignored) { }
    }

    /** Registra limite valido de qualquer fonte e persiste. */
    public static void pushRoadLimit(int kmh, String source) {
        if (kmh < 20 || kmh > 120 || kmh % 10 != 0) return;
        // So a fonte escolhida alimenta o limite do card/mini-card.
        String s = source == null ? "" : source.toLowerCase(java.util.Locale.ROOT);
        boolean fromRadar = s.contains("radar");
        if (fromRadar && radarFromWaze()) return;
        if (!fromRadar && !radarFromWaze()) return;
        roadLimitKmh = kmh;
        roadLimitSource = source != null ? source : "";
        roadLimitAtElapsed = SystemClock.elapsedRealtime();
        Context ctx = appContext;
        if (ctx != null) {
            try {
                ctx.getSharedPreferences("road_limit", Context.MODE_PRIVATE)
                        .edit().putInt("kmh", kmh)
                        .putString("source", roadLimitSource)
                        .putLong("wall", System.currentTimeMillis()).apply();
            } catch (Throwable ignored) { }
        }
    }

    /** Limite vigente: menor entre via (fresco, 15 min) e radar em alerta. */
    public static int effectiveLimitKmh() {
        int limit = 0;
        if (roadLimitKmh > 0 && roadLimitAtElapsed > 0
                && SystemClock.elapsedRealtime() - roadLimitAtElapsed
                        < ROAD_LIMIT_TTL_MS) {
            limit = roadLimitKmh;
        }
        if (radarAlert && radarLimitKmh > 0
                && (limit == 0 || radarLimitKmh < limit)) {
            limit = radarLimitKmh;
        }
        return limit;
    }

    public static void clearNav() {
        navActive = false;
        navApp = "";
        navPackage = "";
        navPrimary = "";
        navSecondary = "";
        navArrow = "";
        navDistance = null;
        navEta = null;
        navFromAccessibility = false;
        externalNavAtElapsed = 0;
        // Limite da via NAO apaga junto: vale ate o TTL de 15 min.
    }

    /** Idade do dado de navegacao em segundos, ou -1 sem dado. */
    public static long navAgeSec() {
        if (!navActive || navAtElapsed <= 0) return -1;
        return (SystemClock.elapsedRealtime() - navAtElapsed) / 1000L;
    }

    /** Expira alerta de radar sem atualizacao nova: volta a "sem alerta". */
    public static void expireRadarIfStale() {
        if (radarAlert && radarAtElapsed > 0
                && SystemClock.elapsedRealtime() - radarAtElapsed
                        > RADAR_TTL_MS) {
            clearRadar();
        }
    }

    public static void clearRadar() {
        radarAlert = false;
        radarDetail = "";
        radarLimitKmh = 0;
        radarAtElapsed = 0;
    }
}
