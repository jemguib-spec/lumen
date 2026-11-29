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
    private LinearLayout tabs, body, scenesBox, header;
    private ScrollView scroll;
    /** « Tout éteindre » dans l'en-tête quand il n'y a pas de scènes (une rangée de moins). */
    private View headerOff;
    private final List<ClimateTile> climateTiles = new ArrayList<>();
    /** Montre ou cache la flèche › des pièces cachées à droite. */
    private Runnable moreRooms;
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

        // en-tête : « Maison » et la maison en une phrase ; à droite, le temps dehors et l'heure
        header = new LinearLayout(a);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.BOTTOM);
        LinearLayout left = new LinearLayout(a);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView title = a.text(66, "sans-serif-thin", Palette.TEXT);
        title.setText(L.t("Maison"));
        left.addView(title);
        status = a.text(25, "sans-serif-light", Palette.TEXT_2);
        status.setSingleLine(true);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = a.u(12);
        left.addView(status, sl);
        header.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (a.weather.hasCity()) header.addView(weatherChip(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        android.widget.TextClock clock = new android.widget.TextClock(a);
        clock.setFormat24Hour("H:mm");
        clock.setFormat12Hour("h:mm");
        clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 62 * a.unit);
        clock.setTypeface(Fonts.get("sans-serif-thin", android.graphics.Typeface.NORMAL));
        clock.setTextColor(Palette.TEXT);
        clock.setIncludeFontPadding(false);
        LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        kl.leftMargin = a.u(36);
        header.addView(clock, kl);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.leftMargin = hl.rightMargin = a.u(SIDE);
        col.addView(header, hl);

        // scènes de la maison en pastilles, sous l'en-tête
        scenesBox = new LinearLayout(a);
        scenesBox.setOrientation(LinearLayout.VERTICAL);
        scenesBox.setClipChildren(false);
        scenesBox.setClipToPadding(false);
        scenesBox.setPadding(a.u(SIDE), a.u(26), a.u(SIDE), 0);
        scenesBox.setVisibility(View.GONE);
        col.addView(scenesBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        HorizontalScrollView ts = new HorizontalScrollView(a);
        ts.setHorizontalScrollBarEnabled(false);
        ts.setOverScrollMode(View.OVER_SCROLL_NEVER);
        ts.setClipToPadding(false);
        tabs = new LinearLayout(a) {
            // en remontant des tuiles, la sélection arrive sur la pièce affichée, pas sur la carte juste
            // au-dessus (qui ouvrirait une autre pièce) ; ◀ ▶ dans la rangée feuillettent les pièces
            @Override public void addFocusables(java.util.ArrayList<View> views, int direction, int mode) {
                View f = a.getCurrentFocus();
                if (f != null && !MainActivity.isInside(f, this) && getDescendantFocusability() != FOCUS_BLOCK_DESCENDANTS) {
                    for (int i = 0; i < getChildCount(); i++) {
                        View c = getChildAt(i);
                        if (room.equals(c.getTag()) && c.isFocusable() && c.getVisibility() == VISIBLE) { views.add(c); return; }
                    }
                }
                super.addFocusables(views, direction, mode);
            }
        };
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(a.u(SIDE), a.u(30), a.u(SIDE), a.u(18));
        tabs.setClipChildren(false);
        tabs.setClipToPadding(false);
        ts.setClipChildren(false);
        tabs.setVisibility(View.GONE);
        ts.addView(tabs);
        // d'autres pièces à droite, hors de l'écran : un fondu et une flèche › le disent
        ts.setHorizontalFadingEdgeEnabled(true);
        ts.setFadingEdgeLength(a.u(90));
        FrameLayout roomsBox = new FrameLayout(a);
        roomsBox.setClipChildren(false);
        roomsBox.addView(ts, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final ImageView more = new ImageView(a);
        more.setImageDrawable(new Glyph(Glyph.CHEVRON_RIGHT, Palette.TEXT));
        GradientDrawable mb = new GradientDrawable();
        mb.setShape(GradientDrawable.OVAL);
        mb.setColor(0x33000000);
        more.setBackground(mb);
        more.setPadding(a.u(10), a.u(10), a.u(10), a.u(10));
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(a.u(52), a.u(52), Gravity.END | Gravity.CENTER_VERTICAL);
        mlp.rightMargin = a.u(SIDE / 2 - 26);
        roomsBox.addView(more, mlp);
        more.setVisibility(View.GONE);
        moreRooms = new Runnable() {
            @Override public void run() {
                View inner = tabs;
                boolean hidden = tabs.getVisibility() != View.VISIBLE || inner.getWidth() <= ts.getWidth() + 2
                        || ts.getScrollX() + ts.getWidth() >= inner.getWidth() - a.u(SIDE);
                more.setVisibility(hidden ? View.GONE : View.VISIBLE);
            }
        };
        ts.getViewTreeObserver().addOnScrollChangedListener(new android.view.ViewTreeObserver.OnScrollChangedListener() {
            @Override public void onScrollChanged() { moreRooms.run(); }
        });
        tabs.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) { moreRooms.run(); }
        });
        col.addView(roomsBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView sv = new ScrollView(a);
        scroll = sv;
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

    /** Pastille « Dehors 6 °C » avec le pictogramme du ciel : la météo de la ville de Lumen, sans requête de plus. */
    private View weatherChip() {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(a.u(22), a.u(12), a.u(26), a.u(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.PILL));
        bg.setColor(0x12FFFFFF);
        bg.setStroke(Math.max(1, a.u(1.5f)), 0x1FFFFFFF);
        c.setBackground(bg);
        final Glyph g = new Glyph(Glyph.CLOUD, Palette.TEXT);
        ImageView iv = new ImageView(a);
        iv.setImageDrawable(g);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(a.u(30), a.u(30));
        il.rightMargin = a.u(12);
        c.addView(iv, il);
        final TextView t = a.text(23, "sans-serif", Palette.TEXT);
        t.setText(L.t("Dehors"));
        c.addView(t);
        c.setVisibility(View.INVISIBLE);
        final View chip = c;
        a.weather.forecast(new Weather.ForecastCallback() {
            @Override public void onForecast(final Forecast f) {
                a.h.post(new Runnable() {
                    @Override public void run() {
                        g.setType(NotifyUi.glyphFor(f.code));
                        t.setText(L.t("Dehors ") + Forecast.degrees(f.temp));
                        chip.setVisibility(View.VISIBLE);
                    }
                });
            }
        });
        return c;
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
                            for (ClimateTile t : climateTiles) t.update(live.get(t.entityId()));
                            if (climate != null && climate.showing()) climate.update(live.get(climate.entityId()));
                            if (lightCard != null && lightCard.showing()) lightCard.update(live.get(lightCard.entityId()));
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
        buildScenes();
        buildTabs();
        // après la mise en page des scènes et des pièces : la place qui reste pour les tuiles est alors connue
        body.removeAllViews();
        page.post(new Runnable() { @Override public void run() { if (page.isAttachedToWindow() && !choosing) buildBody(true); } });
    }

    /**
     * Sous le titre, la maison en une phrase, qui suit les relectures : « 3 lumières allumées ·
     * 20,5 °C au salon · Chauffage en marche ».
     */
    private void summary() {
        if (choosing) return;
        if (shown.isEmpty()) { status.setText(L.t("Aucun appareil pilotable trouvé (lumières, chauffage, prises, scènes, volets…).")); return; }
        int on = HomeAssistant.lightsOn(all);
        StringBuilder b = new StringBuilder(on == 0 ? L.t("Toutes les lumières sont éteintes") : on == 1 ? L.t("1 lumière allumée") : on + L.t(" lumières allumées"));
        // une température de pièce : celle du chauffage d'abord (souvent le salon), sinon un thermomètre rangé dans une pièce
        String where = "";
        double t = Double.NaN;
        for (HomeAssistant.Entity e : all) if ("climate".equals(e.domain) && !Double.isNaN(e.current)) { t = e.current; where = e.area; break; }
        if (Double.isNaN(t)) for (HomeAssistant.Entity e : all)
            if ("sensor".equals(e.domain) && "temperature".equals(e.kind) && !Double.isNaN(e.value) && !e.area.isEmpty()) { t = e.value; where = e.area; break; }
        if (!Double.isNaN(t)) b.append("   ·   ").append(HomeAssistant.number(t, "°C", L.french()))
                .append(where.isEmpty() ? "" : " · " + where);
        int heat = 0, climates = 0;
        for (HomeAssistant.Entity e : all) if ("climate".equals(e.domain)) { climates++; if (e.on()) heat++; }
        if (climates > 0) b.append("   ·   ").append(heat == 0 ? L.t("Chauffage éteint") : L.t("Chauffage en marche"));
        status.setText(b.toString());
        status.setTextColor(Palette.TEXT_2);
        for (Runnable r : roomRefresh) r.run();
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

    // ------------------------------------------------------------------ cartes des pièces

    /** Remise à jour des cartes des pièces (température, état) à chaque relecture. */
    private final List<Runnable> roomRefresh = new ArrayList<>();

    private void buildTabs() {
        tabs.removeAllViews();
        chips.clear();
        roomRefresh.clear();
        TreeSet<String> rooms = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        // toutes les pièces de la maison qui ont un appareil pilotable, pas seulement celles des appareils choisis
        for (HomeAssistant.Entity e : all) if (!e.area.isEmpty()) rooms.add(e.area);
        if (rooms.size() < 2) { room = ""; tabs.setVisibility(View.GONE); return; }
        if (!rooms.contains(room)) room = "";
        tabs.setVisibility(View.VISIBLE);
        roomCard(L.t("Toute la maison"), "");
        for (String r : rooms) roomCard(r, r);
    }

    /**
     * Carte d'une pièce : son nom, sa température, et ce qui s'y passe (« 3 lumières · Chauffe »,
     * « Volet fermé », « Humidité 62 % »…). La sélectionner l'ouvre, comme on feuillette ; la pièce
     * ouverte reste claire quand on descend vers ses appareils.
     */
    private void roomCard(String label, final String value) {
        final LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setFocusable(true);
        c.setTag(value);
        c.setPadding(a.u(26), a.u(20), a.u(26), a.u(20));
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.HA_TILE));
        c.setBackground(bg);
        LinearLayout top = new LinearLayout(a);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.BOTTOM);
        // petite icône de la pièce, devinée de son nom (canapé, lit, casserole…)
        final Glyph icon = new Glyph(value.isEmpty() ? Glyph.HOME : roomGlyph(label), Palette.TEXT);
        ImageView iv = new ImageView(a);
        iv.setImageDrawable(icon);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(a.u(30), a.u(30));
        il.rightMargin = a.u(10);
        il.bottomMargin = a.u(2);
        top.addView(iv, il);
        final TextView name = a.text(25, "sans-serif-medium", Palette.TEXT);
        name.setText(label);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView temp = a.text(38, "sans-serif-light", Palette.TEXT);
        temp.setSingleLine(true);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.leftMargin = a.u(12);
        top.addView(temp, tl);
        c.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        c.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1f));
        final TextView what = a.text(19, "sans-serif", Palette.TEXT_2);
        what.setSingleLine(true);
        what.setEllipsize(android.text.TextUtils.TruncateAt.END);
        c.addView(what);
        final Runnable refresh = new Runnable() {
            @Override public void run() {
                List<HomeAssistant.Entity> in = value.isEmpty() ? all : HomeAssistant.inRoom(all, value);
                double t = value.isEmpty() ? Double.NaN : HomeAssistant.roomTemp(in);
                temp.setText(Double.isNaN(t) ? "" : HomeAssistant.number(t, "°", L.french()).replace(" °", "°"));
                what.setText(roomStatus(in));
                boolean selected = room.equals(value), f = c.isFocused();
                bg.setColor(selected || f ? Palette.SELECTED : 0x12FFFFFF);
                bg.setStroke(Math.max(1, a.u(f ? 3 : 1.5f)), f ? 0xFFFFFFFF : selected ? 0x00FFFFFF : 0x1FFFFFFF);
                int ink = selected || f ? Palette.ON_SELECTED : Palette.TEXT;
                name.setTextColor(ink);
                temp.setTextColor(ink);
                icon.setColor(ink);
                // sur la carte claire, l'état reste bien lisible (gris foncé, pas le gris pâle des réglages)
                what.setTextColor(selected || f ? Palette.mix(Palette.ON_SELECTED, Palette.SELECTED, 0.28f) : Palette.TEXT_2);
                c.setContentDescription(name.getText() + ", " + temp.getText() + ", " + what.getText());
            }
        };
        roomRefresh.add(refresh);
        refresh.run();
        c.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                if (f) Sounds.get(a).tick();
                c.animate().scaleX(f ? 1.04f : 1f).scaleY(f ? 1.04f : 1f).setDuration(Motion.FAST).setInterpolator(Motion.EASE).start();
                // la carte sélectionnée ouvre sa pièce tout de suite, comme on feuillette
                if (f && !value.equals(room)) { room = value; buildBody(false); }
                for (Runnable r : roomRefresh) r.run();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.u(300), a.u(136 * Math.max(1f, a.textScale)));
        lp.rightMargin = a.u(22);
        tabs.addView(c, lp);
    }

    /** Icône d'une pièce selon son genre (HomeAssistant.roomKind). */
    static int roomGlyph(String name) {
        switch (HomeAssistant.roomKind(name)) {
            case "salon": return Glyph.SOFA;
            case "chambre": return Glyph.BED;
            case "cuisine": return Glyph.POT;
            case "bain": return Glyph.DROP;
            case "repas": return Glyph.TABLE;
            case "bureau": return Glyph.DESK;
            case "entree": return Glyph.DOOR;
            case "jardin": return Glyph.TREE;
            case "garage": return Glyph.GARAGE;
            case "enfant": return Glyph.STAR_SMALL;
            default: return Glyph.HOME;
        }
    }

    /** Ce qui se passe dans une pièce, en quelques mots. */
    private String roomStatus(List<HomeAssistant.Entity> in) {
        int lights = 0, plugs = 0;
        boolean heating = false, closed = false;
        double hum = Double.NaN;
        for (HomeAssistant.Entity e : in) {
            if ("light".equals(e.domain) && e.on() && !e.group) lights++;
            else if ("switch".equals(e.domain) && e.on()) plugs++;
            else if ("climate".equals(e.domain) && ("heating".equals(e.action) || "heat".equals(e.state) && e.action.isEmpty())) heating = true;
            else if ("cover".equals(e.domain) && "closed".equals(e.state)) closed = true;
            else if ("sensor".equals(e.domain) && "humidity".equals(e.kind) && Double.isNaN(hum)) hum = e.value;
        }
        if (lights == 0) for (HomeAssistant.Entity e : in) if ("light".equals(e.domain) && e.on()) lights++; // seulement des groupes
        StringBuilder b = new StringBuilder();
        if (lights > 0) b.append(lights == 1 ? L.t("1 lumière") : lights + L.t(" lumières"));
        if (heating) b.append(b.length() > 0 ? "   " : "").append(L.t("Chauffe"));
        if (b.length() > 0) return b.toString();
        if (plugs > 0) return plugs == 1 ? L.t("1 prise allumée") : plugs + L.t(" prises allumées");
        if (closed) return L.t("Volet fermé");
        if (!Double.isNaN(hum)) return L.t("Humidité ") + HomeAssistant.number(hum, "%", L.french());
        return L.t("Tout est éteint");
    }

    // ------------------------------------------------------------------ scènes

    /** Scènes de toute la maison, en pastilles, et « Tout éteindre » au bout de la rangée. */
    private void buildScenes() {
        scenesBox.removeAllViews();
        pills.clear();
        List<HomeAssistant.Entity> scenes = new ArrayList<>();
        boolean anyLight = false;
        for (HomeAssistant.Entity e : shown) if (e.trigger()) scenes.add(e);
        for (HomeAssistant.Entity e : all) if ("light".equals(e.domain)) anyLight = true;
        String last = a.prefs.haLastScene();
        int screenW = a.root.getWidth() > 0 ? a.root.getWidth() : a.u(1920);
        int wide = screenW - a.u(SIDE * 2), used = 0, free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        LinearLayout line = null;
        for (final HomeAssistant.Entity e : scenes) {
            GlassUi.Pill p = new GlassUi.Pill(a, e.name, e.id.equals(last), new View.OnClickListener() {
                @Override public void onClick(View v) { launch(e, v); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = a.u(16);
            // à la ligne quand la pastille ne tient plus : aucune ne sort de l'écran, quel que soit son nom
            p.measure(free, free);
            if (line == null || used + p.getMeasuredWidth() > wide) { line = sceneLine(); used = 0; }
            used += p.getMeasuredWidth() + lp.rightMargin;
            line.addView(p, lp);
            pills.put(e.id, p);
        }
        if (headerOff != null) { header.removeView(headerOff); headerOff = null; }
        if (anyLight && scenes.isEmpty()) {
            // pas de scènes : « Tout éteindre » va dans l'en-tête, à côté de la météo, plutôt que seul sur une rangée
            GlassUi.Pill off = new GlassUi.Pill(a, L.t("Tout éteindre"), false, new View.OnClickListener() {
                @Override public void onClick(View v) { allOff(v); }
            });
            LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ol.rightMargin = a.u(20);
            ol.gravity = Gravity.CENTER_VERTICAL;
            header.addView(off, 1, ol);
            headerOff = off;
        } else if (anyLight) {
            GlassUi.Pill off = new GlassUi.Pill(a, L.t("Tout éteindre"), false, new View.OnClickListener() {
                @Override public void onClick(View v) { allOff(v); }
            });
            off.measure(free, free);
            if (line == null || used + off.getMeasuredWidth() > wide) { line = sceneLine(); used = 0; }
            line.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f)); // poussée au bout de la rangée
            line.addView(off, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        scenesBox.setVisibility(scenesBox.getChildCount() == 0 ? View.GONE : View.VISIBLE);
    }

    private LinearLayout sceneLine() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setClipChildren(false);
        l.setClipToPadding(false);
        l.setPadding(0, a.u(8), 0, a.u(8));
        scenesBox.addView(l, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return l;
    }

    /** « Tout éteindre » : toutes les lumières de la maison d'un coup. */
    private void allOff(View from) {
        Ripple.play(a, from);
        if (!a.prefs.haLastScene().isEmpty()) { a.prefs.setHaLastScene(""); for (GlassUi.Pill p : pills.values()) p.setActive(false); }
        send(new Call() {
            @Override public void run(String url, String token) throws Exception { HomeAssistant.post(url, token, HomeAssistant.lightsOffRequest(null)); }
        }, 700);
        a.showNotice(L.t("Toutes les lumières s'éteignent"));
    }

    // ------------------------------------------------------------------ appareils

    private void buildBody(boolean focusFirst) {
        a.rowRefreshers.clear();
        body.removeAllViews();
        tiles.clear();
        climateTiles.clear();
        List<HomeAssistant.Entity> climates = new ArrayList<>(), devices = new ArrayList<>();
        // une pièce montre ses propres appareils : ceux choisis sur le téléphone s'il y en a dans la
        // pièce, sinon tout ce qu'elle contient (ses groupes de lumières avant ses ampoules)
        final List<HomeAssistant.Entity> here = room.isEmpty() ? all : HomeAssistant.inRoom(all, room);
        for (HomeAssistant.Entity e : room.isEmpty() ? shown : HomeAssistant.shown(here, a.prefs.haPinned(), MAX_SHOWN, everyBulb)) {
            if (e.trigger()) continue; // les scènes sont en haut
            if ("climate".equals(e.domain)) climates.add(e); else devices.add(e);
        }
        // ce qui ne répond pas va à la fin (grisé) : les appareils utiles d'abord
        java.util.List<HomeAssistant.Entity> gone = new ArrayList<>();
        for (java.util.Iterator<HomeAssistant.Entity> it = devices.iterator(); it.hasNext(); ) {
            HomeAssistant.Entity e = it.next();
            if ("unavailable".equals(e.state)) { gone.add(e); it.remove(); }
        }
        devices.addAll(gone);
        int screenW = a.root.getWidth() > 0 ? a.root.getWidth() : a.u(1920);
        int wide = screenW - a.u(SIDE * 2);
        final int gap = a.u(24);
        // tout sur un écran si possible : colonnes et taille des tuiles choisies selon la place qui reste
        int room0 = scroll.getHeight() > 0 ? scroll.getHeight() : a.u(560);
        int avail = room0 - body.getPaddingTop() - a.u(14) - a.u(24); // marge du bloc, et place pour la tuile qui grossit
        GridFit.Layout fit = GridFit.choose(devices.size(), climates.size(), wide, avail, gap, a.u(150), a.u(250), 0.55f);
        int tw = fit.tw, th = fit.th;
        View firstTile = null;
        // le chauffage en grand, à gauche (deux tuiles de haut) ; les autres appareils à côté
        LinearLayout block = new LinearLayout(a);
        block.setOrientation(LinearLayout.HORIZONTAL);
        block.setClipChildren(false);
        block.setClipToPadding(false);
        block.setPadding(0, a.u(14), 0, 0);
        if (!climates.isEmpty()) {
            LinearLayout left = new LinearLayout(a);
            left.setOrientation(LinearLayout.VERTICAL);
            left.setClipChildren(false);
            left.setClipToPadding(false);
            for (HomeAssistant.Entity e : climates) {
                ClimateTile t = new ClimateTile(a, e, tw, th * 2 + gap, actions);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (left.getChildCount() > 0) lp.topMargin = gap;
                left.addView(t, lp);
                climateTiles.add(t);
                if (firstTile == null) firstTile = t;
            }
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ll.rightMargin = gap;
            block.addView(left, ll);
        }
        LinearLayout grid = new LinearLayout(a);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        block.addView(grid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        int perLine = fit.cols;
        // tout tient : une seule grille, sans titres ; sinon (grande maison), rangée par type d'appareil
        boolean sections = !fit.fits && room.isEmpty() && climates.isEmpty();
        String domain = null;
        LinearLayout line = null;
        int inLine = perLine;
        for (HomeAssistant.Entity e : devices) {
            if (sections && !e.domain.equals(domain)) {
                domain = e.domain;
                grid.addView(section(L.t(HomeAssistant.domainName(domain))));
                inLine = perLine;
            }
            if (inLine == perLine) {
                line = new LinearLayout(a);
                line.setOrientation(LinearLayout.HORIZONTAL);
                line.setClipChildren(false);
                line.setClipToPadding(false);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (grid.getChildCount() > 0 && !(grid.getChildAt(grid.getChildCount() - 1) instanceof TextView)) rl.topMargin = gap;
                grid.addView(line, rl);
                inLine = 0;
            }
            HaTile t = new HaTile(a, e, tw, th, actions);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (inLine < perLine - 1) lp.rightMargin = gap;
            line.addView(t, lp);
            tiles.add(t);
            inLine++;
            if (firstTile == null) firstTile = t;
        }
        if (!climates.isEmpty() || !devices.isEmpty()) body.addView(block, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (!devices.isEmpty() || !climates.isEmpty()) {
            TextView hint = a.text(20, "sans-serif", Palette.TEXT_3);
            hint.setText(L.t("◀ ▶ pièces et appareils   ·   OK allumer ou éteindre   ·   OK maintenu : intensité et couleur"));
            hint.setPadding(0, a.u(30), 0, 0);
            body.addView(hint);
        } else if (!room.isEmpty()) {
            TextView none = a.text(22, "sans-serif", Palette.TEXT_2);
            none.setText(L.t("Rien à piloter dans cette pièce"));
            none.setPadding(0, a.u(30), 0, 0);
            body.addView(none);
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
        if (focusFirst) {
            View firstPill = pills.isEmpty() ? null : pills.values().iterator().next();
            if (firstTile != null) firstTile.requestFocus(); else if (firstPill != null) firstPill.requestFocus();
        }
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
        scenesBox.setVisibility(View.GONE);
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
        @Override public void light(HomeAssistant.Entity e) { lightCard().open(e); }
    };

    private ClimateCard climate;

    /** La tuile (ou la grande tuile du chauffage) d'un appareil, pour y revenir après une carte. */
    private final HouseCard.Finder tileFinder = new HouseCard.Finder() {
        @Override public View find(String id) {
            if (id == null) return null;
            for (HaTile t : tiles) if (id.equals(t.entityId())) return t;
            for (ClimateTile t : climateTiles) if (id.equals(t.entityId())) return t;
            return null;
        }
    };
    private LightCard lightCard;

    /** Carte d'une lumière, posée sur la page comme celle du chauffage. */
    private LightCard lightCard() {
        if (lightCard == null) lightCard = new LightCard(a, page, new LightCard.Actions() {
            @Override public void level(final HomeAssistant.Entity e, final int pct) {
                send(new Call() { @Override public void run(String url, String token) throws Exception { HomeAssistant.setLevel(url, token, e, pct); } }, 900);
            }
            @Override public void kelvin(final HomeAssistant.Entity e, final int k) {
                send(new Call() { @Override public void run(String url, String token) throws Exception { HomeAssistant.post(url, token, HomeAssistant.kelvinRequest(e, k)); } }, 900);
            }
            @Override public void color(final HomeAssistant.Entity e, final int rgb) {
                send(new Call() { @Override public void run(String url, String token) throws Exception { HomeAssistant.post(url, token, HomeAssistant.colorRequest(e, rgb)); } }, 900);
            }
            @Override public void toggle(HomeAssistant.Entity e) { actions.toggle(e); }
        }, body, tabs, scenesBox, header);
        lightCard.setFinder(tileFinder);
        return lightCard;
    }

    /** Carte du chauffage, posée sur la page (la page Maison reste ouverte derrière). */
    private ClimateCard climateCard() {
        if (climate == null) climate = new ClimateCard(a, page, new ClimateCard.Actions() {
            @Override public void temperature(final HomeAssistant.Entity e, final double t) {
                send(new Call() { @Override public void run(String url, String token) throws Exception { HomeAssistant.setTemperature(url, token, e, t); } }, 900);
            }
            @Override public void toggle(HomeAssistant.Entity e) { actions.toggle(e); }
            @Override public void preset(final HomeAssistant.Entity e, final String p) {
                send(new Call() { @Override public void run(String url, String token) throws Exception { HomeAssistant.setPreset(url, token, e, p); } }, 900);
            }
        }, body, tabs, scenesBox, header);
        climate.setFinder(tileFinder);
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
