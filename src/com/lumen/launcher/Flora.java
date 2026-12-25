// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.Random;

/**
 * Les arbres du vol, branche par branche : quatre épicéas, deux bouleaux, deux érables, chacun haut d'une unité, le pied
 * en (0, 0, 0). De près, World les dessine tels quels ; de loin, il en montre une image prise au chargement. Java pur.
 */
final class Flora {
    /** Position (3), normale (3), place dans feuillage.webp (2), souplesse au vent, matière. */
    static final int STRIDE = 10, KINDS = 8;
    /** Matières : écorce, puis feuillage ; la partie décimale tire au sort l'ordre où les feuilles tombent. */
    static final float BARK = 0, LEAF = 1;
    /** Demi-largeur de l'image d'un épicéa, d'un feuillu, en part de sa hauteur. */
    static final float NARROW = .25f, WIDE = .54f;

    float[] v = new float[1 << 19];
    int n;
    /** Par arbre : début et nombre de sommets. */
    final int[] first = new int[KINDS], count = new int[KINDS];

    private Random r;

    Flora() {
        for (int k = 0; k < KINDS; k++) {
            r = new Random(40 + k * 7);
            first[k] = n / STRIDE;
            if (k < 4) spruce(new float[]{.235f, .205f, .245f, .18f}[k], new float[]{.05f, .16f, .10f, .22f}[k], new float[]{.30f, .42f, .20f, .48f}[k]);
            else leafy(k < 6, k);
            count[k] = n / STRIDE - first[k];
        }
    }

    private static float sin(double a) { return (float) Math.sin(a); }
    private static float cos(double a) { return (float) Math.cos(a); }
    private float jit(float a) { return (r.nextFloat() * 2 - 1) * a; }
    private float in(float a, float b) { return a + r.nextFloat() * (b - a); }

    private void vertex(float x, float y, float z, float nx, float ny, float nz, float u, float w, float flex, float kind) {
        if (n + STRIDE > v.length) v = java.util.Arrays.copyOf(v, v.length * 2);
        float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (l < 1e-6f) { ny = 1; l = 1; }
        v[n++] = x; v[n++] = y; v[n++] = z; v[n++] = nx / l; v[n++] = ny / l; v[n++] = nz / l; v[n++] = u; v[n++] = w; v[n++] = flex; v[n++] = kind;
    }

    /** Une branche ronde de a à b. */
    private void limb(float[] a, float[] b, float r0, float r1, int sides, float f0, float f1) {
        float dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2], l = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        dx /= l; dy /= l; dz /= l;
        float ux = Math.abs(dy) > .9f ? 1 : -dz, uy = 0, uz = Math.abs(dy) > .9f ? 0 : dx, m = (float) Math.hypot(ux, uz);
        ux /= m; uz /= m;
        float wx = dy * uz, wy = dz * ux - dx * uz, wz = -dy * ux;
        for (int i = 0; i < sides; i++) {
            double g = i * 2 * Math.PI / sides, h = (i + 1) * 2 * Math.PI / sides;
            float gx = ux * cos(g) + wx * sin(g), gy = wy * sin(g), gz = uz * cos(g) + wz * sin(g), hx = ux * cos(h) + wx * sin(h), hy = wy * sin(h), hz = uz * cos(h) + wz * sin(h), u0 = i / (float) sides, u1 = (i + 1) / (float) sides;
            float[][] q = {{a[0] + gx * r0, a[1] + gy * r0, a[2] + gz * r0}, {a[0] + hx * r0, a[1] + hy * r0, a[2] + hz * r0}, {b[0] + hx * r1, b[1] + hy * r1, b[2] + hz * r1}, {b[0] + gx * r1, b[1] + gy * r1, b[2] + gz * r1}};
            for (int k : new int[]{0, 1, 2, 0, 2, 3}) { boolean g0 = k == 0 || k == 3, top = k >= 2; vertex(q[k][0], q[k][1], q[k][2], g0 ? gx : hx, g0 ? gy : hy, g0 ? gz : hz, g0 ? u0 : u1, q[k][1], top ? f1 : f0, BARK); }
        }
    }

    /**
     * Un rameau de feuillage : une carte pliée en deux, posée de a vers la direction (dx, dy, dz), large de w en travers
     * de (sx, sy, sz). tile : dessin de feuillage.webp ; sag : comme il ploie.
     */
    private void spray(float[] a, float dx, float dy, float dz, float len, float sx, float sy, float sz, float w, int tile, float sag, float flex, float kind, float cy) {
        float tu = (tile & 1) * .5f, tv = (tile >> 1) * .5f;
        float[][] q = new float[6][];
        for (int i = 0; i < 3; i++) for (int s = 0; s < 2; s++) {
            float t = i / 2f, e = s * 2 - 1;
            q[i * 2 + s] = new float[]{a[0] + dx * len * t + sx * w * e, a[1] + dy * len * t + sy * w * e - sag * len * t * t, a[2] + dz * len * t + sz * w * e, tu + .004f + t * .492f, tv + .25f + e * .246f, flex * (.35f + .65f * t)};
        }
        for (int i = 0; i < 2; i++) for (int k : new int[]{0, 2, 3, 0, 3, 1}) {
            float[] p = q[i * 2 + k];
            vertex(p[0], p[1], p[2], p[0] * 1.6f, (p[1] - cy) * .9f + .10f, p[2] * 1.6f, p[3], p[4], p[5], kind); // une normale de boule : la couronne prend la lumière d'un bloc
        }
    }

    // ------------------------------------------------------------------ les épicéas

    private void spruce(float fat, float gaps, float droop) {
        limb(new float[]{0, -.02f, 0}, new float[]{0, .45f, 0}, .0135f, .0085f, 7, 0, .05f);
        limb(new float[]{0, .45f, 0}, new float[]{0, .985f, 0}, .0085f, .0012f, 5, .05f, .1f);
        for (float t = .012f; t < .93f; t += in(.026f, .042f) * (.62f + .72f * t)) { // t : distance à la cime
            int m = 5 + r.nextInt(3);
            double turn = r.nextFloat() * 6.28;
            for (int i = 0; i < m; i++) {
                if (r.nextFloat() < gaps && t > .05f) continue;
                double a = turn + i * 2 * Math.PI / m + jit(.35f);
                float len = fat * (float) Math.pow(t, .80) * in(.70f, 1.12f) + .016f, y = 1 - t + jit(.008f), up = .30f - droop * (.55f + .9f * t), ca = cos(a), sa = sin(a), tilt = jit(.45f);
                float k = LEAF + r.nextFloat() * .9f, w = len * .47f, f = .35f + len * 2.2f;
                float[] o = {ca * .006f, y, sa * .006f};
                spray(o, ca, up, sa, len, -sa * cos(tilt), sin(tilt), ca * cos(tilt), w, 0, .16f + droop * .25f, f, k, .35f);
                spray(new float[]{ca * len * .08f, y - .002f, sa * len * .08f}, ca, up - .10f, sa, len * .92f, -sa * .30f, .95f, ca * .30f, w * .62f, 0, .22f + droop * .25f, f, k, .35f); // et ce qui pend dessous
            }
        }
    }

    // ------------------------------------------------------------------ les feuillus

    private void leafy(boolean birch, int seed) {
        float tall = birch ? .93f : .80f, bare = birch ? in(.20f, .28f) : in(.17f, .24f), lean = jit(.03f);
        float[] at = {0, -.02f, 0};
        float rad = birch ? .0125f : .021f, y = 0;
        int steps = 7, limbs = birch ? 17 : 13;
        float[][] trunk = new float[steps + 1][];
        for (int i = 0; i <= steps; i++) { float t = i / (float) steps; trunk[i] = new float[]{lean * t * t + jit(.008f) * t, -.02f + t * tall, jit(.012f) * t}; }
        for (int i = 0; i < steps; i++) { float t = i / (float) steps, q = (i + 1f) / steps; limb(trunk[i], trunk[i + 1], rad * (1 - .88f * t) * (i == 0 ? 1.35f : 1), rad * (1 - .88f * q), 8, .06f * t, .06f * q); }
        for (int i = 0; i < limbs; i++) {
            float t = (i + .3f) / limbs, h = bare + (tall - bare) * t, s = h / tall * steps;
            int j = Math.min(steps - 1, (int) s);
            float[] o = new float[3];
            for (int e = 0; e < 3; e++) o[e] = Flight.mix(trunk[j][e], trunk[j + 1][e], s - j);
            double a = i * 2.39996 + seed + jit(.4f);
            // la couronne : ovale pour le bouleau, large et ronde pour l'érable
            float span = birch ? .055f + .20f * sin(Math.PI * Math.pow(t * .92 + .05, .75)) : .08f + .24f * (float) Math.pow(sin(Math.PI * (t * .86 + .10)), .7), rise = birch ? in(.75f, 1.15f) : in(.28f, .62f) + t * .7f;
            branch(o, a, rise, span * in(.85f, 1.12f), rad * (.52f - .30f * t), birch, 0);
        }
        branch(trunk[steps], r.nextFloat() * 6, 2.4f, birch ? .07f : .12f, rad * .13f, birch, 0);
    }

    private void branch(float[] o, double a, float rise, float len, float rad, boolean birch, int rank) {
        float d = (float) Math.hypot(1, rise), dx = cos(a) / d, dy = rise / d, dz = sin(a) / d, f0 = .10f + .25f * rank, f1 = f0 + .3f;
        float[] mid = {o[0] + dx * len * .5f + jit(len * .06f), o[1] + dy * len * .5f + jit(len * .05f), o[2] + dz * len * .5f + jit(len * .06f)};
        float[] end = {o[0] + dx * len + jit(len * .08f), o[1] + dy * len * (birch ? .86f : 1.06f), o[2] + dz * len + jit(len * .08f)};
        limb(o, mid, rad, rad * .68f, rank == 0 ? 5 : 3, f0, (f0 + f1) / 2);
        limb(mid, end, rad * .68f, rad * .25f, rank == 0 ? 4 : 3, (f0 + f1) / 2, f1);
        if (rank == 0) {
            int m = 3 + (len > .15f ? 2 : 0);
            for (int i = 0; i < m; i++) {
                float t = .30f + .62f * (i + r.nextFloat() * .6f) / m, k = t < .5f ? t * 2 : t * 2 - 1;
                float[] q = t < .5f ? o : mid, w = t < .5f ? mid : end, s = {Flight.mix(q[0], w[0], k), Flight.mix(q[1], w[1], k), Flight.mix(q[2], w[2], k)};
                branch(s, a + (i % 2 == 0 ? 1 : -1) * in(.5f, 1.15f), rise * in(.3f, 1.1f) + jit(.25f), len * in(.40f, .62f), rad * .42f, birch, 1);
            }
        }
        // au bout, et le long : des brindilles, et leurs feuilles tant que c'est la saison
        int cards = rank == 0 ? 2 : 3;
        for (int i = 0; i < cards; i++) {
            float t = rank == 0 ? 1 - i * .25f : 1 - i * .33f, size = (birch ? .105f : .125f) * in(.8f, 1.25f), droop = birch ? in(-.9f, .3f) : in(-.35f, .6f);
            float[] s = {Flight.mix(mid[0], end[0], t), Flight.mix(mid[1], end[1], t), Flight.mix(mid[2], end[2], t)};
            double g = a + jit(1.1f);
            float m = (float) Math.hypot(1, droop), ex = cos(g) / m, ey = droop / m, ez = sin(g) / m, roll = r.nextFloat() * 3.14f, sx = -sin(g) * cos(roll) - ex * ey * sin(roll) * m, sy = sin(roll) / m, sz = cos(g) * cos(roll) - ez * ey * sin(roll) * m;
            float l = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
            sx /= l; sy /= l; sz /= l;
            float k = LEAF + r.nextFloat() * .9f, sag = birch ? .35f : .12f, f = f1 + .35f;
            if (i == 0 || rank == 1 && i == 1) spray(s, ex, ey, ez, size * 1.15f, sx, sy, sz, size * .55f, 3, sag, f, BARK - 1, .55f);
            spray(s, ex, ey, ez, size, sx, sy, sz, size * .52f, birch ? 1 : 2, sag, f, k, .55f);
        }
    }
}
