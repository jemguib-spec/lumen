// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.view.View;

/**
 * Trait de lumière sous l'élément sélectionné (mot, ligne de réglage, onglet, champ) : la « ligne »
 * de l'accueil, partout ailleurs. Il se déplie depuis la gauche ; rien n'est remesuré ni redessiné,
 * seule son échelle change.
 */
final class Lit extends View {
    /** Plaque claire arrondie derrière un mot, comme sous les lignes de réglage, au lieu du trait. */
    private final boolean plate;

    Lit(MainActivity a) { this(a, false); }

    Lit(MainActivity a, boolean plate) {
        super(a);
        this.plate = plate;
        if (plate) {
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setColor(Palette.PLATE);
            g.setCornerRadius(a.u(Radius.ROW));
            setBackground(g);
        } else setBackgroundColor(Palette.SELECTED);
        setPivotX(0f);
        setScaleX(0f);
        setAlpha(0f);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Épaisseur du trait. */
    static int thick(MainActivity a) { return Math.max(2, a.u(3)); }

    void on(boolean lit) {
        if (plate) {
            animate().cancel();
            setScaleX(1f);
            animate().alpha(lit ? 1f : 0f).setDuration(Motion.FOCUS).start();
            return;
        }
        if (lit) setBackgroundColor(Palette.SELECTED); // suit les couleurs accordées au fond
        // il s'éteint sur place, sans se replier : l'œil suit le trait qui s'allume, pas celui qui part
        animate().cancel();
        if (lit) { setScaleX(0.12f); animate().alpha(1f).scaleX(1f).setDuration(Motion.FAST).setInterpolator(Motion.EASE).start(); }
        else animate().alpha(0f).setDuration(Motion.FOCUS).start();
    }

    /** Vue sans le voile gris qu'Android 8 pose sur la sélection. (Absent du SDK 23 utilisé pour compiler.) */
    static void noHighlight(View v) {
        if (android.os.Build.VERSION.SDK_INT < 26) return;
        try { View.class.getMethod("setDefaultFocusHighlightEnabled", boolean.class).invoke(v, false); } catch (Exception ignored) { }
    }
}
