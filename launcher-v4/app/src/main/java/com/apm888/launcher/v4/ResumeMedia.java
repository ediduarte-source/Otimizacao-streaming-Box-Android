package com.apm888.launcher.v4;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;

import java.util.List;

/**
 * Retomada de midia ao iniciar (pedido do dono: "a midia, sempre executa
 * de onde parou, ao iniciar").
 *
 * Como funciona:
 *  - O MediaBridgeService grava, com throttle, o ultimo app de midia,
 *    faixa/artista, posicao e duracao em SharedPreferences.
 *  - Ao subir a home (boot do carro / primeira abertura do processo),
 *    uma unica sequencia de retomada roda: se a sessao ainda existe,
 *    seek pra posicao salva (se a faixa e a mesma) + play; se o app
 *    fechou, tenta primeiro o botao de midia direcionado ao pacote
 *    (ressuscita a sessao sem abrir a tela) e, se nao bastar, abre o
 *    app, da play e volta pra home.
 *  - Licoes da v3: UM comando por tentativa, tentativas espacadas
 *    (2,5 s+), no maximo 3, single-flight, e arbitragem: antes do play
 *    no alvo, pausa qualquer outro app tocando pra nao tocar dois.
 *  - Configuravel ("Retomar midia ao iniciar", ligado por padrao).
 *  - Nao retoma a cada volta pra home: so uma vez por boot (BOOT_COUNT)
 *    ou por processo, pra nao desfazer uma pausa intencional do dono.
 */
public final class ResumeMedia {

    private static final String TAG = "APM888-Resume";
    static final String PREFS = "launcher";
    static final String PREF_ENABLED = "resume_media";
    private static final String PREF_PKG = "resume_pkg";
    private static final String PREF_TITLE = "resume_title";
    private static final String PREF_ARTIST = "resume_artist";
    private static final String PREF_POS = "resume_pos";
    private static final String PREF_DUR = "resume_dur";
    private static final String PREF_DONE_BOOT = "resume_done_boot";

    private static final long FIRST_DELAY_MS = 4000;   // sistema/apps subirem
    private static final long STEP_MS = 2500;          // espacamento v3
    private static final int MAX_ATTEMPTS = 3;

    private static boolean scheduled = false;
    private static boolean running = false;
    private static long lastRecordElapsed = 0;
    private static String lastRecordKey = "";

    private ResumeMedia() { }

    public static boolean enabled(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(PREF_ENABLED, true);
    }

    /**
     * Grava o retrato da midia atual (chamado pelo servico a cada mudanca
     * de metadados/estado, com throttle de 4 s; mudanca de faixa ou de
     * play/pause grava na hora).
     */
    public static void record(Context ctx) {
        String pkg = State.mediaPackage;
        String title = State.title;
        if (pkg == null || pkg.length() == 0 || title == null
                || title.length() == 0) return;
        if (pkg.equals(ctx.getPackageName())) return;
        String key = pkg + "|" + title + "|" + State.playing;
        long now = SystemClock.elapsedRealtime();
        if (key.equals(lastRecordKey) && now - lastRecordElapsed < 4000) return;
        lastRecordKey = key;
        lastRecordElapsed = now;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(PREF_PKG, pkg)
                .putString(PREF_TITLE, title)
                .putString(PREF_ARTIST, State.artist)
                .putLong(PREF_POS, State.currentPositionMs())
                .putLong(PREF_DUR, State.durationMs)
                .apply();
    }

    /** Agenda a retomada uma vez por boot/processo, ao subir a home. */
    public static void scheduleOnHomeStart(final Context ctx) {
        if (scheduled || running) return;
        if (!enabled(ctx)) return;
        SharedPreferences prefs =
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String pkg = prefs.getString(PREF_PKG, "");
        if (pkg == null || pkg.length() == 0) return;
        int boot = bootCount(ctx);
        if (boot > 0 && prefs.getInt(PREF_DONE_BOOT, -1) == boot) return;
        scheduled = true;
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                scheduled = false;
                start(ctx.getApplicationContext());
            }
        }, FIRST_DELAY_MS);
        Log.i(TAG, "retomada agendada para " + pkg);
    }

    private static int bootCount(Context ctx) {
        try {
            return Settings.Global.getInt(
                    ctx.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (Exception e) {
            return -1;
        }
    }

    private static void start(final Context ctx) {
        if (running || !enabled(ctx)) return;
        final SharedPreferences prefs =
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final String pkg = prefs.getString(PREF_PKG, "");
        if (pkg == null || pkg.length() == 0) return;
        running = true;
        final Handler handler = new Handler(Looper.getMainLooper());
        attempt(ctx, prefs, pkg, 1, handler);
    }

    /**
     * Uma tentativa por vez, espacada. Ordem: sessao viva -> seek+play;
     * sem sessao -> botao de midia ao pacote; ainda sem -> abre o app.
     */
    private static void attempt(final Context ctx, final SharedPreferences prefs,
                                final String pkg, final int n,
                                final Handler handler) {
        if (!enabled(ctx)) { finish(ctx, prefs); return; }
        if (State.playing && pkg.equals(State.mediaPackage)) {
            Log.i(TAG, "ja tocando: " + State.title);
            finish(ctx, prefs);
            return;
        }
        MediaController target = findController(ctx, pkg);
        if (target != null) {
            pauseOthers(ctx, pkg);
            maybeSeek(prefs, target);
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    MediaController t = findController(ctx, pkg);
                    if (t != null) {
                        try { t.getTransportControls().play(); }
                        catch (Exception ignored) { }
                        Log.i(TAG, "play na sessao de " + pkg
                                + " (tentativa " + n + ")");
                    }
                    verify(ctx, prefs, pkg, n, handler);
                }
            }, STEP_MS);
            return;
        }
        if (n == 1) {
            // Sem sessao: botao de midia direcionado ressuscita muitos
            // players sem abrir a tela deles por cima da home.
            dispatchMediaPlay(ctx, pkg);
            Log.i(TAG, "media button play -> " + pkg);
        } else if (n == 2) {
            // Ainda sem sessao: abre o app (ele restaura a propria fila/
            // posicao) e a proxima tentativa da o play e volta pra home.
            launchApp(ctx, pkg);
            Log.i(TAG, "abrindo " + pkg + " para retomar");
        }
        verify(ctx, prefs, pkg, n, handler);
    }

    private static void verify(final Context ctx, final SharedPreferences prefs,
                               final String pkg, final int n,
                               final Handler handler) {
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (State.playing && pkg.equals(State.mediaPackage)) {
                    Log.i(TAG, "retomado: " + State.title + " em "
                            + State.currentPositionMs() + "ms");
                    goHome(ctx);
                    finish(ctx, prefs);
                } else if (n >= MAX_ATTEMPTS) {
                    Log.w(TAG, "retomada nao confirmada apos "
                            + MAX_ATTEMPTS + " tentativas (" + pkg + ")");
                    goHome(ctx);
                    finish(ctx, prefs);
                } else {
                    attempt(ctx, prefs, pkg, n + 1, handler);
                }
            }
        }, STEP_MS);
    }

    private static void finish(Context ctx, SharedPreferences prefs) {
        running = false;
        int boot = bootCount(ctx);
        if (boot > 0) prefs.edit().putInt(PREF_DONE_BOOT, boot).apply();
    }

    /** Seek so se for a mesma faixa e a posicao estiver longe da salva. */
    private static void maybeSeek(SharedPreferences prefs, MediaController target) {
        try {
            MediaMetadata md = target.getMetadata();
            String title = md == null ? null
                    : md.getString(MediaMetadata.METADATA_KEY_TITLE);
            String savedTitle = prefs.getString(PREF_TITLE, "");
            long savedPos = prefs.getLong(PREF_POS, 0);
            long savedDur = prefs.getLong(PREF_DUR, 0);
            if (title == null || !title.equals(savedTitle)) return;
            if (savedPos < 5000) return;
            if (savedDur > 0 && savedPos > savedDur - 5000) return;
            PlaybackState ps = target.getPlaybackState();
            long pos = ps == null ? 0 : Math.max(0, ps.getPosition());
            if (Math.abs(pos - savedPos) > 15000) {
                target.getTransportControls().seekTo(savedPos);
                Log.i(TAG, "seek de retomada -> " + savedPos + "ms");
            }
        } catch (Exception ignored) { }
    }

    /** Arbitragem: pausa qualquer outro app tocando (um pause por app). */
    private static void pauseOthers(Context ctx, String targetPkg) {
        for (MediaController c : activeSessions(ctx)) {
            if (targetPkg.equals(c.getPackageName())) continue;
            PlaybackState ps = c.getPlaybackState();
            if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) {
                try {
                    c.getTransportControls().pause();
                    Log.i(TAG, "arbitragem: pausando " + c.getPackageName());
                } catch (Exception ignored) { }
            }
        }
    }

    private static MediaController findController(Context ctx, String pkg) {
        for (MediaController c : activeSessions(ctx)) {
            if (pkg.equals(c.getPackageName())) return c;
        }
        return null;
    }

    private static List<MediaController> activeSessions(Context ctx) {
        try {
            MediaSessionManager msm = (MediaSessionManager)
                    ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            ComponentName cn = new ComponentName(ctx, MediaBridgeService.class);
            List<MediaController> list = msm.getActiveSessions(cn);
            if (list != null) return list;
        } catch (Exception e) {
            Log.w(TAG, "sessoes: " + e.getMessage());
        }
        return java.util.Collections.emptyList();
    }

    private static void dispatchMediaPlay(Context ctx, String pkg) {
        try {
            KeyEvent down = new KeyEvent(KeyEvent.ACTION_DOWN,
                    KeyEvent.KEYCODE_MEDIA_PLAY);
            KeyEvent up = new KeyEvent(KeyEvent.ACTION_UP,
                    KeyEvent.KEYCODE_MEDIA_PLAY);
            Intent i1 = new Intent(Intent.ACTION_MEDIA_BUTTON);
            i1.setPackage(pkg);
            i1.putExtra(Intent.EXTRA_KEY_EVENT, down);
            ctx.sendBroadcast(i1);
            Intent i2 = new Intent(Intent.ACTION_MEDIA_BUTTON);
            i2.setPackage(pkg);
            i2.putExtra(Intent.EXTRA_KEY_EVENT, up);
            ctx.sendBroadcast(i2);
        } catch (Exception e) {
            Log.w(TAG, "media button: " + e.getMessage());
        }
    }

    private static void launchApp(Context ctx, String pkg) {
        try {
            Intent intent = ctx.getPackageManager()
                    .getLaunchIntentForPackage(pkg);
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(intent);
            }
        } catch (Exception e) {
            Log.w(TAG, "abrir " + pkg + ": " + e.getMessage());
        }
    }

    /** Volta pra home depois de abrir o app pra retomar. */
    private static void goHome(Context ctx) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.setPackage(ctx.getPackageName());
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(home);
        } catch (Exception ignored) { }
    }
}
