package com.picospace.cleaner;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;

/**
 * Receives PackageInstaller status callbacks. PENDING_USER_ACTION must start the
 * confirmation Intent from the system; final status is stored locally so the panel can
 * report it when the user returns to the app.
 */
public final class InstallResultReceiver extends BroadcastReceiver {
    static final String PREFS = "pico_space_transfer";
    static final String KEY_STATUS = "last_install_status";
    static final String KEY_MESSAGE = "last_install_message";

    @Override public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            try {
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(confirm);
                }
            } catch (Throwable ignored) {}
            return;
        }
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit()
                .putInt(KEY_STATUS, status)
                .putString(KEY_MESSAGE, message == null ? "" : message)
                .apply();
    }
}
