// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Un appareil Home Assistant : son nom, son état, et sa ligne. Allumé, la ligne prend la couleur de
 * la lumière (ou du blanc pour le reste), aussi loin que le niveau (intensité, position, vitesse) ;
 * sélectionné, la ligne entière s'éclaire dessous. OK allume ou éteint ; appui long sur OK : réglage, ◀ ▶ changent le niveau, OK termine.
 * Chauffage : la température de la pièce et la température voulue ; OK ouvre sa carte (− / +,
 * allumer ou éteindre). Capteur (température, humidité) : sa valeur, seulement lue.
 */
final class HaTile extends FrameLayout {

    interface Listener {
        void toggle(HomeAssistant.Entity e);
        void level(HomeAssistant.Entity e, int pct);
        /** OK sur un chauffage : ouvrir sa carte de réglage. */
        void climate(HomeAssistant.Entity e);
        /** OK maintenu sur une lumière : ouvrir sa carte (intensité, blancs, couleurs). */
        void light(HomeAssistant.Entity e);
    }

    /** Chauffage qui chauffe (orangé) ou refroidit (bleuté). */
    private static final int HEAT = 0xFFFFA36B, COOL = 0xFF8CC8FF;

    /** Blanc chaud d'une lumière qui n'annonce pas sa couleur. */
    private static final int WARM = 0xFFFFD9A0;
    private static final int STEP = 10;
    private static final long SEND_AFTER_MS = 350, HOLD_MS = 2500;

    private final MainActivity a;
    /** Filet, trait de la sélection et niveau, l'un sur l'autre. */
    private final View focusLine, level;
    private final TextView name, state;
    private final Listener listener;
    private HomeAssistant.Entity e;
    private boolean adjusting, waiting;
    private int wanted = -1;      // niveau choisi sur la TV, pas encore confirmé par la maison
    private long holdUntil;       // d'ici là, les relectures ne remplacent pas ce qu'on vient de régler

    HaTile(final MainActivity a, HomeAssistant.Entity entity, Listener l) {
        super(a);
        this.a = a;
        this.listener = l;
        this.e = entity;
        setFocusable(true);
        setClickable(true);
        setSoundEffectsEnabled(false);
        Lit.noHighlight(this);
        int thick = Math.max(2, a.u(4));
        View hair = new View(a);
        hair.setBackgroundColor(Palette.LINE);
        LayoutParams hl = new LayoutParams(LayoutParams.MATCH_PARENT, a.ui.hair(), Gravity.BOTTOM);
        hl.bottomMargin = (thick - a.ui.hair()) / 2;
        addView(hair, hl);
        focusLine = new View(a);
        focusLine.setBackgroundColor(0x8CFFFFFF);
        focusLine.setAlpha(0f);
        addView(focusLine, new LayoutParams(LayoutParams.MATCH_PARENT, thick, Gravity.BOTTOM));
        level = new View(a);
        level.setPivotX(0f);
        level.setScaleX(0f);
        addView(level, new LayoutParams(LayoutParams.MATCH_PARENT, thick, Gravity.BOTTOM));
        LinearLayout txt = new LinearLayout(a);
        txt.setOrientation(LinearLayout.VERTICAL);
        name = a.text(36, "sans-serif-light", Palette.TEXT);
        name.setShadowLayer(a.u(6), 0, 0, Palette.SHADOW);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(name);
        state = a.text(24, "sans-serif", Palette.TEXT_2);
        state.setShadowLayer(a.u(6), 0, 0, Palette.SHADOW);
        state.setSingleLine(true);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        sl.topMargin = a.u(4);
        txt.addView(state, sl);
        LayoutParams tl = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        tl.bottomMargin = a.u(20);
        addView(txt, tl);

        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                if (f) Sounds.get(a).tick(); else if (adjusting) endAdjust();
                focusLine.animate().alpha(f ? 1f : 0f).setDuration(Motion.FOCUS).start();
                name.setTextColor(f || lit() ? 0xFFFFFFFF : Palette.TEXT_2);
            }
        });
        setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (!e.available() || "unavailable".equals(e.state)) { a.showNotice(e.name + L.t(" ne répond pas")); return; }
                if (e.readOnly()) { Sounds.get(a).tock(); a.showNotice(e.name + "  ·  " + stateText(false)); return; }
                if ("climate".equals(e.domain)) { Sounds.get(a).tock(); listener.climate(e); return; }
                Sounds.get(a).tock();
                waiting = true;
                render();
                listener.toggle(e);
            }
        });
        setOnLongClickListener(new OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                if (e.readOnly()) { a.showNotice(e.name + "  ·  " + stateText(false)); return true; }
                if ("climate".equals(e.domain)) { Sounds.get(a).tock(); listener.climate(e); return true; }
                if ("light".equals(e.domain) && !"unavailable".equals(e.state)) { Sounds.get(a).tock(); listener.light(e); return true; }
                if (!HomeAssistant.adjustable(e)) { a.showNotice(L.t("Cet appareil s'allume ou s'éteint, sans réglage")); return true; }
                Sounds.get(a).tock();
                adjusting = true;
                wanted = shownLevel();
                render();
                return true;
            }
        });
        setOnKeyListener(new OnKeyListener() {
            @Override public boolean onKey(View v, int code, KeyEvent ev) {
                if (!adjusting) return false;
                // l'appui long qui a ouvert le réglage se termine : son relâchement ne doit rien faire
                boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER;
                if (ok && ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() > 0) return true;
                if (ok && ev.getAction() == KeyEvent.ACTION_UP && (ev.getFlags() & KeyEvent.FLAG_CANCELED_LONG_PRESS) != 0) return true;
                if (ok && ev.getAction() == KeyEvent.ACTION_UP && !released) { released = true; return true; }
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return true;
                if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    int next = Math.max(0, Math.min(100, (wanted / STEP) * STEP + (code == KeyEvent.KEYCODE_DPAD_RIGHT ? STEP : wanted % STEP == 0 ? -STEP : 0)));
                    if (next != wanted) {
                        wanted = next;
                        Sounds.get(a).tick();
                        holdUntil = System.currentTimeMillis() + HOLD_MS;
                        render();
                        a.h.removeCallbacks(send);
                        a.h.postDelayed(send, SEND_AFTER_MS);
                    }
                    return true;
                }
                endAdjust();
                // OK et Retour terminent seulement le réglage ; ▲ ▼ le terminent et déplacent la sélection
                return ok || code == KeyEvent.KEYCODE_BACK;
            }
        });
        render();
    }

    /** Le relâchement de l'appui long a-t-il déjà été vu ? (sinon il fermerait le réglage aussitôt ouvert) */
    private boolean released;

    private final Runnable send = new Runnable() {
        @Override public void run() { if (wanted >= 0) listener.level(e, wanted); }
    };

    private void endAdjust() {
        adjusting = false;
        released = false;
        render();
    }

    String entityId() { return e.id; }

    /** Nouvel état lu dans la maison. */
    void update(HomeAssistant.Entity fresh) {
        if (fresh == null) return;
        e = fresh;
        waiting = false;
        if (!adjusting && System.currentTimeMillis() >= holdUntil) wanted = -1;
        render();
    }

    private boolean lit() { return wanted >= 0 ? wanted > 0 : e.on(); }

    private int shownLevel() {
        if (wanted >= 0) return wanted;
        if (e.level >= 0) return e.on() || "cover".equals(e.domain) ? e.level : 0;
        return e.on() ? 100 : 0;
    }

    private void render() {
        boolean gone = "unavailable".equals(e.state);
        boolean on = lit();
        int lit = "light".equals(e.domain) ? (e.color != 0 ? e.color : WARM) : 0xFFFFFFFF;
        if ("climate".equals(e.domain)) lit = "cooling".equals(e.action) || "cool".equals(e.state) ? COOL : "idle".equals(e.action) ? 0xFFFFFFFF : HEAT;
        boolean light = "light".equals(e.domain);
        boolean gauge = (on || "cover".equals(e.domain)) && (wanted >= 0 || e.level >= 0) && HomeAssistant.adjustable(e);
        level.setBackgroundColor(lit);
        level.animate().scaleX(gauge ? shownLevel() / 100f : on && !e.readOnly() ? 1f : 0f).setStartDelay(0).setDuration(Motion.FAST).setInterpolator(Motion.EASE).start();
        name.setTextColor(isFocused() || on ? 0xFFFFFFFF : Palette.TEXT_2);
        name.setText(e.name);
        String s = waiting ? "…" : stateText(on);
        state.setText(adjusting ? "‹   " + shownLevel() + " %   ›" : s);
        state.setTextColor(adjusting ? Palette.TEXT : on ? (light ? Palette.mix(lit, 0xFFFFFFFF, 0.6f) : Palette.TEXT) : Palette.TEXT_2);
        setAlpha(gone ? 0.45f : 1f);
        setContentDescription(e.name + ", " + s);
    }

    private String stateText(boolean on) {
        if (e.readOnly()) return "unavailable".equals(e.state) ? L.t("Indisponible") : HomeAssistant.number(e.value, e.unit, L.french());
        if ("climate".equals(e.domain) && !"unavailable".equals(e.state)) {
            String unit = HomeAssistant.climateUnit(e);
            String now = Double.isNaN(e.current) ? "" : HomeAssistant.number(e.current, unit, L.french());
            if (!e.on()) return now.isEmpty() ? off() : L.t("Éteint") + " · " + now;
            double want = e.target;
            String head = now.isEmpty() ? L.t(HomeAssistant.climateDoing(e)) : now;
            return Double.isNaN(want) ? head + " · " + L.t(HomeAssistant.climateDoing(e)) : head + "  →  " + HomeAssistant.number(want, unit, L.french());
        }
        if (wanted >= 0 && HomeAssistant.adjustable(e)) return wanted == 0 && !"cover".equals(e.domain) ? off() : wanted + " %";
        switch (e.state) {
            case "on": return e.level > 0 && HomeAssistant.adjustable(e) ? e.level + " %" : "light".equals(e.domain) ? L.t("Allumée") : L.t("Allumé");
            case "off": return off();
            case "open": return e.level >= 0 && e.level < 100 ? e.level + " %" : L.t("Ouvert");
            case "opening": return L.t("Ouverture…");
            case "closed": return L.t("Fermé");
            case "closing": return L.t("Fermeture…");
            case "playing": return L.t("Lecture");
            case "paused": return L.t("Pause");
            case "idle": case "standby": return L.t("En veille");
            case "unavailable": return L.t("Indisponible");
            case "unknown": return "—";
            default: return e.state;
        }
    }

    private String off() { return "light".equals(e.domain) ? L.t("Éteinte") : L.t("Éteint"); }
}
