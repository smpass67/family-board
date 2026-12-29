package com.simon.familyboard;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.util.EnumMap;
import java.util.Map;

/**
 * Clean dark-mode modal showing a scannable QR code to add tasks, meals, bin days,
 * sticky notes, and Google Calendars from any phone on home Wi-Fi.
 */
public final class QrDialog {

    public static void show(Context ctx, Runnable onRefreshNow) {
        Dialog dlg = new Dialog(ctx);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        float d = ctx.getResources().getDisplayMetrics().density;
        int pad = (int) (28 * d);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF0F172A);
        bg.setCornerRadius(18 * d);
        bg.setStroke((int) (1.5f * d), 0xFF38BDF8);
        root.setBackground(bg);

        TextView title = new TextView(ctx);
        title.setText("Add Task & Manage Family Board");
        title.setTextColor(0xFFF8FAFC);
        title.setTextSize(20);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        root.addView(title);

        TextView sub = new TextView(ctx);
        sub.setText("Scan with any phone on your home Wi-Fi to add tasks, post a sticky note, plan dinners, set bin days, or manage Google Calendars.");
        sub.setTextColor(0xFF94A3B8);
        sub.setTextSize(13);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams((int) (470 * d), LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = (int) (8 * d);
        subLp.bottomMargin = (int) (18 * d);
        root.addView(sub, subLp);

        String url = LocalWebServer.getUrl();

        ImageView qrImg = new ImageView(ctx);
        int qrPx = (int) (210 * d);
        Bitmap bmp = makeQr(url, qrPx);
        if (bmp != null) qrImg.setImageBitmap(bmp);
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(qrPx, qrPx);
        qrImg.setPadding((int) (10 * d), (int) (10 * d), (int) (10 * d), (int) (10 * d));
        GradientDrawable qrBg = new GradientDrawable();
        qrBg.setColor(Color.WHITE);
        qrBg.setCornerRadius(12 * d);
        qrImg.setBackground(qrBg);
        root.addView(qrImg, qrLp);

        TextView urlTxt = new TextView(ctx);
        urlTxt.setText(url);
        urlTxt.setTextColor(0xFF38BDF8);
        urlTxt.setTextSize(18);
        urlTxt.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        LinearLayout.LayoutParams urlLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        urlLp.topMargin = (int) (14 * d);
        urlLp.bottomMargin = (int) (18 * d);
        root.addView(urlTxt, urlLp);

        LinearLayout btnRow = new LinearLayout(ctx);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);

        TextView refreshBtn = makeButton(ctx, "Refresh Now", d);
        refreshBtn.setOnClickListener(v -> {
            if (onRefreshNow != null) onRefreshNow.run();
            dlg.dismiss();
        });
        LinearLayout.LayoutParams b1Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        b1Lp.rightMargin = (int) (14 * d);
        btnRow.addView(refreshBtn, b1Lp);

        TextView closeBtn = makeButton(ctx, "Close", d);
        closeBtn.setOnClickListener(v -> dlg.dismiss());
        btnRow.addView(closeBtn);

        root.addView(btnRow);

        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        dlg.show();
        closeBtn.requestFocus();
    }

    private static TextView makeButton(Context ctx, String label, float d) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(0xFFF8FAFC);
        tv.setTextSize(14);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setPadding((int) (22 * d), (int) (10 * d), (int) (22 * d), (int) (10 * d));
        tv.setFocusable(true);
        tv.setClickable(true);
        styleBtn(tv, false, d);
        tv.setOnFocusChangeListener((View v, boolean hasFocus) -> styleBtn(tv, hasFocus, d));
        return tv;
    }

    private static void styleBtn(TextView tv, boolean focused, float d) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(10 * d);
        if (focused) {
            g.setColor(0xFF38BDF8);
            tv.setTextColor(0xFF04101F);
        } else {
            g.setColor(0xFF1E293B);
            g.setStroke((int) d, 0xFF334155);
            tv.setTextColor(0xFFF1F5F9);
        }
        tv.setBackground(g);
    }

    private static Bitmap makeQr(String text, int size) {
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.MARGIN, 1);
            BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints);
            int w = m.getWidth();
            int h = m.getHeight();
            int[] pixels = new int[w * h];
            for (int y = 0; y < h; y++) {
                int off = y * w;
                for (int x = 0; x < w; x++) {
                    pixels[off + x] = m.get(x, y) ? Color.BLACK : Color.WHITE;
                }
            }
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
            bmp.setPixels(pixels, 0, w, 0, 0, w, h);
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }
}
