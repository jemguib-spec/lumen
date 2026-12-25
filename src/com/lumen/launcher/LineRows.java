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
 * Le contenu des rangées de « La ligne » : favoris, programmes en cours, titres du moment, maison.
 * Une rangée sans rien à montrer n'existe pas (▼ passe à la suivante).
 */
final class LineRows {
    private static final int MAX_RESUME = 12, MAX_TITLES = 12, MAX_HOUSE = 16;
    /** Dernier mot des rangées qui ouvrent un écran complet. */
    private static final String MORE = "+";

    private final MainActivity a;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    LineRows(MainActivity a) { this.a = a; }

    // ------------------------------------------------------------------ applis

    void apps(List<String> favorites, String focusKey) {
        List<LineHome.Word> out = new ArrayList<>();
        for (String k : favorites) {
            final AppRepo.App app = a.repo.get(k);
            LineHome.Word w = new LineHome.Word(k, app.label) {
                @Override void open() { a.launchAnimated(app, tile); }
                @Override boolean menu() { a.openAppMenu(tile, true); return true; }
                @Override void dwell(MainActivity m) { m.immersive.focusApp(app); }
            };
            w.tag = app;
            w.context = nowPlaying(app);
            out.add(w);
        }
        LineHome.Word all = new LineHome.Word(MORE, L.t("Toutes les applis")) {
            @Override void open() { Sounds.get(a).tock(); a.openApps(); }
        };
        // accueil presque vide (premier lancement) : dire comment le remplir, le geste ne se devine pas
        if (favorites.size() <= 3 && !a.prefs.isKidProfile()) all.context = L.t("Pour ajouter une appli ici : appui long sur OK, puis Ajouter aux favoris");
        out.add(all);
        a.line.setRow(LineHome.APPS, out, focusKey);
    }

    /** « Dark · Épisode 3 · 24 min restantes » si l'appli publie un programme en cours. */
    private String nowPlaying(AppRepo.App app) {
        WatchNext.Entry e = a.prefs.topShelf() ? a.shelf.first(app.pkg) : null;
        return e == null ? "" : join(e.title, e.subtitle, e.remaining);
    }

    static String join(String... parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) if (p != null && !p.isEmpty()) b.append(b.length() > 0 ? " · " : "").append(p);
        return b.toString();
    }

    // ------------------------------------------------------------------ reprendre

    void resume() {
        List<LineHome.Word> out = new ArrayList<>();
        if (a.prefs.topShelf()) for (final WatchNext.Entry e : a.shelf.all()) {
            final AppRepo.App app = a.repo.findByPackage(e.pkg);
            if (app == null || out.size() >= MAX_RESUME || !a.prefs.appAllowed(app.key)) continue;
            LineHome.Word w = new LineHome.Word(e.pkg + "/" + e.title + "/" + e.subtitle, e.title) {
                @Override void open() { Sounds.get(a).tock(); a.shelf.play(app, e); }
                @Override void dwell(MainActivity m) { m.immersive.focusEntry(e); }
            };
            w.context = join(e.subtitle, e.remaining, app.label);
            w.level = e.progress;
            out.add(w);
        }
        a.line.setRow(LineHome.RESUME, out, null);
        a.buildRow(null); // les applis disent ce qu'elles ont en cours
    }

    // ------------------------------------------------------------------ à l'affiche

    /** Les titres du moment, sur les applis de la TV (partout si aucune n'est connue). */
    void screen() {
        final String key = a.prefs.tmdbKey();
        if (key.isEmpty()) { a.line.setRow(LineHome.SCREEN, new ArrayList<LineHome.Word>(), null); return; }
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
        List<LineHome.Word> out = new ArrayList<>();
        for (final Tmdb.Title t : titles) {
            LineHome.Word w = new LineHome.Word(t.type + t.id, t.name) {
                @Override void open() { Sounds.get(a).tock(); RecoPanel.openTitle(a, t); }
                @Override void dwell(MainActivity m) { m.immersive.focusTitle(t); }
            };
            w.context = RecoPanel.meta(t);
            out.add(w);
        }
        if (!out.isEmpty()) out.add(new LineHome.Word(MORE, L.t("Tout voir")) {
            @Override void open() { Sounds.get(a).tock(); RecoPanel.open(a); }
        });
        a.line.setRow(LineHome.SCREEN, out, null);
    }

    // ------------------------------------------------------------------ maison

    /** Scènes choisies, puis appareils de la page Maison ; all : dernier état connu (null : pas encore lu). */
    void house(List<HomeAssistant.Entity> all) {
        List<LineHome.Word> out = new ArrayList<>();
        if (a.prefs.haConfigured() && !a.prefs.isKidProfile()) {
            String last = a.prefs.haLastScene();
            for (final String[] sc : a.prefs.haHome()) {
                LineHome.Word w = new LineHome.Word(sc[0], sc[1]) {
                    @Override void open() {
                        Sounds.get(a).tock();
                        a.runScene(sc[0]);
                        Ripple.play(a, tile);
                    }
                };
                w.context = sc[0].equals(last) ? L.t("Scène en cours") : L.t("Scène");
                out.add(w);
            }
            List<HomeAssistant.Entity> list = all == null ? Collections.<HomeAssistant.Entity>emptyList()
                    : HomeAssistant.shown(all, a.prefs.haPinned(), MAX_HOUSE);
            for (final HomeAssistant.Entity e : list) {
                if (HomeAssistant.service(e) == null || "climate".equals(e.domain)) continue; // capteurs et chauffage : sur la page
                LineHome.Word w = new LineHome.Word(e.id, e.name) {
                    @Override void open() { Sounds.get(a).tock(); a.toggleHouse(e, this); }
                    @Override boolean menu() { HomePanel.open(a); return true; }
                };
                w.context = join(HomeAssistant.label(e), e.area);
                w.level = level(e);
                out.add(w);
            }
            out.add(new LineHome.Word(MORE, L.t("Toute la maison")) {
                @Override void open() { Sounds.get(a).tock(); HomePanel.open(a); }
            });
        }
        a.line.setRow(LineHome.HOUSE, out, null);
    }

    /** Ce que la ligne montre d'un appareil : son intensité, tout ou rien, ou son nom (scène, bouton). */
    static float level(HomeAssistant.Entity e) {
        switch (e.domain) {
            case "scene": case "script": case "button": case "media_player": return -1;
            default: return !e.on() ? 0f : e.level > 0 ? e.level / 100f : 1f;
        }
    }
}
