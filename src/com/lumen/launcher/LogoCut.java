// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

/** Détache le logo d'une bannière d'appli de son fond, pour l'icône de verre. Java pur, testé. */
final class LogoCut {
    private LogoCut() { }

    /**
     * Le logo en blanc sur transparent. Le fond de la bannière est deviné d'après ses bords (uni ou en
     * dégradé) ; ce qui s'en écarte est le logo, et ses nuances restent lisibles (le triangle dans le
     * bouton de YouTube). null si les bords ne sont pas calmes ou si presque tout, ou rien, s'en écarte :
     * une photo, un motif.
     */
    static int[] matte(int[] px, int w, int h) {
        int in = Math.max(1, h / 40); // le tout premier pixel est parfois un liseré
        if (w < 16 || h < 16 || rough(px, w, h, in) > 7f) return null;
        float[] far = new float[w * h], light = new float[w * h];
        float maxFar = 0, maxLight = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x, c = px[i];
            int l = px[y * w + in], r = px[y * w + w - 1 - in], t = px[in * w + x], b = px[(h - 1 - in) * w + x];
            float kx = x / (float) (w - 1), ky = y / (float) (h - 1), d = 0, lum = 0;
            for (int s = 16; s >= 0; s -= 8) {
                float bg = ((l >> s & 255) * (1 - kx) + (r >> s & 255) * kx + (t >> s & 255) * (1 - ky) + (b >> s & 255) * ky) / 2f;
                float e = (c >> s & 255) - bg;
                d = Math.max(d, Math.abs(e));
                lum += e * (s == 8 ? 0.6f : s == 16 ? 0.3f : 0.1f);
            }
            far[i] = d;
            light[i] = Math.abs(lum);
            maxFar = Math.max(maxFar, d);
            maxLight = Math.max(maxLight, light[i]);
        }
        if (maxFar < 60) return null;
        float from = maxFar * 0.12f, to = maxFar * 0.42f;
        double cover = 0;
        int[] out = new int[w * h];
        for (int i = 0; i < out.length; i++) {
            float k = Math.max(0f, Math.min(1f, (far[i] - from) / (to - from)));
            cover += k;
            out[i] = Math.round(255 * k * (0.45f + 0.55f * light[i] / Math.max(1f, maxLight))) << 24 | 0xFFFFFF;
        }
        cover /= out.length;
        return cover < 0.012 || cover > 0.5 ? null : out;
    }

    /** Écart moyen d'un pixel du bord à l'autre : près de 0 sur un fond uni ou un dégradé. */
    private static float rough(int[] px, int w, int h, int in) {
        long sum = 0;
        int n = 0;
        for (int x = in + 1; x < w - in; x++) for (int y : new int[]{in, h - 1 - in}) { sum += gap(px[y * w + x], px[y * w + x - 1]); n++; }
        for (int y = in + 1; y < h - in; y++) for (int x : new int[]{in, w - 1 - in}) { sum += gap(px[y * w + x], px[(y - 1) * w + x]); n++; }
        return sum / (float) n;
    }

    private static int gap(int a, int b) {
        return Math.max(Math.abs((a >> 16 & 255) - (b >> 16 & 255)), Math.max(Math.abs((a >> 8 & 255) - (b >> 8 & 255)), Math.abs((a & 255) - (b & 255))));
    }
}
