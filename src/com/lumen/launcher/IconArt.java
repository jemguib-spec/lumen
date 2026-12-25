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
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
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

    /** Part de la hauteur visible dans le reflet, et sa réduction (elle l'adoucit). */
    static final float MIRROR = 0.62f;
    private static final int MIRROR_DIV = 3;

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
        float radius = a.u(Radius.ICON);
        int own = app.color(pm);
        Drawable banner = app.banner(pm);
        Bitmap card = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888), white = null;
        Canvas c = new Canvas(card);
        if (banner != null) {
            c.drawColor(0xFF1C1D22);
            cover(c, banner, w, h);
            white = logo(card);
        } else {
            Paint p = new Paint();
            p.setShader(new LinearGradient(0, 0, 0, h, Palette.mix(own, 0xFFFFFFFF, 0.12f), Palette.mix(own, 0xFF000000, 0.35f), Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            label(a, c, app, app.icon(pm), w, h, null);
        }
        if (white == null) { // pas de bannière, ou une bannière trop chargée pour en détacher un logo
            white = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            ColorMatrix grey = new ColorMatrix();
            grey.setSaturation(0f);
            label(a, new Canvas(white), app, banner == null ? app.icon(pm) : null, w, h, new ColorMatrixColorFilter(grey));
        }
        int edge = edgeColor(card); // tout ceci avant l'arrondi, qui libère la carte
        int light = banner == null ? own : AppRepo.App.dominant(new android.graphics.drawable.BitmapDrawable(a.getResources(), card));
        return new IconArt(round(card, radius), white, edge, glowOf(light == 0 ? own : light));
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

    /** Icône au-dessus du nom ; sans icône, le nom seul, plus grand. */
    private static void label(MainActivity a, Canvas c, AppRepo.App app, Drawable icon, int w, int h, ColorMatrixColorFilter f) {
        int s = Math.round(h * 0.42f);
        if (icon != null) {
            Drawable d = own(icon);
            d.setBounds((w - s) / 2, Math.round(h * 0.14f), (w - s) / 2 + s, Math.round(h * 0.14f) + s);
            if (f != null) d.setColorFilter(f);
            d.draw(c);
        }
        name(c, app.label, w, icon == null ? h * 0.5f : h * 0.77f, h * (icon == null ? 0.21f : 0.155f), 0xFFFFFFFF);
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

    private static Bitmap round(Bitmap b, float r) {
        Bitmap out = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        new Canvas(out).drawRoundRect(new android.graphics.RectF(0, 0, b.getWidth(), b.getHeight()), r, r, p);
        b.recycle();
        return out;
    }

    /** Le haut du reflet : l'image à l'envers, réduite, qui s'efface vers le bas. */
    static Bitmap mirror(Bitmap b) {
        int w = Math.max(1, b.getWidth() / MIRROR_DIV), h = Math.max(1, Math.round(b.getHeight() * MIRROR / MIRROR_DIV));
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.save();
        float k = 1f / MIRROR_DIV;
        c.scale(k, -k);
        c.drawBitmap(b, 0, -b.getHeight(), new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        c.restore();
        Paint fade = new Paint();
        fade.setShader(new LinearGradient(0, 0, 0, h, 0x73000000, 0x00000000, Shader.TileMode.CLAMP));
        fade.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        c.drawRect(0, 0, w, h, fade);
        return out;
    }

    /**
     * L'image sur une largeur plus grande : sa partie droite s'étire, le logo et l'arrondi restent
     * intacts. La carte ouverte est donc la même matière d'un bout à l'autre.
     */
    static void stretch(Canvas c, Bitmap b, float w, float h, float corner, float width, Paint p) {
        int bw = b.getWidth(), bh = b.getHeight(), cut = Math.max(1, bw - Math.round(corner * bw / w) - 1);
        float x = cut * w / bw, end = width - (w - x);
        SRC.set(0, 0, cut, bh);
        DST.set(0, 0, x, h);
        c.drawBitmap(b, SRC, DST, p);
        SRC.set(cut - 1, 0, cut, bh);
        DST.set(x, 0, end, h);
        c.drawBitmap(b, SRC, DST, p);
        SRC.set(cut, 0, bw, bh);
        DST.set(end, 0, width, h);
        c.drawBitmap(b, SRC, DST, p);
    }

    /** Dessin sur le fil principal seulement. */
    private static final android.graphics.Rect SRC = new android.graphics.Rect();
    private static final android.graphics.RectF DST = new android.graphics.RectF();

    private static int edgeColor(Bitmap b) {
        int x = b.getWidth() - 4, n = 0;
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
