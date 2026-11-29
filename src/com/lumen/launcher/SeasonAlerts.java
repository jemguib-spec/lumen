// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * « Nouvelle saison de … » : pour les séries que tu as aimées (J'aime, oui de Ciné-Match, déjà vue et
 * adorée), Lumen regarde deux fois par jour au plus si une saison vient d'arriver, et le dit avec
 * l'appli qui la propose. Le nombre de saisons connu est gardé sur la TV.
 */
final class SeasonAlerts {
    private SeasonAlerts() { }

    private static final long EVERY = 12 * 3600_000L;
    private static volatile boolean busy;

    static void maybeCheck(final MainActivity a) {
        final String key = a.prefs.tmdbKey();
        long now = System.currentTimeMillis();
        if (key.isEmpty() || busy || now - a.prefs.recoSeasonsChecked() < EVERY) return;
        final List<String> series = new ArrayList<>();
        for (String id : a.prefs.recoSet("likes")) if (id.startsWith("tv:")) series.add(id.substring(3));
        if (series.isEmpty()) return;
        busy = true;
        a.prefs.setRecoSeasonsChecked(now);
        final Map<String, Integer> known = SeasonPolicy.parse(a.prefs.recoSeasons());
        final Set<String> have = RecoPanel.visiblePackages(a);
        new Thread(new Runnable() {
            @Override public void run() {
                final List<String[]> news = new ArrayList<>(); // { série, saison, appli }
                try {
                    int n = 0;
                    for (int i = series.size() - 1; i >= 0 && n < 25; i--, n++) { // les plus récemment aimées d'abord
                        String id = series.get(i);
                        try {
                            String[] s = Tmdb.seasonInfo(key, id);
                            if (s == null) continue;
                            int seasons = Integer.parseInt(s[1]), last = Integer.parseInt(s[3]);
                            long days = -1;
                            try {
                                java.util.Date d = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(s[2]);
                                days = (System.currentTimeMillis() - d.getTime()) / 86_400_000L;
                            } catch (Exception ignored) { }
                            if (SeasonPolicy.isNew(known.get(id), seasons, last, days)) {
                                Tmdb.Title t = new Tmdb.Title();
                                t.type = "tv";
                                t.id = id;
                                String where = "";
                                try { for (String[] p : Tmdb.providersOf(key, t)) if (have.contains(p[0])) { where = p[2]; break; } } catch (Exception ignored) { }
                                news.add(new String[]{s[0], String.valueOf(seasons), where, id});
                            }
                            if (seasons > 0) known.put(id, seasons);
                        } catch (Exception ignored) { }
                    }
                } finally {
                    busy = false;
                }
                a.h.post(new Runnable() {
                    @Override public void run() {
                        a.prefs.setRecoSeasons(SeasonPolicy.serialize(known));
                        for (String[] x : news) {
                            String msg = L.t("Nouvelle saison de ") + x[0] + " (" + L.t("saison ") + x[1] + ")" + (x[2].isEmpty() ? "" : L.t(" sur ") + x[2]);
                            a.feed(Feed.SEASON, L.t("Nouvelle saison de ") + x[0], L.t("saison ") + x[1] + (x[2].isEmpty() ? "" : L.t(" sur ") + x[2]), "reco:tv:" + x[3]);
                            if (a.resumedNow) a.showNotice(msg, 7000);
                            else RemoteService.showBanner(msg, L.t("Séries que tu aimes"), 0xFFFFC77A, 8000);
                        }
                    }
                });
            }
        }, "lumen-seasons").start();
    }
}
