// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/**
 * Un paysage Lumen qui vit : nuages et brume qui glissent entre les montagnes, eau qui ondule,
 * étoiles, vraie lune, fenêtres allumées le soir ; la météo et la date y ajoutent leur part (voir
 * Mood). Les images viennent de SceneArt ; ici, on ne fait que les poser au bon endroit, 20 fois par
 * seconde (30 quand quelque chose va vite), sans rien allouer. S'arrête dès que le fond est caché.
 * La lumière du jour avance de deux façons : le soleil, la lune, les étoiles et les fenêtres à chaque
 * light(), les images par glide(), quelques secondes de fondu toutes les quelques minutes.
 */
final class LivingScene extends View {
    /** Pause globale (Lumen en arrière-plan, appli ouverte…). */
    static volatile boolean paused;

    private static final long SLOW_MS = 50, FAST_MS = 33;
    private static final float W = SceneArt.W, H = SceneArt.H;
    /** Mer de nuages : défilement des calques, du lointain au proche, en pixels d'origine par seconde. */
    private static final float[] SCROLL = {1f, 1.9f, 2.9f, 5.2f, 8f};
    private static final int STRIPS = 80;

    /** Durée du passage d'une lumière à la suivante. */
    static final long GLIDE_MS = 4000;

    private SceneArt a;
    /** Les images de la lumière précédente, le temps du fondu. */
    private SceneArt was;
    private long glideAt;
    private float glide = 1;
    private Light l;
    private final boolean animated;
    private boolean night;
    private final long t0 = SystemClock.uptimeMillis();
    private final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sun = new Paint(), lamp = new Paint(), shade = new Paint(), gleam = new Paint();
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private final Path wing = new Path();
    private final Random rnd = new Random();
    private final float[] tw = new float[46 * 4];     // étoiles qui scintillent : x, y, phase, taille
    private final float[] glint = new float[80 * 4];  // éclats sur l'eau : x, y, phase, longueur
    private final float[] fly = new float[16 * 4];    // lucioles : x, y, phase, rythme
    private final float[] rings = new float[18 * 3];  // ronds de pluie : x, y, départ
    // passages : étoile filante, vol d'oiseaux (ou de chauves-souris), bouquet de feu d'artifice
    private float shootAt = 7, shootX = .4f, shootY = .1f, flockAt = 14, flockY = .18f, flockDir = 1, burstAt = 2, burstX = .5f, burstY = .2f, burstR = 80, flashAt = 6, flashX = .4f;
    private int burstTint = 0xFFF3DC;
    private float t;
    private boolean fast;

    LivingScene(Context c, SceneArt art, boolean animated) {
        super(c);
        a = art;
        this.animated = animated;
        // la pluie et la neige tombent dans une autre vue : ce calque évite de redessiner le paysage à chaque goutte
        setLayerType(LAYER_TYPE_HARDWARE, null);
        Random r = new Random(7);
        for (int i = 0; i < tw.length; i += 4) {
            tw[i] = r.nextFloat(); tw[i + 1] = (float) Math.pow(r.nextFloat(), 1.4) * .42f;
            tw[i + 2] = r.nextFloat() * 6.28f; tw[i + 3] = .9f + r.nextFloat() * r.nextFloat() * 1.5f;
        }
        for (int i = 0; i < glint.length; i += 4) {
            float d = (float) Math.pow(r.nextFloat(), 1.6);
            glint[i] = (float) (r.nextGaussian() * (.012 + .06 * d)); glint[i + 1] = .012f + .80f * d;
            glint[i + 2] = r.nextFloat() * 6.28f; glint[i + 3] = 3 + 17 * d * (.5f + r.nextFloat());
        }
        for (int i = 0; i < fly.length; i += 4) {
            fly[i] = r.nextFloat(); fly[i + 1] = .60f + r.nextFloat() * .22f; fly[i + 2] = r.nextFloat() * 6.28f; fly[i + 3] = .5f + r.nextFloat() * .6f;
        }
        for (int i = 0; i < rings.length; i += 3) rings[i + 2] = -r.nextFloat() * 1.6f;
        light(art.light);
        lamp.setShader(halo(0xFFB45E));
        gleam.setShader(halo(0xFFFFFF));
        shade.setShader(new LinearGradient(0, .62f * H, 0, H, 0x0004060C, 0x9004060C, Shader.TileMode.CLAMP));
    }

    /** Halo doux de rayon 1, mis à l'échelle au dessin. */
    private static Shader halo(int rgb) {
        return new RadialGradient(0, 0, 1, new int[]{0xFF000000 | rgb, 0x66000000 | rgb, 0x1E000000 | rgb, rgb}, new float[]{0, .22f, .55f, 1}, Shader.TileMode.CLAMP);
    }

    SceneArt art() { return a; }

    /** Avance le soleil, la lune, les étoiles et les fenêtres, sans toucher aux images. */
    void light(Light now) {
        l = now;
        night = l.alt < -7; // plus aucune lueur du soleil : c'est la lune qui éclaire
        int moon = a.mood.event == Mood.HALLOWEEN ? 0xE0A060 : 0xA9BFEA;
        sun.setShader(halo((night ? moon : l.tint(moon, 0xFFFFA070, 0xFFFFD0A0, 0xFFFFB878, 0xFFFFF8E4)) & 0xFFFFFF));
        if (!animated) invalidate();
    }

    /**
     * Le même paysage, un peu plus tard : ses images prennent la place des précédentes en fondu, sans que
     * les nuages ni l'eau ne sautent. Elles partent d'abord une à une vers la puce graphique : pas d'à-coup.
     */
    void glide(final SceneArt next) {
        finishGlide();
        final Bitmap[] b = {next.sky, next.clouds, next.water, next.moon};
        final int n = b.length + next.layers.length;
        final SceneArt from = a;
        for (int i = 0; i < n; i++) {
            final Bitmap one = i < b.length ? b[i] : next.layers[i - b.length];
            if (one != null && animated && Build.VERSION.SDK_INT >= 24) postDelayed(new Runnable() {
                @Override public void run() { if (a == next && !one.isRecycled()) one.prepareToDraw(); }
            }, 100 * i);
        }
        was = from;
        a = next;
        glide = 0;
        glideAt = SystemClock.uptimeMillis() + (animated ? 100 * n : 0);
        if (!animated) finishGlide();
        invalidate();
    }

    private void finishGlide() {
        glide = 1;
        if (was == null) return;
        final SceneArt old = was;
        was = null;
        postDelayed(new Runnable() { @Override public void run() { old.recycle(); } }, 200); // l'image à l'écran s'en sert peut-être encore
    }

    /** Libère toutes les images. */
    void recycle() {
        if (was != null) was.recycle();
        was = null;
        a.recycle();
    }

    /** Reprend l'animation après une pause. */
    void resume() { if (animated && isShown()) again(SLOW_MS); }

    private final Runnable redraw = new Runnable() { @Override public void run() { invalidate(); } };

    /** Une seule relance en attente, même après plusieurs reprises : la cadence ne s'emballe pas. */
    private void again(long ms) { removeCallbacks(redraw); postDelayed(redraw, ms); }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0 || a.sky.isRecycled()) return;
        t = animated ? (SystemClock.uptimeMillis() - t0) / 1000f : 0;
        if (was != null) {
            glide = Light.ease(0, 1, (SystemClock.uptimeMillis() - glideAt) / (float) GLIDE_MS);
            if (glide >= 1) finishGlide();
        }
        float s = Math.max(w / W, h / H);
        c.save();
        c.translate((w - W * s) / 2, (h - H * s) / 2);
        c.scale(s, s);           // la suite se dessine dans le repère 1920 x 1080 des images
        fast = false;
        scene(c);
        c.restore();
        if (animated && !paused && isShown()) again(fast ? FAST_MS : SLOW_MS);
    }

    /** Pose l'image du moment dans dst ; pendant un fondu, l'ancienne est dessous et la nouvelle vient. */
    private void both(Canvas c, Bitmap old, android.graphics.ColorFilter oldTone, Bitmap now, android.graphics.ColorFilter tone, float alpha) {
        if (was != null && old != null) {
            img.setColorFilter(oldTone);
            img.setAlpha((int) (255 * (alpha >= 1 ? 1 : alpha * (1 - glide)))); // un calque plein reste plein : rien ne transparaît
            c.drawBitmap(old, null, dst, img);
            alpha *= glide;
        }
        if (now == null || alpha <= .004f) return;
        img.setColorFilter(tone);
        img.setAlpha((int) (255 * alpha));
        c.drawBitmap(now, null, dst, img);
    }

    private void scene(Canvas c) {
        sky(c);
        int n = a.layers.length;
        for (int i = 0; i < n; i++) {
            if (i == n - a.front && a.water != null) water(c);
            if (i == n - 1 && a.waterY < 0) valley(c);
            layer(c, i);
            if (i == n - a.front - 1) lights(c);
            if (i < n - 1 && a.waterY < 0) mist(c, i);
        }
        if (a.front == 0 && a.water != null) water(c);
        if (a.waterY > 0) mist(c, 0);
        flock(c);
        if (a.mood.event == Mood.LUCIOLES && l.alt < 1 && a.mood.falling == Mood.DRY) fireflies(c);
    }

    // ------------------------------------------------------------------ ciel

    private void sky(Canvas c) {
        dst.set(0, 0, W, a.sky.getHeight() / a.k);
        both(c, was == null ? null : was.sky, was == null ? null : was.skyTone, a.sky, a.skyTone, 1);
        float open = 1 - a.mood.overcast;

        // soleil ou lune : un halo qui respire à peine
        float breathe = (float) Math.sin(t * .3f);
        float dark = l.dark();
        if (dark > 0) stars(c, open * dark);
        if (night) {
            float m = a.moonLight() * open;
            spot(c, sun, a.moonX(l) * W, a.moonY(l) * H, (a.mood.event == Mood.HALLOWEEN ? 420 : 330) + 8 * breathe, (.06f + .30f * m) * dark);
            if (a.moon != null) {
                float r = a.moonRadius(), x = a.moonX(l) * W, y = a.moonY(l) * H;
                img.setColorFilter(null);
                img.setAlpha((int) (255 * Math.min(1, open * 1.3f) * Math.min(1, dark * 2)));
                dst.set(x - r, y - r, x + r, y + r);
                c.drawBitmap(a.moon, null, dst, img);
            }
            shooting(c, open);
        } else {
            float x = a.sunX(l) * W, y = a.sunY(l) * H, low = l.disc() * open;
            spot(c, sun, x, y, 430 + 14 * breathe, (.20f + .04f * breathe) * open * Light.ease(-4, 0, l.alt));
            spot(c, sun, x, y, 170, .75f * l.blaze() * open);
            spot(c, gleam, x, y, 78, l.blaze() * (1 - l.disc()) * open);
            if (low > .01f) { // le soleil : plus rouge et un peu écrasé au ras de l'horizon
                float up = Light.ease(-1, 5, l.alt), r = 31 - 4 * up;
                p.setColor((int) (255 * low) << 24 | SceneArt.mix(0xFFD79A, 0xFFF6E0, up) & 0xFFFFFF);
                dst.set(x - r, y - r * (.95f + .05f * up), x + r, y + r * (.95f + .05f * up));
                c.drawOval(dst, p);
            }
        }
        if (a.mood.event == Mood.REVEILLON || a.mood.event == Mood.QUATORZE_JUILLET) fireworks(c);

        float v = .6f + 3.4f * a.mood.wind;
        if (a.clouds != null) {
            // la nappe éclairée par le soleil du moment : un lent va-et-vient, pour que la lumière reste du bon côté
            float x = -.05f * W * (1 + (float) Math.sin(t * .012f * v));
            dst.set(x, 0, x + 1.1f * W, a.cloudBase * H);
            both(c, was == null ? null : was.clouds, was == null ? null : was.skyTone, a.clouds, a.skyTone, a.veil());
        }
        if (a.cover != null) {
            sheet(c, a.cover, a.cloudTone, 5f * v, 300, 2700, -40, 640, Math.min(1, a.mood.overcast * 1.05f));
            if (a.mood.falling == Mood.STORM) lightning(c);
        }
    }

    /** Une image qui se raccorde sur elle-même et glisse sans fin, étirée à la largeur tile. */
    private void sheet(Canvas c, Bitmap b, android.graphics.ColorFilter tone, float speed, float from, float tile, float y, float height, float alpha) {
        if (b == null || alpha <= .01f) return;
        img.setColorFilter(tone);
        img.setAlpha((int) (255 * Math.min(1, alpha)));
        for (float x = -((from + t * speed) % tile); x < W; x += tile) {
            dst.set(x, y, x + tile, y + height);
            c.drawBitmap(b, null, dst, img);
        }
    }

    private void spot(Canvas c, Paint q, float x, float y, float r, float alpha) { stretch(c, q, x, y, r, r, alpha); }

    /** Halo étiré : une tache ronde, ou le reflet allongé d'une lumière. */
    private void stretch(Canvas c, Paint q, float x, float y, float rx, float ry, float alpha) {
        if (alpha <= .004f) return;
        q.setAlpha((int) (255 * Math.min(1, alpha)));
        c.save();
        c.translate(x, y);
        c.scale(rx, ry);
        c.drawCircle(0, 0, 1, q);
        c.restore();
    }

    private void stars(Canvas c, float open) {
        float vis = open * (1 - .35f * a.mood.clouds);
        if (vis <= .05f) return;
        for (int i = 0; i < tw.length; i += 4) {
            float q = .5f + .5f * (float) Math.sin(t * (.7f + tw[i + 3] * .5f) + tw[i + 2]);
            p.setColor((int) (vis * (70 + 185 * q)) << 24 | 0xF2F5FF);
            c.drawCircle(tw[i] * W, tw[i + 1] * H, tw[i + 3], p);
        }
        if (a.mood.star) { // l'étoile de Noël : simplement plus vive, avec une fine croix de lumière
            float x = .30f * W, y = .135f * H, q = .82f + .18f * (float) Math.sin(t * .9f);
            spot(c, gleam, x, y, 58, .34f * q * open);
            p.setColor((int) (150 * q * open) << 24 | 0xFFF6E2);
            p.setStrokeWidth(1.1f);
            c.drawLine(x, y - 34 * q, x, y + 44 * q, p);
            c.drawLine(x - 24 * q, y, x + 24 * q, y, p);
            p.setColor((int) (255 * open) << 24 | 0xFFFBF0);
            c.drawCircle(x, y, 3.4f, p);
        }
    }

    private void shooting(Canvas c, float open) {
        if (open < .5f) return;
        float q = (t - shootAt) / .8f;
        if (q > 1) { shootAt = t + (a.mood.event == Mood.PERSEIDES ? 4 + rnd.nextFloat() * 7 : 40 + rnd.nextFloat() * 60); return; }
        if (q < 0) { shootX = .15f + rnd.nextFloat() * .6f; shootY = .04f + rnd.nextFloat() * .16f; return; }
        fast = true;
        float x = (shootX + q * .13f) * W, y = (shootY + q * .10f) * H, fade = (float) Math.sin(Math.PI * q);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 7; i++) { // la traîne : des segments de plus en plus pâles
            float u = i * 15;
            p.setColor((int) (220 * fade * (1 - i / 7f) * (1 - i / 7f)) << 24 | 0xFFFFFF);
            p.setStrokeWidth(2.2f - i * .22f);
            c.drawLine(x - u, y - u * .433f, x - u - 15, y - (u + 15) * .433f, p);
        }
    }

    /** Un éclair au loin : les nuages s'allument de l'intérieur, sans jamais blanchir l'écran. */
    private void lightning(Canvas c) {
        float q = t - flashAt;
        if (q > .9f) { flashAt = t + 7 + rnd.nextFloat() * 14; flashX = .12f + rnd.nextFloat() * .76f; return; }
        if (q < 0) return;
        fast = true;
        float f = (float) (Math.exp(-q * 9) + (q > .22f ? .8 * Math.exp(-(q - .22f) * 6) : 0));
        spot(c, gleam, flashX * W, .20f * H, 760, .42f * f);
        spot(c, gleam, flashX * W + 60, .27f * H, 300, .40f * f);
    }

    /** Feu d'artifice lointain, derrière les crêtes : petit, lent, sans bruit. */
    private void fireworks(Canvas c) {
        float q = (t - burstAt) / 2.6f;
        if (q > 1) { burstAt = t + .5f + rnd.nextFloat() * 4.5f; return; }
        if (q < 0) {
            burstX = .30f + rnd.nextFloat() * .42f; burstY = .15f + rnd.nextFloat() * .13f; burstR = 52 + rnd.nextFloat() * 58;
            int[] tints = a.mood.event == Mood.REVEILLON ? new int[]{0xFFE2A8, 0xFFF3DC, 0xF6C98C} : new int[]{0xA9C2FF, 0xFFF6EE, 0xFF9C94};
            burstTint = tints[rnd.nextInt(3)];
            return;
        }
        fast = true;
        float x = burstX * W, y = burstY * H, grow = 1 - (float) Math.pow(1 - q, 3.2), fade = (1 - q) * (1 - q);
        spot(c, gleam, x, y, burstR * 2.6f, .20f * fade * fade);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 64; i++) { // une gerbe irrégulière : chaque étincelle a son angle, sa portée et sa durée
            float a1 = hash(i, 1), a2 = hash(i, 2), life = .6f + .4f * hash(i, 3);
            float on = Math.max(0, 1 - q / life);
            if (on <= 0) continue;
            double an = (i + a1 * .9) * 2 * Math.PI / 64 * 5;
            float r = burstR * (.30f + .70f * (float) Math.sqrt(a2)) * grow, ux = (float) Math.cos(an), uy = (float) Math.sin(an);
            float px = x + ux * r, py = y + uy * r + 46 * q * q, tail = 13 * (1 - q) * grow;
            float spark = q > .5f ? .55f + .45f * (float) Math.sin(t * 24 + i * 5) : 1; // crépite en s'éteignant
            p.setColor((int) (120 * on * spark) << 24 | burstTint);
            p.setStrokeWidth(1.3f);
            c.drawLine(px - ux * tail, py - uy * tail - 6 * q, px, py, p);
            p.setColor((int) (250 * on * spark) << 24 | 0xFFF8EA);
            c.drawCircle(px, py, 1.5f, p);
        }
    }

    /** Un nombre entre 0 et 1, toujours le même pour une étincelle et un bouquet donnés. */
    private float hash(int i, int k) {
        double v = Math.sin(i * 12.9898 + k * 78.233 + burstX * 37) * 43758.5453;
        return (float) (v - Math.floor(v));
    }

    // ------------------------------------------------------------------ relief, brume

    private void layer(Canvas c, int i) {
        Bitmap b = a.layers[i], old = was == null ? null : was.layers[i];
        android.graphics.ColorFilter tone = a.tones[i], oldTone = was == null ? null : was.tones[i];
        float y = a.tops[i], h = b.getHeight() / a.k;
        float off = a.scrolls ? (t * SCROLL[Math.min(i, SCROLL.length - 1)]) % W : 0;
        dst.set(-off, y, W - off + (off > 0 ? 1 : 0), y + h);
        both(c, old, oldTone, b, tone, 1);
        if (off > 0) { dst.set(W - off, y, 2 * W - off, y + h); both(c, old, oldTone, b, tone, 1); }
    }

    /** Nappes de brume entre deux plans : c'est elles qui donnent la profondeur. */
    private void mist(Canvas c, int i) {
        float base = l.pick(.28f, .36f, .42f, .28f, .20f) + .5f * a.mood.fog + (a.scrolls ? .2f : 0);
        float v = (3 + i * 2.4f) * (.7f + 2 * a.mood.wind), sway = 6 * (float) Math.sin(t * .11f + i * 2);
        float y = a.waterY > 0 ? a.waterY * H - 96 : a.tops[Math.min(i + 1, a.layers.length - 1)] + (a.scrolls ? 60 : 90) + i * 40;
        sheet(c, a.mist, a.mistTone, v, i * 700, 2400 - i * 300, y + sway, 190 + 40 * i, base);
        if (a.mood.fog > .3f) sheet(c, a.mist, a.mistTone, v * 1.7f, 1200, 3100, y - 150 - sway, 380, a.mood.fog * .7f);
    }

    /** Brume de vallée devant le dernier plan, plus épaisse à Halloween. */
    private void valley(Canvas c) {
        if (a.mood.event != Mood.HALLOWEEN && a.mood.fog < .3f) return;
        sheet(c, a.mist, a.mistTone, 9, 400, 2100, a.tops[a.layers.length - 1] - 40, 300, .35f + .5f * a.mood.fog);
    }

    // ------------------------------------------------------------------ eau

    private void water(Canvas c) {
        if (was != null && was.water != null) waves(c, was, 1);
        waves(c, a, glide);
        surface(c);
    }

    /** L'image de l'eau en bandes qui ondulent, avec la transparence alpha. */
    private void waves(Canvas c, SceneArt a, float alpha) {
        if (alpha <= .004f) return;
        float y0 = a.waterY * H, h = H - y0;
        int bw = a.water.getWidth(), bh = a.water.getHeight();
        img.setAlpha((int) (255 * alpha));
        img.setColorFilter(a.sea ? a.tones[Math.max(0, a.layers.length - 1)] : null); // le reflet du lac a déjà ses couleurs
        float gust = .6f + 1.6f * a.mood.wind;
        float prev = 0;
        for (int i = 0; i < STRIPS; i++) { // bandes de plus en plus hautes vers nous, chacune ondule un peu
            float f = (i + 1f) / STRIPS, next = f * f * .72f + f * .28f;
            int s0 = Math.round(prev * bh), s1 = Math.max(s0 + 1, Math.round(next * bh));
            float amp = (1.2f + 7 * next) * gust * (a.sea ? .8f : 1);
            float dx = amp * (float) (Math.sin(t * 1.1f + i * .42f) + .5 * Math.sin(t * .63f - i * .71f));
            int dy = Math.round((1 + 5 * next) * a.k * (float) Math.sin(t * .8f - i * .28f));
            src.set(0, clamp(s0 + dy, 0, bh - (s1 - s0)), bw, clamp(s0 + dy, 0, bh - (s1 - s0)) + s1 - s0);
            dst.set(dx - 14, y0 + s0 * h / bh, W + 14 + dx, y0 + s1 * h / bh + (i < STRIPS - 1 ? .6f : 0));
            c.drawBitmap(a.water, src, dst, img);
            prev = next;
        }
    }

    /** Ce qui brille et bouge à la surface. */
    private void surface(Canvas c) {
        float y0 = a.waterY * H, h = H - y0, open = 1 - a.mood.overcast;
        // la lune la nuit ; sinon le soleil, bas puis au-dessus de l'image. La lumière s'éteint le temps de passer de l'un à l'autre
        boolean noon = l.alt > 11;
        float sx = (night ? a.moonX(l) : noon ? a.noonX() : a.sunX(l)) * W;
        float power = night ? a.moonLight() * .7f * Light.ease(-7, -11, l.alt) : l.pick(0, .12f, .8f, .8f, .35f) * Light.ease(-6, -1, l.alt) * Light.ease(0, 2, Math.abs(l.alt - 11));
        p.setStrokeCap(Paint.Cap.ROUND);
        int rgb = night ? (a.mood.event == Mood.HALLOWEEN ? 0xFFCB8A : 0xDCE6FF) : l.tint(0xFFDCE6FF, 0xFFFFD0B0, 0xFFFFE0BC, 0xFFFFE0BC, 0xFFFFFFFF) & 0xFFFFFF;
        if (!a.sea) { // la traînée de la lune ou du soleil sur le lac
            c.save();
            c.clipRect(0, y0, W, H);
            stretch(c, sun, sx, y0 + h * .30f, 90, h * .62f, .30f * power * open);
            c.restore();
        }
        for (int i = 0; i < glint.length; i += 4) {
            float q = (float) Math.sin(t * (1.3f + (i % 5) * .3f) + glint[i + 2]);
            if (q < .25f || power * open < .05f) continue;
            float d = glint[i + 1], x = sx + glint[i] * W, y = y0 + d * h, half = glint[i + 3];
            p.setColor((int) (120 * power * open * (q - .25f) / .75f * (1 - .6f * d)) << 24 | rgb);
            p.setStrokeWidth(1 + 1.6f * d);
            c.drawLine(x - half, y, x + half, y, p);
        }
        if (a.mood.falling == Mood.RAIN || a.mood.falling == Mood.DRIZZLE || a.mood.falling == Mood.STORM) {
            p.setStyle(Paint.Style.STROKE);
            for (int i = 0; i < rings.length; i += 3) {
                float q = (t - rings[i + 2]) / 1.5f;
                if (q > 1 || rings[i + 1] == 0) { rings[i] = rnd.nextFloat(); rings[i + 1] = .06f + rnd.nextFloat() * .9f; rings[i + 2] = t - (q > 1 ? 0 : rnd.nextFloat()); continue; }
                float d = rings[i + 1], r = (4 + 34 * d) * q;
                p.setColor((int) (70 * (1 - q)) << 24 | 0xDDE6F2);
                p.setStrokeWidth(1.2f);
                dst.set(rings[i] * W - r, y0 + d * h - r * .24f, rings[i] * W + r, y0 + d * h + r * .24f);
                c.drawOval(dst, p);
            }
            p.setStyle(Paint.Style.FILL);
        }
        if (!a.sea && l.lamps() > 0) reflections(c, y0);
        c.drawRect(0, y0, W, H, shade); // le bas s'assombrit : les mots de l'accueil s'y posent
    }

    /** Les fenêtres et le sapin se prolongent en traits de lumière qui tremblent sur l'eau. */
    private void reflections(Canvas c, float y0) {
        boolean noel = a.mood.event == Mood.NOEL || a.mood.event == Mood.REVEILLON;
        c.save();
        c.clipRect(0, y0, W, H);
        for (int i = 0; i + 3 < a.windows.length; i += 4) {
            if (a.mood.event == Mood.HALLOWEEN && i != 4) continue;
            float q = .8f + .2f * (float) Math.sin(t * 1.7f + i);
            stretch(c, lamp, a.windows[i] * W + 1.5f * (float) Math.sin(t * 1.2f + i), y0 + 26, 7, 52, .5f * lit(i / 4) * q);
        }
        if (noel && a.tree.length == 3) stretch(c, lamp, a.tree[0] * W + 2 * (float) Math.sin(t * 1.1f), y0 + 34, 17, 92, .42f * l.lamps());
        c.restore();
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    // ------------------------------------------------------------------ présence humaine

    /** Force de la fenêtre n : le soir elles s'allument l'une après l'autre, le matin elles s'éteignent de même. */
    private float lit(int n) {
        float late = (n * 5 % 7) / 7f;
        return Math.max(Light.ease(late * .75f, late * .75f + .25f, l.lamps()), a.mood.overcast > .6f ? .5f : 0);
    }

    private void lights(Canvas c) {
        boolean noel = a.mood.event == Mood.NOEL || a.mood.event == Mood.REVEILLON;
        float power = Math.max(l.lamps(), a.mood.overcast > .6f ? .5f : 0);
        if (power > 0) for (int i = 0; i + 3 < a.windows.length; i += 4) {
            // Halloween : une seule fenêtre veille, et sa flamme tremble
            if (a.mood.event == Mood.HALLOWEEN && i != 4) continue;
            float q = a.mood.event == Mood.HALLOWEEN ? .75f + .25f * (float) (Math.sin(t * 7) * Math.sin(t * 3.1f)) : .94f + .06f * (float) Math.sin(t * .5f + i);
            float on = lit(i / 4);
            if (on <= .01f) continue;
            float x = a.windows[i] * W, y = a.windows[i + 1] * H, hw = Math.max(1, a.windows[i + 2] * W / 2), hh = Math.max(1.2f, a.windows[i + 3] * H / 2);
            spot(c, lamp, x, y, 26, .42f * q * on);
            p.setColor((int) (245 * q * on) << 24 | 0xFFD08A);
            c.drawRect(x - hw, y - hh, x + hw, y + hh, p);
        }
        if (a.waterY > 0 && (a.mood.winter || a.mood.autumn)) smoke(c);
        if (noel && a.tree.length == 3) christmasTree(c, .55f + .45f * power);
        if (a.beacon.length == 2 && power > .05f) { // le phare : un éclat toutes les six secondes
            float q = (t % 6) / 6, f = (float) Math.exp(-Math.pow((q - .5f) * 9, 2));
            float x = a.beacon[0] * W, y = a.beacon[1] * H;
            spot(c, lamp, x, y, 60 + 150 * f, (.22f + .5f * f) * power);
            p.setColor((int) ((150 + 105 * f) * Math.min(1, power * 2)) << 24 | 0xFFF0CC);
            c.drawCircle(x, y, 2 + 1.4f * f, p);
        }
    }

    /** Saison froide : un filet de fumée monte des deux plus grands chalets du lac et se couche dans le vent. */
    private void smoke(Canvas c) {
        for (int i = 0; i < 2 && i * 8 + 1 < a.windows.length; i++) {
            float x = a.windows[i * 8] * W + 8, y = a.windows[i * 8 + 1] * H - 16;
            for (int k = 0; k < 9; k++) {
                float q = (t * .045f + k / 9f + i * .37f) % 1;
                float dx = 120 * a.mood.wind * q * q + (3 + 9 * q) * (float) Math.sin(q * 7 + t * .25f + i * 2);
                spot(c, gleam, x + dx, y - 74 * q, 4 + 17 * q, l.pick(.05f, .09f, .13f, .13f, .13f) * (float) Math.sin(Math.PI * Math.min(1, q + .12f)));
            }
        }
    }

    /** Le sapin du village : de petites lumières chaudes, qui respirent. Pas de couleurs, pas de guirlande. */
    private void christmasTree(Canvas c, float power) {
        float x = a.tree[0] * W, foot = a.tree[1] * H, h = a.tree[2] * H;
        p.setColor(0xFF000000 | SceneArt.mix(0x101A18, a.air() & 0xFFFFFF, l.pick(.08f, .18f, .28f, .28f, .28f)));
        wing.rewind();
        for (int k = 0; k < 4; k++) {
            float top = foot - h + k * h * .2f, bot = foot - h + (k + 1.7f) * h * .235f, half = h * (.09f + .065f * k);
            wing.moveTo(x, top); wing.lineTo(x + half, bot); wing.lineTo(x - half, bot); wing.close();
        }
        c.drawPath(wing, p);
        spot(c, lamp, x, foot - h * .45f, h * 1.25f, .40f * power);
        int n = h > 40 ? 26 : 13;
        for (int i = 0; i < n; i++) {
            float u = (i + .6f) / n, side = (float) Math.sin(i * 2.4f), q = .62f + .38f * (float) Math.sin(t * (.8f + (i % 4) * .22f) + i * 1.9f);
            p.setColor((int) (255 * q * power) << 24 | 0xFFE3AE);
            c.drawCircle(x + side * u * h * .25f, foot - h * (1 - u * .9f), h > 40 ? 1.35f : 1f, p);
        }
        spot(c, lamp, x, foot - h - 1, h * .30f, .8f * power);
        p.setColor((int) (255 * power) << 24 | 0xFFF4DA);
        c.drawCircle(x, foot - h - 1, h > 40 ? 2.2f : 1.5f, p);
    }

    // ------------------------------------------------------------------ passages

    /** Un vol au loin, rare : des oiseaux à l'aube, le jour et le soir ; à Halloween, des chauves-souris qui passent devant la lune. */
    private void flock(Canvas c) {
        boolean bats = a.mood.event == Mood.HALLOWEEN && l.alt < 2;
        if (l.alt < -4 && !bats || a.mood.overcast > .8f) return;
        float dur = bats ? 13 : 46, q = (t - flockAt) / dur;
        if (q > 1) { flockAt = t + (bats ? 14 + rnd.nextFloat() * 20 : 60 + rnd.nextFloat() * 90); return; }
        if (q < 0) { flockY = bats ? a.moonY(l) + .01f + rnd.nextFloat() * .04f : .12f + rnd.nextFloat() * .14f; flockDir = rnd.nextBoolean() ? 1 : -1; return; }
        fast = true;
        float x0 = flockDir > 0 ? -160 + q * (W + 320) : W + 160 - q * (W + 320), y0 = flockY * H - (bats ? 60 : 36) * q;
        p.setColor(bats ? 0xE60A0A12 : (l.alt > 8 ? 0x9A22303C : 0xB41C1826));
        p.setStyle(bats ? Paint.Style.FILL : Paint.Style.STROKE);
        p.setStrokeWidth(1.7f);
        int n = bats ? 9 : 11;
        for (int i = 0; i < n; i++) {
            float x, y, flap, r;
            if (bats) { // chacune volette pour son compte
                x = x0 + (float) (Math.sin(i * 12.9) * 120 + Math.sin(t * 1.3 + i * 2) * 26);
                y = y0 + (float) (Math.cos(i * 7.7) * 52 + Math.sin(t * 2.1 + i * 1.3) * 16);
                flap = (float) Math.sin(t * 13 + i * 2.1); r = 9 + 5 * ((i * 37) % 10) / 10f;
            } else {    // en V
                int side = i % 2 == 0 ? 1 : -1, rank = (i + 1) / 2;
                x = x0 - flockDir * rank * 17; y = y0 + side * rank * 8 + (float) Math.sin(t * .9 + i) * 2;
                flap = (float) Math.sin(t * 5.2 + i * .8); r = 6.5f;
            }
            wing.rewind();
            if (bats) {
                float up = flap * r * .55f;
                wing.moveTo(x, y - r * .16f);
                wing.quadTo(x - r * .45f, y - up - r * .30f, x - r, y - up);
                wing.quadTo(x - r * .62f, y - up * .4f + r * .02f, x - r * .5f, y + r * .20f);
                wing.quadTo(x - r * .24f, y + r * .04f, x, y + r * .30f);
                wing.quadTo(x + r * .24f, y + r * .04f, x + r * .5f, y + r * .20f);
                wing.quadTo(x + r * .62f, y - up * .4f + r * .02f, x + r, y - up);
                wing.quadTo(x + r * .45f, y - up - r * .30f, x, y - r * .16f);
            } else {
                wing.moveTo(x - r, y - flap * 2.6f - .5f);
                wing.quadTo(x - r * .4f, y - 1.6f - flap, x, y);
                wing.quadTo(x + r * .4f, y - 1.6f - flap, x + r, y - flap * 2.6f - .5f);
            }
            c.drawPath(wing, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    /** Soirs de juin et juillet : quelques lucioles à la lisière. */
    private void fireflies(Canvas c) {
        for (int i = 0; i < fly.length; i += 4) {
            float q = (float) Math.sin(t * fly[i + 3] + fly[i + 2]);
            if (q < .1f) continue;
            float x = fly[i] * W + 46 * (float) Math.sin(t * .17f * fly[i + 3] + fly[i + 2]), y = fly[i + 1] * H + 20 * (float) Math.cos(t * .23f + fly[i + 2]);
            spot(c, lamp, x, y, 15, .55f * q);
            p.setColor((int) (240 * q) << 24 | 0xF4F2A0);
            c.drawCircle(x, y, 1.7f, p);
        }
    }
}
