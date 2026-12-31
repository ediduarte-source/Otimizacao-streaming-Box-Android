package com.apm888.launcher.v3;

import android.app.ActivityOptions;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.util.Log;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Dock Lateral Esquerda (80dp) + Barra Superior (46dp) + Lancamento Freeform Real (windowingMode=5).
 * Redimensiona os apps exatamente para o retangulo (dockPx, topBarPx, screenW, screenH)
 * sem wm overscan, eliminando qualquer margem preta duplicada ou sobreposicao!
 */
public class DockOverlayService extends Service {

    public static final String ACTION_SHOW = "com.apm888.launcher.v3.OVERLAY_SHOW";
    public static final String ACTION_HIDE = "com.apm888.launcher.v3.OVERLAY_HIDE";
    public static final String ACTION_KEYBOARD = "com.apm888.launcher.v3.OVERLAY_KEYBOARD";
    public static final String ACTION_LAST_APP = "com.apm888.launcher.v3.OVERLAY_LAST_APP";

    /**
     * Slot "ultimo app" da dock (v3.9.0): chamado pelo servico de
     * acessibilidade a cada varredura de janela em foco. Se o app em foco
     * nao e fixo da barra e mudou o slot, atualiza a dock na tela.
     */
    public static void noteForegroundApp(Context ctx, String pkg) {
        if (ctx == null || pkg == null) return;
        if (!LastAppSlot.noteForegroundApp(ctx, pkg)) return;
        sCustomPkgStatic = LastAppSlot.currentPkg(ctx);
        sCustomLabelStatic = LastAppSlot.currentLabel(ctx);
        Log.i("DockOverlay", "Slot ultimo app -> " + sCustomPkgStatic);
        if (!sOverlayAttached) return;
        Intent i = new Intent(ctx, DockOverlayService.class);
        i.setAction(ACTION_LAST_APP);
        i.putExtra(EXTRA_ACTIVE_PKG, pkg);
        try { ctx.startService(i); } catch (Throwable ignored) {}
    }
    public static final String EXTRA_KEYBOARD_VISIBLE = "keyboard_visible";
    private static volatile boolean sKeyboardVisible = false;

    /** Teclado (IME) abre em largura total: o dock cobriria a 1a coluna de teclas.
     *  Enquanto o teclado estiver visivel, o dock some e volta ao fechar. */
    public static void setKeyboardVisible(Context ctx, boolean visible) {
        setKeyboardVisible(ctx, visible, null);
    }

    public static void setKeyboardVisible(Context ctx, boolean visible, String activePkg) {
        if (ctx == null) return;
        sKeyboardVisible = visible;
        Intent i = new Intent(ctx, DockOverlayService.class);
        i.setAction(ACTION_KEYBOARD);
        i.putExtra(EXTRA_KEYBOARD_VISIBLE, visible);
        if (activePkg != null) i.putExtra(EXTRA_ACTIVE_PKG, activePkg);
        try { ctx.startService(i); } catch (Throwable ignored) {}
    }
    public static final String EXTRA_FORCE_HIDE = "force_hide";

    private static volatile boolean sInFullscreenMode = false;

    // Espelhos estaticos do estado do overlay, p/ o servico de acessibilidade
    // detectar app em tela cheia atras da dock (ex.: Spotify aberto fora do
    // launcher ou apos transicao de login) e reemoldurar automaticamente.
    private static volatile boolean sOverlayAttached = false;
    private static volatile String sCustomPkgStatic = null;
    private static volatile String sCustomLabelStatic = null;
    private static volatile boolean sNightModeStatic = true;
    private static volatile String sLastEnforcePkg = null;
    private static volatile long sLastEnforceMs = 0L;

    /**
     * Se o app em foco esta em tela cheia (left=0) mas a dock/barra estao
     * visiveis, o conteudo fica cortado atras da dock. Reemoldura o app no
     * retangulo de conteudo. Retorna true se tentou reemoldurar.
     */
    public static boolean isOverlayAttached() {
        return sOverlayAttached;
    }

    /** Apos update do APK o overlay morre: reanexa dock/barra sobre o app
     *  em foco (exceto Home ou tela cheia intencional via botao Full). */
    public static void ensureOverlayAttached(Context ctx, String focusedPkg) {
        if (ctx == null || focusedPkg == null || PKG_HOME.equals(focusedPkg)) return;
        if (focusedPkg.startsWith("com.android.systemui")
                || focusedPkg.contains("inputmethod")
                || focusedPkg.contains("launcher")) return;
        if (sOverlayAttached || sInFullscreenMode) return;
        setKeyboardVisible(ctx, sKeyboardVisible, focusedPkg);
    }

    /** Relanca emoldurado preservando atalho fixado/tema atuais da dock. */
    public static boolean launchFramedWithSavedChrome(Context ctx, String pkg) {
        return launchAppInFrame(ctx, pkg, null, "App",
                sCustomPkgStatic, sCustomLabelStatic, sNightModeStatic);
    }

    public static boolean enforceFrameIfNeeded(Context ctx, String pkg, Rect winBounds) {
        if (ctx == null || pkg == null || winBounds == null) return false;
        if (!sOverlayAttached || sInFullscreenMode || sKeyboardVisible) return false;
        if (PKG_HOME.equals(pkg) || pkg.startsWith("com.android.systemui")
                || pkg.contains("inputmethod") || pkg.contains("launcher")) return false;
        Rect content = getContentBoundsPx(ctx);
        // Ja emoldurado: a janela freeform reporta bounds com o decor
        // (left~51, largura~922 nesta tela), nao o retangulo de conteudo.
        // Tela cheia de verdade e left~0 com largura ~total.
        if (winBounds.left >= 40) return false;
        // So corrige janela praticamente cheia; dialogos/popups ficam em paz.
        WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        Point size = new Point(1024, 600);
        if (wm != null && wm.getDefaultDisplay() != null) wm.getDefaultDisplay().getRealSize(size);
        if (winBounds.width() < size.x * 0.95f) return false;
        long now = android.os.SystemClock.elapsedRealtime();
        if (pkg.equals(sLastEnforcePkg) && now - sLastEnforceMs < 20000L) return false;
        sLastEnforcePkg = pkg;
        sLastEnforceMs = now;
        Log.i("DockOverlay", "App " + pkg + " em tela cheia atras da dock " + winBounds
                + "; reemoldurando para " + content);
        return launchAppInFrame(ctx, pkg, null, "App",
                sCustomPkgStatic, sCustomLabelStatic, sNightModeStatic);
    }

    // Geracao do lancamento freeform mais recente: invalida reaplicacoes de bounds
    // agendadas quando o usuario clica em outro atalho, volta pra Home ou tela cheia.
    private static volatile int sLaunchGeneration = 0;

    private static void cancelPendingBoundsReapply() {
        sLaunchGeneration++;
    }

    public static final String EXTRA_ACTIVE_PKG = "active_pkg";
    public static final String EXTRA_CUSTOM_PKG = "custom_pkg";
    public static final String EXTRA_CUSTOM_LABEL = "custom_label";
    public static final String EXTRA_NIGHT_MODE = "night_mode";
    public static final String EXTRA_IN_APPS_DRAWER = "in_apps_drawer";

    public static final int DOCK_WIDTH_DP = 80;
    public static final int TOP_BAR_HEIGHT_DP = 48;
    private static final int WINDOWING_MODE_FULLSCREEN = 1;
    private static final int WINDOWING_MODE_FREEFORM = 5;

    private static final String PKG_HOME = "com.apm888.launcher.v3";
    private static final String PKG_WAZE = "com.waze";
    private static final String PKG_MAPS = "com.google.android.apps.maps";
    private static final String PKG_RADAR_FREE = "com.vialsoft.radarbot_free";
    private static final String PKG_RADAR_PRO = "com.vialsoft.radarbot";
    private static final String PKG_APPLE_MUSIC = "com.apple.android.music";
    private static final String PKG_AMAZON_MUSIC = "com.amazon.mp3";
    private static final String PKG_YOUTUBE = "com.google.android.youtube";
    private static final String PKG_ZLINK = "com.zjinnova.zlink";

    private WindowManager mWindowManager;
    private LinearLayout mDockView;
    private LinearLayout mTopBarView;
    private TextView mFullscreenPillView;
    private boolean mAttached = false;
    private boolean mFullscreenAttached = false;

    // ---- Tokens da nova home (mesmos da MainActivity): 1 acento + cores semanticas ----
    private static final int COLOR_ACCENT = 0xFF38BDF8;
    private static final int COLOR_OK = 0xFF34D399;
    private static final int COLOR_WARN = 0xFFFBBF24;
    private static final int COLOR_TEXT = 0xFFE2E8F0;
    private static final int COLOR_TEXT_DIM = 0xFF94A3B8;

    private LinearLayout mBtnHome;
    private LinearLayout mBtnWaze;
    private LinearLayout mBtnMusic;
    private LinearLayout mBtnYoutube;
    private LinearLayout mBtnCustomWrap;
    private ImageView mBtnCustomIcon;
    private String mCustomIconPkg = null;
    private TextView mBtnCustomLabel;
    private LinearLayout mBtnApps;

    private TextView mClockText;
    private TextView mDateText;
    private TextView mNetBadge;
    private TextView mRadarBadge;
    private TextView mThemeBtn;

    private String mActivePkg = PKG_HOME;
    // Slot "ultimo app" (v3.9.0); padrao inicial YouTube Music.
    private String mCustomPkg = LastAppSlot.PKG_YT_MUSIC;
    private String mCustomLabel = "YT Music";
    private boolean mNightMode = true;
    private boolean mInAppsDrawer = false;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat mTimeFmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat mDateFmt = new SimpleDateFormat("EEE, dd MMM", new Locale("pt", "BR"));

    private final Runnable mTick = new Runnable() {
        @Override
        public void run() {
            if (mAttached) {
                updateTopBarInfo();
                mHandler.postDelayed(this, 3000);
            }
        }
    };

    public static Rect getContentBoundsPx(Context ctx) {
        WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        Point size = new Point(1024, 600);
        if (wm != null) {
            Display d = wm.getDefaultDisplay();
            if (d != null) {
                d.getRealSize(size);
            }
        }
        int dockPx = (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, DOCK_WIDTH_DP, ctx.getResources().getDisplayMetrics());
        int topPx = (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, TOP_BAR_HEIGHT_DP, ctx.getResources().getDisplayMetrics());
        // No Android 9 Freeform, a barra de titulo nativa (DecorCaptionView) tem ~42dp.
        // Subindo o topo da janela em 42dp, ela fica 100% oculta atras da nossa barra superior (46dp)
        // e o conteudo util do Waze/YouTube/Music comeca exatamente colado abaixo da barra!
        int captionPx = (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 42, ctx.getResources().getDisplayMetrics());
        int launchTop = Math.max(0, topPx - captionPx);
        return new Rect(dockPx, launchTop, Math.max(dockPx + 320, size.x), Math.max(topPx + 200, size.y));
    }

    public static void show(Context ctx, String activePkg, String customPkg,
                            String customLabel, boolean nightMode, boolean inAppsDrawer) {
        if (ctx == null) return;
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(ctx)) {
            return;
        }
        sCustomPkgStatic = customPkg;
        sCustomLabelStatic = customLabel;
        sNightModeStatic = nightMode;
        Intent i = new Intent(ctx, DockOverlayService.class);
        i.setAction(ACTION_SHOW);
        i.putExtra(EXTRA_ACTIVE_PKG, activePkg != null ? activePkg : PKG_HOME);
        i.putExtra(EXTRA_CUSTOM_PKG, customPkg != null ? customPkg : PKG_RADAR_FREE);
        i.putExtra(EXTRA_CUSTOM_LABEL, customLabel != null ? customLabel : "RadarBot");
        i.putExtra(EXTRA_NIGHT_MODE, nightMode);
        i.putExtra(EXTRA_IN_APPS_DRAWER, inAppsDrawer);
        try {
            ctx.startService(i);
        } catch (Throwable ignored) {
        }
    }

    public static void hide(Context ctx) {
        if (ctx == null) return;
        if (sInFullscreenMode) return;
        cancelPendingBoundsReapply();
        Intent i = new Intent(ctx, DockOverlayService.class);
        i.setAction(ACTION_HIDE);
        try {
            ctx.startService(i);
        } catch (Throwable ignored) {
        }
    }

    public static void forceHide(Context ctx) {
        if (ctx == null) return;
        cancelPendingBoundsReapply();
        sInFullscreenMode = false;
        Intent i = new Intent(ctx, DockOverlayService.class);
        i.setAction(ACTION_HIDE);
        i.putExtra(EXTRA_FORCE_HIDE, true);
        try {
            ctx.startService(i);
        } catch (Throwable ignored) {
        }
    }

    public static boolean launchAppInFrame(Context ctx, String primaryPkg, String fallbackPkg,
                                           String label, String customPkg, String customLabel,
                                           boolean nightMode) {
        return launchAppInCustomBounds(ctx, primaryPkg, fallbackPkg, label,
                getContentBoundsPx(ctx), customPkg, customLabel, nightMode);
    }

    public static boolean launchAppInCustomBounds(Context ctx, String primaryPkg, String fallbackPkg,
                                                  String label, Rect bounds, String customPkg,
                                                  String customLabel, boolean nightMode) {
        return launchAppWithMode(ctx, primaryPkg, fallbackPkg, label, bounds,
                WINDOWING_MODE_FREEFORM, true, customPkg, customLabel, nightMode);
    }

    public static boolean launchAppFullscreen(Context ctx, String pkg, String label) {
        WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        Point size = new Point(1024, 600);
        if (wm != null) {
            Display d = wm.getDefaultDisplay();
            if (d != null) d.getRealSize(size);
        }
        Rect full = new Rect(0, 0, size.x, size.y);
        return launchAppWithMode(ctx, pkg, null, label, full,
                WINDOWING_MODE_FULLSCREEN, false, null, null, true);
    }

    private static boolean launchAppWithMode(Context ctx, String primaryPkg, String fallbackPkg,
                                             String label, Rect bounds, int windowingMode,
                                             boolean showChrome, String customPkg,
                                             String customLabel, boolean nightMode) {
        return launchAppWithMode(ctx, primaryPkg, fallbackPkg, label, bounds, windowingMode,
                showChrome, customPkg, customLabel, nightMode, false);
    }

    private static boolean launchAppWithMode(final Context ctx, final String primaryPkg,
                                             final String fallbackPkg, final String label,
                                             final Rect bounds, final int windowingMode,
                                             final boolean showChrome, final String customPkg,
                                             final String customLabel, final boolean nightMode,
                                             final boolean isBoundsReapply) {
        if (!isBoundsReapply) {
            // Novo clique do usuario: cancela reaplicacoes pendentes do clique anterior.
            sLaunchGeneration++;
        }
        final int generation = sLaunchGeneration;
        String target = isInstalled(ctx, primaryPkg) ? primaryPkg
                : (isInstalled(ctx, fallbackPkg) ? fallbackPkg : null);
        if (target == null) {
            Toast.makeText(ctx, label + " não está instalado na box.", Toast.LENGTH_SHORT).show();
            return false;
        }
        Intent intent = ctx.getPackageManager().getLaunchIntentForPackage(target);
        if (intent == null) {
            Toast.makeText(ctx, "Não foi possível abrir " + label, Toast.LENGTH_SHORT).show();
            return false;
        }
        if (windowingMode == WINDOWING_MODE_FREEFORM) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT);
        } else {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }

        if (showChrome) {
            show(ctx, target, customPkg, customLabel, nightMode, false);
        }

        try {
            ActivityOptions opts = ActivityOptions.makeBasic();
            if (Build.VERSION.SDK_INT >= 24 && bounds != null) {
                opts.setLaunchBounds(bounds);
            }
            try {
                Method setWinMode = ActivityOptions.class.getMethod("setLaunchWindowingMode", int.class);
                setWinMode.invoke(opts, windowingMode);
            } catch (Throwable ignored) {
            }
            Bundle bundle = opts.toBundle();
            if (bundle == null) bundle = new Bundle();
            bundle.putInt("android.activity.windowingMode", windowingMode);
            if (bounds != null) {
                bundle.putParcelable("android.activity.launchBounds", bounds);
            }
            ctx.startActivity(intent, bundle);
            if (!isBoundsReapply && windowingMode == WINDOWING_MODE_FREEFORM) {
                scheduleBoundsReapply(ctx, primaryPkg, fallbackPkg, label, bounds,
                        customPkg, customLabel, nightMode, generation);
            }
            return true;
        } catch (Throwable t) {
            try {
                ctx.startActivity(intent);
                if (!isBoundsReapply && windowingMode == WINDOWING_MODE_FREEFORM) {
                    scheduleBoundsReapply(ctx, primaryPkg, fallbackPkg, label, bounds,
                            customPkg, customLabel, nightMode, generation);
                }
                return true;
            } catch (Throwable t2) {
                Toast.makeText(ctx, "Erro ao abrir " + label, Toast.LENGTH_SHORT).show();
                return false;
            }
        }
    }

    /**
     * No Android 9, os launchBounds so sao aplicados na criacao da task: se o app ja
     * estava rodando (ex.: Waze em tela cheia vindo do auto-start), o 1o clique na dock
     * apenas traz a task existente pra frente mantendo os bounds antigos (x=0, atras da
     * dock) e so o 2o clique redimensiona. Reaplicamos o mesmo lancamento apos a task
     * assentar, automatizando esse 2o clique para o app ja nascer no retangulo certo.
     */
    private static void scheduleBoundsReapply(final Context ctx, final String primaryPkg,
                                              final String fallbackPkg, final String label,
                                              final Rect bounds, final String customPkg,
                                              final String customLabel, final boolean nightMode,
                                              final int generation) {
        final Context appCtx = ctx.getApplicationContext();
        Handler handler = new Handler(Looper.getMainLooper());
        long[] delaysMs = {700L, 1800L};
        for (final long delay : delaysMs) {
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (generation != sLaunchGeneration || sInFullscreenMode) return;
                    launchAppWithMode(appCtx, primaryPkg, fallbackPkg, label, bounds,
                            WINDOWING_MODE_FREEFORM, true, customPkg, customLabel, nightMode, true);
                }
            }, delay);
        }
    }

    private static boolean isInstalled(Context ctx, String pkg) {
        if (pkg == null) return false;
        try {
            ctx.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mWindowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        String action = intent.getAction();
        if (ACTION_HIDE.equals(action)) {
            if (sInFullscreenMode && !intent.getBooleanExtra(EXTRA_FORCE_HIDE, false)) {
                return START_NOT_STICKY;
            }
            sInFullscreenMode = false;
            detachOverlays();
            detachFullscreenPill();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_KEYBOARD.equals(action)) {
            sKeyboardVisible = intent.getBooleanExtra(EXTRA_KEYBOARD_VISIBLE, false);
            String ap = intent.getStringExtra(EXTRA_ACTIVE_PKG);
            if (ap != null && !ap.isEmpty() && !PKG_HOME.equals(ap)) mActivePkg = ap;
            // Apos update do APK o servico morre e o overlay some: reanexa aqui
            // (dock ja nasce oculto se o teclado estiver aberto).
            if (!mAttached && !sInFullscreenMode && !PKG_HOME.equals(mActivePkg)) {
                attachOverlaysIfNeeded();
                updateHighlightsAndTheme();
                updateTopBarInfo();
                mHandler.removeCallbacks(mTick);
                mHandler.post(mTick);
            }
            if (mDockView != null) {
                mDockView.setVisibility(sKeyboardVisible ? View.GONE : View.VISIBLE);
            }
            return START_NOT_STICKY;
        }
        if (ACTION_LAST_APP.equals(action)) {
            // Slot mudou com a dock na tela: so atualiza icone/rotulo/destaque,
            // sem reanexar overlay nem mexer no app em foco.
            String ap = intent.getStringExtra(EXTRA_ACTIVE_PKG);
            if (ap != null && !ap.isEmpty()) mActivePkg = ap;
            mCustomPkg = LastAppSlot.currentPkg(this);
            mCustomLabel = LastAppSlot.currentLabel(this);
            sCustomPkgStatic = mCustomPkg;
            sCustomLabelStatic = mCustomLabel;
            if (mAttached) updateHighlightsAndTheme();
            return START_NOT_STICKY;
        }
        if (ACTION_SHOW.equals(action)) {
            sInFullscreenMode = false;
            detachFullscreenPill();
            String ap = intent.getStringExtra(EXTRA_ACTIVE_PKG);
            if (ap != null) mActivePkg = ap;
            // Fonte da verdade do slot e o historico persistido (ultimo app),
            // nao o extra de quem lancou (pode estar velho).
            mCustomPkg = LastAppSlot.currentPkg(this);
            mCustomLabel = LastAppSlot.currentLabel(this);
            mNightMode = intent.getBooleanExtra(EXTRA_NIGHT_MODE, mNightMode);
            mInAppsDrawer = intent.getBooleanExtra(EXTRA_IN_APPS_DRAWER, false);
            sCustomPkgStatic = mCustomPkg;
            sCustomLabelStatic = mCustomLabel;
            sNightModeStatic = mNightMode;

            attachOverlaysIfNeeded();
            updateHighlightsAndTheme();
            updateTopBarInfo();
            mHandler.removeCallbacks(mTick);
            mHandler.post(mTick);
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        mHandler.removeCallbacks(mTick);
        detachOverlays();
        detachFullscreenPill();
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private GradientDrawable roundedBg(int color, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) {
            gd.setStroke(dp(strokeDp), strokeColor);
        }
        return gd;
    }

    /** Fundo arredondado com ripple (mesmo da nova home): feedback imediato de toque. */
    private Drawable touchBg(int color, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable content = roundedBg(color, radiusDp, strokeColor, strokeDp);
        GradientDrawable mask = roundedBg(Color.WHITE, radiusDp, 0, 0);
        return new RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), content, mask);
    }

    private void makeTouchable(View v, String contentDescription) {
        v.setClickable(true);
        v.setFocusable(true);
        v.setContentDescription(contentDescription);
    }

    /** Icone vetorial tingido (res/drawable/ic_*.xml), sem glifo/emoji. */
    private ImageView makeIcon(int resId, int sizeDp, int tintColor) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(resId);
        iv.setColorFilter(tintColor);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return iv;
    }

    /** Icone composto a esquerda de um TextView (pills), tingido na cor do texto. */
    private void setPillIcon(TextView tv, int resId, int tintColor) {
        Drawable d = getResources().getDrawable(resId).mutate();
        d.setTint(tintColor);
        int sz = dp(20);
        d.setBounds(0, 0, sz, sz);
        tv.setCompoundDrawables(d, null, null, null);
        tv.setCompoundDrawablePadding(dp(6));
    }

    private void attachOverlaysIfNeeded() {
        if (mAttached || mWindowManager == null) return;
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) return;

        int overlayType = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        int commonFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;

        Point screen = new Point(1024, 600);
        Display d = mWindowManager.getDefaultDisplay();
        if (d != null) d.getRealSize(screen);

        int dockW = dp(DOCK_WIDTH_DP);
        int topH = dp(TOP_BAR_HEIGHT_DP);

        buildDockView();
        buildTopBarView();

        WindowManager.LayoutParams dockParams = new WindowManager.LayoutParams(
                dockW,
                screen.y,
                overlayType,
                commonFlags,
                PixelFormat.TRANSLUCENT);
        dockParams.gravity = Gravity.TOP | Gravity.START;
        dockParams.x = 0;
        dockParams.y = 0;

        WindowManager.LayoutParams topParams = new WindowManager.LayoutParams(
                Math.max(320, screen.x - dockW),
                topH,
                overlayType,
                commonFlags,
                PixelFormat.TRANSLUCENT);
        topParams.gravity = Gravity.TOP | Gravity.START;
        topParams.x = dockW;
        topParams.y = 0;

        try {
            mDockView.setVisibility(sKeyboardVisible ? View.GONE : View.VISIBLE);
            mWindowManager.addView(mDockView, dockParams);
            mWindowManager.addView(mTopBarView, topParams);
            mAttached = true;
            sOverlayAttached = true;
            sCustomPkgStatic = mCustomPkg;
            sCustomLabelStatic = mCustomLabel;
            sNightModeStatic = mNightMode;
        } catch (Throwable ignored) {
            detachOverlays();
        }
    }

    private void detachOverlays() {
        mHandler.removeCallbacks(mTick);
        if (mWindowManager != null) {
            if (mDockView != null) {
                try {
                    mWindowManager.removeViewImmediate(mDockView);
                } catch (Throwable ignored) {
                }
                mDockView = null;
            }
            if (mTopBarView != null) {
                try {
                    mWindowManager.removeViewImmediate(mTopBarView);
                } catch (Throwable ignored) {
                }
                mTopBarView = null;
            }
        }
        mAttached = false;
        sOverlayAttached = false;
    }

    private void enterFullscreenForActiveApp() {
        final String target = mActivePkg;
        if (target == null || target.isEmpty() || PKG_HOME.equals(target)) return;

        cancelPendingBoundsReapply();
        sInFullscreenMode = true;
        detachOverlays();
        attachFullscreenPill();

        // Tocar na dock (x < 102px) faz o TaskTapPointerEventListener do Android 9
        // trazer a Home por baixo para frente; trazemos o app ativo de volta ao topo
        // antes de acionar android:id/maximize_window para expandir em 100% tela cheia!
        try {
            Intent bringFront = getPackageManager().getLaunchIntentForPackage(target);
            if (bringFront != null) {
                bringFront.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(bringFront);
            }
        } catch (Throwable ignored) {
        }

        mHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                boolean maximized = RadarDismissService.maximizeActiveWindow();
                if (!maximized) {
                    launchAppFullscreen(DockOverlayService.this, target, "App");
                }
            }
        }, 280L);

        Toast.makeText(this, "Tela cheia (toque em ⤡ para restaurar a dock)",
                Toast.LENGTH_SHORT).show();
    }

    private void attachFullscreenPill() {
        if (mFullscreenAttached || mWindowManager == null) return;
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) return;

        int overlayType = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;

        mFullscreenPillView = new TextView(this);
        mFullscreenPillView.setText("⤡");
        mFullscreenPillView.setTextColor(Color.WHITE);
        mFullscreenPillView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        mFullscreenPillView.setTypeface(Typeface.DEFAULT_BOLD);
        mFullscreenPillView.setGravity(Gravity.CENTER);
        mFullscreenPillView.setAlpha(0.62f);
        mFullscreenPillView.setBackground(roundedBg(0xCC0B1120, 20, 0x9938BDF8, 1));

        final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                dp(40),
                dp(40),
                overlayType,
                flags,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = dp(6);
        lp.y = dp(210);

        mFullscreenPillView.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY;
            private float downRawX, downRawY;
            private long downTime;
            private boolean dragged;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = lp.x;
                        startY = lp.y;
                        downRawX = event.getRawX();
                        downRawY = event.getRawY();
                        downTime = android.os.SystemClock.elapsedRealtime();
                        dragged = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (event.getRawX() - downRawX);
                        int dy = (int) (event.getRawY() - downRawY);
                        if (Math.abs(dx) > dp(8) || Math.abs(dy) > dp(8)) {
                            dragged = true;
                        }
                        if (dragged && mWindowManager != null && mFullscreenPillView != null) {
                            lp.x = Math.max(0, startX + dx);
                            lp.y = Math.max(0, startY + dy);
                            try {
                                mWindowManager.updateViewLayout(mFullscreenPillView, lp);
                            } catch (Throwable ignored) {
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragged) {
                            final boolean goHome = (android.os.SystemClock.elapsedRealtime() - downTime) >= 600L;
                            sInFullscreenMode = false;
                            detachFullscreenPill();
                            final String pkgToRestore = mActivePkg;
                            Runnable afterReset = new Runnable() {
                                @Override
                                public void run() {
                                    if (goHome) {
                                        openHome(false);
                                    } else {
                                        launchAppInFrame(DockOverlayService.this, pkgToRestore, null, "App",
                                                mCustomPkg, mCustomLabel, mNightMode);
                                    }
                                }
                            };
                            if (!RadarDismissService.resetFullscreenTaskViaRecents(afterReset)) {
                                afterReset.run();
                            }
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });

        try {
            mWindowManager.addView(mFullscreenPillView, lp);
            mFullscreenAttached = true;
        } catch (Throwable ignored) {
            mFullscreenPillView = null;
            mFullscreenAttached = false;
        }
    }

    private void detachFullscreenPill() {
        if (mWindowManager != null && mFullscreenPillView != null) {
            try {
                mWindowManager.removeViewImmediate(mFullscreenPillView);
            } catch (Throwable ignored) {
            }
            mFullscreenPillView = null;
        }
        mFullscreenAttached = false;
    }

    private void buildDockView() {
        mDockView = new LinearLayout(this);
        mDockView.setOrientation(LinearLayout.VERTICAL);
        mDockView.setGravity(Gravity.CENTER_HORIZONTAL);
        mDockView.setPadding(dp(6), dp(8), dp(6), dp(8));

        mBtnHome = makeDockBtn(R.drawable.ic_home, "Home", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openHome(false);
            }
        });
        mBtnWaze = makeDockBtn(R.drawable.ic_navigation, PKG_WAZE, PKG_MAPS, "Waze", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchAppInFrame(DockOverlayService.this, PKG_WAZE, PKG_MAPS, "Waze",
                        mCustomPkg, mCustomLabel, mNightMode);
            }
        });
        mBtnMusic = makeDockBtn(R.drawable.ic_music, PKG_APPLE_MUSIC, null, "Music", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchAppInFrame(DockOverlayService.this, PKG_APPLE_MUSIC, null, "Apple Music",
                        mCustomPkg, mCustomLabel, mNightMode);
            }
        });
        mBtnYoutube = makeDockBtn(R.drawable.ic_video, PKG_YOUTUBE, null, "YT Prem", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchAppInFrame(DockOverlayService.this, PKG_YOUTUBE, null, "YouTube",
                        mCustomPkg, mCustomLabel, mNightMode);
            }
        });

        mBtnCustomWrap = new LinearLayout(this);
        mBtnCustomWrap.setOrientation(LinearLayout.VERTICAL);
        mBtnCustomWrap.setGravity(Gravity.CENTER);
        mBtnCustomWrap.setPadding(dp(4), dp(6), dp(4), dp(6));
        LinearLayout.LayoutParams customLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        customLp.setMargins(0, dp(3), 0, dp(3));

        mBtnCustomIcon = new ImageView(this);
        mBtnCustomIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        mBtnCustomIcon.setLayoutParams(new LinearLayout.LayoutParams(dp(28), dp(28)));
        mBtnCustomWrap.addView(mBtnCustomIcon);
        refreshCustomSlotIcon();

        mBtnCustomLabel = new TextView(this);
        mBtnCustomLabel.setText(mCustomLabel);
        mBtnCustomLabel.setTextColor(COLOR_TEXT);
        mBtnCustomLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mBtnCustomLabel.setTypeface(Typeface.DEFAULT_BOLD);
        mBtnCustomLabel.setSingleLine(true);
        mBtnCustomLabel.setEllipsize(TextUtils.TruncateAt.END);
        mBtnCustomLabel.setGravity(Gravity.CENTER);
        mBtnCustomWrap.addView(mBtnCustomLabel);

        mBtnCustomWrap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // Abre o ultimo app usado, ja emoldurado na area de conteudo.
                launchAppInFrame(DockOverlayService.this, mCustomPkg, null, mCustomLabel,
                        mCustomPkg, mCustomLabel, mNightMode);
            }
        });
        mBtnCustomWrap.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                openHome(true);
                Toast.makeText(DockOverlayService.this,
                        "Este atalho mostra o ultimo app usado", Toast.LENGTH_SHORT).show();
                return true;
            }
        });
        makeTouchable(mBtnCustomWrap, "Ultimo app usado: " + mCustomLabel);
        mDockView.addView(mBtnCustomWrap, customLp);

        mBtnApps = makeDockBtn(R.drawable.ic_apps, "Apps", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openHome(true);
            }
        });
    }

    private LinearLayout makeDockBtn(int iconRes, String label, View.OnClickListener listener) {
        return makeDockBtn(iconRes, null, null, label, listener);
    }

    // Fixo da dock com icone real do app (v3.9.1): sem filtro de cor.
    private LinearLayout makeDockBtn(int iconRes, String pkg, String fallbackPkg,
                                     String label, View.OnClickListener listener) {
        LinearLayout btn = new LinearLayout(this);
        btn.setOrientation(LinearLayout.VERTICAL);
        btn.setGravity(Gravity.CENTER);
        ImageView icon = makeIcon(iconRes, 28, COLOR_TEXT);
        android.graphics.drawable.Drawable real = LastAppSlot.icon(this, pkg);
        if (real == null) real = LastAppSlot.icon(this, fallbackPkg);
        if (real != null) {
            icon.setImageDrawable(real);
            icon.setColorFilter(null);
            icon.setTag("real");
        }
        btn.addView(icon);
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(COLOR_TEXT);
        tv.setPadding(0, dp(3), 0, 0);
        btn.addView(tv);
        btn.setTag(new View[]{icon, tv});
        btn.setOnClickListener(listener);
        makeTouchable(btn, label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lp.setMargins(0, dp(3), 0, dp(3));
        mDockView.addView(btn, lp);
        return btn;
    }

    private void buildTopBarView() {
        // Mesmo visual da topbar enxuta da nova home (sem medidor de RAM: ele vive
        // no painel Apps). Full e tema, que so existem aqui, ganham o visual novo.
        mTopBarView = new LinearLayout(this);
        mTopBarView.setOrientation(LinearLayout.HORIZONTAL);
        mTopBarView.setGravity(Gravity.CENTER_VERTICAL);
        mTopBarView.setPadding(dp(14), dp(4), dp(14), dp(4));

        mClockText = new TextView(this);
        mClockText.setText("00:00");
        mClockText.setTextColor(Color.WHITE);
        mClockText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        mClockText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        mTopBarView.addView(mClockText);

        mDateText = new TextView(this);
        mDateText.setTextColor(COLOR_TEXT_DIM);
        mDateText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        mDateText.setPadding(dp(10), 0, dp(10), 0);
        mTopBarView.addView(mDateText);

        // Botao Tela Cheia logo apos a data (livre da barra de status e facil de alcancar!)
        TextView fullScreenBtn = makePill("Full", 0x14FFFFFF, COLOR_TEXT);
        setPillIcon(fullScreenBtn, R.drawable.ic_fullscreen, COLOR_TEXT);
        makeTouchable(fullScreenBtn, "Tela cheia");
        fullScreenBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                enterFullscreenForActiveApp();
            }
        });
        mTopBarView.addView(fullScreenBtn);

        mNetBadge = makePill("4G Claro", 0x2234D399, COLOR_OK);
        setPillIcon(mNetBadge, R.drawable.ic_signal, COLOR_OK);
        mTopBarView.addView(mNetBadge);

        mRadarBadge = makePill("Radar", 0x14FFFFFF, COLOR_TEXT);
        setPillIcon(mRadarBadge, R.drawable.ic_warning, COLOR_TEXT_DIM);
        makeTouchable(mRadarBadge, "Abrir RadarBot");
        mRadarBadge.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String target = isInstalled(DockOverlayService.this, PKG_RADAR_PRO)
                        ? PKG_RADAR_PRO : PKG_RADAR_FREE;
                launchAppInFrame(DockOverlayService.this, target, null, "RadarBot",
                        mCustomPkg, mCustomLabel, mNightMode);
            }
        });
        mTopBarView.addView(mRadarBadge);

        View spacer = new View(this);
        mTopBarView.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        mThemeBtn = makePill("Noite", 0x14FFFFFF, COLOR_TEXT);
        setPillIcon(mThemeBtn, R.drawable.ic_moon, COLOR_TEXT);
        makeTouchable(mThemeBtn, "Alternar tema dia e noite");
        mThemeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mNightMode = !mNightMode;
                getSharedPreferences("apm888_v3_prefs", MODE_PRIVATE)
                        .edit().putBoolean("night_mode", mNightMode).apply();
                updateHighlightsAndTheme();
            }
        });
        mTopBarView.addView(mThemeBtn);
    }

    private TextView makePill(String text, int bgColor, int textColor) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight(dp(40));
        tv.setPadding(dp(14), dp(6), dp(14), dp(6));
        tv.setBackground(touchBg(bgColor, 16, textColor & 0x55FFFFFF, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(3), 0, dp(3), 0);
        tv.setLayoutParams(lp);
        return tv;
    }

    /** Icone real do app do slot; estrela tingida so se o icone nao carregar. */
    private void refreshCustomSlotIcon() {
        if (mBtnCustomIcon == null) return;
        if (mCustomPkg != null && mCustomPkg.equals(mCustomIconPkg)) return;
        mCustomIconPkg = mCustomPkg;
        Drawable icon = LastAppSlot.icon(this, mCustomPkg);
        if (icon != null) {
            mBtnCustomIcon.setColorFilter(null);
            mBtnCustomIcon.setImageDrawable(icon);
        } else {
            mBtnCustomIcon.setImageResource(R.drawable.ic_star);
            mBtnCustomIcon.setColorFilter(COLOR_ACCENT);
        }
        if (mBtnCustomWrap != null) {
            mBtnCustomWrap.setContentDescription("Ultimo app usado: " + mCustomLabel);
        }
    }

    private void updateHighlightsAndTheme() {
        if (!mAttached) return;
        mDockView.setBackgroundColor(mNightMode ? 0xFF0B1120 : 0xFF0F1D30);
        mTopBarView.setBackgroundColor(mNightMode ? 0xFF0D1526 : 0xFF172A45);
        mDateText.setTextColor(mNightMode ? COLOR_TEXT_DIM : COLOR_TEXT);
        mThemeBtn.setText(mNightMode ? "Noite" : "Dia");
        setPillIcon(mThemeBtn, mNightMode ? R.drawable.ic_moon : R.drawable.ic_sun,
                mNightMode ? COLOR_TEXT : COLOR_WARN);
        mBtnCustomLabel.setText(mCustomLabel);
        refreshCustomSlotIcon();

        styleBtn(mBtnHome, false);
        styleBtn(mBtnWaze, PKG_WAZE.equals(mActivePkg) || PKG_MAPS.equals(mActivePkg));
        styleBtn(mBtnMusic, PKG_APPLE_MUSIC.equals(mActivePkg));
        styleBtn(mBtnYoutube, PKG_YOUTUBE.equals(mActivePkg));
        styleBtn(mBtnApps, false);

        boolean customActive = mCustomPkg.equals(mActivePkg);
        mBtnCustomWrap.setBackground(customActive
                ? touchBg(0x3338BDF8, 14, 0x8838BDF8, 1)
                : touchBg(0x14FFFFFF, 14, 0x1AFFFFFF, 1));
        mBtnCustomLabel.setTextColor(customActive ? COLOR_ACCENT : COLOR_TEXT);
    }

    private void styleBtn(LinearLayout btn, boolean active) {
        if (btn == null) return;
        btn.setBackground(active
                ? touchBg(0x3338BDF8, 14, 0x8838BDF8, 1)
                : touchBg(0x14FFFFFF, 14, 0x1AFFFFFF, 1));
        View[] parts = (View[]) btn.getTag();
        if (parts != null) {
            if (!"real".equals(parts[0].getTag())) {
                ((ImageView) parts[0]).setColorFilter(active ? COLOR_ACCENT : COLOR_TEXT);
            }
            ((TextView) parts[1]).setTextColor(active ? COLOR_ACCENT : COLOR_TEXT);
        }
    }

    private void updateTopBarInfo() {
        if (!mAttached) return;
        Date now = new Date();
        mClockText.setText(mTimeFmt.format(now));
        mDateText.setText(mDateFmt.format(now).toUpperCase(Locale.ROOT));

        String netLabel = "Offline";
        int netBg = 0x22FBBF24;
        int netFg = COLOR_WARN;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm != null ? cm.getActiveNetworkInfo() : null;
            if (ni != null && ni.isConnected()) {
                if (ni.getType() == ConnectivityManager.TYPE_WIFI) {
                    netLabel = "Wi-Fi";
                    netBg = 0x2238BDF8;
                    netFg = COLOR_ACCENT;
                } else {
                    String carrier = "4G";
                    TelephonyManager tm = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
                    if (tm != null && tm.getNetworkOperatorName() != null
                            && tm.getNetworkOperatorName().trim().length() > 0) {
                        carrier = tm.getNetworkOperatorName().trim();
                    }
                    netLabel = carrier + " 4G";
                    netBg = 0x2234D399;
                    netFg = COLOR_OK;
                }
            }
        } catch (Throwable ignored) {
        }
        mNetBadge.setText(netLabel);
        mNetBadge.setTextColor(netFg);
        mNetBadge.setBackground(touchBg(netBg, 16, netFg & 0x55FFFFFF, 1));
        setPillIcon(mNetBadge, R.drawable.ic_signal, netFg);
    }

    private void openHome(boolean openApps) {
        cancelPendingBoundsReapply();
        detachOverlays();
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        i.putExtra(MainActivity.EXTRA_OPEN_APPS, openApps);
        startActivity(i);
    }
}
