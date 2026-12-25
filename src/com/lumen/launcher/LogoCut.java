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
        int[] left = edge(px, in, w, h), right = edge(px, w - 1 - in, w, h), top = edge(px, in * w, 1, w), bottom = edge(px, (h - 1 - in) * w, 1, w);
        float[] far = new float[w * h], light = new float[w * h];
        float maxFar = 0, maxLight = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x, c = px[i];
            int l = left[y], r = right[y], t = top[x], b = bottom[x];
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

    /**
     * Ne laisse que le fond dans les dernières colonnes : la carte ouverte les prolonge, et un logo qui
     * va jusqu'au bord de sa bannière (Netflix, Crunchyroll) s'étirerait avec elles.
     */
    static void clearEdge(int[] px, int w, int h) {
        int cols = Math.max(4, h / 40 + 1), from = w - cols, near = 0;
        if (from < 1 || h < 16) return;
        int[] bg = edge(px, from, w, h);
        boolean calm = true;
        for (int y = 0; y < h; y++) {
            int c = px[y * w + from];
            if (gap(c, bg[y]) < 28) near++;
            calm &= c == bg[y];
        }
        // une photo se fond dans la couleur unie ; un fond uni s'arrête net, sans abîmer le logo
        int soft = calm || near * 2 >= h ? 0 : Math.min(from, h / 5);
        for (int y = 0; y < h; y++) for (int x = from - soft; x < w; x++) {
            int i = y * w + x;
            px[i] = x >= from ? bg[y] : mix(px[i], bg[y], (x - from + soft) / (float) soft);
        }
    }

    /**
     * Le fond de la bannière le long d'un bord (n pixels, du premier en « at », espacés de « step ») : les
     * pixels tels quels s'ils sont calmes, dégradé compris ; si un logo les touche, ce que donnent les deux bouts.
     */
    private static int[] edge(int[] px, int at, int step, int n) {
        int[] raw = new int[n], out = new int[n];
        boolean calm = true;
        for (int i = 0; i < n; i++) {
            raw[i] = px[at + i * step];
            if (i > 2 && gap(raw[i], raw[i - 3]) > 14) calm = false;
        }
        if (calm) return raw;
        int a = n / 8, b = n - 1 - a, first = average(raw, a), last = average(raw, b); // à l'écart des coins, parfois arrondis
        for (int i = 0; i < n; i++) out[i] = mix(first, last, Math.max(0f, Math.min(1f, (i - a) / (float) (b - a))));
        return out;
    }

    /**
     * Couleur du carré, du rond ou du carré arrondi plein sur lequel une icône est posée ; 0 si elle
     * n'en a pas (logo seul sur du transparent) ou s'il n'est pas uni.
     */
    static int plate(int[] px, int w, int h) {
        int in = Math.max(1, h / 16), full = 0;
        for (int c : px) if ((c >>> 24) > 200) full++;
        if (full < px.length * 0.68f) return 0;
        int[] at = {px[h / 2 * w + in], px[h / 2 * w + w - 1 - in], px[in * w + w / 2], px[(h - 1 - in) * w + w / 2]};
        int r = 0, g = 0, b = 0;
        for (int c : at) {
            if ((c >>> 24) < 200) return 0;
            for (int d : at) if (gap(c, d) > 20) return 0;
            r += c >> 16 & 255; g += c >> 8 & 255; b += c & 255;
        }
        return 0xFF << 24 | r / 4 << 16 | g / 4 << 8 | b / 4;
    }

    /** Partie opaque d'une image {gauche, haut, droite, bas} ; null si elle est vide. */
    static int[] bounds(int[] px, int w, int h, int alpha) {
        int l = w, t = h, r = -1, b = -1;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if ((px[y * w + x] >>> 24) > alpha) {
            l = Math.min(l, x); r = Math.max(r, x); t = Math.min(t, y); b = Math.max(b, y);
        }
        return r < 0 ? null : new int[]{l, t, r + 1, b + 1};
    }

    /** Flou doux (deux moyennes glissantes dans chaque sens) d'une image opaque. */
    static void blur(int[] px, int w, int h, int r) {
        int[] line = new int[Math.max(w, h)];
        for (int pass = 0; pass < 2; pass++) {
            for (int y = 0; y < h; y++) slide(px, y * w, 1, w, r, line);
            for (int x = 0; x < w; x++) slide(px, x, w, h, r, line);
        }
    }

    private static void slide(int[] px, int at, int step, int n, int r, int[] line) {
        for (int i = 0; i < n; i++) line[i] = px[at + i * step];
        int red = 0, green = 0, blue = 0, size = 2 * r + 1;
        for (int i = -r; i <= r; i++) { int c = line[Math.max(0, Math.min(n - 1, i))]; red += c >> 16 & 255; green += c >> 8 & 255; blue += c & 255; }
        for (int i = 0; i < n; i++) {
            px[at + i * step] = 0xFF << 24 | red / size << 16 | green / size << 8 | blue / size;
            int in = line[Math.min(n - 1, i + r + 1)], out = line[Math.max(0, i - r)];
            red += (in >> 16 & 255) - (out >> 16 & 255);
            green += (in >> 8 & 255) - (out >> 8 & 255);
            blue += (in & 255) - (out & 255);
        }
    }

    /** Couleur moyenne de cinq pixels autour de i. */
    private static int average(int[] c, int i) {
        int r = 0, g = 0, b = 0;
        for (int k = i - 2; k <= i + 2; k++) { int x = c[Math.max(0, Math.min(c.length - 1, k))]; r += x >> 16 & 255; g += x >> 8 & 255; b += x & 255; }
        return 0xFF << 24 | r / 5 << 16 | g / 5 << 8 | b / 5;
    }

    static int mix(int a, int b, float k) {
        int out = 0xFF;
        for (int s = 16; s >= 0; s -= 8) out = out << 8 | Math.round((a >> s & 255) + ((b >> s & 255) - (a >> s & 255)) * k);
        return out;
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
