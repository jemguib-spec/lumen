// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.Bitmap;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fond immersif : quand la sélection s'arrête sur une appli qui a un film ou un épisode en cours, le
 * paysage laisse place à l'image de ce programme, assombrie ; de même dans les rangées Reprendre et
 * À l'affiche, où le fond suit le titre choisi. Le paysage revient dès que la sélection passe à autre
 * chose. Mêmes règles que « Reprendre » (rien n'est téléchargé pour un programme en cours si
 * « Affiches des épisodes » est désactivé), rien n'est enregistré.
 */
final class Immersive {
    private static final long DWELL_MS = 700, TITLE_MS = 350;
    /** Petite TV (peu de mémoire par appli) : images plus légères. */
    static final boolean SMALL = Runtime.getRuntime().maxMemory() < 160L << 20;

    /** Une image de fond possible. */
    abstract static class Art {
        /** Distingue les images : la même n'est pas rechargée. */
        final String id;
        final boolean portrait;

        Art(String id, boolean portrait) { this.id = id; this.portrait = portrait; }

        /** Chargée hors de l'écran (fichier ou réseau) ; null si elle n'est pas disponible. */
        abstract Bitmap load();
    }

    /** Trouve l'image au moment de l'afficher (les « en cours » arrivent parfois après la sélection). */
    interface Source { Art art(); }

    private final MainActivity a;
    final FrameLayout view;
    private final ImageView image;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private Source wanted;
    /** Groupe choisi (une appli, une rangée) et groupe affiché : dans un même groupe, les images se fondent l'une dans l'autre. */
    private String group, shownGroup, shownArt;
    private volatile int generation;
    /** Verre du vrai fond (rendu au départ) et verre de l'image affichée. */
    private Bitmap wallGlass, posterGlass;

    Immersive(MainActivity a) {
        this.a = a;
        view = new FrameLayout(a);
        image = new ImageView(a);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.addView(image, MainActivity.match());
        View veil = new View(a); // l'image reste un fond : les mots et l'heure doivent rester lisibles
        veil.setBackgroundColor(0x4D04040A);
        view.addView(veil, MainActivity.match());
        view.setAlpha(0f);
        view.setVisibility(View.GONE);
    }

    boolean showing() { return shownGroup != null; }

    /** Une appli vient d'être choisie : son programme en cours, si elle en publie un. */
    void focusApp(final AppRepo.App app) {
        focus("app:" + app.pkg, new Source() {
            @Override public Art art() { return a.prefs.topShelf() ? entryArt(a.shelf.firstWithArt(app.pkg)) : null; }
        }, DWELL_MS);
    }

    /** Un programme de la rangée Reprendre vient d'être choisi : le fond devient le sien. */
    void focusEntry(final WatchNext.Entry e) {
        focus("resume", new Source() { @Override public Art art() { return entryArt(e); } }, TITLE_MS);
    }

    /** Un titre de la rangée À l'affiche vient d'être choisi. */
    void focusTitle(final Tmdb.Title t) {
        focus("screen", new Source() {
            @Override public Art art() {
                if (t.backdrop == null || t.backdrop.isEmpty()) return null;
                return new Art(t.backdrop, false) { @Override Bitmap load() { return Tmdb.poster(t.backdrop, SMALL ? 780 : 1280); } };
            }
        }, TITLE_MS);
    }

    /** La sélection est sur autre chose : le paysage revient. */
    void leave() { focus(null, null, 0); }

    /** L'image d'un programme en cours, pour la rangée Reprendre ; mêmes règles que le fond. Hors de l'écran. */
    Bitmap still(WatchNext.Entry e) {
        Art x = entryArt(e);
        return x == null ? null : x.load();
    }

    private Art entryArt(final WatchNext.Entry e) {
        if (e == null || e.poster == null || e.poster.isEmpty()) return null;
        final boolean network = a.prefs.shelfPosters();
        if (!network && !e.poster.startsWith("content://")) return null;
        return new Art(e.poster, e.portrait) { @Override Bitmap load() { return WatchNext.poster(a, e.poster, network); } };
    }

    private void focus(String g, Source s, long delay) {
        group = g;
        wanted = s;
        a.h.removeCallbacks(arm);
        generation++; // une image encore en chargement pour l'ancienne sélection ne s'affichera pas
        if (showing() && !shownGroup.equals(g)) clear(true);
        if (s != null) a.h.postDelayed(arm, delay);
    }

    private boolean allowed() { return a.prefs.immersive() && !a.appsOpen && !a.ambientOn && !a.idle && a.resumedNow; }

    private final Runnable arm = new Runnable() {
        @Override public void run() {
            if (wanted == null || !allowed()) return;
            final Art art = wanted.art();
            final String g = group;
            if (art == null) { if (showing()) clear(true); return; } // titre sans image : pas celle du précédent
            if (art.id.equals(shownArt)) return; // déjà à l'écran
            final int gen = ++generation;
            io.execute(new Runnable() {
                @Override public void run() {
                    if (gen != generation) return; // la sélection est déjà repartie : rien à charger
                    Bitmap p = art.load();
                    final Bitmap big = p == null ? null : backdropOf(p, art.portrait);
                    if (big == null) return;
                    a.h.post(new Runnable() {
                        @Override public void run() { if (gen == generation && allowed()) show(g, art, big); }
                    });
                }
            });
        }
    };

    /**
     * Image recadrée en 16:9. Assez grande et couchée, elle reste nette ; petite ou verticale, elle est
     * adoucie : agrandie en plein écran, elle ne montre ni pixels ni texte coupé.
     */
    private static Bitmap backdropOf(Bitmap p, boolean portrait) {
        try {
            int w = p.getWidth(), h = p.getHeight();
            if (w < 16 || h < 16) return null;
            int cw = w, ch = w * 9 / 16;
            if (ch > h) { ch = h; cw = h * 16 / 9; }
            // affiche verticale : on garde le haut (visages, titre), pas le milieu
            Bitmap crop = Bitmap.createBitmap(p, (w - cw) / 2, portrait ? (h - ch) / 4 : (h - ch) / 2, cw, ch);
            if (!portrait && cw >= 900) return crop;
            Bitmap out = portrait ? Glass.soft(crop, 240, 135) : Glass.soft(crop, 480, 270);
            if (crop != p) crop.recycle(); // p reste dans le cache des affiches
            return out;
        } catch (Throwable t) { return null; }
    }

    private void show(String g, Art art, Bitmap big) {
        boolean swap = showing() && image.getDrawable() != null; // d'un programme à l'autre : fondu entre les deux images
        if (!showing()) wallGlass = Glass.backdrop();
        shownGroup = g;
        shownArt = art.id;
        if (swap) {
            android.graphics.drawable.Drawable old = image.getDrawable();
            if (old instanceof android.graphics.drawable.TransitionDrawable) old = ((android.graphics.drawable.TransitionDrawable) old).getDrawable(1);
            android.graphics.drawable.TransitionDrawable td = new android.graphics.drawable.TransitionDrawable(
                    new android.graphics.drawable.Drawable[]{old, new android.graphics.drawable.BitmapDrawable(a.getResources(), big)});
            image.setImageDrawable(td);
            td.startTransition(Motion.MEDIUM);
        } else image.setImageBitmap(big);
        view.animate().cancel();
        view.setVisibility(View.VISIBLE);
        view.animate().alpha(1f).setStartDelay(0).setDuration(Motion.SLOW).setInterpolator(Motion.EASE).start();
        Glass.setSource(big);
        posterGlass = Glass.backdrop();
        a.backdropChanged();
        a.setCaption("", null); // la légende est celle du paysage
    }

    /**
     * Le diaporama a changé de fond derrière l'image : on retient son verre pour plus tard et on
     * garde celui de l'image. false si rien n'est affiché (le nouveau fond s'applique normalement).
     */
    boolean keepOver() {
        if (!showing()) return false;
        wallGlass = Glass.backdrop();
        Glass.setBackdrop(posterGlass);
        return true;
    }

    /** Retour au paysage. */
    void clear(boolean animate) {
        a.h.removeCallbacks(arm);
        generation++;
        if (!showing()) return;
        shownGroup = null;
        shownArt = null;
        posterGlass = null;
        view.animate().cancel();
        if (animate) {
            view.animate().alpha(0f).setStartDelay(0).setDuration(Motion.SLOW).setInterpolator(Motion.EASE).withEndAction(new Runnable() {
                @Override public void run() { if (!showing()) { view.setVisibility(View.GONE); image.setImageDrawable(null); } }
            }).start();
        } else {
            view.setAlpha(0f);
            view.setVisibility(View.GONE);
            image.setImageDrawable(null);
        }
        Glass.setBackdrop(wallGlass);
        wallGlass = null;
        a.backdropChanged();
        WallItem cur = a.wall.current();
        if (cur != null) a.setCaption(cur.title, cur.credit);
    }
}
