// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Cadran d'un chauffage : un arc de 270° ouvert en bas, rempli jusqu'à la température voulue,
 * avec un petit repère blanc à la température de la pièce. Dessiné, net à toutes les tailles.
 */
final class Dial extends Drawable {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), arc = new Paint(Paint.ANTI_ALIAS_FLAG), mark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private float stroke;
    private float target = -1, current = -1; // 0..1 sur l'arc, -1 : rien

    Dial(float strokePx) {
        stroke = strokePx;
        for (Paint p : new Paint[]{track, arc, mark}) { p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); }
        track.setColor(0x1FFFFFFF);
        arc.setColor(0xFFFF8A4C);
        mark.setColor(0xFFF5F7FA);
    }

    /** Positions sur l'arc (0 = minimum, 1 = maximum) ; une valeur hors de 0..1 n'est pas dessinée. */
    void set(float target, float current, int color) {
        this.target = target;
        this.current = current;
        arc.setColor(color);
        invalidateSelf();
    }

    /** Position d'une température entre deux bornes, -1 si inconnue. */
    static float at(double v, double min, double max) {
        if (Double.isNaN(v) || max <= min) return -1;
        return (float) Math.max(0, Math.min(1, (v - min) / (max - min)));
    }

    @Override public void draw(Canvas c) {
        float s = Math.min(getBounds().width(), getBounds().height());
        float cx = getBounds().exactCenterX(), cy = getBounds().exactCenterY(), r = s / 2f - stroke;
        box.set(cx - r, cy - r, cx + r, cy + r);
        track.setStrokeWidth(stroke);
        arc.setStrokeWidth(stroke);
        mark.setStrokeWidth(Math.max(2f, stroke * 0.28f));
        c.drawArc(box, 135, 270, false, track);
        if (target >= 0) c.drawArc(box, 135, Math.max(0.5f, 270 * target), false, arc);
        if (current >= 0) {
            // repère : un court trait en travers de l'arc, à la température de la pièce
            double ang = Math.toRadians(135 + 270 * current);
            float in = r - stroke * 0.9f, out = r + stroke * 0.9f;
            c.drawLine(cx + (float) Math.cos(ang) * in, cy + (float) Math.sin(ang) * in,
                    cx + (float) Math.cos(ang) * out, cy + (float) Math.sin(ang) * out, mark);
        }
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter cf) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
