package com.apm888.launcher.v3;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;

/**
 * Slot "ultimo app" da dock lateral (v3.9.0, pedido do Edicarlos em
 * 31/12/2026): o antigo atalho preferido/fixado (estrela) passa a mostrar
 * e abrir o ultimo aplicativo utilizado, EXCETO os que ja sao fixos na
 * barra (Home, Waze/Maps, Music/Apple Music, YT Prem/YouTube, Apps) e o
 * Radar da pilula superior. Sem historico, o padrao inicial e o
 * YouTube Music (o que estava no slot).
 *
 * Quem alimenta: RadarDismissService (acessibilidade) chama
 * noteForegroundApp() a cada varredura de janela em foco (~700 ms).
 * O estado persiste em SharedPreferences, entao sobrevive a reboot/update.
 */
final class LastAppSlot {

    static final String PREFS = "apm888_v3_prefs";
    private static final String KEY_LAST_PKG = "last_app_pkg";
    private static final String KEY_LAST_LABEL = "last_app_label";
    // Chaves do antigo atalho fixado: usadas so como semente inicial.
    private static final String KEY_LEGACY_PKG = "custom_pkg";
    private static final String KEY_LEGACY_LABEL = "custom_label";

    static final String PKG_YT_MUSIC = "com.google.android.apps.youtube.music";
    private static final String PKG_SPOTIFY = "com.spotify.music";
    private static final String PKG_CHROME = "com.android.chrome";

    // Cache p/ a varredura de 700 ms nao bater no PackageManager a toa.
    private static volatile String sLastNotedPkg = null;
    private static volatile String sCheckedPkg = null;
    private static volatile boolean sCheckedEligible = false;

    private LastAppSlot() {}

    /** Apps fixos na dock/barra (e sistema) nunca ocupam o slot. */
    static boolean isFixedOrSystem(String pkg) {
        if (pkg == null || pkg.isEmpty()) return true;
        if ("com.apm888.launcher.v3".equals(pkg)) return true;      // Home (nos)
        if ("com.waze".equals(pkg)) return true;                    // Waze
        if ("com.google.android.apps.maps".equals(pkg)) return true; // fallback do Waze
        if ("com.apple.android.music".equals(pkg)) return true;     // Music
        if ("com.google.android.youtube".equals(pkg)) return true;  // YT Prem
        if ("com.vialsoft.radarbot_free".equals(pkg)) return true;  // pilula Radar
        if ("com.vialsoft.radarbot".equals(pkg)) return true;       // pilula Radar
        if (pkg.startsWith("com.android.systemui")) return true;
        if (pkg.contains("inputmethod")) return true;               // teclado
        if (pkg.startsWith("com.android.launcher")) return true;
        if (pkg.endsWith(".launcher")) return true;
        return false;
    }

    /** Elegivel = nao fixo, instalado e abrivel (tem launch intent). */
    static boolean isEligible(Context ctx, String pkg) {
        if (isFixedOrSystem(pkg)) return false;
        if (pkg.equals(sCheckedPkg)) return sCheckedEligible;
        boolean ok = false;
        try {
            PackageManager pm = ctx.getPackageManager();
            pm.getPackageInfo(pkg, 0);
            ok = pm.getLaunchIntentForPackage(pkg) != null;
        } catch (Throwable ignored) {
            ok = false;
        }
        sCheckedPkg = pkg;
        sCheckedEligible = ok;
        return ok;
    }

    /**
     * Registra o app em primeiro plano. Retorna true se o slot mudou
     * (quem chamou atualiza a dock na tela).
     */
    static boolean noteForegroundApp(Context ctx, String pkg) {
        if (ctx == null || pkg == null || pkg.equals(sLastNotedPkg)) return false;
        if (!isEligible(ctx, pkg)) return false;
        sLastNotedPkg = pkg;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (pkg.equals(prefs.getString(KEY_LAST_PKG, null))) return false;
        prefs.edit()
                .putString(KEY_LAST_PKG, pkg)
                .putString(KEY_LAST_LABEL, shortLabel(ctx, pkg))
                .apply();
        return true;
    }

    /** Escolha manual pelo painel Apps: vale ate o proximo app usado. */
    static void setManual(Context ctx, String pkg, String label) {
        if (ctx == null || pkg == null) return;
        sLastNotedPkg = pkg;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_LAST_PKG, pkg)
                .putString(KEY_LAST_LABEL, shortLabel(ctx, pkg))
                .apply();
    }

    /** Pacote que o slot deve mostrar agora. */
    static String currentPkg(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String last = prefs.getString(KEY_LAST_PKG, null);
        if (isEligible(ctx, last)) return last;
        // Semente: o antigo fixado (ex.: YouTube Music) se for elegivel.
        String legacy = prefs.getString(KEY_LEGACY_PKG, null);
        if (isEligible(ctx, legacy)) return legacy;
        // Padrao inicial pedido: YouTube Music.
        if (isEligible(ctx, PKG_YT_MUSIC)) return PKG_YT_MUSIC;
        if (isEligible(ctx, PKG_SPOTIFY)) return PKG_SPOTIFY;
        if (isEligible(ctx, PKG_CHROME)) return PKG_CHROME;
        return PKG_YT_MUSIC;
    }

    static String currentLabel(Context ctx) {
        return shortLabel(ctx, currentPkg(ctx));
    }

    /** Rotulo curto p/ caber na dock de 80dp. */
    static String shortLabel(Context ctx, String pkg) {
        if (pkg == null) return "App";
        if (PKG_YT_MUSIC.equals(pkg)) return "YT Music";
        if (PKG_SPOTIFY.equals(pkg)) return "Spotify";
        if (PKG_CHROME.equals(pkg)) return "Chrome";
        try {
            PackageManager pm = ctx.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(ai);
            if (label != null && label.length() > 0) return label.toString();
        } catch (Throwable ignored) {}
        return "App";
    }

    /** Icone real do app, ou null (quem chama usa a estrela de fallback). */
    static Drawable icon(Context ctx, String pkg) {
        if (pkg == null) return null;
        try {
            return ctx.getPackageManager().getApplicationIcon(pkg);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
