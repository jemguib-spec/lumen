// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * « Soirée film » : un appui, et la pièce s'assombrit, ses volets se ferment, l'appli de films
 * s'ouvre. Au retour sur l'accueil, la lumière revient comme avant (Cinema). La scène « film »
 * choisie depuis le téléphone, s'il y en a une, passe avant le réglage des lumières.
 */
final class MovieNight {
    private MovieNight() { }

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    /** Le temps de lire le message et de voir l'icône répondre. */
    private static final long OPEN_AFTER_MS = 600;

    /** Applis de films installées, dans l'ordre où Lumen les propose. */
    static List<AppRepo.App> apps(MainActivity a) {
        List<AppRepo.App> out = new ArrayList<>();
        for (String[] r : a.prefs.recents()) { AppRepo.App x = a.repo.get(r[0]); if (x != null && a.prefs.haCinemaApps().contains(x.pkg) && !out.contains(x)) out.add(x); }
        for (String pkg : a.prefs.haCinemaApps()) { AppRepo.App x = a.repo.findByPackage(pkg); if (x != null && !out.contains(x)) out.add(x); }
        return out;
    }

    /** L'appli choisie, sinon celle du film ou de l'épisode en cours, sinon la dernière ouverte. */
    static AppRepo.App app(MainActivity a) {
        AppRepo.App chosen = a.repo.findByPackage(a.prefs.filmApp());
        if (chosen != null) return chosen;
        for (WatchNext.Entry e : a.shelf.all()) if (a.prefs.haCinemaApps().contains(e.pkg)) { AppRepo.App x = a.repo.findByPackage(e.pkg); if (x != null) return x; }
        List<AppRepo.App> l = apps(a);
        return l.isEmpty() ? null : l.get(0);
    }

    /** Y a-t-il quelque chose à préparer dans la pièce (ou une scène) ? */
    static boolean possible(MainActivity a, List<HomeAssistant.Entity> all) {
        return !a.prefs.haFilmScene().isEmpty() || !FilmPlan.room(all, a.prefs.filmRoom()).isEmpty();
    }

    static void start(final MainActivity a) {
        final AppRepo.App app = app(a);
        final String url = a.prefs.haUrl(), token = a.prefs.haToken(), scene = a.prefs.haFilmScene(), chosen = a.prefs.filmRoom();
        final boolean covers = a.prefs.filmCovers(), pause = !a.prefs.haPauseScene().isEmpty();
        a.showNotice(app == null ? L.t("Soirée film · la pièce se prépare") : L.t("Soirée film · la pièce se prépare, puis ") + app.label, 3000);
        if (a.cinema == null) a.cinema = new Cinema(a, a.prefs);
        IO.execute(new Runnable() {
            @Override public void run() {
                boolean ok = true;
                try {
                    List<HomeAssistant.Entity> all = HaStates.load(url, token);
                    final String room = FilmPlan.room(all, chosen);
                    final List<String[]> back = FilmPlan.undim(all, room);
                    // la lumière d'avant est retenue avant d'y toucher ; une scène « pause » la remplace
                    if (!pause && !back.isEmpty()) a.cinema.undo(new Runnable() { @Override public void run() { post(url, token, back); } });
                    if (!scene.isEmpty()) a.cinema.run(scene);
                    else ok = post(url, token, FilmPlan.dim(all, room));
                    if (covers) ok &= post(url, token, FilmPlan.close(all, room));
                } catch (Exception e) {
                    CrashLog.note(a, "Soirée film : " + e);
                    ok = false;
                }
                if (!ok) a.h.post(new Runnable() { @Override public void run() { a.showNotice(L.t("Home Assistant ne répond pas : lumières et volets inchangés"), 4000); } });
            }
        });
        if (app == null) return;
        a.h.postDelayed(new Runnable() {
            @Override public void run() {
                if (!a.resumedNow) return;
                a.cinema.begin(app.pkg);
                a.launchAnimated(app, null);
            }
        }, OPEN_AFTER_MS);
    }

    /** Envoie chaque demande ; une seule qui échoue n'arrête pas les autres. */
    private static boolean post(String url, String token, List<String[]> reqs) {
        boolean ok = true;
        for (String[] r : reqs) try { HomeAssistant.post(url, token, r); } catch (Exception e) { ok = false; }
        return ok;
    }
}
