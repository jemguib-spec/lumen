// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.Bitmap;
import android.graphics.Outline;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Ce que tu regardes vraiment apprend à Lumen tes goûts (tout reste sur la TV) :
 * - un titre lancé depuis Lumen (À l'affiche, Ciné-Match) : au retour, selon le temps passé, la
 *   question « Alors, Dune ? » (Adoré, Bof, Pas aimé) ; sans réponse, un long visionnage compte
 *   comme un « oui » discret ;
 * - un titre lu dans une appli de streaming (MediaWatch) : reconnu sur TMDB, rangé dans « déjà vu » ;
 * - les séries adorées : « Nouvelle saison de … » quand elle arrive.
 */
final class WatchFeedback {
    private WatchFeedback() { }

    /** Un titre est lancé dans son appli depuis Lumen. */
    static void started(MainActivity a, Tmdb.Title t) {
        if (t == null || t.id == null || t.id.isEmpty()) return;
        String name = t.name == null ? "" : t.name.replaceAll("[\\t\\n]", " ");
        a.prefs.setRecoPending(t.type + ":" + t.id + "\t" + name + "\t" + (t.poster == null ? "" : t.poster) + "\t" + System.currentTimeMillis());
    }

    /** Retour sur Lumen (onResume). */
    static void onResume(final MainActivity a) {
        final String key = a.prefs.tmdbKey();
        if (key.isEmpty()) return;
        String pendingId = "";
        String raw = a.prefs.recoPending();
        if (!raw.isEmpty()) {
            a.prefs.setRecoPending("");
            String[] p = raw.split("\t", -1);
            if (p.length >= 4) {
                pendingId = p[0];
                long min = -1;
                try { min = (System.currentTimeMillis() - Long.parseLong(p[3])) / 60_000L; } catch (NumberFormatException ignored) { }
                final Tmdb.Title t = title(p[0], p[1], p[2]);
                boolean series = t != null && "tv".equals(t.type);
                if (t != null && min >= (series ? 15 : 25) && min <= 8 * 60) {
                    // regardé un bon moment : on demande (un instant après le retour, pour ne pas surprendre)
                    a.h.postDelayed(new Runnable() {
                        @Override public void run() {
                            if (a.resumedNow && a.overlay == null) ask(a, t);
                            else learn(a, t, TasteModel.LIKE * 0.6, true); // pas le moment de demander : un « oui » discret
                        }
                    }, 1200);
                } else if (t != null && min >= 5 && min < (series ? 15 : 25)) {
                    learn(a, t, TasteModel.TRAILER, false); // un peu regardé : un petit signe d'intérêt
                }
            }
        }
        processWatched(a, key, pendingId);
        SeasonAlerts.maybeCheck(a);
    }

    private static Tmdb.Title title(String id, String name, String poster) {
        String[] s = id.split(":");
        if (s.length != 2 || !s[0].matches("movie|tv") || !s[1].matches("[0-9]{1,10}")) return null;
        Tmdb.Title t = new Tmdb.Title();
        t.type = s[0];
        t.id = s[1];
        t.name = name;
        t.poster = poster;
        t.year = "";
        t.overview = "";
        t.backdrop = "";
        return t;
    }

    /** « Alors, Dune ? » ♥ Adoré · Bof · Pas aimé. Retour : sans réponse (un long visionnage compte un peu). */
    private static void ask(final MainActivity a, final Tmdb.Title t) {
        final boolean[] answered = {false};
        FrameLayout o = a.openOverlay(new Runnable() {
            @Override public void run() { if (!answered[0]) learn(a, t, TasteModel.LIKE * 0.6, true); }
        });
        LinearLayout card = a.glassCard(Radius.CARD);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(a.u(40), a.u(40), a.u(48), a.u(40));
        final ImageView poster = new ImageView(a);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setBackgroundColor(0x22FFFFFF);
        final float r = a.u(Radius.POSTER);
        poster.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline ol) { ol.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); }
        });
        poster.setClipToOutline(true);
        card.addView(poster, new LinearLayout.LayoutParams(a.u(170), a.u(255)));
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView q = a.text(36, "sans-serif-light", Palette.TEXT);
        q.setText(L.t("Alors, ") + t.name + " ?");
        q.setMaxLines(2);
        q.setMaxWidth(a.u(640));
        col.addView(q);
        TextView s = a.text(20, "sans-serif", Palette.TEXT_2);
        s.setText(L.t("Ta réponse aide Lumen à mieux te conseiller (elle reste sur la TV)."));
        s.setMaxWidth(a.u(640));
        s.setPadding(0, a.u(8), 0, a.u(24));
        col.addView(s);
        // ◀ ▶ puis OK : la tuile sélectionnée prend sa couleur ; la réponse s'allume avant de se fermer
        final ChoiceTiles tiles = new ChoiceTiles(a, new ChoiceTiles.Item[]{
                new ChoiceTiles.Item(Glyph.CROSS, L.t("Pas aimé"), "", ChoiceTiles.NO),
                new ChoiceTiles.Item(Glyph.MINUS, L.t("Bof"), "", ChoiceTiles.MEH),
                new ChoiceTiles.Item(Glyph.HEART, L.t("Adoré"), "", ChoiceTiles.YES)}, true, new ChoiceTiles.Pick() {
            @Override public void picked(int i) {
                answered[0] = true;
                int v = i - 1; // -1 pas aimé, 0 bof, 1 adoré
                learn(a, t, v > 0 ? TasteModel.LOVED : v < 0 ? TasteModel.DISLIKED : 0, true);
                if (v < 0) addTo(a, "nope", t.type + ":" + t.id);
                a.showNotice(v > 0 ? L.t("Noté ♥ : Lumen te proposera des titres dans cet esprit") : L.t("Noté, merci"), 3000);
                a.closeOverlay(true);
            }
        });
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.leftMargin = -a.u(8); // la première tuile s'aligne sur le texte
        col.addView(tiles.row, tl);
        View first = tiles.tile(1); // sélection au milieu : aucune réponse suggérée
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.leftMargin = a.u(36);
        card.addView(col, cl);
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        fl.bottomMargin = a.u(96);
        o.addView(card, fl);
        card.setTranslationY(a.u(60));
        card.animate().translationY(0).setDuration(380).setInterpolator(new DecelerateInterpolator(2.2f)).start();
        if (first != null) first.requestFocus();
        new Thread(new Runnable() {
            @Override public void run() {
                final Bitmap b = Tmdb.poster(t.poster, 185);
                if (b != null) a.h.post(new Runnable() { @Override public void run() { poster.setImageBitmap(b); } });
            }
        }, "lumen-after").start();
    }

    /** Apprend (traits complets) ; seen : rangé dans « déjà vu » (plus jamais reproposé). */
    private static void learn(final MainActivity a, final Tmdb.Title t, final double amount, final boolean seen) {
        final String key = a.prefs.tmdbKey();
        final String id = t.type + ":" + t.id;
        if (seen) addTo(a, "seen", id);
        if (amount >= TasteModel.LOVED) addTo(a, "likes", id); // titres proches, alerte nouvelle saison
        if (amount == 0) return;
        new Thread(new Runnable() {
            @Override public void run() {
                final TasteModel.Traits tr = Tmdb.traits(key, t, true, true);
                a.h.post(new Runnable() {
                    @Override public void run() {
                        TasteModel m = a.prefs.taste();
                        m.rate(tr, amount);
                        a.prefs.setTaste(m);
                    }
                });
            }
        }, "lumen-learn").start();
    }

    static void addTo(MainActivity a, String which, String id) {
        Set<String> s = new LinkedHashSet<>(a.prefs.recoSet(which));
        s.remove(id);
        s.add(id);
        a.prefs.setRecoSet(which, s);
    }

    static String fold(String s) {
        return Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    /** Titres lus dans les applis (MediaWatch) : reconnus seulement si TMDB connaît exactement ce nom. */
    private static void processWatched(final MainActivity a, final String key, final String skipId) {
        String raw = a.prefs.recoWatched();
        if (raw.isEmpty()) return;
        a.prefs.setRecoWatched("");
        final List<String[]> entries = new ArrayList<>();
        for (String line : raw.split("\n")) {
            String[] p = line.split("\t");
            if (p.length >= 2) entries.add(p);
        }
        new Thread(new Runnable() {
            @Override public void run() {
                final List<Tmdb.Title> found = new ArrayList<>();
                for (String[] e : entries) {
                    for (String n : e[1].split("\\|")) {
                        try {
                            Tmdb.Title t = Tmdb.search(key, n);
                            if (t != null && fold(t.name).equals(fold(n)) && !(t.type + ":" + t.id).equals(skipId)) { found.add(t); break; }
                        } catch (Exception ignored) { }
                    }
                }
                if (found.isEmpty()) return;
                a.h.post(new Runnable() {
                    @Override public void run() {
                        Set<String> seen = a.prefs.recoSet("seen");
                        for (Tmdb.Title t : found) {
                            if (seen.contains(t.type + ":" + t.id)) continue;
                            learn(a, t, TasteModel.LIKE * 0.7, true);
                            if (a.resumedNow) a.showNotice("♥  " + L.t("Noté : tu as regardé ") + t.name, 3500);
                        }
                    }
                });
            }
        }, "lumen-watched").start();
    }
}
