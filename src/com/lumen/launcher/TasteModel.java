// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Goûts d'un profil pour les films et séries, appris sur la TV à chaque « oui » ou « non » :
 * un poids par trait (genre, mot-clé TMDB, époque, durée, langue, popularité, acteur, réalisateur,
 * film ou série). Un titre est noté par la somme des poids de ses traits ; « oui » renforce ses
 * traits, « non » les affaiblit. Rien ne quitte la TV. Java pur, testé.
 */
final class TasteModel {
    /** Traits d'un titre : « g:35 » (genre), « k:9882 » (mot-clé), « d:1990 », « r:court », « l:fr », « p:pepite », « c:6193 », « m:525 », « t:movie ». */
    static final class Traits {
        final List<String> keys = new ArrayList<>();
        double rating;      // note TMDB (0 à 10)
        boolean available;  // sur une appli de la TV
        /** Noms lisibles de certains traits (genres, acteurs, réalisateur), pour dire « parce que tu aimes … ». */
        final Map<String, String> names = new HashMap<>();
    }

    /** Intensités : « oui » et « non » de Ciné-Match, un déjà-vu adoré ou pas aimé (plus sûr qu'un oui), une bande-annonce regardée. */
    static final double LIKE = 1.0, NOPE = -0.7, LOVED = 1.6, DISLIKED = -1.2, TRAILER = 0.3;

    /** Importance de chaque famille de traits dans la note et l'apprentissage. */
    static double weightOf(String trait) {
        if (trait.indexOf('@') > 0) return 0.5 * weightOf(trait.substring(0, trait.indexOf('@'))); // goût selon le moment
        switch (trait.charAt(0)) {
            case 'k': return 0.8;   // mots-clés : ce qui fait vraiment un goût (braquage, voyage dans le temps…)
            case 'g': return 1.0;   // genres
            case 'm': return 0.9;   // réalisateur
            case 'c': return 0.5;   // acteurs
            case 'd': return 0.4;   // époque
            case 'l': return 0.5;   // langue originale
            case 'r': return 0.3;   // durée
            case 'p': return 0.4;   // grand public ou pépite
            case 't': return 0.3;   // film ou série
            default: return 0.2;
        }
    }

    static final int MAX_TRAITS = 400;
    private static final double LIMIT = 6;
    /** À chaque vote, les goûts anciens s'estompent un peu (moitié en ≈ 170 votes) : les goûts évoluent. */
    static final double DECAY = 0.996;

    private final Map<String, Double> w = new LinkedHashMap<>();
    /** Noms lisibles des traits appris (genres, acteurs, réalisateurs) : « Mes goûts », « parce que tu aimes ». */
    private final Map<String, String> names = new HashMap<>();
    int votes;

    // ------------------------------------------------------------------ moment de la journée

    /**
     * Moment de visionnage : « w » week-end (vendredi soir au dimanche soir), « s » soir de semaine,
     * « j » journée. dayOfWeek au format Calendar (1 dimanche … 7 samedi), hour de 0 à 23.
     */
    static String context(int dayOfWeek, int hour) {
        boolean fri = dayOfWeek == 6, sat = dayOfWeek == 7, sun = dayOfWeek == 1;
        if ((fri && hour >= 18) || sat || (sun && hour < 21)) return "w";
        if (hour >= 18 || hour < 3) return "s";
        return "j";
    }

    /**
     * Les mêmes traits, plus leur version liée au moment (« r:court@s » : court, un soir de semaine) pour
     * le genre, la durée et film ou série : Lumen apprend qu'en semaine tu préfères un épisode court
     * et le vendredi un film.
     */
    static Traits withContext(Traits t, String ctx) {
        Traits c = new Traits();
        c.rating = t.rating;
        c.available = t.available;
        c.names.putAll(t.names);
        c.keys.addAll(t.keys);
        if (ctx != null && ctx.matches("[swj]")) for (String k : t.keys) if ((k.startsWith("g:") || k.startsWith("r:") || k.startsWith("t:")) && k.indexOf('@') < 0) c.keys.add(k + "@" + ctx);
        return c;
    }

    // ------------------------------------------------------------------ traits

    static String decade(String year) {
        if (year == null || !year.matches("[0-9]{4}")) return null;
        return "d:" + (Integer.parseInt(year) / 10 * 10);
    }

    static String runtime(int minutes, boolean movie) {
        if (minutes <= 0) return null;
        if (movie) return minutes < 95 ? "r:court" : minutes <= 135 ? "r:moyen" : "r:long";
        return minutes <= 30 ? "r:court" : minutes <= 50 ? "r:moyen" : "r:long";
    }

    /** Popularité TMDB → « grand public » ou « pépite » (peu connu mais bien noté). */
    static String popularity(double pop, double rating) {
        if (pop <= 0) return null;
        if (pop >= 60) return "p:grandpublic";
        return rating >= 7 && pop < 25 ? "p:pepite" : "p:normal";
    }

    // ------------------------------------------------------------------ note et apprentissage

    /** Note d'un titre : goûts appris, plus un peu de sa qualité, plus s'il est sur une appli de la TV. */
    double score(Traits t) {
        double s = 0;
        for (String k : t.keys) {
            Double v = w.get(k);
            if (v != null) s += v * weightOf(k);
        }
        if (!t.keys.isEmpty()) s /= Math.sqrt(t.keys.size());
        s += (t.rating - 6.5) * 0.25;
        if (t.available) s += 0.6;
        return s;
    }

    void like(Traits t) { learn(t, LIKE); }

    void nope(Traits t) { learn(t, NOPE); }

    /** Apprentissage d'une intensité donnée (déjà-vu adoré, bande-annonce, vote hésitant…). */
    void rate(Traits t, double amount) { learn(t, amount); }

    /**
     * L'hésitation compte : un « oui » immédiat est plus sûr qu'un « oui » après un long moment ; un
     * « non » après avoir longtemps regardé la carte veut dire « peut-être », il pèse moins.
     * Multiplicateur de l'intensité selon le temps passé sur la carte (en millisecondes).
     */
    static double hesitation(boolean yes, long ms) {
        if (ms <= 0) return 1;
        if (yes) return ms < 2500 ? 1.2 : ms > 12000 ? 0.8 : 1;
        return ms < 1500 ? 1.1 : ms > 10000 ? 0.5 : 1;
    }

    private void learn(Traits t, double amount) {
        if (Math.abs(amount) >= 0.5) {
            votes++; // une bande-annonce n'est pas un vote
            for (Map.Entry<String, Double> e : w.entrySet()) e.setValue(e.getValue() * DECAY);
        }
        for (String k : t.keys) if (t.names.containsKey(k)) names.put(k, clean(t.names.get(k)));
        for (String k : t.keys) {
            double v = w.containsKey(k) ? w.get(k) : 0;
            // les traits déjà marqués bougent moins (un « non » isolé n'efface pas un goût sûr)
            double step = amount * weightOf(k) / (1 + Math.abs(v) * 0.25);
            w.put(k, Math.max(-LIMIT, Math.min(LIMIT, v + step)));
        }
        trim();
    }

    /** Garde les traits les plus marqués (au plus MAX_TRAITS). */
    private void trim() {
        if (w.size() <= MAX_TRAITS) return;
        List<Map.Entry<String, Double>> e = new ArrayList<>(w.entrySet());
        Collections.sort(e, new Comparator<Map.Entry<String, Double>>() {
            @Override public int compare(Map.Entry<String, Double> x, Map.Entry<String, Double> y) { return Double.compare(Math.abs(y.getValue()), Math.abs(x.getValue())); }
        });
        w.clear();
        for (int i = 0; i < MAX_TRAITS; i++) w.put(e.get(i).getKey(), e.get(i).getValue());
        names.keySet().retainAll(w.keySet());
    }

    private static String clean(String n) {
        String s = n == null ? "" : n.replaceAll("[|;=\\n\\r]", " ").trim();
        return s.length() > 40 ? s.substring(0, 40) : s;
    }

    /** Nom lisible appris pour ce trait (ou null). */
    String name(String k) { return names.get(k); }

    Map<String, String> names() { return java.util.Collections.unmodifiableMap(names); }

    /** « Mes goûts › oublier » : ce trait ne compte plus. */
    void forget(String k) { w.remove(k); names.remove(k); }

    /** Les n traits les plus aimés d'une famille (« k: » mots-clés, « m: » réalisateurs…), sans le moment. */
    List<String> top(String prefix, int n) {
        List<Map.Entry<String, Double>> e = new ArrayList<>();
        for (Map.Entry<String, Double> x : w.entrySet()) if (x.getKey().startsWith(prefix) && x.getKey().indexOf('@') < 0 && x.getValue() > 0.5) e.add(x);
        Collections.sort(e, new Comparator<Map.Entry<String, Double>>() {
            @Override public int compare(Map.Entry<String, Double> x, Map.Entry<String, Double> y) { return Double.compare(y.getValue(), x.getValue()); }
        });
        List<String> out = new ArrayList<>();
        for (int i = 0; i < e.size() && out.size() < n; i++) out.add(e.get(i).getKey().substring(prefix.length()));
        return out;
    }

    /**
     * À deux : un titre plaît-il aux deux ? Le moins convaincu compte le plus (on ne choisit pas un
     * film que l'un des deux déteste), le plus convaincu un peu.
     */
    static double together(TasteModel x, TasteModel y, Traits t) {
        double a = x.score(t), b = y.score(t);
        return Math.min(a, b) + 0.25 * Math.max(a, b);
    }

    double weight(String trait) { Double v = w.get(trait); return v == null ? 0 : v; }

    /**
     * Pourquoi ce titre : ses traits que tu aimes le plus (poids appris × importance), parmi ceux qui
     * ont un nom lisible (genres, personnes, époque…), au plus n. Vide tant que Lumen te connaît peu.
     */
    List<String> reasons(Traits t, int n) {
        List<String> out = new ArrayList<>();
        if (votes < 5) return out;
        final Map<String, Double> c = new HashMap<>();
        for (String k : t.keys) {
            double v = weight(k) * weightOf(k);
            if (v >= 0.35 && k.indexOf('@') < 0 && (t.names.containsKey(k) || names.containsKey(k) || nameable(k))) c.put(k, v);
        }
        List<String> keys = new ArrayList<>(c.keySet());
        Collections.sort(keys, new Comparator<String>() {
            @Override public int compare(String x, String y) { return Double.compare(c.get(y), c.get(x)); }
        });
        for (int i = 0; i < keys.size() && out.size() < n; i++) out.add(keys.get(i));
        return out;
    }

    /** Traits dont le nom se déduit sans TMDB (époque, durée, pépite, film ou série, langue rare). */
    static boolean nameable(String k) {
        return k.startsWith("d:") || k.equals("r:court") || k.equals("p:pepite") || k.equals("p:grandpublic") || k.startsWith("t:")
                || (k.startsWith("l:") && !k.equals("l:en"));
    }

    /**
     * Ce que Lumen a compris : les traits les plus aimés (liked) ou les moins aimés, parmi les genres
     * et les traits nommables, au plus n.
     */
    List<String> summary(final boolean liked, int n) {
        List<String> keys = new ArrayList<>();
        for (Map.Entry<String, Double> e : w.entrySet()) {
            String k = e.getKey();
            if (k.indexOf('@') > 0 || k.startsWith("t:") || !(k.startsWith("g:") || nameable(k) || names.containsKey(k))) continue;
            if (liked ? e.getValue() >= 0.8 : e.getValue() <= -0.8) keys.add(k);
        }
        Collections.sort(keys, new Comparator<String>() {
            @Override public int compare(String x, String y) { return liked ? Double.compare(weight(y), weight(x)) : Double.compare(weight(x), weight(y)); }
        });
        return keys.size() > n ? new ArrayList<>(keys.subList(0, n)) : keys;
    }

    /** Les n genres les plus aimés (« 35 », « 878 »…), pour chercher des candidats. */
    List<String> topGenres(int n) {
        List<Map.Entry<String, Double>> e = new ArrayList<>();
        for (Map.Entry<String, Double> x : w.entrySet()) if (x.getKey().startsWith("g:") && x.getValue() > 0.3) e.add(x);
        Collections.sort(e, new Comparator<Map.Entry<String, Double>>() {
            @Override public int compare(Map.Entry<String, Double> x, Map.Entry<String, Double> y) { return Double.compare(y.getValue(), x.getValue()); }
        });
        List<String> out = new ArrayList<>();
        for (int i = 0; i < e.size() && out.size() < n; i++) out.add(e.get(i).getKey().substring(2));
        return out;
    }

    /**
     * Prochain titre à montrer parmi les candidats : le mieux noté, sauf une fois sur cinq environ
     * un autre pris au hasard dans la bonne moitié (pour ne pas s'enfermer dans un seul genre).
     */
    static int pick(List<Double> scores, Random rnd) { return pick(scores, rnd, 5); }

    /** oneIn : une fois sur oneIn, un titre moins évident (2 : « Surprends-moi »). */
    static int pick(List<Double> scores, Random rnd, int oneIn) {
        if (scores.isEmpty()) return -1;
        Integer[] idx = new Integer[scores.size()];
        for (int i = 0; i < idx.length; i++) idx[i] = i;
        final List<Double> sc = scores;
        java.util.Arrays.sort(idx, new Comparator<Integer>() {
            @Override public int compare(Integer x, Integer y) { return Double.compare(sc.get(y), sc.get(x)); }
        });
        if (idx.length > 3 && rnd.nextInt(Math.max(1, oneIn)) == 0) return idx[1 + rnd.nextInt(Math.max(1, idx.length / 2 - 1))];
        return idx[0];
    }

    // ------------------------------------------------------------------ enregistrement

    /** « votes|g:35=1.20;k:9882=0.80;…|m:525=Christopher Nolan;… » */
    String serialize() {
        StringBuilder b = new StringBuilder().append(votes).append('|');
        boolean first = true;
        for (Map.Entry<String, Double> e : w.entrySet()) {
            if (Math.abs(e.getValue()) < 0.02) continue;
            if (!first) b.append(';');
            first = false;
            b.append(e.getKey()).append('=').append(String.format(java.util.Locale.ROOT, "%.2f", e.getValue()));
        }
        if (!names.isEmpty()) {
            b.append('|');
            first = true;
            for (Map.Entry<String, String> e : names.entrySet()) {
                if (!w.containsKey(e.getKey()) || e.getValue().isEmpty()) continue;
                if (!first) b.append(';');
                first = false;
                b.append(e.getKey()).append('=').append(e.getValue());
            }
        }
        return b.toString();
    }

    static TasteModel parse(String raw) {
        TasteModel m = new TasteModel();
        if (raw == null || raw.isEmpty()) return m;
        int bar = raw.indexOf('|');
        try { m.votes = Math.max(0, Integer.parseInt(raw.substring(0, Math.max(0, bar)))); } catch (Exception ignored) { }
        Map<String, Double> tmp = new HashMap<>();
        String rest = raw.substring(bar + 1);
        int bar2 = rest.indexOf('|');
        String weights = bar2 < 0 ? rest : rest.substring(0, bar2), nm = bar2 < 0 ? "" : rest.substring(bar2 + 1);
        for (String part : weights.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 2 || tmp.size() >= MAX_TRAITS) continue;
            String k = part.substring(0, eq);
            if (!k.matches("[gkdlrpcmt]:[a-z0-9]{1,14}(@[swj])?")) continue;
            try {
                double v = Double.parseDouble(part.substring(eq + 1));
                if (!Double.isNaN(v) && !Double.isInfinite(v)) tmp.put(k, Math.max(-LIMIT, Math.min(LIMIT, v)));
            } catch (NumberFormatException ignored) { }
        }
        m.w.putAll(tmp);
        for (String part : nm.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 2) continue;
            String k = part.substring(0, eq);
            if (m.w.containsKey(k)) m.names.put(k, clean(part.substring(eq + 1)));
        }
        return m;
    }
}
