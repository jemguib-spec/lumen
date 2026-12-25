// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

/**
 * Le vol au-dessus du monde Lumen : où sont la caméra et les mouettes à chaque instant. Une boucle d'environ
 * quinze minutes, sans début ni fin ; une mouette se pose sur le ponton devant les chalets, y reste un moment,
 * puis repart. Tout découle de deux horloges : le trajet (0 à lap) et le temps qui passe (battements, balancements).
 * Java pur, testé. Le tracé vient de tools/monde.py (vol.bin, plan.txt).
 */
final class Flight {
    /** Vitesse de croisière en m/s, freinage et envol en secondes, instant où l'oiseau se pose, durée de la pause. */
    static final float SPEED = 16, BRAKE = 8, LEAVE = 8, FOLLOW = 9.5f, LAND = 60, PAUSE = 50;
    static final int BIRDS = 7;
    /** Focale (1 / tangente du demi-angle vertical). */
    static final float FOCAL = 1.55f;

    private final float[] way;           // 9 nombres par point : oiseau, caméra, point regardé
    private final int n;
    private final float length, step, perch, lake;
    private final float postX, postY, postZ, homeX, homeZ;
    /** Durée d'un tour, en secondes. */
    final float lap;

    // ---- l'instant calculé
    final float[] cam = new float[3], dir = new float[3], bird = new float[3];
    float roll;
    /** L'oiseau est posé (0 à 1). */
    float perched;

    /** way : vol.bin ; plan : longueur, rang du pieu, x et z du pieu, altitude du lac, x et z de la grande maison. */
    Flight(float[] way, float length, int post, float postX, float postZ, float lake, float homeX, float homeZ) {
        this.way = way;
        n = way.length / 9;
        this.length = length;
        step = length / n;
        perch = post * step;
        this.postX = postX; this.postZ = postZ; this.lake = lake; this.homeX = homeX; this.homeZ = homeZ;
        postY = lake + 2.3f;
        lap = LAND + PAUSE + (length / SPEED - BRAKE / 2 - LAND + BRAKE + LEAVE / 2);
    }

    static float smooth(float a, float b, float x) {
        float t = Math.max(0, Math.min(1, (x - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }

    static float mix(float a, float b, float t) { return a + (b - a) * t; }

    /** Chemin parcouru à l'instant tau du tour : croisière, freinage, pause, envol. leave : durée de l'élan. */
    float along(float tau, float leave) {
        float x = (tau - LAND) / BRAKE + 1, y = tau - LAND - PAUSE;
        if (x <= 0) return perch - SPEED * BRAKE * .5f - SPEED * (LAND - BRAKE - tau);
        if (x < 1) return perch - SPEED * BRAKE * (.5f - (x - x * x * x + .5f * x * x * x * x));
        if (y <= 0) return perch;
        float g = y / leave;
        return perch + (g < 1 ? SPEED * leave * (g * g * g - .5f * g * g * g * g) : SPEED * leave * .5f + SPEED * (y - leave));
    }

    /** Un point de la ligne which (0 oiseau, 1 caméra, 2 regard) à u mètres du départ, en courbe douce. */
    void point(int which, float u, float[] out) {
        double f = u / step;
        f -= Math.floor(f / n) * n;
        int i = (int) f % n;
        float t = (float) (f - Math.floor(f));
        int a = ((i + n - 1) % n) * 9 + which * 3, b = i * 9 + which * 3, c = ((i + 1) % n) * 9 + which * 3, d = ((i + 2) % n) * 9 + which * 3;
        for (int k = 0; k < 3; k++) {
            float p = way[a + k], q = way[b + k], r = way[c + k], s = way[d + k];
            out[k] = .5f * (2 * q + (r - p) * t + (2 * p - 5 * q + 4 * r - s) * t * t + (3 * q - p - 3 * r + s) * t * t * t);
        }
    }

    private final float[] p0 = new float[3], p1 = new float[3], p2 = new float[3], p3 = new float[3], v0 = new float[3];

    private static void norm(float[] v) {
        float l = (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        if (l < 1e-9f) l = 1;
        v[0] /= l; v[1] /= l; v[2] /= l;
    }

    private static float sin(double x) { return (float) Math.sin(x); }
    private static float cos(double x) { return (float) Math.cos(x); }

    /** Place la caméra et les oiseaux à l'instant tau du tour (0 à lap) ; t : le temps qui passe, en secondes. */
    void at(float tau, double t) {
        final float gone = LAND + PAUSE;
        float hold = smooth(LAND - 8, LAND - .5f, tau) * (1 - smooth(gone + .2f, gone + 12, tau));
        float u = along(tau, LEAVE), uc = along(tau, FOLLOW) - 5.4f + SPEED * (FOLLOW - LEAVE) * .5f * smooth(gone + 4, gone + 22, tau);

        // la caméra : un peu derrière l'oiseau, sur une ligne plus douce que la sienne
        point(1, uc, cam);
        cam[1] += 1.25f;
        point(1, perch - 5.4f, p0);
        float hx = postX + 4.3f, hy = postY + .62f, hz = postZ + 2.9f - .035f * Math.max(0, Math.min(PAUSE, tau - LAND));
        cam[0] += (hx - p0[0]) * hold; cam[1] += (hy - p0[1] - 1.25f) * hold; cam[2] += (hz - p0[2]) * hold;
        point(2, uc + 34, p1);
        point(1, uc, p0);
        dir[0] = p1[0] - p0[0]; dir[1] = p1[1] - p0[1]; dir[2] = p1[2] - p0[2];
        norm(dir); dir[1] *= .5f; norm(dir);
        v0[0] = homeX - hx; v0[1] = lake + 7.6f - hy; v0[2] = homeZ - 2 - hz; norm(v0);
        for (int k = 0; k < 3; k++) dir[k] = mix(dir[k], v0[k], hold);
        norm(dir);
        cam[0] += .042f * sin(t * .7); cam[1] += .056f * sin(t * .9 + 1); cam[2] += .042f * cos(t * .6);

        // le virage à venir : tout le monde s'incline, la caméra à peine
        point(1, uc + 20, p0); point(1, uc, p1); point(1, uc + 60, p2); point(1, uc + 40, p3);
        float ax = p0[0] - p1[0], az = p0[2] - p1[2], bx = p2[0] - p3[0], bz = p2[2] - p3[2];
        float turn = (float) Math.atan2(ax * bz - az * bx, ax * bx + az * bz);
        roll = Math.max(-.10f, Math.min(.10f, -turn * .30f)) * (1 - hold);
        dir[1] -= .03f * (1 - hold);
        norm(dir);

        size = 0;
        leader(tau, t, u, turn, gone);
        for (int i = 0; i < PLACE.length; i++) follower(i, tau, t, turn, gone);
    }

    // ------------------------------------------------------------------ la troupe

    /** Place de chacun autour de la meneuse : avance, côté, hauteur. */
    private static final float[][] PLACE = {{3.2f, -2.7f, .7f}, {5.5f, 2.9f, 1.1f}, {9, -5, 1.7f}, {12, 4.9f, .6f}, {17, -1.6f, 2.3f}, {22, 7.4f, 2.6f}};

    private void leader(float tau, double t, float u, float turn, float gone) {
        point(0, u, bird); point(0, u + 2.5f, p1); point(0, u - 2.5f, p2);
        float fx = p1[0] - p2[0], fy = p1[1] - p2[1], fz = p1[2] - p2[2];
        perched = smooth(LAND - .25f, LAND + .45f, tau) * (1 - smooth(gone - .35f, gone + .05f, tau));
        float flare = smooth(LAND - 2.6f, LAND - .8f, tau) * (1 - smooth(LAND - .1f, LAND + .5f, tau));
        float launch = smooth(gone - .2f, gone + .3f, tau) * (1 - smooth(gone + 3, gone + 5.5f, tau));
        float free = 1 - smooth(LAND - 4, LAND - .3f, tau) * (1 - smooth(gone + .3f, gone + 4, tau));
        bird[0] += .35f * free * sin(t * .8);
        bird[1] += (.22f * sin(t * 1.1) - .1f) * free + .35f * sin(Math.PI * smooth(LAND - 2.8f, LAND, tau));
        bird[2] += .45f * free * cos(t * .63);
        fy *= (1 - perched) * .7f;
        float a = -.55f * perched, nx = fx * cos(a) - fz * sin(a), nz = fx * sin(a) + fz * cos(a);
        // posée, elle regarde autour d'elle ; juste avant de partir, elle se ramasse
        float rest = tau - LAND, q = rest % 11.5f, look = rest > 1 && tau < gone - 2 ? .75f * (smooth(1.8f, 2.1f, q) - smooth(4.6f, 4.9f, q)) - .9f * (smooth(6.4f, 6.7f, q) - smooth(9.2f, 9.5f, q)) : 0;
        bird[1] -= .05f * smooth(gone - .9f, gone - .35f, tau) * (1 - smooth(gone - .35f, gone - .1f, tau));
        float work = Math.max(flare, launch);
        draw(bird, nx, fy, nz, (-turn * .9f + .12f * sin(t * .8)) * free, beat(t, 3 * smooth(LAND - 2.8f, LAND + .5f, tau) + 5 * smooth(gone - .3f, gone + 5.5f, tau), 2.4f), // quelques coups d'aile de plus pour se poser et partir
                mix(mix(.12f, .75f, smooth(-.3f, .5f, sin(t * .55 + .6))), .95f, work) * (1 - perched), perched, 1, flare * .75f + launch * .35f + perched * .18f, look, true);
    }

    /** Phase du battement, ramenée à un tour pour rester précise après des heures. */
    private static float beat(double t, double own, float rate) { return (float) ((t * rate + own) % 1.0 * 2 * Math.PI); }

    private void follower(int i, float tau, double t, float turn, float gone) {
        float[] e = PLACE[i];
        float u = along(tau, LEAVE) + e[0] + 1.8f * sin(t * .42 + i * 1.9);
        point(0, u, p0); point(0, u + 3, p1);
        float fx = p1[0] - p0[0], fy = p1[1] - p0[1], fz = p1[2] - p0[2], l = (float) Math.hypot(fx, fz), side = e[1] + .9f * sin(t * .5 + i * 2.2);
        p0[0] += -fz / l * side; p0[2] += fx / l * side; p0[1] += e[2] + .5f * sin(t * .7 + i);
        // pendant la pause, les autres tournent au-dessus des chalets
        float k = smooth(LAND - 9 + i * .25f, LAND - 2.5f + i * .25f, tau) * (1 - smooth(gone - 1, gone + 9 + i * .3f, tau)), bank = -turn * .8f - .14f * cos(t * .5 + i * 2.2);
        if (k > 0) {
            double a = -t * .30 - i * .42;
            float r = 36 + i * 4;
            p0[0] = mix(p0[0], postX - 35 + r * cos(a), k);
            p0[1] = mix(p0[1], lake + 22 + i * 1.5f + 3 * sin(t * .3 + i), k);
            p0[2] = mix(p0[2], postZ - 8 + r * sin(a), k);
            l = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
            fx = mix(fx / l, sin(a), k); fy = mix(fy / l, 0, k); fz = mix(fz / l, -cos(a), k);
            bank = mix(bank, -.38f, k);
        }
        float amp = mix(.10f, .78f, smooth(-.35f, .45f, sin((t * (.62 + .07 * (i + 1)) + (i + 1) * 2.3) * .9)));
        draw(p0, fx, fy, fz, bank, beat(t, (i + 1) * .27, 2.35f + .13f * (i + 1)), amp, 0, (bats ? .5f : .94f) + .03f * (i % 3), 0, 0, false);
    }

    // ------------------------------------------------------------------ une mouette, en triangles

    /** Halloween : des chauves-souris accompagnent la meneuse. */
    boolean bats;

    /** Sommets (position, normale, couleur : 10 nombres) et triangles ; les triangles ne changent jamais. */
    static final int STRIDE = 10;
    private static final int[] FINE = {20, 12, 14, 4}, PLAIN = {10, 6, 8, 2};      // corps (long, tour), ailes (long, large)
    final float[] mesh = new float[(count(FINE) + (BIRDS - 1) * count(PLAIN)) * STRIDE];
    /** Nombres écrits dans mesh. */
    int size;
    private final float[] g = new float[21 * 13 * 3];

    private static int count(int[] d) { return (d[0] + 1) * (d[1] + 1) + 25 + 2 * (d[2] + 1) * (d[3] + 1) + 8; }

    /** Les triangles de toute la troupe, dans l'ordre où at() écrit les sommets. */
    static short[] triangles() {
        java.util.ArrayList<Short> o = new java.util.ArrayList<>();
        int base = 0;
        for (int b = 0; b < BIRDS; b++) {
            int[] d = b == 0 ? FINE : PLAIN;
            int[][] grids = {{d[0], d[1]}, {4, 4}, {d[2], d[3]}, {d[2], d[3]}, {1, 1}, {1, 1}};
            for (int[] s : grids) {
                for (int i = 0; i < s[0]; i++) for (int j = 0; j < s[1]; j++) {
                    int a = base + i * (s[1] + 1) + j, c = a + s[1] + 1;
                    for (int v : new int[]{a, c, c + 1, a, c + 1, a + 1}) o.add((short) v);
                }
                base += (s[0] + 1) * (s[1] + 1);
            }
        }
        short[] r = new short[o.size()];
        for (int i = 0; i < r.length; i++) r[i] = o.get(i);
        return r;
    }

    private static final float[][] BODY = {{.31f, .004f}, {.285f, .018f}, {.255f, .042f}, {.215f, .056f}, {.17f, .056f}, {.11f, .075f}, {.02f, .098f}, {-.09f, .092f}, {-.19f, .060f}, {-.28f, .030f}, {-.34f, .012f}};
    private static final float[] WHITE = {.62f, .63f, .66f, .6f}, GREY = {.20f, .22f, .26f, .8f}, BLACK = {.015f, .015f, .02f, .8f}, BEAK = {.75f, .28f, .03f, .6f};
    private final float[] fw = new float[3], rt = new float[3], up = new float[3];
    private float ox, oy, oz, scale;

    /** Un point du corps de l'oiseau (droite, haut, avant) dans le monde. */
    private void put(int k, float x, float y, float z) {
        x *= scale; y *= scale; z *= scale;
        g[k * 3] = ox + rt[0] * x + up[0] * y + fw[0] * z;
        g[k * 3 + 1] = oy + rt[1] * x + up[1] * y + fw[1] * z;
        g[k * 3 + 2] = oz + rt[2] * x + up[2] * y + fw[2] * z;
    }

    /** Écrit une nappe de (m+1) x (w+1) points déjà posés dans g : normales tirées des voisins, couleur par rangée. */
    private void sheet(int m, int w, int part) {
        for (int i = 0; i <= m; i++) for (int j = 0; j <= w; j++) {
            int a = (Math.min(m, i + 1) * (w + 1) + j) * 3, b = (Math.max(0, i - 1) * (w + 1) + j) * 3, c = (i * (w + 1) + Math.min(w, j + 1)) * 3, d = (i * (w + 1) + Math.max(0, j - 1)) * 3, k = (i * (w + 1) + j) * 3;
            float x1 = g[a] - g[b], y1 = g[a + 1] - g[b + 1], z1 = g[a + 2] - g[b + 2], x2 = g[c] - g[d], y2 = g[c + 1] - g[d + 1], z2 = g[c + 2] - g[d + 2];
            float nx = y1 * z2 - z1 * y2, ny = z1 * x2 - x1 * z2, nz = x1 * y2 - y1 * x2, l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (l < 1e-12f) { nx = 0; ny = 1; nz = 0; l = 1; }
            mesh[size++] = g[k]; mesh[size++] = g[k + 1]; mesh[size++] = g[k + 2];
            mesh[size++] = nx / l; mesh[size++] = ny / l; mesh[size++] = nz / l;
            float u = i / (float) m;
            float[] col = bats && part != 9 && scale < .7f ? BLACK : part == 0 ? (u < .10f ? BEAK : WHITE) : part == 1 ? WHITE : part == 2 ? (u > .84f ? BLACK : j == w ? WHITE : GREY) : BEAK;
            mesh[size++] = col[0]; mesh[size++] = col[1]; mesh[size++] = col[2]; mesh[size++] = col[3];
        }
    }

    /**
     * p : place ; f : direction du vol ; bank : inclinaison ; ph et amp : battement ; fold : ailes repliées (posée) ;
     * pitch : cabré ; head : tête tournée.
     */
    private void draw(float[] p, float fx, float fy, float fz, float bank, float ph, float amp, float fold, float sc, float pitch, float head, boolean fine) {
        int[] d = fine ? FINE : PLAIN;
        ox = p[0]; oy = p[1]; oz = p[2]; scale = sc;
        fw[0] = fx; fw[1] = fy; fw[2] = fz; norm(fw);
        rt[0] = -fw[2]; rt[1] = 0; rt[2] = fw[0]; norm(rt);
        cross(rt, fw, up);
        turn(fw, up, pitch);          // cabré : l'avant se lève
        turn(rt, up, bank);           // penché dans le virage
        for (int i = 0; i <= d[0]; i++) for (int j = 0; j <= d[1]; j++) {
            float x = i / (float) d[0] * (BODY.length - 1);
            int k = Math.min(BODY.length - 2, (int) x);
            float z = mix(BODY[k][0], BODY[k + 1][0], x - k), r = mix(BODY[k][1], BODY[k + 1][1], x - k), an = (float) (j * 2 * Math.PI / d[1]);
            float hd = smooth(.09f, .22f, z), lift = hd * (.125f * fold + .02f) - .02f * smooth(-.1f, -.3f, z) * fold;
            float bx = cos(an) * r * (z < -.2f ? 1.5f : .95f), by = sin(an) * r * (z < -.25f ? .5f : 1), dz = z - hd * fold * .075f - .13f, c = cos(hd * head), s = sin(hd * head);
            put(i * (d[1] + 1) + j, bx * c + dz * s, by + lift, .13f + dz * c - bx * s);
        }
        sheet(d[0], d[1], 0);
        for (int i = 0; i <= 4; i++) for (int j = 0; j <= 4; j++) { // la queue, en éventail
            float a = i / 4f, b = j / 4f - .5f;
            put(i * 5 + j, b * mix(.05f, .20f * (1 - .55f * fold), a), .012f - .03f * a * fold - .03f * a * b * b, mix(-.24f, -.44f, a) + .05f * Math.abs(b) * a);
        }
        sheet(4, 4, 1);
        // l'épaule mène, le bout de l'aile suit avec retard ; l'aile se replie un peu en remontant
        float beat = sin(ph) * amp, late = sin(ph - .95) * amp, th1 = mix(beat * .75f + .10f, -.35f, fold), th2 = mix(th1 * .35f + late * .85f - .08f, -.35f, fold);
        float sweep = mix(.16f + .21f * Math.max(0, cos(ph)) * amp, 1, fold), twist = cos(ph) * amp * .22f, c1 = cos(th1), s1 = sin(th1), c2 = cos(th2), s2 = sin(th2);
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i <= d[2]; i++) for (int j = 0; j <= d[3]; j++) {
                float a = i / (float) d[2], b = j / (float) d[3], x = a * .70f, px, py, pz;
                if (x < .27f) { px = x * c1; py = x * s1; pz = .055f * x / .27f; }
                else { float y = x - .27f; px = .27f * c1 + y * c2; py = .27f * s1 + y * s2; pz = .055f - y * sweep * .75f - y * y * .28f; }
                float tip = Math.max(0, (x - .27f) / .43f), ch = x < .27f ? mix(.175f, .171f, x / .27f) : .165f * (float) Math.pow(Math.max(0, 1 - Math.pow(tip, 2.1)), .62) + .006f;
                px += .045f; py += .045f + .020f * sin(b * Math.PI) * (1 - a * .6f) - (b - .3f) * ch * twist * a; pz += .065f - b * ch;
                if (fold > 0) {
                    px = mix(px, .072f + .022f * sin(a * 2.6) - .055f * smooth(.5f, 1, a), fold);
                    py = mix(py, .082f - b * .095f * (1 - a * .65f) - .02f * a, fold);
                    pz = mix(pz, .10f - a * .50f, fold);
                }
                put(i * (d[3] + 1) + j, px * side, py, pz);
            }
            sheet(d[2], d[3], 2);
        }
        for (int side = -1; side <= 1; side += 2) { // les pattes, seulement posée
            float on = smooth(.4f, .8f, fold);
            for (int i = 0; i <= 1; i++) for (int j = 0; j <= 1; j++) put(i * 2 + j, side * .03f + (j - .5f) * .012f * on, -.08f - .09f * i * on, -.02f);
            sheet(1, 1, 9);
        }
    }

    private static void cross(float[] a, float[] b, float[] o) {
        o[0] = a[1] * b[2] - a[2] * b[1]; o[1] = a[2] * b[0] - a[0] * b[2]; o[2] = a[0] * b[1] - a[1] * b[0];
    }

    /** Fait tourner deux axes l'un vers l'autre. */
    private static void turn(float[] a, float[] b, float angle) {
        float c = cos(angle), s = sin(angle);
        for (int k = 0; k < 3; k++) { float x = a[k] * c + b[k] * s; b[k] = b[k] * c - a[k] * s; a[k] = x; }
    }
}
