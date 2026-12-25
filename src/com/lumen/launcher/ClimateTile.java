// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Grande tuile d'un chauffage sur la page Maison (deux tuiles de haut) : son nom, ce qu'il fait,
 * un cadran avec la température voulue en grand et celle de la pièce dessous. Orangée quand il
 * chauffe, bleutée quand il refroidit. OK ouvre sa carte (ClimateCard).
 */
final class ClimateTile extends FrameLayout {
    static final int HEAT = 0xFFFF8A4C, COOL = 0xFF8CC8FF;

    private final MainActivity a;
    private final LineBg line;
    private final Dial dial;
    private final TextView name, chip, big, room;
    private HomeAssistant.Entity e;

    ClimateTile(final MainActivity a, HomeAssistant.Entity entity, int w, int h, final HaTile.Listener listener) {
        super(a);
        this.a = a;
        this.e = entity;
        setFocusable(true);
        setClickable(true);
        setSoundEffectsEnabled(false);
        setClipChildren(false);
        setClipToPadding(false);
        Lit.noHighlight(this);
        line = new LineBg(a, this);
        line.set(true, false);
        setBackground(line);
        int pad = a.u(28);

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(0, a.u(8), 0, a.u(22));
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        name = a.text(36, "sans-serif-light", Palette.TEXT);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(name, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        chip = a.text(24, "sans-serif", Palette.TEXT);
        chip.setSingleLine(true);
        head.addView(chip);
        col.addView(head, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        int size = Math.max(a.u(120), Math.min(w - 2 * pad, h - a.u(150)));
        FrameLayout dialBox = new FrameLayout(a);
        ImageView dv = new ImageView(a);
        dial = new Dial(a.u(13));
        dv.setImageDrawable(dial);
        dialBox.addView(dv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.CENTER);
        // textes centrés dans le cadran (en largeur propre : sinon collés à gauche, sur l'arc)
        big = a.text(Math.round(size / a.unit * 0.24f), "sans-serif-thin", Palette.TEXT);
        big.setIncludeFontPadding(false);
        big.setSingleLine(true);
        mid.addView(big, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        room = a.text(22, "sans-serif", Palette.TEXT_2);
        room.setSingleLine(true);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        rl.topMargin = a.u(6);
        mid.addView(room, rl);
        dialBox.addView(mid, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(size, size);
        dl.topMargin = a.u(6);
        dl.weight = 0;
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(1, 0, 1f);
        col.addView(new View(a), sp);
        col.addView(dialBox, dl);
        col.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1f));
        TextView how = a.text(22, "sans-serif", Palette.TEXT_2);
        how.setText(L.t("OK pour régler"));
        col.addView(how, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        addView(col, new LayoutParams(w, h));

        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                if (f) Sounds.get(a).tick();
                line.set(true, f);
            }
        });
        setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if ("unavailable".equals(e.state)) { a.showNotice(e.name + L.t(" ne répond pas")); return; }
                Sounds.get(a).tock();
                listener.climate(e);
            }
        });
        render();
    }

    String entityId() { return e.id; }

    void update(HomeAssistant.Entity fresh) {
        if (fresh == null) return;
        e = fresh;
        render();
    }

    /** Couleur du chauffage selon ce qu'il fait : orangé s'il chauffe, bleuté s'il refroidit, blanc en pause. */
    static int tint(HomeAssistant.Entity e) {
        if (!e.on()) return 0xFFFFFFFF;
        if ("cooling".equals(e.action) || "cool".equals(e.state)) return COOL;
        if ("idle".equals(e.action)) return 0xFFFFFFFF;
        return HEAT;
    }

    private void render() {
        boolean gone = "unavailable".equals(e.state);
        int c = tint(e);
        boolean warm = e.on() && c != 0xFFFFFFFF;
        line.color(warm ? c : 0);
        line.invalidateSelf();
        chip.setTextColor(warm ? Palette.mix(c, 0xFFFFFFFF, 0.55f) : Palette.TEXT_2);
        String unit = HomeAssistant.climateUnit(e);
        name.setText(e.name);
        chip.setText(gone ? L.t("Indisponible") : e.on() ? L.t(HomeAssistant.climateDoing(e)) : L.t("Éteint"));
        boolean hasTarget = e.on() && !Double.isNaN(e.target);
        big.setText(HomeAssistant.number(hasTarget ? e.target : e.current, "°", L.french()).replace(" °", "°"));
        room.setText(hasTarget && !Double.isNaN(e.current) ? L.t("Pièce ") + HomeAssistant.number(e.current, "°", L.french()).replace(" °", "°")
                : e.on() ? "" : L.t("Pièce"));
        dial.set(hasTarget ? Dial.at(e.target, e.min, e.max) : -1, Dial.at(e.current, e.min, e.max), warm ? c : 0x8CFFFFFF);
        setAlpha(gone ? 0.45f : 1f);
        setContentDescription(e.name + ", " + chip.getText() + ", " + big.getText());
    }
}
