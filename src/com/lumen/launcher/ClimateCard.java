// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Carte d'un chauffage, posée sur la page Maison floutée : son nom et ce qu'il fait, un grand
 * cadran avec la température voulue et celle de la pièce, deux gros boutons − et + de part et
 * d'autre, les préréglages du thermostat s'il en a (Confort, Éco, Absent, Hors-gel…), puis
 * Allumer/Éteindre et Fermer. ◀ ▶ passent d'un bouton à l'autre, OK appuie, Retour ferme la carte.
 */
final class ClimateCard extends HouseCard {
    interface Actions {
        void temperature(HomeAssistant.Entity e, double t);
        void toggle(HomeAssistant.Entity e);
        void preset(HomeAssistant.Entity e, String preset);
    }

    private static final long SEND_AFTER_MS = 600, HOLD_MS = 3000;

    private final Actions actions;
    private HomeAssistant.Entity e;
    private TextView big, room, power, chip, label;
    private final GradientDrawable chipBg = new GradientDrawable();
    private Dial dial;
    private View minus, plus;
    private LinearLayout presets;
    private double wanted = Double.NaN;
    private String wantedPreset;
    private long holdUntil;

    /** host : la page Maison ; blocked : ce qui ne doit plus prendre la sélection tant que la carte est ouverte. */
    ClimateCard(MainActivity a, FrameLayout host, Actions actions, View... blocked) {
        super(a, host, blocked);
        this.actions = actions;
    }

    String entityId() { return e == null ? null : e.id; }

    void open(HomeAssistant.Entity entity) {
        LinearLayout card = shell();
        e = entity;
        wanted = Double.NaN;
        wantedPreset = null;
        accent = ClimateTile.HEAT;

        // en-tête : nom, pièce, et ce que fait le chauffage
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout names = new LinearLayout(a);
        names.setOrientation(LinearLayout.VERTICAL);
        TextView title = a.text(38, "sans-serif-light", Palette.TEXT);
        title.setText(e.name);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        names.addView(title);
        TextView sub = a.text(21, "sans-serif", Palette.TEXT_2);
        sub.setText(L.t("Chauffage") + (e.area.isEmpty() ? "" : " · " + e.area));
        LinearLayout.LayoutParams subl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subl.topMargin = a.u(6);
        names.addView(sub, subl);
        head.addView(names, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        chip = a.text(20, "sans-serif-medium", Palette.TEXT);
        chip.setPadding(a.u(20), a.u(9), a.u(20), a.u(10));
        chipBg.setCornerRadius(a.u(Radius.PILL));
        chip.setBackground(chipBg);
        head.addView(chip);
        card.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // − cadran +
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        minus = round(mid, false, 128, new Runnable() { @Override public void run() { step(-1); } });
        FrameLayout dialBox = new FrameLayout(a);
        ImageView dv = new ImageView(a);
        dial = new Dial(a.u(18));
        dv.setImageDrawable(dial);
        dialBox.addView(dv, MainActivity.match());
        LinearLayout inDial = new LinearLayout(a);
        inDial.setOrientation(LinearLayout.VERTICAL);
        inDial.setGravity(Gravity.CENTER);
        label = a.text(19, "sans-serif-medium", Palette.TEXT_3);
        label.setLetterSpacing(0.12f);
        // textes centrés dans le cadran (en largeur propre : sinon collés à gauche, sur l'arc)
        inDial.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        big = a.text(96, "sans-serif-thin", Palette.TEXT);
        big.setIncludeFontPadding(false);
        big.setSingleLine(true);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = a.u(6);
        bl.bottomMargin = a.u(8);
        inDial.addView(big, bl);
        room = a.text(23, "sans-serif", Palette.TEXT_2);
        inDial.addView(room, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dialBox.addView(inDial, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(a.u(360), a.u(360));
        dl.leftMargin = dl.rightMargin = a.u(40);
        mid.addView(dialBox, dl);
        plus = round(mid, true, 128, new Runnable() { @Override public void run() { step(1); } });
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ml.topMargin = a.u(24);
        card.addView(mid, ml);

        // préréglages du thermostat (seulement ceux qu'il propose)
        presets = new LinearLayout(a);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        presets.setGravity(Gravity.CENTER);
        for (final String p : e.presets) {
            pill(presets, HomeAssistant.presetName(p), new Runnable() {
                @Override public void run() {
                    wantedPreset = p;
                    holdUntil = System.currentTimeMillis() + HOLD_MS;
                    render();
                    actions.preset(e, p);
                }
            }).setTag(p);
        }
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pl.topMargin = a.u(26);
        if (e.presets.length > 0) card.addView(presets, pl);

        power = footer(card, new Runnable() { @Override public void run() { actions.toggle(e); } });
        render();
        show(card, 840, e.thermostat() && e.on() ? plus : power);
    }

    @Override protected void onClosing() {
        a.h.removeCallbacks(send);
        if (!Double.isNaN(wanted) && e != null && e.thermostat()) actions.temperature(e, wanted); // un appui pas encore envoyé
        wanted = Double.NaN;
    }

    /** Nouvel état lu dans la maison : la carte suit, sauf ce qu'on vient de choisir. */
    void update(HomeAssistant.Entity fresh) {
        if (fresh == null || layer == null || e == null || !fresh.id.equals(e.id)) return;
        e = fresh;
        if (System.currentTimeMillis() >= holdUntil) { wanted = Double.NaN; wantedPreset = null; }
        render();
    }

    private void step(int dir) {
        if (!e.thermostat()) return;
        double from = Double.isNaN(wanted) ? e.target : wanted;
        double next = HomeAssistant.clampTemp(e, from + dir * (e.step > 0 ? e.step : 0.5));
        if (next == from) return;
        wanted = next;
        wantedPreset = null;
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
        int c = ClimateTile.tint(e), rgb = c & 0x00FFFFFF;
        boolean warm = e.on() && c != 0xFFFFFFFF;
        chip.setText(e.on() ? L.t(HomeAssistant.climateDoing(e)) : L.t("Éteint"));
        chipBg.setColor(warm ? rgb | 0x38000000 : 0x1FFFFFFF);
        chip.setTextColor(warm ? Palette.mix(c, 0xFFFFFFFF, 0.55f) : Palette.TEXT_2);
        label.setText(adjustable ? L.t("VOULU") : L.t("PIÈCE"));
        big.setText(deg(adjustable ? want : e.current));
        room.setText(adjustable && !Double.isNaN(e.current) ? L.t("Pièce ") + deg(e.current) : "");
        dial.set(adjustable ? Dial.at(want, e.min, e.max) : -1, Dial.at(e.current, e.min, e.max), warm ? c : adjustable ? ClimateTile.HEAT : 0x8CFFFFFF);
        minus.setVisibility(adjustable ? View.VISIBLE : View.INVISIBLE);
        plus.setVisibility(adjustable ? View.VISIBLE : View.INVISIBLE);
        minus.setFocusable(adjustable);
        plus.setFocusable(adjustable);
        power.setText(e.on() ? L.t("Éteindre") : L.t("Allumer"));
        String current = wantedPreset != null ? wantedPreset : e.preset;
        for (int i = 0; i < presets.getChildCount(); i++) {
            View p = presets.getChildAt(i);
            p.setActivated(String.valueOf(p.getTag()).equals(current));
        }
        restyle();
    }

    /** « 21,5° » ; l'unité est implicite sur le cadran (°C, ou °F si le thermostat en annonce). */
    private static String deg(double v) {
        return HomeAssistant.number(v, "°", L.french()).replace(" °", "°");
    }
}
