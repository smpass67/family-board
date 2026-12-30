package com.simon.familyboard;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Narrowly scoped guard watching only com.amazon.tv.quicksettings window changes (no key filtering).
 * If Fire OS's EU ErP 4-hour inactivity popup (ShutdownTimerWarningActivity) appears,
 * clicks Continue / dismisses it automatically so the always-on Family Board stays awake.
 */
public final class ShutdownGuardService extends AccessibilityService {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private long lastHandledMs = 0L;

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

        // Give the dialog a brief moment to lay out its Continue button, then click or dismiss it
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
        // If Family Board was open, ensure it stays in front
        if (MainActivity.isRunning()) {
            ui.postDelayed(() -> {
                try {
                    Intent i = new Intent(this, MainActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                    startActivity(i);
                } catch (Exception ignored) {}
            }, 500L);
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
