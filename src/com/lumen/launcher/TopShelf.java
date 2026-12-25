// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Intent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * « Reprendre » : les films et épisodes en cours publiés par les applis (chacune décide si elle le
 * fait). Relus au retour sur l'accueil ; affichés par la rangée Reprendre de l'accueil, par le fond
 * de l'appli choisie et par la recherche. Rien n'est enregistré.
 */
final class TopShelf {
    private final MainActivity a;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private volatile Map<String, List<WatchNext.Entry>> data = new HashMap<>();

    TopShelf(MainActivity a) { this.a = a; }

    /** Relit les « en cours » (au retour sur l'accueil : on vient peut-être de regarder un épisode). */
    void reload() {
        if (!a.prefs.topShelf() || !WatchNext.granted(a)) { data = new HashMap<>(); a.lineRows.resume(); return; }
        io.execute(new Runnable() {
            @Override public void run() {
                data = WatchNext.load(a);
                a.h.post(new Runnable() { @Override public void run() { a.lineRows.resume(); a.refreshGreeting(); } });
            }
        });
    }

    /** Tous les programmes en cours, du plus récent au plus ancien. */
    List<WatchNext.Entry> all() {
        List<WatchNext.Entry> out = new ArrayList<>();
        for (List<WatchNext.Entry> l : data.values()) out.addAll(l);
        Collections.sort(out, new Comparator<WatchNext.Entry>() {
            @Override public int compare(WatchNext.Entry x, WatchNext.Entry y) { return Long.compare(y.engaged, x.engaged); }
        });
        return out;
    }

    /** Le programme en cours le plus récent de cette appli, ou null. */
    WatchNext.Entry first(String pkg) {
        List<WatchNext.Entry> l = data.get(pkg);
        return l == null || l.isEmpty() ? null : l.get(0);
    }

    /** Programmes en cours dont le titre (ou l'épisode) correspond à la recherche. */
    List<WatchNext.Entry> search(String q, int max) {
        List<WatchNext.Entry> out = new ArrayList<>();
        for (List<WatchNext.Entry> l : data.values())
            for (WatchNext.Entry e : l) {
                if (out.size() >= max) return out;
                if (AppCategory.matches(e.title, q) || (e.subtitle != null && AppCategory.matches(e.subtitle, q))) out.add(e);
            }
        return out;
    }

    /** Le programme en cours regardé le plus récemment, toutes applis confondues (ou null). */
    WatchNext.Entry latest() {
        WatchNext.Entry best = null;
        for (List<WatchNext.Entry> l : data.values())
            for (WatchNext.Entry e : l) if (best == null || e.engaged > best.engaged) best = e;
        return best;
    }

    /** Le programme en cours le plus récent d'une appli qui a une image (pour le fond immersif), ou null. */
    WatchNext.Entry firstWithArt(String pkg) {
        List<WatchNext.Entry> l = data.get(pkg);
        if (l == null) return null;
        for (WatchNext.Entry e : l) if (e.poster != null && !e.poster.isEmpty()) return e;
        return null;
    }

    /** Reprend la lecture dans son appli ; à défaut, ouvre l'appli. */
    void play(final AppRepo.App app, final WatchNext.Entry e) {
        a.whenUnlocked(app, new Runnable() {
            @Override public void run() {
                a.prefs.addRecent(app.key);
                Intent i = WatchNext.intentFor(e);
                try {
                    if (i == null) throw new IllegalStateException();
                    a.startActivity(i);
                } catch (Exception ex) {
                    a.launch(app);
                }
            }
        });
    }
}
