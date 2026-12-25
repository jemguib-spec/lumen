// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * L'accueil : des rangées d'icônes de verre posées devant le paysage. En haut, les boutons de Lumen ;
 * en bas, les applis, sur un sol qui les reflète ; dessous, Reprendre, À l'affiche et Maison, qui
 * montent quand on descend. ◀ ▶ choisit une icône, ▲ ▼ change de rangée.
 *
 * Tout ce qui bouge est une translation, une échelle ou une opacité ; seules l'icône qui s'éteint et
 * celle qui s'allume sont redessinées. Les flèches sont traitées ici, sans recherche de voisin : la
 * réponse est immédiate, même sur une petite TV.
 */
final class HomeRows {
    static final String LUMEN = "lumen", APPS = "apps", RESUME = "resume", SCREEN = "screen", HOUSE = "house";
    private static final String[] ORDER = {LUMEN, APPS, RESUME, SCREEN, HOUSE};

    /** Cotes pour un écran de 1080 de haut, comptées depuis le haut. */
    static final int SIDE = 112;
    private static final int BUTTONS_Y = 58, CONTEXT_Y = 630, APPS_Y = 716, NEXT_Y = 1010, TITLE_H = 76, ROW_GAP = 60;
    /** Où s'arrêtent les icônes de la rangée choisie, sous les applis. */
    private static final int LOWER_Y = 568, HOUSE_Y = 700;
    private static final int MOVE_MS = 240;
    /** L'icône choisie s'ouvre sur la vidéo en cours après ce temps d'arrêt, comme le fond (Immersive). */
    private static final long OPEN_AFTER_MS = 700;
    /** Les voisines de l'icône choisie s'écartent un peu. */
    private static final int ASIDE = 12;

    /** Une icône de l'accueil et ce qu'elle dit. */
    static class Word {
        final String key, title;
        /** Précision : lue au-dessus des icônes, ou sous le titre en grand (À l'affiche, Maison). */
        String context = "";
        /** Avancement ou intensité, de 0 à 1 ; -1 : rien à dire. */
        float level = -1;
        /** État court et couleur de la lumière (Maison). */
        String state = "";
        int color = 0xFFFFC46B;
        /** Vidéo en cours dans cette appli. */
        WatchNext.Entry playing;
        Object tag;
        Tile tile;

        Word(String key, String title) { this.key = key; this.title = title; }

        /** Son icône. */
        IconTile make(MainActivity a) { return new IconTile.Label(a, title, Glyph.GRID, a.u(IconTile.W), a.u(IconTile.H), false); }
        void open() { }
        /** Appui long ; false : rien de particulier. */
        boolean menu() { return false; }
        /** L'icône vient d'être choisie : le fond peut la suivre. */
        void dwell(MainActivity a) { a.immersive.leave(); }
    }

    private final class Row {
        final String id;
        /** Titre et icônes ; se place d'un bloc. */
        final FrameLayout box = new FrameLayout(a);
        final LinearLayout strip = new LinearLayout(a);
        final TextView title;
        final List<Word> words = new ArrayList<>();
        int index;
        /** Défilement de la rangée, et haut de ses icônes avant que l'accueil ne descende. */
        float scroll;
        int top;

        Row(String id) {
            this.id = id;
            box.setClipChildren(false);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            strip.setClipChildren(false);
            strip.setClipToPadding(false);
            boolean lower = !LUMEN.equals(id) && !APPS.equals(id);
            title = lower ? a.text(28, "sans-serif-medium", 0xFFFFFFFF) : null;
            if (lower) {
                box.setVisibility(View.INVISIBLE); // tant qu'elle est vide
                title.setText(name(id));
                title.setShadowLayer(a.u(10), 0, 0, Palette.SHADOW);
                box.addView(title, at(SIDE, 0, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            // plus large que l'écran : la rangée glisse dessous
            box.addView(strip, at(SIDE, lower ? TITLE_H : 0, a.u(12000), ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        boolean shown(int i) { return words.get(i).tile.getVisibility() == View.VISIBLE; }

        /** Icône affichée suivante dans ce sens, ou -1. */
        int next(int from, int step) {
            for (int i = from + step; i >= 0 && i < words.size(); i += step) if (shown(i)) return i;
            return -1;
        }

        boolean empty() { return next(-1, 1) < 0; }

        Word current() { return index >= 0 && index < words.size() ? words.get(index) : null; }
    }

    private final MainActivity a;
    final FrameLayout view;
    /** Les rangées sous les boutons ; monte d'un bloc quand on descend. */
    private final FrameLayout column;
    /** Ce qui porte la colonne : le mode veille la fait partir sans toucher à sa position. */
    private final FrameLayout deck;
    private final TextView context, more, big, bigMore;
    private final LinearLayout about;
    private final ImageView halo, blur;
    private final java.util.Map<String, Row> rows = new java.util.HashMap<>();
    private Row active;
    private String greeting = "";
    private boolean moving;
    /** Message passager (showNotice) : il prend la place du contexte, puis la lui rend. */
    private String said;
    private final Runnable hush = new Runnable() { @Override public void run() {
        said = null;
        showContext();
        if (is(RESUME)) fade(context, 0f, true);
    } };

    HomeRows(MainActivity a) {
        this.a = a;
        view = new FrameLayout(a);
        view.setClipChildren(false);

        // dans Reprendre, le fond s'adoucit : les images des épisodes passent devant
        blur = new ImageView(a);
        blur.setScaleType(ImageView.ScaleType.FIT_XY);
        blur.setColorFilter(0x66000008, PorterDuff.Mode.SRC_ATOP);
        blur.setAlpha(0f);
        blur.setVisibility(View.INVISIBLE);
        view.addView(blur, MainActivity.match());

        context = a.text(28, "sans-serif", 0xD9FFFFFF);
        context.setShadowLayer(a.u(10), 0, 0, Palette.SHADOW);
        context.setSingleLine(true);
        context.setEllipsize(TextUtils.TruncateAt.END);
        view.addView(context, at(SIDE, CONTEXT_Y, a.u(1600), ViewGroup.LayoutParams.WRAP_CONTENT));

        // À l'affiche et Maison : le titre choisi, en grand au-dessus de sa rangée
        about = new LinearLayout(a);
        about.setOrientation(LinearLayout.VERTICAL);
        about.setGravity(Gravity.BOTTOM);
        big = a.text(84, "sans-serif-light", 0xFFFFFFFF);
        big.setLetterSpacing(-0.03f);
        bigMore = a.text(28, "sans-serif", 0xE6FFFFFF);
        for (TextView t : new TextView[]{big, bigMore}) {
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setShadowLayer(a.u(14), 0, 0, 0x80000000);
            about.addView(t);
        }
        bigMore.setPadding(0, a.u(16), 0, 0);
        about.setAlpha(0f);
        view.addView(about, at(SIDE, 0, a.u(1500), a.u(LOWER_Y - TITLE_H - 52)));

        column = new FrameLayout(a);
        column.setClipChildren(false);
        deck = new FrameLayout(a);
        deck.setClipChildren(false);
        deck.addView(column, at(0, 0, ViewGroup.LayoutParams.MATCH_PARENT, a.u(3200)));
        view.addView(deck, MainActivity.match());

        for (String id : ORDER) {
            Row r = new Row(id);
            rows.put(id, r);
            if (LUMEN.equals(id)) view.addView(r.box, at(0, BUTTONS_Y, ViewGroup.LayoutParams.MATCH_PARENT, a.u(180)));
            else column.addView(r.box, at(0, 0, ViewGroup.LayoutParams.MATCH_PARENT, a.u(620)));
        }
        rows.get(LUMEN).strip.setTranslationX(-a.u(18)); // le trait du premier pictogramme, pas son disque, tombe sur la marge

        // la lumière que l'appli choisie renvoie sur le sol
        halo = new ImageView(a);
        halo.setScaleType(ImageView.ScaleType.FIT_XY);
        halo.setImageBitmap(haloBitmap());
        halo.setAlpha(0f);
        Row apps = rows.get(APPS);
        apps.top = APPS_Y;
        apps.box.setTranslationY(a.u(APPS_Y));
        apps.box.addView(halo, 0, at(0, IconTile.H - 110, a.u(HALO_W), a.u(300)));

        more = a.text(24, "sans-serif-medium", 0xB3FFFFFF);
        more.setText(L.t("Toutes les applis"));
        more.setShadowLayer(a.u(8), 0, 0, Palette.SHADOW);
        more.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); // un rappel : on y va avec ▼
        view.addView(more, at(SIDE, NEXT_Y, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        active = apps;
        tint();
    }

    private static final int HALO_W = 1040;

    private FrameLayout.LayoutParams at(int x, int y, int w, int h) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(w, h, Gravity.TOP | Gravity.START);
        p.leftMargin = a.u(x);
        p.topMargin = a.u(y);
        return p;
    }

    private static Bitmap haloBitmap() {
        int w = 128, h = 48;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(1f, h / (float) w);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(w / 2f, w / 2f, w / 2f, new int[]{0xCCFFFFFF, 0x66FFFFFF, 0x1CFFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.32f, 0.66f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, w, p);
        return b;
    }

    /** Le fond a changé : le flou de Reprendre suit (le verre des icônes se redessine avec refreshGlass). */
    void tint() { if (Glass.backdrop() != null) blur.setImageBitmap(Glass.backdrop()); }

    // ------------------------------------------------------------------ contenu

    private void wire(final Tile t) {
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (moving) { a.stopMoving(); return; }
                Word now = wordOf(t);
                if (now != null) now.open();
            }
        });
        t.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                Word now = wordOf(t);
                return !moving && now != null && now.menu();
            }
        });
    }

    /** Ce que dit cette icône maintenant (setRow a pu le remplacer sans toucher à la vue). */
    private Word wordOf(Tile t) {
        for (Word w : active.words) if (w.tile == t) return w;
        return null;
    }

    private void put(Row r, Word w, Tile t, int gap) {
        w.tile = t;
        if (w.tag != null) t.tag = w.tag;
        wire(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = a.u(gap);
        if (t instanceof IconTile) lp.width = ((IconTile) t).w; // son reflet et son ouverture débordent
        else if (t instanceof RoundButton) lp.width = a.u(RoundButton.SIZE);
        r.strip.addView(t, lp);
        r.words.add(w);
    }

    /** Un bouton de Lumen, affiché ou masqué par updateButtons. */
    RoundButton addButton(Word w, int glyph) {
        RoundButton t = new RoundButton(a, glyph, w.title);
        put(rows.get(LUMEN), w, t, RoundButton.GAP);
        return t;
    }

    /**
     * Remplit une rangée. Mêmes icônes qu'avant : les vues restent, seul ce qu'elles disent change.
     * Sinon la sélection reste sur focusKey, sur l'icône d'avant, ou à la même place.
     */
    void setRow(String id, List<Word> list, String focusKey) {
        Row r = rows.get(id);
        if (sameKeys(r, list) && focusKey == null) {
            for (int i = 0; i < list.size(); i++) {
                Word w = list.get(i);
                w.tile = r.words.get(i).tile;
                w.tile.tag = w.tag;
                r.words.set(i, w);
                if (w.tile instanceof IconTile) ((IconTile) w.tile).bind(w);
            }
            if (r != active) return;
            showContext();
            armOpen(); // un programme en cours a pu arriver
            if (!a.appsOpen && !a.ambientOn && !a.idle && a.overlay == null) r.current().dwell(a);
            return;
        }
        Word before = r.current();
        String want = focusKey != null ? focusKey : before == null ? null : before.key;
        boolean had = r == active && a.getCurrentFocus() != null && MainActivity.isInside(a.getCurrentFocus(), r.strip);
        int keep = r.index;
        r.strip.removeAllViews();
        r.words.clear();
        for (Word w : list) {
            IconTile t = w.make(a);
            put(r, w, t, IconTile.GAP);
            t.bind(w);
        }
        r.index = Math.max(0, Math.min(keep, list.size() - 1));
        for (int i = 0; i < list.size(); i++) if (list.get(i).key.equals(want)) r.index = i;
        if (r == active && r.empty()) { goRow(rows.get(APPS)); return; }
        stack(false);
        if (r != active) place(r, false);
        else select(r, r.index, false, had || a.getCurrentFocus() == null);
    }

    private static boolean sameKeys(Row r, List<Word> list) {
        if (r.words.size() != list.size()) return false;
        for (int i = 0; i < list.size(); i++)
            if (!r.words.get(i).key.equals(list.get(i).key) || !r.words.get(i).title.equals(list.get(i).title)) return false;
        return !list.isEmpty();
    }

    /** Un bouton de Lumen a changé (nom, présence). */
    void lumenChanged() {
        Row r = rows.get(LUMEN);
        if (!r.words.isEmpty() && (r.current() == null || !r.shown(r.index))) {
            int n = r.next(r.index, 1);
            if (n < 0) n = r.next(r.index, -1);
            r.index = Math.max(0, n);
        }
        int first = r.next(-1, 1);
        for (int i = 0; i < r.words.size(); i++) ((RoundButton) r.words.get(i).tile).first(i == first);
        if (r != active) return;
        if (r.empty()) goRow(rows.get(APPS));
        else select(r, r.index, false, a.overlay == null && !a.appsOpen);
    }

    // ------------------------------------------------------------------ disposition

    private static int cardHeight(String id) {
        return RESUME.equals(id) ? HomeContent.RESUME_H + 96 : SCREEN.equals(id) ? HomeContent.POSTER_H : IconTile.H;
    }

    /**
     * Empile les rangées qui ont quelque chose à montrer et amène celle qu'on a choisie à sa place. Au
     * repos, on ne voit sous les applis que le nom de la suivante.
     */
    private void stack(boolean animate) {
        int y = NEXT_Y;
        for (int i = 2; i < ORDER.length; i++) {
            Row r = rows.get(ORDER[i]);
            r.box.setVisibility(r.empty() ? View.INVISIBLE : View.VISIBLE);
            if (r.empty()) continue;
            r.top = y + TITLE_H;
            r.box.setTranslationY(a.u(y));
            y = r.top + cardHeight(r.id) + ROW_GAP;
        }
        boolean lower = lower(active);
        float to = lower ? a.u((HOUSE.equals(active.id) ? HOUSE_Y : LOWER_Y) - active.top) : 0;
        boolean past = false;
        for (int i = ORDER.length - 1; i >= 1; i--) { // une rangée dépassée s'efface ; Reprendre garde les applis au-dessus d'elle
            Row r = rows.get(ORDER[i]);
            if (r.empty() && r.title != null) continue; // reste cachée
            float alpha = past && !(APPS.equals(r.id) && is(RESUME)) ? 0f : 1f;
            if (r == active) past = true;
            fade(r.box, alpha, animate);
            if (r.title == null) continue;
            float up = r == active ? -a.u(20) : 0; // l'icône choisie se soulève : son titre lui laisse la place
            fade(r.title, r == active ? 1f : 0.7f, animate);
            if (animate) r.title.animate().translationY(up).setStartDelay(0).setDuration(MOVE_MS).start(); else r.title.setTranslationY(up);
        }
        fade(about, is(SCREEN) || is(HOUSE) ? 1f : 0f, animate);
        about.setTranslationY(is(HOUSE) ? a.u(HOUSE_Y - LOWER_Y) : 0);
        context.setTranslationY(0);
        fade(context, lower ? 0f : 1f, animate);
        fade(blur, is(RESUME) ? 1f : 0f, animate);
        fade(more, neighbour(lower ? active : rows.get(APPS), 1) == null ? 1f : 0f, animate);
        if (!a.ambientOn && !a.idle) a.captionBox.animate().alpha(lower || a.appsOpen ? 0f : 1f).setStartDelay(0).setDuration(MOVE_MS).start();
        if (animate) column.animate().translationY(to).setStartDelay(0).setDuration(MOVE_MS + 60).setInterpolator(Motion.EASE).withEndAction(settled).start();
        else { column.animate().cancel(); column.setTranslationY(to); }
        // les images de cette rangée et de la suivante se chargent maintenant, pas celles des autres
        near(active);
        near(neighbour(active, 1));
    }

    private static void near(Row r) {
        if (r != null) for (Word w : r.words) if (w.tile instanceof IconTile) ((IconTile) w.tile).near();
    }

    private static void fade(final View v, final float to, boolean animate) {
        v.animate().cancel();
        if (to > 0f) v.setVisibility(View.VISIBLE);
        if (!animate) { v.setAlpha(to); if (to == 0f) v.setVisibility(View.INVISIBLE); return; }
        if (v.getAlpha() == to) { if (to == 0f) v.setVisibility(View.INVISIBLE); return; }
        v.animate().alpha(to).setStartDelay(0).setDuration(MOVE_MS).setInterpolator(Motion.EASE).withEndAction(new Runnable() {
            @Override public void run() { if (to == 0f) v.setVisibility(View.INVISIBLE); }
        }).start();
    }

    /** Un glissement se termine : le verre reprend le morceau de fond qui est maintenant derrière lui. */
    private final Runnable settled = new Runnable() {
        @Override public void run() {
            for (Row r : rows.values()) if (r.box.getVisibility() == View.VISIBLE)
                for (Word w : r.words) if (w.tile instanceof IconTile) ((IconTile) w.tile).redraw();
        }
    };

    private static boolean lower(Row r) { return r.title != null; }

    // ------------------------------------------------------------------ sélection

    /** ◀ ▶ ▲ ▼ sur l'accueil. true : la touche est prise (toujours, sauf si elle n'est pas une flèche). */
    boolean key(int code, boolean repeat) {
        int n;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if ((n = active.next(active.index, -1)) >= 0) select(active, n, true, true);
                else if (!repeat && is(APPS)) ResumePanel.openResume(a);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if ((n = active.next(active.index, 1)) >= 0) select(active, n, true, true);
                else if (!repeat && is(APPS) && rows.get(SCREEN).empty()) RecoPanel.open(a); // sinon À l'affiche est à deux ▼, inutile de l'ouvrir par mégarde
                return true;
            case KeyEvent.KEYCODE_DPAD_UP: {
                if (repeat) return true;
                Row r = neighbour(active, -1);
                if (r != null) goRow(r);
                else if (a.notify.shadeUseful()) a.notify.openShade();
                return true;
            }
            case KeyEvent.KEYCODE_DPAD_DOWN: {
                if (repeat) return true;
                Row r = neighbour(active, 1);
                if (r != null) goRow(r); else a.openApps();
                return true;
            }
            default: return false;
        }
    }

    boolean is(String id) { return active.id.equals(id); }

    private Row neighbour(Row of, int step) {
        int i = 0;
        while (!ORDER[i].equals(of.id)) i++;
        for (i += step; i >= 0 && i < ORDER.length; i += step) if (!rows.get(ORDER[i]).empty()) return rows.get(ORDER[i]);
        return null;
    }

    /** Retour aux applis, sur celle de l'heure (touche Accueil, démarrage). */
    void home(String usualKey) {
        Row r = rows.get(APPS);
        for (int i = 0; i < r.words.size(); i++) if (r.words.get(i).key.equals(usualKey)) { r.index = i; break; }
        if (usualKey == null) r.index = 0;
        if (r != active) goRow(r); else refocus();
    }

    /** La sélection revient sur l'icône en cours (un panneau vient de se fermer). */
    void refocus() {
        if (active.empty()) return;
        stack(false);
        select(active, active.index, false, true);
    }

    private void goRow(Row to) {
        Row from = active;
        active = to;
        if (from != to) for (Word w : from.words) w.tile.setLit(0f, true);
        if (from != to) spread(from, true);
        if (to.words.isEmpty()) return;
        if (!to.shown(to.index)) to.index = Math.max(0, to.next(-1, 1));
        stack(true);
        select(to, to.index, true, true);
    }

    private void select(Row r, int i, boolean animate, boolean focus) {
        if (animate) said = null; // on est passé à autre chose : le message s'efface
        r.index = i;
        Word w = r.current();
        if (w == null) return;
        for (int k = 0; k < r.words.size(); k++) r.words.get(k).tile.setLit(k == i ? 1f : 0f, animate);
        place(r, animate);
        spread(r, animate);
        glow(animate);
        showContext();
        armOpen();
        if (focus && !w.tile.isFocused()) w.tile.requestFocus();
        a.parallax(r.words.size() < 2 ? 0f : i / (float) (r.words.size() - 1) - 0.5f);
        if (!a.appsOpen && !a.ambientOn) w.dwell(a);
    }

    private static int width(Word w) { return w.tile.getLayoutParams().width; }

    /** Bord gauche de l'icône i dans sa rangée. */
    private int offset(Row r, int i) {
        int x = 0;
        for (int k = 0; k < i; k++) if (r.shown(k)) x += width(r.words.get(k)) + a.u(IconTile.GAP);
        return x;
    }

    /** Fait glisser la rangée juste assez pour que l'icône choisie (et sa carte ouverte) soit entière. */
    private void place(Row r, boolean animate) {
        if (r.words.isEmpty() || LUMEN.equals(r.id)) return;
        int left = offset(r, r.index), w = width(r.words.get(r.index)) + more(r), room = a.u(1920 - 2 * SIDE);
        float x = Math.max(0, Math.min(r.scroll, left));
        if (left + w - x > room) x = left + w - room;
        if (x == r.scroll && animate) return;
        r.scroll = x;
        if (animate) r.strip.animate().translationX(-x).setStartDelay(0).setDuration(MOVE_MS).setInterpolator(Motion.EASE).withEndAction(settled).start();
        else { r.strip.animate().cancel(); r.strip.setTranslationX(-x); }
    }

    /** Ce que la carte ouverte prend en plus de l'icône. */
    private static int more(Row r) { return opened(r) ? ((IconTile) r.current().tile).spread() : 0; }

    private static boolean opened(Row r) {
        Word w = r.current();
        return w != null && w.tile instanceof IconTile && ((IconTile) w.tile).isOpen();
    }

    /** Les voisines s'écartent de l'icône choisie, et de sa carte quand elle s'ouvre. */
    private void spread(Row r, boolean animate) {
        if (LUMEN.equals(r.id)) return;
        int after = a.u(ASIDE) + more(r);
        for (int k = 0; k < r.words.size(); k++) {
            View t = r.words.get(k).tile;
            float to = r != active || k == r.index ? 0 : k < r.index ? -a.u(ASIDE) : after;
            if (animate) t.animate().translationX(to).setStartDelay(0).setDuration(MOVE_MS).setInterpolator(Motion.EASE).start();
            else { t.animate().cancel(); t.setTranslationX(to); }
        }
    }

    // ------------------------------------------------------------------ la carte ouverte et la lumière au sol

    private final Runnable opener = new Runnable() {
        @Override public void run() {
            Word w = active.current();
            if (w == null || w.playing == null || moving || a.overlay != null || a.appsOpen || a.ambientOn || !a.resumedNow) return;
            ((IconTile) w.tile).setOpen(true, true);
            place(active, true);
            spread(active, true);
            glow(true);
        }
    };

    private void armOpen() {
        a.h.removeCallbacks(opener);
        Word w = active.current();
        if (w == null || !is(APPS)) return;
        if (w.playing != null) { if (!opened(active)) a.h.postDelayed(opener, OPEN_AFTER_MS); return; }
        if (!opened(active)) return;
        ((IconTile) w.tile).setOpen(false, true); // l'épisode est fini
        place(active, true);
        spread(active, true);
    }

    /** L'image d'une appli vient d'arriver : sa lumière aussi. */
    void glow(IconTile t) { Word w = active.current(); if (w != null && w.tile == t) glow(true); }

    private void glow(boolean animate) {
        Row r = rows.get(APPS);
        Word w = r.current();
        boolean on = r == active && w != null && a.prefs.appGlow();
        if (on) {
            int c = ((IconTile) w.tile).glow();
            halo.setColorFilter(c, PorterDuff.Mode.SRC_IN);
            float mid = a.u(SIDE) + offset(r, r.index) - r.scroll + (width(w) + more(r)) / 2f, x = mid - a.u(HALO_W) / 2f;
            float alpha = c == IconArt.PALE ? 0.2f : 0.42f; // une carte blanche éclaire déjà beaucoup
            if (animate) halo.animate().translationX(x).alpha(alpha).setStartDelay(0).setDuration(MOVE_MS).setInterpolator(Motion.EASE).start();
            else { halo.animate().cancel(); halo.setTranslationX(x); halo.setAlpha(alpha); }
        } else if (animate) halo.animate().alpha(0f).setStartDelay(0).setDuration(MOVE_MS).start();
        else { halo.animate().cancel(); halo.setAlpha(0f); }
    }

    /** Ouverture d'une appli : son icône vient vers nous ; settle() la repose. */
    void launch() { Word w = active.current(); if (w != null && w.tile instanceof IconTile) ((IconTile) w.tile).launch(); }

    void settle() {
        Word w = active.current();
        if (w != null && w.tile instanceof IconTile) ((IconTile) w.tile).settle();
        glow(false);
        showContext();
    }

    // ------------------------------------------------------------------ textes

    private void showContext() {
        Word w = active.current();
        String s = said != null ? said : moving ? L.t("◀ ▶ pour déplacer · OK pour poser") : w == null || w.context.isEmpty() || w.playing != null ? greeting : w.context;
        if (!s.contentEquals(context.getText())) context.setText(s);
        if (w == null) return;
        w.tile.setContentDescription(w.context.isEmpty() ? w.tile.title : w.tile.title + ", " + w.context);
        if (!is(SCREEN) && !is(HOUSE)) return;
        if (!w.title.contentEquals(big.getText())) big.setText(w.title);
        String m = said != null ? said : w.context;
        if (!m.contentEquals(bigMore.getText())) bigMore.setText(m);
    }

    /** Un message bref, dit au-dessus des icônes : pas de bandeau par-dessus l'accueil. */
    void say(String s, long holdMs) {
        said = s;
        showContext();
        if (is(RESUME)) { fade(context, 1f, false); context.setTranslationY(a.u(LOWER_Y - TITLE_H - 72 - CONTEXT_Y)); }
        a.h.removeCallbacks(hush);
        a.h.postDelayed(hush, holdMs + Motion.FAST);
    }

    void setGreeting(String s) { greeting = s == null ? "" : s; showContext(); }

    private static String name(String id) {
        switch (id) {
            case RESUME: return L.t("Reprendre");
            case SCREEN: return L.t("À l'affiche");
            default: return L.t("Maison");
        }
    }

    /** Déplacement d'un favori : il est soulevé, le texte au-dessus dit comment le poser. */
    void setMoving(boolean on) { moving = on; showContext(); armOpen(); }

    /** Icône de la rangée des applis pour cette clé, ou null. */
    Tile appTile(String key) {
        for (Word w : rows.get(APPS).words) if (w.key.equals(key)) return w.tile;
        return null;
    }

    /** Éléments de l'accueil, dans l'ordre où ils s'en vont quand le mode veille arrive. */
    List<View> parts() {
        List<View> out = new ArrayList<>();
        out.add(rows.get(LUMEN).box);
        if (!lower(active)) out.add(context); else if (!is(RESUME)) out.add(about);
        out.add(deck);
        return out;
    }
}
