// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Context;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/** Construit la liste des fonds à afficher selon la source choisie et l'heure. */
final class Library {
    static final String[] PERIODS = {"aube", "jour", "soir", "nuit"};
    private static final String[] PERIOD_NAMES = {"Aube", "Jour", "Soir", "Nuit"};

    /** Moment de la journée d'après le vrai lever et coucher du soleil (voir Sky). */
    static String period() { return Sky.period(Calendar.getInstance()); }

    static String periodName(String p) {
        for (int i = 0; i < PERIODS.length; i++) if (PERIODS[i].equals(p)) return PERIOD_NAMES[i];
        return p;
    }

    private static final String[] SCENES = {"cretes", "horizon", "lac"};

    private static String sceneName(String s) {
        if (s.equals("cretes")) return "Crêtes";
        if (s.equals("horizon")) return "Horizon";
        if (s.equals("lac")) return "Lac";
        return s;
    }

    /** Un paysage Lumen. Les identifiants n'ont pas changé : un fond masqué avant reste masqué. */
    private static WallItem scene(String s, String p) {
        return new WallItem(WallItem.SCENE, "lumen:" + p + "_" + s, "paysages/" + s + "/" + p, sceneName(s) + " · " + periodName(p), "");
    }

    /** La mer de nuages qui défile. Identifiant d'avant la 4.55, où elle était une source à part. */
    private static WallItem clouds(String p) {
        return new WallItem(WallItem.SCENE, "anim:" + p, "paysages/vallee/" + p, "Mer de nuages · " + periodName(p), "");
    }

    private static void scenes(List<WallItem> out, String p) {
        for (String n : SCENES) out.add(scene(n, p));
        out.add(clouds(p));
    }

    /** Le vol : tous les paysages d'un seul tenant, à suivre derrière les oiseaux (voir FilmView). */
    static final String FILM = "lumen:vol";

    private static WallItem film(String p) { return new WallItem(WallItem.SCENE, FILM, "paysages/lac/" + p, "Le vol · " + periodName(p), ""); }

    /** Les paysages Lumen sont-ils le vol, sur cette TV et avec ces réglages ? Sinon, les paysages peints. */
    static boolean flies(Context c, Prefs prefs) { return prefs.livingScenes() && FilmView.possible(c); }

    /** Liste des fonds, déjà filtrée des fonds masqués. Peut être vide (aucune photo envoyée). */
    static List<WallItem> build(Context c, Prefs prefs, Online online) {
        return build(c, prefs, online, prefs.source());
    }

    /** Source des images du mode veille : la sienne, ou celle de l'accueil. */
    static int veilleSource(Prefs prefs) {
        int v = prefs.veilleSource();
        return v >= 0 ? v : prefs.source();
    }

    /** Fonds du mode veille : images (et paysages animés), sans aucune vidéo. */
    static List<WallItem> buildVeille(Context c, Prefs prefs, Online online) {
        List<WallItem> out = new ArrayList<>();
        for (WallItem w : build(c, prefs, online, veilleSource(prefs))) if (w.kind != WallItem.VIDEO_FILE) out.add(w);
        return out;
    }

    static List<WallItem> build(Context c, Prefs prefs, Online online, int src) {
        List<WallItem> out = new ArrayList<>();
        String now = period();
        boolean follow = prefs.followTime();
        if (src == Prefs.SRC_LUMEN) {
            if (flies(c, prefs)) { out.add(film(now)); return out; }
            for (String p : PERIODS) if (!follow || p.equals(now)) scenes(out, p);
        } else out.addAll(online.items(Online.MINE));
        Set<String> hidden = prefs.hiddenWalls();
        List<WallItem> visible = new ArrayList<>();
        for (WallItem w : out) if (!hidden.contains(w.id)) visible.add(w);
        Collections.shuffle(visible);
        return visible;
    }

    /** Tous les fonds de la source, masqués compris, dans un ordre stable (pour la galerie). */
    static List<WallItem> buildAll(Context c, Prefs prefs, Online online) {
        List<WallItem> out = new ArrayList<>();
        if (prefs.source() == Prefs.SRC_LUMEN) for (String p : PERIODS) scenes(out, p);
        else out.addAll(online.items(Online.MINE));
        return out;
    }

    /** Fonds de secours quand aucune photo n'a été envoyée : paysages Lumen du moment. */
    static List<WallItem> fallback(Context c, Prefs prefs) {
        List<WallItem> out = new ArrayList<>();
        if (flies(c, prefs)) { out.add(film(period())); return out; }
        scenes(out, period());
        Collections.shuffle(out);
        return out;
    }
}
