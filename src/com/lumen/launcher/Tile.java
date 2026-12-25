// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * Un mot qu'on choisit : le nom de l'appli (du film, de la pièce…) en grand, sans vignette ni cadre.
 * Estompé au repos, plein quand il est sélectionné. Sur l'accueil, l'éclairage vient de LineHome ;
 * dans les pages, le mot s'allume lui-même et un trait de lumière se pose dessous.
 */
final class Tile extends FrameLayout {
    /** Opacité d'un mot au repos dans une page. */
    static final float REST = 0.66f;

    Object tag;
    String title = "";
    private View face;          // le mot, ou le pictogramme
    private TextView label;
    private float rest = REST;
    /** Appelé quand le mot reçoit la sélection. */
    Runnable onFocus;
    private Lit lit;            // null sur l'accueil : la ligne y est commune à tous les mots

    static float dp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    private Tile(Context c, String title) {
        super(c);
        this.title = title;
        setContentDescription(title); // lecteur d'écran : le nom, pas « bouton sans nom »
        setFocusable(true);
        setClickable(true);
        setSoundEffectsEnabled(false);
        setClipChildren(false);
        setClipToPadding(false);
        Lit.noHighlight(this);
        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                Sounds s = f ? Sounds.peek() : null;
                if (s != null) s.tick();
                if (lit == null) return;
                setLit(f ? 1f : rest, true);
                lit.on(f);
                if (f && onFocus != null) onFocus.run();
            }
        });
    }

    private void word(float px, int maxWidth) {
        label = new TextView(getContext());
        label.setText(title);
        label.setTextColor(0xFFFFFFFF);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        label.setTypeface(Fonts.get("sans-serif-light", Typeface.NORMAL));
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setMaxWidth(maxWidth);
        label.setIncludeFontPadding(false);
        face = label;
    }

    /** Mot de l'accueil « La ligne ». L'éclairage vient de LineHome (setLit). */
    static Tile line(Context c, String title, float px, int maxWidth) {
        Tile t = new Tile(c, title);
        t.word(px, maxWidth);
        t.label.setLetterSpacing(-0.039f);
        t.addView(t.label, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        return t;
    }

    /** Mot d'une page (toutes les applis) : il s'allume seul, avec son trait dessous. */
    static Tile word(MainActivity a, String title, float px, int maxWidth) {
        Tile t = new Tile(a, title);
        t.word(px, maxWidth);
        t.label.setLetterSpacing(-0.02f);
        t.place(a, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL), LayoutParams.MATCH_PARENT);
        return t;
    }

    /** Pictogramme seul (micro de la recherche). */
    static Tile glyph(MainActivity a, int glyphType, String title, int size) {
        Tile t = new Tile(a, title);
        ImageView iv = new ImageView(a);
        iv.setImageDrawable(new Glyph(glyphType, 0xFFFFFFFF));
        t.face = iv;
        t.place(a, new LayoutParams(size, size, Gravity.CENTER), size);
        return t;
    }

    private void place(MainActivity a, LayoutParams at, int lineWidth) {
        addView(face, at);
        face.setAlpha(REST);
        lit = new Lit(a);
        addView(lit, new LayoutParams(lineWidth, Lit.thick(a), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
    }

    /** Change le nom d'un mot de la ligne. false s'il était déjà bon. */
    boolean rename(String newTitle) {
        if (newTitle.equals(title)) return false;
        title = newTitle;
        setContentDescription(newTitle);
        if (label != null) label.setText(newTitle);
        return true;
    }

    /** Plein (1) quand il est choisi, estompé ailleurs. Une opacité, rien n'est redessiné. */
    void setLit(float to, boolean animate) {
        if (animate) face.animate().alpha(to).setDuration(Motion.FOCUS).setInterpolator(Motion.EASE).start();
        else { face.animate().cancel(); face.setAlpha(to); }
    }

    /** Reste éclairé sans la sélection (rubrique ouverte). */
    void keep(boolean on) {
        rest = on ? 1f : REST;
        if (!isFocused()) setLit(rest, true);
    }

    /** Déplacement d'un favori : le mot se soulève au-dessus de la ligne. */
    void setMoving(boolean moving) {
        animate().translationY(moving ? -dp(getContext(), 10) : 0).setDuration(Motion.FAST).start();
    }
}
