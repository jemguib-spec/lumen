// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Ce que des mains ont bâti dans le monde du vol : chalets de rondins, ponton, phare, et les rochers de la rive.
 * Rien n'y est tiré au cordeau : rondins un peu tors, faîtage qui a fléchi, bardeaux posés un à un, pieux penchés.
 * Java pur : des triangles, que World dessine.
 */
final class Hamlet {
    /** Le sol à cet endroit. */
    interface Ground { float at(float x, float z); }

    /** Dix nombres par sommet : place, normale, couleur, matière (bois 0, pierre .1, bardeau .2, vitre au-delà de 1,5). */
    float[] v = new float[1 << 18];
    int n;
    /** Lampes (x, y, z, force), halos (x, y, z, taille, r, v, b), souches de cheminées. */
    final List<float[]> lamps = new ArrayList<>(), windows = new ArrayList<>(), chimneys = new ArrayList<>();
    /** Par maison : x, z, cosinus, sinus, demi-longueur, demi-largeur ; puis ses sommets détaillés et simplifiés (début, nombre). */
    final List<float[]> plots = new ArrayList<>();
    final List<int[]> parts = new ArrayList<>();
    final int[] shore = new int[2], tower = new int[2], feast = new int[2];
    float[] beacon;

    private final Random r = new Random(11);
    private final float lake;
    private final Ground ground;
    private float x, y, z, c = 1, s, ao = 1;

    private static final float WOOD = 0, STONE = .1f, SHINGLE = .2f;
    private static final float[] LOG = {.125f, .070f, .038f, WOOD}, BEAM = {.070f, .040f, .024f, WOOD}, DARK = {.045f, .028f, .020f, WOOD}, GREY = {.150f, .125f, .100f, WOOD}, PILE = {.085f, .068f, .054f, WOOD},
            ROCK = {.165f, .155f, .145f, STONE}, ROOF = {.082f, .066f, .056f, SHINGLE}, SHUTTER = {.055f, .085f, .062f, WOOD}, FRAME = {.21f, .165f, .115f, WOOD},
            CHALK = {.55f, .54f, .51f, STONE}, RED = {.36f, .055f, .04f, STONE}, FIR = {.012f, .026f, .016f, .24f}, LEAF = {.030f, .055f, .018f, SHINGLE}, BLOOM = {.36f, .045f, .040f, SHINGLE}, MEADOW = {.085f, .118f, .036f, .24f}, REED = {.10f, .105f, .040f, SHINGLE};

    Hamlet(float lake, Ground ground) { this.lake = lake; this.ground = ground; }

    // ------------------------------------------------------------------ formes

    private void place(float x, float y, float z, float angle) { this.x = x; this.y = y; this.z = z; c = (float) Math.cos(angle); s = (float) Math.sin(angle); }

    private float[] p(float a, float h, float b) { return new float[]{x + a * c - b * s, y + h, z + a * s + b * c}; }

    private float jit(float a) { return (r.nextFloat() * 2 - 1) * a; }

    private static float sin(double a) { return (float) Math.sin(a); }
    private static float cos(double a) { return (float) Math.cos(a); }

    /** La même matière, un peu plus claire ou plus sombre d'une pièce à l'autre. */
    private float[] shade(float[] k, float spread) { float f = 1 + jit(spread); return new float[]{k[0] * f, k[1] * f * (1 + jit(spread * .15f)), k[2] * f * (1 + jit(spread * .25f)), k[3]}; }

    private void vertex(float[] a, float nx, float ny, float nz, float[] k) {
        if (n + 10 > v.length) v = java.util.Arrays.copyOf(v, v.length * 2);
        v[n++] = a[0]; v[n++] = a[1]; v[n++] = a[2]; v[n++] = nx; v[n++] = ny; v[n++] = nz;
        float f = k[3] > 1.5f ? 1 : ao;
        v[n++] = k[0] * f; v[n++] = k[1] * f; v[n++] = k[2] * f; v[n++] = k[3];
    }

    private void tri(float[] a, float[] b, float[] d, float[] k) {
        float ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2], vx = d[0] - a[0], vy = d[1] - a[1], vz = d[2] - a[2];
        float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx, l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (l < 1e-9f) return;
        for (float[] q : new float[][]{a, b, d}) vertex(q, nx / l, ny / l, nz / l, k);
    }

    private void quad(float[] a, float[] b, float[] d, float[] e, float[] k) { tri(a, b, d, k); tri(a, d, e, k); }

    private void hull(float[][] q, float[] k) {
        for (int[] f : new int[][]{{0, 1, 2, 3}, {5, 4, 7, 6}, {4, 0, 3, 7}, {1, 5, 6, 2}, {3, 2, 6, 7}, {4, 5, 1, 0}}) quad(q[f[0]], q[f[1]], q[f[2]], q[f[3]], k);
    }

    /** Une planche ou une pierre : une boîte dont chaque coin a bougé de e. */
    private void box(float x0, float y0, float z0, float x1, float y1, float z1, float e, float[] k) {
        float[][] q = new float[8][];
        for (int i = 0; i < 8; i++) q[i] = p(((i & 3) == 1 || (i & 3) == 2 ? x1 : x0) + jit(e), ((i & 3) >= 2 ? y1 : y0) + jit(e), (i < 4 ? z0 : z1) + jit(e));
        hull(q, k);
    }

    /** Une pièce ronde d'un point à l'autre (repère local) : un peu torse, plus ou moins épaisse. bend : flèche en son milieu. */
    private void log(float[] a, float[] b, float r0, float r1, int sides, int segs, float bend, float[] k, boolean caps) {
        float dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2], l = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        dx /= l; dy /= l; dz /= l;
        float ux, uy, uz; // deux directions en travers
        if (Math.abs(dy) < .9f) { float m = (float) Math.hypot(dx, dz); ux = -dz / m; uy = 0; uz = dx / m; } else { ux = 1; uy = 0; uz = 0; }
        float wx = dy * uz - dz * uy, wy = dz * ux - dx * uz, wz = dx * uy - dy * ux;
        double ph = r.nextFloat() * 6.28, dir = r.nextFloat() * 6.28;
        float[][] ring = null, norm = null;
        for (int i = 0; i <= segs; i++) {
            float t = i / (float) segs, off = bend * (sin(Math.PI * t) + .35f * sin(ph + 7 * t) * sin(Math.PI * t)), rad = Flight.mix(r0, r1, t) * (1 + .05f * sin(ph + 11 * t));
            float ox = a[0] + dx * l * t + (ux * cos(dir) + wx * sin(dir)) * off, oy = a[1] + dy * l * t + (uy * cos(dir) + wy * sin(dir)) * off, oz = a[2] + dz * l * t + (uz * cos(dir) + wz * sin(dir)) * off;
            float[][] here = new float[sides][], hn = new float[sides][];
            for (int j = 0; j < sides; j++) {
                double g = j * 2 * Math.PI / sides;
                float ca = cos(g), sa = sin(g), nx = ux * ca + wx * sa, ny = uy * ca + wy * sa, nz = uz * ca + wz * sa;
                here[j] = p(ox + nx * rad, oy + ny * rad, oz + nz * rad);
                hn[j] = new float[]{nx * c - nz * s, ny, nx * s + nz * c};
            }
            if (ring != null) for (int j = 0; j < sides; j++) {
                int m = (j + 1) % sides;
                vertex(ring[j], norm[j][0], norm[j][1], norm[j][2], k); vertex(here[j], hn[j][0], hn[j][1], hn[j][2], k); vertex(here[m], hn[m][0], hn[m][1], hn[m][2], k);
                vertex(ring[j], norm[j][0], norm[j][1], norm[j][2], k); vertex(here[m], hn[m][0], hn[m][1], hn[m][2], k); vertex(ring[m], norm[m][0], norm[m][1], norm[m][2], k);
            }
            if (caps && (i == 0 || i == segs)) { float[] cut = {k[0] * 1.7f, k[1] * 1.8f, k[2] * 1.8f, k[3]}; for (int j = 1; j + 1 < sides; j++) tri(here[0], here[j], here[j + 1], cut); }
            ring = here; norm = hn;
        }
    }

    /** Une pierre ronde et cabossée. m : finesse ; dès 5, ses faces sont fondues, avec de la mousse dessus et le pied mouillé. */
    private void boulder(float cx, float cy, float cz, float rx, float ry, float rz, int m, float[] k) {
        double a = r.nextFloat() * 9, b = r.nextFloat() * 9;
        int w = m * 2;
        float[][] q = new float[(m + 1) * w][];
        for (int j = 0; j <= m; j++) for (int i = 0; i < w; i++) {
            double la = Math.PI * j / m, lo = 2 * Math.PI * i / w;
            float ox = sin(la) * cos(lo), oy = cos(la), oz = sin(la) * sin(lo), f = 1 + .16f * sin(ox * 3.1 + a) * cos(oz * 2.7 + b) + .10f * sin(oy * 5 + ox * 4 + b);
            if (m >= 5) { // des pans usés : la roche s'est fendue droit avant de s'arrondir
                f += .05f * sin(ox * 9 + a * 3) * sin(oy * 8 + b) + .035f * sin(oz * 13 + ox * 7 + a);
                for (int e = 0; e < 5; e++) { double u = a * (e + 1) * 2.3, h = Math.sin(b * (e + 2) * 1.7) * .6, g = Math.sqrt(1 - h * h); float d = (float) (ox * g * Math.cos(u) + oy * h + oz * g * Math.sin(u)); if (d * f > .78f) f = Flight.mix(f, .78f / d, .8f); }
            }
            q[j * w + i] = p(cx + ox * rx * f, cy + oy * ry * f, cz + oz * rz * f);
        }
        if (m < 5) {
            for (int j = 0; j < m; j++) for (int i = 0; i < w; i++) { int d = (i + 1) % w; quad(q[j * w + i], q[j * w + d], q[(j + 1) * w + d], q[(j + 1) * w + i], k); }
            return;
        }
        float[][] nn = new float[q.length][], col = new float[q.length][];
        for (int j = 0; j <= m; j++) for (int i = 0; i < w; i++) {
            float[] e = q[j * w + (i + 1) % w], f = q[j * w + (i + w - 1) % w], g = q[Math.min(m, j + 1) * w + i], h = q[Math.max(0, j - 1) * w + i], o = q[j * w + i];
            float ux = e[0] - f[0], uy = e[1] - f[1], uz = e[2] - f[2], vx = g[0] - h[0], vy = g[1] - h[1], vz = g[2] - h[2], nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx, l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            nn[j * w + i] = l < 1e-9f ? new float[]{0, j == 0 ? 1 : -1, 0} : new float[]{nx / l, ny / l, nz / l};
            if (nn[j * w + i][0] * (o[0] - q[0][0]) + nn[j * w + i][2] * (o[2] - q[0][2]) + nn[j * w + i][1] * (o[1] - (q[0][1] + q[m * w][1]) / 2) < 0) for (int t = 0; t < 3; t++) nn[j * w + i][t] *= -1;
            float moss = Flight.smooth(.55f, .95f, nn[j * w + i][1] + .5f * sin(o[0] * 5 + a) * sin(o[2] * 4 + b)) * .7f * Flight.smooth(.1f, .5f, o[1] - lake), wet = 1 - .55f * Flight.smooth(.16f, .02f, o[1] - lake);
            col[j * w + i] = new float[]{Flight.mix(k[0], .070f, moss) * wet, Flight.mix(k[1], .082f, moss) * wet, Flight.mix(k[2], .030f, moss) * wet, k[3]};
        }
        for (int j = 0; j < m; j++) for (int i = 0; i < w; i++) {
            int d = (i + 1) % w;
            for (int t : new int[]{j * w + i, j * w + d, (j + 1) * w + d, j * w + i, (j + 1) * w + d, (j + 1) * w + i}) vertex(q[t], nn[t][0], nn[t][1], nn[t][2], col[t]);
        }
    }

    /** Un tronc de cône à seize pans, lisse. */
    private void cone(float y0, float r0, float y1, float r1, float[] k) {
        float up = (r0 - r1) / Math.max(.01f, (float) Math.hypot(y1 - y0, r0 - r1)), out = (float) Math.sqrt(Math.max(0, 1 - up * up));
        for (int i = 0; i < 16; i++) {
            double a = i * Math.PI / 8, b = (i + 1) * Math.PI / 8;
            float[] q = p(r0 * cos(a), y0, r0 * sin(a)), t = p(r0 * cos(b), y0, r0 * sin(b)), d = p(r1 * cos(b), y1, r1 * sin(b)), e = p(r1 * cos(a), y1, r1 * sin(a));
            float ax = (cos(a) * c - sin(a) * s) * out, az = (cos(a) * s + sin(a) * c) * out, bx = (cos(b) * c - sin(b) * s) * out, bz = (cos(b) * s + sin(b) * c) * out;
            vertex(q, ax, up, az, k); vertex(t, bx, up, bz, k); vertex(d, bx, up, bz, k); vertex(q, ax, up, az, k); vertex(d, bx, up, bz, k); vertex(e, ax, up, az, k);
        }
    }

    // ------------------------------------------------------------------ un chalet

    /** house : x, altitude, z, largeur, angle ; la façade regarde vers +x. */
    void house(float[] house) {
        float w = house[3], hx = w * .62f, hz = w * .5f;
        place(house[0], ground.at(house[0], house[2]) - .4f, house[2], house[4]);
        plots.add(new float[]{x, z, c, s, hx, hz});
        int from = n;
        int[] part = new int[4];
        chalet(w, hx, hz, true);
        part[0] = from / 10; part[1] = (n - from) / 10;
        from = n;
        chalet(w, hx, hz, false);
        part[2] = from / 10; part[3] = (n - from) / 10;
        parts.add(part);
    }

    private void chalet(float w, float hx, float hz, boolean fine) {
        float base = 1.35f, top = w * .62f, rise = w * .40f, over = w * .17f, rad = .185f, step = .335f;
        // le soubassement : des pierres jointes, aucune pareille
        if (fine) {
            box(-hx + .1f, -3, -hz + .1f, hx - .1f, base, hz - .1f, 0, shade(ROCK, 0));
            for (int side = 0; side < 4; side++) {
                float len = side < 2 ? hx : hz, deep = side < 2 ? hz : hx;
                for (int row = 0; row < 5; row++) for (float a = -len + jit(.2f); a < len; ) {
                    float l = .42f + r.nextFloat() * .5f, h = .36f, m = Math.min(len + .05f, a + l) - a, cy = -.15f + row * .33f, o = deep + .02f;
                    ao = .60f + .09f * row;
                    if (m > .15f) { if (side < 2) boulder(a + m / 2, cy, side == 0 ? o : -o, m * .56f, h * .58f, .17f, 3, shade(ROCK, .30f)); else boulder(side == 2 ? o : -o, cy, a + m / 2, .17f, h * .58f, m * .56f, 3, shade(ROCK, .30f)); }
                    a += l;
                }
            }
        } else box(-hx, -3, -hz, hx, base, hz, 0, ROCK);
        ao = 1;
        // les murs : des rondins croisés aux angles
        int rows = Math.round((top - base) / step), sides = fine ? 8 : 5, segs = fine ? 5 : 1;
        for (int i = 0; i < rows + 20; i++) {
            float h = base + rad + i * step, q = h + step / 2, room = top + rise - .25f;
            boolean gable = h > top;
            ao = Math.min(1, .62f + .13f * i) * (gable ? .62f : Math.min(1, .52f + .16f * (rows - i)));
            float half = gable ? hz * (1 - (h - top) / rise) : hz + .38f;
            if (h < room && half > .3f) for (int e = -1; e <= 1; e += 2) log(new float[]{e * hx, h, -half + jit(.09f)}, new float[]{e * hx, h + jit(.02f), half + jit(.09f)}, rad * (1 + jit(.08f)), rad * (1 + jit(.08f)), sides, segs, fine ? .035f : 0, shade(LOG, .20f), true);
            if (!gable && q < top + .1f) for (int e = -1; e <= 1; e += 2) log(new float[]{-hx - .38f + jit(.09f), q, e * hz}, new float[]{hx + .38f + jit(.09f), q, e * hz}, rad * (1 + jit(.08f)), rad * (1 + jit(.08f)), sides, segs, fine ? .035f : 0, shade(LOG, .20f), true);
        }
        ao = 1;
        roof(hx, hz, top, rise, over, fine);
        chimney(-w * .07f, -w * .20f, top - .4f, top + rise + 1.15f, fine);
        if (fine) chimneys.add(p(-w * .07f, top + rise + 1.45f, -w * .20f));
        balcony(hx, hz, top * .5f, fine);
        openings(w, hx, hz, top, rise, base, fine);
        if (!fine) return;
        float[] l = p(hx + 4, 2.4f, 0);
        lamps.add(new float[]{l[0], l[1], l[2], w * .16f});
        // le bois rentré pour l'hiver, contre le mur, à l'abri du toit
        for (int row = 0; row < 7; row++) for (int i = 0; i < 17 - row % 2; i++) {
            float q = .115f + r.nextFloat() * .025f, a = -hx * .82f + i * .245f + row % 2 * .12f, h = .55f + row * .215f, deep = hz + .28f;
            ao = .55f + .06f * row;
            log(new float[]{a + jit(.02f), h, -deep}, new float[]{a + jit(.04f), h + jit(.02f), -deep - .55f + jit(.06f)}, q, q * .96f, 7, 1, 0, shade(GREY, .30f), true);
        }
        ao = 1;
        // l'auvent, le banc et les marches de l'entrée
        for (int i = 0; i < 3; i++) box(hx + .1f + i * .02f, .0f, -.95f - i * .12f, hx + .62f + (2 - i) * .42f, .42f + i * .28f, .95f + i * .1f, .05f, shade(ROCK, .15f));
        box(hx + .30f, .95f, -hz * .92f, hx + .72f, 1.03f, -hz * .35f, .03f, shade(GREY, .1f));
        for (int e = 0; e < 2; e++) log(new float[]{hx + .5f, .1f, -hz * (.86f - .42f * e)}, new float[]{hx + .5f, .96f, -hz * (.86f - .42f * e)}, .09f, .08f, 7, 1, 0, BEAM, false);
    }

    /** Deux pans de bardeaux posés un à un ; le faîtage a fléchi avec les hivers. */
    private void roof(float hx, float hz, float top, float rise, float over, boolean fine) {
        float a = -hx - over, b = hx + over * 1.35f, low = top - over * rise / hz + .22f, high = top + rise + .30f;
        int rows = fine ? 15 : 1;
        for (int e = -1; e <= 1; e += 2) {
            float edge = e * (hz + over);
            for (int i = 0; i < rows; i++) {
                float t0 = i / (float) rows, t1 = Math.min(1, (i + 1.35f) / rows);
                for (float q = a + (fine ? -r.nextFloat() * .3f : 0); q < b; ) {
                    float l = fine ? .26f + r.nextFloat() * .30f : b - a, m = Math.min(b + jit(.03f), q + l - .015f), g = Math.max(a + jit(.03f), q), lift = fine ? .035f + r.nextFloat() * .045f : 0, drop = fine ? jit(.014f) : 0;
                    float[] k = shade(ROOF, fine ? .34f : 0);
                    float[] p0 = tile(g, t0 + drop, edge, low, high, a, b, lift + .05f), p1 = tile(m, t0 + drop, edge, low, high, a, b, lift + .05f + (fine ? jit(.012f) : 0)), p2 = tile(m, t1, edge, low, high, a, b, 0), p3 = tile(g, t1, edge, low, high, a, b, 0);
                    quad(p0, p1, p2, p3, k);
                    float[] under0 = {p0[0], p0[1] - .07f, p0[2]}, under1 = {p1[0], p1[1] - .07f, p1[2]};
                    quad(under0, under1, p1, p0, new float[]{k[0] * .6f, k[1] * .6f, k[2] * .6f, k[3]});
                    q += l;
                }
            }
            ao = .55f; // le dessous et ses chevrons
            int cells = fine ? 8 : 1;
            for (int i = 0; i < cells; i++) {
                float g = Flight.mix(a, b, i / (float) cells), m = Flight.mix(a, b, (i + 1f) / cells);
                quad(tile(g, 0, edge, low, high, a, b, -.10f), tile(m, 0, edge, low, high, a, b, -.10f), tile(m, 1, edge, low, high, a, b, -.10f), tile(g, 1, edge, low, high, a, b, -.10f), BEAM);
            }
            if (fine) for (float q = a + .25f; q < b; q += .78f) beam(q, -.02f, 1, edge, low, high, a, b, .075f, .17f, BEAM);
            ao = 1;
            beam(b, -.03f, 1.01f, edge, low, high, a, b, .06f, .30f, shade(LOG, .1f)); // planches de rive
            beam(a, -.03f, 1.01f, edge, low, high, a, b, .06f, .30f, shade(LOG, .1f));
        }
        if (!fine) return;
        for (int i = 0; i < 13; i++) { // le faîtage : une file de demi-rondins
            float g = Flight.mix(a, b, i / 13f), m = Flight.mix(a, b, (i + 1.06f) / 13);
            log(new float[]{g, high + .06f - sag(g, a, b) + jit(.015f), jit(.02f)}, new float[]{m, high + .06f - sag(m, a, b) + jit(.015f), jit(.02f)}, .13f, .125f, 7, 1, 0, shade(ROOF, .25f), true);
        }
    }

    private static float sag(float q, float a, float b) { return .26f * sin(Math.PI * (q - a) / (b - a)); }

    /** Un point du toit : q le long du faîte, t de l'égout (0) au faîte (1). Les pans se creusent un peu. */
    private float[] tile(float q, float t, float edge, float low, float high, float a, float b, float lift) {
        return p(q, Flight.mix(low, high, t) - sag(q, a, b) * (.35f + .65f * t) - .20f * sin(Math.PI * Math.max(0, Math.min(1, t))) + lift, edge * (1 - t));
    }

    /** Une pièce de charpente qui suit la pente. */
    private void beam(float q, float t0, float t1, float edge, float low, float high, float a, float b, float w, float h, float[] k) {
        for (int i = 0; i < 4; i++) {
            float u = Flight.mix(t0, t1, i / 4f), o = Flight.mix(t0, t1, (i + 1) / 4f);
            hull(new float[][]{tile(q - w, u, edge, low, high, a, b, -.08f - h), tile(q - w, o, edge, low, high, a, b, -.08f - h), tile(q - w, o, edge, low, high, a, b, .02f), tile(q - w, u, edge, low, high, a, b, .02f),
                    tile(q + w, u, edge, low, high, a, b, -.08f - h), tile(q + w, o, edge, low, high, a, b, -.08f - h), tile(q + w, o, edge, low, high, a, b, .02f), tile(q + w, u, edge, low, high, a, b, .02f)}, k);
        }
    }

    private void chimney(float cx, float cz, float y0, float y1, boolean fine) {
        box(cx - .48f, y0, cz - .48f, cx + .48f, y1, cz + .48f, 0, ROCK);
        if (!fine) return;
        for (float h = y0; h < y1 - .1f; h += .27f) for (int side = 0; side < 4; side++) for (int i = 0; i < 2; i++) {
            float q = -.26f + .52f * i + jit(.05f), o = .47f;
            boardStone(cx + (side == 0 ? o : side == 1 ? -o : q), h + jit(.02f), cz + (side == 2 ? o : side == 3 ? -o : q), side < 2);
        }
        box(cx - .66f, y1, cz - .66f, cx + .66f, y1 + .13f, cz + .66f, .03f, shade(ROCK, .1f));
        for (int i = 0; i < 4; i++) box(cx + (i % 2 == 0 ? -.5f : .3f), y1 + .13f, cz + (i < 2 ? -.5f : .3f), cx + (i % 2 == 0 ? -.3f : .5f), y1 + .42f, cz + (i < 2 ? -.3f : .5f), .02f, ROCK);
        box(cx - .62f, y1 + .42f, cz - .62f, cx + .62f, y1 + .52f, cz + .62f, .04f, shade(ROCK, .1f));
    }

    private void boardStone(float a, float h, float b, boolean alongZ) { boulder(a, h, b, alongZ ? .12f : .30f, .155f, alongZ ? .30f : .12f, 3, shade(ROCK, .30f)); }

    private void balcony(float hx, float hz, float h, boolean fine) {
        float a = hx + .15f, b = hx + 1.55f, l = hz + .25f;
        if (!fine) { box(hx, h, -l, b, h + .16f, l, 0, BEAM); box(b - .1f, h + .95f, -l, b, h + 1.05f, l, 0, LOG); return; }
        for (float q = a; q < b; q += .235f) box(q, h + jit(.012f), -l + jit(.06f), q + .215f, h + .07f, l + jit(.06f), .008f, shade(GREY, .22f));
        for (int i = 0; i < 6; i++) { // solives rondes et leurs jambes de force
            float q = Flight.mix(-l + .2f, l - .2f, i / 5f);
            log(new float[]{hx - .1f, h - .10f, q}, new float[]{b + .22f, h - .10f + jit(.02f), q + jit(.03f)}, .11f, .10f, 7, 2, .015f, shade(BEAM, .15f), true);
            if (i % 5 == 0 || i == 2 || i == 3) log(new float[]{hx + .1f, h - 1.15f, q}, new float[]{b - .1f, h - .14f, q}, .085f, .08f, 7, 4, .06f, shade(BEAM, .15f), false);
        }
        for (int i = 0; i <= 26; i++) { // balustres tournés
            float q = Flight.mix(-l, l, i / 26f), rail = b - .06f;
            boolean post = i % 13 == 0;
            log(new float[]{rail, h + .05f, q}, new float[]{rail + jit(.012f), h + .5f, q + jit(.015f)}, post ? .085f : .034f, post ? .08f : .060f, 6, 2, 0, shade(LOG, .2f), false);
            log(new float[]{rail, h + .5f, q}, new float[]{rail + jit(.012f), h + (post ? 1.16f : 1), q + jit(.012f)}, post ? .08f : .060f, post ? .085f : .034f, 6, 2, 0, shade(LOG, .2f), post);
        }
        log(new float[]{b - .06f, h + 1.04f, -l - .15f}, new float[]{b - .06f, h + 1.04f, l + .15f}, .072f, .066f, 7, 8, .03f, shade(LOG, .1f), true);
        log(new float[]{b - .06f, h + .14f, -l}, new float[]{b - .06f, h + .14f, l}, .045f, .045f, 6, 4, .015f, shade(LOG, .1f), false);
        for (int e = -1; e <= 1; e += 2) { log(new float[]{hx, h + 1.02f, e * l}, new float[]{b, h + 1.04f, e * l}, .06f, .06f, 7, 2, .012f, LOG, false); for (int i = 1; i < 5; i++) log(new float[]{hx + i * .3f, h + .05f, e * l}, new float[]{hx + i * .3f, h + 1, e * l}, .04f, .045f, 6, 1, 0, shade(LOG, .2f), false); }
        // des géraniums sous la main courante
        for (int e = -1; e <= 1; e += 2) {
            box(b + .02f, h + .72f, e * l * .5f - 1.05f, b + .30f, h + .94f, e * l * .5f + 1.05f, .015f, shade(BEAM, .1f));
            for (int i = 0; i < 26; i++) { float q = e * l * .5f + jit(1), o = .07f + r.nextFloat() * .07f; boulder(b + .17f + jit(.12f), h + .98f + jit(.09f) - (i % 4 == 0 ? .16f : 0), q, o, o * .85f, o, 3, shade(i % 5 < 2 ? BLOOM : LEAF, .3f)); }
        }
    }

    private void openings(float w, float hx, float hz, float top, float rise, float base, boolean fine) {
        float u = w * .125f, f = hx + .20f, up = top * .5f + .42f;
        window(f, base + .55f, -hz * .60f, u * 1.05f, u * 1.05f, 1, true, fine);
        window(f, base + .55f, hz * .60f, u * 1.05f, u * 1.05f, .85f, true, fine);
        window(f, up, -hz * .52f, u, u * 1.25f, .8f, true, fine);
        window(f, up, hz * .52f, u, u * 1.25f, 1, true, fine);
        window(f, up, 0, u * .95f, u * 1.6f, .9f, false, fine);
        window(f, top + rise * .20f, 0, u * .72f, u * .72f, .7f, false, fine);
        // la porte, en planches, sous sa lanterne
        if (fine) {
            for (int i = 0; i < 5; i++) box(f - .06f, .85f, -.52f + i * .208f, f + .03f, 2.62f + .10f * sin(Math.PI * (i + .5f) / 5), -.52f + i * .208f + .196f, .006f, shade(SHUTTER, .15f));
            for (int e = -1; e <= 1; e += 2) log(new float[]{f, .7f, e * .62f}, new float[]{f, 2.72f, e * .60f}, .09f, .085f, 7, 3, .02f, shade(BEAM, .1f), false);
            log(new float[]{f, 2.76f, -.80f}, new float[]{f, 2.78f, .80f}, .10f, .10f, 7, 3, .03f, shade(BEAM, .1f), true);
            box(f + .10f, 2.30f, .80f, f + .26f, 2.54f, .96f, 0, new float[]{1, .55f, .2f, 2.5f});
        }
        // deux fenêtres sur le côté, vers le sud
        for (int i = 0; i < 2; i++) side(i == 0 ? -hx * .45f : hx * .40f, base + .6f, hz + .20f, u, u * 1.1f, fine);
    }

    /** Une fenêtre à quatre carreaux, son cadre, ses volets ouverts ; k : force de la lampe derrière. */
    private void window(float a, float h, float b, float w, float t, float k, boolean shutters, boolean fine) {
        float e = .04f, d = fine ? .010f : 0, m = w / 2;
        for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) {
            float q = b + (i == 0 ? -m : .03f), g = b + (i == 0 ? -.03f : m), o = h + j * t * .52f, l = o + t * .48f;
            quad(p(a, o, q), p(a, o, g), p(a, l, g), p(a, l, q), new float[]{k * (1 + (j == 0 ? -.10f : .08f)), .5f * k, .17f * k, 2 + j * .35f});
        }
        box(a - .1f, h - .10f, b - m - .10f, a + .07f, h + t + .10f, b - m, d, FRAME); box(a - .1f, h - .10f, b + m, a + .07f, h + t + .10f, b + m + .10f, d, FRAME);
        box(a - .1f, h + t, b - m - .14f, a + .09f, h + t + .13f, b + m + .14f, d, FRAME); box(a - .1f, h - .12f, b - m - .16f, a + .15f, h, b + m + .16f, d, FRAME);
        if (fine) { box(a, h, b - .03f, a + .05f, h + t, b + .03f, .003f, FRAME); box(a, h + t * .48f, b - m, a + .05f, h + t * .52f, b + m, .003f, FRAME); }
        if (shutters) for (int i = -1; i <= 1; i += 2) {
            float q = b + i * (m + .12f), l = i * m * .92f;
            if (!fine) { box(a - .02f, h - .04f, Math.min(q, q + l), a + .05f, h + t + .04f, Math.max(q, q + l), 0, SHUTTER); continue; }
            for (int j = 0; j < 3; j++) { float g = q + l * j / 3, o = q + l * (j + .94f) / 3; box(a - .02f, h - .05f + jit(.015f), Math.min(g, o), a + .045f, h + t + .05f + jit(.015f), Math.max(g, o), .005f, shade(SHUTTER, .16f)); }
            for (int j = 0; j < 2; j++) { float g = h + t * (.18f + .60f * j); box(a + .04f, g, Math.min(q, q + l), a + .075f, g + .09f, Math.max(q, q + l), .006f, shade(SHUTTER, .1f)); }
        }
        if (!fine) return;
        float[] g = p(a + .24f, h + t * .5f, b);
        windows.add(new float[]{g[0], g[1], g[2], w * 5.2f, .30f * k, .125f * k, .035f * k});
    }

    private void side(float a, float h, float b, float w, float t, boolean fine) {
        float m = w / 2, d = fine ? .010f : 0;
        quad(p(a - m, h, b), p(a + m, h, b), p(a + m, h + t, b), p(a - m, h + t, b), new float[]{1, .5f, .17f, 2.1f});
        box(a - m - .1f, h - .1f, b - .1f, a - m, h + t + .1f, b + .07f, d, FRAME); box(a + m, h - .1f, b - .1f, a + m + .1f, h + t + .1f, b + .07f, d, FRAME);
        box(a - m - .14f, h + t, b - .1f, a + m + .14f, h + t + .12f, b + .09f, d, FRAME); box(a - m - .16f, h - .12f, b - .1f, a + m + .16f, h, b + .14f, d, FRAME);
        box(a - .03f, h, b, a + .03f, h + t, b + .05f, 0, FRAME); box(a - m, h + t * .48f, b, a + m, h + t * .53f, b + .05f, 0, FRAME);
        if (!fine) return;
        float[] g = p(a, h + t * .5f, b + .25f);
        windows.add(new float[]{g[0], g[1], g[2], w * 5, .26f, .11f, .03f});
    }

    // ------------------------------------------------------------------ la rive

    /** Le ponton, dans l'axe du grand chalet : planches inégales, pieux penchés. La mouette se pose sur le dernier. */
    void shore(float ax, float az, float bx, float bz) {
        shore[0] = n / 10;
        float l = (float) Math.hypot(bx - ax, bz - az), deck = lake + 1.05f;
        place(ax, deck, az, (float) Math.atan2(bz - az, bx - ax));
        for (int e = -1; e <= 1; e += 2) for (int i = 0; i < 4; i++) log(new float[]{l * i / 4 - .2f, -.13f, e * .72f + jit(.05f)}, new float[]{l * (i + 1) / 4 + .2f, -.13f + jit(.03f), e * .72f + jit(.05f)}, .11f, .10f, 8, 4, .04f, shade(PILE, .15f), true);
        for (float q = -.4f; q < l; ) {
            float w = .20f + r.nextFloat() * .13f, turn = jit(.022f), h = jit(.012f) + .018f * sin(q * .8f), out = 1.12f + jit(.09f), in = -1.12f + jit(.09f);
            float[][] k = new float[8][];
            for (int i = 0; i < 8; i++) { boolean far = (i & 3) == 1 || (i & 3) == 2; float b = i < 4 ? in : out; k[i] = p(q + (far ? w : 0) + b * turn, h + ((i & 3) >= 2 ? .065f + jit(.006f) : 0), b); }
            hull(k, shade(GREY, .26f));
            q += w + .014f + r.nextFloat() * .020f;
        }
        int m = 6;
        for (int i = 0; i <= m; i++) for (int e = -1; e <= 1; e += 2) {
            if (i == m && e == 1) continue;
            float q = 1.4f + (l - 1.6f) * i / m + jit(.12f), h = i == m ? 1.0f : .22f + r.nextFloat() * .55f;
            log(new float[]{q + jit(.10f), -7, e * 1.25f + jit(.12f)}, new float[]{q + jit(.05f), h, e * (1.24f + jit(.03f))}, .165f, .135f + r.nextFloat() * .02f, 11, 8, .05f, shade(PILE, .20f), true);
        }
        log(new float[]{l - .50f, -7, 1.42f}, new float[]{l - .50f, 1.25f, 1.35f}, .175f, .155f, 14, 9, .035f, shade(PILE, .1f), true); // le perchoir
        for (int i = 0; i < 5; i++) coil(l - .50f, .28f + i * .055f, 1.355f, .185f);
        // la lanterne
        float at = l * .45f;
        log(new float[]{at, -.2f, -1.36f}, new float[]{at + .04f, 2.35f, -1.32f}, .065f, .05f, 8, 5, .035f, BEAM, false);
        log(new float[]{at, 2.25f, -1.34f}, new float[]{at, 2.42f, -.95f}, .028f, .024f, 6, 3, .04f, DARK, false);
        box(at - .10f, 1.98f, -1.06f, at + .10f, 2.26f, -.86f, .004f, new float[]{1, .55f, .2f, 2.6f});
        box(at - .14f, 2.26f, -1.10f, at + .14f, 2.32f, -.82f, .006f, DARK); box(at - .12f, 1.94f, -1.08f, at + .12f, 1.98f, -.84f, .004f, DARK);
        float[] q = p(at, 2.1f, -.96f);
        lamps.add(new float[]{q[0], q[1], q[2], 1.1f});
        windows.add(new float[]{q[0], q[1], q[2], 3.2f, .5f, .23f, .07f});
        barque(l * .62f, 2.55f);
        // rochers, galets et roseaux le long de l'eau, et le sentier qui monte à la porte
        place(0, 0, 0, 0);
        for (int i = 0; i < 640; i++) {
            float pz = 1360 + r.nextFloat() * 220, px = 1200;
            while (px < 1300 && ground.at(px, pz) > lake + .15f) px += .5f;
            if (px >= 1299 || Math.abs(pz - az) < 2.4f) continue;
            float big = r.nextFloat(), size = .07f + .16f * big + (float) Math.pow(big, 14) * 1.0f;
            px += jit(1.6f) - .2f;
            boulder(px, Math.max(lake - .3f, ground.at(px, pz)) + size * .12f, pz, size * (1 + r.nextFloat() * .7f), size * (.55f + r.nextFloat() * .3f), size * (1 + r.nextFloat() * .6f), size > .5f ? 11 : size > .22f ? 7 : 5, shade(ROCK, .28f));
        }
        for (int i = 0; i < 1500; i++) {
            float pz = 1360 + r.nextFloat() * 220, clump = sin(pz * .21) + sin(pz * .083 + 2), px = 1200;
            if (clump < .35f || Math.abs(pz - az) < 5) continue;
            while (px < 1300 && ground.at(px, pz) > lake + .05f) px += .5f;
            if (px >= 1299) continue;
            px += jit(.9f) + .4f;
            float h = .5f + r.nextFloat() * .9f, lean = jit(.35f), lean2 = jit(.35f), w = .013f;
            float[] k = shade(REED, .3f), a = p(px - w, lake - .4f, pz), b = p(px + w, lake - .4f, pz), d = p(px + lean * .45f + w * .7f, lake + h * .6f, pz + lean2 * .45f), e = p(px + lean * .45f - w * .7f, lake + h * .6f, pz + lean2 * .45f), t = p(px + lean, lake + h, pz + lean2);
            quad(a, b, d, e, k); tri(e, d, t, k);
        }
        // le pré : des touffes d'herbe plus hautes que le reste, par endroits fleuries
        for (int i = 0; i < 5200; i++) {
            float px = 1196 + r.nextFloat() * 45, pz = 1405 + r.nextFloat() * 125, h = ground.at(px, pz), clump = sin(px * .31 + pz * .17) + sin(pz * .43 - px * .11);
            if (h < lake + .9f || clump < -.5f + jit(.8f) || onPath(px, pz)) continue;
            float[] green = shade(MEADOW, .35f);
            for (int b = 0; b < 3; b++) {
                double a = r.nextFloat() * 6.28;
                float tall = .16f + r.nextFloat() * .26f, lean = .05f + r.nextFloat() * .16f, w = .012f;
                for (float[] o : new float[][]{p(px - w * sin(a), h - .03f, pz + w * cos(a)), p(px + w * sin(a), h - .03f, pz - w * cos(a)), p(px + lean * cos(a), h + tall, pz + lean * sin(a))}) vertex(o, 0, 1, 0, green); // éclairée comme le pré
            }
            if (i % 7 == 0) boulder(px + jit(.1f), h + .26f + r.nextFloat() * .10f, pz + jit(.1f), .030f, .022f, .030f, 2, shade(i % 3 == 0 ? BLOOM : i % 3 == 1 ? CHALK : FRAME, .2f));
        }
        for (int i = 0; i < 26; i++) {
            float t = i / 25f, px = Flight.mix(1226.5f, 1237.6f, t), pz = Flight.mix(1455.2f, 1460.8f, t) + .5f * sin(t * 6) + (i % 2 == 0 ? .32f : -.32f);
            boulder(px + jit(.1f), ground.at(px, pz) + .01f, pz, .38f + jit(.08f), .07f, .32f + jit(.08f), 4, shade(ROCK, .20f));
        }
        shore[1] = n / 10 - shore[0];
    }

    /** Sur le sentier ou sous une maison : là, rien ne pousse. */
    private boolean onPath(float px, float pz) {
        if (px > 1225 && Math.abs(pz - Flight.mix(1455, 1461, (px - 1226) / 12)) < 1.1f) return true;
        for (float[] h : plots) if (Math.hypot(px - h[0], pz - h[1]) < Math.hypot(h[4], h[5]) + .4) return true;
        return false;
    }

    /** Un tour de corde. */
    private void coil(float cx, float h, float cz, float rad) {
        float[] k = shade(new float[]{.20f, .16f, .10f, WOOD}, .1f);
        for (int i = 0; i < 12; i++) { double a = i * Math.PI / 6, b = (i + 1) * Math.PI / 6; log(new float[]{cx + rad * cos(a), h + i * .0045f, cz + rad * sin(a)}, new float[]{cx + rad * cos(b), h + (i + 1) * .0045f, cz + rad * sin(b)}, .028f, .028f, 5, 1, 0, k, false); }
    }

    /** Une barque amarrée, qui montre ses bordés. */
    private void barque(float at, float side) {
        int m = 14, rows = 6;
        float[][][] q = new float[2][(m + 1) * (rows + 1)][];
        for (int skin = 0; skin < 2; skin++) for (int i = 0; i <= m; i++) for (int j = 0; j <= rows; j++) {
            float t = i / (float) m * 2 - 1, u = j / (float) rows * 2 - 1, wide = .74f * (float) Math.pow(1 - Math.pow(Math.abs(t), 2.6), .6), in = skin * .045f, h = -.98f + .34f * (float) Math.pow(Math.abs(u), 1.7) * (1.35f + .55f * t * t) + .22f * t * t * t * t + in;
            q[skin][i * (rows + 1) + j] = p(at + t * 2.1f * (1 - in), h, side + u * (wide - in));
        }
        for (int skin = 0; skin < 2; skin++) for (int j = 0; j < rows; j++) { float[] k = shade(skin == 0 ? SHUTTER : LOG, .22f); for (int i = 0; i < m; i++) { int a = i * (rows + 1) + j; quad(q[skin][a], q[skin][a + rows + 1], q[skin][a + rows + 2], q[skin][a + 1], k); } }
        for (int i = -1; i <= 1; i++) box(at + i * .95f - .12f, -.62f, side - .60f + Math.abs(i) * .12f, at + i * .95f + .12f, -.57f, side + .60f - Math.abs(i) * .12f, .008f, shade(GREY, .1f));
        log(new float[]{at - 1.2f, -.50f, side - .2f}, new float[]{at + 1.3f, -.46f, side + .12f}, .025f, .025f, 6, 2, .01f, GREY, true);
        log(new float[]{at - 1.95f, -.42f, side}, new float[]{at - 2.2f, .12f, 1.3f}, .02f, .02f, 5, 5, -.12f, new float[]{.20f, .16f, .10f, WOOD}, false);
    }

    /** Le phare du cap et la maison du gardien. */
    void lighthouse(float px, float py, float pz) {
        tower[0] = n / 10;
        place(px, py - 1.5f, pz, .4f);
        cone(0, 3.4f, 2.2f, 3.2f, ROCK);
        for (int i = 0; i < 60; i++) { double a = r.nextFloat() * 6.28; float h = r.nextFloat() * 2.1f; boulder(3.25f * cos(a), h, 3.25f * sin(a), .4f, .24f, .4f, 3, shade(ROCK, .25f)); }
        cone(2.2f, 2.55f, 4.6f, 2.32f, CHALK); cone(4.6f, 2.32f, 7, 2.15f, CHALK); cone(7, 2.15f, 10, 1.95f, RED); cone(10, 1.95f, 14.5f, 1.65f, CHALK);
        cone(14.2f, 1.7f, 14.5f, 2.5f, DARK); cone(14.5f, 2.5f, 14.7f, 2.5f, DARK); cone(14.7f, 2.5f, 14.71f, 0, DARK); cone(14.7f, 1.15f, 17, 1.15f, new float[]{1, .62f, .28f, 2.2f}); cone(17, 1.6f, 17.9f, .9f, RED); cone(17.9f, .9f, 18.6f, .05f, RED);
        for (int i = 0; i < 16; i++) { double a = i * Math.PI / 8, b = a + Math.PI / 8; log(new float[]{2.4f * cos(a), 14.7f, 2.4f * sin(a)}, new float[]{2.4f * cos(a), 15.7f, 2.4f * sin(a)}, .035f, .035f, 5, 1, 0, DARK, false); log(new float[]{2.4f * cos(a), 15.7f, 2.4f * sin(a)}, new float[]{2.4f * cos(b), 15.7f, 2.4f * sin(b)}, .04f, .04f, 5, 1, 0, DARK, false); if (i % 4 == 0) log(new float[]{1.15f * cos(a), 14.7f, 1.15f * sin(a)}, new float[]{1.15f * cos(a), 17, 1.15f * sin(a)}, .05f, .05f, 5, 1, 0, DARK, false); }
        box(3, 0, -3.2f, 10, 4, 3.2f, .06f, CHALK);
        for (int e = -1; e <= 1; e += 2) tri(p(6.5f + e * 3.5f, 4, -3.2f), p(6.5f + e * 3.5f, 4, 3.2f), p(6.5f + e * 3.5f, 6.3f, 0), CHALK);
        for (int e = -1; e <= 1; e += 2) for (int i = 0; i < 9; i++) for (float q = 2.5f; q < 10.5f; q += .5f) {
            float t = i / 9f, o = Math.min(1, (i + 1.3f) / 9), l = .05f + r.nextFloat() * .04f;
            quad(p(q, 3.85f + 2.6f * t + l, e * 3.75f * (1 - t)), p(q + .48f, 3.85f + 2.6f * t + l, e * 3.75f * (1 - t)), p(q + .48f, 3.85f + 2.6f * o, e * 3.75f * (1 - o)), p(q, 3.85f + 2.6f * o, e * 3.75f * (1 - o)), shade(RED, .25f));
        }
        beacon = p(0, 16, 0);
        tower[1] = n / 10 - tower[0];
    }

    /** Le sapin des fêtes, dessiné à part : il n'est là qu'en décembre. */
    void feast(float px, float pz, float tall) {
        feast[0] = n / 10;
        place(px, ground.at(px, pz) - .2f, pz, 0);
        cone(0, .18f, tall * .2f, .16f, DARK);
        for (int i = 0; i < 1100; i++) { // des branches, une à une
            float t = (float) Math.pow((i + .5f) / 1100, .62), len = tall * (.04f + .225f * t) * (.8f + r.nextFloat() * .3f), h = tall * (1 - .88f * t);
            double a = i * 2.39996;
            ao = .75f + r.nextFloat() * .5f;
            for (int q = 0; q < 3; q++) { // un rameau : trois plumes d'aiguilles
                double g = a + (q - 1) * .30; float l = len * (q == 1 ? 1 : .74f), w = .05f + l * .06f, d = l * .34f;
                float[] tip = p(l * cos(g), h - d, l * sin(g)), in = p(0, h, 0), e = p(l * .55f * cos(g) - w * sin(g), h - d * .62f, l * .55f * sin(g) + w * cos(g)), f = p(l * .55f * cos(g) + w * sin(g), h - d * .62f, l * .55f * sin(g) - w * cos(g));
                quad(in, e, tip, f, shade(FIR, .2f));
            }
        }
        ao = 1;
        feast[1] = n / 10 - feast[0];
    }
}
