// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.LruCache;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Les deux visages d'une appli : en couleurs (sa bannière officielle, ou son icône et son nom), et en
 * blanc pour l'icône de verre au repos (le logo détaché de sa bannière). Préparés une fois, hors de
 * l'écran, avec leur reflet au sol : pendant un déplacement, plus rien n'est calculé.
 */
final class IconArt {
    /** lit et mirror ont des angles droits : l'arrondi se fait au dessin ({@link #paint}). */
    final Bitmap lit, rest, mirror;
    /** Couleur du bord droit (la carte s'ouvre en la prolongeant) et lumière que l'appli renvoie au sol. */
    final int edge, glow;

    private IconArt(Bitmap lit, Bitmap rest, int edge, int glow) {
        this.lit = lit;
        this.rest = rest;
        this.edge = edge;
        this.glow = glow;
        mirror = mirror(lit);
    }

    /** Lumière d'une appli sans vraie couleur. */
    static final int PALE = 0xFFE8ECF4;

    interface Ready { void onArt(IconArt art); }

    /** Part de la hauteur visible dans le reflet, et son flou le plus fort, en pixels. */
    static final float MIRROR = 0.62f;
    private static final int SOFT = 3;

    private static final LruCache<String, IconArt> CACHE = new LruCache<>(48);
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    /** Mémoire basse : les icônes à l'écran gardent les leurs, les autres se refont à la demande. */
    static void trimMemory() { CACHE.evictAll(); }

    /** Une appli mise à jour a pu changer de bannière. */
    static void forget() { CACHE.evictAll(); }

    /** Donne l'image tout de suite si elle est prête, sinon dès qu'elle l'est. */
    static void get(final MainActivity a, final AppRepo.App app, final int w, final int h, final Ready r) {
        final String key = app.key + "@" + w;
        IconArt ready = CACHE.get(key);
        if (ready != null) { r.onArt(ready); return; }
        IO.execute(new Runnable() {
            @Override public void run() {
                IconArt x = CACHE.get(key);
                if (x == null) {
                    try { x = make(a, app, w, h); } catch (Throwable t) { return; } // le nom de l'appli reste affiché
                    CACHE.put(key, x);
                }
                final IconArt art = x;
                a.h.post(new Runnable() { @Override public void run() { r.onArt(art); } });
            }
        });
    }

    private static IconArt make(MainActivity a, AppRepo.App app, int w, int h) {
        PackageManager pm = a.getPackageManager();
        int own = app.color(pm);
        Drawable banner = app.banner(pm);
        Bitmap card = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888), white = null;
        Canvas c = new Canvas(card);
        if (banner != null) {
            c.drawColor(0xFF1C1D22);
            cover(c, banner, w, h);
            white = logo(card);
        } else {
            Icon icon = Icon.of(app.icon(pm), h);
            if (icon.plate != 0) c.drawColor(own = icon.plate); // la carte prend la couleur de l'icône : son carré disparaît
            else {
                Paint p = new Paint();
                p.setShader(new LinearGradient(0, 0, 0, h, Palette.mix(own, 0xFFFFFFFF, 0.12f), Palette.mix(own, 0xFF000000, 0.35f), Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
            }
            icon.draw(c, icon.color, w, h, null);
            name(c, app.label, w, h * 0.78f, h * 0.155f, icon.light() ? Palette.ON_SELECTED : 0xFFFFFFFF);
            white = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas r = new Canvas(white);
            ColorMatrix grey = new ColorMatrix();
            grey.setSaturation(0f);
            icon.draw(r, icon.white == null ? icon.color : icon.white, w, h, icon.white == null ? new ColorMatrixColorFilter(grey) : null);
            name(r, app.label, w, h * 0.78f, h * 0.155f, 0xFFFFFFFF);
        }
        if (white == null) { // une bannière trop chargée pour en détacher un logo : le nom seul
            white = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            name(new Canvas(white), app.label, w, h * 0.5f, h * 0.21f, 0xFFFFFFFF);
        }
        int light = banner == null ? own : AppRepo.App.dominant(new android.graphics.drawable.BitmapDrawable(a.getResources(), card));
        clearEdge(card);
        return new IconArt(card, white, edgeColor(card), glowOf(light == 0 ? own : light));
    }

    /** Image qui remplit la carte, centrée. */
    private static void cover(Canvas c, Drawable d, int w, int h) {
        Drawable x = own(d);
        int iw = Math.max(1, x.getIntrinsicWidth()), ih = Math.max(1, x.getIntrinsicHeight());
        float k = Math.max(w / (float) iw, h / (float) ih);
        int dw = Math.round(iw * k), dh = Math.round(ih * k);
        x.setBounds((w - dw) / 2, (h - dh) / 2, (w - dw) / 2 + dw, (h - dh) / 2 + dh);
        x.draw(c);
    }

    /** Une copie : l'original peut être dessiné au même moment par un menu. */
    private static Drawable own(Drawable d) {
        Drawable.ConstantState s = d.getConstantState();
        return s == null ? d : s.newDrawable().mutate();
    }

    /** Icône carrée d'une appli sans bannière : débarrassée de son fond uni, cadrée sur son dessin. */
    private static final class Icon {
        Bitmap color, white;
        /** Couleur du fond uni qu'elle avait ; 0 : aucun, l'icône est montrée telle quelle. */
        int plate;

        static Icon of(Drawable d, int h) {
            Icon out = new Icon();
            int n = Math.max(48, h); // assez de pixels pour rester net une fois recadrée
            Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
            if (d != null) full(new Canvas(b), own(d), n);
            int[] px = pixels(b), box = LogoCut.bounds(px, n, n, 200);
            if (box != null && (box[2] - box[0] < n * 0.98f || box[3] - box[1] < n * 0.98f)) { b = crop(b, box); px = pixels(b); }
            int w = b.getWidth(), ih = b.getHeight();
            out.color = b;
            out.plate = LogoCut.plate(px, w, ih);
            boolean photo = out.plate == 0;
            for (int c : px) if ((c >>> 24) < 40) { photo = false; break; }
            if (out.plate != 0) {
                Bitmap flat = Bitmap.createBitmap(w, ih, Bitmap.Config.ARGB_8888); // coins arrondis comblés
                Canvas c = new Canvas(flat);
                c.drawColor(out.plate);
                c.drawBitmap(b, 0, 0, null);
                int[] m = LogoCut.matte(pixels(flat), w, ih), logo = m == null ? null : LogoCut.bounds(m, w, ih, 40);
                out.color = flat;
                if (logo != null) {
                    out.white = crop(Bitmap.createBitmap(m, w, ih, Bitmap.Config.ARGB_8888), logo);
                    out.color = crop(flat, logo);
                }
            } else if (photo) out.color = round(b, w * 0.22f);
            return out;
        }

        boolean light() { return plate != 0 && ((plate >> 16 & 255) * 3 + (plate >> 8 & 255) * 6 + (plate & 255)) / 10 > 150; }

        /** Au-dessus du nom, aussi grande que la place le permet. */
        void draw(Canvas c, Bitmap b, int w, int h, ColorMatrixColorFilter f) {
            float k = Math.min(h * 0.44f / b.getHeight(), w * 0.5f / b.getWidth()), bw = b.getWidth() * k, bh = b.getHeight() * k;
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            p.setColorFilter(f);
            c.drawBitmap(b, null, new android.graphics.RectF((w - bw) / 2f, h * 0.37f - bh / 2f, (w + bw) / 2f, h * 0.37f + bh / 2f), p);
        }

        /** Les icônes « adaptatives » (Android 8+) sont prises sans leur découpe ronde : fond et dessin entiers. */
        private static void full(Canvas c, Drawable d, int n) {
            try {
                if (d.getClass().getName().endsWith("AdaptiveIconDrawable")) {
                    Drawable back = (Drawable) d.getClass().getMethod("getBackground").invoke(d), front = (Drawable) d.getClass().getMethod("getForeground").invoke(d);
                    int more = n / 4; // 108 points dessinés pour 72 montrés
                    for (Drawable x : new Drawable[]{back, front}) if (x != null) { x.setBounds(-more, -more, n + more, n + more); x.draw(c); }
                    return;
                }
            } catch (Throwable ignored) { }
            d.setBounds(0, 0, n, n);
            d.draw(c);
        }

        private static int[] pixels(Bitmap b) {
            int[] px = new int[b.getWidth() * b.getHeight()];
            b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
            return px;
        }

        private static Bitmap crop(Bitmap b, int[] at) { return Bitmap.createBitmap(b, at[0], at[1], at[2] - at[0], at[3] - at[1]); }

        private static Bitmap round(Bitmap b, float r) {
            Bitmap out = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            new Canvas(out).drawRoundRect(new android.graphics.RectF(0, 0, b.getWidth(), b.getHeight()), r, r, p);
            return out;
        }
    }

    /** Nom centré en (w / 2, y), réduit puis coupé s'il est trop long. */
    static void name(Canvas c, String s, int w, float y, float size, int color) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Fonts.get("sans-serif-medium", Typeface.BOLD));
        p.setLetterSpacing(-0.02f);
        p.setTextSize(size);
        p.setColor(color);
        float room = w * 0.84f, need = p.measureText(s);
        if (need > room) p.setTextSize(size * Math.max(0.68f, room / need));
        String t = TextUtils.ellipsize(s, p, room, TextUtils.TruncateAt.END).toString();
        c.drawText(t, (w - p.measureText(t)) / 2f, y - (p.ascent() + p.descent()) / 2f, p);
    }

    /** Le fond de la bannière, sans logo, au bord droit : c'est lui qui se prolonge quand la carte s'ouvre. */
    private static void clearEdge(Bitmap card) {
        int w = card.getWidth(), h = card.getHeight();
        int[] px = new int[w * h];
        card.getPixels(px, 0, w, 0, 0, w, h);
        LogoCut.clearEdge(px, w, h);
        card.setPixels(px, 0, w, 0, 0, w, h);
    }

    /**
     * Pinceau d'une image à angles droits, pour un rectangle arrondi aussi large qu'on veut : au-delà de
     * l'image, sa dernière colonne se répète.
     */
    static Paint paint(Bitmap b) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setShader(new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        return p;
    }

    /**
     * Le haut du reflet : l'image à l'envers, qui s'efface et se trouble en s'éloignant de l'icône, comme
     * sur un sol satiné. À la taille de l'écran : agrandi, il montrerait ses pixels. Un peu plus large que
     * l'icône, pour que le flou du logo ne touche pas la dernière colonne, celle que la carte prolonge.
     */
    static Bitmap mirror(Bitmap card) {
        int cw = card.getWidth(), ch = card.getHeight(), w = cw + 2 * SOFT, h = Math.max(1, Math.round(ch * MIRROR));
        int[] src = new int[cw * ch], near = new int[w * h];
        card.getPixels(src, 0, cw, 0, 0, cw, ch);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) near[y * w + x] = src[(ch - 1 - y) * cw + Math.min(x, cw - 1)];
        LogoCut.blur(near, w, h, 1);
        int[] far = near.clone();
        LogoCut.blur(far, w, h, SOFT);
        for (int y = 0; y < h; y++) {
            float k = y / (float) h, fade = 0.45f * (1 - k) * (1 - k * 0.4f);
            int alpha = Math.round(255 * fade) << 24;
            for (int x = 0; x < w; x++) near[y * w + x] = LogoCut.mix(near[y * w + x], far[y * w + x], Math.min(1f, k * 1.4f)) & 0xFFFFFF | alpha;
        }
        return Bitmap.createBitmap(near, w, h, Bitmap.Config.ARGB_8888);
    }

    private static int edgeColor(Bitmap b) {
        int x = b.getWidth() - 1, n = 0;
        long r = 0, g = 0, bl = 0;
        for (int y = b.getHeight() / 5; y < b.getHeight() * 4 / 5; y++, n++) {
            int c = b.getPixel(x, y);
            r += c >> 16 & 255; g += c >> 8 & 255; bl += c & 255;
        }
        return Color.rgb((int) (r / n), (int) (g / n), (int) (bl / n));
    }

    private static int glowOf(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        return hsv[1] < 0.2f ? PALE : Palette.hsv(hsv[0], Math.min(0.85f, hsv[1]), 1f);
    }

    // ------------------------------------------------------------------ détacher le logo de sa bannière

    private static Bitmap logo(Bitmap card) {
        int w = card.getWidth(), h = card.getHeight();
        int[] px = new int[w * h];
        card.getPixels(px, 0, w, 0, 0, w, h);
        int[] m = LogoCut.matte(px, w, h);
        return m == null ? null : Bitmap.createBitmap(m, w, h, Bitmap.Config.ARGB_8888);
    }
}
