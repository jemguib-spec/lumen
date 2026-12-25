// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.TextView;

/**
 * Fond d'un mot à choisir (onglet, filtre, bouton) : rien au repos, un filet quand c'est le choix en
 * cours, le trait de lumière quand il est sélectionné. Remplace les pastilles blanches.
 */
final class LineBg extends Drawable {
    private final View host;
    private final Paint p = new Paint();
    private final int hair, thick;
    private int color;
    private boolean chosen;
    private float level;
    private ValueAnimator anim;

    LineBg(MainActivity a, View host) {
        this.host = host;
        hair = a.ui.hair();
        thick = Lit.thick(a);
    }

    /** Couleur propre du trait (0 : celle de la sélection). */
    LineBg color(int c) { color = c; return this; }

    void set(boolean chosen, boolean focused) {
        this.chosen = chosen;
        float to = focused ? 1f : 0f;
        if (anim != null) anim.cancel();
        if (level != to) {
            anim = ValueAnimator.ofFloat(level, to);
            anim.setDuration(Motion.FOCUS);
            anim.setInterpolator(Motion.EASE);
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator va) { level = (Float) va.getAnimatedValue(); invalidateSelf(); }
            });
            anim.start();
        }
        invalidateSelf();
    }

    @Override public void draw(Canvas c) {
        float l = getBounds().left + host.getPaddingLeft(), r = getBounds().right - host.getPaddingRight(), b = getBounds().bottom;
        int lit = color != 0 ? color : Palette.SELECTED;
        if (chosen) {
            p.setColor((lit & 0x00FFFFFF) | 0x80000000);
            c.drawRect(l, b - hair, r, b, p);
        }
        if (level <= 0f) return;
        p.setColor(lit);
        c.drawRect(l, b - thick, l + (r - l) * level, b, p);
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter f) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    /** Éclaire un mot : plein s'il est choisi ou sélectionné, estompé sinon ; son trait suit. */
    static void style(MainActivity a, TextView v, boolean chosen, boolean focused) {
        if (!(v.getBackground() instanceof LineBg)) {
            v.setBackground(new LineBg(a, v));
            Lit.noHighlight(v);
        }
        ((LineBg) v.getBackground()).set(chosen, focused);
        v.setTextColor(focused || chosen ? 0xFFFFFFFF : Palette.TEXT_2);
    }
}
