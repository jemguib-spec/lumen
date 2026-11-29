// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Petites questions de validation (« Tu as aimé ? », « Tu l'as vu ? », « Alors, … ? ») : une rangée de
 * tuiles, chacune avec son pictogramme, sa couleur et sa touche (◀ ▼ ▶). Deux façons de répondre :
 * - aux touches (Ciné-Match : la sélection reste sur la carte) : flash(i) allume la tuile choisie ;
 * - à la sélection (focusable) : ◀ ▶ puis OK, la tuile sélectionnée prend sa couleur.
 * La tuile choisie s'allume en couleur pleine et grandit un instant, les autres s'effacent, puis la
 * réponse s'applique : on voit ce qu'on a choisi.
 */
final class ChoiceTiles {
    static final int NO = 0xFFE0534A, MEH = 0xFF8A93A3, YES = 0xFF2FA36B;

    /** Une réponse : pictogramme (Glyph), nom, touche (« ◀ » ; vide sans touche), couleur. */
    static final class Item {
        final int glyph, color;
        final String label, key;
        Item(int glyph, String label, String key, int color) { this.glyph = glyph; this.label = label; this.key = key; this.color = color; }
    }

    interface Pick { void picked(int index); }

    final LinearLayout row;
    private final MainActivity a;
    private final List<View> tiles = new ArrayList<>();
    private final List<Runnable> paint = new ArrayList<>();
    private boolean done;

    ChoiceTiles(final MainActivity a, final Item[] items, boolean focusable, final Pick pick) {
        this.a = a;
        row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        row.setClipChildren(false);
        for (int i = 0; i < items.length; i++) {
            final Item it = items[i];
            final int index = i;
            final LinearLayout t = new LinearLayout(a);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setGravity(Gravity.CENTER);
            t.setPadding(a.u(12), a.u(20), a.u(12), a.u(16));
            final GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(a.u(Radius.ROW));
            t.setBackground(bg);
            // pictogramme dans un rond teinté
            final Glyph g = new Glyph(it.glyph, it.color);
            final ImageView ic = new ImageView(a);
            ic.setImageDrawable(g);
            ic.setPadding(a.u(14), a.u(14), a.u(14), a.u(14));
            final GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            ic.setBackground(dot);
            t.addView(ic, new LinearLayout.LayoutParams(a.u(72), a.u(72)));
            final TextView l = a.text(22, "sans-serif-medium", Palette.TEXT);
            l.setText(it.label);
            l.setSingleLine(true);
            l.setPadding(0, a.u(12), 0, 0);
            t.addView(l);
            final TextView k = a.text(18, "sans-serif-medium", Palette.TEXT_3);
            k.setText(it.key);
            k.setPadding(0, a.u(6), 0, 0);
            k.setVisibility(it.key.isEmpty() ? View.GONE : View.VISIBLE);
            t.addView(k);
            final Runnable[] style = new Runnable[1];
            style[0] = new Runnable() {
                @Override public void run() {
                    boolean on = t.isFocused() || Boolean.TRUE.equals(t.getTag());
                    bg.setColor(on ? it.color : tint(it.color, 0x24));
                    bg.setStroke(Math.max(1, a.u(1.5f)), on ? it.color : tint(it.color, 0x66));
                    dot.setColor(on ? 0x33FFFFFF : tint(it.color, 0x2E));
                    g.setColor(on ? 0xFFFFFFFF : it.color);
                    l.setTextColor(on ? 0xFFFFFFFF : Palette.TEXT);
                    k.setTextColor(on ? 0xCCFFFFFF : Palette.TEXT_3);
                }
            };
            style[0].run();
            paint.add(style[0]);
            if (focusable) {
                t.setFocusable(true);
                t.setClickable(true);
                t.setSoundEffectsEnabled(false);
                t.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                    @Override public void onFocusChange(View v, boolean f) {
                        if (f) Sounds.get(a).tick();
                        style[0].run();
                        if (!done) t.animate().scaleX(f ? 1.05f : 1f).scaleY(f ? 1.05f : 1f).setDuration(Motion.FAST).start();
                    }
                });
                t.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { flash(index, new Runnable() { @Override public void run() { pick.picked(index); } }); }
                });
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.u(190), ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = lp.rightMargin = a.u(8);
            row.addView(t, lp);
            tiles.add(t);
        }
    }

    View tile(int i) { return tiles.get(i); }

    /** Une réponse est déjà en cours d'animation. */
    boolean done() { return done; }

    /** La tuile choisie s'allume et grandit, les autres s'effacent ; puis then (une seule fois). */
    void flash(int i, final Runnable then) {
        if (done || i < 0 || i >= tiles.size()) return;
        done = true;
        Sounds.get(a).tock();
        for (int j = 0; j < tiles.size(); j++) {
            View t = tiles.get(j);
            t.setTag(j == i);
            paint.get(j).run();
            if (j == i) t.animate().scaleX(1.1f).scaleY(1.1f).setDuration(140).start();
            else t.animate().alpha(0.3f).scaleX(0.96f).scaleY(0.96f).setDuration(140).start();
        }
        a.h.postDelayed(then, 260);
    }

    private static int tint(int color, int alpha) { return (alpha << 24) | (color & 0x00FFFFFF); }
}
