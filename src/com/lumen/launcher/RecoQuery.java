// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Phrases de la recherche (au clavier ou à la voix) qui demandent des films ou des séries :
 * « un film comme Inception », « une comédie sur Netflix », « des séries policières »,
 * « films d'horreur sur Prime ». Le résultat ouvre « À l'affiche » réglé comme il faut.
 * Java pur, testé.
 */
final class RecoQuery {
    private RecoQuery() { }

    /** Ce que la phrase demande ; like non vide : « comme … » (titres proches de ce titre). */
    static final class Ask {
        String mood = "", type = "", provider = "", like = "";
        /** « trouve-moi une comédie », « Ciné-Match », « quoi regarder » : Ciné-Match plutôt qu'une liste. */
        boolean match;
    }

    private static final String[] MATCH_WORDS = {"cine match", "cinematch", "cine-match", "tinder", "swipe", "trouve moi", "trouve-moi",
            "propose moi", "propose-moi", "choisis moi", "choisis-moi", "quoi regarder", "on regarde quoi", "idee de film", "une idee de serie",
            "surprends moi", "surprends-moi", "conseille moi", "conseille-moi"};

    private static String fold(String s) {
        return Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replace('’', '\'').replaceAll("\\s+", " ").trim();
    }

    /** Mots de chaque envie (RecoMoods), au singulier comme au pluriel. */
    private static final String[][] MOODS = {
            {"rire", "comedie", "comedies", "drole", "droles", "rigolo", "humour", "marrant"},
            {"frissons", "thriller", "thrillers", "suspense", "frisson"},
            {"emotion", "drame", "drames", "romance", "romantique", "romantiques", "emouvant"},
            {"famille", "en famille", "familial", "familiaux"},
            {"enfants", "enfant", "pour enfants", "dessin anime", "dessins animes"},
            {"action", "d'action"},
            {"animation", "anime", "animes", "d'animation"},
            {"policier", "policiers", "policiere", "policieres", "polar", "polars", "enquete"},
            {"sf", "science-fiction", "science fiction", "sci-fi", "de science-fiction"},
            {"docu", "documentaire", "documentaires", "docu", "docus"},
            {"horreur", "d'horreur", "epouvante", "horrifique"},
            {"court", "court", "courte", "courts", "courtes", "rapide", "pas trop long"},
    };

    /** null si la phrase ne parle pas de films ou de séries. providers : { paquet, id, nom } (TmdbPolicy). */
    static Ask parse(String text, String[][] providers) {
        String q = " " + fold(text) + " ";
        if (q.trim().length() < 4) return null;
        Ask a = new Ask();
        boolean film = q.matches(".* (film|films|movie|movies) .*"), serie = q.matches(".* (serie|series) .*");
        if (film && !serie) a.type = "movie";
        if (serie && !film) a.type = "tv";
        // « comme Inception », « dans le genre de Dune », « similaire à Lupin »
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(" (comme|dans le genre de|du genre de|similaires? a|proches? de|qui ressemblent? a) (.+)$").matcher(q);
        if (m.find()) {
            a.like = m.group(2).replaceAll(" (sur|on) [a-z+ ]+$", "").trim();
            if (a.like.length() < 2) a.like = "";
        }
        for (String[] md : MOODS) {
            for (int i = 1; i < md.length && a.mood.isEmpty(); i++) if (q.contains(" " + md[i] + " ")) a.mood = md[0];
        }
        if (providers != null) for (String[] p : providers) {
            String n = fold(p[2]);
            String bare = n.replace("+", "").replace(" video", "").trim();
            if (q.contains(" " + n + " ") || q.contains(" " + bare + " ")) { a.provider = p[0]; break; }
        }
        for (String w : MATCH_WORDS) if (q.contains(" " + w + " ") || q.contains(" " + w)) a.match = true;
        if (q.contains(" surprends")) a.mood = a.mood.isEmpty() ? "surprise" : a.mood;
        if (!a.like.isEmpty()) a.match = false; // « comme Inception » : la liste des titres proches
        boolean asks = a.match || !a.like.isEmpty() || film || serie || !a.mood.isEmpty() && (!a.provider.isEmpty() || q.contains(" un ") || q.contains(" une ") || q.contains(" des "));
        return asks ? a : null;
    }
}
