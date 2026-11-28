// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Carte d'un chauffage, posée sur la page Maison : la température voulue en grand, celle de la
 * pièce dessous, deux gros boutons − et +, puis Allumer/Éteindre et Fermer. Rien à deviner :
 * ◀ ▶ passent d'un bouton à l'autre, OK appuie. Retour ferme la carte (pas la page Maison).
 */
final class ClimateCard {
    interface Actions {
        void temperature(HomeAssistant.Entity e, double t);
        void toggle(HomeAssistant.Entity e);
    }

    private static final long SEND_AFTER_MS = 600, HOLD_MS = 3000;

    private final MainActivity a;
    private final FrameLayout host;
    private final View[] blocked;
    private final Actions actions;
    private HomeAssistant.Entity e;
    private FrameLayout layer;
    private TextView big, room, power;
    private View minus, plus;
    private double wanted = Double.NaN;
    private long holdUntil;
    /** Tuile d'où la carte a été ouverte : elle reprend la sélection à la fermeture. */
    private View returnTo;

    /** host : la page Maison ; blocked : ce qui ne doit plus prendre la sélection tant que la carte est ouverte. */
    ClimateCard(MainActivity a, FrameLayout host, Actions actions, View... blocked) {
        this.a = a;
        this.host = host;
        this.actions = actions;
        this.blocked = blocked;
    }

    boolean showing() { return layer != null; }

    String entityId() { return e == null ? null : e.id; }

    void open(HomeAssistant.Entity entity) {
        close();
        returnTo = a.getCurrentFocus();
        e = entity;
        wanted = Double.NaN;
        layer = new FrameLayout(a);
        View dim = new View(a);
        dim.setBackgroundColor(Palette.DIM);
        layer.addView(dim, MainActivity.match());
        LinearLayout card = a.glassCard(Radius.CARD);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = a.u(48);
        card.setPadding(pad, a.u(40), pad, a.u(40));

        TextView title = a.text(34, "sans-serif-light", Palette.TEXT);
        title.setText(e.name);
        title.setSingleLine(true);
        title.setGravity(Gravity.CENTER);
        card.addView(title);
        big = a.text(110, "sans-serif-thin", Palette.TEXT);
        big.setGravity(Gravity.CENTER);
        big.setIncludeFontPadding(false);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = a.u(20);
        card.addView(big, bl);
        room = a.text(24, "sans-serif", Palette.TEXT_2);
        room.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = a.u(10);
        card.addView(room, rl);

        LinearLayout steps = new LinearLayout(a);
        steps.setOrientation(LinearLayout.HORIZONTAL);
        steps.setGravity(Gravity.CENTER);
        minus = button(steps, "−", 64, a.u(150), a.u(110), new Runnable() { @Override public void run() { step(-1); } });
        plus = button(steps, "+", 64, a.u(150), a.u(110), new Runnable() { @Override public void run() { step(1); } });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = a.u(32);
        card.addView(steps, sl);

        LinearLayout bottom = new LinearLayout(a);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER);
        View pw = button(bottom, "", 26, a.u(240), a.u(76), new Runnable() {
            @Override public void run() { actions.toggle(e); close(); }
        });
        power = (TextView) pw;
        button(bottom, L.t("Fermer"), 26, a.u(240), a.u(76), new Runnable() { @Override public void run() { close(); } });
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ol.topMargin = a.u(24);
        card.addView(bottom, ol);

        layer.addView(card, new FrameLayout.LayoutParams(a.u(720), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        for (View b : blocked) if (b instanceof ViewGroup) ((ViewGroup) b).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        host.addView(layer, MainActivity.match());
        render();
        (e.thermostat() ? plus : pw).requestFocus();
        layer.setAlpha(0f);
        layer.animate().alpha(1f).setDuration(Motion.FAST).start();
    }

    void close() {
        if (layer == null) return;
        a.h.removeCallbacks(send);
        if (!Double.isNaN(wanted) && e != null && e.thermostat()) actions.temperature(e, wanted); // un appui pas encore envoyé
        wanted = Double.NaN;
        final FrameLayout l = layer;
        layer = null;
        for (View b : blocked) if (b instanceof ViewGroup) ((ViewGroup) b).setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (returnTo != null && returnTo.isAttachedToWindow()) returnTo.requestFocus();
        returnTo = null;
        l.animate().alpha(0f).setDuration(Motion.FAST).withEndAction(new Runnable() {
            @Override public void run() { host.removeView(l); }
        }).start();
    }

    /** Nouvel état lu dans la maison : la carte suit, sauf la température qu'on vient de choisir. */
    void update(HomeAssistant.Entity fresh) {
        if (fresh == null || layer == null || e == null || !fresh.id.equals(e.id)) return;
        e = fresh;
        if (System.currentTimeMillis() >= holdUntil) wanted = Double.NaN;
        render();
    }

    private void step(int dir) {
        if (!e.thermostat()) return;
        double from = Double.isNaN(wanted) ? e.target : wanted;
        double next = HomeAssistant.clampTemp(e, from + dir * (e.step > 0 ? e.step : 0.5));
        if (next == from) return;
        wanted = next;
        holdUntil = System.currentTimeMillis() + HOLD_MS;
        render();
        a.h.removeCallbacks(send);
        a.h.postDelayed(send, SEND_AFTER_MS);
    }

    private final Runnable send = new Runnable() {
        @Override public void run() {
            if (Double.isNaN(wanted) || e == null) return;
            actions.temperature(e, wanted);
            // la valeur reste affichée jusqu'à ce que la maison la confirme (HOLD_MS)
        }
    };

    private void render() {
        String unit = HomeAssistant.climateUnit(e);
        double want = !Double.isNaN(wanted) ? wanted : e.target;
        boolean adjustable = e.thermostat();
        big.setText(adjustable ? HomeAssistant.number(want, unit, L.french()) : HomeAssistant.number(e.current, unit, L.french()));
        String now = Double.isNaN(e.current) ? "" : L.t("Pièce : ") + HomeAssistant.number(e.current, unit, L.french());
        String doing = e.on() ? L.t(HomeAssistant.climateDoing(e)) : L.t("Éteint");
        room.setText(now.isEmpty() ? doing : adjustable ? now + "   ·   " + doing : doing);
        minus.setVisibility(adjustable ? View.VISIBLE : View.GONE);
        plus.setVisibility(adjustable ? View.VISIBLE : View.GONE);
        power.setText(e.on() ? L.t("Éteindre") : L.t("Allumer"));
    }

    /** Gros bouton de la carte : fond clair à la sélection ; Retour ferme la carte. */
    private View button(LinearLayout row, String text, int size, int w, int h, final Runnable click) {
        final TextView b = a.text(size, "sans-serif-light", Palette.TEXT);
        b.setText(text);
        b.setGravity(Gravity.CENTER);
        b.setIncludeFontPadding(false);
        b.setFocusable(true);
        b.setClickable(true);
        b.setSoundEffectsEnabled(false);
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.PILL));
        bg.setColor(0x1FFFFFFF);
        b.setBackground(bg);
        b.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                if (f) Sounds.get(a).tick();
                bg.setColor(f ? Palette.SELECTED : 0x1FFFFFFF);
                b.setTextColor(f ? Palette.ON_SELECTED : Palette.TEXT);
            }
        });
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Sounds.get(a).tock(); click.run(); }
        });
        b.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int code, KeyEvent ev) {
                if (code != KeyEvent.KEYCODE_BACK) return false;
                if (ev.getAction() == KeyEvent.ACTION_UP) close();
                return true;
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.leftMargin = lp.rightMargin = a.u(12);
        row.addView(b, lp);
        return b;
    }
}
