// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Réponses à une question (« Pas aimé · Bof · Adoré ») : trois mots, chacun avec sa touche. La
 * réponse donnée s'éclaire et sa ligne s'allume, les autres s'effacent. Avec pick, les mots se
 * sélectionnent (◀ ▶ puis OK) ; sans, c'est l'écran qui écoute les flèches.
 */
final class ChoiceTiles {
    /** Une réponse : son mot et sa touche (« ◀ »). */
    static final class Item {
        final String label, key;
        Item(String label, String key) { this.label = label; this.key = key; }
    }

    interface Pick { void picked(int index); }

    final LinearLayout row;
    private final MainActivity a;
    private final List<View> words = new ArrayList<>();
    private final List<LineBg> lines = new ArrayList<>();
    private boolean done;

    ChoiceTiles(final MainActivity a, Item[] items, final Pick pick) {
        this.a = a;
        row = new LinearLayout(a);
        row.setClipChildren(false);
        for (Item it : items) {
            final int index = words.size();
            LinearLayout t = new LinearLayout(a);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setPadding(0, 0, 0, a.u(16));
            final LineBg line = new LineBg(a, t);
            line.set(true, false);
            t.setBackground(line);
            TextView k = a.text(22, "sans-serif", Palette.TEXT_2);
            k.setText(it.key);
            k.setVisibility(it.key.isEmpty() ? View.GONE : View.VISIBLE);
            t.addView(k);
            TextView l = a.text(44, "sans-serif-light", Palette.TEXT);
            l.setText(it.label);
            l.setSingleLine(true);
            l.setPadding(0, a.u(4), 0, 0);
            t.addView(l);
            if (pick != null) {
                t.setFocusable(true);
                t.setClickable(true);
                t.setSoundEffectsEnabled(false);
                Lit.noHighlight(t);
                t.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                    @Override public void onFocusChange(View v, boolean f) {
                        if (f) Sounds.get(a).tick();
                        if (!done) line.set(true, f);
                    }
                });
                t.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { flash(index, new Runnable() { @Override public void run() { pick.picked(index); } }); }
                });
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.u(210), ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = a.u(28);
            row.addView(t, lp);
            words.add(t);
            lines.add(line);
        }
    }

    View word(int i) { return words.get(i); }

    /** Une réponse est déjà en cours d'animation. */
    boolean done() { return done; }

    /** La réponse i s'éclaire, les autres s'effacent ; puis then (une seule fois). */
    void flash(int i, final Runnable then) {
        if (done || i < 0 || i >= words.size()) return;
        done = true;
        Sounds.get(a).tock();
        for (int j = 0; j < words.size(); j++) {
            if (j == i) lines.get(j).set(false, true);
            else words.get(j).animate().alpha(0.25f).setDuration(Motion.FAST).start();
        }
        a.h.postDelayed(then, 260);
    }
}
