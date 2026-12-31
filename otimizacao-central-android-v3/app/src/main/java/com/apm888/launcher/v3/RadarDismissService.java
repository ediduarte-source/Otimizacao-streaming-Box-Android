package com.apm888.launcher.v3;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;
import java.util.Locale;

/**
 * Servico de acessibilidade ultra-leve do APM888 Launcher v3:
 * 1) Dispensar automaticamente a tela inicial de assinatura/paywall do RadarBot
 *    (com.vialsoft.radarbot_free / RCPaywallActivity) para evitar distracao ao dirigir.
 * 2) Alternar qualquer app aberto entre modo Quadro (Freeform) e Tela Cheia 100%
 *    acionando o botao nativo android:id/maximize_window da janela Freeform (sem reiniciar o app!).
 */
public class RadarDismissService extends AccessibilityService {

    private static final String PKG_RADAR = "com.vialsoft.radarbot_free";
    private static final String PKG_WAZE = "com.waze";
    private static final String PKG_MAPS = "com.google.android.apps.maps";
    private static final String TAG = "RadarDismiss";
    private static final long COOLDOWN_MS = 600L;
    private static final long RECHECK_INTERVAL_MS = 700L;
    private static final int MAX_RECHECKS = 40; // ~28s de vigilancia apos abrir o RadarBot
    private static final long NAV_SCAN_INTERVAL_MS = 1800L;
    private static final int MAX_DEPTH = 40;

    private static volatile RadarDismissService sInstance;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private long mLastPaywallActionMs = 0L;
    private long mLastNavScanMs = 0L;
    private boolean mOnPaywall = false;
    private boolean mContentRetryScheduled = false;
    private int mRechecksLeft = 0;
    private int mCleanScans = 0;
    private int mEmptyScans = 0;
    private boolean mRadarMainSeen = false;
    private boolean mImeVisible = false;
    // Reemolduramento automatico: app em tela cheia atras da dock (conteudo
    // cortado a esquerda) por 2 varreduras seguidas -> relanca emoldurado.
    // Max. 2 tentativas por sessao de primeiro plano p/ nao insistir em app
    // que recuse freeform.
    private String mMismatchPkg = null;
    private int mMismatchScans = 0;
    private int mEnforceAttempts = 0;
    private long mLastEnforceAttemptMs = 0L;
    private int mEnforceCycles = 0; // v3.9.1: nao desistir p/ sempre
    private final Runnable mImeWatch = new Runnable() {
        @Override public void run() {
            boolean visible = false;
            String focusedPkg = null;
            Rect focusedBounds = null;
            try {
                List<AccessibilityWindowInfo> ws = getWindows();
                if (ws != null) for (AccessibilityWindowInfo w : ws) {
                    if (w == null) continue;
                    if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) visible = true;
                    if (w.isFocused() && w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION) {
                        AccessibilityNodeInfo root = w.getRoot();
                        if (root != null) {
                            if (root.getPackageName() != null) {
                                focusedPkg = root.getPackageName().toString();
                            }
                            safeRecycle(root);
                        }
                        focusedBounds = new Rect();
                        w.getBoundsInScreen(focusedBounds);
                    }
                }
            } catch (Throwable ignored) {}
            // Slot "ultimo app" da dock (v3.9.0): registra o app em foco;
            // fixos da barra e sistema sao ignorados dentro do LastAppSlot.
            if (focusedPkg != null) {
                DockOverlayService.noteForegroundApp(RadarDismissService.this, focusedPkg);
            }
            if (visible != mImeVisible) {
                mImeVisible = visible;
                Log.i(TAG, "Teclado " + (visible ? "aberto: dock oculto" : "fechado: dock de volta"));
                DockOverlayService.setKeyboardVisible(RadarDismissService.this, visible, focusedPkg);
            }
            if (!visible && focusedPkg != null
                    && !DockOverlayService.isOverlayAttached()) {
                DockOverlayService.ensureOverlayAttached(
                        RadarDismissService.this, focusedPkg);
            }
            if (!visible && focusedPkg != null && focusedBounds != null
                    && !focusedBounds.isEmpty()) {
                Rect content = DockOverlayService.getContentBoundsPx(RadarDismissService.this);
                // Emoldurado reporta left~51/largura~922 (decor freeform);
                // tela cheia atras da dock e left~0/largura~1024.
                boolean mismatch = focusedBounds.left < 40
                        && focusedBounds.width() >= content.right * 0.95f;
                if (!mismatch) {
                    mMismatchPkg = null;
                    mMismatchScans = 0;
                    mEnforceAttempts = 0;
                    mEnforceCycles = 0;
                } else if (!DockOverlayService.isOverlayAttached()) {
                    // Overlay morreu (ex.: update do APK): reanexa primeiro;
                    // nas proximas varreduras o reemolduramento acontece.
                    DockOverlayService.ensureOverlayAttached(
                            RadarDismissService.this, focusedPkg);
                    mMismatchPkg = focusedPkg;
                    mMismatchScans = 1;
                } else if (focusedPkg.equals(mMismatchPkg)) {
                    mMismatchScans++;
                    long nowMs = SystemClock.elapsedRealtime();
                    if (mMismatchScans >= 2 && mEnforceAttempts == 0
                            && DockOverlayService.enforceFrameIfNeeded(
                                    RadarDismissService.this, focusedPkg, focusedBounds)) {
                        mEnforceAttempts = 1;
                        mLastEnforceAttemptMs = nowMs;
                        mMismatchScans = 0;
                        Log.i(TAG, "Reemoldurando " + focusedPkg + " (tentativa 1)");
                    } else if (mEnforceAttempts == 1
                            && nowMs - mLastEnforceAttemptMs > 3500L) {
                        // Relancar nao redimensionou a task existente (Android 9):
                        // limpa a task nos Recentes e relanca ja emoldurado.
                        mEnforceAttempts = 2;
                        mLastEnforceAttemptMs = nowMs;
                        mMismatchScans = 0;
                        final String pkgToFrame = focusedPkg;
                        Log.i(TAG, "Reemoldurando " + pkgToFrame
                                + " (tentativa 2: reset da task)");
                        resetFullscreenTaskViaRecents(new Runnable() {
                            @Override public void run() {
                                DockOverlayService.launchFramedWithSavedChrome(
                                        RadarDismissService.this, pkgToFrame);
                            }
                        });
                    } else if (mEnforceAttempts >= 2 && mEnforceCycles < 3
                            && nowMs - mLastEnforceAttemptMs > 45000L) {
                        // v3.9.1: TuneIn 31/12 ficou fullscreen apos as 2
                        // tentativas e nunca mais corrigiu. Novo ciclo apos
                        // 45s, no maximo 3, sem loop apertado dirigindo.
                        mEnforceCycles++;
                        mEnforceAttempts = 0;
                        mMismatchScans = 0;
                        Log.i(TAG, "Reemoldurando " + focusedPkg
                                + " (novo ciclo " + mEnforceCycles + ")");
                    }
                } else {
                    mMismatchPkg = focusedPkg;
                    mMismatchScans = 1;
                    mEnforceAttempts = 0;
                    mEnforceCycles = 0;
                }
            }
            mHandler.postDelayed(this, 700L);
        }
    };
    private long mRadarWatchUntilMs = 0L;

    private final Runnable mPaywallBackRunnable = new Runnable() {
        @Override
        public void run() {
            if (!mOnPaywall) return;
            performGlobalAction(GLOBAL_ACTION_BACK);
            mLastPaywallActionMs = SystemClock.elapsedRealtime();
        }
    };

    private final Runnable mDelayedContentCheck = new Runnable() {
        @Override
        public void run() {
            mContentRetryScheduled = false;
            inspectRadarContentAndDismiss(true);
        }
    };

    private final Runnable mRecheckRunnable = new Runnable() {
        @Override
        public void run() {
            mContentRetryScheduled = false;
            if (mRechecksLeft <= 0) return;
            mRechecksLeft--;
            inspectRadarContentAndDismiss(true);
            if (mRechecksLeft > 0 && (mOnPaywall
                    || SystemClock.elapsedRealtime() < mRadarWatchUntilMs)) {
                mContentRetryScheduled = true;
                mHandler.postDelayed(mRecheckRunnable, RECHECK_INTERVAL_MS);
            }
        }
    };

    private void startRecheckLoop() {
        if (mRechecksLeft <= 0) mRechecksLeft = MAX_RECHECKS;
        if (!mContentRetryScheduled) {
            mContentRetryScheduled = true;
            mHandler.postDelayed(mRecheckRunnable, RECHECK_INTERVAL_MS);
        }
    }

    public static boolean isConnected() {
        return sInstance != null;
    }

    /**
     * Expande a janela Freeform ativa para 100% tela cheia clicando no botao nativo
     * android:id/maximize_window (sem reiniciar o app nem pausar video/navegacao).
     */
    public static boolean maximizeActiveWindow() {
        RadarDismissService svc = sInstance;
        if (svc == null) return false;
        return svc.clickMaximizeButton();
    }

    /**
     * Sai de uma janela maximizada (mode=fullscreen) limpando o card atual nos Recentes
     * via gesto rapido para que o Android 9 reabra o app em Freeform dentro da moldura.
     */
    public static boolean resetFullscreenTaskViaRecents(final Runnable onDone) {
        final RadarDismissService svc = sInstance;
        if (svc == null) return false;
        svc.mHandler.post(new Runnable() {
            @Override
            public void run() {
                svc.performResetViaRecents(onDone);
            }
        });
        return true;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        sInstance = this;
        mHandler.removeCallbacks(mImeWatch);
        mHandler.post(mImeWatch);
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        if (sInstance == this) sInstance = null;
        mHandler.removeCallbacks(mImeWatch);
        DockOverlayService.setKeyboardVisible(this, false);
        cancelRadarPending();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (sInstance == this) sInstance = null;
        cancelRadarPending();
    }

    @Override
    public void onInterrupt() {
        cancelRadarPending();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        CharSequence pkgCs = event.getPackageName();
        if (pkgCs == null) return;
        String pkg = pkgCs.toString();

        if (PKG_WAZE.equals(pkg) || PKG_MAPS.equals(pkg)) {
            captureActiveNavRoute(pkg);
            return;
        }

        if (!PKG_RADAR.equals(pkg)) {
            // Ignora todos os outros apps em O(1) — zero custo de CPU
            return;
        }

        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            String cls = safeLower(event.getClassName());
            Log.i(TAG, "Radar window-state class=" + cls + " text=" + event.getText());
            if (cls.contains("splash") || cls.contains("mainactivity")) {
                // O paywall Compose (RevenueCat) abre segundos depois, sem evento
                // de janela e sem textos de acessibilidade: vigia por ~25s.
                mRadarWatchUntilMs = SystemClock.elapsedRealtime() + 25000L;
                if (cls.contains("mainactivity")) mRadarMainSeen = true;
                startRecheckLoop();
            }
            if (isPaywallClassName(cls)) {
                mOnPaywall = true;
                schedulePaywallBackDismiss();
                return;
            }
            if (cls.endsWith(".mainactivity") || cls.contains("radarbot.mainactivity")) {
                // Nao cancela de imediato: o paywall/dialogo promocional pode abrir
                // por cima da MainActivity logo em seguida. Verifica o conteudo;
                // inspect limpa mOnPaywall se nao houver oferta na tela.
                inspectRadarContentAndDismiss(false);
                if (!mOnPaywall) {
                    MediaBridgeService.pushExternalRadarAlert(
                            true, false, "Monitorando radares", "Alertas de radar ao vivo");
                }
                return;
            }
        }

        inspectRadarContentAndDismiss(false);
    }

    private boolean isPaywallClassName(String clsLower) {
        if (clsLower == null || clsLower.isEmpty()) return false;
        return clsLower.contains("paywall")
                || clsLower.contains("subscription")
                || clsLower.contains("goldoffer")
                || clsLower.contains("premiumoffer")
                || clsLower.contains("offeractivity")
                || clsLower.contains("promoactivity");
    }

    private void schedulePaywallBackDismiss() {
        cancelRadarPending();
        // 3 tentativas escalonadas: assim que MainActivity assumir o foco, mOnPaywall vira false e cancela as demais!
        Log.i(TAG, "Paywall detectado pela classe da janela; dispensando");
        mHandler.postDelayed(mPaywallBackRunnable, 250L);
        mHandler.postDelayed(mPaywallBackRunnable, 900L);
        mHandler.postDelayed(mPaywallBackRunnable, 1800L);
        startRecheckLoop();
    }

    private void inspectRadarContentAndDismiss(boolean allowBackFallback) {
        long now = SystemClock.elapsedRealtime();
        if (now - mLastPaywallActionMs < COOLDOWN_MS) return;

        AccessibilityNodeInfo root = findWindowRootForPackage(PKG_RADAR);
        if (root == null) return;
        String winTitle = radarWindowTitleLower();
        if (winTitle.contains("paywall") || winTitle.contains("gold")
                || winTitle.contains("oferta") || winTitle.contains("subscription")) {
            Log.i(TAG, "Paywall pelo titulo da janela: " + winTitle);
            mOnPaywall = true;
            mCleanScans = 0;
            performGlobalAction(GLOBAL_ACTION_BACK);
            mLastPaywallActionMs = now;
            startRecheckLoop();
            safeRecycle(root);
            return;
        }

        ScanResult scan = new ScanResult();
        try {
            traverse(root, 0, scan);
            // Assinatura do paywall Compose: janela do RadarBot ativa com a
            // arvore de acessibilidade vazia (0 textos), apos a MainActivity.
            // A tela normal (mapa/alertas) sempre expoe nos e textos.
            if (!scan.isSubscriptionOffer && mRadarMainSeen
                    && scan.nodeCount <= 2 && scan.textCount == 0
                    && isRadarWindowActive()) {
                if (++mEmptyScans >= 2) {
                    Log.i(TAG, "Paywall Compose detectado (arvore vazia); Voltar");
                    mOnPaywall = true;
                    mCleanScans = 0;
                    performGlobalAction(GLOBAL_ACTION_BACK);
                    mLastPaywallActionMs = now;
                    mEmptyScans = 0;
                    startRecheckLoop();
                }
                return;
            }
            mEmptyScans = 0;
            if (!scan.isSubscriptionOffer) {
                // Exige 3 varreduras limpas seguidas: o conteudo do paywall pode
                // demorar a popular e uma varredura limpa isolada nao prova sumico.
                if (mOnPaywall && ++mCleanScans < 3) {
                    startRecheckLoop();
                    return;
                }
                if (mOnPaywall) {
                    Log.i(TAG, "Oferta nao esta mais na tela; encerrando vigilancia");
                }
                mOnPaywall = false;
                mCleanScans = 0;
                if (SystemClock.elapsedRealtime() < mRadarWatchUntilMs) {
                    // Ainda na janela de vigilancia pos-abertura: mantem o loop,
                    // o paywall pode surgir segundos depois da MainActivity.
                    startRecheckLoop();
                    return;
                }
                mRechecksLeft = 0;
                if (mContentRetryScheduled) {
                    mHandler.removeCallbacks(mDelayedContentCheck);
                    mHandler.removeCallbacks(mRecheckRunnable);
                    mContentRetryScheduled = false;
                }
                if (scan.radarAlertTitle != null) {
                    String detail = scan.radarAlertDetail != null
                            ? scan.radarAlertDetail : "Reduza a velocidade";
                    // Anexa o limite capturado p/ o card exibir a placa do radar.
                    if (scan.radarLimitText != null
                            && !detail.toLowerCase(Locale.ROOT).contains("km/h")) {
                        String lim = scan.radarLimitText.trim();
                        if (!lim.toLowerCase(Locale.ROOT).contains("km/h")) lim = lim + " km/h";
                        detail = detail + " • Limite " + lim;
                    }
                    MediaBridgeService.pushExternalRadarAlert(
                            true, true, scan.radarAlertTitle, detail);
                }
                return;
            }

            mOnPaywall = true;
            mCleanScans = 0;
            Log.i(TAG, "Oferta Gold detectada no conteudo; dispensando");
            startRecheckLoop();
            if (scan.dismissNode != null) {
                boolean clicked = clickNodeOrParent(scan.dismissNode);
                if (clicked) {
                    mLastPaywallActionMs = now;
                    return; // rechecagem confirma se a oferta sumiu
                }
            }

            if (allowBackFallback) {
                performGlobalAction(GLOBAL_ACTION_BACK);
                mLastPaywallActionMs = now;
            } else if (!mContentRetryScheduled) {
                mContentRetryScheduled = true;
                mHandler.postDelayed(mDelayedContentCheck, 500L);
            }
        } catch (Throwable ignored) {
        } finally {
            if (scan.dismissNode != null && scan.dismissNode != root) {
                safeRecycle(scan.dismissNode);
            }
            safeRecycle(root);
        }
    }

    private boolean isRadarWindowActive() {
        if (Build.VERSION.SDK_INT >= 21) {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo w : windows) {
                    if (w == null || !w.isActive()) continue;
                    AccessibilityNodeInfo r = w.getRoot();
                    if (r != null) {
                        CharSequence p = r.getPackageName();
                        boolean match = p != null && PKG_RADAR.equals(p.toString());
                        safeRecycle(r);
                        if (match) return true;
                    }
                }
            }
        }
        return false;
    }

    private String radarWindowTitleLower() {
        StringBuilder sb = new StringBuilder();
        if (Build.VERSION.SDK_INT >= 21) {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo w : windows) {
                    if (w == null) continue;
                    AccessibilityNodeInfo r = w.getRoot();
                    if (r != null) {
                        CharSequence p = r.getPackageName();
                        if (p != null && PKG_RADAR.equals(p.toString())) {
                            CharSequence t = w.getTitle();
                            if (t != null) sb.append(t).append(' ');
                        }
                        safeRecycle(r);
                    }
                }
            }
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    private AccessibilityNodeInfo findWindowRootForPackage(String targetPkg) {
        AccessibilityNodeInfo active = getRootInActiveWindow();
        if (active != null) {
            CharSequence p = active.getPackageName();
            if (p != null && targetPkg.equals(p.toString())) {
                return active;
            }
            safeRecycle(active);
        }
        if (Build.VERSION.SDK_INT >= 21) {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo w : windows) {
                    if (w == null) continue;
                    AccessibilityNodeInfo r = w.getRoot();
                    if (r != null) {
                        CharSequence p = r.getPackageName();
                        if (p != null && targetPkg.equals(p.toString())) {
                            return r;
                        }
                        safeRecycle(r);
                    }
                }
            }
        }
        return null;
    }

    private boolean clickMaximizeButton() {
        if (Build.VERSION.SDK_INT < 24) return false;

        // No Android 9, DecorCaptionView.mMaximize responde a toque real (GestureDetector.onSingleTapUp)
        // e ignora ACTION_CLICK de acessibilidade. Localizamos as coordenadas exatas do botao [▭]
        // (sempre abaixo dos 31px da barra de status) e enviamos um toque real via dispatchGesture!
        Rect targetRect = findMaximizeNodeBounds();
        float tapX;
        float tapY;
        if (targetRect != null && !targetRect.isEmpty()) {
            tapX = targetRect.exactCenterX();
            // Mantem o toque na metade inferior do botao [▭] (y >= 36px) para nunca bater na status bar
            tapY = Math.max(36f, Math.min(targetRect.bottom - 4f, targetRect.exactCenterY() + 6f));
        } else {
            Point size = new Point(1024, 600);
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (wm != null) {
                Display d = wm.getDefaultDisplay();
                if (d != null) d.getRealSize(size);
            }
            float density = getResources().getDisplayMetrics().density;
            tapX = size.x - (62f * density);
            tapY = Math.max(36f, 30f * density);
        }

        Path p = new Path();
        p.moveTo(tapX, tapY);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 55))
                .build();
        return dispatchGesture(g, null, null);
    }

    private Rect findMaximizeNodeBounds() {
        if (Build.VERSION.SDK_INT >= 21) {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo w : windows) {
                    if (w == null || w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                    AccessibilityNodeInfo root = w.getRoot();
                    if (root == null) continue;
                    try {
                        Rect r = findMaximizeRectInRoot(root);
                        if (r != null) return r;
                    } finally {
                        safeRecycle(root);
                    }
                }
            }
        }
        AccessibilityNodeInfo active = getRootInActiveWindow();
        if (active != null) {
            try {
                return findMaximizeRectInRoot(active);
            } finally {
                safeRecycle(active);
            }
        }
        return null;
    }

    private Rect findMaximizeRectInRoot(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> matches = root.findAccessibilityNodeInfosByViewId("android:id/maximize_window");
        if (matches != null && !matches.isEmpty()) {
            Rect found = null;
            for (AccessibilityNodeInfo n : matches) {
                if (found == null && n != null && n.isEnabled()) {
                    Rect r = new Rect();
                    n.getBoundsInScreen(r);
                    if (!r.isEmpty()) found = r;
                }
                safeRecycle(n);
            }
            if (found != null) return found;
        }
        return findMaximizeDescRect(root, 0);
    }

    private Rect findMaximizeDescRect(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 8) return null;
        String desc = safeLower(node.getContentDescription());
        String id = safeLower(node.getViewIdResourceName());
        if (id.endsWith("maximize_window") || desc.equals("maximizar") || desc.equals("maximize")) {
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            if (!r.isEmpty()) return r;
        }
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                Rect r = findMaximizeDescRect(child, depth + 1);
                safeRecycle(child);
                if (r != null) return r;
            }
        }
        return null;
    }

    private void performResetViaRecents(final Runnable onDone) {
        performGlobalAction(GLOBAL_ACTION_RECENTS);
        mHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (Build.VERSION.SDK_INT >= 24) {
                    Point size = new Point(1024, 600);
                    WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
                    if (wm != null) {
                        Display d = wm.getDefaultDisplay();
                        if (d != null) d.getRealSize(size);
                    }
                    float cx = size.x * 0.5f;
                    float startY = size.y * 0.58f;
                    float endY = size.y * 0.05f;
                    Path path = new Path();
                    path.moveTo(cx, startY);
                    path.lineTo(cx, endY);
                    GestureDescription gesture = new GestureDescription.Builder()
                            .addStroke(new GestureDescription.StrokeDescription(path, 0, 150))
                            .build();
                    boolean dispatched = dispatchGesture(gesture, new GestureResultCallback() {
                        @Override
                        public void onCompleted(GestureDescription gestureDescription) {
                            mHandler.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    if (onDone != null) onDone.run();
                                }
                            }, 260L);
                        }

                        @Override
                        public void onCancelled(GestureDescription gestureDescription) {
                            if (onDone != null) onDone.run();
                        }
                    }, null);
                    if (!dispatched && onDone != null) {
                        onDone.run();
                    }
                } else if (onDone != null) {
                    onDone.run();
                }
            }
        }, 480L);
    }

    private void captureActiveNavRoute(String pkg) {
        long now = SystemClock.elapsedRealtime();
        if (now - mLastNavScanMs < NAV_SCAN_INTERVAL_MS) return;
        mLastNavScanMs = now;

        AccessibilityNodeInfo root = findWindowRootForPackage(pkg);
        if (root == null) return;

        NavScanResult res = new NavScanResult();
        try {
            traverseNav(root, 0, res);
            if (res.etaOrTime != null || res.maneuverOrStreet != null) {
                String appName = PKG_WAZE.equals(pkg) ? "Waze" : "Google Maps";
                String primary = res.maneuverOrStreet != null ? res.maneuverOrStreet
                        : (res.distance != null ? "Em " + res.distance : res.etaOrTime);
                StringBuilder sec = new StringBuilder();
                if (res.etaOrTime != null && !res.etaOrTime.equals(primary)) {
                    sec.append(res.etaOrTime);
                }
                if (res.distance != null && !res.distance.equals(primary)) {
                    if (sec.length() > 0) sec.append(" • ");
                    sec.append(res.distance);
                }
                if (res.arrivalClock != null) {
                    if (sec.length() > 0) sec.append(" • Chegada ");
                    sec.append(res.arrivalClock);
                }
                MediaBridgeService.pushExternalNav(
                        appName, pkg, primary,
                        sec.length() > 0 ? sec.toString() : "Rota ativa no " + appName);
            }
        } catch (Throwable ignored) {
        } finally {
            safeRecycle(root);
        }
    }

    private static final class NavScanResult {
        String maneuverOrStreet = null;
        String etaOrTime = null;
        String distance = null;
        String arrivalClock = null;
    }

    private void traverseNav(AccessibilityNodeInfo node, int depth, NavScanResult out) {
        if (node == null || depth > 22) return;
        String raw = node.getText() != null ? node.getText().toString().trim() : "";
        String id = safeLower(node.getViewIdResourceName());
        if (raw.length() >= 2 && raw.length() <= 64) {
            String low = raw.toLowerCase(Locale.ROOT);
            if (out.etaOrTime == null
                    && (id.contains("eta") || id.contains("time_to") || id.contains("duration")
                    || low.matches("^\\d{1,3}\\s*(min|m|h\\s*\\d{0,2}\\s*m?)$")
                    || low.matches("^\\d+\\s*h\\s*\\d+\\s*min$"))) {
                out.etaOrTime = raw;
            } else if (out.distance == null
                    && (id.contains("distance") || id.contains("dist")
                    || low.matches("^\\d+([,.]\\d+)?\\s*(km|m)$"))) {
                out.distance = raw;
            } else if (out.arrivalClock == null
                    && (id.contains("arrival") || id.contains("clock"))
                    && low.matches(".*\\d{1,2}:\\d{2}.*")) {
                out.arrivalClock = raw;
            } else if (out.maneuverOrStreet == null
                    && (id.contains("street") || id.contains("instruction")
                    || id.contains("maneuver") || id.contains("turn")
                    || id.contains("nav_bar") || id.contains("destination"))) {
                if (!low.equals("waze") && !low.equals("pesquisar") && !low.equals("ir")) {
                    out.maneuverOrStreet = raw;
                }
            }
        }
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                traverseNav(child, depth + 1, out);
                safeRecycle(child);
            }
        }
    }

    private void cancelRadarPending() {
        mHandler.removeCallbacks(mPaywallBackRunnable);
        mHandler.removeCallbacks(mRecheckRunnable);
        mRechecksLeft = 0;
        if (mContentRetryScheduled) {
            mHandler.removeCallbacks(mDelayedContentCheck);
            mContentRetryScheduled = false;
        }
    }

    private static final class ScanResult {
        boolean isSubscriptionOffer = false;
        boolean goldSignal = false;
        boolean offerSignal = false;
        boolean planSignal = false;
        boolean strongSignal = false;
        int nodeCount = 0;
        int textCount = 0;
        AccessibilityNodeInfo dismissNode = null;
        String radarAlertTitle = null;
        String radarAlertDetail = null;
        String radarLimitText = null;
    }

    private void traverse(AccessibilityNodeInfo node, int depth, ScanResult out) {
        if (node == null || depth > MAX_DEPTH) return;

        out.nodeCount++;
        String rawText = node.getText() != null ? node.getText().toString().trim() : "";
        if (!rawText.isEmpty()) out.textCount++;
        String text = rawText.toLowerCase(Locale.ROOT);
        String desc = safeLower(node.getContentDescription());
        String viewId = safeLower(node.getViewIdResourceName());
        String combined = text + " " + desc;

        // Sinais combinados de oferta Gold/assinatura (evita falso positivo na
        // tela normal de radares: exige Gold + oferta/plano/ativar, ou sinal forte)
        if (combined.contains("gold")) out.goldSignal = true;
        if (combined.contains("oferta") || combined.contains("ativar")
                || combined.contains("assine") || combined.contains("assinar")
                || combined.contains("assinatura") || combined.contains("subscribe")
                || combined.contains("teste gr") || combined.contains("free trial")) {
            out.offerSignal = true;
        }
        if (combined.contains("plano mensal") || combined.contains("plano anual")
                || combined.contains("cancele a qualquer momento")
                || combined.contains("poupe ") || combined.contains("roadpro")) {
            out.planSignal = true;
        }
        if (combined.contains("ativar radarbot gold")
                || combined.contains("ver a oferta")
                || combined.contains("não receba uma multa")
                || combined.contains("nao receba uma multa")
                || viewId.contains("paywall") || viewId.contains("subscription")
                || viewId.contains("gold_offer") || viewId.contains("premium_offer")) {
            out.strongSignal = true;
        }
        out.isSubscriptionOffer = out.strongSignal
                || (out.goldSignal && (out.offerSignal || out.planSignal))
                || (out.planSignal && out.offerSignal);

        // Captura alertas de radar reais na tela/overlay flutuante do RadarBot
        if (!out.isSubscriptionOffer && rawText.length() > 1 && rawText.length() <= 64) {
            if (out.radarAlertTitle == null && (text.contains("radar fixo")
                    || text.contains("radar móvel") || text.contains("radar movel")
                    || text.contains("radar de ") || text.contains("câmera")
                    || text.contains("semáforo") || text.contains("polícia")
                    || text.contains("lombada") || text.contains("túnel")
                    || text.contains("área escolar"))) {
                out.radarAlertTitle = rawText;
            } else if (out.radarAlertDetail == null
                    && (text.matches(".*\\b[1-9][0-9]{1,3}\\s*m\\b.*")
                    || text.matches(".*\\b[2-9][0]\\s*km/h\\b.*")
                    || text.matches(".*\\b1[0-2]0\\s*km/h\\b.*"))) {
                out.radarAlertDetail = rawText;
            }
            // Limite do radar: texto "60 km/h" ou numero isolado da placa
            // circular do overlay (20-120, multiplo de 10).
            if (out.radarLimitText == null
                    && (text.matches(".*\\b[2-9][0]\\s*km/h\\b.*")
                    || text.matches(".*\\b1[0-2]0\\s*km/h\\b.*")
                    || rawText.matches("[2-9]0|1[0-2]0"))) {
                out.radarLimitText = rawText;
            }
        }

        // Procura botao legitimo de fechar/dispensar a oferta
        if (out.dismissNode == null && isDismissButton(text, desc, viewId)) {
            out.dismissNode = AccessibilityNodeInfo.obtain(node);
        }

        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                traverse(child, depth + 1, out);
                safeRecycle(child);
            }
        }
    }

    private boolean isDismissButton(String text, String desc, String viewId) {
        if (text.equals("x") || text.equals("✕") || text.equals("×")
                || text.equals("fechar") || text.equals("close")
                || text.equals("agora não") || text.equals("agora nao")
                || text.equals("não, obrigado") || text.equals("nao, obrigado")
                || text.equals("pular") || text.equals("skip")
                || text.equals("dispensar") || text.equals("continuar grátis")
                || text.equals("continuar gratis") || text.equals("no thanks")
                || text.equals("not now") || text.equals("later")) {
            return true;
        }
        if (desc.contains("fechar") || desc.contains("close") || desc.contains("dismiss")
                || desc.contains("skip")) {
            return true;
        }
        if (viewId.contains("close") || viewId.contains("dismiss")
                || viewId.contains("btn_skip") || viewId.contains("iv_close")
                || viewId.contains("img_close") || viewId.contains("close_button")
                || viewId.contains("dialog_close")) {
            return true;
        }
        return false;
    }

    private boolean clickNodeOrParent(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo cur = AccessibilityNodeInfo.obtain(node);
        int hops = 0;
        while (cur != null && hops < 4) {
            if (cur.isClickable() && cur.isEnabled()) {
                boolean ok = cur.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                safeRecycle(cur);
                return ok;
            }
            AccessibilityNodeInfo parent = cur.getParent();
            safeRecycle(cur);
            cur = parent;
            hops++;
        }
        safeRecycle(cur);
        return false;
    }

    private static void safeRecycle(AccessibilityNodeInfo node) {
        if (node != null) {
            try {
                node.recycle();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String safeLower(CharSequence cs) {
        return cs == null ? "" : cs.toString().trim().toLowerCase(Locale.ROOT);
    }
}
