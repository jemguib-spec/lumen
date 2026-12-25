// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

/**
 * Pictogramme du haut de l'accueil (Rechercher, Ambiances, Réglages…). Au repos, il est posé tel quel
 * sur le paysage ; choisi, un disque clair l'éclaire et son nom s'écrit dessous.
 */
final class RoundButton extends Tile {
    static final int SIZE = 72, GAP = 12;

    private final MainActivity a;
    private final Glyph glyph;
    private final TextView name;
    private final View face;
    private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean dot;
    private float lit, litTo;
    private ValueAnimator anim;

    RoundButton(MainActivity act, int glyphType, String title) {
        super(act, title);
        a = act;
        glyph = new Glyph(glyphType, 0xFFFFFFFF);
        final int s = a.u(SIZE);
        face = new View(a) {
            @Override protected void onDraw(Canvas c) {
                float r = getWidth() / 2f;
                int g = Math.round(getWidth() * 0.5f), o = (getWidth() - g) / 2;
                if (lit > 0f) {
                    disc.setColor(Palette.SELECTED);
                    disc.setAlpha(Math.round(255 * lit));
                    c.drawCircle(r, r, r, disc);
                }
                if (lit < 1f) { // l'ombre qui détache le trait blanc d'un ciel clair
                    glyph.setColor(Math.round(70 * (1 - lit)) << 24);
                    glyph.setBounds(o, o + a.u(2), o + g, o + g + a.u(2));
                    glyph.draw(c);
                }
                glyph.setColor(Palette.mix(0xF0FFFFFF, Palette.ON_SELECTED, lit));
                glyph.setBounds(o, o, o + g, o + g);
                glyph.draw(c);
                if (!dot) return;
                disc.setColor(Palette.DANGER_SELECTED);
                c.drawCircle(r + g * 0.42f, r - g * 0.42f, getWidth() * 0.08f, disc);
            }
        };
        addView(face, new LayoutParams(s, s));
        name = a.text(22, "sans-serif-medium", 0xFFFFFFFF);
        name.setText(title);
        name.setSingleLine(true);
        name.setGravity(Gravity.CENTER);
        name.setShadowLayer(a.u(8), 0, 0, Palette.SHADOW);
        name.setAlpha(0f);
        int w = a.u(360); // plus large que le bouton : centré dessous, il déborde des deux côtés
        LayoutParams nl = new LayoutParams(w, LayoutParams.WRAP_CONTENT);
        nl.topMargin = s + a.u(16);
        nl.leftMargin = (s - w) / 2;
        nl.rightMargin = (s - w) / 2;
        addView(name, nl);
    }

    /** Pastille : des notifications attendent. */
    RoundButton dotted() { dot = true; return this; }

    void setGlyph(int type) { glyph.setType(type); face.invalidate(); }

    /** Le premier bouton touche la marge : son nom commence à l'aplomb du bouton au lieu de déborder. */
    void first(boolean on) {
        name.setGravity(on ? Gravity.START : Gravity.CENTER);
        name.setTranslationX(on ? (a.u(360) - a.u(SIZE)) / 2f : 0);
    }

    @Override boolean rename(String t) {
        if (!super.rename(t)) return false;
        name.setText(t);
        return true;
    }

    @Override void setLit(float to, boolean animate) {
        if (to == litTo) return;
        litTo = to;
        if (anim != null) anim.cancel();
        if (!animate) { set(to); return; }
        anim = ValueAnimator.ofFloat(lit, to);
        anim.setDuration(to > lit ? Motion.FAST : Motion.FOCUS);
        anim.setInterpolator(Motion.EASE);
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator v) { set((Float) v.getAnimatedValue()); }
        });
        anim.start();
    }

    private void set(float v) {
        lit = v;
        face.setScaleX(1f + 0.1f * v);
        face.setScaleY(1f + 0.1f * v);
        name.setAlpha(v);
        face.invalidate();
    }
}
