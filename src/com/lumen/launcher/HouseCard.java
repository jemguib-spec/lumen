// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Carte posée sur la page Maison floutée (chauffage, lumière) : le voile, la carte de verre, les
 * gros boutons ronds, les pastilles et les pastilles de couleur, la fermeture par Retour. La page
 * Maison reste ouverte derrière et ne prend plus la sélection tant que la carte est là.
 */
abstract class HouseCard {
    protected final MainActivity a;
    private final FrameLayout host;
    private final View[] blocked;
    protected FrameLayout layer;
    /** Restyle de chaque bouton selon son état (sélectionné, choix en cours). */
    protected final java.util.Map<View, Runnable> styles = new java.util.HashMap<>();
    /** Couleur d'un choix en cours (préréglage, couleur) : orangé pour le chauffage, la couleur de la lumière sinon. */
    protected int accent = 0xFFFF8A4C;
    private View returnTo;

    /** Retrouve la tuile d'un appareil sur la page (si elle a été redessinée pendant que la carte était ouverte). */
    interface Finder { View find(String entityId); }
    private Finder finder;

    void setFinder(Finder f) { finder = f; }

    /** L'appareil réglé dans la carte (pour lui rendre la sélection à la fermeture). */
    abstract String entityId();

    HouseCard(MainActivity a, FrameLayout host, View... blocked) {
        this.a = a;
        this.host = host;
        this.blocked = blocked;
    }

    boolean showing() { return layer != null; }

    /** Voile et carte vide ; l'appelant la remplit puis appelle show(). */
    protected LinearLayout shell() {
        close();
        returnTo = a.getCurrentFocus();
        styles.clear();
        // la sélection reste dans la carte : les flèches ne vont jamais vers la page derrière
        layer = new FrameLayout(a) {
            @Override public View focusSearch(View focused, int direction) {
                View next = super.focusSearch(focused, direction);
                return next != null && MainActivity.isInside(next, this) ? next : focused;
            }
        };
        View dim = new View(a);
        dim.setBackgroundColor(0xA806090D);
        layer.addView(dim, MainActivity.match());
        LinearLayout card = a.glassCard(Radius.CARD + 12);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setClipChildren(false);
        card.setPadding(a.u(56), a.u(46), a.u(56), a.u(40));
        return card;
    }

    protected void show(View card, int widthU, View focus) {
        layer.addView(card, new FrameLayout.LayoutParams(a.u(widthU), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        for (View b : blocked) if (b instanceof ViewGroup) ((ViewGroup) b).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        host.addView(layer, MainActivity.match());
        if (focus != null) focus.requestFocus();
        layer.setAlpha(0f);
        card.setScaleX(0.96f);
        card.setScaleY(0.96f);
        layer.animate().alpha(1f).setDuration(Motion.FAST).start();
        card.animate().scaleX(1f).scaleY(1f).setDuration(Motion.FAST).setInterpolator(Motion.EASE).start();
    }

    /** Juste avant la fermeture : envoyer un réglage pas encore parti. */
    protected void onClosing() { }

    void close() {
        if (layer == null) return;
        onClosing();
        final FrameLayout l = layer;
        layer = null;
        for (View b : blocked) if (b instanceof ViewGroup) ((ViewGroup) b).setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        // la sélection revient sur l'appareil réglé, jamais ailleurs (une carte de pièce changerait la pièce affichée)
        View back = returnTo != null && returnTo.isAttachedToWindow() ? returnTo : finder != null ? finder.find(entityId()) : null;
        if (back != null) back.requestFocus();
        returnTo = null;
        l.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS); // la carte qui s'efface ne reprend plus la sélection
        l.animate().alpha(0f).setDuration(Motion.FAST).withEndAction(new Runnable() {
            @Override public void run() { host.removeView(l); }
        }).start();
    }

    protected void restyle() { for (Runnable r : styles.values()) r.run(); }

    /** Gros bouton rond − ou + ; à la sélection, il devient clair. */
    protected View round(LinearLayout row, final boolean add, int sizeU, final Runnable click) {
        final FrameLayout b = new FrameLayout(a);
        b.setFocusable(true);
        b.setClickable(true);
        b.setSoundEffectsEnabled(false);
        final GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        b.setBackground(bg);
        final Glyph g = new Glyph(add ? Glyph.PLUS : Glyph.MINUS, Palette.TEXT);
        ImageView iv = new ImageView(a);
        iv.setImageDrawable(g);
        b.addView(iv, new FrameLayout.LayoutParams(a.u(sizeU * 0.38f), a.u(sizeU * 0.38f), Gravity.CENTER));
        b.setContentDescription(add ? L.t("Monter") : L.t("Baisser"));
        final Runnable style = new Runnable() {
            @Override public void run() {
                boolean f = b.isFocused();
                bg.setColor(f ? Palette.SELECTED : 0x17FFFFFF);
                bg.setStroke(Math.max(1, a.u(f ? 3 : 1.5f)), f ? 0xFFFFFFFF : 0x29FFFFFF);
                g.setColor(f ? Palette.ON_SELECTED : Palette.TEXT);
            }
        };
        styles.put(b, style);
        style.run();
        b.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                if (f) Sounds.get(a).tick();
                style.run();
                b.animate().scaleX(f ? 1.08f : 1f).scaleY(f ? 1.08f : 1f).setDuration(Motion.FAST).start();
            }
        });
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Sounds.get(a).tock(); click.run(); }
        });
        b.setOnKeyListener(backCloses());
        row.addView(b, new LinearLayout.LayoutParams(a.u(sizeU), a.u(sizeU)));
        // le bouton grossit à la sélection : sa rangée ne le coupe pas
        row.setClipChildren(false);
        row.setClipToPadding(false);
        return b;
    }

    /** Pastille de texte : claire à la sélection, teintée de l'accent quand c'est le choix en cours (setActivated). */
    protected TextView pill(LinearLayout row, String text, final Runnable click) {
        final TextView b = a.text(22, "sans-serif-medium", Palette.TEXT);
        b.setText(text);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setFocusable(true);
        b.setClickable(true);
        b.setSoundEffectsEnabled(false);
        b.setPadding(a.u(26), a.u(15), a.u(26), a.u(16));
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.PILL));
        b.setBackground(bg);
        final Runnable style = new Runnable() {
            @Override public void run() {
                boolean f = b.isFocused(), on = b.isActivated();
                int rgb = accent & 0x00FFFFFF;
                bg.setColor(f ? Palette.SELECTED : on ? rgb | 0x3D000000 : 0x12FFFFFF);
                bg.setStroke(Math.max(1, a.u(1.5f)), f ? 0x00FFFFFF : on ? rgb | 0x99000000 : 0x24FFFFFF);
                b.setTextColor(f ? Palette.ON_SELECTED : on ? Palette.mix(accent, 0xFFFFFFFF, 0.6f) : Palette.TEXT);
            }
        };
        styles.put(b, style);
        style.run();
        b.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) { if (f) Sounds.get(a).tick(); style.run(); }
        });
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Sounds.get(a).tock(); click.run(); }
        });
        b.setOnKeyListener(backCloses());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = lp.rightMargin = a.u(7);
        row.addView(b, lp);
        return b;
    }

    /** Pastille ronde d'une couleur : anneau blanc à la sélection, anneau fin quand c'est la couleur en cours. */
    protected View swatch(LinearLayout row, final int color, String name, final Runnable click) {
        final View b = new View(a);
        b.setFocusable(true);
        b.setClickable(true);
        b.setSoundEffectsEnabled(false);
        b.setContentDescription(name);
        final GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(color);
        b.setBackground(bg);
        final Runnable style = new Runnable() {
            @Override public void run() {
                boolean f = b.isFocused(), on = b.isActivated();
                bg.setStroke(Math.max(1, a.u(f ? 4 : on ? 3 : 1)), f ? 0xFFFFFFFF : on ? 0xCCFFFFFF : 0x40FFFFFF);
            }
        };
        styles.put(b, style);
        style.run();
        b.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                if (f) Sounds.get(a).tick();
                style.run();
                b.animate().scaleX(f ? 1.15f : 1f).scaleY(f ? 1.15f : 1f).setDuration(Motion.FAST).start();
            }
        });
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Sounds.get(a).tock(); click.run(); }
        });
        b.setOnKeyListener(backCloses());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.u(60), a.u(60));
        lp.leftMargin = lp.rightMargin = a.u(9);
        row.addView(b, lp);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        return b;
    }

    /** Petit titre à gauche d'une rangée (« Blanc », « Couleur »). */
    protected LinearLayout labelledRow(LinearLayout card, String label) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = a.text(20, "sans-serif", Palette.TEXT_3);
        t.setText(label);
        r.addView(t, new LinearLayout.LayoutParams(a.u(120), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = a.u(18);
        card.addView(r, lp);
        return r;
    }

    /** Fin trait de séparation, puis la rangée Allumer/Éteindre et Fermer, puis l'aide des touches. */
    protected TextView footer(LinearLayout card, final Runnable toggle) {
        View line = new View(a);
        line.setBackgroundColor(0x1AFFFFFF);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, a.u(1)));
        ll.topMargin = a.u(24);
        card.addView(line, ll);
        LinearLayout bottom = new LinearLayout(a);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER);
        TextView power = pill(bottom, "", new Runnable() { @Override public void run() { toggle.run(); close(); } });
        pill(bottom, L.t("Fermer"), new Runnable() { @Override public void run() { close(); } });
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = a.u(20);
        card.addView(bottom, bl);
        TextView how = a.text(19, "sans-serif", Palette.TEXT_3);
        how.setText(L.t("◀ ▶ choisir   ·   OK appuyer   ·   Retour fermer"));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.topMargin = a.u(18);
        card.addView(how, hl);
        return power;
    }

    /** Retour ferme la carte, pas la page Maison. */
    protected View.OnKeyListener backCloses() {
        return new View.OnKeyListener() {
            @Override public boolean onKey(View v, int code, KeyEvent ev) {
                if (code != KeyEvent.KEYCODE_BACK) return false;
                if (ev.getAction() == KeyEvent.ACTION_UP) close();
                return true;
            }
        };
    }
}
