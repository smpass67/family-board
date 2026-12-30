package com.simon.familyboard;

import android.app.Activity;
import android.os.Bundle;
import android.os.PowerManager;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

/**
 * Always-on full-screen dark-mode Family Board activity.
 * Holds FLAG_KEEP_SCREEN_ON + SCREEN_BRIGHT_WAKE_LOCK so the TV stays on continuously:
 * 06:00-23:00 shows the full Family Board; 23:00-06:00 switches to a pure-black dimmed floating clock.
 */
public final class MainActivity extends Activity {
    private static volatile boolean running = false;
    private static volatile long lastPausedMs = 0L;
    private DashboardView dashboard;
    private PowerManager.WakeLock wakeLock;

    public static boolean isRunning() {
        return running || (System.currentTimeMillis() - lastPausedMs < 15_000L);
    }

    public static boolean isCurrentlyForeground() {
        return running;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LocalWebServer.ensureStarted(this);
        dashboard = new DashboardView(this, true);
        setContentView(dashboard);
        hideSystemUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        running = true;
        hideSystemUi();
        acquireWakeLock();
        if (dashboard != null) dashboard.startLoops();
    }

    @Override
    protected void onPause() {
        running = false;
        lastPausedMs = System.currentTimeMillis();
        if (dashboard != null) dashboard.stopLoops();
        releaseWakeLock();
        super.onPause();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (dashboard != null && dashboard.handleRemoteWake()) {
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SETTINGS) {
            if (dashboard != null) dashboard.openQrSetup();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @SuppressWarnings("deprecation")
    private void acquireWakeLock() {
        try {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                if (pm != null) {
                    wakeLock = pm.newWakeLock(
                            PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ON_AFTER_RELEASE,
                            "FamilyBoard:AlwaysOn");
                    wakeLock.setReferenceCounted(false);
                }
            }
            if (wakeLock != null && !wakeLock.isHeld()) {
                wakeLock.acquire();
            }
        } catch (Exception ignored) {}
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Exception ignored) {}
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }
}
