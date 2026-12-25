// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.Calendar;

/**
 * L'humeur du paysage : ce que la vraie météo et la date changent dans les fonds Lumen (nuages,
 * brume, neige au sol, orage, fêtes). Décide, ne dessine rien (voir SceneArt et LivingScene).
 * Java pur, testé.
 */
final class Mood {
    /** Moments de l'année, un seul à la fois. */
    static final int NONE = 0, NOEL = 1, REVEILLON = 2, HALLOWEEN = 3, QUATORZE_JUILLET = 4, PERSEIDES = 5, LUCIOLES = 6;

    /** Ce qui tombe du ciel ; FLURRY : les flocons épars des fêtes. */
    static final int DRY = 0, DRIZZLE = 1, RAIN = 2, SNOW = 3, STORM = 4, FLURRY = 5;

    /** Quantité de nuages (0 à 1), ciel bouché (0 à 1), brume (0 à 1). */
    final float clouds, overcast, fog;
    /** Ce qui tombe : DRY, DRIZZLE… */
    final int falling;
    /** Neige au sol et sur les sapins. */
    final boolean winter;
    /** Mélèzes dorés, d'octobre à la mi-novembre. */
    final boolean autumn;
    final int event;
    /** Soir du 24 et jour de Noël : une étoile plus vive que les autres. */
    final boolean star;
    /** Force du vent, 0 (calme) à 1 (tempête). */
    final float wind;

    private Mood(float clouds, float overcast, float fog, int falling, boolean winter, boolean autumn, int event, boolean star, float wind) {
        this.clouds = clouds; this.overcast = overcast; this.fog = fog; this.falling = falling;
        this.winter = winter; this.autumn = autumn; this.event = event; this.star = star; this.wind = wind;
    }

    /**
     * code : météo WMO, -1 si inconnue (pas de ville, ou « Météo dans le paysage » coupée) ;
     * temp en °C et wind en km/h, ignorés sans météo ; seasonal : réglage « Décors de saison ».
     */
    static Mood of(Calendar now, int code, int temp, int windKmh, boolean seasonal) {
        int event = seasonal ? event(now) : NONE;
        int falling = falling(code);
        boolean known = code >= 0;
        float clouds = !known ? .5f : code == 0 ? .22f : code == 1 ? .45f : code == 2 ? .8f : 1f;
        float overcast = 0, fog = 0;
        if (code == 3) overcast = .62f;
        else if (code == 45 || code == 48) { overcast = .45f; fog = 1f; }
        else if (falling == DRIZZLE) { overcast = .72f; fog = .35f; }
        else if (falling == RAIN) { overcast = .9f; fog = .45f; }
        else if (falling == SNOW) { overcast = .7f; fog = .5f; }
        else if (falling == STORM) { overcast = 1f; fog = .4f; }
        boolean winter = event == NOEL || event == REVEILLON || falling == SNOW || known && temp <= 0;
        // les fêtes : flocons épars, sauf si le vrai ciel dit autre chose (pluie, brouillard, grand soleil d'une ville connue)
        if (event == NOEL && !known) falling = FLURRY;
        else if (event == NOEL && falling == DRY && (code == 2 || code == 3)) falling = FLURRY;
        if (event == HALLOWEEN) fog = Math.max(fog, .4f);
        int m = now.get(Calendar.MONTH), d = now.get(Calendar.DAY_OF_MONTH);
        boolean star = event == NOEL && m == Calendar.DECEMBER && (d == 24 || d == 25);
        float wind = known ? Math.max(0, Math.min(1, windKmh / 70f)) : .15f;
        return new Mood(clouds, overcast, fog, falling, winter, seasonal && !winter && golden(now), event, star, wind);
    }

    /** Ce qui tombe, d'après le code météo d'Open-Meteo (WMO) ; DRY s'il est inconnu. */
    static int falling(int code) {
        if (code >= 51 && code <= 57) return DRIZZLE;
        if (code >= 61 && code <= 67 || code >= 80 && code <= 82) return RAIN;
        if (code >= 71 && code <= 77 || code == 85 || code == 86) return SNOW;
        return code >= 95 ? STORM : DRY;
    }

    /** L'automne des mélèzes : du 5 octobre au 18 novembre (hémisphère sud : avril et mai). */
    static boolean golden(Calendar c) {
        int m = c.get(Calendar.MONTH), d = c.get(Calendar.DAY_OF_MONTH), first = Sky.lat() < 0 ? Calendar.APRIL : Calendar.OCTOBER;
        return m == first && d >= 5 || m == first + 1 && d <= 18;
    }

    /** Le moment de l'année, ou NONE. */
    static int event(Calendar c) {
        int m = c.get(Calendar.MONTH), d = c.get(Calendar.DAY_OF_MONTH), h = c.get(Calendar.HOUR_OF_DAY);
        if (m == Calendar.DECEMBER && d == 31 && h >= 20 || m == Calendar.JANUARY && d == 1 && h < 2) return REVEILLON;
        if (Sky.festive(c)) return NOEL;
        if (m == Calendar.OCTOBER && d >= 25 || m == Calendar.NOVEMBER && d == 1) return HALLOWEEN;
        if (m == Calendar.JULY && d == 14 && h >= 21) return QUATORZE_JUILLET;
        if (m == Calendar.AUGUST && d >= 10 && d <= 14) return PERSEIDES;
        if (m == Calendar.JUNE || m == Calendar.JULY) return LUCIOLES;
        return NONE;
    }

    /** Deux humeurs de même clé donnent la même image : inutile de recharger le paysage. */
    String key() {
        return Math.round(clouds * 20) + "/" + Math.round(overcast * 20) + "/" + Math.round(fog * 20) + "/" + falling + "/" + winter + "/" + autumn + "/" + event + "/" + star
                + "/" + Math.round(wind * 4);
    }
}
