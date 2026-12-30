package com.simon.familyboard;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

/**
 * Launches Family Board automatically after Fire TV cold boot when enabled.
 */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)) return;
        if (!Store.get(ctx).isAutoStartEnabled()) return;
        LocalWebServer.ensureStarted(ctx);
        scheduleBoardLaunch(ctx, 5000L);
        scheduleBoardLaunch(ctx, 12000L);
    }

    static void scheduleBoardLaunch(Context ctx, long delayMs) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent launch = new Intent(ctx, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            int reqCode = delayMs > 8000L ? 9102 : 9101;
            PendingIntent pi = PendingIntent.getActivity(ctx, reqCode, launch,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delayMs, pi);
        } catch (Exception ignored) {}
    }
}
