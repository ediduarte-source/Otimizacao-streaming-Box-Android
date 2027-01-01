package com.apm888.launcher.v4;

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

    // ---- Navegacao (notificacao Waze/Maps, lida pelo servico) ----
    /** true so com rota ativa anunciada; app aberto sem rota = false. */
    public static volatile boolean navActive = false;
    public static volatile String navApp = "";
    public static volatile String navPackage = "";
    /** Proxima manobra / via, como anunciado (ex.: "300 m - Vire a direita"). */
    public static volatile String navPrimary = "";
    /** ETA / distancia restante / detalhe, como anunciado. */
    public static volatile String navSecondary = "";
    /** Seta derivada do texto da manobra (↑ ↰ ↱ ↩ ⤴...), ou "". */
    public static volatile String navArrow = "";
    public static volatile long navAtElapsed = 0;
    /** Limite da via anunciado por Waze/Maps/radar (km/h) ou 0. */
    public static volatile int roadLimitKmh = 0;
    public static volatile long roadLimitAtElapsed = 0;

    /** Limite vigente: menor entre via (fresco, 3 min) e radar em alerta. */
    public static int effectiveLimitKmh() {
        int limit = 0;
        if (roadLimitKmh > 0 && roadLimitAtElapsed > 0
                && SystemClock.elapsedRealtime() - roadLimitAtElapsed < 180000) {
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
        roadLimitKmh = 0;
        roadLimitAtElapsed = 0;
    }

    public static void clearRadar() {
        radarAlert = false;
        radarDetail = "";
        radarLimitKmh = 0;
    }
}
