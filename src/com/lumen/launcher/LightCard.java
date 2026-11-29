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
 * Carte d'une lumière (OK maintenu sur sa tuile) : l'intensité en grand avec une barre de sa
 * couleur, gros boutons − et +, quatre intensités en un appui (Veilleuse, Tamisée, Normale,
 * Pleine), puis les blancs (chaud à froid) et les couleurs si la lumière les connaît, et
 * Allumer/Éteindre. La carte s'éclaire de la couleur de la lumière.
 */
final class LightCard extends HouseCard {
    interface Actions {
        void level(HomeAssistant.Entity e, int pct);
        void kelvin(HomeAssistant.Entity e, int k);
        void color(HomeAssistant.Entity e, int rgb);
        void toggle(HomeAssistant.Entity e);
    }

    private static final long SEND_AFTER_MS = 450, HOLD_MS = 3000;
    private static final int STEP = 10;
    /** Intensités en un appui. */
    private static final int[] LEVELS = {10, 30, 70, 100};
    static final String[] LEVEL_NAMES = {"Veilleuse", "Tamisée", "Normale", "Pleine"};
    /** Blancs proposés, du plus chaud au plus froid (bornés à ce que la lumière sait faire). */
    private static final int[] KELVINS = {2200, 2700, 4000, 6000};
    static final String[] KELVIN_NAMES = {"Blanc chaud", "Blanc doux", "Blanc neutre", "Blanc froid"};
    /** Couleurs proposées. */
    private static final int[] COLORS = {0xFF9A3D, 0xFF5A4E, 0xFF6FB1, 0xA47BFF, 0x4FA3FF, 0x48D597};
    static final String[] COLOR_NAMES = {"Ambre", "Rouge", "Rose", "Violet", "Bleu", "Vert"};

    private final Actions actions;
    private HomeAssistant.Entity e;
    private TextView big, power, chip;
    private final GradientDrawable chipBg = new GradientDrawable(), badgeBg = new GradientDrawable(), glowBg = new GradientDrawable();
    private View minus, plus, barFill, bar, glow;
    private Glyph badgeGlyph;
    private LinearLayout levels, whitesRow, colorsRow;
    private int wanted = -1, wantedColor;
    private long holdUntil;

    LightCard(MainActivity a, FrameLayout host, Actions actions, View... blocked) {
        super(a, host, blocked);
        this.actions = actions;
    }

    String entityId() { return e == null ? null : e.id; }

    void open(HomeAssistant.Entity entity) {
        LinearLayout card = shell();
        e = entity;
        wanted = -1;
        wantedColor = 0;
        FrameLayout frame = new FrameLayout(a); // la lueur derrière, le contenu devant
        glowBg.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glowBg.setGradientCenter(0.08f, 0.0f);
        glowBg.setGradientRadius(a.u(620));
        glow = new View(a);
        glow.setBackground(glowBg);
        frame.addView(glow, MainActivity.match());
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        frame.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.setPadding(0, 0, 0, 0);
        card.addView(frame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.setPadding(a.u(56), a.u(46), a.u(56), a.u(40));

        // en-tête : pastille de la couleur de la lumière, nom, pièce, état
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView badge = new ImageView(a);
        badgeGlyph = new Glyph(Glyph.BULB, Palette.ON_SELECTED);
        badge.setImageDrawable(badgeGlyph);
        badgeBg.setShape(GradientDrawable.OVAL);
        badge.setBackground(badgeBg);
        badge.setPadding(a.u(14), a.u(14), a.u(14), a.u(14));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(a.u(64), a.u(64));
        bl.rightMargin = a.u(20);
        head.addView(badge, bl);
        LinearLayout names = new LinearLayout(a);
        names.setOrientation(LinearLayout.VERTICAL);
        TextView title = a.text(38, "sans-serif-light", Palette.TEXT);
        title.setText(e.name);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        names.addView(title);
        TextView sub = a.text(21, "sans-serif", Palette.TEXT_2);
        sub.setText((e.group ? L.t("Groupe de lumières") : L.t("Lumière")) + (e.area.isEmpty() ? "" : " · " + e.area));
        LinearLayout.LayoutParams subl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subl.topMargin = a.u(6);
        names.addView(sub, subl);
        head.addView(names, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        chip = a.text(20, "sans-serif-medium", Palette.TEXT);
        chip.setPadding(a.u(20), a.u(9), a.u(20), a.u(10));
        chipBg.setCornerRadius(a.u(Radius.PILL));
        chip.setBackground(chipBg);
        head.addView(chip);
        col.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // − intensité +
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        minus = round(mid, false, 116, new Runnable() { @Override public void run() { step(-1); } });
        LinearLayout center = new LinearLayout(a);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER_HORIZONTAL);
        big = a.text(108, "sans-serif-thin", Palette.TEXT);
        big.setIncludeFontPadding(false);
        big.setSingleLine(true);
        center.addView(big, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout track = new FrameLayout(a);
        GradientDrawable tb = new GradientDrawable();
        tb.setCornerRadius(a.u(Radius.PILL));
        tb.setColor(0x1AFFFFFF);
        track.setBackground(tb);
        track.setClipToOutline(true);
        track.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), v.getHeight() / 2f); }
        });
        barFill = new View(a);
        barFill.setPivotX(0);
        barFill.setScaleX(0f);
        track.addView(barFill, MainActivity.match());
        bar = track;
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(a.u(440), a.u(34));
        tl.topMargin = a.u(24);
        center.addView(track, tl);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(a.u(460), ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.leftMargin = cl.rightMargin = a.u(30);
        mid.addView(center, cl);
        plus = round(mid, true, 116, new Runnable() { @Override public void run() { step(1); } });
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ml.topMargin = a.u(26);
        col.addView(mid, ml);

        // intensités en un appui
        levels = new LinearLayout(a);
        levels.setOrientation(LinearLayout.HORIZONTAL);
        levels.setGravity(Gravity.CENTER);
        for (int i = 0; i < LEVELS.length; i++) {
            final int pct = LEVELS[i];
            pill(levels, L.t(LEVEL_NAMES[i]) + " " + pct + " %", new Runnable() { @Override public void run() { setLevel(pct); } }).setTag(pct);
        }
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ll.topMargin = a.u(28);
        if (e.dim) col.addView(levels, ll);

        // blancs et couleurs, si la lumière les connaît
        if (e.whites) {
            whitesRow = labelledRow(col, L.t("Blanc"));
            for (int i = 0; i < KELVINS.length; i++) {
                final int k = Math.max(e.minK, Math.min(e.maxK, KELVINS[i]));
                swatch(whitesRow, HomeAssistant.kelvinColor(k), L.t(KELVIN_NAMES[i]), new Runnable() {
                    @Override public void run() { pickColor(HomeAssistant.kelvinColor(k)); actions.kelvin(e, k); }
                }).setTag(k);
            }
        }
        if (e.colors) {
            colorsRow = labelledRow(col, L.t("Couleur"));
            for (int i = 0; i < COLORS.length; i++) {
                final int rgb = COLORS[i];
                swatch(colorsRow, 0xFF000000 | rgb, L.t(COLOR_NAMES[i]), new Runnable() {
                    @Override public void run() { pickColor(0xFF000000 | rgb); actions.color(e, rgb); }
                }).setTag(rgb);
            }
        }

        power = footer(col, new Runnable() { @Override public void run() { actions.toggle(e); } });
        render();
        show(card, 900, e.dim ? plus : power);
    }

    @Override protected void onClosing() {
        a.h.removeCallbacks(send);
        if (wanted >= 0 && e != null && System.currentTimeMillis() < holdUntil) a.h.post(send); // un appui pas encore envoyé
    }

    /** Nouvel état lu dans la maison : la carte suit, sauf ce qu'on vient de choisir. */
    void update(HomeAssistant.Entity fresh) {
        if (fresh == null || layer == null || e == null || !fresh.id.equals(e.id)) return;
        e = fresh;
        if (System.currentTimeMillis() >= holdUntil) { wanted = -1; wantedColor = 0; }
        render();
    }

    private int level() {
        if (wanted >= 0) return wanted;
        if (!e.on()) return 0;
        return e.level >= 0 ? e.level : 100;
    }

    private void step(int dir) {
        int from = level();
        int next = Math.max(0, Math.min(100, (from / STEP) * STEP + (dir > 0 ? STEP : from % STEP == 0 ? -STEP : 0)));
        if (dir > 0 && from == 0) next = STEP; // éteinte : + la rallume doucement
        if (next == from) return;
        setLevel(next);
    }

    private void setLevel(int pct) {
        wanted = pct;
        holdUntil = System.currentTimeMillis() + HOLD_MS;
        render();
        a.h.removeCallbacks(send);
        a.h.postDelayed(send, SEND_AFTER_MS);
    }

    private void pickColor(int argb) {
        wantedColor = argb;
        if (!e.on() && wanted < 0) wanted = e.level > 0 ? e.level : 70; // une couleur choisie allume la lumière
        holdUntil = System.currentTimeMillis() + HOLD_MS;
        render();
    }

    private final Runnable send = new Runnable() {
        @Override public void run() { if (wanted >= 0 && e != null) actions.level(e, wanted); }
    };

    /** Couleur affichée de la lumière : celle qu'on vient de choisir, sa vraie couleur, sinon un blanc chaud. */
    private int lit() {
        if (wantedColor != 0) return wantedColor;
        return e.color != 0 ? e.color : 0xFFFFC77A;
    }

    private void render() {
        int pct = level();
        boolean on = pct > 0, gone = "unavailable".equals(e.state);
        int c = lit(), rgb = c & 0x00FFFFFF;
        accent = c;
        glowBg.setColors(new int[]{rgb | (on ? 0x66000000 : 0x00000000), rgb | (on ? 0x1A000000 : 0), rgb});
        glowBg.setAlpha(on ? 255 : 0);
        glow.invalidate();
        badgeBg.setColor(on ? c : 0x1FFFFFFF);
        badgeGlyph.setColor(on ? Palette.ON_SELECTED : Palette.TEXT_2);
        chip.setText(gone ? L.t("Indisponible") : on ? (e.group ? L.t("Allumées") : L.t("Allumée")) : (e.group ? L.t("Éteintes") : L.t("Éteinte")));
        chipBg.setColor(on ? rgb | 0x3D000000 : 0x1FFFFFFF);
        chip.setTextColor(on ? Palette.mix(c, 0xFFFFFFFF, 0.6f) : Palette.TEXT_2);
        big.setText(!e.dim ? (on ? L.t("Allumée") : L.t("Éteinte")) : pct + " %");
        big.setTextColor(on ? Palette.TEXT : Palette.TEXT_2);
        barFill.setBackgroundColor(c);
        barFill.animate().scaleX(pct / 100f).setDuration(Motion.FAST).setInterpolator(Motion.EASE).start();
        bar.setVisibility(e.dim ? View.VISIBLE : View.GONE);
        minus.setVisibility(e.dim ? View.VISIBLE : View.GONE);
        plus.setVisibility(e.dim ? View.VISIBLE : View.GONE);
        power.setText(on ? L.t("Éteindre") : L.t("Allumer"));
        for (int i = 0; i < levels.getChildCount(); i++) {
            View p = levels.getChildAt(i);
            p.setActivated(on && Integer.valueOf(pct).equals(p.getTag()));
        }
        markColor(whitesRow, true);
        markColor(colorsRow, false);
        restyle();
    }

    /** Anneau sur le blanc ou la couleur en cours (le plus proche de la couleur annoncée par la lumière). */
    private void markColor(LinearLayout row, boolean whites) {
        if (row == null) return;
        int c = lit() & 0x00FFFFFF;
        View best = null;
        int bestD = whites ? 2600 : 9000; // assez proche seulement
        for (int i = 0; i < row.getChildCount(); i++) {
            View v = row.getChildAt(i);
            if (!(v.getTag() instanceof Integer)) continue;
            v.setActivated(false);
            int sw = whites ? HomeAssistant.kelvinColor((Integer) v.getTag()) & 0x00FFFFFF : (Integer) v.getTag();
            int d = dist(c, sw);
            if (whites && e.kelvin > 0 && wantedColor == 0) d = Math.abs(e.kelvin - (Integer) v.getTag());
            if (d < bestD) { bestD = d; best = v; }
        }
        if (best != null && level() > 0) best.setActivated(true);
    }

    private static int dist(int x, int y) {
        int dr = ((x >> 16) & 0xFF) - ((y >> 16) & 0xFF), dg = ((x >> 8) & 0xFF) - ((y >> 8) & 0xFF), db = (x & 0xFF) - (y & 0xFF);
        return dr * dr + dg * dg + db * db;
    }
}
