package com.simon.familyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Crisp custom vector weather icons drawn on Canvas for dark-mode TV legibility.
 */
public final class WeatherIconView extends View {
    private WeatherClient.IconType type = WeatherClient.IconType.CLOUDY;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF oval = new RectF();

    public WeatherIconView(Context ctx) {
        super(ctx);
    }

    public void setIcon(WeatherClient.IconType t) {
        this.type = t != null ? t : WeatherClient.IconType.CLOUDY;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth();
        float h = getHeight();
        float s = Math.min(w, h);
        float cx = w / 2f;
        float cy = h / 2f;

        switch (type) {
            case SUN:
                drawSun(c, cx, cy, s * 0.24f, s * 0.40f);
                break;
            case MOON:
                drawMoon(c, cx, cy, s * 0.30f);
                break;
            case PARTLY_CLOUDY:
                drawSun(c, cx - s * 0.14f, cy - s * 0.14f, s * 0.16f, s * 0.28f);
                drawCloud(c, cx + s * 0.05f, cy + s * 0.10f, s * 0.72f, 0xFFE2E8F0);
                break;
            case CLOUDY:
                drawCloud(c, cx - s * 0.08f, cy - s * 0.08f, s * 0.56f, 0xFF94A3B8);
                drawCloud(c, cx + s * 0.05f, cy + s * 0.08f, s * 0.76f, 0xFFE2E8F0);
                break;
            case FOG:
                drawCloud(c, cx, cy - s * 0.08f, s * 0.68f, 0xFFCBD5E1);
                drawFogLines(c, cx, cy + s * 0.22f, s);
                break;
            case DRIZZLE:
                drawCloud(c, cx, cy - s * 0.10f, s * 0.72f, 0xFFCBD5E1);
                drawDrops(c, cx, cy + s * 0.18f, s, 2);
                break;
            case RAIN:
                drawCloud(c, cx, cy - s * 0.12f, s * 0.74f, 0xFF94A3B8);
                drawDrops(c, cx, cy + s * 0.17f, s, 3);
                break;
            case SNOW:
                drawCloud(c, cx, cy - s * 0.12f, s * 0.74f, 0xFFCBD5E1);
                drawSnow(c, cx, cy + s * 0.22f, s);
                break;
            case STORM:
                drawCloud(c, cx, cy - s * 0.14f, s * 0.74f, 0xFF64748B);
                drawBolt(c, cx, cy + s * 0.10f, s);
                break;
        }
    }

    private void drawSun(Canvas c, float cx, float cy, float r, float rayOut) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(Math.max(2f, r * 0.26f));
        p.setColor(0xFFFBBF24);
        float rayIn = r * 1.32f;
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4.0;
            c.drawLine(
                    (float) (cx + Math.cos(a) * rayIn), (float) (cy + Math.sin(a) * rayIn),
                    (float) (cx + Math.cos(a) * rayOut), (float) (cy + Math.sin(a) * rayOut), p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFDE047);
        c.drawCircle(cx, cy, r, p);
    }

    private void drawMoon(Canvas c, float cx, float cy, float r) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFDE68A);
        c.drawCircle(cx, cy, r, p);
        p.setColor(0xFF111827);
        c.drawCircle(cx + r * 0.38f, cy - r * 0.22f, r * 0.82f, p);
    }

    private void drawCloud(Canvas c, float cx, float cy, float width, int color) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        float r1 = width * 0.24f;
        float r2 = width * 0.30f;
        float r3 = width * 0.21f;
        c.drawCircle(cx - width * 0.22f, cy + r1 * 0.15f, r1, p);
        c.drawCircle(cx + width * 0.02f, cy - r2 * 0.20f, r2, p);
        c.drawCircle(cx + width * 0.25f, cy + r3 * 0.20f, r3, p);
        oval.set(cx - width * 0.36f, cy + r1 * 0.10f, cx + width * 0.36f, cy + r1 * 1.15f);
        c.drawRoundRect(oval, r1 * 0.5f, r1 * 0.5f, p);
    }

    private void drawDrops(Canvas c, float cx, float cy, float s, int count) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(Math.max(2f, s * 0.065f));
        p.setColor(0xFF38BDF8);
        float spread = s * 0.18f;
        float startX = cx - (count - 1) * spread / 2f;
        for (int i = 0; i < count; i++) {
            float x = startX + i * spread;
            float y = cy + (i % 2 == 1 ? s * 0.06f : 0f);
            c.drawLine(x, y, x - s * 0.05f, y + s * 0.16f, p);
        }
    }

    private void drawFogLines(Canvas c, float cx, float cy, float s) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(Math.max(2f, s * 0.055f));
        p.setColor(0xFF94A3B8);
        c.drawLine(cx - s * 0.28f, cy, cx + s * 0.28f, cy, p);
        c.drawLine(cx - s * 0.20f, cy + s * 0.12f, cx + s * 0.22f, cy + s * 0.12f, p);
    }

    private void drawSnow(Canvas c, float cx, float cy, float s) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFE0F2FE);
        float r = Math.max(2.2f, s * 0.048f);
        c.drawCircle(cx - s * 0.18f, cy, r, p);
        c.drawCircle(cx, cy + s * 0.09f, r, p);
        c.drawCircle(cx + s * 0.18f, cy, r, p);
    }

    private void drawBolt(Canvas c, float cx, float cy, float s) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFACC15);
        path.reset();
        path.moveTo(cx + s * 0.02f, cy - s * 0.02f);
        path.lineTo(cx - s * 0.11f, cy + s * 0.16f);
        path.lineTo(cx - s * 0.01f, cy + s * 0.16f);
        path.lineTo(cx - s * 0.08f, cy + s * 0.34f);
        path.lineTo(cx + s * 0.12f, cy + s * 0.11f);
        path.lineTo(cx + s * 0.02f, cy + s * 0.11f);
        path.close();
        c.drawPath(path, p);
    }
}
