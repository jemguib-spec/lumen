// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Le monde Lumen dessiné en direct (OpenGL ES 2.0) : un relief de 6 km de côté qui se raccorde sur lui-même, ses forêts,
 * son lac, son fjord, ses chalets. Flight dit où l'on est, FilmLight quelle lumière il fait. Toutes les méthodes
 * s'appellent depuis le fil qui possède le contexte OpenGL (voir FilmView). Données : tools/monde.py ; shaders :
 * assets/monde/shaders.glsl.
 */
final class World {
    private static final float SIZE = 6144, HIGH = 1100, LOW = -100, CHUNK = 384, FAR = 4300;
    private static final int CELLS = 64, SIDE = CELLS + 3, GRID = 16;
    private static final String DIR = "monde/";

    /** Petite TV : textures et décor réduits. */
    private final boolean small;
    /** La puce sait garder nettes les textures vues de biais. */
    private final boolean sharp;
    private final Context ctx;
    final Flight flight;
    private final float lake;
    private final short[] height;        // altitude sur 16 bits, un point tous les HM mètres
    private final int hn;
    private final float hm;

    private final Map<String, Prog> progs = new HashMap<>();
    private int texSlope, texGround, texGrain, texCarpet, texFir, texDepth, texShade;
    private int bufGround, bufTrees, bufTreeIdx, bufQuad, bufLake, bufSea, bufHouse, bufFlakes, bufBirds, bufBirdIdx, bufGlow;
    private final int[] lodBuf = new int[4], lodCount = new int[4];
    private int lakeCount, seaCount, houseCount, birdCount;
    private final float[] chunkLow = new float[GRID * GRID], chunkHigh = new float[GRID * GRID];
    private final int[] treeFirst = new int[GRID * GRID], treeCount = new int[GRID * GRID];
    private int reflFbo, reflTex, reflDepth, reflW, reflH;

    private final List<float[]> houses = new ArrayList<>(), lamps = new ArrayList<>(), windows = new ArrayList<>();
    private float[] beacon;
    private final FloatBuffer birds, glows;
    private int glowCount;
    private final float[] glow = new float[900 * 7];

    // ------------------------------------------------------------------ chargement

    /** Charge tout (une à trois secondes) ; lève une exception si un fichier manque ou si un shader est refusé. */
    World(Context c, boolean small) throws Exception {
        ctx = c;
        this.small = small;
        String ext = GLES20.glGetString(GLES20.GL_EXTENSIONS);
        sharp = !small && ext != null && ext.contains("texture_filter_anisotropic");
        Map<String, List<float[]>> plan = plan(new String(read("plan.txt"), "UTF-8"));
        lake = plan.get("lac").get(0)[0];
        houses.addAll(plan.get("maison"));
        beacon = plan.get("phare").get(0);
        float[] p = plan.get("pieu").get(0), home = houses.get(0);
        ByteBuffer vb = ByteBuffer.wrap(read("vol.bin")).order(ByteOrder.LITTLE_ENDIAN);
        float[] way = new float[vb.remaining() / 4];
        vb.asFloatBuffer().get(way);
        flight = new Flight(way, plan.get("long").get(0)[0], (int) p[0], p[1], p[2], lake, home[0], home[2]);

        int[] px = pixels("relief", 1);
        hn = (int) Math.round(Math.sqrt(px.length));
        hm = SIZE / hn;
        height = new short[hn * hn];
        for (int i = 0; i < px.length; i++) height[i] = (short) (px[i] >> 8 & 0xFFFF);
        px = null;

        programs();
        textures();
        ground();
        trees();
        water();
        village();
        birds = floats(flight.mesh.length);
        glows = floats(glow.length);
        short[] tri = Flight.triangles();
        birdCount = tri.length;
        bufBirdIdx = indices(tri);
        int[] b = new int[2];
        GLES20.glGenBuffers(2, b, 0);
        bufBirds = b[0]; bufGlow = b[1];
        bufQuad = buffer(new float[]{-1, -1, 3, -1, -1, 3});
        flakes();
        int e = GLES20.glGetError();
        if (e != 0) throw new IllegalStateException("OpenGL " + e);
    }

    private byte[] read(String name) throws Exception {
        try (InputStream in = ctx.getAssets().open(DIR + name)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toByteArray();
        }
    }

    private static Map<String, List<float[]>> plan(String text) {
        Map<String, List<float[]>> m = new HashMap<>();
        for (String l : text.split("\n")) {
            int eq = l.indexOf('=');
            if (eq <= 0) continue;
            String[] v = l.substring(eq + 1).trim().split(" ");
            float[] f = new float[v.length];
            for (int i = 0; i < v.length; i++) f[i] = Float.parseFloat(v[i]);
            List<float[]> all = m.get(l.substring(0, eq));
            if (all == null) m.put(l.substring(0, eq), all = new ArrayList<>());
            all.add(f);
        }
        return m;
    }

    /** Une image carrée des données, point par point ; sample : réduite d'autant. */
    private int[] pixels(String name, int sample) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        o.inPremultiplied = false; // la transparence des sapins ne doit pas assombrir leurs couleurs
        o.inSampleSize = sample;
        byte[] raw = read(name + ".webp");
        Bitmap b = BitmapFactory.decodeByteArray(raw, 0, raw.length, o);
        if (b == null) throw new IllegalStateException(name + " illisible");
        int[] px = new int[b.getWidth() * b.getHeight()];
        b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        b.recycle();
        return px;
    }

    // ------------------------------------------------------------------ shaders

    /** Un programme et ses adresses, demandées une seule fois. */
    private static final class Prog {
        final int id;
        private final Map<String, Integer> u = new HashMap<>(), a = new HashMap<>();
        Prog(int id) { this.id = id; }
        int uniform(String n) {
            Integer v = u.get(n);
            if (v == null) u.put(n, v = GLES20.glGetUniformLocation(id, n));
            return v;
        }
        int attribute(String n) {
            Integer v = a.get(n);
            if (v == null) a.put(n, v = GLES20.glGetAttribLocation(id, n));
            return v;
        }
        void f(String n, float x) { GLES20.glUniform1f(uniform(n), x); }
        void v2(String n, float x, float y) { GLES20.glUniform2f(uniform(n), x, y); }
        void v3(String n, float[] v) { GLES20.glUniform3f(uniform(n), v[0], v[1], v[2]); }
        void m(String n, float[] v) { GLES20.glUniformMatrix4fv(uniform(n), 1, false, v, 0); }
    }

    private void programs() throws Exception {
        Map<String, String> src = new HashMap<>();
        for (String s : new String(read("shaders.glsl"), "UTF-8").split("//== ")) {
            int nl = s.indexOf('\n');
            if (nl > 0) src.put(s.substring(0, nl).trim(), s.substring(nl + 1));
        }
        String common = src.get("commun");
        for (String n : new String[]{"terrain", "arbre", "ciel", "eau", "objet"}) progs.put(n, link(src.get(n + ".vert"), common + src.get(n + ".frag")));
        progs.put("pres", link(src.get("terrain.vert"), "#define PRES\n" + common + src.get("terrain.frag")));
        for (String n : new String[]{"lueur", "flocon", "voile"}) progs.put(n, link(src.get(n + ".vert"), src.get(n + ".frag")));
    }

    private static Prog link(String vert, String frag) {
        int p = GLES20.glCreateProgram();
        int[] ok = new int[1];
        for (int i = 0; i < 2; i++) {
            int s = GLES20.glCreateShader(i == 0 ? GLES20.GL_VERTEX_SHADER : GLES20.GL_FRAGMENT_SHADER);
            GLES20.glShaderSource(s, i == 0 ? vert : frag);
            GLES20.glCompileShader(s);
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
            if (ok[0] == 0) throw new IllegalStateException("shader refusé : " + GLES20.glGetShaderInfoLog(s));
            GLES20.glAttachShader(p, s);
        }
        GLES20.glLinkProgram(p);
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException("programme refusé : " + GLES20.glGetProgramInfoLog(p));
        return new Prog(p);
    }

    // ------------------------------------------------------------------ textures

    private void textures() throws Exception {
        int s = small ? 2 : 1;
        int[] a = pixels("pente_x", s);
        byte[] rgb = new byte[a.length * 3];
        for (int i = 0; i < a.length; i++) rgb[i * 3] = (byte) (a[i] >> 8);
        a = null;
        a = pixels("pente_z", s);
        for (int i = 0; i < a.length; i++) rgb[i * 3 + 1] = (byte) (a[i] >> 8);
        a = null;
        a = pixels("creux", s);
        for (int i = 0; i < a.length; i++) rgb[i * 3 + 2] = (byte) (a[i] >> 8);
        a = null;
        texSlope = texture(rgb, side(rgb.length / 3), GLES20.GL_RGB, true);
        texGround = texture(rgb(pixels("sol", s)), 2048 / s, GLES20.GL_RGB, true);
        rgb = null;
        texGrain = texture(rgb(pixels("grain", small ? 2 : 1)), small ? 512 : 1024, GLES20.GL_RGB, true);
        texCarpet = texture(rgb(pixels("tapis", 1)), 512, GLES20.GL_RGB, true);
        a = pixels("sapins", 1);
        byte[] fir = new byte[a.length * 4];
        for (int i = 0; i < a.length; i++) { fir[i * 4] = (byte) (a[i] >> 16); fir[i * 4 + 1] = (byte) (a[i] >> 8); fir[i * 4 + 2] = (byte) a[i]; fir[i * 4 + 3] = (byte) (a[i] >>> 24); }
        texFir = texture(fir, 1024, GLES20.GL_RGBA, false);
        // le fond de l'eau : profondeur par pas de dix centimètres
        byte[] d = new byte[hn * hn];
        for (int i = 0; i < d.length; i++) {
            float h = metres(i), x = (i % hn) * hm, z = (i / hn) * hm, water = inLake(x, z, 1.05f) ? lake : 0;
            d[i] = (byte) (int) Math.max(0, Math.min(255, (water - h) * 10));
        }
        texDepth = texture(d, hn, GLES20.GL_LUMINANCE, true);
        shade(new byte[16], 4);
    }

    private static int side(int n) { return (int) Math.round(Math.sqrt(n)); }

    private static byte[] rgb(int[] a) {
        byte[] o = new byte[a.length * 3];
        for (int i = 0; i < a.length; i++) { o[i * 3] = (byte) (a[i] >> 16); o[i * 3 + 1] = (byte) (a[i] >> 8); o[i * 3 + 2] = (byte) a[i]; }
        return o;
    }

    private int texture(byte[] px, int w, int format, boolean repeat) {
        int bpp = format == GLES20.GL_RGBA ? 4 : format == GLES20.GL_RGB ? 3 : 1, h = px.length / bpp / w;
        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]);
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
        ByteBuffer b = ByteBuffer.allocateDirect(px.length).order(ByteOrder.nativeOrder());
        b.put(px).position(0);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, format, w, h, 0, format, GLES20.GL_UNSIGNED_BYTE, b);
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        if (sharp && format == GLES20.GL_RGB) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, 0x84FE, 4); // GL_TEXTURE_MAX_ANISOTROPY_EXT : le sol reste net vu de biais
        int wrap = repeat ? GLES20.GL_REPEAT : GLES20.GL_CLAMP_TO_EDGE;
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap);
        return t[0];
    }

    private float metres(int i) { return (height[i] & 0xFFFF) * (HIGH / 65535f) + LOW; }

    private float ground(float x, float z) {
        float u = x / hm, v = z / hm;
        int i = (int) Math.floor(u), j = (int) Math.floor(v);
        float a = u - i, b = v - j;
        return (at(i, j) * (1 - a) + at(i + 1, j) * a) * (1 - b) + (at(i, j + 1) * (1 - a) + at(i + 1, j + 1) * a) * b;
    }

    private float at(int i, int j) { return metres((j & hn - 1) * hn + (i & hn - 1)); }

    private static boolean inLake(float x, float z, float k) {
        float a = (x - 1960) / (980 * k), b = (z - 1500) / (600 * k);
        return a * a + b * b < 1;
    }

    // ------------------------------------------------------------------ ombres portées

    /** Taille de la carte des ombres. */
    int shadeSize() { return small ? 512 : 1024; }

    /**
     * Pour chaque point du monde, la hauteur du relief dans la direction az (radians depuis le sud, positif vers
     * l'ouest) : le point est à l'ombre quand le soleil est plus bas. Long (une demi-seconde) : à appeler hors du dessin.
     */
    byte[] horizon(float az) {
        int n = shadeSize(), k = hn / n;
        float m = SIZE / n, dx = (float) -Math.sin(az), dz = (float) Math.cos(az), unit = HIGH / 65535f;
        int steps = 0;
        int[] oi = new int[64], oj = new int[64];
        float[] inv = new float[64];
        for (float d = 9; d < 2600; d *= 1.13f) { oi[steps] = Math.round(dx * d / m); oj[steps] = Math.round(dz * d / m); inv[steps++] = unit / d; }
        int[] h = new int[n * n];
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) h[j * n + i] = height[j * k * hn + i * k] & 0xFFFF;
        byte[] out = new byte[n * n];
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            int here = h[j * n + i] + (int) (2 / unit);
            float best = 0;
            for (int s = 0; s < steps; s++) {
                float t = (h[(j + oj[s] & n - 1) * n + (i + oi[s] & n - 1)] - here) * inv[s];
                if (t > best) best = t;
            }
            out[j * n + i] = (byte) (int) Math.min(255, best / Math.sqrt(1 + best * best) * 127.5);
        }
        return out;
    }

    /** Met en place une carte des ombres calculée par horizon(). */
    void shade(byte[] map, int side) {
        if (texShade != 0) GLES20.glDeleteTextures(1, new int[]{texShade}, 0);
        texShade = texture(map, side, GLES20.GL_LUMINANCE, true);
    }

    // ------------------------------------------------------------------ relief, forêts

    private static FloatBuffer floats(int n) { return ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer(); }

    private static int buffer(int target, java.nio.Buffer b, int bytes) {
        int[] id = new int[1];
        GLES20.glGenBuffers(1, id, 0);
        GLES20.glBindBuffer(target, id[0]);
        GLES20.glBufferData(target, bytes, b, GLES20.GL_STATIC_DRAW);
        return id[0];
    }

    private static int buffer(float[] f) {
        FloatBuffer b = floats(f.length);
        b.put(f).position(0);
        return buffer(GLES20.GL_ARRAY_BUFFER, b, f.length * 4);
    }

    private static int indices(short[] s) {
        ShortBuffer b = ByteBuffer.allocateDirect(s.length * 2).order(ByteOrder.nativeOrder()).asShortBuffer();
        b.put(s).position(0);
        return buffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, b, s.length * 2);
    }

    /** Le relief en 256 carrés de 384 m, chacun bordé d'une jupe qui cache les raccords entre niveaux de détail. */
    private void ground() {
        ShortBuffer b = ByteBuffer.allocateDirect(GRID * GRID * SIDE * SIDE * 8).order(ByteOrder.nativeOrder()).asShortBuffer();
        int skirt = (int) (45 / HIGH * 65535);
        for (int cj = 0; cj < GRID; cj++) for (int ci = 0; ci < GRID; ci++) {
            int lo = 65535, hi = 0;
            for (int j = 0; j < SIDE; j++) for (int i = 0; i < SIDE; i++) {
                int x = ci * CELLS + Math.max(0, Math.min(CELLS, i - 1)), z = cj * CELLS + Math.max(0, Math.min(CELLS, j - 1));
                int h = height[(z % hn) * hn + x % hn] & 0xFFFF;
                lo = Math.min(lo, h); hi = Math.max(hi, h);
                if (i == 0 || j == 0 || i == SIDE - 1 || j == SIDE - 1) h = Math.max(0, h - skirt);
                b.put((short) x).put((short) h).put((short) z).put((short) 0);
            }
            chunkLow[cj * GRID + ci] = lo * HIGH / 65535 + LOW;
            chunkHigh[cj * GRID + ci] = hi * HIGH / 65535 + LOW;
        }
        b.position(0);
        bufGround = buffer(GLES20.GL_ARRAY_BUFFER, b, b.capacity() * 2);
        for (int l = 0; l < 4; l++) {
            int step = 1 << l, m = CELLS / step + 3, k = 0;
            int[] ax = new int[m];
            for (int i = 0; i <= CELLS / step; i++) ax[i + 1] = i * step + 1;
            ax[m - 1] = SIDE - 1;
            short[] o = new short[(m - 1) * (m - 1) * 6];
            for (int j = 0; j + 1 < m; j++) for (int i = 0; i + 1 < m; i++) {
                int a = ax[j] * SIDE + ax[i], q = ax[j] * SIDE + ax[i + 1], c = ax[j + 1] * SIDE + ax[i], d = ax[j + 1] * SIDE + ax[i + 1];
                o[k++] = (short) a; o[k++] = (short) c; o[k++] = (short) q; o[k++] = (short) q; o[k++] = (short) c; o[k++] = (short) d;
            }
            lodBuf[l] = indices(o);
            lodCount[l] = o.length;
        }
    }

    /** Un arbre : quatre sommets de douze octets, tournés vers la caméra par le shader. */
    private void trees() throws Exception {
        ByteBuffer in = ByteBuffer.wrap(read("arbres.bin")).order(ByteOrder.LITTLE_ENDIAN);
        int most = 0, total = 0;
        for (int i = 0; i < GRID * GRID; i++) {
            int n = in.getShort() & 0xFFFF;
            treeFirst[i] = total;
            treeCount[i] = n;
            total += n;
        }
        // sur une petite TV, deux arbres sur trois : dans chaque carré, ils sont rangés au hasard
        ByteBuffer out = ByteBuffer.allocateDirect(total * 48).order(ByteOrder.nativeOrder());
        for (int i = 0; i < total; i++) {
            short x = in.getShort(), y = in.getShort(), z = in.getShort();
            byte s = in.get(), v = in.get();
            for (int k = 0; k < 4; k++) out.putShort(x).putShort(y).putShort(z).putShort((short) 0).put(s).put(v).put((byte) (k == 1 || k == 2 ? 1 : 0)).put((byte) (k >= 2 ? 1 : 0));
        }
        out.position(0);
        bufTrees = buffer(GLES20.GL_ARRAY_BUFFER, out, out.capacity());
        for (int i = 0; i < treeCount.length; i++) { if (small) treeCount[i] = treeCount[i] * 2 / 3; treeCount[i] = Math.min(16000, treeCount[i]); most = Math.max(most, treeCount[i]); }
        short[] idx = new short[most * 6];
        for (int i = 0; i < most; i++) { int a = i * 4; idx[i * 6] = (short) a; idx[i * 6 + 1] = (short) (a + 1); idx[i * 6 + 2] = (short) (a + 2); idx[i * 6 + 3] = (short) a; idx[i * 6 + 4] = (short) (a + 2); idx[i * 6 + 5] = (short) (a + 3); }
        bufTreeIdx = indices(idx);
    }

    private void water() {
        float[] l = new float[64 * 6];
        for (int i = 0; i < 64; i++) {
            double a = i * Math.PI / 32, b = (i + 1) * Math.PI / 32;
            float[] t = {1960, 1500, 1960 + 980 * (float) Math.cos(b), 1500 + 600 * (float) Math.sin(b), 1960 + 980 * (float) Math.cos(a), 1500 + 600 * (float) Math.sin(a)};
            System.arraycopy(t, 0, l, i * 6, 6);
        }
        bufLake = buffer(l);
        lakeCount = 192;
        float[] s = new float[9 * 12];
        int k = 0;
        for (int i = -1; i < 2; i++) for (int j = -1; j < 2; j++) {
            float x = i * SIZE, z = j * SIZE + 4000, x2 = x + SIZE, z2 = z + 2200;
            for (float v : new float[]{x, z, x, z2, x2, z, x2, z, x, z2, x2, z2}) s[k++] = v;
        }
        bufSea = buffer(s);
        seaCount = 54;
    }

    private void flakes() {
        int n = small ? 2600 : 7000, k = 0;
        java.util.Random r = new java.util.Random(7);
        float[] a = new float[n * 10];
        for (int i = 0; i < n; i++) {
            float x = r.nextFloat(), y = r.nextFloat(), z = r.nextFloat(), w = r.nextFloat();
            for (int e = 0; e < 2; e++) { a[k++] = x; a[k++] = y; a[k++] = z; a[k++] = w; a[k++] = e; }
        }
        bufFlakes = buffer(a);
        flakeCount = n * 2;
    }

    private int flakeCount;

    // ------------------------------------------------------------------ chalets, ponton, phare

    /** Un assemblage de triangles, dans un repère posé au sol et tourné. */
    private static final class Mesh {
        float[] v = new float[1 << 16];
        int n;
        float x, y, z, c = 1, s;
        void place(float x, float y, float z, float angle) { this.x = x; this.y = y; this.z = z; c = (float) Math.cos(angle); s = (float) Math.sin(angle); }
        float[] p(float a, float h, float b) { return new float[]{x + a * c - b * s, y + h, z + a * s + b * c}; }
        void tri(float[] a, float[] b, float[] d, float[] k) {
            float ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2], vx = d[0] - a[0], vy = d[1] - a[1], vz = d[2] - a[2];
            float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx, l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (l < 1e-9f) return;
            if (n + 30 > v.length) v = java.util.Arrays.copyOf(v, v.length * 2);
            for (float[] q : new float[][]{a, b, d}) {
                v[n++] = q[0]; v[n++] = q[1]; v[n++] = q[2]; v[n++] = nx / l; v[n++] = ny / l; v[n++] = nz / l;
                v[n++] = k[0]; v[n++] = k[1]; v[n++] = k[2]; v[n++] = k[3];
            }
        }
        void quad(float[] a, float[] b, float[] d, float[] e, float[] k) { tri(a, b, d, k); tri(a, d, e, k); }
        void box(float x0, float y0, float z0, float x1, float y1, float z1, float[] k) {
            float[][] q = {p(x0, y0, z0), p(x1, y0, z0), p(x1, y1, z0), p(x0, y1, z0), p(x0, y0, z1), p(x1, y0, z1), p(x1, y1, z1), p(x0, y1, z1)};
            for (int[] f : new int[][]{{0, 1, 2, 3}, {5, 4, 7, 6}, {4, 0, 3, 7}, {1, 5, 6, 2}, {3, 2, 6, 7}, {4, 5, 1, 0}}) quad(q[f[0]], q[f[1]], q[f[2]], q[f[3]], k);
        }
        /** Un tronc de cône à douze pans. */
        void cone(float cx, float cz, float y0, float r0, float y1, float r1, float[] k) {
            for (int i = 0; i < 12; i++) {
                double a = i * Math.PI / 6, b = (i + 1) * Math.PI / 6;
                float ca = (float) Math.cos(a), sa = (float) Math.sin(a), cb = (float) Math.cos(b), sb = (float) Math.sin(b);
                quad(p(cx + r0 * ca, y0, cz + r0 * sa), p(cx + r0 * cb, y0, cz + r0 * sb), p(cx + r1 * cb, y1, cz + r1 * sb), p(cx + r1 * ca, y1, cz + r1 * sa), k);
            }
        }
    }

    private static final float[] WOOD = {.10f, .055f, .030f, 0}, DARK = {.045f, .028f, .020f, 0}, ROOF = {.060f, .052f, .050f, 0}, STONE = {.17f, .16f, .15f, 0}, PLANK = {.13f, .105f, .085f, 0}, PILE = {.08f, .064f, .052f, 0},
            CHALK = {.55f, .54f, .51f, 0}, RED = {.36f, .055f, .04f, 0}, FIR = {.012f, .026f, .016f, 0};
    /** Pied et hauteur du sapin des fêtes, à côté du grand chalet. */
    private static final float[] FEAST = {1229, 1474, 8.5f};

    private void village() {
        Mesh m = new Mesh();
        for (float[] h : houses) house(m, h[0], ground(h[0], h[2]) - .4f, h[2], h[3], h[4]);
        // le ponton, dans l'axe du grand chalet ; la mouette se pose sur son dernier poteau
        float ax = 1238, az = 1461, bx = 1271, bz = 1476, l = (float) Math.hypot(bx - ax, bz - az), y = lake + 1.05f;
        m.place(ax, y, az, (float) Math.atan2(bz - az, bx - ax));
        for (float x = 0; x < l; x += .32f) m.box(x, 0, -1.1f, x + .28f, .09f, 1.1f, PLANK);
        for (float x = 2; x <= l; x += l / 6 - .33f) for (int s = -1; s <= 1; s += 2) m.box(x - .12f, -7, s * 1.15f - .12f, x + .12f, .55f, s * 1.15f + .12f, PILE);
        m.box(l - .63f, -7, 1.22f, l - .37f, 1.25f, 1.48f, PILE);
        m.box(l * .45f - .06f, 0, -1.26f, l * .45f + .06f, 2.3f, -1.14f, DARK);
        m.box(l * .45f - .13f, 2.3f, -1.33f, l * .45f + .13f, 2.62f, -1.07f, new float[]{1, .55f, .2f, 2.6f});
        float[] q = m.p(l * .45f, 2.45f, -1.2f);
        lamps.add(new float[]{q[0], q[1], q[2], 1.1f});
        windows.add(new float[]{q[0], q[1], q[2], 3.2f, .5f, .23f, .07f});
        // le phare du cap
        m.place(beacon[0], beacon[1] - 1.5f, beacon[2], .4f);
        m.cone(0, 0, 0, 3.4f, 2.2f, 3.2f, STONE); m.cone(0, 0, 2.2f, 2.5f, 7, 2.15f, CHALK); m.cone(0, 0, 7, 2.15f, 10, 1.95f, RED); m.cone(0, 0, 10, 1.95f, 14.5f, 1.65f, CHALK);
        m.cone(0, 0, 14.5f, 2.5f, 14.9f, 2.5f, DARK); m.cone(0, 0, 14.9f, 0, 14.91f, 2.5f, DARK); m.cone(0, 0, 14.9f, 1.15f, 17, 1.15f, new float[]{1, .62f, .28f, 2.2f}); m.cone(0, 0, 17, 1.6f, 18.5f, .05f, RED);
        m.box(3, 0, -3.2f, 10, 4, 3.2f, CHALK);
        m.quad(m.p(2.6f, 3.9f, -3.7f), m.p(10.4f, 3.9f, -3.7f), m.p(10.4f, 6.4f, 0), m.p(2.6f, 6.4f, 0), RED); m.quad(m.p(2.6f, 3.9f, 3.7f), m.p(10.4f, 3.9f, 3.7f), m.p(10.4f, 6.4f, 0), m.p(2.6f, 6.4f, 0), RED);
        m.tri(m.p(10, 4, -3.2f), m.p(10, 4, 3.2f), m.p(10, 6.3f, 0), CHALK);
        float[] v = m.p(0, 16, 0);
        beacon = new float[]{v[0], v[1], v[2]};
        houseCount = m.n / 10;
        // le sapin des fêtes, dessiné à part : il n'est là qu'en décembre
        m.place(FEAST[0], ground(FEAST[0], FEAST[1]) - .2f, FEAST[1], 0);
        float t = FEAST[2];
        m.cone(0, 0, 0, .18f, t * .2f, .16f, DARK);
        for (int i = 0; i < 6; i++) m.cone(0, 0, t * (.10f + .145f * i), t * (.235f - .036f * i), t * (.36f + .13f * i), t * .015f, FIR);
        feastCount = m.n / 10 - houseCount;
        bufHouse = buffer(java.util.Arrays.copyOf(m.v, m.n));
    }

    private int feastCount;

    private void house(Mesh m, float x, float y, float z, float w, float angle) {
        m.place(x, y, z, angle);
        float hx = w * .62f, hz = w * .5f, h = w * .62f, r = w * .40f, o = w * .17f, low = h - o * r / hz, e = .35f; // la façade regarde vers +x
        m.box(-hx, -3, -hz, hx, 1.3f, hz, STONE);
        m.box(-hx, 1.3f, -hz, hx, h, hz, WOOD);
        for (int s = -1; s <= 1; s += 2) m.tri(m.p(s * hx, h, -hz), m.p(s * hx, h, hz), m.p(s * hx, h + r, 0), WOOD);
        for (int s = -1; s <= 1; s += 2) {
            float a = -hx - o, b = hx + o * 1.3f, q = s * (hz + o);
            m.quad(m.p(a, low + e, q), m.p(b, low + e, q), m.p(b, h + r + e, 0), m.p(a, h + r + e, 0), ROOF);
            m.quad(m.p(a, low, q), m.p(b, low, q), m.p(b, h + r, 0), m.p(a, h + r, 0), DARK);
            m.quad(m.p(b, low + e, q), m.p(b, low, q), m.p(b, h + r, 0), m.p(b, h + r + e, 0), WOOD);
            m.quad(m.p(a, low + e, q), m.p(a, low, q), m.p(b, low, q), m.p(b, low + e, q), DARK);
            m.quad(m.p(a, low + e, q), m.p(a, low, q), m.p(a, h + r, 0), m.p(a, h + r + e, 0), WOOD);
        }
        m.box(-w * .15f, h, -w * .28f, w * .02f, h + r + 1.1f, -w * .12f, STONE);
        chimneys.add(m.p(-w * .065f, h + r + 1.3f, -w * .20f));
        m.box(hx, h * .5f, -hz - .2f, hx + 1.35f, h * .5f + .18f, hz + .2f, DARK);
        m.box(hx + 1.25f, h * .5f + .95f, -hz - .2f, hx + 1.35f, h * .5f + 1.05f, hz + .2f, WOOD);
        for (int i = 0; i <= 16; i++) { float q = -hz - .2f + (2 * hz + .3f) * i / 16; m.box(hx + 1.27f, h * .5f, q, hx + 1.33f, h * .5f + 1, q + .07f, WOOD); }
        float u = w * .13f;
        float[] l = m.p(hx + 4, 2.4f, 0);
        lamps.add(new float[]{l[0], l[1], l[2], w * .16f});
        window(m, hx, 1.9f, -hz * .55f, u * 1.2f, u * 1.1f, 1);
        window(m, hx, 1.9f, hz * .52f, u * 1.2f, u * 1.1f, .85f);
        window(m, hx, h * .5f + .5f, -hz * .42f, u, u * 1.35f, .8f);
        window(m, hx, h * .5f + .5f, hz * .42f, u, u * 1.35f, 1);
        window(m, hx, h + r * .18f, 0, u * .8f, u * .8f, .7f);
        for (int i = 0; i < 2; i++) { // deux fenêtres sur le côté
            float q = i == 0 ? -hx * .45f : hx * .4f, f = hz + .06f;
            m.quad(m.p(q - u * .5f, 2, f), m.p(q + u * .5f, 2, f), m.p(q + u * .5f, 2 + u, f), m.p(q - u * .5f, 2 + u, f), new float[]{1, .5f, .17f, 2.1f});
            float[] g = m.p(q, 2 + u * .5f, f + .25f);
            windows.add(new float[]{g[0], g[1], g[2], u * 5, .26f, .11f, .03f});
        }
    }

    private final List<float[]> chimneys = new ArrayList<>();

    /** Une fenêtre à quatre carreaux, son cadre et son halo ; k : force de la lampe derrière. */
    private void window(Mesh m, float x, float y, float z, float w, float h, float k) {
        float e = .06f;
        m.box(x - .02f, y - .12f, z - w / 2 - .12f, x + e * .6f, y + h + .12f, z + w / 2 + .12f, DARK);
        for (int s = 0; s < 2; s++) for (int t = 0; t < 2; t++) {
            float a = z + (s == 0 ? -w / 2 : .05f), b = z + (s == 0 ? -.05f : w / 2), c = y + t * h * .52f, d = c + h * .48f;
            m.quad(m.p(x + e, c, a), m.p(x + e, c, b), m.p(x + e, d, b), m.p(x + e, d, a), new float[]{k, .5f * k, .17f * k, 2 + t * .35f});
        }
        float[] p = m.p(x + .24f, y + h * .5f, z);
        windows.add(new float[]{p[0], p[1], p[2], w * 5.5f, .30f * k, .125f * k, .035f * k});
    }

    // ------------------------------------------------------------------ une image

    private final float[] proj = new float[16], view = new float[16], vp = new float[16], mvp = new float[16], inv = new float[16], eye = new float[3];
    private final int[] visChunk = new int[600];
    private final float[] visDist = new float[600], visX = new float[600], visZ = new float[600];
    private int vis;
    private boolean seesLake, seesSea;
    private final float[] near4 = new float[16];
    private FilmLight l;
    private float clock, portee, flash;

    /**
     * Dessine l'instant présent. fine : grande qualité (forêts lointaines, reflets complets) ; t : le temps qui passe.
     * Flight.at() doit avoir été appelé.
     */
    void frame(FilmLight light, Mood mood, double t, int w, int h, boolean fine) {
        l = light;
        clock = (float) (t % 20000); // au-delà, les vagues perdraient en précision
        float reach = fine ? 600 : small ? 330 : 430;
        sparks(mood, t);
        nearest();
        birds.position(0);
        birds.put(flight.mesh, 0, flight.size).position(0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, bufBirds);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, flight.size * 4, birds, GLES20.GL_DYNAMIC_DRAW);
        glows.position(0);
        glows.put(glow, 0, glowCount * 7).position(0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, bufGlow);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, glowCount * 28, glows, GLES20.GL_DYNAMIC_DRAW);

        float f = Flight.FOCAL, near = .8f, far = 7000;
        java.util.Arrays.fill(proj, 0);
        proj[0] = f * h / w; proj[5] = f; proj[10] = (far + near) / (near - far); proj[11] = -1; proj[14] = 2 * far * near / (near - far);
        look(flight.cam, flight.dir, flight.roll);
        multiply(vp, proj, view);
        boolean overLake = inLake(flight.cam[0], flight.cam[2], 1.5f);
        float level = overLake ? lake : 0;
        cull(vp, flight.cam, -999);
        boolean water = overLake ? seesLake : seesSea;
        if (water) { // le monde retourné, vu à travers la surface de l'eau
            int rw = Math.max(1, fine ? w / 2 : w / 3), rh = Math.max(1, fine ? h / 2 : h / 3);
            target(rw, rh);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, reflFbo);
            GLES20.glViewport(0, 0, rw, rh);
            float[] m = {1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 1, 0, 0, 2 * level, 0, 1};
            multiply(mvp, vp, m);
            eye[0] = flight.cam[0]; eye[1] = 2 * level - flight.cam[1]; eye[2] = flight.cam[2];
            boolean a = seesLake, b = seesSea;
            cull(mvp, eye, level - .15f);
            scene(mvp, eye, level - .15f, level, fine ? reach : reach * .6f, true, mood);
            glow(mvp, rh);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            cull(vp, flight.cam, -999);
            seesLake = a; seesSea = b;
        }
        GLES20.glViewport(0, 0, w, h);
        scene(vp, flight.cam, -999, level, reach, false, mood);
        glow(vp, h);
        if (l.rain > 0 || l.snow > 0) falling(h);
        // les coins s'assombrissent à peine
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ZERO, GLES20.GL_SRC_COLOR);
        Prog p = progs.get("voile");
        GLES20.glUseProgram(p.id);
        quad(p);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    private void target(int w, int h) {
        if (w == reflW && h == reflH) return;
        int[] id = new int[1];
        if (reflFbo != 0) {
            GLES20.glDeleteFramebuffers(1, new int[]{reflFbo}, 0);
            GLES20.glDeleteTextures(1, new int[]{reflTex}, 0);
            GLES20.glDeleteRenderbuffers(1, new int[]{reflDepth}, 0);
        }
        reflW = w; reflH = h;
        GLES20.glGenTextures(1, id, 0);
        reflTex = id[0];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, reflTex);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
        for (int k : new int[]{GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER}) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, GLES20.GL_LINEAR);
        for (int k : new int[]{GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T}) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glGenRenderbuffers(1, id, 0);
        reflDepth = id[0];
        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, reflDepth);
        GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER, GLES20.GL_DEPTH_COMPONENT16, w, h);
        GLES20.glGenFramebuffers(1, id, 0);
        reflFbo = id[0];
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, reflFbo);
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, reflTex, 0);
        GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_DEPTH_ATTACHMENT, GLES20.GL_RENDERBUFFER, reflDepth);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
    }

    /** Les carrés de relief que l'on voit, du plus proche au plus loin ; le monde se répète tout autour. */
    private void cull(float[] m, float[] c, float clip) {
        vis = 0;
        seesLake = seesSea = false;
        float reach = Math.min(FAR, 3.4f / l.fogD); // au-delà, tout est fondu dans la brume
        for (int q = 0; q < GRID * GRID; q++) {
            if (chunkHigh[q] < clip) continue;
            for (int i = -1; i < 2; i++) for (int j = -1; j < 2; j++) {
                float x = (q % GRID) * CHUNK + i * SIZE, z = (q / GRID) * CHUNK + j * SIZE;
                float dx = Math.max(0, Math.max(x - c[0], c[0] - x - CHUNK)), dz = Math.max(0, Math.max(z - c[2], c[2] - z - CHUNK)), d = (float) Math.hypot(dx, dz);
                if (d > reach || !inside(m, x, chunkLow[q] - 45, z, x + CHUNK, chunkHigh[q] + 25, z + CHUNK)) continue;
                if (chunkLow[q] < -1) seesSea = true;
                else if (chunkLow[q] < lake && inLake(x + CHUNK / 2, z + CHUNK / 2, 1.25f)) seesLake = true;
                int k = vis++;
                while (k > 0 && visDist[k - 1] > d) { visDist[k] = visDist[k - 1]; visChunk[k] = visChunk[k - 1]; visX[k] = visX[k - 1]; visZ[k] = visZ[k - 1]; k--; }
                visDist[k] = d; visChunk[k] = q; visX[k] = i * SIZE; visZ[k] = j * SIZE;
            }
        }
    }

    private static boolean inside(float[] m, float x0, float y0, float z0, float x1, float y1, float z1) {
        for (int i = 0; i < 3; i++) for (int s = -1; s <= 1; s += 2) {
            float a = m[3] + s * m[i], b = m[7] + s * m[4 + i], c = m[11] + s * m[8 + i], d = m[15] + s * m[12 + i];
            if (a * (a > 0 ? x1 : x0) + b * (b > 0 ? y1 : y0) + c * (c > 0 ? z1 : z0) + d < 0) return false;
        }
        return true;
    }

    private Prog use(String name, float[] m, float[] c, float clip) {
        Prog p = progs.get(name);
        GLES20.glUseProgram(p.id);
        p.m("vp", m);
        p.v3("cam", c); p.v3("sun", l.sun); p.v3("sunCol", l.sunCol); p.v3("lum", l.lum); p.v3("lumCol", l.lumCol);
        p.v3("zen", l.zen); p.v3("horS", l.horS); p.v3("horA", l.horA); p.v3("amb", l.amb);
        GLES20.glUniform4f(p.uniform("moon"), l.moon[0], l.moon[1], l.moon[2], l.moon[3]);
        p.f("fogD", l.fogD); p.f("time", clock); p.f("couv", l.couv); p.f("nuages", l.clouds); p.f("hiver", l.winter); p.f("automne", l.autumn);
        p.f("lit", l.lamps); p.f("eclair", flash); p.f("clip", clip); p.f("portee", portee);
        GLES20.glUniform4fv(p.uniform("lamp"), 4, near4, 0);
        String[] names = {"tapis", "pente", "sol", "grain", "hor", "sapin", "fond", "refl"};
        int[] tex = {texCarpet, texSlope, texGround, texGrain, texShade, texFir, texDepth, reflTex};
        int unit = 0;
        for (int i = 0; i < names.length; i++) {
            int u = p.uniform(names[i]);
            if (u < 0) continue;
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[i]);
            GLES20.glUniform1i(u, unit++);
        }
        return p;
    }

    private static void array(Prog p, String n, int size, int type, int stride, int offset) {
        int a = p.attribute(n);
        if (a < 0) return;
        GLES20.glEnableVertexAttribArray(a);
        GLES20.glVertexAttribPointer(a, size, type, false, stride, offset);
    }

    private static void done(Prog p, String... names) { for (String n : names) if (p.attribute(n) >= 0) GLES20.glDisableVertexAttribArray(p.attribute(n)); }

    private void scene(float[] m, float[] c, float clip, float level, float reach, boolean mirror, Mood mood) {
        portee = reach;
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthFunc(GLES20.GL_LESS);
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT | GLES20.GL_COLOR_BUFFER_BIT);

        Prog p = null;
        int shown = 0;
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, bufGround);
        for (int pass = 0; pass < 2; pass++) { // de près, un shader plus riche
            boolean first = true;
            for (; shown < vis; shown++) {
                boolean close = visDist[shown] < 420 && !mirror;
                if (close != (pass == 0)) break;
                if (first) {
                    if (p != null) done(p, "pos");
                    p = use(close ? "pres" : "terrain", m, c, clip);
                    p.f("eauY", level); p.f("maille", hm);
                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, bufGround);
                    first = false;
                }
                float d = visDist[shown];
                int lod = Math.min(3, (d < 500 ? 0 : d < 1200 ? 1 : d < 2400 ? 2 : 3) + (small || mirror ? 1 : 0));
                p.v2("off", visX[shown], visZ[shown]);
                array(p, "pos", 3, GLES20.GL_UNSIGNED_SHORT, 8, visChunk[shown] * SIDE * SIDE * 8);
                GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, lodBuf[lod]);
                GLES20.glDrawElements(GLES20.GL_TRIANGLES, lodCount[lod], GLES20.GL_UNSIGNED_SHORT, 0);
            }
        }
        if (p != null) done(p, "pos");

        p = use("arbre", m, c, clip);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, bufTrees);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, bufTreeIdx);
        for (int i = 0; i < vis && visDist[i] < reach; i++) {
            int q = visChunk[i];
            if (treeCount[q] == 0) continue;
            p.v2("off", visX[i], visZ[i]);
            array(p, "pos", 3, GLES20.GL_UNSIGNED_SHORT, 12, treeFirst[q] * 48);
            array(p, "inf", 4, GLES20.GL_UNSIGNED_BYTE, 12, treeFirst[q] * 48 + 8);
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, treeCount[q] * 6, GLES20.GL_UNSIGNED_SHORT, 0);
        }
        done(p, "pos", "inf");

        p = use("objet", m, c, clip);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, bufHouse);
        body(p);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, houseCount + (feast(mood) ? feastCount : 0));
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, bufBirds);
        body(p);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, bufBirdIdx);
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, birdCount, GLES20.GL_UNSIGNED_SHORT, 0);
        done(p, "pos", "nor", "col");

        if (!mirror && (seesLake || seesSea)) {
            p = use("eau", m, c, clip);
            p.f("vent", l.wind); p.f("pluie", l.rain);
            for (int i = 0; i < 2; i++) {
                if (!(i == 0 ? seesLake : seesSea)) continue;
                p.f("y", i == 0 ? lake : 0); p.f("sea", i);
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, i == 0 ? bufLake : bufSea);
                array(p, "pos", 2, GLES20.GL_FLOAT, 8, 0);
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, i == 0 ? lakeCount : seaCount);
            }
            done(p, "pos");
        }

        GLES20.glDepthFunc(GLES20.GL_LEQUAL);
        p = use("ciel", m, c, clip);
        invert(inv, m);
        p.m("inv", inv);
        p.f("stars", l.stars); p.f("phase", l.phase); p.f("rougeur", l.amber); p.f("noel", l.noel);
        p.v3("noelDir", STAR);
        quad(p);
    }

    /** L'étoile de Noël : au-dessus des chalets quand la mouette est posée. */
    private static final float[] STAR = {-.783f, .347f, -.516f};

    private static boolean feast(Mood m) { return m.event == Mood.NOEL || m.event == Mood.REVEILLON; }

    private static void body(Prog p) {
        array(p, "pos", 3, GLES20.GL_FLOAT, 40, 0);
        array(p, "nor", 3, GLES20.GL_FLOAT, 40, 12);
        array(p, "col", 4, GLES20.GL_FLOAT, 40, 24);
    }

    private void quad(Prog p) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, bufQuad);
        array(p, "pos", 2, GLES20.GL_FLOAT, 8, 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
        done(p, "pos");
    }

    private void falling(int h) {
        boolean rain = l.rain > 0;
        Prog p = progs.get("flocon");
        GLES20.glUseProgram(p.id);
        p.m("vp", vp); p.v3("cam", flight.cam);
        p.f("t", clock + 50); p.f("ph", h * .5f * Flight.FOCAL); p.f("rain", rain ? 1 : 0); p.f("vent", l.drift);
        float g = (float) Math.pow(Math.min(1, (l.amb[0] + l.amb[1] + l.amb[2]) / 3 * 1.6f + .05f), 1 / 2.2);
        GLES20.glUniform3f(p.uniform("k"), g * .95f, g * .98f, g);
        GLES20.glDepthMask(false);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, bufFlakes);
        array(p, "pos", 4, GLES20.GL_FLOAT, 20, 0);
        array(p, "e", 1, GLES20.GL_FLOAT, 20, 16);
        if (rain) GLES20.glDrawArrays(GLES20.GL_LINES, 0, (int) (flakeCount / 2 * l.rain) * 2);
        else GLES20.glDrawArrays(GLES20.GL_POINTS, 0, (int) (flakeCount * l.snow * .7f));
        done(p, "pos", "e");
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    // ------------------------------------------------------------------ lumières

    /** Les quatre lampes les plus proches : elles seules éclairent vraiment ce qui les entoure. */
    private void nearest() {
        float[] best = {1e12f, 1e12f, 1e12f, 1e12f};
        for (float[] v : lamps) {
            float dx = v[0] - flight.cam[0], dz = v[2] - flight.cam[2], d = dx * dx + dz * dz;
            for (int i = 0; i < 4; i++) if (d < best[i]) {
                for (int k = 3; k > i; k--) { best[k] = best[k - 1]; System.arraycopy(near4, k * 4 - 4, near4, k * 4, 4); }
                best[i] = d;
                System.arraycopy(v, 0, near4, i * 4, 4);
                break;
            }
        }
    }

    /** Un point de lumière, adouci par la brume qui nous en sépare. */
    private void spark(float x, float y, float z, float size, float r, float g, float b, float power) {
        if (power <= .003f || (glowCount + 1) * 7 > glow.length) return;
        float dx = x - flight.cam[0], dy = y - flight.cam[1], dz = z - flight.cam[2], d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        power *= (float) Math.exp(-Math.pow(d * l.fogD, 1.25));
        int k = glowCount++ * 7;
        glow[k] = x; glow[k + 1] = y; glow[k + 2] = z;
        glow[k + 3] = Math.max(size, d * .0045f); // de loin, une fenêtre reste un point
        glow[k + 4] = r * power; glow[k + 5] = g * power; glow[k + 6] = b * power;
    }

    private static float sin(double a) { return (float) Math.sin(a); }

    /** Une valeur entre 0 et 1, toujours la même pour les mêmes nombres. */
    private static float hash(double a, double b) { double v = Math.sin(a * 12.9898 + b * 78.233) * 43758.5453; return (float) (v - Math.floor(v)); }

    private void sparks(Mood mood, double t) {
        glowCount = 0;
        boolean halloween = mood.event == Mood.HALLOWEEN;
        float flame = halloween ? .55f + .25f * sin(t * 7) * sin(t * 3.1) : 1;
        for (int i = 0; i < windows.size(); i++) {
            float[] w = windows.get(i);
            spark(w[0], w[1], w[2], w[3], w[4], w[5], w[6], l.lamps * flame * (.96f + .04f * sin(t * .5 + i)));
        }
        if (l.lamps > 0) { // le phare : un éclat toutes les six secondes
            double q = (t % 6) / 6 - .5;
            float f = (float) Math.exp(-q * q * 81);
            spark(beacon[0], beacon[1], beacon[2], 12 + 46 * f, 1, .80f, .52f, l.lamps * (.22f + .75f * f));
        }
        if (l.winter > 0 || l.autumn > 0) for (int i = 0; i < Math.min(3, chimneys.size()); i++) { // les cheminées fument
            float[] c = chimneys.get(i);
            float grey = (l.amb[0] + l.amb[1] + l.amb[2]) / 3;
            for (int k = 0; k < 14; k++) {
                float q = (float) ((t * .05 + k / 14.0 + i * .37) % 1);
                spark(c[0] + (2 + 14 * l.wind) * q * q * 3 + q * sin(q * 7 + t * .25 + i * 2), c[1] + 9 * q, c[2] + q * sin(q * 5 + t * .2), 1.2f + 5 * q, .9f, .95f, 1, grey * .30f * sin(Math.PI * Math.min(1, q + .1)));
            }
        }
        if (feast(mood)) { // le sapin des fêtes : de petites lumières chaudes, qui respirent
            float y = ground(FEAST[0], FEAST[1]) - .2f, h = FEAST[2], power = .35f + .5f * Math.min(1, l.lamps);
            for (int i = 0; i < 46; i++) {
                float u = (i + .7f) / 46.7f, r = h * .235f * u + .05f, q = .62f + .38f * sin(t * (.8 + (i % 4) * .22) + i * 1.9);
                double a = i * 2.4;
                spark(FEAST[0] + r * (float) Math.cos(a), y + h * (1.0f - .88f * u), FEAST[1] + r * sin(a), .55f, 1, .68f, .30f, power * q);
            }
            spark(FEAST[0], y + h * .5f, FEAST[1], h * 2.0f, .22f, .11f, .035f, power);
            spark(FEAST[0], y + h * 1.03f, FEAST[1], 1.9f, 1, .85f, .55f, power * 1.2f);
        }
        if (mood.event == Mood.LUCIOLES && l.stars > .1f) for (int i = 0; i < 26; i++) { // soirs d'été, à la lisière
            float q = sin(t * (.5 + hash(i, 1)) + i * 2);
            if (q > .1f) spark(1236 + 26 * hash(i, 2) + 2 * sin(t * .2 + i), lake + 3 + 2.5f * hash(i, 3) + .5f * sin(t * .3 + i * 2), 1462 + 60 * (hash(i, 4) - .5f), .55f, .75f, .85f, .25f, q * .8f * l.stars);
        }
        flash = 0;
        if (mood.falling == Mood.STORM) { // un éclair au loin : les nuages s'allument, sans jamais blanchir l'écran
            double slot = Math.floor(t / 11), q = t - slot * 11 - 6 * hash(slot, 5);
            if (q > 0 && q < 1) flash = (float) (Math.exp(-q * 9) + (q > .22 ? .8 * Math.exp(-(q - .22) * 6) : 0));
        }
        if (mood.event == Mood.REVEILLON || mood.event == Mood.QUATORZE_JUILLET) for (int k = 0; k < 2; k++) firework(mood, t + k * 2.3, k);
        if (l.stars > .5f) shooting(mood, t);
    }

    /** Un feu d'artifice lointain, au-dessus de ce que l'on regarde : petit, lent, sans bruit. */
    private void firework(Mood mood, double t, int k) {
        double slot = Math.floor(t / 4.6), q = (t - slot * 4.6) / 2.8;
        if (q > 1) return;
        float side = hash(slot, k + 1) - .5f, up = .22f + .12f * hash(slot, k + 3), far = 900;
        float x = flight.cam[0] + far * (flight.dir[0] - side * .9f * flight.dir[2]), z = flight.cam[2] + far * (flight.dir[2] + side * .9f * flight.dir[0]), y = flight.cam[1] + far * up;
        float grow = 1 - (float) Math.pow(1 - q, 3.2), fade = (float) ((1 - q) * (1 - q)), radius = 55 + 45 * hash(slot, k + 6);
        float[][] tints = mood.event == Mood.REVEILLON ? new float[][]{{1, .75f, .40f}, {1, .90f, .72f}, {.92f, .58f, .30f}} : new float[][]{{.40f, .55f, 1}, {1, .92f, .85f}, {1, .34f, .30f}};
        float[] c = tints[(int) (hash(slot, k + 9) * 2.99f)];
        spark(x, y, z, radius * 4, c[0], c[1], c[2], .10f * fade);
        for (int i = 0; i < 90; i++) {
            float up1 = 2 * hash(i, slot + k) - 1, r = radius * (.45f + .55f * (float) Math.sqrt(hash(i, slot + 3))) * grow, flat = (float) Math.sqrt(1 - up1 * up1);
            double a = i * 2.399;
            for (int j = 0; j < 3; j++) { // trois points par étincelle : une courte traîne
                float b = r * (1 - j * .07f * (1 - (float) q));
                spark(x + b * flat * (float) Math.cos(a), y + b * up1 - (float) (26 * q * q), z + b * flat * sin(a), 7 - j * 1.6f, c[0], c[1], c[2], fade * (1.1f - j * .35f) * (q > .5 ? .55f + .45f * sin(t * 24 + i * 5) : 1));
            }
        }
    }

    /** Une étoile filante de temps en temps ; bien plus souvent pendant les Perséides. */
    private void shooting(Mood mood, double t) {
        double every = mood.event == Mood.PERSEIDES ? 7 : 55, slot = Math.floor(t / every), q = (t - slot * every - (every - 1) * hash(slot, 2)) / .8;
        if (q < 0 || q > 1) return;
        float side = hash(slot, 4) - .6f, up = .42f + .22f * hash(slot, 7), far = 3000, fade = sin(Math.PI * q);
        for (int i = 0; i < 26; i++) {
            float s = side + (float) (q * .28) - i * .0045f, h = up - (float) (q * .13) + i * .0021f;
            spark(flight.cam[0] + far * (flight.dir[0] - s * flight.dir[2]), flight.cam[1] + far * h, flight.cam[2] + far * (flight.dir[2] + s * flight.dir[0]), 15 - i * .4f, .85f, .92f, 1, 6 * fade * (1 - i / 26f) * (1 - i / 26f) * l.stars);
        }
    }

    private void glow(float[] m, int h) {
        if (glowCount == 0) return;
        Prog p = progs.get("lueur");
        GLES20.glUseProgram(p.id);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE);
        GLES20.glDepthMask(false);
        p.m("vp", m); p.v2("off", 0, 0); p.f("ph", h * .5f * Flight.FOCAL);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, bufGlow);
        array(p, "pos", 4, GLES20.GL_FLOAT, 28, 0);
        array(p, "col", 3, GLES20.GL_FLOAT, 28, 16);
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, glowCount);
        done(p, "pos", "col");
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    // ------------------------------------------------------------------ matrices (rangées par colonnes)

    private void look(float[] e, float[] f, float roll) {
        float rx = -f[2], rz = f[0], n = (float) Math.sqrt(rx * rx + rz * rz);
        rx /= n; rz /= n;
        float ux = -rz * f[1], uy = rz * f[0] - rx * f[2], uz = rx * f[1], c = (float) Math.cos(roll), s = (float) Math.sin(roll);
        float ax = rx * c + ux * s, ay = uy * s, az = rz * c + uz * s, bx = ux * c - rx * s, by = uy * c, bz = uz * c - rz * s;
        float[] m = {ax, bx, -f[0], 0, ay, by, -f[1], 0, az, bz, -f[2], 0, -(ax * e[0] + ay * e[1] + az * e[2]), -(bx * e[0] + by * e[1] + bz * e[2]), f[0] * e[0] + f[1] * e[1] + f[2] * e[2], 1};
        System.arraycopy(m, 0, view, 0, 16);
    }

    static void multiply(float[] out, float[] a, float[] b) {
        for (int i = 0; i < 4; i++) for (int j = 0; j < 4; j++) {
            float s = 0;
            for (int k = 0; k < 4; k++) s += a[k * 4 + j] * b[i * 4 + k];
            out[i * 4 + j] = s;
        }
    }

    static void invert(float[] out, float[] in) {
        double[][] m = new double[4][8];
        for (int i = 0; i < 4; i++) { for (int j = 0; j < 4; j++) m[i][j] = in[i * 4 + j]; m[i][4 + i] = 1; }
        for (int i = 0; i < 4; i++) {
            int p = i;
            for (int j = i + 1; j < 4; j++) if (Math.abs(m[j][i]) > Math.abs(m[p][i])) p = j;
            double[] r = m[i]; m[i] = m[p]; m[p] = r;
            double d = m[i][i];
            for (int k = 0; k < 8; k++) m[i][k] /= d;
            for (int j = 0; j < 4; j++) if (j != i) { double f = m[j][i]; for (int k = 0; k < 8; k++) m[j][k] -= f * m[i][k]; }
        }
        for (int i = 0; i < 4; i++) for (int j = 0; j < 4; j++) out[i * 4 + j] = (float) m[i][4 + j];
    }
}
