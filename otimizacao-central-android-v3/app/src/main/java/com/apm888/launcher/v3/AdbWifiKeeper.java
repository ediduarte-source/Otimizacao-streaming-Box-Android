package com.apm888.launcher.v3;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Mantem o ADB Wi-Fi (porta 5555) ligado em todo boot da box.
 *
 * Estrategia (Android 9, sem garantia de root):
 * 1) Se a porta 5555 ja responde localmente, nada a fazer.
 * 2) Tenta via "su" (firmwares de box frequentemente sao root/permissivos):
 *    setprop persist.adb.tcp.port 5555 (sobrevive a reboot: o adbd le essa
 *    propriedade ao subir) + service.adb.tcp.port + restart do adbd.
 * 3) Tenta via SystemProperties por reflexao (hidden API liberada pelo
 *    instalador). Em SELinux enforcing isso e negado para app comum; a
 *    tentativa e inofensiva e fica registrada.
 * A via principal e confiavel e o instalador/ script
 * scripts/adb-wifi-sempre-ligado.sh, que aplica a propriedade persistente
 * uma unica vez via shell do ADB. Este keeper e a rede de seguranca a cada
 * boot/inicio do launcher. Tudo em thread separada, nunca quebra a home.
 * Resultado salvo em SharedPreferences ("adb_wifi_status") e no logcat.
 */
final class AdbWifiKeeper {
    private static final String TAG = "AdbWifiKeeper";
    static final int ADB_PORT = 5555;
    private static boolean sAttemptedThisProcess = false;

    private AdbWifiKeeper() {
    }

    static void ensureAdbWifi(final Context ctx) {
        synchronized (AdbWifiKeeper.class) {
            if (sAttemptedThisProcess) return;
            sAttemptedThisProcess = true;
        }
        final Context app = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String status;
                try {
                    status = doEnsure();
                } catch (Throwable t) {
                    status = "erro: " + t;
                }
                Log.i(TAG, status);
                try {
                    SharedPreferences prefs = app.getSharedPreferences("apm888_v3_prefs", Context.MODE_PRIVATE);
                    prefs.edit()
                            .putString("adb_wifi_status", status)
                            .putLong("adb_wifi_status_at", System.currentTimeMillis())
                            .apply();
                } catch (Throwable ignored) {
                }
            }
        }, "adb-wifi-keeper").start();
    }

    private static String doEnsure() {
        if (isPortOpen()) return "porta 5555 ja aberta";
        // Da um tempo para o adbd subir sozinho no boot antes de intervir.
        sleepQuiet(4000);
        if (isPortOpen()) return "porta 5555 aberta apos espera do boot";

        if (trySu()) {
            sleepQuiet(2500);
            if (isPortOpen()) return "ativado via su (persist.adb.tcp.port=5555)";
        }
        if (trySystemProperties()) {
            sleepQuiet(2500);
            if (isPortOpen()) return "ativado via SystemProperties";
        }
        return "nao foi possivel ativar sem root/shell; aplicar uma vez via "
                + "scripts/adb-wifi-sempre-ligado.sh (persist.adb.tcp.port)";
    }

    private static boolean isPortOpen() {
        Socket socket = null;
        try {
            socket = new Socket();
            socket.connect(new InetSocketAddress("127.0.0.1", ADB_PORT), 700);
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (socket != null) {
                try { socket.close(); } catch (Throwable ignored) { }
            }
        }
    }

    private static boolean trySu() {
        String[] suPaths = {"su", "/system/xbin/su", "/system/bin/su", "/sbin/su"};
        String cmd = "setprop persist.adb.tcp.port 5555; "
                + "setprop service.adb.tcp.port 5555; "
                + "stop adbd; start adbd";
        for (String su : suPaths) {
            try {
                Process p = Runtime.getRuntime().exec(new String[]{su, "-c", cmd});
                drain(p);
                if (p.waitFor() == 0) return true;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private static boolean trySystemProperties() {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method set = sp.getMethod("set", String.class, String.class);
            set.invoke(null, "persist.adb.tcp.port", "5555");
            set.invoke(null, "service.adb.tcp.port", "5555");
            set.invoke(null, "ctl.restart", "adbd");
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void drain(Process p) {
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            while (r.readLine() != null) {
                // descarta
            }
        } catch (Throwable ignored) {
        }
    }

    private static void sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
