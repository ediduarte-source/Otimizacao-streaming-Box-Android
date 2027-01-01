package com.apm888.launcher.v4;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * So registra o boot no log. O ADB via Wi-Fi (persist.adb.tcp.port=5555)
 * e o Tailscale ja sao garantidos na propria box, nao e papel do launcher
 * mexer nisso.
 */
public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "APM888-Boot";

    @Override
    public void onReceive(Context context, Intent intent) {
        Log.i(TAG, "Boot concluido: " + (intent == null ? "?" : intent.getAction()));
        FloatingHomeService.startIfAllowed(context);
    }
}
