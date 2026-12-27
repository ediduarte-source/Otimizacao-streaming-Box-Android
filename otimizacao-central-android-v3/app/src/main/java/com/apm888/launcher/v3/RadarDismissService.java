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
    private static final long COOLDOWN_MS = 3500L;
    private static final long NAV_SCAN_INTERVAL_MS = 1800L;
    private static final int MAX_DEPTH = 40;

    private static volatile RadarDismissService sInstance;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private long mLastPaywallActionMs = 0L;
    private long mLastNavScanMs = 0L;
    private boolean mOnPaywall = false;
    private boolean mContentRetryScheduled = false;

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
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        if (sInstance == this) sInstance = null;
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
            if (isPaywallClassName(cls)) {
                mOnPaywall = true;
                schedulePaywallBackDismiss();
                return;
            }
            if (cls.endsWith(".mainactivity") || cls.contains("radarbot.mainactivity")) {
                mOnPaywall = false;
                cancelRadarPending();
                MediaBridgeService.pushExternalRadarAlert(
                        true, false, "RadarBot ativo", "Monitorando radares ao vivo");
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
        mHandler.postDelayed(mPaywallBackRunnable, 700L);
        mHandler.postDelayed(mPaywallBackRunnable, 1900L);
        mHandler.postDelayed(mPaywallBackRunnable, 3400L);
    }

    private void inspectRadarContentAndDismiss(boolean allowBackFallback) {
        long now = SystemClock.elapsedRealtime();
        if (now - mLastPaywallActionMs < COOLDOWN_MS) return;

        AccessibilityNodeInfo root = findWindowRootForPackage(PKG_RADAR);
        if (root == null) return;

        ScanResult scan = new ScanResult();
        try {
            traverse(root, 0, scan);
            if (!scan.isSubscriptionOffer) {
                if (mContentRetryScheduled) {
                    mHandler.removeCallbacks(mDelayedContentCheck);
                    mContentRetryScheduled = false;
                }
                if (scan.radarAlertTitle != null) {
                    MediaBridgeService.pushExternalRadarAlert(
                            true, true, scan.radarAlertTitle,
                            scan.radarAlertDetail != null ? scan.radarAlertDetail : "Reduza a velocidade");
                }
                return;
            }

            if (scan.dismissNode != null) {
                boolean clicked = clickNodeOrParent(scan.dismissNode);
                if (clicked) {
                    mLastPaywallActionMs = now;
                    cancelRadarPending();
                    return;
                }
            }

            if (allowBackFallback) {
                performGlobalAction(GLOBAL_ACTION_BACK);
                mLastPaywallActionMs = now;
            } else if (!mContentRetryScheduled) {
                mContentRetryScheduled = true;
                mHandler.postDelayed(mDelayedContentCheck, 900L);
            }
        } catch (Throwable ignored) {
        } finally {
            if (scan.dismissNode != null && scan.dismissNode != root) {
                safeRecycle(scan.dismissNode);
            }
            safeRecycle(root);
        }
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
        if (mContentRetryScheduled) {
            mHandler.removeCallbacks(mDelayedContentCheck);
            mContentRetryScheduled = false;
        }
    }

    private static final class ScanResult {
        boolean isSubscriptionOffer = false;
        AccessibilityNodeInfo dismissNode = null;
        String radarAlertTitle = null;
        String radarAlertDetail = null;
    }

    private void traverse(AccessibilityNodeInfo node, int depth, ScanResult out) {
        if (node == null || depth > MAX_DEPTH) return;

        String rawText = node.getText() != null ? node.getText().toString().trim() : "";
        String text = rawText.toLowerCase(Locale.ROOT);
        String desc = safeLower(node.getContentDescription());
        String viewId = safeLower(node.getViewIdResourceName());
        String combined = text + " " + desc;

        // Detecta sinais claros de tela de oferta/assinatura (GOLD / Premium / Assinar / Trial)
        if (!out.isSubscriptionOffer) {
            if (combined.contains("ativar radarbot gold")
                    || combined.contains("radarbot gold")
                    || combined.contains("plano anual")
                    || combined.contains("plano mensal")
                    || combined.contains("cancele a qualquer momento")
                    || combined.contains("assinatura")
                    || combined.contains("assine")
                    || combined.contains("assinar")
                    || combined.contains("teste gr")
                    || combined.contains("free trial")
                    || combined.contains("subscribe")
                    || combined.contains("poupe ")
                    || combined.contains("roadpro")
                    || viewId.contains("paywall")
                    || viewId.contains("subscription")
                    || viewId.contains("gold_offer")
                    || viewId.contains("premium_offer")) {
                out.isSubscriptionOffer = true;
            }
        }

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
                || viewId.contains("img_close") || viewId.contains("close_button")) {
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
