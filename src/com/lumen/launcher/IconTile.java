// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Une icône : une plaque de verre fumé, mate, sans brillance. Au repos, elle laisse deviner le
 * paysage et porte son logo en blanc ; choisie, elle se soulève et prend ses couleurs, et le sol la
 * reflète. Une seule est allumée à la fois : l'écran reste calme.
 *
 * Tout est préparé d'avance (IconArt, dégradés gardés) : un déplacement ne redessine que l'icône qui
 * s'éteint et celle qui s'allume.
 */
abstract class IconTile extends Tile {
    /** Taille d'une icône d'appli, écart entre deux, et largeur ajoutée quand elle s'ouvre. */
    static final int W = 258, H = 146, GAP = 30, OPEN = 430;
    /** Teinte fumée du verre au repos. */
    private static final int SMOKE = 0x7F13151B;
    private static final int IN_MS = 220, OUT_MS = 170, OPEN_MS = 340;

    final MainActivity a;
    final int w, h;
    private final int extra;
    private final float radius, zoom;
    /** Hauteur dont l'icône choisie se soulève. */
    private int lift;
    /** Éclairage (0 : verre, 1 : choisie) et ouverture (0 à 1). */
    float lit, open;
    /** S'éclaire d'elle-même avec la sélection (page des applis) ; sur l'accueil, HomeRows décide. */
    boolean selfLit;
    private final Slab slab;
    private final Mirror mirror;
    private TextView[] captions;
    private ValueAnimator litAnim, openAnim;
    private float litTo, openTo;

    /** floor : posée sur un sol qui la reflète (la rangée des applis) ; elle peut alors s'ouvrir. */
    IconTile(MainActivity a, String title, int w, int h, float zoom, boolean floor) {
        super(a, title);
        this.a = a;
        this.w = w;
        this.h = h;
        this.zoom = zoom;
        extra = floor ? a.u(OPEN) : 0;
        radius = a.u(Radius.ICON);
        lift = a.u(16);
        slab = new Slab(a);
        slab.setPivotX(w / 2f);
        slab.setPivotY(h);
        mirror = floor ? new Mirror(a) : null;
        if (floor) {
            LayoutParams ml = new LayoutParams(w + extra, Math.round(h * IconArt.MIRROR));
            ml.topMargin = h + a.u(10);
            mirror.setPivotX(w / 2f);
            mirror.setPivotY(0);
            addView(mirror, ml);
        }
        addView(slab, new LayoutParams(w + extra, h + a.u(6)));
        apply();
    }

    /** Grandit sur place, sans se soulever : là où un titre se trouve juste au-dessus (volet des notifications). */
    void inPlace() {
        lift = 0;
        slab.setPivotY(h / 2f);
        apply();
    }

    /** Légende sous l'image (Reprendre) : titre et précision. */
    void caption(String... lines) {
        if (captions == null) {
            captions = new TextView[lines.length];
            int y = h + a.u(24);
            for (int i = 0; i < lines.length; i++) {
                TextView t = captions[i] = a.text(i == 0 ? 25 : 21, i == 0 ? "sans-serif-medium" : "sans-serif", i == 0 ? 0xFFFFFFFF : 0xCCFFFFFF);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                t.setShadowLayer(a.u(8), 0, 0, Palette.SHADOW);
                LayoutParams lp = new LayoutParams(w, LayoutParams.WRAP_CONTENT);
                lp.topMargin = y + i * a.u(36 * a.textScale);
                addView(t, lp);
            }
        }
        for (int i = 0; i < lines.length; i++) captions[i].setText(lines[i]);
        apply();
    }

    /** Le contenu a pu changer (état d'une lampe, épisode en cours) sans que l'icône change. */
    void bind(HomeRows.Word word) { redraw(); }

    /** L'icône devient visible : c'est le moment de charger son image. */
    void near() { }

    /** Lumière renvoyée au sol. */
    int glow() { return IconArt.PALE; }

    /** Contenu au repos, sur le verre, puis contenu choisi ; alpha de 0 à 255. */
    abstract void drawRest(Canvas c, int alpha);
    abstract void drawLit(Canvas c, float width, int alpha);
    /** Ce que montre la carte ouverte, à droite de l'icône. */
    void drawOpen(Canvas c, float level) { }
    /** Couleur du bord droit de la carte choisie. */
    abstract int edge();
    /** Image de l'icône choisie, renvoyée par le sol. */
    Bitmap mirrored() { return null; }

    // ------------------------------------------------------------------ mouvement

    @Override void focused(boolean on) { if (selfLit) { setLit(on ? 1f : 0f, true); if (on && onFocus != null) onFocus.run(); } }

    @Override void setLit(float to, boolean animate) {
        if (to == litTo && (litAnim != null || lit == to)) return;
        litTo = to;
        if (litAnim != null) { litAnim.cancel(); litAnim = null; }
        if (to == 0f) setOpen(false, animate);
        if (!animate) { lit = to; apply(); return; }
        litAnim = ValueAnimator.ofFloat(lit, to);
        litAnim.setDuration(to > lit ? IN_MS : OUT_MS);
        litAnim.setInterpolator(Motion.EASE);
        litAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator v) { lit = (Float) v.getAnimatedValue(); if (lit == litTo) litAnim = null; apply(); }
        });
        litAnim.start();
    }

    /** S'ouvre sur la vidéo en cours, ou se referme. */
    void setOpen(boolean on, boolean animate) {
        float to = on && extra > 0 ? 1f : 0f;
        if (to == openTo) return;
        openTo = to;
        if (openAnim != null) { openAnim.cancel(); openAnim = null; }
        if (!animate) { open = to; apply(); return; }
        openAnim = ValueAnimator.ofFloat(open, to);
        openAnim.setDuration(on ? OPEN_MS : OUT_MS);
        openAnim.setInterpolator(Motion.EASE);
        openAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator v) { open = (Float) v.getAnimatedValue(); apply(); }
        });
        openAnim.start();
    }

    /** Place qu'elle prend en plus, à droite, une fois ouverte (agrandissement compris). */
    int spread() { return isOpen() ? extra + Math.round((w / 2f + extra) * zoom * 0.55f - w / 2f * zoom) : 0; }

    boolean isOpen() { return openTo > 0f; }

    /** L'appli s'ouvre : l'icône vient vers nous. settle() la repose. */
    void launch() { slab.animate().scaleX(1.4f).scaleY(1.4f).setDuration(Motion.FAST).setInterpolator(Motion.EASE).start(); }

    void settle() {
        slab.animate().cancel();
        apply();
    }

    private void apply() {
        float s = 1f + zoom * lit * (1f - 0.45f * open), up = lift * lit;
        slab.setScaleX(s);
        slab.setScaleY(s);
        slab.setTranslationY(-up);
        slab.invalidate();
        if (mirror != null) {
            mirror.setScaleX(s);
            mirror.setTranslationY(up * 1.5f); // plus l'icône monte, plus son reflet s'enfonce
            mirror.invalidate();
        }
        if (captions != null) for (TextView t : captions) t.setAlpha(0.62f + 0.38f * lit);
        setTranslationZ(lit > 0f ? a.u(4) : 0); // passe devant ses voisines (aucune ombre : elle n'a pas de contour)
    }

    void redraw() { slab.invalidate(); if (mirror != null) mirror.invalidate(); }

    // ------------------------------------------------------------------ dessin

    final TextPaint pen(float size, boolean strong, int color) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Fonts.get(strong ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        p.setTextSize(size * a.unit * Math.min(a.textScale, 1.2f));
        p.setColor(color);
        return p;
    }

    static void text(Canvas c, TextPaint p, String s, float x, float y, float room, int alpha) {
        if (s == null || s.isEmpty() || room <= 0) return;
        int was = p.getAlpha();
        p.setAlpha(was * alpha / 255);
        c.drawText(p.measureText(s) <= room ? s : TextUtils.ellipsize(s, p, room, TextUtils.TruncateAt.END).toString(), x, y, p);
        p.setAlpha(was);
    }

    /** Barre d'avancement ou d'intensité. */
    final void bar(Canvas c, float x, float y, float width, float level, int track, int color, int alpha) {
        float t = a.u(5);
        flat.setColor(track);
        flat.setAlpha((track >>> 24) * alpha / 255);
        box.set(x, y, x + width, y + t);
        c.drawRoundRect(box, t / 2, t / 2, flat);
        if (level <= 0f) return;
        flat.setColor(color);
        flat.setAlpha((color >>> 24) * alpha / 255);
        box.set(x, y, x + Math.max(t, width * Math.min(1f, level)), y + t);
        c.drawRoundRect(box, t / 2, t / 2, flat);
    }

    /** Surface pleine de la carte choisie. */
    final void fill(Canvas c, float width, int color, int alpha) {
        flat.setColor(color);
        flat.setAlpha((color >>> 24) * alpha / 255);
        box.set(0, 0, width, h);
        c.drawRoundRect(box, radius, radius, flat);
    }

    /** Image arrondie, étirée sur la carte. */
    final void image(Canvas c, Paint p, float width, int alpha) {
        p.setAlpha(alpha);
        box.set(0, 0, width, h);
        c.drawRoundRect(box, radius, radius, p);
    }

    /** Un pictogramme au-dessus de son nom. */
    final void symbol(Canvas c, Glyph glyph, String name, int color) {
        // une prise est large et plate : plus grande pour le même poids à l'œil
        int s = a.u(this instanceof App ? 66 : 46), y = h / 2 - a.u(18);
        glyph.setColor(color);
        glyph.setBounds((w - s) / 2, y - s / 2, (w + s) / 2, y + s / 2);
        glyph.draw(c);
        IconArt.name(c, name, w, h / 2f + a.u(36), a.u(22), color);
    }

    /** Reflet de cette carte, choisie. */
    final Bitmap symbolMirror(Glyph glyph, String name) {
        Bitmap face = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(face);
        c.drawColor(Palette.SELECTED);
        symbol(c, glyph, name, 0xFF << 24 | (Palette.ON_SELECTED & 0xFFFFFF));
        Bitmap out = IconArt.mirror(face);
        face.recycle();
        return out;
    }

    private final Paint flat = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();

    private final class Slab extends View {
        private final Paint glass = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix m = new Matrix();
        private final int[] loc = new int[2];
        private Bitmap behind;

        Slab(MainActivity c) {
            super(c);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Math.max(1.5f, a.u(2)));
            // un filet à peine visible, un peu plus clair en haut : juste de quoi détacher la plaque du fond
            rim.setShader(new LinearGradient(0, 0, 0, h, 0x30FFFFFF, 0x12FFFFFF, Shader.TileMode.CLAMP));
        }

        private void behind() {
            IconTile.this.getLocationOnScreen(loc);
            Bitmap b = Glass.backdrop();
            if (b == null) { behind = null; glass.setShader(null); glass.setColor(0xFF20242E); return; }
            if (b != behind) { behind = b; glass.setShader(new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)); }
            float kx = Glass.screenW() / (float) b.getWidth(), ky = Glass.screenH() / (float) b.getHeight();
            m.setScale(kx, ky);
            m.postTranslate(-loc[0], -loc[1]);
            glass.getShader().setLocalMatrix(m);
        }

        @Override protected void onDraw(Canvas c) {
            float width = w + extra * open;
            int on = Math.round(255 * lit), off = 255 - on;
            if (off > 0) {
                if (a.highContrast) fill(c, w, 0xE60C0D12, off);
                else {
                    behind();
                    image(c, glass, w, off);
                    fill(c, w, SMOKE, off);
                }
                drawRest(c, off);
            }
            if (on > 0) {
                drawLit(c, width, on);
                if (open > 0f) drawOpen(c, open);
            }
            box.set(0, 0, width, h);
            float t = rim.getStrokeWidth() / 2f, r = Radius.stroke(radius, rim.getStrokeWidth());
            box.inset(t, t);
            c.drawRoundRect(box, r, r, rim);
        }
    }

    /** Reflet au sol, sous l'icône. */
    private final class Mirror extends View {
        private Bitmap of;
        private Paint p;

        Mirror(MainActivity c) { super(c); }

        @Override protected void onDraw(Canvas c) {
            int on = Math.round(255 * lit);
            Bitmap b = on == 0 ? null : mirrored();
            if (b == null) return;
            float width = w + extra * open;
            if (b != of) { of = b; p = IconArt.paint(b); }
            p.setAlpha(on);
            c.clipRect(0f, 0f, width, getHeight()); // l'arrondi du bas reste hors du reflet
            box.set(0, 0, width, getHeight() + radius);
            c.drawRoundRect(box, radius, radius, p);
        }
    }

    // ------------------------------------------------------------------ les icônes

    /** Une appli : logo blanc sur le verre, bannière quand elle est choisie. */
    static final class App extends IconTile {
        private final AppRepo.App app;
        private IconArt art;
        private WatchNext.Entry playing;
        private boolean asked;
        private final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG);
        private Paint face;
        /** Entrée de la TV : une prise dessinée par Lumen, comme les autres pictogrammes de l'accueil. */
        private final Glyph socket;
        private Bitmap socketMirror;

        App(MainActivity a, AppRepo.App app, boolean floor) {
            super(a, app.label, a.u(W), a.u(H), 0.14f, floor);
            this.app = app;
            tag = app;
            socket = app.isInput() ? new Glyph(app.socket(), 0xFFFFFFFF) : null;
            near();
        }

        @Override void near() {
            if (asked || socket != null) return;
            asked = true;
            IconArt.get(a, app, w, h, new IconArt.Ready() {
                @Override public void onArt(IconArt x) { art = x; face = IconArt.paint(x.lit); redraw(); if (lit > 0f && a.rows != null) a.rows.glow(App.this); }
            });
        }

        @Override void bind(HomeRows.Word word) { playing = word.playing; super.bind(word); }
        @Override int glow() { return art == null ? super.glow() : art.glow; }
        @Override int edge() { return socket != null ? Palette.SELECTED : art == null ? 0xFF1C1D22 : art.edge; }
        @Override Bitmap mirrored() {
            if (socket == null) return art == null ? null : art.mirror;
            return socketMirror != null ? socketMirror : (socketMirror = symbolMirror(socket, app.label));
        }

        @Override void drawRest(Canvas c, int alpha) {
            if (socket != null) { symbol(c, socket, app.label, alpha << 24 | 0xFFFFFF); return; }
            if (art == null) { IconArt.name(c, app.label, w, h / 2f, h * 0.2f, alpha << 24 | 0xFFFFFF); return; }
            img.setAlpha(alpha * 236 / 255);
            c.drawBitmap(art.rest, 0, 0, img);
        }

        @Override void drawLit(Canvas c, float width, int alpha) {
            if (socket != null) {
                fill(c, width, Palette.SELECTED, alpha);
                symbol(c, socket, app.label, alpha << 24 | (Palette.ON_SELECTED & 0xFFFFFF));
                return;
            }
            if (art == null) {
                fill(c, width, edge(), alpha);
                IconArt.name(c, app.label, w, h / 2f, h * 0.2f, alpha << 24 | 0xFFFFFF);
                return;
            }
            image(c, face, width, alpha);
        }

        /** « Dark », « Épisode 3 · 24 min restantes », et où tu en es. */
        @Override void drawOpen(Canvas c, float level) {
            if (playing == null) return;
            int alpha = Math.round(255 * Math.max(0f, level * 1.8f - 0.8f));
            if (alpha == 0) return;
            int e = edge();
            boolean dark = ((e >> 16 & 255) * 3 + (e >> 8 & 255) * 6 + (e & 255)) / 10 > 150; // carte claire : texte sombre
            int ink = dark ? Palette.ON_SELECTED : 0xFFFFFFFF;
            float x = w + a.u(24), room = a.u(OPEN - 60);
            TextPaint p = pen(42, false, ink);
            p.setTypeface(Fonts.get("sans-serif-light", Typeface.NORMAL));
            p.setLetterSpacing(-0.02f);
            String more = HomeContent.join(playing.subtitle, playing.remaining);
            boolean two = !more.isEmpty(), line = playing.progress > 0f;
            text(c, p, playing.title, x, a.u(two ? 66 : 82), room, alpha);
            text(c, pen(20, false, (ink & 0xFFFFFF) | 0xCC000000), more, x, a.u(97), room, alpha);
            if (line) bar(c, x, a.u(two ? 116 : 108), room, playing.progress, (ink & 0xFFFFFF) | 0x40000000, ink, alpha);
        }
    }

    /** Un pictogramme et un mot (« Toutes les applis », « Tout voir », « Toute la maison »). */
    static final class Label extends IconTile {
        private final Glyph glyph;
        private final boolean floor;
        /** Son reflet au sol, fait une fois. */
        private Bitmap mirror;

        Label(MainActivity a, String title, int glyphType, int w, int h, boolean floor) {
            super(a, title, w, h, 0.14f * a.u(W) / Math.max(w, a.u(W)), floor);
            glyph = new Glyph(glyphType, 0xFFFFFFFF);
            this.floor = floor;
        }

        @Override Bitmap mirrored() {
            if (!floor || mirror != null) return mirror;
            mirror = symbolMirror(glyph, title);
            return mirror;
        }

        @Override int edge() { return Palette.SELECTED; }
        @Override void drawRest(Canvas c, int alpha) { symbol(c, glyph, title, alpha << 24 | 0xFFFFFF); }
        @Override void drawLit(Canvas c, float width, int alpha) {
            fill(c, width, Palette.SELECTED, alpha);
            symbol(c, glyph, title, alpha << 24 | (Palette.ON_SELECTED & 0xFFFFFF));
        }
    }

    /** Un appareil ou une scène de la maison : son nom, son état, son intensité. */
    static final class House extends IconTile {
        private HomeRows.Word word;

        House(MainActivity a, HomeRows.Word word) {
            super(a, word.title, a.u(W), a.u(H), 0.14f, false);
            this.word = word;
        }

        @Override void bind(HomeRows.Word x) { word = x; super.bind(x); }
        @Override int edge() { return Palette.SELECTED; }
        @Override void drawRest(Canvas c, int alpha) { lines(c, 0xFFFFFFFF, word.color, word.level == 0f ? alpha * 6 / 10 : alpha); }
        @Override void drawLit(Canvas c, float width, int alpha) {
            fill(c, width, Palette.SELECTED, alpha);
            lines(c, Palette.ON_SELECTED, Palette.mix(word.color, 0xFF000000, 0.18f), alpha);
        }

        private void lines(Canvas c, int ink, int light, int alpha) {
            float x = a.u(24), room = w - 2 * x;
            text(c, pen(26, true, ink), title, x, a.u(54), room, alpha);
            text(c, pen(20, false, (ink & 0xFFFFFF) | 0xB3000000), word.state, x, a.u(86), room, alpha);
            if (word.level >= 0) bar(c, x, a.u(112), room, word.level, (ink & 0xFFFFFF) | 0x33000000, light, alpha);
        }
    }

    /** Une image : épisode en cours, affiche. Son titre la remplace tant qu'elle n'est pas là. */
    static final class Picture extends IconTile {
        interface Loader { Bitmap load(); }

        private static final ExecutorService IO = Executors.newFixedThreadPool(2);
        private final Loader loader;
        private float progress;
        private boolean asked;
        private Paint img;

        Picture(MainActivity a, String title, int w, int h, Loader loader) {
            super(a, title, w, h, 0.08f, false);
            this.loader = loader;
        }

        @Override void bind(HomeRows.Word word) { progress = word.level; super.bind(word); }

        @Override void near() {
            if (asked) return;
            asked = true;
            IO.execute(new Runnable() {
                @Override public void run() {
                    Bitmap b = null;
                    try { b = fit(loader.load(), w, h); } catch (Throwable ignored) { }
                    final Bitmap got = b;
                    a.h.post(new Runnable() {
                        @Override public void run() {
                            if (got == null) { asked = false; return; } // pas de réseau : on redemandera au prochain passage
                            img = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                            img.setShader(new BitmapShader(got, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
                            redraw();
                        }
                    });
                }
            });
        }

        /** Copie à la taille affichée, recadrée au centre (vers le haut si l'image est verticale). */
        private static Bitmap fit(Bitmap b, int w, int h) {
            if (b == null) return null;
            float k = Math.max(w / (float) b.getWidth(), h / (float) b.getHeight());
            Matrix m = new Matrix();
            m.setScale(k, k);
            m.postTranslate((w - b.getWidth() * k) / 2f, (h - b.getHeight() * k) * (b.getHeight() > b.getWidth() ? 0.25f : 0.5f));
            Bitmap out = Bitmap.createBitmap(w, h, Immersive.SMALL ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888);
            new Canvas(out).drawBitmap(b, m, new Paint(Paint.FILTER_BITMAP_FLAG));
            return out;
        }

        @Override int edge() { return 0xFF2A2D36; }
        @Override void drawRest(Canvas c, int alpha) { show(c, alpha, 0.9f); }
        @Override void drawLit(Canvas c, float width, int alpha) { fill(c, width, edge(), alpha); show(c, alpha, 1f); }

        private void show(Canvas c, int alpha, float k) {
            if (img != null) image(c, img, w, Math.round(alpha * k));
            else IconArt.name(c, title, w, h / 2f, a.u(24), alpha << 24 | 0xFFFFFF);
            if (progress >= 0f) bar(c, a.u(18), h - a.u(22), w - a.u(36), progress, 0x66FFFFFF, 0xFFFFFFFF, alpha);
        }
    }
}
