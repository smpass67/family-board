package com.simon.familyboard;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Random;

/**
 * Pure-black burn-in-safe night screensaver overlay with a dimmed clock & subtle date
 * that fades smoothly to a new random screen position every 20 seconds.
 */
public final class FloatingClockView extends FrameLayout {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm", Locale.UK);
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK);

    private final LinearLayout clockGroup;
    private final TextView timeTv;
    private final TextView dateTv;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Random rng = new Random();
    private final float d;
    private boolean running;

    private final Runnable tickRunnable = new Runnable() {
        @Override public void run() {
            if (!running) return;
            updateText();
            ui.postDelayed(this, 10_000L);
        }
    };

    private final Runnable moveRunnable = new Runnable() {
        @Override public void run() {
            if (!running) return;
            hopToRandomPosition(true);
            ui.postDelayed(this, 20_000L);
        }
    };

    public FloatingClockView(Context ctx) {
        super(ctx);
        this.d = ctx.getResources().getDisplayMetrics().density;
        setBackgroundColor(Color.BLACK);

        clockGroup = new LinearLayout(ctx);
        clockGroup.setOrientation(LinearLayout.VERTICAL);
        clockGroup.setGravity(Gravity.CENTER_HORIZONTAL);

        timeTv = new TextView(ctx);
        timeTv.setTextColor(0xFF4B5563); // Soft dimmed slate-grey for dark rooms & panel longevity
        timeTv.setTextSize(68f);
        timeTv.setSingleLine(true);
        timeTv.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        timeTv.setIncludeFontPadding(false);
        clockGroup.addView(timeTv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        dateTv = new TextView(ctx);
        dateTv.setTextColor(0xFF334155);
        dateTv.setTextSize(15f);
        dateTv.setSingleLine(true);
        dateTv.setAllCaps(true);
        dateTv.setLetterSpacing(0.14f);
        dateTv.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Math.round(4 * d);
        clockGroup.addView(dateTv, dlp);

        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        addView(clockGroup, lp);

        updateText();
    }

    public void startFloating() {
        if (running) return;
        running = true;
        updateText();
        post(() -> hopToRandomPosition(false));
        ui.removeCallbacksAndMessages(null);
        ui.postDelayed(tickRunnable, 10_000L);
        ui.postDelayed(moveRunnable, 20_000L);
    }

    public void stopFloating() {
        running = false;
        ui.removeCallbacksAndMessages(null);
        clockGroup.animate().cancel();
    }

    private void updateText() {
        timeTv.setText(LocalTime.now().format(TIME_FMT));
        dateTv.setText(LocalDate.now().format(DATE_FMT));
    }

    private void hopToRandomPosition(boolean animate) {
        int parentW = getWidth();
        int parentH = getHeight();
        if (parentW <= 0 || parentH <= 0) return;

        clockGroup.measure(
                MeasureSpec.makeMeasureSpec(parentW, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(parentH, MeasureSpec.AT_MOST));
        int cw = Math.max(clockGroup.getMeasuredWidth(), Math.round(220 * d));
        int ch = Math.max(clockGroup.getMeasuredHeight(), Math.round(110 * d));

        int marginX = Math.round(56 * d);
        int marginY = Math.round(48 * d);
        int maxX = Math.max(marginX, parentW - cw - marginX);
        int maxY = Math.max(marginY, parentH - ch - marginY);

        final float nx = marginX + rng.nextInt(Math.max(1, maxX - marginX + 1));
        final float ny = marginY + rng.nextInt(Math.max(1, maxY - marginY + 1));

        if (!animate) {
            clockGroup.setTranslationX(nx);
            clockGroup.setTranslationY(ny);
            clockGroup.setAlpha(1f);
            return;
        }

        clockGroup.animate().alpha(0f).setDuration(600).withEndAction(() -> {
            if (!running) return;
            clockGroup.setTranslationX(nx);
            clockGroup.setTranslationY(ny);
            clockGroup.animate().alpha(1f).setDuration(800).start();
        }).start();
    }
}
