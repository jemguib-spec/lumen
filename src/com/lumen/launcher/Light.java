// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.Calendar;

/**
 * La lumière d'un instant : entre quelles images du paysage on se trouve, et à quel point. Suit la
 * hauteur du vrai soleil, si bien que la journée glisse sans marche de la nuit à l'heure bleue, à
 * l'aube, au plein jour, au soir. Décide, ne dessine rien (voir SceneArt et LivingScene). Java pur, testé.
 */
final class Light {
    static final int NUIT = 0, BLEUE = 1, AUBE = 2, SOIR = 3, JOUR = 4;
    static final String[] NAMES = {"nuit", "bleue", "aube", "soir", "jour"};
    /** Hauteurs du soleil, en degrés, où une image se montre telle qu'elle a été peinte. */
    static final float NIGHT = -14, BLUE = -5, GOLD = 1.5f, DAY = 13;

    /** Les deux images à mélanger et la part de la seconde (0 à 1). */
    final int from, to;
    final float mix;
    /** Hauteur du soleil en degrés ; il monte (matin) ou descend. */
    final float alt;
    final boolean rising;
    /** Chemin de la Lune dans la nuit : -1 en début de nuit, 0 au milieu, 1 à la fin. */
    final float course;
    /** Hauteur où commence le plein jour, ce jour-là. */
    private final float high;
    /** Hauteur du soleil à midi, ce jour-là. */
    final float noon;

    private Light(int from, int to, float mix, float alt, boolean rising, float course, float high) {
        this.from = mix >= 1 ? to : from;
        this.to = mix <= 0 ? from : to;
        this.mix = this.from == this.to ? 0 : mix;
        this.alt = alt; this.rising = rising; this.course = course; this.high = high; noon = high >= DAY ? 30 : high / .75f;
    }

    /** La lumière qu'il fait à cet instant, là où est la TV. */
    static Light at(Calendar now) { return at(now, Sky.lat(), Sky.lon()); }

    /** Place du soleil : déclinaison, et écart à midi (0 à midi, négatif le matin), en degrés. */
    private static double[] sun(Calendar now, double lon) {
        double ut = now.getTimeInMillis() / 3_600_000.0, days = ut / 24 - 10957.5; // depuis le 1er janvier 2000 à midi
        double g = Math.toRadians(357.529 + .98560028 * days), l = Math.toRadians(280.459 + .98564736 * days + 1.915 * Math.sin(g) + .020 * Math.sin(2 * g));
        double tilt = Math.toRadians(23.436), ra = Math.atan2(Math.cos(tilt) * Math.sin(l), Math.cos(l));
        double sidereal = 18.697374558 + 24.06570982441908 * days;
        return new double[]{Math.toDegrees(Math.asin(Math.sin(tilt) * Math.sin(l))), Math.IEEEremainder(sidereal * 15 + lon - Math.toDegrees(ra), 360)};
    }

    /** Direction du soleil : degrés depuis le sud, positifs vers l'ouest. */
    static float azimuth(Calendar now, double lat, double lon) {
        double[] s = sun(now, lon);
        double p = Math.toRadians(lat), d = Math.toRadians(s[0]), h = Math.toRadians(s[1]);
        return (float) Math.toDegrees(Math.atan2(Math.sin(h), Math.cos(h) * Math.sin(p) - Math.tan(d) * Math.cos(p)));
    }

    static Light at(Calendar now, double lat, double lon) {
        double[] s = sun(now, lon);
        double dec = Math.toRadians(s[0]), turn = s[1], p = Math.toRadians(lat);
        double alt = Math.toDegrees(Math.asin(Math.sin(p) * Math.sin(dec) + Math.cos(p) * Math.cos(dec) * Math.cos(Math.toRadians(turn))));
        double noon = 90 - Math.abs(lat - Math.toDegrees(dec));
        double after = turn < 0 ? turn + 180 : turn - 180; // écart à minuit
        // l'hiver, le soleil reste bas : le plein jour vient quand même
        return of((float) alt, turn < 0, (float) Math.max(-1, Math.min(1, after / 110)), (float) Math.max(5, Math.min(DAY, .75 * noon)));
    }

    /** Un moment fixe : galerie, téléphone, ou « Suivre l'heure de la journée » coupé. */
    static Light of(String moment) {
        switch (moment) {
            case "nuit": return of(-40, false, 0, DAY);
            case "aube": return of(GOLD, true, 0, DAY);
            case "soir": return of(GOLD, false, 0, DAY);
            default: return of(40, true, 0, DAY);
        }
    }

    static Light of(float alt, boolean rising, float course, float day) {
        int low = rising ? AUBE : SOIR;
        if (alt < BLUE) return new Light(NUIT, BLEUE, ease(NIGHT, BLUE, alt), alt, rising, course, day);
        if (alt < GOLD) return new Light(BLEUE, low, ease(BLUE, GOLD, alt), alt, rising, course, day);
        return new Light(low, JOUR, ease(GOLD, day, alt), alt, rising, course, day);
    }

    /** De 0 (en a) à 1 (en b), en douceur aux deux bouts. */
    static float ease(float a, float b, float x) {
        float t = Math.max(0, Math.min(1, (x - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }

    /** Une valeur réglée pour chaque image, au mélange du moment. */
    float pick(float nuit, float bleue, float aube, float soir, float jour) {
        return one(from, nuit, bleue, aube, soir, jour) * (1 - mix) + one(to, nuit, bleue, aube, soir, jour) * mix;
    }

    private static float one(int k, float n, float b, float a, float s, float j) { return k == NUIT ? n : k == BLEUE ? b : k == AUBE ? a : k == SOIR ? s : j; }

    /** Une couleur opaque réglée pour chaque image, au mélange du moment. */
    int tint(int nuit, int bleue, int aube, int soir, int jour) {
        int r = 0xFF;
        for (int s = 16; s >= 0; s -= 8) r = r << 8 | Math.round(pick((nuit >> s) & 255, (bleue >> s) & 255, (aube >> s) & 255, (soir >> s) & 255, (jour >> s) & 255));
        return r;
    }

    /** Nuit faite, de 0 à 1 : étoiles, Lune, Voie lactée. */
    float dark() { return ease(-4.5f, -11, alt); }

    /** Lampes allumées, de 0 à 1 : elles viennent une à une autour du coucher du soleil. */
    float lamps() { return ease(5, -3, alt); }

    /** Le disque du soleil : franc près de l'horizon, il se perd dans son propre éclat dès qu'il monte. */
    float disc() { return ease(7, 3, alt) * ease(-3, -1.5f, alt); }

    /** L'éclat du soleil, tant qu'il est dans l'image. */
    float blaze() { return ease(12, 8, alt) * ease(-2.5f, 1, alt); }

    /** Part de l'image du jour dans le ciel à cette hauteur (0 en haut, 1 à l'horizon) : le haut bleuit bien avant le bas. */
    float day(float v) { return to != JOUR || from == JOUR ? mix : ease(GOLD, high, GOLD + (alt - GOLD) * (2.4f - 1.4f * Math.min(1, v))); }

    /** Deux lumières de même clé donnent la même image, à l'œil : inutile de repeindre le paysage. */
    String key() { return from + ">" + to + "/" + Math.round(mix * 20); }
}
