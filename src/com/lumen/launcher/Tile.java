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
 * Estompé au repos, plein quand il est sélectionné. Sur l'accueil, l'éclairage vient de HomeRows ;
 * dans les pages, le mot s'allume lui-même et un trait de lumière se pose dessous.
 */
class Tile extends FrameLayout {
    /** Opacité d'un mot au repos dans une page. */
    static final float REST = 0.66f;

    Object tag;
    String title = "";
    private View face;          // le mot, ou le pictogramme
    private TextView label;
    private float rest = REST;
    /** Appelé quand le mot reçoit la sélection. */
    Runnable onFocus;
    private Lit lit;            // null pour les icônes : elles s'éclairent elles-mêmes (IconTile, RoundButton)

    static float dp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    Tile(Context c, String title) {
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
                if (lit == null) { focused(f); return; }
                setLit(f ? 1f : rest, true);
                lit.on(f);
                if (f && onFocus != null) onFocus.run();
            }
        });
    }

    /** Icônes : la sélection arrive ou s'en va. */
    void focused(boolean on) { }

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

    /** Mot d'une page (toutes les applis) : il s'allume seul, sur sa plaque. */
    static Tile word(MainActivity a, String title, float px, int maxWidth) {
        Tile t = new Tile(a, title);
        t.word(px, maxWidth);
        t.label.setLetterSpacing(-0.02f);
        t.addView(t.face, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL));
        t.face.setAlpha(REST);
        t.lit = new Lit(a, true);
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        lp.leftMargin = lp.rightMargin = -a.u(GlassUi.INSET); // le mot reste aligné sur les marges de l'écran
        t.addView(t.lit, 0, lp);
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

    /** Change le nom affiché. false s'il était déjà bon. */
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

    /** Déplacement d'un favori : il se soulève au-dessus des autres. */
    void setMoving(boolean moving) {
        animate().translationY(moving ? -dp(getContext(), 10) : 0).setDuration(Motion.FAST).start();
    }
}
