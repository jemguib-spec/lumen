// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Le contenu des rangées de l'accueil : favoris, programmes en cours, titres du moment, maison.
 * Une rangée sans rien à montrer n'existe pas (▼ passe à la suivante).
 */
final class HomeContent {
    private static final int MAX_RESUME = 12, MAX_TITLES = 12, MAX_HOUSE = 16;
    /** Image de Reprendre et affiche, en pixels de conception. */
    static final int RESUME_W = 404, RESUME_H = 227, POSTER_W = 226, POSTER_H = 339;
    /** Dernière icône des rangées qui ouvrent un écran complet. */
    private static final String MORE = "+";

    private final MainActivity a;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    HomeContent(MainActivity a) { this.a = a; }

    // ------------------------------------------------------------------ applis

    void apps(List<String> favorites, String focusKey) {
        List<HomeRows.Word> out = new ArrayList<>();
        for (String k : favorites) {
            final AppRepo.App app = a.repo.get(k);
            HomeRows.Word w = new HomeRows.Word(k, app.label) {
                @Override IconTile make(MainActivity m) { return new IconTile.App(m, app, true); }
                @Override void open() { a.launchAnimated(app, tile); }
                @Override boolean menu() { a.openAppMenu(tile, true); return true; }
                @Override void dwell(MainActivity m) { m.immersive.focusApp(app); }
            };
            w.tag = app;
            w.playing = a.prefs.topShelf() ? a.shelf.first(app.pkg) : null;
            // « Dark · Épisode 3 · 24 min restantes » : écrit sur l'icône ouverte, lu par le lecteur d'écran
            w.context = w.playing == null ? "" : join(w.playing.title, w.playing.subtitle, w.playing.remaining);
            out.add(w);
        }
        HomeRows.Word all = new HomeRows.Word(MORE, L.t("Toutes les applis")) {
            @Override IconTile make(MainActivity m) { return new IconTile.Label(m, title, Glyph.GRID, m.u(IconTile.W), m.u(IconTile.H), true); }
            @Override void open() { Sounds.get(a).tock(); a.openApps(); }
        };
        // accueil presque vide (premier lancement) : dire comment le remplir, le geste ne se devine pas
        if (favorites.size() <= 3 && !a.prefs.isKidProfile()) all.context = L.t("Pour ajouter une appli ici : appui long sur OK, puis Ajouter aux favoris");
        out.add(all);
        a.rows.setRow(HomeRows.APPS, out, focusKey);
    }

    static String join(String... parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) if (p != null && !p.isEmpty()) b.append(b.length() > 0 ? " · " : "").append(p);
        return b.toString();
    }

    // ------------------------------------------------------------------ reprendre

    void resume() {
        List<HomeRows.Word> out = new ArrayList<>();
        if (a.prefs.topShelf()) for (final WatchNext.Entry e : a.shelf.all()) {
            final AppRepo.App app = a.repo.findByPackage(e.pkg);
            if (app == null || out.size() >= MAX_RESUME || !a.prefs.appAllowed(app.key)) continue;
            HomeRows.Word w = new HomeRows.Word(e.pkg + "/" + e.title + "/" + e.subtitle, e.title) {
                @Override IconTile make(MainActivity m) {
                    IconTile.Picture t = new IconTile.Picture(m, title, m.u(RESUME_W), m.u(RESUME_H), new IconTile.Picture.Loader() {
                        @Override public android.graphics.Bitmap load() { return a.immersive.still(e); }
                    });
                    t.caption(title, context);
                    return t;
                }
                @Override void open() { Sounds.get(a).tock(); a.shelf.play(app, e); }
                @Override void dwell(MainActivity m) { m.immersive.focusEntry(e); }
            };
            w.context = join(e.subtitle, e.remaining, app.label);
            w.level = e.progress;
            out.add(w);
        }
        a.rows.setRow(HomeRows.RESUME, out, null);
        a.buildRow(null); // les applis disent ce qu'elles ont en cours
    }

    // ------------------------------------------------------------------ à l'affiche

    /** Les titres du moment, sur les applis de la TV (partout si aucune n'est connue). */
    void screen() {
        final String key = a.prefs.tmdbKey();
        if (key.isEmpty()) { a.rows.setRow(HomeRows.SCREEN, new ArrayList<HomeRows.Word>(), null); return; }
        final List<String[]> mine = TmdbPolicy.installed(RecoPanel.visiblePackages(a));
        final Set<String> away = new HashSet<>(a.prefs.recoSet("seen"));
        away.addAll(a.prefs.recoSet("nope"));
        final String mood = a.prefs.isKidProfile() ? "enfants" : "";
        io.execute(new Runnable() {
            @Override public void run() {
                final List<Tmdb.Title> got = new ArrayList<>();
                try {
                    List<Tmdb.Title> l = mine.isEmpty() ? Tmdb.discover(key, "", Tmdb.POPULAR, null, mood)
                            : Tmdb.discoverMine(key, "", Tmdb.POPULAR, mine, mood);
                    for (Tmdb.Title t : l) if (got.size() < MAX_TITLES && !away.contains(t.type + ":" + t.id)) got.add(t);
                } catch (Exception e) { return; } // pas de réseau : la rangée garde ce qu'elle montrait
                a.h.post(new Runnable() { @Override public void run() { if (!a.isFinishing()) showTitles(got); } });
            }
        });
    }

    private void showTitles(List<Tmdb.Title> titles) {
        List<HomeRows.Word> out = new ArrayList<>();
        for (final Tmdb.Title t : titles) {
            HomeRows.Word w = new HomeRows.Word(t.type + t.id, t.name) {
                @Override IconTile make(MainActivity m) {
                    return new IconTile.Picture(m, title, m.u(POSTER_W), m.u(POSTER_H), new IconTile.Picture.Loader() {
                        @Override public android.graphics.Bitmap load() { return Tmdb.poster(t.poster, Immersive.SMALL ? 185 : 342); }
                    });
                }
                @Override void open() { Sounds.get(a).tock(); RecoPanel.openTitle(a, t); }
                @Override void dwell(MainActivity m) { m.immersive.focusTitle(t); }
            };
            w.context = RecoPanel.meta(t);
            out.add(w);
        }
        if (!out.isEmpty()) out.add(new HomeRows.Word(MORE, L.t("Tout voir")) {
            @Override IconTile make(MainActivity m) { return new IconTile.Label(m, title, Glyph.GRID, m.u(POSTER_W), m.u(POSTER_H), false); }
            @Override void open() { Sounds.get(a).tock(); RecoPanel.open(a); }
        });
        a.rows.setRow(HomeRows.SCREEN, out, null);
    }

    // ------------------------------------------------------------------ maison

    /** Scènes choisies, puis appareils de la page Maison ; all : dernier état connu (null : pas encore lu). */
    void house(List<HomeAssistant.Entity> all) {
        List<HomeRows.Word> out = new ArrayList<>();
        if (a.prefs.haConfigured() && !a.prefs.isKidProfile()) {
            if (MovieNight.possible(a, all)) {
                HomeRows.Word w = new HomeRows.Word("film", L.t("Soirée film")) {
                    @Override IconTile make(MainActivity m) { return new IconTile.House(m, this); }
                    @Override void open() { Sounds.get(a).tock(); Ripple.play(a, tile); MovieNight.start(a); }
                };
                AppRepo.App app = MovieNight.app(a);
                w.state = app == null ? L.t("Lumières et volets") : app.label;
                w.context = a.prefs.filmCovers() ? L.t("Baisse la lumière, ferme les volets et ouvre ") + w.state : L.t("Baisse la lumière et ouvre ") + w.state;
                if (app == null) w.context = w.state;
                out.add(w);
            }
            String last = a.prefs.haLastScene();
            for (final String[] sc : a.prefs.haHome()) {
                HomeRows.Word w = new HomeRows.Word(sc[0], sc[1]) {
                    @Override IconTile make(MainActivity m) { return new IconTile.House(m, this); }
                    @Override void open() {
                        Sounds.get(a).tock();
                        a.runScene(sc[0]);
                        Ripple.play(a, tile);
                    }
                };
                w.context = w.state = sc[0].equals(last) ? L.t("Scène en cours") : L.t("Scène");
                out.add(w);
            }
            List<HomeAssistant.Entity> list = all == null ? Collections.<HomeAssistant.Entity>emptyList()
                    : HomeAssistant.shown(all, a.prefs.haPinned(), MAX_HOUSE);
            for (final HomeAssistant.Entity e : list) {
                if (HomeAssistant.service(e) == null || "climate".equals(e.domain)) continue; // capteurs et chauffage : sur la page
                HomeRows.Word w = new HomeRows.Word(e.id, e.name) {
                    @Override IconTile make(MainActivity m) { return new IconTile.House(m, this); }
                    @Override void open() { Sounds.get(a).tock(); a.toggleHouse(e, this); }
                    @Override boolean menu() { HomePanel.open(a); return true; }
                };
                w.state = HomeAssistant.label(e);
                w.context = join(w.state, e.area);
                if ((e.color >>> 24) != 0) w.color = e.color;
                w.level = level(e);
                out.add(w);
            }
            out.add(new HomeRows.Word(MORE, L.t("Toute la maison")) {
                @Override IconTile make(MainActivity m) { return new IconTile.Label(m, title, Glyph.HOME, m.u(IconTile.W), m.u(IconTile.H), false); }
                @Override void open() { Sounds.get(a).tock(); HomePanel.open(a); }
            });
        }
        a.rows.setRow(HomeRows.HOUSE, out, null);
    }

    /** Ce que la barre montre d'un appareil : son intensité, tout ou rien, ou son nom (scène, bouton). */
    static float level(HomeAssistant.Entity e) {
        switch (e.domain) {
            case "scene": case "script": case "button": case "media_player": return -1;
            default: return !e.on() ? 0f : e.level > 0 ? e.level / 100f : 1f;
        }
    }
}
