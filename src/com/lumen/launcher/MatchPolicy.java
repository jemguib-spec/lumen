// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

/**
 * Règles de Ciné-Match qui ne dépendent pas d'Android : trois affiches à la fois au début, heure de
 * fin d'un film, « pas ce soir » ou « jamais », note minimale des titres proposés, coups de cœur
 * gardés d'une soirée à l'autre, réservoir préparé d'avance, duel à deux. Java pur, testé.
 */
final class MatchPolicy {
    private MatchPolicy() { }

    /** Les 2 premières minutes : trois affiches à la fois (on en voit beaucoup plus), puis une carte détaillée. */
    static final long TRIO_MS = 2 * 60_000L;
    /** ◀ maintenu au moins ce temps : « jamais » (sinon « pas ce soir »). */
    static final long NEVER_HOLD_MS = 650;
    /** « Pas ce soir » apprend moins qu'un vrai refus : souvent, ce n'est qu'une question d'humeur. */
    static final double NOT_TONIGHT = 0.5;
    /** Trois affiches : celles qu'on n'a pas choisies, ou « aucune des trois », comptent un peu. */
    static final double TRIO_OTHER = 0.3, TRIO_NONE = 0.4;
    /** Duel : la gagnante d'une manche est un peu préférée (la perdante ne perd rien : elle a plu aussi). */
    static final double DUEL_WIN = 0.35;
    /** Coups de cœur non regardés : encore proposés pendant 3 jours. */
    static final long HEARTS_KEEP_MS = 3 * 24 * 3600_000L;
    /** Réservoir enregistré : resservi pendant 12 h ; préparé d'avance le soir s'il a plus de 3 h. */
    static final long POOL_KEEP_MS = 12 * 3600_000L, POOL_WARM_MS = 3 * 3600_000L;
    /** À deux, sans réponse du téléphone pendant le duel : le choix de la TV l'emporte. */
    static final long DUO_DUEL_WAIT_MS = 15_000L;

    /** Trois affiches à la fois ? Au début de la séance, et seul devant la TV (à deux, chacun son paquet). */
    static boolean trio(long elapsedMs, boolean duo) { return !duo && elapsedMs >= 0 && elapsedMs < TRIO_MS; }

    /** « Jamais » : ◀ maintenu. */
    static boolean never(long heldMs) { return heldMs >= NEVER_HOLD_MS; }

    /** Heure de fin, en minutes depuis minuit (peut dépasser 24 h) ; -1 sans durée connue. */
    static int endsAt(int hour, int minute, int runtime) {
        if (runtime <= 0 || hour < 0 || minute < 0) return -1;
        return hour * 60 + minute + runtime;
    }

    /** Se termine tard : après minuit et demi (heure de début prise le soir même). */
    static boolean late(int endMinutes) { return endMinutes >= 1440 + 30; }

    /** « 22 h 47 » en français, « 22:47 » sinon. */
    static String clock(int endMinutes, boolean french) {
        int m = ((endMinutes % 1440) + 1440) % 1440;
        int h = m / 60, mm = m % 60;
        return french ? h + " h " + (mm < 10 ? "0" : "") + mm : h + ":" + (mm < 10 ? "0" : "") + mm;
    }

    /**
     * Note minimale des titres proposés : un navet populaire est une carte perdue. « Surprends-moi »
     * cherche des pépites (peu d'avis, mais très bien notées). Les séries ont moins d'avis chez TMDB.
     * relaxed : rien ne passe le filtre sur tes applis, on l'assouplit plutôt que de ne rien montrer.
     */
    static double minRating(boolean surprise, boolean relaxed) { return relaxed ? 6.0 : surprise ? 6.8 : 6.3; }

    static int minVotes(String type, boolean surprise, boolean relaxed, boolean byRating) {
        if (relaxed) return byRating ? 200 : 40;
        if (surprise) return 80;
        boolean movie = "movie".equals(type);
        return byRating ? (movie ? 500 : 250) : (movie ? 300 : 150);
    }

    /** Un titre trouvé autrement (titres proches) passe-t-il la note minimale ? */
    static boolean goodEnough(double rating, boolean surprise, boolean relaxed) {
        return rating <= 0 || rating >= minRating(surprise, relaxed) - 0.2; // note TMDB inconnue : on ne juge pas
    }

    /** Coups de cœur d'une séance précédente encore valables. */
    static boolean heartsFresh(long savedAt, long now) { return savedAt > 0 && now >= savedAt && now - savedAt < HEARTS_KEEP_MS; }

    /** Réservoir enregistré encore bon à servir. */
    static boolean poolFresh(long savedAt, long now) { return savedAt > 0 && now >= savedAt && now - savedAt < POOL_KEEP_MS; }

    /** Préparer Ciné-Match en arrière-plan : le soir (17 h – 23 h), si le réservoir a plus de 3 h. */
    static boolean warmNow(int hour, long poolSavedAt, long lastWarm, long now) {
        if (hour < 17 || hour > 23) return false;
        if (now - lastWarm < POOL_WARM_MS && lastWarm > 0) return false;
        return poolSavedAt <= 0 || now - poolSavedAt >= POOL_WARM_MS;
    }

    /**
     * Duel à deux : 0 ou 1 (gauche, droite). Même choix : il gagne. Choix différents : celle qui
     * plaît le plus aux deux (scores ensemble). Le téléphone ne répond pas (-1) : la TV décide.
     */
    static int duelPick(int tv, int phone, double scoreLeft, double scoreRight) {
        if (tv < 0) return phone;
        if (phone < 0 || phone == tv) return tv;
        return scoreLeft >= scoreRight ? 0 : 1;
    }
}
