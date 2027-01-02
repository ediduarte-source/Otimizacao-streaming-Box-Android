package com.apm888.launcher.v4;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Controle de versao do launcher (pedido do Edicarlos, 02/01/2027).
 * Mostra versao atual, historico resumido e verifica atualizacao na
 * fonte oficial do projeto: releases do GitHub
 * ediduarte-source/Otimizacao-streaming-Box-Android.
 * Se nao houver release publicada, informa isso sem inventar servidor.
 */
public final class VersionInfo {
    public static final String BUILD_DATE = "02/01/2027";
    private static final String RELEASES_API =
        "https://api.github.com/repos/ediduarte-source/Otimizacao-streaming-Box-Android/releases/latest";
    private static final String PREFS = "apm888_v4";
    private static final String PREF_LAST_CHECK = "version_last_check";
    private static final String PREF_LATEST = "version_latest_known";

    /** Historico resumido (mais recente primeiro). Atualizar a cada versao. */
    public static final String[] HISTORY = {
        "4.3.4 · 02/01/2027 — Card de radar legível: distância grande e completa, placa menor, tipo/fonte curtos.",
        "4.3.3 · 02/01/2027 — Card de radar sem o rótulo de alerta; a distância é o destaque.",
        "4.3.2 · 02/01/2027 — Card de radar enxuto: só distância, limite e status, sem vazar do card.",
        "4.3.1 · 02/01/2027 — Controle de versão nas Configurações: versão atual, histórico e verificação de atualização.",
        "4.3.0 · 02/01/2027 — Base offline de radares e limites (Pardal), fontes separadas de radar/limite, atualização diária.",
        "4.2.2 · 01/01/2027 — Radar, rota e limite atualizando em segundo plano (Waze e Maps).",
        "4.2.1 · 01/01/2027 — Placa de limite com fundo preto e botão flutuante Ed testado.",
        "4.2.0 · 01/01/2027 — Botão flutuante Ed, limite lido da tela e fonte de radar configurável.",
        "4.1.x · 01/01/2027 — Configurações, retomar mídia, capa/fonte reais, letra sempre visível.",
        "4.0.0 · 01/01/2027 — Novo launcher preto a partir do layout JBL do Eclipse Cross.",
    };

    private VersionInfo() {}

    public static String currentName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName == null ? "?" : pi.versionName;
        } catch (Exception e) { return "?"; }
    }

    public static int currentCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionCode;
        } catch (Exception e) { return 0; }
    }

    public static String latestKnown(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(PREF_LATEST, "");
    }

    public static long lastCheck(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(PREF_LAST_CHECK, 0L);
    }

    public static boolean updateAvailable(Context ctx) {
        String latest = latestKnown(ctx);
        return latest.length() > 0 && compare(latest, currentName(ctx)) > 0;
    }

    /** Compara x.y.z; >0 se a mais nova que b. Ignora prefixo v e sufixos. */
    static int compare(String a, String b) {
        int[] pa = parse(a), pb = parse(b);
        for (int i = 0; i < 3; i++) if (pa[i] != pb[i]) return pa[i] - pb[i];
        return 0;
    }

    private static int[] parse(String v) {
        int[] out = {0, 0, 0};
        if (v == null) return out;
        String s = v.trim().toLowerCase();
        if (s.startsWith("v")) s = s.substring(1);
        int dash = s.indexOf('-'); if (dash >= 0) s = s.substring(0, dash);
        String[] parts = s.split("\\.");
        for (int i = 0; i < Math.min(3, parts.length); i++) {
            try { out[i] = Integer.parseInt(parts[i].replaceAll("[^0-9]", "")); }
            catch (Exception e) { out[i] = 0; }
        }
        return out;
    }

    public interface Callback { void onResult(String status); }

    /** Consulta a release mais recente no GitHub (thread propria). */
    public static void checkUpdate(final Context ctx, final Callback cb) {
        final Context app = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                String status;
                HttpURLConnection c = null;
                try {
                    c = (HttpURLConnection) new URL(RELEASES_API).openConnection();
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(10000);
                    c.setRequestProperty("Accept", "application/vnd.github+json");
                    c.setRequestProperty("User-Agent", "APM888-Launcher");
                    int code = c.getResponseCode();
                    if (code == 404) {
                        status = "Nenhuma versão publicada no GitHub ainda";
                    } else if (code != 200) {
                        status = "Não consegui verificar (HTTP " + code + ")";
                    } else {
                        BufferedReader r = new BufferedReader(
                                new InputStreamReader(c.getInputStream(), "UTF-8"));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = r.readLine()) != null) sb.append(line);
                        r.close();
                        String tag = jsonString(sb.toString(), "tag_name");
                        if (tag.length() == 0) {
                            status = "Resposta sem versão identificável";
                        } else {
                            SharedPreferences.Editor e = app
                                .getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
                            e.putString(PREF_LATEST, tag);
                            e.putLong(PREF_LAST_CHECK, System.currentTimeMillis());
                            e.apply();
                            int cmp = compare(tag, currentName(app));
                            status = cmp > 0
                                ? "Nova versão disponível: " + tag
                                : "Você está na versão mais recente (" + currentName(app) + ")";
                        }
                    }
                } catch (Exception e) {
                    status = "Sem conexão para verificar agora";
                } finally {
                    if (c != null) c.disconnect();
                }
                final String s = status;
                new android.os.Handler(android.os.Looper.getMainLooper()).post(
                    new Runnable() { @Override public void run() { cb.onResult(s); } });
            }
        }).start();
    }

    private static String jsonString(String json, String key) {
        String needle = "\"" + key + "\"";
        int i = json.indexOf(needle);
        if (i < 0) return "";
        int colon = json.indexOf(':', i + needle.length());
        if (colon < 0) return "";
        int q1 = json.indexOf('"', colon);
        if (q1 < 0) return "";
        int q2 = json.indexOf('"', q1 + 1);
        if (q2 < 0) return "";
        return json.substring(q1 + 1, q2);
    }
}
