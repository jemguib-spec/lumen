// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.ArrayList;
import java.util.List;

/**
 * Envies d'« À l'affiche » : humeurs (Rire, Frissons, Émotion, En famille, Court) et genres, traduits
 * en filtres de la découverte TMDB. Les genres des films et des séries n'ont pas les mêmes numéros
 * chez TMDB ; une envie sans équivalent pour les séries (Horreur) ne montre que des films. Java pur, testé.
 */
final class RecoMoods {
    private RecoMoods() { }

    /** { code, nom affiché (à traduire), genres films, genres séries, durée max films, durée max épisode }. */
    static final String[][] ALL = {
            {"", "Toutes les envies", "", "", "", ""},
            {"rire", "Rire", "35", "35", "", ""},
            {"frissons", "Frissons", "27|53", "9648|80", "", ""},
            {"emotion", "Émotion", "18|10749", "18", "", ""},
            {"famille", "En famille", "10751|16", "10751|16|10762", "", ""},
            {"enfants", "Enfants", "10751|16", "10762|16", "", ""},
            {"court", "Court", "", "", "100", "30"},
            {"action", "Action", "28", "10759", "", ""},
            {"animation", "Animation", "16", "16", "", ""},
            {"policier", "Policier", "80", "80", "", ""},
            {"sf", "Science-fiction", "878", "10765", "", ""},
            {"docu", "Documentaire", "99", "99", "", ""},
            {"horreur", "Horreur", "27", null, "", ""},
    };

    /** Noms affichés (traduits à l'affichage ; vérifiés par tools/i18n_check.py). */
    static final String[] NAMES = {"Toutes les envies", "Rire", "Frissons", "Émotion", "En famille", "Enfants", "Court", "Action",
            "Animation", "Policier", "Science-fiction", "Documentaire", "Horreur"};

    static String[] find(String code) {
        for (String[] m : ALL) if (m[0].equals(code)) return m;
        return null;
    }

    static boolean valid(String code) { return find(code) != null; }

    /**
     * Morceau de requête de découverte pour cette envie et ce type (« movie » ou « tv ») : « » sans envie,
     * null si l'envie n'existe pas pour ce type (aucun titre de ce type à montrer).
     */
    static String query(String code, String type) {
        String[] m = find(code);
        if (m == null || m[0].isEmpty()) return "";
        boolean movie = "movie".equals(type);
        String genres = movie ? m[2] : m[3];
        if (genres == null) return null;
        StringBuilder q = new StringBuilder();
        if (!genres.isEmpty()) q.append("&with_genres=").append(genres.replace("|", "%7C"));
        String runtime = movie ? m[4] : m[5];
        if (!runtime.isEmpty()) q.append("&with_runtime.lte=").append(runtime).append("&with_runtime.gte=").append(movie ? "60" : "10");
        // enfants : films « tous publics » (classification française) ; séries jeunesse et animation
        if ("enfants".equals(m[0]) && movie) q.append("&certification_country=FR&certification=U");
        // des titres que l'on a envie de regarder : un minimum d'avis et une note correcte
        q.append("&vote_average.gte=6");
        return q.toString();
    }

    /** Types à interroger pour un choix « Tout · Films · Séries » et cette envie. */
    static List<String> types(String code, String type) {
        List<String> out = new ArrayList<>();
        for (String t : type.isEmpty() ? new String[]{"movie", "tv"} : new String[]{type}) if (query(code, t) != null) out.add(t);
        return out;
    }
}
