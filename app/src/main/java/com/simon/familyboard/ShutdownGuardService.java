package com.simon.familyboard;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.UserManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Narrowly scoped guard watching only com.amazon.tv.quicksettings window changes (no key filtering).
 * 1) Automatically dismisses Fire OS's EU ErP 4-hour inactivity popup (ShutdownTimerWarningActivity).
 * 2) Automatically opens Family Board when the Fire TV wakes from standby (ACTION_SCREEN_ON)
 *    or finishes cold booting (when Auto-start is enabled in Store).
 */
public final class ShutdownGuardService extends AccessibilityService {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private long lastHandledMs = 0L;
    private long lastAutoLaunchMs = 0L;
    private BroadcastReceiver screenReceiver;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        registerScreenReceiver();

        // On cold boot (within first 3 minutes of uptime), schedule Family Board launch once unlocked
        if (SystemClock.elapsedRealtime() < 180_000L) {
            ui.postDelayed(() -> triggerAutoLaunchIfEnabled(4000L), 2000L);
        }
    }

    @Override
    public void onDestroy() {
        if (screenReceiver != null) {
            try { unregisterReceiver(screenReceiver); } catch (Exception ignored) {}
            screenReceiver = null;
        }
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void registerScreenReceiver() {
        if (screenReceiver != null) return;
        screenReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (intent != null && Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                    triggerAutoLaunchIfEnabled(1800L);
                }
            }
        };
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        registerReceiver(screenReceiver, f);
    }

    private void triggerAutoLaunchIfEnabled(long delayMs) {
        try {
            UserManager um = (UserManager) getSystemService(USER_SERVICE);
            if (um != null && !um.isUserUnlocked()) return;
            if (!Store.get(this).isAutoStartEnabled()) return;
            if (MainActivity.isCurrentlyForeground()) return;

            long now = SystemClock.elapsedRealtime();
            if (now - lastAutoLaunchMs < 6000L) return;
            lastAutoLaunchMs = now;

            LocalWebServer.ensureStarted(this);
            // Launch cleanly after Fire OS / HomeKeyService settles on wake/boot
            BootReceiver.scheduleBoardLaunch(this, delayMs);
            // Safety second check in case HomeKeyService redirected Amazon Home right after wake
            ui.postDelayed(() -> {
                try {
                    if (Store.get(this).isAutoStartEnabled() && !MainActivity.isCurrentlyForeground()) {
                        BootReceiver.scheduleBoardLaunch(this, 300L);
                    }
                } catch (Exception ignored) {}
            }, delayMs + 3200L);
        } catch (Exception ignored) {}
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence cls = event.getClassName();
        if (cls == null) return;
        String name = cls.toString();
        if (!name.contains("ShutdownTimerWarningActivity")) return;

        long now = System.currentTimeMillis();
        if (now - lastHandledMs < 3000L) return;
        lastHandledMs = now;

        ui.postDelayed(this::dismissShutdownWarning, 600L);
    }

    private void dismissShutdownWarning() {
        boolean clicked = false;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null) {
            try {
                AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                if (focused != null) {
                    if (focused.isClickable()) {
                        clicked = focused.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    }
                    focused.recycle();
                }
                if (!clicked) {
                    clicked = clickFirstClickable(root);
                }
            } finally {
                root.recycle();
            }
        }
        if (!clicked) {
            performGlobalAction(GLOBAL_ACTION_BACK);
        }
        if (MainActivity.isRunning()) {
            ui.postDelayed(() -> BootReceiver.scheduleBoardLaunch(this, 200L), 400L);
        }
    }

    private static boolean clickFirstClickable(AccessibilityNodeInfo root) {
        Deque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        while (!q.isEmpty()) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null) continue;
            if (n.isClickable() && n.isEnabled()) {
                boolean ok = n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                if (ok) return true;
            }
            int count = n.getChildCount();
            for (int i = 0; i < count; i++) {
                AccessibilityNodeInfo ch = n.getChild(i);
                if (ch != null) q.add(ch);
            }
        }
        return false;
    }

    @Override
    public void onInterrupt() {}
}
