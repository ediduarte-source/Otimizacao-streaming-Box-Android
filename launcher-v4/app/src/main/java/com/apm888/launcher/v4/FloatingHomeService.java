package com.apm888.launcher.v4;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.IBinder;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * Botao flutuante proprio do launcher: um toque volta pra tela inicial
 * (home v4). Arrastar move de lugar (posicao salva). So aparece sobre
 * outros apps; some na propria home, no SystemUI e no teclado.
 * O primeiro plano vem do NavAccessibilityService (window state).
 */
public class FloatingHomeService extends Service {

    private static final String TAG = "APM888-FloatHome";
    private static final String PREFS = "floating_home";
    private static FloatingHomeService instance;

    private WindowManager wm;
    private TextView button;
    private WindowManager.LayoutParams params;
    private boolean attached = false;
    private String foregroundPkg = null;

    public static void startIfAllowed(Context ctx) {
        try {
            if (Settings.canDrawOverlays(ctx)) {
                ctx.startService(new Intent(ctx, FloatingHomeService.class));
            } else {
                Log.i(TAG, "sem permissao de overlay; botao flutuante nao iniciado");
            }
        } catch (Throwable t) {
            Log.w(TAG, "startIfAllowed falhou", t);
        }
    }

    public static void setForeground(String pkg) {
        FloatingHomeService s = instance;
        if (s != null) s.onForeground(pkg);
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        instance = this;
        if (button == null) buildButton();
        updateVisibility();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        detach();
        if (instance == this) instance = null;
        super.onDestroy();
    }

    private void onForeground(String pkg) {
        foregroundPkg = pkg;
        updateVisibility();
    }

    private boolean shouldShow() {
        if (foregroundPkg == null) return false;
        if (getPackageName().equals(foregroundPkg)) return false;
        if ("com.android.systemui".equals(foregroundPkg)) return false;
        if (foregroundPkg.contains("inputmethod")
                || foregroundPkg.contains("keyboard")
                || "com.google.android.inputmethod.latin".equals(foregroundPkg)) {
            return false;
        }
        return true;
    }

    private void updateVisibility() {
        if (button == null) return;
        if (shouldShow()) attach(); else detach();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void buildButton() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        button = new TextView(this);
        button.setText("Ed");
        button.setTextColor(Color.WHITE);
        button.setTextSize(17f);
        button.setGravity(Gravity.CENTER);
        button.setContentDescription("Voltar para a tela inicial");
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xCC111111);
        bg.setStroke(dp(2), 0xFFFFFFFF);
        button.setBackground(bg);
        button.setElevation(dp(6));

        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        params = new WindowManager.LayoutParams(
                dp(56), dp(56),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = p.getInt("x", dp(8));
        params.y = p.getInt("y", dp(240));

        button.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startX, startY;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX(); downY = e.getRawY();
                        startX = params.x; startY = params.y;
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = Math.round(e.getRawX() - downX);
                        int dy = Math.round(e.getRawY() - downY);
                        if (Math.abs(dx) > dp(10) || Math.abs(dy) > dp(10)) {
                            moved = true;
                        }
                        if (moved && attached) {
                            params.x = Math.max(0, startX + dx);
                            params.y = Math.max(0, startY + dy);
                            try { wm.updateViewLayout(button, params); }
                            catch (Throwable ignored) { }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (moved) {
                            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                    .putInt("x", params.x)
                                    .putInt("y", params.y).apply();
                        } else {
                            goHome();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private void goHome() {
        Log.i(TAG, "toque no botao flutuante -> HOME");
        Intent home = new Intent(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(home); } catch (Throwable t) {
            Log.w(TAG, "HOME falhou", t);
        }
    }

    private void attach() {
        if (attached || wm == null || button == null) return;
        if (!Settings.canDrawOverlays(this)) return;
        try {
            wm.addView(button, params);
            attached = true;
        } catch (Throwable t) {
            Log.w(TAG, "addView falhou", t);
        }
    }

    private void detach() {
        if (!attached || wm == null || button == null) return;
        try { wm.removeView(button); } catch (Throwable ignored) { }
        attached = false;
    }
}
