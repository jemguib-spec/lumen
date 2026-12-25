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
        mesh = new float[room()];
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
    float[] mesh;
    /** Nombres écrits dans mesh. */
    int size;
    private final float[] g = new float[31 * 17 * 3], ink = new float[31 * 17 * 4];
    /** Les nappes d'un oiseau, dans l'ordre où draw() les écrit : notées une fois, pour en tirer les triangles. */
    private java.util.List<int[]> notes;

    /** Seulement pour compter : un oiseau qui ne vole pas. */
    private Flight() { way = null; n = 0; step = 0; length = 0; perch = 0; postX = 0; postY = 0; postZ = 0; lake = 0; homeX = 0; homeZ = 0; lap = 0; }

    private static int room() { int k = 0; for (int[] s : SHEETS) k += (s[0] + 1) * (s[1] + 1); return k * STRIDE; }

    /** Les triangles de toute la troupe, dans l'ordre où at() écrit les sommets. */
    static short[] triangles() {
        int k = 0, base = 0;
        for (int[] s : SHEETS) k += s[0] * s[1] * 6;
        short[] r = new short[k];
        k = 0;
        for (int[] s : SHEETS) {
            for (int i = 0; i < s[0]; i++) for (int j = 0; j < s[1]; j++) {
                int a = base + i * (s[1] + 1) + j, c = a + s[1] + 1;
                for (int v : new int[]{a, c, c + 1, a, c + 1, a + 1}) r[k++] = (short) v;
            }
            base += (s[0] + 1) * (s[1] + 1);
        }
        return r;
    }

    /** Le corps : place le long de l'oiseau, rayon. */
    private static final float[][] BODY = {{.236f, .003f}, {.230f, .018f}, {.215f, .032f}, {.190f, .042f}, {.160f, .0455f}, {.130f, .045f}, {.095f, .054f}, {.045f, .078f}, {-.015f, .093f}, {-.08f, .092f}, {-.15f, .076f}, {-.22f, .052f}, {-.30f, .027f}, {-.35f, .008f}};
    private static final float[] WHITE = {.62f, .63f, .65f, .6f}, GREY = {.150f, .168f, .198f, .8f}, BLACK = {.014f, .014f, .018f, .8f}, BEAK = {.66f, .43f, .07f, .3f}, SPOT = {.55f, .07f, .03f, .3f}, FOOT = {.60f, .33f, .17f, .3f}, IRIS = {.60f, .50f, .17f, .3f};
    private final float[] fw = new float[3], rt = new float[3], up = new float[3], bone = new float[3], rest = new float[3], root = new float[3];
    private float ox, oy, oz, scale;
    private boolean dark;

    /** Un point de l'oiseau (droite, haut, avant) dans le monde, et sa couleur, plus ou moins claire. */
    private void put(int k, float x, float y, float z, float[] c, float light) {
        x *= scale; y *= scale; z *= scale;
        g[k * 3] = ox + rt[0] * x + up[0] * y + fw[0] * z;
        g[k * 3 + 1] = oy + rt[1] * x + up[1] * y + fw[1] * z;
        g[k * 3 + 2] = oz + rt[2] * x + up[2] * y + fw[2] * z;
        if (dark) c = BLACK;
        ink[k * 4] = c[0] * light; ink[k * 4 + 1] = c[1] * light; ink[k * 4 + 2] = c[2] * light; ink[k * 4 + 3] = c[3];
    }

    /** Écrit une nappe de (m+1) x (w+1) points déjà posés dans g : normales tirées des voisins. */
    private void sheet(int m, int w) {
        if (notes != null) notes.add(new int[]{m, w});
        for (int i = 0; i <= m; i++) for (int j = 0; j <= w; j++) {
            int a = (Math.min(m, i + 1) * (w + 1) + j) * 3, b = (Math.max(0, i - 1) * (w + 1) + j) * 3, c = (i * (w + 1) + Math.min(w, j + 1)) * 3, d = (i * (w + 1) + Math.max(0, j - 1)) * 3, k = (i * (w + 1) + j) * 3;
            float x1 = g[a] - g[b], y1 = g[a + 1] - g[b + 1], z1 = g[a + 2] - g[b + 2], x2 = g[c] - g[d], y2 = g[c + 1] - g[d + 1], z2 = g[c + 2] - g[d + 2];
            float nx = y1 * z2 - z1 * y2, ny = z1 * x2 - x1 * z2, nz = x1 * y2 - y1 * x2, l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (l < 1e-12f) { nx = 0; ny = 1; nz = 0; l = 1; }
            mesh[size++] = g[k]; mesh[size++] = g[k + 1]; mesh[size++] = g[k + 2];
            mesh[size++] = nx / l; mesh[size++] = ny / l; mesh[size++] = nz / l;
            k = k / 3 * 4;
            mesh[size++] = ink[k]; mesh[size++] = ink[k + 1]; mesh[size++] = ink[k + 2]; mesh[size++] = ink[k + 3];
        }
    }

    // l'instant du battement, commun aux deux ailes
    private float c1, s1, c2, s2, sweep, twist, lag, fold, crane, yaw;

    /** Un point de la tête ou du cou, qui se dresse quand l'oiseau est posé et tourne de côté et d'autre. */
    private void head(int k, float x, float y, float z, float[] c, float light) {
        float hd = smooth(.085f, .175f, z), dz = z - hd * fold * .075f - .11f, co = cos(hd * yaw), si = sin(hd * yaw);
        put(k, x * co + dz * si, y + hd * crane, .11f + dz * co - x * si, c, light);
    }

    /** Un point de l'os de l'aile à la distance s de l'épaule : bras, poignet, main. */
    private void bone(float s) {
        if (s < .27f) { bone[0] = s * c1; bone[1] = s * s1; bone[2] = .060f * s / .27f; }
        else { float y = s - .27f; bone[0] = .27f * c1 + y * c2; bone[1] = .27f * s1 + y * s2; bone[2] = .060f - y * sweep * .8f; }
        bone[0] += .045f; bone[1] += .050f; bone[2] += .065f;
    }

    /**
     * Une plume : sa tige part de root, dans le plan de l'aile, tournée de angle (0 : vers l'arrière, 90° : vers le bout) ;
     * repliée, elle part de rest et file vers la queue. tip et tone : la couleur de son bout et de son corps.
     */
    private void feather(int side, int m, float angle, float len, float wide, float bend, float in, float drop, float[] tone, float[] tip, float from, boolean mirror) {
        float sa = sin(angle), ca = cos(angle);
        for (int i = 0; i <= m; i++) {
            float t = i / (float) m, w = wide * (t < .75f ? .62f + .5f * t : 1.0f * (float) Math.sqrt(Math.max(.02f, 1 - (t - .75f) * (t - .75f) * 15)));
            for (int j = 0; j < 3; j++) {
                float e = (j - 1) * w, r = t * len, o = sa * r + ca * e, k = ca * r - sa * e, lift = bend * len * t * t - Math.abs(j - 1) * .0035f + (j == 0 ? -.0015f : 0);
                float x = root[0] + c2 * o - s2 * lift, y = root[1] + s2 * o + c2 * lift + k * twist, z = root[2] - k;
                float fx = rest[0] - in * t * t + (j - 1) * .004f, fy = rest[1] - drop * t + e * .9f, fz = rest[2] - r * .92f;
                boolean end = t >= from;
                put(i * 3 + j, side * mix(x, fx, fold), mix(y, fy, fold), mix(z, fz, fold), mirror && t > .99f ? WHITE : end ? tip : tone, (j == 0 ? .74f : j == 1 ? 1.06f : .95f));
            }
        }
        sheet(m, 2);
    }

    /**
     * p : place ; f : direction du vol ; bank : inclinaison ; ph et amp : battement ; fold : ailes repliées (posée) ;
     * pitch : cabré ; look : tête tournée. fine : tous ses détails.
     */
    private void draw(float[] p, float fx, float fy, float fz, float bank, float ph, float amp, float fold, float sc, float pitch, float look, boolean fine) {
        ox = p[0]; oy = p[1]; oz = p[2]; scale = sc; dark = bats && sc < .7f; this.fold = fold; yaw = look; crane = .115f * fold + .018f;
        fw[0] = fx; fw[1] = fy; fw[2] = fz; norm(fw);
        rt[0] = -fw[2]; rt[1] = 0; rt[2] = fw[0]; norm(rt);
        cross(rt, fw, up);
        turn(fw, up, pitch);          // cabré : l'avant se lève
        turn(rt, up, bank);           // penché dans le virage
        int m = fine ? 30 : 13, w = fine ? 16 : 8;
        for (int i = 0; i <= m; i++) for (int j = 0; j <= w; j++) {
            float x = i / (float) m * (BODY.length - 1);
            int k = Math.min(BODY.length - 2, (int) x);
            float[] a = BODY[Math.max(0, k - 1)], b = BODY[k], c = BODY[k + 1], d = BODY[Math.min(BODY.length - 1, k + 2)];
            float t = x - k, z = mix(b[0], c[0], t), r = .5f * (2 * b[1] + (c[1] - a[1]) * t + (2 * a[1] - 5 * b[1] + 4 * c[1] - d[1]) * t * t + (3 * b[1] - a[1] - 3 * c[1] + d[1]) * t * t * t), an = (float) (j * 2 * Math.PI / w), ca = cos(an), sa = sin(an);
            float slim = .87f + .13f * fold, bx = ca * r * slim * (z < -.2f ? 1.35f : .94f), by = sa * r * slim * (z < -.25f ? .55f : 1) - .02f * smooth(-.1f, -.3f, z) * fold;
            // le dos gris commence derrière la nuque ; ailleurs, un duvet blanc à peine nuancé
            float back = smooth(.25f, .55f, sa) * smooth(.085f, .03f, z) * smooth(-.235f, -.17f, z), down = 1 + .05f * sin(i * 2.4 + j * 1.7) * (fine ? 1 : 0);
            head(i * (w + 1) + j, bx, by, z, WHITE, down);
            if (back > 0 && !dark) for (int e = 0; e < 4; e++) { int o = (i * (w + 1) + j) * 4 + e; ink[o] = mix(ink[o], GREY[e] * (e < 3 ? down : 1), back); }
        }
        sheet(m, w);
        // le bec : deux mandibules, la pointe crochue, la tache rouge
        for (int jaw = 0; jaw < 2; jaw++) {
            m = fine ? 7 : 3; w = fine ? 8 : 4;
            for (int i = 0; i <= m; i++) for (int j = 0; j <= w; j++) {
                float t = i / (float) m, an = (float) (j * 2 * Math.PI / w), l = jaw == 0 ? .088f : .072f, r = (jaw == 0 ? .0145f : .0095f) * (1 - (float) Math.pow(t, 2.6)) + .0008f;
                float y = jaw == 0 ? .001f + .002f * sin(t * 3) - .014f * t * t * t * t : -.0125f + .003f * t - .004f * sin(Math.PI * t);
                head(i * (w + 1) + j, cos(an) * r * .72f, y + sin(an) * r, .222f + t * l, jaw == 1 && t > .55f && t < .9f ? SPOT : BEAK, 1 - .12f * t);
            }
            sheet(m, w);
        }
        if (fine) for (int side = -1; side <= 1; side += 2) { // l'œil : pupille noire, iris pâle, paupière rouge
            for (int i = 0; i <= 4; i++) for (int j = 0; j <= 8; j++) {
                float r = i * .0021f, an = (float) (j * Math.PI / 4);
                head(i * 9 + j, side * (.0405f - i * i * .00055f), .0135f + sin(an) * r, .193f + cos(an) * r, i < 3 ? BLACK : i == 3 ? IRIS : SPOT, 1);
            }
            sheet(4, 8);
        }
        // la queue : des plumes en éventail, qui se ferme quand l'oiseau est posé
        int rect = fine ? 9 : 5;
        for (int q = 0; q < rect; q++) {
            float e = q / (rect - 1f) * 2 - 1, open = e * mix(.40f, .10f, fold) * (1 + .5f * Math.min(1, pitch)), wide = fine ? .019f : .030f;
            for (int i = 0; i <= 3; i++) for (int j = 0; j < 3; j++) {
                float t = i / 3f, r = t * (.185f - .012f * e * e), o = (j - 1) * wide * (t < .9f ? .7f + .35f * t : .75f);
                put(i * 3 + j, e * .018f + sin(open) * r + cos(open) * o, .012f - .034f * t * fold - .010f * e * e * t - Math.abs(e) * .004f - (j == 0 ? .002f : 0), -.245f - cos(open) * r + sin(open) * o, WHITE, j == 0 ? .78f : 1);
            }
            sheet(3, 2);
        }
        // l'épaule mène, le bout de l'aile suit avec retard ; l'aile se replie un peu en remontant
        float beat = sin(ph) * amp, late = sin(ph - .95) * amp, th1 = beat * .75f + .10f, th2 = th1 * .35f + late * .85f - .08f;
        sweep = .16f + .30f * Math.max(0, cos(ph)) * amp; twist = cos(ph) * amp * .30f; lag = -cos(ph - .5) * amp * .24f + .05f;
        c1 = cos(th1); s1 = sin(th1); c2 = cos(th2); s2 = sin(th2);
        int prim = fine ? 10 : 6, sec = fine ? 11 : 5;
        for (int side = -1; side <= 1; side += 2) {
            for (int q = 0; q < sec; q++) { // les plumes du bras
                float t = q / (sec - 1f);
                bone(.015f + .255f * t);
                root[0] = bone[0]; root[1] = bone[1] - .004f + q * .0006f; root[2] = bone[2] - .030f;
                rest[0] = .083f + .004f * t; rest[1] = .070f - .042f * t; rest[2] = .035f - .07f * t;
                feather(side, 3, mix(-.06f, .22f, t), mix(.135f, .150f, t), fine ? .0175f : .036f, lag * .4f, .035f, .055f - .02f * t, GREY, WHITE, .95f, false);
            }
            for (int q = 0; q < prim; q++) { // celles de la main, qui s'écartent comme des doigts
                float t = q / (prim - 1f);
                bone(.265f + .105f * t);
                root[0] = bone[0]; root[1] = bone[1] - .002f + q * .0009f; root[2] = bone[2] - .018f * (1 - t);
                rest[0] = .078f - .006f * t; rest[1] = .060f - .010f * t; rest[2] = -.045f - .05f * t;
                feather(side, 4, mix(.26f, 1.36f, (float) Math.pow(t, .85)) - sweep * 1.05f * t, mix(.165f, .335f, (float) Math.pow(t, 1.1)), (fine ? .0155f : .027f) * (1 - .22f * t), lag, .055f, .085f - .015f * t, GREY, BLACK, mix(.98f, .42f, t), t > .55f);
            }
            if (fine) for (int q = 0; q < 13; q++) { // les couvertures, en écailles par-dessus
                float t = q / 12f;
                bone(.012f + .32f * t);
                root[0] = bone[0]; root[1] = bone[1] + .0065f + q * .0004f; root[2] = bone[2] - .028f;
                rest[0] = .092f; rest[1] = .092f - .040f * t; rest[2] = .070f - .075f * t;
                feather(side, 2, mix(-.05f, .50f, t), .078f - .012f * t, .0165f, .02f, .010f, .020f, GREY, GREY, 2, false);
            }
            m = fine ? 16 : 8; w = 4;
            for (int i = 0; i <= m; i++) for (int j = 0; j <= w; j++) { // le bras lui-même, épais devant
                float a = i / (float) m, s = a * .385f, b = j / (float) w, ch = .062f * (1 - .72f * smooth(.55f, 1, a));
                bone(s);
                float y = bone[1] + (j == 0 ? -.012f : j == 1 ? .004f : .013f) * (1 - .6f * a), z = bone[2] - (j == 0 ? .016f : j == 1 ? -.004f : (b - .25f) * ch / .75f);
                put(i * (w + 1) + j, side * mix(bone[0], .076f + .024f * sin(Math.PI * Math.min(1, b * 1.1f)) - .030f * smooth(.6f, 1, a), fold), mix(y, .100f - .095f * b - .012f * a, fold), mix(z, .115f - a * .22f - .02f * b, fold), j == 0 ? WHITE : GREY, 1 + (j == 1 ? .25f : 0));
            }
            sheet(m, w);
        }
        // les pattes : tendues vers l'arrière en vol, dépliées pour se poser
        float down = Math.max(smooth(0, .5f, fold), smooth(.15f, .5f, pitch));
        for (int side = -1; side <= 1; side += 2) {
            float ax = side * .032f, ay = mix(-.045f, -.072f, down), az = mix(-.15f, -.018f, down), bx = side * mix(.022f, .034f, down), by = mix(-.040f, -.166f, down), bz = mix(-.27f, -.006f - .02f * (1 - fold), down);
            for (int i = 0; i <= 2; i++) for (int j = 0; j <= 4; j++) {
                float t = i / 2f, r = (i == 0 ? .0085f : .0048f) + (i == 1 ? .001f : 0), an = (float) (j * Math.PI / 2), knee = i == 1 ? -.010f * down : 0;
                put(i * 5 + j, mix(ax, bx, t) + cos(an) * r, mix(ay, by, t) + sin(an) * r * (1 - down), mix(az, bz, t) + knee + sin(an) * r * down, i == 0 ? WHITE : FOOT, 1);
            }
            sheet(2, 4);
            for (int i = 0; i <= 2; i++) for (int j = 0; j <= 4; j++) { // trois doigts et leur palmure
                float t = i / 2f, e = j / 4f - .5f, toe = j % 2 == 0 ? 1 : .80f, r = t * .062f * toe, o = e * 1.15f;
                float x = bx + sin(o) * r, h = by - (j % 2 == 0 ? 0 : .002f) + (j % 2 == 0 ? .004f * (1 - t) : 0), z = bz + cos(o) * r;
                put(i * 5 + j, x, mix(by + .004f * e, h, down), mix(bz - cos(o) * r * .9f, z, down), FOOT, j % 2 == 0 ? 1.1f : .70f);
            }
            sheet(2, 4);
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

    // après les couleurs et le corps, dont il se sert
    private static final java.util.List<int[]> SHEETS = new java.util.ArrayList<>();
    static {
        Flight f = new Flight();
        f.mesh = new float[400_000];
        f.notes = SHEETS;
        for (int b = 0; b < BIRDS; b++) f.draw(new float[3], 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, b == 0);
    }
}
