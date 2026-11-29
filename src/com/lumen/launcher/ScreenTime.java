// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.Calendar;

/**
 * Temps d'écran d'un profil enfant : une limite par jour (0 = illimité) et le temps déjà passé
 * aujourd'hui, compté minute par minute tant que la TV est allumée sur ce profil, quelle que soit
 * l'appli. Gardé sous la forme « 20261129:45 » ; un nouveau jour repart de zéro. Java pur, testé.
 */
final class ScreenTime {
    private ScreenTime() { }

    /** Limites proposées, en minutes (0 : illimité). */
    static final int[] LIMITS = {0, 30, 60, 90, 120, 180};
    /** Prévenir quand il reste autant de minutes. */
    static final int WARN = 5;

    static String day(Calendar c) {
        return String.format(java.util.Locale.ROOT, "%04d%02d%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    /** Minutes passées ce jour-là (0 si la valeur date d'un autre jour ou est mal formée). */
    static int used(String raw, String day) {
        if (raw == null || day == null) return 0;
        int c = raw.indexOf(':');
        if (c <= 0 || !raw.substring(0, c).equals(day)) return 0;
        try { return Math.max(0, Math.min(24 * 60, Integer.parseInt(raw.substring(c + 1)))); }
        catch (NumberFormatException e) { return 0; }
    }

    static String add(String raw, String day, int minutes) {
        return day + ":" + Math.min(24 * 60, used(raw, day) + Math.max(0, minutes));
    }

    /** Minutes restantes ; Integer.MAX_VALUE sans limite. */
    static int left(int limit, int used) { return limit <= 0 ? Integer.MAX_VALUE : Math.max(0, limit - used); }

    static boolean over(int limit, int used) { return limit > 0 && used >= limit; }

    /** Limite suivante dans la liste (après la dernière : illimité). */
    static int next(int limit) {
        for (int i = 0; i < LIMITS.length; i++) if (LIMITS[i] == limit) return LIMITS[(i + 1) % LIMITS.length];
        return LIMITS[0];
    }

    /** Mot affiché sans limite (traduit à l'affichage ; vérifié par tools/i18n_check.py). */
    static final String[] WORDS = {"Illimité"};

    /** « 1 h 30 », « 45 min », « Illimité » (texte à traduire pour « Illimité »). */
    static String label(int minutes) {
        if (minutes <= 0) return WORDS[0];
        int h = minutes / 60, m = minutes % 60;
        if (h == 0) return m + " min";
        return m == 0 ? h + " h" : h + " h " + (m < 10 ? "0" : "") + m;
    }
}
