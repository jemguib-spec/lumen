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
            {"nouveau", "Nouveau", "", "", "", ""},
    };

    /** Noms affichés (traduits à l'affichage ; vérifiés par tools/i18n_check.py). */
    static final String[] NAMES = {"Toutes les envies", "Rire", "Frissons", "Émotion", "En famille", "Enfants", "Court", "Action",
            "Animation", "Policier", "Science-fiction", "Documentaire", "Horreur", "Nouveau"};

    static String[] find(String code) {
        for (String[] m : ALL) if (m[0].equals(code)) return m;
        return null;
    }

    static boolean valid(String code) { return find(code) != null; }

    /**
     * Morceau de requête de découverte pour cette envie et ce type (« movie » ou « tv ») : « » sans envie,
     * null si l'envie n'existe pas pour ce type (aucun titre de ce type à montrer).
     */
    static String query(String code, String type) { return query(code, type, java.util.Calendar.getInstance()); }

    static String query(String code, String type, java.util.Calendar now) {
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
        // nouveau : films sortis depuis moins de 10 mois, séries avec un épisode diffusé depuis moins de 6 mois
        // (TMDB ne dit pas quand un titre arrive sur une appli : la date de sortie s'en approche)
        if ("nouveau".equals(m[0])) {
            String f = movie ? "primary_release_date" : "air_date";
            q.append("&").append(f).append(".gte=").append(day(now, movie ? -10 : -6)).append("&").append(f).append(".lte=").append(day(now, 0));
        }
        // des titres que l'on a envie de regarder : un minimum d'avis et une note correcte
        q.append("&vote_average.gte=6");
        return q.toString();
    }

    /** « 2026-01-30 » : aujourd'hui décalé de quelques mois. */
    static String day(java.util.Calendar now, int months) {
        java.util.Calendar c = (java.util.Calendar) now.clone();
        c.add(java.util.Calendar.MONTH, months);
        return String.format(java.util.Locale.ROOT, "%04d-%02d-%02d", c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH));
    }

    /** Un titre de cette année (ou de l'an dernier) : pour « Nouveau », quand il vient d'ailleurs que la découverte. */
    static boolean recent(String year, java.util.Calendar now) {
        if (year == null || !year.matches("[0-9]{4}")) return false;
        return Integer.parseInt(year) >= now.get(java.util.Calendar.YEAR) - 1;
    }

    /** Types à interroger pour un choix « Tout · Films · Séries » et cette envie. */
    static List<String> types(String code, String type) {
        List<String> out = new ArrayList<>();
        for (String t : type.isEmpty() ? new String[]{"movie", "tv"} : new String[]{type}) if (query(code, t) != null) out.add(t);
        return out;
    }
}
