// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * Les images d'un paysage Lumen, prêtes à animer : ciel, calques du lointain au proche, eau, nuages,
 * brume. Le ciel est peint ici, soleil à sa place ; le relief est un mélange des deux images qui encadrent la
 * lumière du moment (voir Light). Tout ce qui ne bouge pas est posé une fois pour toutes ici, hors du thread principal (neige
 * au sol, étoiles, reflet du lac) : l'animation n'a plus que quelques images à faire glisser.
 * Images et plan.txt produits par tools/scenes.py.
 */
final class SceneArt {
    /** Largeur et hauteur des images d'origine : toutes les positions sont dans ce repère. */
    static final float W = 1920, H = 1080;
    /** Pixels par unité de ce repère dans les fichiers (2560 de large) : la caméra peut s'approcher sans rien rendre flou. */
    static final float DETAIL = 4 / 3f;

    final String scene;
    /** Lumière dans laquelle ces images ont été peintes. */
    final Light light;
    final Mood mood;
    Bitmap sky, clouds, cover, mist, water, ripples, moon;
    /** Le paysage à plat et en petit, pour le verre de l'interface et le fondu. */
    Bitmap glass;
    Bitmap[] layers;
    /** Haut de chaque calque, en pixels d'origine. */
    float[] tops;
    /** Couleurs du moment et de la météo, une par calque ; null = image telle quelle. */
    ColorFilter skyTone, cloudTone, mistTone;
    ColorFilter[] tones;
    /** Pixels chargés par unité du repère : jusqu'à DETAIL, moins sur une petite TV ou une TV à 1 Go. */
    final float k;
    /** Ligne d'eau (fraction de la hauteur), -1 sans eau ; calques devant l'eau ; mer ou lac. */
    final float waterY;
    final int front;
    final boolean sea, scrolls;
    /** Place du soleil ou de la lune pour chaque image de Light.NAMES : x, y. */
    private final float[][] suns = new float[Light.NAMES.length][], skies = new float[Light.NAMES.length][], halos = new float[Light.NAMES.length][];
    /** Hauteur de ciel visible, en pixels d'origine. */
    private final float skyH;
    /** Bas de la nappe de nuages (fraction de la hauteur). */
    final float cloudBase;
    /** Fenêtres (x, y, largeur, hauteur…), sapin (x, pied, hauteur) et phare (x, y), en fractions. */
    final float[] windows, tree, beacon;

    static boolean handles(String path) { return path != null && path.startsWith("paysages/"); }

    /** Chargement (hors du thread principal) ; null si une image manque ou si la mémoire ne suffit pas. */
    static SceneArt load(Context c, String path, Light light, Mood mood, float k) {
        SceneArt a = null;
        try {
            a = new SceneArt(c, path, light, mood, k);
            a.build(c);
            a.glass = a.still(640);
            return a;
        } catch (Exception | OutOfMemoryError e) {
            if (a != null) a.recycle();
            return null;
        }
    }

    /** Image à plat du paysage (galerie, téléphone), sans météo ni animation. */
    static Bitmap flat(Context c, String path, int width) {
        SceneArt a = load(c, path, Light.of(path.substring(path.lastIndexOf('/') + 1)), Mood.of(java.util.Calendar.getInstance(), 1, 10, 0, false), width / W);
        if (a == null) return null;
        Bitmap b = a.still(width);
        a.recycle();
        return b;
    }

    private SceneArt(Context c, String path, Light light, Mood mood, float k) throws Exception {
        String[] p = path.split("/"); // paysages/<scène>/<moment>
        scene = p[1];
        this.light = light;
        this.mood = mood;
        this.k = k;
        Map<String, float[]> plan = new HashMap<>();
        for (String l : read(c, dir() + "plan.txt").split("\n")) {
            int eq = l.indexOf('=');
            if (eq <= 0) continue;
            String[] v = l.substring(eq + 1).trim().split(" ");
            float[] f = new float[v.length];
            for (int i = 0; i < v.length; i++) f[i] = Float.parseFloat(v[i]);
            plan.put(l.substring(0, eq), f);
        }
        tops = plan.get("tops");
        waterY = one(plan, "eau", -1);
        cloudBase = one(plan, "nuages", .5f);
        front = (int) one(plan, "devant", 0);
        sea = one(plan, "mer", 0) > 0;
        scrolls = one(plan, "defile", 0) > 0;
        skyH = one(plan, "ciel", H);
        for (int i = 0; i < Light.NAMES.length; i++) {
            suns[i] = plan.get("astre_" + Light.NAMES[i]);
            skies[i] = plan.get("ciel_" + Light.NAMES[i]);
            halos[i] = plan.get("halo_" + Light.NAMES[i]);
        }
        windows = list(plan, "fenetres");
        tree = list(plan, "sapin");
        beacon = list(plan, "phare");
    }

    private static float one(Map<String, float[]> m, String key, float def) { float[] f = m.get(key); return f == null ? def : f[0]; }
    private static float[] list(Map<String, float[]> m, String key) { float[] f = m.get(key); return f == null ? new float[0] : f; }
    private String dir() { return "paysages/" + scene + "/"; }

    private void build(Context c) throws Exception {
        sky = paintSky();
        if (light.dark() > 0 && mood.overcast < .9f) milkyWay(c);
        layers = new Bitmap[tops.length];
        for (int i = 0; i < layers.length; i++) {
            layers[i] = blend(c, "_" + i + ".webp", k / DETAIL, false);
            if (mood.winter) coat(c, i, "neige_", snowTint(), i == layers.length - 1 ? 170 : 215);
            else if (mood.autumn) coat(c, i, "automne_", goldTint(), 235);
        }
        // nuages et brume sont flous par nature : moins de pixels suffisent
        float soft = Math.min(1f, k * .9f);
        if (mood.clouds > 0 && mood.overcast < .9f) clouds = blend(c, "_nuages.webp", Math.min(1f, k * .75f), true);
        if (mood.overcast > 0) cover = image(c, "paysages/couvert.webp", soft * .75f);
        mist = image(c, "paysages/brume.webp", soft * .75f);
        colors();
        if (light.dark() > 0 && mood.overcast < .5f) { stars(); moon = moon(Math.round(moonRadius() * 2 * k)); }
        if (sea) water = blend(c, "_eau.webp", k / DETAIL, false);
        else if (waterY > 0) water = mirror();
        if (waterY > 0) ripples = glints(c, Math.min(1f, k));
    }

    /** L'image de la lumière du moment : mélange des deux qui l'encadrent. soft : transparences différentes (nuages). */
    private Bitmap blend(Context c, String file, float k, boolean soft) throws Exception {
        Bitmap a = image(c, dir() + Light.NAMES[light.from] + file, k);
        if (light.mix <= 0) return a;
        Bitmap b = image(c, dir() + Light.NAMES[light.to] + file, k);
        Canvas q = new Canvas(a);
        int t = Math.round(255 * light.mix);
        if (soft) q.drawColor((255 - t) << 24, PorterDuff.Mode.DST_IN);
        Paint p = new Paint();
        p.setAlpha(t);
        p.setXfermode(new PorterDuffXfermode(soft ? PorterDuff.Mode.ADD : PorterDuff.Mode.SRC_ATOP));
        q.drawBitmap(b, 0, 0, p);
        b.recycle();
        return a;
    }

    // ------------------------------------------------------------------ soleil et ciel

    /** Le soleil suit une pente douce depuis l'endroit où il se lève, ou vers celui où il se couche. */
    float sunX(Light l) {
        float side = Sky.lat() < 0 ? -.012f : .012f;
        return suns[l.rising ? Light.AUBE : Light.SOIR][0] + (l.alt - Light.GOLD) * (l.rising ? side : -side);
    }
    float sunY(Light l) { return suns[l.rising ? Light.AUBE : Light.SOIR][1] - (l.alt - Light.GOLD) * (l.alt > Light.GOLD ? .042f : .022f); }
    /** Plein jour : le soleil est au-dessus de l'image. */
    float noonX() { return suns[Light.JOUR][0]; }
    float noonY() { return suns[Light.JOUR][1]; }

    /**
     * Le ciel : dégradé du moment et halo autour du soleil, calculés sur une grille puis lissés point par
     * point, avec un grain imperceptible pour qu'aucune bande ne se voie dans les dégradés.
     */
    private Bitmap paintSky() {
        final int cell = 8;
        int w = Math.round(W * k), h = Math.round(skyH * k), gw = w / cell + 2, gh = h / cell + 2;
        float[] g = new float[gw * gh * 3], one = new float[3];
        for (int part = 0; part < (light.mix > 0 ? 2 : 1); part++) {
            int key = part == 0 ? light.from : light.to;
            float sx = key == Light.JOUR ? noonX() : sunX(light), sy = key == Light.JOUR ? noonY() : sunY(light);
            float[] halo = halos[key].clone();
            if (key == Light.AUBE || key == Light.SOIR) { // plus il monte, plus il est blanc
                float white = Light.ease(Light.GOLD, 7, light.alt);
                for (int c = 0; c < 3; c++) halo[c] += (new float[]{255, 246, 228}[c] - halo[c]) * white;
            }
            for (int j = 0; j < gh; j++) {
                float v = j * cell / k / H;
                float day = light.day(v / .5f), share = part == 0 ? 1 - day : day;
                ramp(skies[key], v, one);
                for (int i = 0; i < gw; i++) {
                    float u = i * cell / k / W, t = 0;
                    if (halo[3] > 0) {
                        double d = Math.hypot((u - sx) * 16 / 9, (v - sy) * 1.35);
                        t = Math.min(1, halo[3] * (float) (Math.exp(-Math.pow(d / .42, 1.25)) + .75 * Math.exp(-Math.pow(d / .10, 1.25))));
                    }
                    for (int c = 0; c < 3; c++) g[(j * gw + i) * 3 + c] += share * (one[c] + (halo[c] - one[c]) * t);
                }
            }
        }
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        int[] row = new int[w];
        int seed = 12345;
        for (int y = 0; y < h; y++) {
            float fy = (y % cell) / (float) cell;
            int o = y / cell * gw * 3, o2 = o + gw * 3;
            for (int x = 0; x < w; x++) {
                float fx = (x % cell) / (float) cell;
                int i = x / cell * 3, px = 0xFF;
                seed = seed * 1664525 + 1013904223;
                float grain = ((seed >>> 24) + (seed >>> 16 & 255)) / 255f - .5f; // autour de l'arrondi, sur un niveau de chaque côté
                for (int c = 0; c < 3; c++, i++) {
                    float top = g[o + i] + (g[o + i + 3] - g[o + i]) * fx, low = g[o2 + i] + (g[o2 + i + 3] - g[o2 + i]) * fx;
                    px = px << 8 | Math.max(0, Math.min(255, (int) (top + (low - top) * fy + grain)));
                }
                row[x] = px;
            }
            b.setPixels(row, 0, w, 0, y, w, 1);
        }
        b.setHasAlpha(false); // le ciel est plein : dessiné sans mélange, plus vite
        b.setDensity(Bitmap.DENSITY_NONE);
        return b;
    }

    /** Couleur d'un dégradé (hauteur, rouge, vert, bleu…) à la hauteur v. */
    private static void ramp(float[] stops, float v, float[] out) {
        int i = 0;
        while (i + 8 < stops.length && v > stops[i + 4]) i += 4;
        float t = Math.max(0, Math.min(1, (v - stops[i]) / (stops[i + 4] - stops[i])));
        for (int c = 0; c < 3; c++) out[c] = stops[i + 1 + c] + (stops[i + 5 + c] - stops[i + 1 + c]) * t;
    }

    /** La Voie lactée s'ajoute au ciel à mesure que la nuit se fait. */
    private void milkyWay(Context c) throws Exception {
        Bitmap b = image(c, "paysages/voie.jpg", k / DETAIL);
        Paint q = new Paint();
        q.setAlpha((int) (255 * light.dark()));
        q.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        new Canvas(sky).drawBitmap(b, 0, 0, q);
        b.recycle();
    }

    // ------------------------------------------------------------------ couleurs

    /** Couleur de l'air (brume, lointain noyé) selon le moment. */
    int air() { return light.tint(0xFF26344F, 0xFF5C6A92, 0xFFC9ACB6, 0xFFA8747A, 0xFFA9BCCB); }

    /** Ciel bouché : plus gris et plus sourd que l'air du moment. */
    private int lead() { return light.tint(0xFF26324C, 0xFF38435C, 0xFF7F7886, 0xFF464A5A, 0xFF76838F); }

    /** Lumière reçue par les nuages. */
    int cloudLight() { return light.tint(0xFF39486A, 0xFF8A92BC, 0xFFFFD2C4, 0xFFF2A088, 0xFFFFFFFF); }

    private void colors() {
        float o = mood.overcast;
        skyTone = blend(1 - .75f * o, 1, lead(), .80f * o);
        cloudTone = new PorterDuffColorFilter(mix(cloudLight(), lead(), .3f + .65f * o), PorterDuff.Mode.MULTIPLY);
        mistTone = new PorterDuffColorFilter(mix(air(), lead(), .8f * o), PorterDuff.Mode.MULTIPLY);
        tones = new ColorFilter[layers.length];
        int fogColor = mix(air(), lead(), .9f * o);
        for (int i = 0; i < tones.length; i++) {
            float far = layers.length < 2 ? 1 : 1 - i / (float) (layers.length - 1); // 1 = lointain, 0 = premier plan
            float f = .74f * mood.fog * (.06f + .94f * far) + .22f * o * far;
            tones[i] = blend(1 - .65f * o, 1 + o * light.pick(.25f, .05f, -.22f, -.22f, -.22f), fogColor, Math.min(.9f, f));
        }
    }

    static int mix(int a, int b, float t) {
        int r = 0xFF;
        for (int s = 16; s >= 0; s -= 8) r = r << 8 | Math.round(((a >> s) & 255) * (1 - t) + ((b >> s) & 255) * t);
        return r;
    }

    /** Désature, assombrit, puis fond vers une couleur ; null si rien ne change (dessin plus rapide). */
    private static ColorFilter blend(float sat, float gain, int color, float t) {
        if (sat > .995f && gain > .995f && t < .005f) return null;
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(sat);
        float g = gain * (1 - t);
        m.postConcat(new ColorMatrix(new float[]{
                g, 0, 0, 0, ((color >> 16) & 255) * t,
                0, g, 0, 0, ((color >> 8) & 255) * t,
                0, 0, g, 0, (color & 255) * t,
                0, 0, 0, 1, 0}));
        return new ColorMatrixColorFilter(m);
    }

    // ------------------------------------------------------------------ ce qui est posé une fois pour toutes

    /** Un masque teinté à la lumière du moment, posé sur le relief et les sapins : neige, ou mélèzes dorés. */
    private void coat(Context c, int i, String mask, int tint, int alpha) throws Exception {
        if (covered == null) covered = java.util.Arrays.asList(c.getAssets().list("paysages/" + scene));
        if (!covered.contains(mask + i + ".webp")) return; // ce calque n'en a pas (mer de nuages…)
        Bitmap m = image(c, dir() + mask + i + ".webp", k / DETAIL);
        Paint q = new Paint(Paint.FILTER_BITMAP_FLAG);
        q.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        q.setColorFilter(stencil(tint));
        q.setAlpha(alpha);
        new Canvas(layers[i]).drawBitmap(m, null, new Rect(0, 0, layers[i].getWidth(), layers[i].getHeight()), q);
        m.recycle();
    }

    /** Une image en gris devient une encre de cette couleur, d'autant plus opaque que le gris est clair. */
    private static ColorFilter stencil(int tint) {
        return new ColorMatrixColorFilter(new ColorMatrix(new float[]{
                0, 0, 0, 0, tint >> 16 & 255, 0, 0, 0, 0, tint >> 8 & 255, 0, 0, 0, 0, tint & 255, 1, 0, 0, 0, 0}));
    }

    /** Les rides de lumière qui courent sur l'eau, à la couleur du ciel. */
    private Bitmap glints(Context c, float scale) throws Exception {
        Bitmap m = image(c, "paysages/rides.webp", scale), b = Bitmap.createBitmap(m.getWidth(), m.getHeight(), Bitmap.Config.ARGB_8888);
        Paint q = new Paint();
        q.setColorFilter(stencil(mix(cloudLight(), lead(), .7f * mood.overcast)));
        new Canvas(b).drawBitmap(m, null, new Rect(0, 0, b.getWidth(), b.getHeight()), q);
        m.recycle();
        return b;
    }

    private java.util.List<String> covered;

    private int snowTint() { return light.tint(0xFF7F96C4, 0xFF97A8D2, 0xFFDCC8D6, 0xFFC89CA8, 0xFFE4EDF8); }

    private int goldTint() { return light.tint(0xFF3C3A3A, 0xFF524A50, 0xFFC98A48, 0xFFD07A34, 0xFFD39A3C); }

    /** Les étoiles fixes ; celles qui scintillent sont dessinées par LivingScene. */
    private void stars() {
        Canvas c = new Canvas(sky);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        Random r = new Random(11);
        float horizon = Math.min(sky.getHeight(), .5f * H * k);
        for (int i = 0; i < 620; i++) {
            float m = r.nextFloat(), y = (float) Math.pow(r.nextFloat(), 1.35);
            m = m * m * m;
            int a = (int) ((40 + 190 * m) * (1 - .75f * y) * light.dark());
            int hue = i % 9 == 0 ? 0xFFE2C4 : i % 5 == 0 ? 0xC4D6FF : 0xF2F5FF;
            q.setColor(a << 24 | hue);
            c.drawCircle(r.nextFloat() * W * k, y * horizon, (.55f + .75f * m) * Math.max(.7f, k), q);
        }
    }

    float moonRadius() { return mood.event == Mood.HALLOWEEN ? 48 : 27; }
    /** Halloween : une lune basse et ambrée, toujours pleine. Sinon la vraie phase du soir. */
    float moonX(Light l) { return mood.event == Mood.HALLOWEEN ? .66f : suns[Light.NUIT][0] + (Sky.lat() < 0 ? -.12f : .12f) * l.course; }
    float moonY(Light l) { return mood.event == Mood.HALLOWEEN ? .25f : suns[Light.NUIT][1] + .09f * l.course * l.course; }

    /** Part éclairée de la Lune, 0 (nouvelle) à 1 (pleine). */
    float moonLight() {
        if (mood.event == Mood.HALLOWEEN) return 1;
        return (float) (.5 - .5 * Math.cos(2 * Math.PI * Sky.moonAge(System.currentTimeMillis()) / 29.530588853));
    }

    /** La Lune, point par point : une sphère éclairée de côté, avec ses mers sombres. */
    private Bitmap moon(int size) {
        if (size < 8) return null;
        boolean amber = mood.event == Mood.HALLOWEEN;
        double phase = amber ? Math.PI : 2 * Math.PI * Sky.moonAge(System.currentTimeMillis()) / 29.530588853;
        // direction du soleil vue de la Lune : pleine = de face ; croissante = éclairée à droite (hémisphère nord)
        double lx = Math.sin(phase), lz = -Math.cos(phase);
        if (Sky.lat() < 0) lx = -lx;
        float[][] seas = {{-.30f, -.42f, .30f}, {-.55f, -.02f, .32f}, {-.38f, .34f, .20f}, {.12f, -.34f, .20f}, {.34f, -.16f, .20f}, {.50f, .08f, .15f}, {-.08f, .02f, .24f}, {.10f, .30f, .13f}, {.60f, -.34f, .11f}};
        int[] px = new int[size * size];
        float r = size / 2f;
        for (int j = 0; j < size; j++) for (int i = 0; i < size; i++) {
            float x = (i + .5f - r) / (r - 1), y = (j + .5f - r) / (r - 1), d = (float) Math.sqrt(x * x + y * y);
            float edge = Math.max(0, Math.min(1, (1 - d) * (r - 1) + .5f));
            if (edge <= 0) continue;
            double z = Math.sqrt(Math.max(0, 1 - d * d));
            double lit = Math.max(0, Math.min(1, (x * lx + z * lz) * 5 + .15)) * (.82 + .18 * z);
            float dark = 0;
            for (float[] s : seas) {
                float q = ((x - s[0]) * (x - s[0]) + (y - s[1]) * (y - s[1])) / (s[2] * s[2]);
                dark += (float) Math.exp(-q * q) * (amber ? .13f : .20f);
            }
            double v = lit * (1 - Math.min(.36f, dark));
            int a = (int) (255 * edge * Math.min(1, .05 + lit * 1.1));
            int red = (int) (252 * v), g = (int) ((amber ? 190 : 247) * v), b = (int) ((amber ? 118 : 234) * v);
            px[j * size + i] = a << 24 | red << 16 | g << 8 | b;
        }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888);
    }

    /** Le lac : ce qui est au-dessus de l'eau, retourné, assombri vers nous. Un peu moins de pixels : les rides font le détail. */
    private Bitmap mirror() {
        float s = k * .75f, wy = waterY * H;
        int w = Math.max(1, Math.round(W * s)), h = Math.max(1, Math.round((H - wy) * s));
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint q = new Paint(Paint.FILTER_BITMAP_FLAG);
        c.save();
        c.scale(1, -1);
        c.translate(0, -wy * s);
        q.setColorFilter(skyTone);
        put(c, sky, 0, s, q);
        veil(c, s, q);
        for (int i = 0; i < layers.length - front; i++) { q.setColorFilter(tones[i]); put(c, layers[i], tops[i], s, q); }
        c.restore();
        q.setColorFilter(null);
        q.setShader(new LinearGradient(0, 0, 0, h, new int[]{0x2E04080F, 0x7804080F, 0xE004080F}, new float[]{0, .45f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, q);
        return b;
    }

    /** Part visible de la nappe de nuages : discrète par ciel dégagé, cachée par le ciel bouché. */
    float veil() { return Math.min(1, .30f + .75f * mood.clouds) * (1 - mood.overcast); }

    private void veil(Canvas c, float s, Paint q) {
        if (clouds == null) return;
        q.setAlpha((int) (255 * veil()));
        c.drawBitmap(clouds, null, new RectF(-.05f * W * s, 0, 1.05f * W * s, cloudBase * H * s), q);
        q.setAlpha(255);
    }

    private void put(Canvas c, Bitmap b, float top, float s, Paint q) {
        c.drawBitmap(b, null, new RectF(0, top * s, W * s, top * s + b.getHeight() / k * s), q);
    }

    /** Le paysage à plat, sans animation : verre de l'interface, aperçus. */
    Bitmap still(int width) {
        float s = width / W;
        Bitmap b = Bitmap.createBitmap(width, Math.round(H * s), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(0xFF05070C);
        Paint q = new Paint(Paint.FILTER_BITMAP_FLAG);
        q.setColorFilter(skyTone);
        put(c, sky, 0, s, q);
        veil(c, s, q);
        for (int i = 0; i <= layers.length; i++) {
            q.setColorFilter(null);
            if (i == layers.length - front && water != null) c.drawBitmap(water, null, new RectF(0, waterY * H * s, W * s, H * s), q);
            if (i == layers.length) break;
            q.setColorFilter(tones[i]);
            put(c, layers[i], tops[i], s, q);
        }
        return b;
    }

    /** Couleur du haut du ciel, telle qu'on la voit : la caméra y monte entre deux paysages. */
    int zenith() {
        float[] one = new float[3], sum = new float[3];
        for (int part = 0; part < 2; part++) {
            ramp(skies[part == 0 ? light.from : light.to], 0, one);
            float day = light.mix > 0 ? light.day(0) : 0, share = part == 0 ? 1 - day : day;
            for (int i = 0; i < 3; i++) sum[i] += share * one[i];
        }
        return mix(0xFF000000 | Math.round(sum[0]) << 16 | Math.round(sum[1]) << 8 | Math.round(sum[2]), lead(), .8f * mood.overcast);
    }

    /**
     * Confie les images à la puce graphique (Android 8 et plus) : elles ne sont plus gardées deux fois en
     * mémoire, et ne repassent plus jamais par le processeur. Après cela, still() ne peut plus servir.
     */
    void toGpu() {
        if (android.os.Build.VERSION.SDK_INT < 26) return;
        sky = gpu(sky); clouds = gpu(clouds); cover = gpu(cover); mist = gpu(mist); water = gpu(water); ripples = gpu(ripples);
        for (int i = 0; i < layers.length; i++) layers[i] = gpu(layers[i]);
    }

    private static Bitmap gpu(Bitmap b) {
        if (b == null) return null;
        try {
            Bitmap g = b.copy(Bitmap.Config.valueOf("HARDWARE"), false);
            if (g == null) return b;
            b.recycle();
            return g;
        } catch (RuntimeException | OutOfMemoryError e) { return b; } // l'image ordinaire marche aussi
    }

    void recycle() {
        for (Bitmap b : new Bitmap[]{sky, clouds, cover, mist, water, ripples, moon}) if (b != null) b.recycle();
        if (layers != null) for (Bitmap b : layers) if (b != null) b.recycle();
    }

    // ------------------------------------------------------------------ fichiers

    private static Bitmap image(Context c, String path, float k) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inMutable = true;
        int half = 1;
        while (k * half * 2 <= 1f) half *= 2; // grande réduction : par moitiés dès la lecture, puis au plus juste
        o.inSampleSize = half;
        float left = k * half;
        if (left < .99f) { o.inScaled = true; o.inDensity = 1000; o.inTargetDensity = Math.round(1000 * left); }
        try (InputStream in = c.getAssets().open(path)) {
            Bitmap b = BitmapFactory.decodeStream(in, null, o);
            if (b == null) throw new java.io.IOException(path);
            if (!b.isMutable()) { Bitmap m = b.copy(Bitmap.Config.ARGB_8888, true); b.recycle(); b = m; }
            b.setDensity(Bitmap.DENSITY_NONE);
            return b;
        }
    }

    private static String read(Context c, String path) throws Exception {
        try (InputStream in = c.getAssets().open(path)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[2048];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toString("UTF-8");
        }
    }
}
