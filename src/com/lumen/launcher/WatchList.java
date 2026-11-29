// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * « Ma liste » : toutes les 6 heures au plus (et juste après un ajout), Lumen regarde sur quelles
 * applis de la TV chaque titre est disponible en France. Quand un titre arrive sur une appli où il
 * n'était pas, Lumen le dit : sur l'accueil, ou par un bandeau par-dessus l'appli à l'écran.
 * Seuls les numéros TMDB des titres de la liste sont demandés, rien d'autre.
 */
final class WatchList {
    private WatchList() { }

    private static final long EVERY = 6 * 3600_000L;
    /** Applis vérifiées, sans aucune dispo : « · » (pour distinguer de « jamais vérifié »). */
    private static final String NONE = "·";
    private static volatile boolean busy;

    static void checkSoon(final MainActivity a) { check(a, true); }

    /** Au retour sur l'accueil : seulement si la dernière vérification date de plus de 6 heures. */
    static void maybeCheck(MainActivity a) { check(a, false); }

    private static void check(final MainActivity a, boolean force) {
        final String key = a.prefs.tmdbKey();
        if (key.isEmpty() || busy || a.prefs.isKidProfile()) return;
        long now = System.currentTimeMillis();
        if (!force && now - a.prefs.recoListChecked() < EVERY) return;
        final List<RecoLists.Item> items = a.prefs.recoList();
        if (items.isEmpty()) return;
        busy = true;
        a.prefs.setRecoListChecked(now);
        final Set<String> have = installedPackages(a);
        new Thread(new Runnable() {
            @Override public void run() {
                final List<String[]> news = new ArrayList<>(); // { titre, appli }
                try {
                    for (RecoLists.Item it : items.subList(0, Math.min(items.size(), 30))) {
                        Tmdb.Title t = new Tmdb.Title();
                        t.type = it.type();
                        t.id = it.tmdbId();
                        List<String> on = new ArrayList<>();
                        String label = "";
                        try {
                            for (String[] p : Tmdb.providersOf(key, t)) if (have.contains(p[0])) { on.add(p[0]); if (label.isEmpty()) label = p[2]; }
                        } catch (Exception e) { continue; }
                        boolean first = it.on.isEmpty();
                        List<String> arrived = RecoLists.arrived(it.on, on);
                        if (!first && !arrived.isEmpty()) {
                            String name = label;
                            for (String[] p : TmdbPolicy.installed(have)) if (p[0].equals(arrived.get(0))) name = p[2];
                            news.add(new String[]{it.name, name, it.id});
                        }
                        it.on = on.isEmpty() ? NONE : android.text.TextUtils.join(",", on);
                    }
                } finally {
                    busy = false;
                }
                a.h.post(new Runnable() {
                    @Override public void run() {
                        // la liste a pu changer entre-temps : on ne met à jour que les titres encore présents
                        List<RecoLists.Item> cur = a.prefs.recoList();
                        for (RecoLists.Item c : cur) for (RecoLists.Item it : items) if (c.id.equals(it.id)) c.on = it.on;
                        a.prefs.setRecoList(cur);
                        for (String[] n : news) {
                            String title = n[0] + L.t(" est arrivé sur ") + n[1];
                            a.feed(Feed.LIST, title, L.t("Ma liste"), "reco:" + n[2]);
                            if (a.resumedNow) a.showNotice(title + L.t(" · Ma liste"), 6000);
                            else RemoteService.showBanner(title, L.t("Ma liste"), 0xFFFFC77A, 8000);
                        }
                    }
                });
            }
        }, "lumen-watchlist").start();
    }

    private static Set<String> installedPackages(MainActivity a) {
        Set<String> out = new java.util.HashSet<>();
        for (AppRepo.App x : a.repo.all()) if (!x.isInput() && a.prefs.appAllowed(x.key)) out.add(x.pkg);
        return out;
    }
}
