// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Page « Maison », en plein écran sur le fond flouté : les appareils Home Assistant choisis, en
 * tuiles de verre (une lumière allumée éclaire sa tuile dans sa couleur, une jauge montre son
 * niveau), les scènes en pastilles, un onglet par pièce. OK allume ou éteint, appui long règle.
 * L'état se met à jour tout seul tant que la page est ouverte.
 */
final class HomePanel {
    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private static final int MAX_SHOWN = 60, SIDE = 112;
    private static final long REFRESH_MS = 8000;
    /** Pièce affichée (« » = toute la maison) : gardée d'une ouverture à l'autre. */
    private static String room = "";
    /** Chaque ampoule affichée, même celles déjà pilotées par un groupe (sinon : les groupes seulement). */
    private static boolean everyBulb;

    private final MainActivity a;
    private FrameLayout page;
    private LinearLayout tabs, body;
    private TextView status;
    private List<HomeAssistant.Entity> all = new ArrayList<>(), shown = new ArrayList<>();
    private final List<HaTile> tiles = new ArrayList<>();
    private final Map<String, GlassUi.Pill> pills = new HashMap<>();
    private final List<TextView> chips = new ArrayList<>();
    /** Liste « Choisir les appareils » ouverte à la place des tuiles. */
    private boolean choosing;

    private HomePanel(MainActivity a) { this.a = a; }

    static void open(final MainActivity a) { new HomePanel(a).show(); }

    private void show() {
        FrameLayout o = a.openOverlay(new Runnable() {
            @Override public void run() { a.refreshHouse(); a.markScenes(); }
        });
        page = new FrameLayout(a);
        ImageView bg = new ImageView(a);
        bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (Glass.backdrop() != null) bg.setImageBitmap(Glass.backdrop());
        page.addView(bg, MainActivity.match());
        View tint = new View(a);
        tint.setBackgroundColor(a.highContrast ? 0xF005060A : 0xA605060A);
        page.addView(tint, MainActivity.match());
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        // la colonne coupe ce qui dépasse de la liste : en défilant, tuiles et scènes ne passent plus
        // sur le titre ni sur les onglets ; les marges de côté sont dans chaque bloc, pour que la
        // tuile sélectionnée garde la place de grandir
        col.setPadding(0, a.u(64), 0, 0);
        page.addView(col, MainActivity.match());
        o.addView(page, MainActivity.match());

        TextView title = a.text(48, "sans-serif-light", Palette.TEXT);
        title.setText(L.t("Maison"));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.leftMargin = tl.rightMargin = a.u(SIDE);
        col.addView(title, tl);
        status = a.text(22, "sans-serif", Palette.TEXT_2);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = a.u(8);
        sl.leftMargin = sl.rightMargin = a.u(SIDE);
        col.addView(status, sl);

        HorizontalScrollView ts = new HorizontalScrollView(a);
        ts.setHorizontalScrollBarEnabled(false);
        ts.setOverScrollMode(View.OVER_SCROLL_NEVER);
        ts.setClipToPadding(false);
        tabs = new LinearLayout(a);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(a.u(SIDE), a.u(22), a.u(SIDE), a.u(4));
        tabs.setVisibility(View.GONE);
        ts.addView(tabs);
        col.addView(ts, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalFadingEdgeEnabled(true);
        sv.setFadingEdgeLength(a.u(60));
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.setPadding(a.u(SIDE), a.u(8), a.u(SIDE), a.u(72));
        sv.addView(body);
        col.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        if (!a.prefs.haConfigured()) {
            status.setText(L.t("Relie Lumen à ton Home Assistant depuis le téléphone :\nonglet Plus › Home Assistant (adresse et jeton)."));
            LinearLayout r = a.listRow(L.t("Ouvrir les réglages du téléphone"), null, new View.OnClickListener() {
                @Override public void onClick(View v) { a.closeOverlay(false); PhonePanel.openPhonePanel(a); }
            });
            addRow(r);
            r.requestFocus();
            return;
        }
        status.setText(L.t("Connexion à Home Assistant…"));
        // focus posé tout de suite pour que Retour ferme la page même pendant le chargement
        page.setFocusable(true);
        page.requestFocus();
        load(true);
    }

    /** Ligne d'action (réessayer, ouvrir le téléphone) : étroite, à gauche, sous le message. */
    private void addRow(View r) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.u(640), a.u(88 * a.textScale));
        lp.topMargin = a.u(24);
        body.addView(r, lp);
    }

    /** Lit les états ; construit la page la première fois, sinon met seulement les tuiles à jour. */
    private void load(final boolean build) {
        final String url = a.prefs.haUrl(), token = a.prefs.haToken();
        io.execute(new Runnable() {
            @Override public void run() {
                List<HomeAssistant.Entity> all = null;
                String err = null;
                try { all = HaStates.load(url, token); }
                catch (Exception e) {
                    err = HomeAssistant.human(e);
                    CrashLog.note(a, "Home Assistant : " + e);
                }
                final List<HomeAssistant.Entity> got = all;
                final String error = err;
                a.h.post(new Runnable() {
                    @Override public void run() {
                        if (!page.isAttachedToWindow()) return;
                        if (got == null) {
                            if (build) { status.setText(error); retryRow(); }
                            return;
                        }
                        if (build) {
                            HomePanel.this.all = got;
                            pick();
                            // tant que la page est ouverte, l'état suit la maison (une seule boucle)
                            a.h.postDelayed(new Runnable() {
                                @Override public void run() {
                                    if (!page.isAttachedToWindow()) return;
                                    load(false);
                                    a.h.postDelayed(this, REFRESH_MS);
                                }
                            }, REFRESH_MS);
                        } else {
                            HomePanel.this.all = got;
                            summary();
                            Map<String, HomeAssistant.Entity> live = new HashMap<>();
                            for (HomeAssistant.Entity e : got) live.put(e.id, e);
                            for (HaTile t : tiles) t.update(live.get(t.entityId()));
                            if (climate != null && climate.showing()) climate.update(live.get(climate.entityId()));
                        }
                    }
                });
            }
        });
    }

    /** Choisit les appareils affichés (groupes de lumières d'abord), puis dessine les onglets et les tuiles. */
    private void pick() {
        shown = HomeAssistant.shown(all, a.prefs.haPinned(), MAX_SHOWN, everyBulb);
        summary();
        buildTabs();
        buildBody(true);
    }

    /** Sous le titre, l'état de la maison en une phrase ; il suit les relectures. */
    private void summary() {
        if (choosing) return;
        if (shown.isEmpty()) { status.setText(L.t("Aucun appareil pilotable trouvé (lumières, chauffage, prises, scènes, volets…).")); return; }
        int on = HomeAssistant.lightsOn(all);
        String lights = on == 0 ? L.t("Toutes les lumières sont éteintes") : on == 1 ? L.t("1 lumière allumée") : on + L.t(" lumières allumées");
        // le chauffage en une phrase, à côté des lumières : « Chauffage : 2 en marche »
        int heat = 0, climates = 0;
        for (HomeAssistant.Entity e : all) if ("climate".equals(e.domain)) { climates++; if (e.on()) heat++; }
        status.setText(climates == 0 ? lights : lights + "   ·   " + (heat == 0 ? L.t("Chauffage éteint") : L.t("Chauffage : ") + heat + L.t(" en marche")));
        status.setTextColor(on == 0 ? Palette.TEXT_2 : Palette.TEXT);
    }

    private void retryRow() {
        body.removeAllViews();
        final LinearLayout r = a.listRow(L.t("Réessayer"), null, new View.OnClickListener() {
            @Override public void onClick(View v) {
                body.removeAllViews();
                status.setText(L.t("Connexion à Home Assistant…"));
                page.requestFocus();
                load(true);
            }
        });
        addRow(r);
        r.requestFocus();
    }

    // ------------------------------------------------------------------ onglets des pièces

    private void buildTabs() {
        tabs.removeAllViews();
        chips.clear();
        TreeSet<String> rooms = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        // toutes les pièces de la maison qui ont un appareil pilotable, pas seulement celles des appareils choisis
        for (HomeAssistant.Entity e : all) if (!e.area.isEmpty()) rooms.add(e.area);
        if (rooms.size() < 2) { room = ""; tabs.setVisibility(View.GONE); return; }
        if (!rooms.contains(room)) room = "";
        tabs.setVisibility(View.VISIBLE);
        chip(L.t("Toute la maison"), "");
        for (String r : rooms) chip(r, r);
    }

    private void chip(String label, final String value) {
        final TextView c = a.text(22, "sans-serif-medium", Palette.TEXT);
        c.setText(label);
        c.setSingleLine(true);
        c.setFocusable(true);
        c.setTag(value);
        c.setPadding(a.u(26), a.u(12), a.u(26), a.u(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.PILL));
        c.setBackground(bg);
        styleChip(c, false);
        c.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                if (f) Sounds.get(a).tick();
                // l'onglet sélectionné s'ouvre tout seul, comme on feuillette
                if (f && !value.equals(room)) { room = value; buildBody(false); }
                for (TextView x : chips) styleChip(x, x.isFocused());
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = a.u(12);
        tabs.addView(c, lp);
        chips.add(c);
    }

    private void styleChip(TextView c, boolean focused) {
        boolean selected = room.equals(c.getTag());
        GradientDrawable bg = (GradientDrawable) c.getBackground();
        bg.setColor(focused ? Palette.SELECTED : selected ? 0x40FFFFFF : 0x14FFFFFF);
        bg.setStroke(Math.max(1, a.u(1.5f)), selected && !focused ? Palette.TEXT_3 : 0x1FFFFFFF);
        c.setTextColor(focused ? Palette.ON_SELECTED : selected ? 0xFFFFFFFF : Palette.TEXT_2);
    }

    // ------------------------------------------------------------------ scènes et tuiles

    private void buildBody(boolean focusFirst) {
        a.rowRefreshers.clear();
        body.removeAllViews();
        tiles.clear();
        pills.clear();
        List<HomeAssistant.Entity> scenes = new ArrayList<>(), devices = new ArrayList<>();
        // une pièce montre ses propres appareils : ceux choisis sur le téléphone s'il y en a dans la
        // pièce, sinon tout ce qu'elle contient (ses groupes de lumières avant ses ampoules)
        final List<HomeAssistant.Entity> here = room.isEmpty() ? all : HomeAssistant.inRoom(all, room);
        for (HomeAssistant.Entity e : room.isEmpty() ? shown : HomeAssistant.shown(here, a.prefs.haPinned(), MAX_SHOWN, everyBulb)) {
            if (e.trigger()) scenes.add(e); else devices.add(e);
        }
        // peu d'appareils : des tuiles plus grandes, qui occupent l'écran
        final int COLS = devices.size() <= 8 ? 4 : 5;
        View first = null;
        String last = a.prefs.haLastScene();
        LinearLayout line = null;
        int screenW = a.root.getWidth() > 0 ? a.root.getWidth() : a.u(1920);
        int wide = screenW - a.u(SIDE * 2), used = 0, free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        for (int i = 0; i < scenes.size(); i++) {
            if (i == 0) body.addView(section(L.t("Scènes")));
            final HomeAssistant.Entity e = scenes.get(i);
            GlassUi.Pill p = new GlassUi.Pill(a, e.name, e.id.equals(last), new View.OnClickListener() {
                @Override public void onClick(View v) { launch(e, v); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = a.u(18);
            // à la ligne quand la pastille ne tient plus : aucune ne sort de l'écran, quel que soit son nom
            p.measure(free, free);
            if (line == null || used + p.getMeasuredWidth() > wide) { line = line(a.u(10), a.u(10)); used = 0; }
            used += p.getMeasuredWidth() + lp.rightMargin;
            line.addView(p, lp);
            pills.put(e.id, p);
            if (first == null) first = p;
        }
        int gap = a.u(28);
        int tw = (wide - gap * (COLS - 1)) / COLS, th = Math.round(tw * 0.56f);
        String domain = null;
        int inLine = 0;
        View firstTile = null;
        for (HomeAssistant.Entity e : devices) {
            if (!e.domain.equals(domain)) {
                domain = e.domain;
                body.addView(section(L.t(HomeAssistant.domainName(domain))));
                inLine = COLS;
            }
            if (inLine == COLS) { line = line(a.u(14), a.u(14)); inLine = 0; }
            HaTile t = new HaTile(a, e, tw, th, actions);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (inLine < COLS - 1) lp.rightMargin = gap;
            line.addView(t, lp);
            tiles.add(t);
            inLine++;
            if (firstTile == null) firstTile = t;
        }
        if (!devices.isEmpty()) {
            TextView hint = a.text(20, "sans-serif", Palette.TEXT_3);
            hint.setText(L.t("OK : allumer ou éteindre   ·   OK maintenu : régler l'intensité, puis ◀ ▶   ·   Chauffage : OK pour la température") + "\n"
                    + L.t("Tes appareils · choisis-les sur le téléphone (Plus › Home Assistant)"));
            hint.setLineSpacing(a.u(8), 1f);
            hint.setPadding(0, a.u(26), 0, 0);
            body.addView(hint);
        }
        // les ampoules rangées derrière leurs groupes restent à portée, tout en bas
        final int bulbs = HomeAssistant.hiddenBulbs(here, a.prefs.haPinned());
        if (bulbs > 0) addRow(a.listRow(everyBulb ? L.t("Afficher seulement les groupes de lumières") : L.t("Afficher chaque ampoule") + " (" + bulbs + ")",
                null, new View.OnClickListener() {
                    @Override public void onClick(View v) { everyBulb = !everyBulb; pick(); }
                }));
        // choisir sur la TV ce que la page montre (chauffage, thermomètres, prises…), comme sur le téléphone
        if (!a.prefs.isKidProfile()) addRow(a.listRow(L.t("Choisir les appareils affichés"), new MainActivity.Value() {
            @Override public String get() { int n = a.prefs.haPinned().size(); return n == 0 ? L.t("automatique") + "   ›" : n + "   ›"; }
        }, new View.OnClickListener() {
            @Override public void onClick(View v) { chooser(); } // ce qui s'affiche, pas un réglage sensible (jamais en profil enfant)
        }));
        // d'abord un appareil (le geste le plus courant), sinon une scène
        if (focusFirst) { if (firstTile != null) firstTile.requestFocus(); else if (first != null) first.requestFocus(); }
        body.setAlpha(0f);
        body.animate().alpha(1f).setStartDelay(0).setDuration(Motion.FAST).setInterpolator(Motion.EASE).start();
    }

    /**
     * Tous les appareils de la maison, rangés par type : OK coche ou décoche ce que la page Maison
     * affiche (le même choix que sur le téléphone). Rien de coché : Lumen choisit tout seul.
     */
    private void chooser() {
        choosing = true;
        a.rowRefreshers.clear();
        body.removeAllViews();
        tiles.clear();
        pills.clear();
        tabs.setVisibility(View.GONE);
        status.setText(L.t("Coche ce que la page Maison affiche : chauffage, températures, lumières, prises… Rien de coché : Lumen choisit pour toi."));
        status.setTextColor(Palette.TEXT_2);
        View.OnClickListener done = new View.OnClickListener() {
            @Override public void onClick(View v) { choosing = false; pick(); }
        };
        LinearLayout top = a.listRow("‹  " + L.t("Terminé"), null, done);
        chooserRow(top);
        String domain = null;
        for (final HomeAssistant.Entity e : all) {
            if (!e.domain.equals(domain)) { domain = e.domain; body.addView(section(L.t(HomeAssistant.domainName(domain)))); }
            String label = e.name + (e.area.isEmpty() ? "" : "  ·  " + e.area);
            chooserRow(a.listRow(label, new MainActivity.Value() {
                @Override public String get() { return a.prefs.haPinned().contains(e.id) ? "✓" : ""; }
            }, new View.OnClickListener() {
                @Override public void onClick(View v) { a.prefs.setHaPinned(e.id, !a.prefs.haPinned().contains(e.id)); }
            }));
        }
        if (!a.prefs.haPinned().isEmpty()) {
            chooserRow(a.listRow(L.t("Tout décocher (choix automatique)"), null, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    for (String id : new ArrayList<>(a.prefs.haPinned())) a.prefs.setHaPinned(id, false);
                    choosing = false;
                    pick();
                }
            }));
        }
        chooserRow(a.listRow("‹  " + L.t("Terminé"), null, done));
        top.requestFocus();
    }

    private void chooserRow(View r) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.u(1100), a.u(80 * a.textScale));
        lp.topMargin = a.u(6);
        body.addView(r, lp);
    }

    private TextView section(String s) {
        TextView t = a.text(20, "sans-serif-medium", Palette.TEXT_2);
        t.setText(s.toUpperCase(java.util.Locale.FRANCE));
        t.setLetterSpacing(0.1f);
        t.setPadding(0, a.u(30), 0, a.u(8));
        return t;
    }

    /** Rangée de tuiles ou de pastilles, avec la place qu'il faut pour qu'elles grandissent à la sélection. */
    private LinearLayout line(int top, int bottom) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setClipChildren(false);
        l.setClipToPadding(false);
        l.setPadding(0, top, 0, bottom);
        body.addView(l, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return l;
    }

    // ------------------------------------------------------------------ actions

    private final HaTile.Listener actions = new HaTile.Listener() {
        @Override public void toggle(final HomeAssistant.Entity e) {
            send(new Call() { @Override public void run(String url, String token) throws Exception { HomeAssistant.call(url, token, e); } }, 450);
        }
        @Override public void level(final HomeAssistant.Entity e, final int pct) {
            send(new Call() { @Override public void run(String url, String token) throws Exception { HomeAssistant.setLevel(url, token, e, pct); } }, 900);
        }
        @Override public void climate(HomeAssistant.Entity e) { climateCard().open(e); }
    };

    private ClimateCard climate;

    /** Carte du chauffage, posée sur la page (la page Maison reste ouverte derrière). */
    private ClimateCard climateCard() {
        if (climate == null) climate = new ClimateCard(a, page, new ClimateCard.Actions() {
            @Override public void temperature(final HomeAssistant.Entity e, final double t) {
                send(new Call() { @Override public void run(String url, String token) throws Exception { HomeAssistant.setTemperature(url, token, e, t); } }, 900);
            }
            @Override public void toggle(HomeAssistant.Entity e) { actions.toggle(e); }
        }, body, tabs);
        return climate;
    }

    private interface Call { void run(String url, String token) throws Exception; }

    /** Envoie une commande, puis relit la maison un instant plus tard (le temps que l'appareil réagisse). */
    private void send(final Call call, final long thenMs) {
        final String url = a.prefs.haUrl(), token = a.prefs.haToken();
        if (!a.prefs.haLastScene().isEmpty()) { // un appareil change : la scène n'est plus forcément en place
            a.prefs.setHaLastScene("");
            for (GlassUi.Pill p : pills.values()) p.setActive(false);
        }
        io.execute(new Runnable() {
            @Override public void run() {
                String err = null;
                try { call.run(url, token); }
                catch (Exception ex) { err = HomeAssistant.human(ex); CrashLog.note(a, "Home Assistant : " + ex); }
                final String error = err;
                a.h.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (error != null) a.showNotice(error);
                        if (page.isAttachedToWindow()) load(false);
                    }
                }, error == null ? thenMs : 0);
            }
        });
    }

    private void launch(final HomeAssistant.Entity e, View from) {
        Ripple.play(a, from);
        if ("scene".equals(e.domain)) {
            a.prefs.setHaLastScene(e.id);
            for (Map.Entry<String, GlassUi.Pill> p : pills.entrySet()) p.getValue().setActive(p.getKey().equals(e.id));
        }
        final String url = a.prefs.haUrl(), token = a.prefs.haToken();
        io.execute(new Runnable() {
            @Override public void run() {
                String err = null;
                try { HomeAssistant.call(url, token, e); }
                catch (Exception ex) { err = HomeAssistant.human(ex); CrashLog.note(a, "Home Assistant : " + ex); }
                final String error = err;
                a.h.postDelayed(new Runnable() {
                    @Override public void run() {
                        a.showNotice(error != null ? error : e.name);
                        if (page.isAttachedToWindow()) load(false);
                    }
                }, error == null ? 450 : 0);
            }
        });
    }
}
