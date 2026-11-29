// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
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
final class ClimateCard {
    interface Actions {
        void temperature(HomeAssistant.Entity e, double t);
        void toggle(HomeAssistant.Entity e);
        void preset(HomeAssistant.Entity e, String preset);
    }

    private static final long SEND_AFTER_MS = 600, HOLD_MS = 3000;

    private final MainActivity a;
    private final FrameLayout host;
    private final View[] blocked;
    private final Actions actions;
    private HomeAssistant.Entity e;
    private FrameLayout layer;
    private TextView big, room, power, chip, label;
    private final GradientDrawable chipBg = new GradientDrawable();
    private Dial dial;
    private View minus, plus;
    private LinearLayout presets;
    private double wanted = Double.NaN;
    private String wantedPreset;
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
        wantedPreset = null;
        styles.clear();
        layer = new FrameLayout(a);
        View dim = new View(a);
        dim.setBackgroundColor(0xA806090D);
        layer.addView(dim, MainActivity.match());
        LinearLayout card = a.glassCard(Radius.CARD + 12);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(a.u(56), a.u(46), a.u(56), a.u(40));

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
        minus = round(mid, false, new Runnable() { @Override public void run() { step(-1); } });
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
        inDial.addView(label);
        big = a.text(116, "sans-serif-thin", Palette.TEXT);
        big.setIncludeFontPadding(false);
        big.setSingleLine(true);
        inDial.addView(big);
        room = a.text(23, "sans-serif", Palette.TEXT_2);
        inDial.addView(room);
        dialBox.addView(inDial, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(a.u(360), a.u(360));
        dl.leftMargin = dl.rightMargin = a.u(40);
        mid.addView(dialBox, dl);
        plus = round(mid, true, new Runnable() { @Override public void run() { step(1); } });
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

        View line = new View(a);
        line.setBackgroundColor(0x1AFFFFFF);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, a.u(1)));
        ll.topMargin = a.u(28);
        card.addView(line, ll);

        LinearLayout bottom = new LinearLayout(a);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER);
        power = pill(bottom, "", new Runnable() { @Override public void run() { actions.toggle(e); close(); } });
        pill(bottom, L.t("Fermer"), new Runnable() { @Override public void run() { close(); } });
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = a.u(24);
        card.addView(bottom, bl);
        TextView how = a.text(19, "sans-serif", Palette.TEXT_3);
        how.setText(L.t("◀ ▶ choisir   ·   OK appuyer   ·   Retour fermer"));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.topMargin = a.u(18);
        card.addView(how, hl);

        layer.addView(card, new FrameLayout.LayoutParams(a.u(840), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        for (View b : blocked) if (b instanceof ViewGroup) ((ViewGroup) b).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        host.addView(layer, MainActivity.match());
        render();
        (e.thermostat() && e.on() ? plus : power).requestFocus();
        layer.setAlpha(0f);
        card.setScaleX(0.96f);
        card.setScaleY(0.96f);
        layer.animate().alpha(1f).setDuration(Motion.FAST).start();
        card.animate().scaleX(1f).scaleY(1f).setDuration(Motion.FAST).setInterpolator(Motion.EASE).start();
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
        big.setText(deg(adjustable ? want : e.current, unit));
        room.setText(adjustable && !Double.isNaN(e.current) ? L.t("Pièce ") + deg(e.current, unit) : "");
        dial.set(adjustable ? Dial.at(want, e.min, e.max) : -1, Dial.at(e.current, e.min, e.max), warm || adjustable ? (warm ? c : ClimateTile.HEAT) : 0x8CFFFFFF);
        minus.setVisibility(adjustable ? View.VISIBLE : View.INVISIBLE);
        plus.setVisibility(adjustable ? View.VISIBLE : View.INVISIBLE);
        minus.setFocusable(adjustable);
        plus.setFocusable(adjustable);
        power.setText(e.on() ? L.t("Éteindre") : L.t("Allumer"));
        String current = wantedPreset != null ? wantedPreset : e.preset;
        for (int i = 0; i < presets.getChildCount(); i++) {
            View p = presets.getChildAt(i);
            p.setActivated(String.valueOf(p.getTag()).equals(current));
            p.refreshDrawableState();
            Runnable st = styles.get(p);
            if (st != null) st.run();
        }
    }

    /** « 21,5° » ; l'unité est implicite sur le cadran (°C, ou °F si le thermostat en annonce). */
    private static String deg(double v, String unit) {
        return HomeAssistant.number(v, "°", L.french()).replace(" °", "°");
    }

    /** Restyle de chaque pastille selon son état (sélectionnée, préréglage en cours). */
    private final java.util.Map<View, Runnable> styles = new java.util.HashMap<>();

    /** Gros bouton rond − ou + ; à la sélection, il devient clair. */
    private View round(LinearLayout row, final boolean add, final Runnable click) {
        final FrameLayout b = new FrameLayout(a);
        b.setFocusable(true);
        b.setClickable(true);
        b.setSoundEffectsEnabled(false);
        final GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0x17FFFFFF);
        bg.setStroke(Math.max(1, a.u(1.5f)), 0x29FFFFFF);
        b.setBackground(bg);
        final Glyph g = new Glyph(add ? Glyph.PLUS : Glyph.MINUS, Palette.TEXT);
        ImageView iv = new ImageView(a);
        iv.setImageDrawable(g);
        b.addView(iv, new FrameLayout.LayoutParams(a.u(48), a.u(48), Gravity.CENTER));
        b.setContentDescription(add ? L.t("Monter") : L.t("Baisser"));
        b.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                if (f) Sounds.get(a).tick();
                bg.setColor(f ? Palette.SELECTED : 0x17FFFFFF);
                bg.setStroke(Math.max(1, a.u(f ? 3 : 1.5f)), f ? 0xFFFFFFFF : 0x29FFFFFF);
                g.setColor(f ? Palette.ON_SELECTED : Palette.TEXT);
                b.animate().scaleX(f ? 1.08f : 1f).scaleY(f ? 1.08f : 1f).setDuration(Motion.FAST).start();
            }
        });
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Sounds.get(a).tock(); click.run(); }
        });
        b.setOnKeyListener(backCloses());
        row.addView(b, new LinearLayout.LayoutParams(a.u(128), a.u(128)));
        return b;
    }

    /** Pastille (préréglage, Éteindre, Fermer) : claire à la sélection, orangée quand c'est le préréglage en cours. */
    private TextView pill(LinearLayout row, String text, final Runnable click) {
        final TextView b = a.text(22, "sans-serif-medium", Palette.TEXT);
        b.setText(text);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setFocusable(true);
        b.setClickable(true);
        b.setSoundEffectsEnabled(false);
        b.setPadding(a.u(28), a.u(15), a.u(28), a.u(16));
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.PILL));
        b.setBackground(bg);
        final Runnable style = new Runnable() {
            @Override public void run() {
                boolean f = b.isFocused(), on = b.isActivated();
                bg.setColor(f ? Palette.SELECTED : on ? 0x38FF8A4C : 0x12FFFFFF);
                bg.setStroke(Math.max(1, a.u(1.5f)), f ? 0x00FFFFFF : on ? 0x8CFF8A4C : 0x24FFFFFF);
                b.setTextColor(f ? Palette.ON_SELECTED : on ? 0xFFFFE0CF : Palette.TEXT);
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
        lp.leftMargin = lp.rightMargin = a.u(8);
        row.addView(b, lp);
        return b;
    }

    /** Retour ferme la carte, pas la page Maison. */
    private View.OnKeyListener backCloses() {
        return new View.OnKeyListener() {
            @Override public boolean onKey(View v, int code, KeyEvent ev) {
                if (code != KeyEvent.KEYCODE_BACK) return false;
                if (ev.getAction() == KeyEvent.ACTION_UP) close();
                return true;
            }
        };
    }
}
