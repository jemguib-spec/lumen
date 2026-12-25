// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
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
 * L'accueil « La ligne » : des mots en grand posés sur une ligne de lumière. Une seule rangée est à
 * l'écran (Lumen, Applis, Reprendre, À l'affiche, Maison) ; ◀ ▶ fait glisser les mots sous le point
 * d'ancrage, ▲ ▼ change de rangée. Le morceau allumé de la ligne a la largeur du mot choisi, ou dit
 * une quantité : avancement d'un épisode, intensité d'une lumière.
 *
 * Tout ce qui bouge est une translation ou une échelle de vues déjà dessinées (rien n'est redessiné
 * pendant le mouvement), et les flèches sont traitées ici, sans recherche de voisin : la réponse est
 * immédiate, même sur une petite TV.
 */
final class LineHome {
    static final String LUMEN = "lumen", APPS = "apps", RESUME = "resume", SCREEN = "screen", HOUSE = "house";
    private static final String[] ORDER = {LUMEN, APPS, RESUME, SCREEN, HOUSE};

    /** Cotes de la maquette (écran de 1080 de haut), comptées depuis le haut. */
    static final int SIDE = 112, LINE_Y = 872;
    private static final int WORDS_TOP = 690, WORDS_H = 170, CONTEXT_Y = 646, NEXT_Y = 922, WORD_PX = 116, GAP = 72;
    private static final int MOVE_MS = 160;
    private static final float DIMMED = 0.5f;

    /** Un mot de la ligne. */
    static class Word {
        final String key, title;
        /** Ligne au-dessus des mots (« » : le bandeau d'accueil la remplace). */
        String context = "";
        /** Quantité dite par la ligne, de 0 à 1 ; -1 : la ligne souligne le mot. */
        float level = -1;
        Object tag;
        Tile tile;

        Word(String key, String title) { this.key = key; this.title = title; }

        void open() { }
        /** Appui long ; false : rien de particulier. */
        boolean menu() { return false; }
        /** Le mot vient d'être choisi : le fond peut le suivre. */
        void dwell(MainActivity a) { a.immersive.leave(); }
    }

    private static final class Row {
        final String id;
        final LinearLayout strip;
        final List<Word> words = new ArrayList<>();
        int index;

        Row(String id, LinearLayout strip) { this.id = id; this.strip = strip; }

        boolean shown(int i) { return words.get(i).tile.getVisibility() == View.VISIBLE; }

        /** Mot affiché suivant dans ce sens, ou -1. */
        int next(int from, int step) {
            for (int i = from + step; i >= 0 && i < words.size(); i += step) if (shown(i)) return i;
            return -1;
        }

        boolean empty() { return next(-1, 1) < 0; }

        Word current() { return index >= 0 && index < words.size() ? words.get(index) : null; }
    }

    private final MainActivity a;
    final FrameLayout view;
    private final FrameLayout words;
    private final TextView context, nextName, nextItems;
    private final LinearLayout next, rest;
    private final View lit;
    private final ImageView halo;
    private final java.util.Map<String, Row> rows = new java.util.HashMap<>();
    private Row active;
    private String greeting = "";
    private boolean moving;
    /** Message passager (showNotice) : il prend la place du contexte, puis la lui rend. */
    private String said;
    private final Runnable hush = new Runnable() { @Override public void run() { said = null; showContext(); } };

    LineHome(MainActivity a) {
        this.a = a;
        view = new FrameLayout(a);
        view.setClipChildren(false);

        // halo : la lumière que la ligne renvoie sur le paysage, au-dessus d'elle seulement
        halo = new ImageView(a);
        halo.setScaleType(ImageView.ScaleType.FIT_XY);
        halo.setImageBitmap(haloBitmap());
        halo.setAlpha(0f);
        view.addView(halo, at(0, LINE_Y - 400, a.u(1500), a.u(400)));

        context = a.text(32, "sans-serif", 0xD9FFFFFF);
        context.setShadowLayer(a.u(10), 0, 0, Palette.SHADOW);
        context.setSingleLine(true);
        context.setEllipsize(TextUtils.TruncateAt.END);
        view.addView(context, at(SIDE, CONTEXT_Y, a.u(1600), ViewGroup.LayoutParams.WRAP_CONTENT));

        words = new Strips(a);
        view.addView(words, at(0, WORDS_TOP, ViewGroup.LayoutParams.MATCH_PARENT, a.u(WORDS_H)));

        View hair = new View(a);
        hair.setBackgroundColor(a.highContrast ? 0x99FFFFFF : 0x42FFFFFF);
        view.addView(hair, at(0, LINE_Y, ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, a.u(2))));
        lit = new View(a);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(a.u(Radius.PILL));
        g.setColor(0xFFFFFFFF);
        lit.setBackground(g);
        lit.setPivotX(0);
        lit.setScaleX(0f);
        view.addView(lit, at(SIDE, LINE_Y - 2, full(), a.u(6)));

        next = new LinearLayout(a);
        next.setOrientation(LinearLayout.HORIZONTAL);
        nextName = a.text(32, "sans-serif-medium", Palette.TEXT);
        nextItems = a.text(32, "sans-serif", Palette.TEXT_2);
        for (TextView t : new TextView[]{nextName, nextItems}) {
            t.setSingleLine(true);
            t.setShadowLayer(a.u(8), 0, 0, Palette.SHADOW);
        }
        nextItems.setEllipsize(TextUtils.TruncateAt.END);
        next.addView(nextName);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        il.leftMargin = a.u(40);
        next.addView(nextItems, il);
        next.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS); // un aperçu : on y va avec ▼
        view.addView(next, at(SIDE, NEXT_Y, a.u(1600), ViewGroup.LayoutParams.WRAP_CONTENT));

        // la rangée Lumen, au repos : quelques mots en haut à gauche disent ce qu'il y a au-dessus
        rest = new LinearLayout(a);
        rest.setOrientation(LinearLayout.HORIZONTAL);
        rest.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        view.addView(rest, at(SIDE, 76, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        for (String id : ORDER) {
            LinearLayout s = new LinearLayout(a);
            s.setOrientation(LinearLayout.HORIZONTAL);
            s.setGravity(Gravity.CENTER_VERTICAL);
            s.setClipChildren(false);
            s.setVisibility(View.INVISIBLE);
            words.addView(s, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
            rows.put(id, new Row(id, s));
        }
        active = rows.get(APPS);
        active.strip.setVisibility(View.VISIBLE);
        tint();
    }

    /** Les rangées de mots : plus larges que l'écran, elles glissent dessous et s'effacent sur ses bords. */
    private static final class Strips extends FrameLayout {
        Strips(MainActivity a) {
            super(a);
            setWillNotDraw(false); // les bords en fondu se dessinent dans draw()
            setHorizontalFadingEdgeEnabled(true);
            setFadingEdgeLength(a.u(SIDE));
        }
        @Override protected float getLeftFadingEdgeStrength() { return 1f; }
        @Override protected float getRightFadingEdgeStrength() { return 1f; }
        @Override protected void measureChildWithMargins(View c, int ws, int wu, int hs, int hu) {
            c.measure(MeasureSpec.UNSPECIFIED, getChildMeasureSpec(hs, 0, c.getLayoutParams().height));
        }
    }

    private FrameLayout.LayoutParams at(int x, int y, int w, int h) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(w, h, Gravity.TOP | Gravity.START);
        p.leftMargin = a.u(x);
        p.topMargin = a.u(y);
        return p;
    }

    private int full() { return a.u(1920 - 2 * SIDE); }

    private static Bitmap haloBitmap() {
        int w = 256, h = 96;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(1f, h / (w / 2f), 0, 0);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(w / 2f, w / 2f, w / 2f, new int[]{0x8CFFFFFF, 0x3DFFFFFF, 0x12FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.28f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, w / 2f, p);
        return b;
    }

    /** Le halo prend la lumière du paysage (dorée si le fond n'a pas de couleur franche). */
    void tint() {
        float[] hsv = new float[3];
        android.graphics.Color.colorToHSV(Palette.SELECTED, hsv);
        int c = hsv[1] < 0.03f ? 0xFFFFD9A0 : Palette.hsv(hsv[0], 0.35f, 1f);
        halo.setColorFilter(c, PorterDuff.Mode.SRC_IN);
    }

    // ------------------------------------------------------------------ contenu

    /** Mot sur la ligne : la vignette sans vignette, seulement le nom. */
    private Tile tile(final Word w) {
        final Tile t = Tile.line(a, w.title, WORD_PX * a.unit * Math.min(a.textScale, 1.15f), a.u(1500));
        t.tag = w.tag;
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
        w.tile = t;
        return t;
    }

    /** Le mot de cette vue, tel qu'il est maintenant (setRow a pu le remplacer sans toucher à la vue). */
    private Word wordOf(Tile t) {
        for (Word w : active.words) if (w.tile == t) return w;
        return null;
    }

    private void put(Row r, Word w, Tile t) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = a.u(GAP);
        r.strip.addView(t, lp);
        r.words.add(w);
    }

    /** Les mots de la rangée Lumen (les anciens boutons ronds), chacun affiché ou masqué par updateButtons. */
    Tile addLumen(Word w) {
        Tile t = tile(w);
        put(rows.get(LUMEN), w, t);
        return t;
    }

    /**
     * Remplit une rangée. Mêmes mots qu'avant : les vues restent, seul ce qu'elles disent change. Sinon la sélection reste sur focusKey, sur le mot d'avant, ou à la même place.
     */
    void setRow(String id, List<Word> list, String focusKey) {
        Row r = rows.get(id);
        if (sameKeys(r, list) && focusKey == null) {
            for (int i = 0; i < list.size(); i++) {
                Word w = list.get(i);
                w.tile = r.words.get(i).tile;
                w.tile.tag = w.tag;
                r.words.set(i, w);
            }
            if (r != active) { preview(); return; }
            showContext();
            light(true);
            if (!a.appsOpen && !a.ambientOn && !a.idle && a.overlay == null) r.current().dwell(a); // un programme en cours a pu arriver
            return;
        }
        Word before = r.current();
        String want = focusKey != null ? focusKey : before == null ? null : before.key;
        boolean had = r == active && a.getCurrentFocus() != null && MainActivity.isInside(a.getCurrentFocus(), r.strip);
        int keep = r.index;
        r.strip.removeAllViews();
        r.words.clear();
        for (Word w : list) put(r, w, tile(w));
        r.index = Math.max(0, Math.min(keep, list.size() - 1));
        for (int i = 0; i < list.size(); i++) if (list.get(i).key.equals(want)) r.index = i;
        if (r != active) { place(r, false); preview(); return; }
        if (r.empty()) { goRow(rows.get(APPS), 1); return; }
        select(r, r.index, false, had || a.getCurrentFocus() == null);
    }

    private static boolean sameKeys(Row r, List<Word> list) {
        if (r.words.size() != list.size()) return false;
        for (int i = 0; i < list.size(); i++)
            if (!r.words.get(i).key.equals(list.get(i).key) || !r.words.get(i).title.equals(list.get(i).title)) return false;
        return !list.isEmpty();
    }

    /** Un mot de la rangée Lumen a changé (nom, présence) : positions et rappel du haut suivent. */
    void lumenChanged() {
        Row r = rows.get(LUMEN);
        if (!r.words.isEmpty() && (r.current() == null || !r.shown(r.index))) {
            int n = r.next(r.index, 1);
            if (n < 0) n = r.next(r.index, -1);
            r.index = Math.max(0, n);
        }
        buildRest();
        if (r != active) { place(r, false); return; }
        if (r.empty()) goRow(rows.get(APPS), 1);
        else select(r, r.index, false, a.overlay == null && !a.appsOpen);
    }

    private void buildRest() {
        rest.removeAllViews();
        Row r = rows.get(LUMEN);
        for (Word w : r.words) {
            boolean notifs = HomeButtons.NOTIFS.equals(w.key);
            if (w.tile.getVisibility() != View.VISIBLE || !(notifs || HomeButtons.SEARCH.equals(w.key)
                    || HomeButtons.AMBIANCES.equals(w.key) || HomeButtons.SETTINGS.equals(w.key))) continue;
            TextView t = a.text(26, "sans-serif-medium", notifs ? Palette.TEXT : 0xCCFFFFFF);
            t.setText(w.tile.title);
            t.setShadowLayer(a.u(8), 0, 0, Palette.SHADOW);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = a.u(40);
            rest.addView(t, lp);
        }
    }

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
                Row r = neighbour(-1);
                if (r != null) goRow(r, -1);
                else if (a.notify.shadeUseful()) a.notify.openShade();
                return true;
            }
            case KeyEvent.KEYCODE_DPAD_DOWN: {
                if (repeat) return true;
                Row r = neighbour(1);
                if (r != null) goRow(r, 1); else a.openApps();
                return true;
            }
            default: return false;
        }
    }

    boolean is(String id) { return active.id.equals(id); }

    private Row neighbour(int step) {
        int i = 0;
        while (!ORDER[i].equals(active.id)) i++;
        for (i += step; i >= 0 && i < ORDER.length; i += step) if (!rows.get(ORDER[i]).empty()) return rows.get(ORDER[i]);
        return null;
    }

    /** Retour aux applis, sur celle de l'heure (touche Accueil, démarrage). */
    void home(String usualKey) {
        Row r = rows.get(APPS);
        for (int i = 0; i < r.words.size(); i++) if (r.words.get(i).key.equals(usualKey)) { r.index = i; break; }
        if (usualKey == null) r.index = 0;
        if (r != active) goRow(r, 1); else refocus();
    }

    /** La sélection revient sur le mot en cours (un panneau vient de se fermer). */
    void refocus() { if (!active.empty()) select(active, active.index, false, true); }

    private void goRow(final Row to, int dir) {
        final Row from = active;
        active = to;
        if (from != to) {
            from.strip.animate().cancel();
            from.strip.animate().alpha(0f).translationY(-dir * a.u(44)).setDuration(MOVE_MS).setInterpolator(Motion.EASE).withEndAction(new Runnable() {
                @Override public void run() { if (active != from) from.strip.setVisibility(View.INVISIBLE); }
            }).start();
            to.strip.animate().cancel();
            to.strip.setVisibility(View.VISIBLE);
            to.strip.setAlpha(0f);
            to.strip.setTranslationY(dir * a.u(44));
            to.strip.animate().alpha(1f).translationY(0).setDuration(MOVE_MS).setInterpolator(Motion.EASE).start();
            rest.animate().alpha(LUMEN.equals(to.id) ? 0f : 1f).setDuration(Motion.FAST).start();
        }
        if (to.words.isEmpty()) return;
        if (!to.shown(to.index)) to.index = Math.max(0, to.next(-1, 1));
        place(to, false);
        select(to, to.index, true, true);
    }

    private void select(Row r, int i, boolean animate, boolean focus) {
        if (animate) said = null; // on est passé à autre chose : le message s'efface
        r.index = i;
        Word w = r.current();
        if (w == null) return;
        for (int k = 0; k < r.words.size(); k++) r.words.get(k).tile.setLit(k == i ? 1f : DIMMED, animate);
        place(r, animate);
        light(animate);
        showContext();
        preview();
        if (focus && !w.tile.isFocused()) w.tile.requestFocus();
        a.parallax(r.words.size() < 2 ? 0f : i / (float) (r.words.size() - 1) - 0.5f);
        if (!a.appsOpen && !a.ambientOn) w.dwell(a);
    }

    /** Position du mot i dans sa rangée, d'après les largeurs mesurées (sans attendre une mise en page). */
    private int offset(Row r, int i) {
        int x = 0;
        for (int k = 0; k < i; k++) if (r.shown(k)) x += width(r.words.get(k)) + a.u(GAP);
        return x;
    }

    private static int width(Word w) {
        if (w.tile.getMeasuredWidth() == 0 || w.tile.isLayoutRequested())
            w.tile.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        return w.tile.getMeasuredWidth();
    }

    private void place(Row r, boolean animate) {
        if (r.words.isEmpty()) return;
        float x = a.u(SIDE) - offset(r, r.index);
        if (animate) r.strip.animate().translationX(x).setStartDelay(0).setDuration(MOVE_MS).setInterpolator(Motion.EASE).start();
        else {
            r.strip.animate().translationX(x).setDuration(0).start(); // arrête un glissement en cours
            r.strip.setTranslationX(x);
        }
    }

    /** Allume le morceau de ligne du mot choisi (sa largeur, ou la quantité qu'il porte). */
    private void light(boolean animate) {
        Word w = active.current();
        if (w == null) return;
        float len = w.level < 0 ? Math.min(width(w), full()) : Math.max(a.u(10), w.level * full());
        float end = w.level < 0 ? a.u(SIDE) + len / 2f : a.u(SIDE) + len;
        float s = len / full(), hx = end - a.u(1500) / 2f, ha = a.prefs.appGlow() ? 1f : 0f;
        if (animate) {
            lit.animate().scaleX(s).setDuration(MOVE_MS).setInterpolator(Motion.EASE).start();
            halo.animate().translationX(hx).alpha(ha).setDuration(MOVE_MS).setInterpolator(Motion.EASE).start();
        } else {
            lit.animate().cancel();
            halo.animate().cancel();
            lit.setScaleX(s);
            halo.setTranslationX(hx);
            halo.setAlpha(ha);
        }
    }

    /** Ouverture d'une appli : la ligne s'allume sur toute sa largeur ; settle() la rend à son mot. */
    void fill() { lit.animate().scaleX(1f).setDuration(Motion.FAST).setInterpolator(Motion.EASE).start(); }

    void settle() { tint(); light(true); }

    private void showContext() {
        Word w = active.current();
        String s = said != null ? said : moving ? L.t("◀ ▶ pour déplacer · OK pour poser") : w == null || w.context.isEmpty() ? greeting : w.context;
        if (!s.contentEquals(context.getText())) context.setText(s);
        if (w != null) w.tile.setContentDescription(w.context.isEmpty() ? w.tile.title : w.tile.title + ", " + w.context);
    }

    /** Un message bref, dit sur la ligne : pas de bandeau par-dessus l'accueil. */
    void say(String s, long holdMs) {
        said = s;
        showContext();
        context.setAlpha(0.3f);
        context.animate().alpha(1f).setDuration(Motion.FAST).start();
        a.h.removeCallbacks(hush);
        a.h.postDelayed(hush, holdMs + Motion.FAST);
    }

    void setGreeting(String s) { greeting = s == null ? "" : s; showContext(); }

    /** Le nom de la rangée du dessous et ses premiers mots. */
    private void preview() {
        Row r = neighbour(1);
        String name = r == null ? L.t("Toutes les applis") : name(r.id);
        StringBuilder b = new StringBuilder();
        if (r != null) {
            int n = 0;
            for (int i = r.next(-1, 1); i >= 0 && n < 6; i = r.next(i, 1), n++) b.append(n > 0 ? "     " : "").append(r.words.get(i).tile.title);
        }
        if (!name.contentEquals(nextName.getText())) nextName.setText(name);
        if (!b.toString().contentEquals(nextItems.getText())) nextItems.setText(b);
    }

    private static String name(String id) {
        switch (id) {
            case APPS: return L.t("Applis");
            case RESUME: return L.t("Reprendre");
            case SCREEN: return L.t("À l'affiche");
            case HOUSE: return L.t("Maison");
            default: return "Lumen";
        }
    }

    /** Déplacement d'un favori : le mot est soulevé, la ligne au-dessus dit comment le poser. */
    void setMoving(boolean on) { moving = on; showContext(); }

    /** Mot de la rangée des applis pour cette clé, ou null. */
    Tile appTile(String key) {
        for (Word w : rows.get(APPS).words) if (w.key.equals(key)) return w.tile;
        return null;
    }

    /** Éléments de l'accueil, dans l'ordre où ils s'en vont quand le mode veille arrive. */
    List<View> parts() {
        List<View> out = new ArrayList<>();
        if (!is(LUMEN)) out.add(rest);
        out.add(context);
        out.add(words);
        out.add(next);
        return out;
    }
}
