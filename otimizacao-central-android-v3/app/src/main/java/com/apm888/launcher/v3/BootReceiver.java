package com.apm888.launcher.v3;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** A cada boot da box, garante o ADB Wi-Fi (5555) ligado. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            AdbWifiKeeper.ensureAdbWifi(context);
        }
    }
}
