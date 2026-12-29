package com.simon.familyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Crisp miniature wheelie-bin icon drawn on Canvas for Food / Green / Blue / All bin badges.
 */
public final class BinIconView extends View {
    private int binColor = 0xFF22C55E;
    private boolean multi = false;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path body = new Path();
    private final RectF rect = new RectF();

    public BinIconView(Context ctx) {
        super(ctx);
    }

    public void setBinStyle(int color, boolean isAll) {
        this.binColor = color;
        this.multi = isAll;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth();
        float h = getHeight();
        float s = Math.min(w, h);
        float ox = (w - s) / 2f;
        float oy = (h - s) / 2f;

        if (multi) {
            // Draw three colourful mini dots/bars representing Food + Green + Blue bins together
            p.setStyle(Paint.Style.FILL);
            float r = s * 0.16f;
            float cy = oy + s * 0.50f;
            p.setColor(0xFFF59E0B); // Food
            c.drawCircle(ox + s * 0.22f, cy, r, p);
            p.setColor(0xFF22C55E); // Green
            c.drawCircle(ox + s * 0.50f, cy, r, p);
            p.setColor(0xFF3B82F6); // Blue
            c.drawCircle(ox + s * 0.78f, cy, r, p);
            return;
        }

        // Lid handle
        p.setStyle(Paint.Style.FILL);
        p.setColor(binColor);
        rect.set(ox + s * 0.36f, oy + s * 0.10f, ox + s * 0.64f, oy + s * 0.20f);
        c.drawRoundRect(rect, s * 0.04f, s * 0.04f, p);

        // Lid bar
        rect.set(ox + s * 0.16f, oy + s * 0.19f, ox + s * 0.84f, oy + s * 0.30f);
        c.drawRoundRect(rect, s * 0.05f, s * 0.05f, p);

        // Tapered wheelie-bin body
        body.reset();
        body.moveTo(ox + s * 0.22f, oy + s * 0.34f);
        body.lineTo(ox + s * 0.78f, oy + s * 0.34f);
        body.lineTo(ox + s * 0.72f, oy + s * 0.88f);
        body.lineTo(ox + s * 0.28f, oy + s * 0.88f);
        body.close();
        c.drawPath(body, p);

        // Subtle vertical ridges inside bin body
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, s * 0.07f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(0x66090D16);
        c.drawLine(ox + s * 0.41f, oy + s * 0.45f, ox + s * 0.43f, oy + s * 0.77f, p);
        c.drawLine(ox + s * 0.59f, oy + s * 0.45f, ox + s * 0.57f, oy + s * 0.77f, p);
    }
}
