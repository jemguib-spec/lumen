// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.Calendar;

/**
 * La lumière du vol : couleurs du soleil, du ciel et de l'ombre d'après la hauteur du vrai soleil, puis d'après
 * la météo (voir Mood). Java pur, testé ; World s'en sert pour dessiner.
 */
final class FilmLight {
    /** Hauteur du soleil, puis cinq couleurs : soleil, haut du ciel, horizon côté soleil, horizon opposé, ombre. */
    private static final float[][] KEYS = {
            {-12, 0, 0, 0, .008f, .013f, .031f, .036f, .048f, .086f, .022f, .031f, .058f, .035f, .046f, .080f},
            {-6, 0, 0, 0, .022f, .040f, .118f, .36f, .20f, .19f, .060f, .075f, .17f, .095f, .122f, .215f},
            {-2, .05f, .012f, .005f, .055f, .095f, .24f, .95f, .43f, .22f, .20f, .18f, .30f, .13f, .145f, .22f},
            {2, 1.9f, .70f, .24f, .080f, .150f, .37f, 1.25f, .56f, .27f, .36f, .34f, .46f, .19f, .22f, .31f},
            {8, 3.1f, 1.72f, .82f, .085f, .20f, .50f, 1.12f, .66f, .38f, .44f, .48f, .62f, .21f, .28f, .41f},
            {20, 3.2f, 2.6f, 1.9f, .095f, .235f, .58f, .72f, .74f, .78f, .46f, .60f, .82f, .24f, .34f, .50f},
            {60, 3.5f, 3.2f, 2.8f, .08f, .22f, .58f, .52f, .68f, .88f, .44f, .62f, .88f, .25f, .37f, .55f}};

    final float[] sun = new float[3], sunCol = new float[3], zen = new float[3], horS = new float[3], horA = new float[3], amb = new float[3];
    /** Ce qui éclaire : le soleil, ou la Lune quand il est couché. */
    final float[] lum = new float[3], lumCol = new float[3], moon = new float[4];
    float couv, clouds, fogD, lamps, stars, rain, snow, wind, winter, autumn, amber, noel, phase;
    /** Part des feuilles encore aux arbres : 1 l'été, 0 l'hiver. */
    float leaves = 1;
    /** Le vent des flocons et des gouttes : il change d'un coup, car leur place en dépend depuis le début du vol. */
    float drift;
    /** Direction de ce qui porte les ombres, en radians depuis le sud, positif vers l'ouest. */
    float shadowAz;

    /** Le temps qu'il fait, adouci : couvert, nuages, brume, vent, pluie, neige qui tombe, hiver au sol, automne. */
    private final float[] sky = new float[8];
    private boolean known;

    /** La météo change comme dehors : en une minute environ, jamais d'un coup. dt : secondes écoulées, négatif pour tout de suite. */
    private void weather(Mood m, float dt) {
        float[] to = {m.overcast, m.clouds, m.fog, m.wind, m.falling == Mood.RAIN || m.falling == Mood.STORM ? 1 : m.falling == Mood.DRIZZLE ? .4f : 0,
                m.falling == Mood.SNOW ? 1 : m.falling == Mood.FLURRY ? .35f : 0, m.winter ? 1 : 0, m.autumn ? 1 : 0};
        float k = known && dt >= 0 ? 1 - (float) Math.exp(-dt / 18) : 1;
        for (int i = 0; i < sky.length; i++) { sky[i] += (to[i] - sky[i]) * k; if (Math.abs(to[i] - sky[i]) < .002f) sky[i] = to[i]; }
        known = true;
        drift = m.wind;
    }

    /** azimuth : degrés depuis le sud, positif vers l'ouest. moonAge : part de la lunaison, 0 à 1. */
    private void set(float alt, float azimuth, float noon, float course, Mood m, double moonAge) {
        // l'hiver, le soleil reste bas : ses couleurs montent quand même jusqu'au plein jour (pas sa place)
        float tone = alt < 3 ? alt : 3 + (alt - 3) * Math.max(1, 21 / Math.max(2, noon - 3));
        int i = 0;
        while (i < KEYS.length - 2 && tone > KEYS[i + 1][0]) i++;
        float t = Math.max(0, Math.min(1, (tone - KEYS[i][0]) / (KEYS[i + 1][0] - KEYS[i][0])));
        float[][] out = {sunCol, zen, horS, horA, amb};
        for (int k = 0; k < 15; k++) out[k / 3][k % 3] = Flight.mix(KEYS[i][k + 1], KEYS[i + 1][k + 1], t);
        // le ciel et le sol se renvoient la lumière : l'ombre reste claire, et moins bleue que le ciel
        float fill = (amb[0] + amb[1] + amb[2]) / 3;
        for (int k = 0; k < 3; k++) amb[k] = Flight.mix(amb[k], fill * new float[]{1.02f, 1, .95f}[k], .38f) * 1.65f;
        point(sun, alt, (float) Math.toRadians(azimuth));

        boolean halloween = m.event == Mood.HALLOWEEN;
        amber = halloween ? 1 : 0;
        phase = (float) (halloween ? Math.PI : 2 * Math.PI * moonAge);
        float night = Light.ease(-6.5f, -11, alt), full = (float) (.5 - .5 * Math.cos(phase)), az = (float) Math.toRadians(halloween ? 78 : 62 * course);
        float[] md = new float[3];
        point(md, halloween ? 13 : 38 - 16 * course * course, az);
        moon[0] = md[0]; moon[1] = md[1]; moon[2] = md[2]; moon[3] = night * full * (1 - sky[0]);

        // la météo : un ciel bouché éteint le soleil et rapproche tout du même gris
        couv = sky[0]; clouds = sky[1]; wind = sky[3];
        float g = (horA[0] + horA[1] + horA[2]) / 3 * .8f + (horS[0] + horS[1] + horS[2]) / 3 * .1f;
        float[] grey = {g * .66f, g * .75f, g * .84f};
        for (int k = 0; k < 3; k++) {
            sunCol[k] *= 1 - couv * .96f;
            zen[k] = Flight.mix(zen[k], grey[k] * .62f, couv);
            horS[k] = Flight.mix(horS[k], grey[k], couv * .92f);
            horA[k] = Flight.mix(horA[k], grey[k], couv * .92f);
            amb[k] = Flight.mix(amb[k], grey[k] * .75f, couv * .7f) + new float[]{.012f, .016f, .026f}[k] * moon[3];
        }
        if (alt > -6.5f) { copy(sun, lum); copy(sunCol, lumCol); shadowAz = (float) Math.toRadians(azimuth); }
        else {
            copy(md, lum); shadowAz = az;
            lumCol[0] = .115f * moon[3]; lumCol[1] = .15f * moon[3]; lumCol[2] = .235f * moon[3];
        }
        fogD = 1 / Flight.mix(Flight.mix(3600, 2100, couv), 620, sky[2] * sky[2]);
        lamps = Math.max(Light.ease(7, -2, alt), Light.ease(.45f, .75f, couv) * .5f) * 1.6f;
        stars = Light.ease(-5, -11, alt) * (1 - couv);
        rain = sky[4]; snow = sky[5]; winter = sky[6]; autumn = sky[7];
        noel = m.star ? stars : 0;
    }

    private static void copy(float[] a, float[] b) { System.arraycopy(a, 0, b, 0, 3); }

    /** Une direction : l'est est à +x, le sud à +z. */
    private static void point(float[] v, float altDeg, float az) {
        double a = Math.toRadians(altDeg);
        v[0] = (float) (-Math.sin(az) * Math.cos(a)); v[1] = (float) Math.sin(a); v[2] = (float) (Math.cos(az) * Math.cos(a));
    }

    /** Les feuilles tombent de fin octobre à début décembre et reviennent en avril ; dans l'autre hémisphère, six mois plus tard. */
    static float leaves(int day, boolean south) {
        if (south) day = (day + 182) % 365;
        return day < 200 ? Flight.smooth(95, 125, day) : 1 - Flight.smooth(298, 338, day);
    }

    /** La lumière qu'il fait à cet instant, là où est la TV ; still : un moment fixe (Light.of), sinon null. */
    void now(Calendar c, Light still, Mood m) { now(c, still, m, -1); }

    /** De même, dt secondes après l'image précédente : la météo glisse vers la nouvelle. */
    void now(Calendar c, Light still, Mood m, float dt) {
        weather(m, dt);
        leaves = leaves(c.get(Calendar.DAY_OF_YEAR), Sky.lat() < 0);
        Light l = still != null ? still : Light.at(c);
        float az = still == null ? Light.azimuth(c, Sky.lat(), Sky.lon()) : l.alt > 10 ? 25 : l.rising ? -78 : 78;
        set(l.alt, az, l.noon, l.course, m, Sky.moonAge(c.getTimeInMillis()) / 29.530588853);
    }
}
