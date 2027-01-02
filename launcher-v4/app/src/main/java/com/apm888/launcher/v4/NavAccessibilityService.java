package com.apm888.launcher.v4;

import android.accessibilityservice.AccessibilityService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;
import java.util.Locale;

/**
 * Leitura de manobra de navegacao via acessibilidade (porte da v3,
 * RadarDismissService.captureActiveNavRoute/traverseNav).
 *
 * Motivo: a notificacao do Waze so diz "Ativo. Toque para abrir" — sem
 * manobra, distancia nem ETA. A tela do Waze/Maps em primeiro plano expoe
 * esses textos na arvore de acessibilidade; capturamos (somente leitura,
 * sem gestos/cliques) e guardamos no State com TTL de 10 min
 * (State.EXTERNAL_NAV_TTL_MS, como o externalNav da v3), para o card
 * Navegacao da home mostrar seta/distancia/via/ETA ao voltar pra home.
 *
 * Sem rota ativa nao inventa nada: rua atual/velocidade sozinhas nao
 * viram manobra — exige distancia ou ETA junto de manobra/via.
 *
 * v4.2.2: varredura periodica de TODAS as janelas (getWindows), nao so
 * eventos do app em primeiro plano. Waze/Maps em janela livre/PiP ou
 * atras da home continuam sendo lidos; junto com o polling de
 * notificacoes do MediaBridgeService, radar/rota/limite atualizam em
 * segundo plano sem trazer o app pra frente. TTLs curtos no State
 * impedem dado velho de parecer atual.
 */
public class NavAccessibilityService extends AccessibilityService {

    private static final String TAG = "APM888-NavA11y";
    private static final String PKG_WAZE = "com.waze";
    private static final String PKG_MAPS = "com.google.android.apps.maps";
    private static final long SCAN_INTERVAL_MS = 1200L;
    private static final long NO_ROUTE_LOG_INTERVAL_MS = 30000L;
    private static final int MAX_DEPTH = 24;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private long lastScanMs = 0L;
    private long lastNoRouteLogMs = 0L;
    private String pendingPkg = null;

    private final Runnable delayedScan = new Runnable() {
        @Override public void run() {
            if (pendingPkg != null) capture(pendingPkg, true);
        }
    };

    /** Varredura periodica de todas as janelas visiveis/interativas. */
    private final Runnable periodicScan = new Runnable() {
        @Override public void run() {
            scanAllWindows();
            handler.postDelayed(this, PERIODIC_SCAN_MS);
        }
    };
    private static final long PERIODIC_SCAN_MS = 2000L;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        State.init(this);
        handler.removeCallbacks(periodicScan);
        handler.postDelayed(periodicScan, 500L);
        Log.i(TAG, "NAV_A11Y_CONNECTED servico de leitura de manobra ativo");
    }

    @Override
    public void onInterrupt() { }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        handler.removeCallbacks(periodicScan);
        handler.removeCallbacks(delayedScan);
        return super.onUnbind(intent);
    }

    /**
     * Le Waze, Maps e RadarBot onde quer que a janela deles esteja
     * (primeiro plano, janela livre, PiP, atras da home): nao depende
     * de evento do app, que so chega com ele em primeiro plano.
     */
    private void scanAllWindows() {
        try {
            java.util.Set<String> seen = new java.util.HashSet<>();
            AccessibilityNodeInfo active = getRootInActiveWindow();
            if (active != null) {
                CharSequence p = active.getPackageName();
                if (p != null && isTracked(p.toString())) seen.add(p.toString());
                safeRecycle(active);
            }
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo w : windows) {
                    if (w == null) continue;
                    AccessibilityNodeInfo r = w.getRoot();
                    if (r != null) {
                        CharSequence p = r.getPackageName();
                        if (p != null && isTracked(p.toString())) {
                            seen.add(p.toString());
                        }
                        safeRecycle(r);
                    }
                }
            }
            for (String pkg : seen) capture(pkg, true);
        } catch (Throwable ignored) { }
    }

    private static boolean isTracked(String pkg) {
        return PKG_WAZE.equals(pkg) || PKG_MAPS.equals(pkg)
                || pkg.toLowerCase(Locale.ROOT).contains("radarbot");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;
        String pkg = event.getPackageName().toString();
        // Botao flutuante: sabe qual app esta em primeiro plano.
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            FloatingHomeService.setForeground(pkg);
        }
        boolean radar = pkg.toLowerCase(Locale.ROOT).contains("radarbot");
        if (!PKG_WAZE.equals(pkg) && !PKG_MAPS.equals(pkg) && !radar) return;
        capture(pkg, false);
        // A arvore pode popular logo apos a troca de janela: revarre 1x.
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            pendingPkg = pkg;
            handler.removeCallbacks(delayedScan);
            handler.postDelayed(delayedScan, 900L);
        }
    }

    private void capture(String pkg, boolean force) {
        long now = SystemClock.elapsedRealtime();
        if (!force && now - lastScanMs < SCAN_INTERVAL_MS) return;
        lastScanMs = now;

        AccessibilityNodeInfo root = findWindowRootForPackage(pkg);
        if (root == null) return;
        NavScan res = new NavScan();
        try {
            traverse(root, 0, res);
        } catch (Throwable ignored) {
        } finally {
            safeRecycle(root);
        }

        // Placa de limite da tela (Waze/Maps/RadarBot): persiste 15 min.
        if (res.limitKmh > 0) {
            State.pushRoadLimit(res.limitKmh, PKG_WAZE.equals(pkg)?"waze":PKG_MAPS.equals(pkg)?"maps":"radarbot");
            Log.i(TAG, "LIMIT_CAPTURE pkg=" + pkg + " kmh=" + res.limitKmh);
        }
        if (pkg.toLowerCase(Locale.ROOT).contains("radarbot")) return;
        // Fonte = Waze: alerta de radar/policia lido da tela dele.
        // Varredura fresca sem alerta apaga o alerta anterior (nao fica
        // preso na tela depois que passou do radar).
        String origin = PKG_WAZE.equals(pkg)?"waze":"maps";
        if (origin.equals(State.radarSource) && res.radarText == null
                && State.radarAlert) {
            State.clearRadarIfOrigin(origin);
            Log.i(TAG, "RADAR_CLEAR pkg=" + pkg + " sem alerta na tela");
        }
        if (origin.equals(State.radarSource) && res.radarText != null) {
            State.pushRadarAlert(origin, res.radarText
                    + (res.distance != null ? " • " + res.distance : ""), res.limitKmh);
            Log.i(TAG, "RADAR_CAPTURE pkg=" + pkg + " text=" + res.radarText);
        }

        String maneuver = res.maneuver != null ? res.maneuver : res.street;
        boolean routeEvidence = maneuver != null
                && (res.distance != null || res.eta != null);
        if (!routeEvidence) {
            if (now - lastNoRouteLogMs >= NO_ROUTE_LOG_INTERVAL_MS) {
                lastNoRouteLogMs = now;
                Log.i(TAG, "NAV_SCAN_NO_ROUTE pkg=" + pkg
                        + " street=" + res.street
                        + " distance=" + res.distance
                        + " eta=" + res.eta);
            }
            return;
        }

        String appName = PKG_WAZE.equals(pkg) ? "Waze" : "Google Maps";
        StringBuilder secondary = new StringBuilder();
        if (res.distance != null) secondary.append(res.distance);
        if (res.eta != null) {
            if (secondary.length() > 0) secondary.append(" \u2022 ");
            secondary.append(res.eta);
        }
        if (res.arrival != null) {
            if (secondary.length() > 0) secondary.append(" \u2022 ");
            secondary.append("Chegada ").append(res.arrival);
        }
        String arrow = MediaBridgeService.arrowFor(
                maneuver + " " + (res.maneuverDesc != null ? res.maneuverDesc : ""));
        State.pushExternalNav(appName, pkg, maneuver,
                secondary.toString(), res.distance, res.eta, arrow);
        Log.i(TAG, "NAV_CAPTURE pkg=" + pkg
                + " arrow=" + arrow
                + " distance=" + res.distance
                + " maneuver=" + maneuver
                + " eta=" + res.eta
                + " arrival=" + res.arrival);
    }

    private static final class NavScan {
        String maneuver = null;      // texto com direcao (vire/siga/saia...)
        String maneuverDesc = null;  // contentDescription da seta/icone
        String street = null;        // via da proxima manobra (por viewId)
        String distance = null;      // ex.: "300 m", "1,2 km"
        String eta = null;           // ex.: "12 min", "1 h 5 min"
        String arrival = null;       // ex.: "14:30"
        int limitKmh = 0;            // placa de limite da via na tela
        String radarText = null;     // alerta radar/policia na tela (Waze)
    }

    private void traverse(AccessibilityNodeInfo node, int depth, NavScan out) {
        if (node == null || depth > MAX_DEPTH) return;
        String id = safeLower(node.getViewIdResourceName());
        android.graphics.Rect b = new android.graphics.Rect();
        try { node.getBoundsInScreen(b); } catch (Throwable ignored) { }
        consider(textOf(node.getText()), id, false, out, b);
        consider(textOf(node.getContentDescription()), id, true, out, b);
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                traverse(child, depth + 1, out);
                safeRecycle(child);
            }
        }
    }

    private void consider(String raw, String id, boolean isDesc, NavScan out,
                          android.graphics.Rect bounds) {
        if (raw == null) return;
        String s = raw.trim().replace('\n', ' ');
        if (s.length() < 2 || s.length() > 90) return;
        String low = s.toLowerCase(Locale.ROOT);

        if (isIdleText(low)) return;

        if (out.radarText == null && (low.contains("radar")
                || low.contains("polícia") || low.contains("policia")
                || low.contains("police") || low.contains("câmera de")
                || low.contains("camera de"))) {
            out.radarText = s;
        }

        // Placa de limite: numero puro ou "60 km/h" em no de limite/
        // velocidade (viewId ou descricao), nunca velocidade atual solta.
        if (out.limitKmh == 0) {
            boolean limitNode = id.contains("speed_limit")
                    || id.contains("speedlimit") || id.contains("limit")
                    || id.contains("max_speed") || id.contains("maxspeed")
                    || low.contains("limite") || low.contains("speed limit")
                    || low.contains("velocidade máxima")
                    || low.contains("velocidade maxima");
            java.util.regex.Matcher lm = java.util.regex.Pattern
                    .compile("^(?:limite\\D{0,16})?(\\d{2,3})(?:\\s*km\\s*/\\s*h)?$")
                    .matcher(low);
            // Placa pequena e quadrada com numero puro (sinal do Waze),
            // distinta do velocimetro grande.
            boolean smallSign = bounds != null && bounds.width() > 0
                    && bounds.width() <= 90 && bounds.height() <= 90
                    && Math.abs(bounds.width() - bounds.height()) <= 30;
            if ((limitNode || smallSign) && lm.matches()
                    && !id.contains("current") && !id.contains("speedometer")) {
                int v = Integer.parseInt(lm.group(1));
                if (v >= 20 && v <= 120 && v % 10 == 0) out.limitKmh = v;
            } else if (limitNode) {
                int v = MediaBridgeService.extractRoadLimit(s);
                if (v > 0) out.limitKmh = v;
            }
            if (out.limitKmh > 0) return;
        }

        // ETA / duracao restante.
        if (out.eta == null && (id.contains("eta") || id.contains("duration")
                || id.contains("time_to") || id.contains("remaining")
                || low.matches("^\\d{1,3}\\s*min(utos)?$")
                || low.matches("^\\d+\\s*h\\s*\\d{0,2}\\s*(min)?$")
                || low.matches("^\\d+\\s*h\\s*\\d+\\s*min$")
                || low.matches(".*\\b\\d{1,3}\\s*min\\b.*\\b\\d+([,.]\\d+)?\\s*km\\b.*"))) {
            out.eta = s;
            return;
        }
        // Hora de chegada.
        if (out.arrival == null && (id.contains("arrival") || id.contains("clock")
                || low.contains("chegada") || low.contains("arrival"))) {
            java.util.regex.Matcher m =
                    java.util.regex.Pattern.compile("\\d{1,2}:\\d{2}").matcher(s);
            if (m.find()) {
                out.arrival = m.group();
                return;
            }
        }
        // Distancia ate a manobra (isolada ou "em 300 m").
        if (out.distance == null && (id.contains("distance") || id.contains("dist")
                || low.matches("^\\d+([,.]\\d+)?\\s*(km|m)$")
                || low.matches("^em\\s+\\d+([,.]\\d+)?\\s*(km|m)$"))) {
            out.distance = s.replaceFirst("(?i)^em\\s+", "");
            return;
        }
        // Manobra com direcao explicita (texto ou descricao da seta).
        if (isManeuverText(low)) {
            if (isDesc) {
                if (out.maneuverDesc == null) out.maneuverDesc = s;
                if (out.maneuver == null) out.maneuver = s;
            } else if (out.maneuver == null
                    || (out.maneuverDesc != null
                            && out.maneuver.equals(out.maneuverDesc))) {
                out.maneuver = s;
            }
            return;
        }
        // Via da proxima manobra pelo viewId (banner superior Waze/Maps).
        if (!isDesc && out.street == null
                && (id.contains("street") || id.contains("instruction")
                || id.contains("maneuver") || id.contains("turn")
                || id.contains("nav_bar") || id.contains("destination")
                || id.contains("next_road") || id.contains("road_name"))) {
            out.street = s;
        }
    }

    private static boolean isManeuverText(String low) {
        return low.contains("vire") || low.contains("virar")
                || low.contains("curva \u00e0") || low.contains("curva a ")
                || low.contains("esquerda") || low.contains("direita")
                || low.contains("continue") || low.contains("continua")
                || low.contains("siga") || low.contains("mantenha")
                || low.contains("saia") || low.contains("sa\u00edda")
                || low.contains("rotat\u00f3ria") || low.contains("rotatoria")
                || low.contains("retorno") || low.contains("u-turn")
                || low.contains("turn left") || low.contains("turn right")
                || low.contains("keep left") || low.contains("keep right")
                || low.contains("straight") || low.contains("em frente")
                || low.contains("chegou") || low.contains("destino");
    }

    private static boolean isIdleText(String low) {
        return low.equals("waze") || low.equals("google maps")
                || low.equals("maps") || low.equals("pesquisar")
                || low.equals("para onde?") || low.equals("ir")
                || low.contains("toque para abrir")
                || low.contains("tap to open");
    }

    private AccessibilityNodeInfo findWindowRootForPackage(String targetPkg) {
        AccessibilityNodeInfo active = getRootInActiveWindow();
        if (active != null) {
            CharSequence p = active.getPackageName();
            if (p != null && targetPkg.equals(p.toString())) return active;
            safeRecycle(active);
        }
        List<AccessibilityWindowInfo> windows = getWindows();
        if (windows != null) {
            for (AccessibilityWindowInfo w : windows) {
                if (w == null) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null) {
                    CharSequence p = r.getPackageName();
                    if (p != null && targetPkg.equals(p.toString())) return r;
                    safeRecycle(r);
                }
            }
        }
        return null;
    }

    private static String textOf(CharSequence cs) {
        return cs == null ? null : cs.toString();
    }

    private static String safeLower(CharSequence cs) {
        return cs == null ? "" : cs.toString().trim().toLowerCase(Locale.ROOT);
    }

    private static void safeRecycle(AccessibilityNodeInfo node) {
        if (node != null) {
            try { node.recycle(); } catch (Throwable ignored) { }
        }
    }
}
