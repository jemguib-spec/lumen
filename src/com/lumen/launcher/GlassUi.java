// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;

/** Briques des panneaux en verre : carte, lignes de réglage et de menu, en-tête, séparation, titre de section. */
final class GlassUi {
    private final MainActivity a;

    GlassUi(MainActivity a) { this.a = a; }

    /** Menu : des lignes posées directement sur l'écran assombri, sans cadre. */
    LinearLayout menuCard(float top) { return panel(top); }

    /** Fenêtre de saisie : un champ, puis des lignes. */
    LinearLayout formCard(float top, boolean lastIsRow) {
        LinearLayout card = panel(top);
        if (!lastIsRow) card.setPadding(card.getPaddingLeft(), card.getPaddingTop(), card.getPaddingRight(), a.u(Radius.FORM_PAD));
        return card;
    }

    /** Panneau : une colonne sur l'écran assombri (voir MainActivity.openOverlay). Ni verre, ni bord, ni ombre. */
    LinearLayout panel(float top) {
        LinearLayout card = panel();
        card.setPadding(a.u(Radius.PAD), a.u(top), a.u(Radius.PAD), a.u(Radius.PAD));
        return card;
    }

    LinearLayout panel() {
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        return card;
    }

    /** Champ de saisie : le texte en grand sur un filet, qui s'allume quand on écrit. */
    void field(final android.widget.EditText in) {
        in.setTextColor(Palette.TEXT);
        in.setHintTextColor(Palette.TEXT_3);
        in.setTypeface(Fonts.get("sans-serif-light", android.graphics.Typeface.NORMAL));
        Lit.noHighlight(in);
        final android.graphics.Paint p = new android.graphics.Paint();
        in.setBackground(new android.graphics.drawable.Drawable() {
            @Override public void draw(android.graphics.Canvas c) {
                android.graphics.Rect b = getBounds();
                boolean on = in.isFocused();
                p.setColor(on ? Palette.SELECTED : Palette.LINE);
                c.drawRect(b.left + in.getPaddingLeft(), b.bottom - (on ? Lit.thick(a) : hair()), b.right - in.getPaddingRight(), b.bottom, p);
            }
            @Override public boolean isStateful() { return true; }
            @Override protected boolean onStateChange(int[] state) { invalidateSelf(); return true; }
            @Override public void setAlpha(int alpha) { }
            @Override public void setColorFilter(android.graphics.ColorFilter f) { }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        });
        in.setPadding(a.u(INSET), a.u(20), a.u(INSET), a.u(20));
    }

    /** Épaisseur d'un filet. */
    int hair() { return Math.max(1, a.u(1.5f)); }

    /** Marge des textes d'une ligne (et des titres au-dessus) dans un panneau. */
    static final float INSET = 32;

    /** Carte de verre flottante (rayon en pixels de conception, voir {@link Radius}). */
    LinearLayout glassCard(float radiusPx) {
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        final float radius = a.u(radiusPx);
        card.setBackground(new Glass.Surface(card, radius, a.highContrast ? Palette.SURFACE_SOLID : Palette.SURFACE));
        card.setElevation(a.u(40));
        // le contenu (listes qui défilent) reste dans les bords arrondis
        card.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        card.setClipToOutline(true);
        return card;
    }

    /**
     * Ligne de panneau dont la sélection se fond (textes, plaque claire) au lieu de basculer
     * d'un coup. Chaque élément de la ligne suit le même niveau : 0 au repos, 1 sélectionnée.
     */
    static final class Row extends LinearLayout {
        interface Tint { void at(float level); }

        private final ArrayList<Tint> tints = new ArrayList<>();
        private final android.graphics.Paint p = new android.graphics.Paint();
        private final int color;
        private final float hair, plate;
        private float level;
        private android.animation.ValueAnimator anim;
        /** Carte mate de l'accueil au lieu d'une ligne : son arrondi ; 0 pour une ligne. */
        private float radius;
        private android.graphics.Paint rim;
        private final android.graphics.RectF box = new android.graphics.RectF();

        Row(MainActivity a) { this(a, 0); }

        /** Carte du volet : même matière que les icônes de l'accueil, claire quand elle est choisie. */
        static Row card(MainActivity a) {
            Row r = new Row(a);
            r.radius = a.u(Radius.ICON);
            r.rim = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            r.rim.setStyle(android.graphics.Paint.Style.STROKE);
            r.rim.setStrokeWidth(Math.max(1.5f, a.u(2)));
            return r;
        }

        private void drawCard(android.graphics.Canvas c) {
            box.set(0, 0, getWidth(), getHeight());
            if (level < 1f) { p.setColor(Palette.CARD); c.drawRoundRect(box, radius, radius, p); }
            if (level > 0f) {
                p.setColor(Palette.SELECTED);
                p.setAlpha(Math.round(255 * level));
                c.drawRoundRect(box, radius, radius, p);
            }
            float t = rim.getStrokeWidth() / 2f, r = Radius.stroke(radius, rim.getStrokeWidth());
            box.inset(t, t);
            rim.setColor(Palette.CARD_RIM);
            c.drawRoundRect(box, r, r, rim);
        }

        /** color : celle de la plaque (0 : claire). */
        Row(MainActivity a, int color) {
            super(a);
            this.color = color;
            hair = a.ui.hair();
            plate = a.u(Radius.ROW);
            p.setAntiAlias(true);
            setWillNotDraw(false);
            Lit.noHighlight(this);
        }

        /** Posée sur un filet ; choisie, une plaque claire arrondie apparaît dessous, comme une carte de l'accueil. */
        @Override protected void onDraw(android.graphics.Canvas c) {
            if (radius > 0f) { drawCard(c); return; }
            float l = getPaddingLeft(), r = getWidth() - getPaddingRight(), b = getHeight();
            p.setColor(Palette.LINE);
            c.drawRect(l, b - hair, r, b, p);
            if (level <= 0f) return;
            box.set(0, 0, getWidth(), b);
            p.setColor(color != 0 ? color : 0xFFFFFFFF);
            p.setAlpha(Math.round((Palette.PLATE >>> 24) * level));
            c.drawRoundRect(box, plate, plate, p);
        }

        /** Ajoute un élément qui suit la sélection ; il prend tout de suite l'état courant. */
        void follow(Tint t) { tints.add(t); t.at(level); }

        void select(boolean on) {
            if (anim != null) anim.cancel();
            anim = android.animation.ValueAnimator.ofFloat(level, on ? 1f : 0f);
            anim.setDuration(Motion.FOCUS);
            anim.setInterpolator(Motion.EASE);
            anim.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(android.animation.ValueAnimator va) {
                    level = (Float) va.getAnimatedValue();
                    invalidate();
                    if (radius > 0f) { setScaleX(1f + 0.04f * level); setScaleY(1f + 0.04f * level); }
                    for (int i = 0; i < tints.size(); i++) tints.get(i).at(level);
                }
            });
            anim.start();
        }
    }

    Row listRow(String label, MainActivity.Value value, View.OnClickListener click) {
        return row(label, value, click, false);
    }

    /** danger : action qui retire quelque chose (texte et trait rouges). */
    private Row row(final String label, final MainActivity.Value value, final View.OnClickListener click, final boolean danger) {
        final int restText = danger ? Palette.DANGER : Palette.mix(Palette.TEXT_2, Palette.TEXT, 0.4f), selText = danger ? Palette.DANGER_SELECTED : 0xFFFFFFFF;
        final Row r = new Row(a, danger ? Palette.DANGER_SELECTED : 0);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setFocusable(true);
        r.setClickable(true);
        r.setSoundEffectsEnabled(false);
        r.setPadding(a.u(INSET), 0, a.u(INSET), 0);
        final TextView l = a.text(33, "sans-serif-light", Palette.TEXT);
        l.setText(label);
        l.setSingleLine(true);
        l.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView v = a.text(24, "sans-serif", Palette.TEXT_2);
        // lecteur d'écran : « Horloge, Oui » plutôt que deux textes séparés
        r.setContentDescription(label);
        if (value != null) {
            v.setText(value.get());
            r.setContentDescription(label + ", " + value.get());
            a.rowRefreshers.add(new Runnable() { @Override public void run() { String s = value.get(); v.setText(s); r.setContentDescription(label + ", " + s); } });
        }
        l.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vl.leftMargin = a.u(20);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(v, vl);
        // Le nom de la ligne passe avant sa valeur : la valeur prend la place que le nom laisse,
        // et au moins 40 % de la ligne ; c'est elle qui se raccourcit (« … ») si les deux sont longs.
        r.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View view, int left, int top, int right, int bottom, int ol, int ot, int or, int ob) {
                int inner = (right - left) - r.getPaddingLeft() - r.getPaddingRight();
                for (int i = 0; i < r.getChildCount(); i++) {
                    View c = r.getChildAt(i);
                    if (c == l || c == v || c.getVisibility() == View.GONE) continue;
                    ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) c.getLayoutParams();
                    inner -= c.getWidth() + m.leftMargin + m.rightMargin;
                }
                int room = inner - vl.leftMargin;
                int max = Math.max(room - (int) Math.ceil(l.getPaint().measureText(l.getText().toString())), (int) (room * 0.4f));
                if (max > 0 && v.getMaxWidth() != max) {
                    v.setMaxWidth(max);
                    v.post(new Runnable() { @Override public void run() { v.requestLayout(); } });
                }
            }
        });
        r.follow(new Row.Tint() {
            @Override public void at(float t) {
                l.setTextColor(Palette.mix(restText, selText, t));
                v.setTextColor(Palette.mix(Palette.TEXT_2, Palette.TEXT, t));
            }
        });
        r.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View view, boolean f) {
                if (f) Sounds.get(a).tick();
                r.select(f);
            }
        });
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                Sounds.get(a).tock();
                click.onClick(view);
                for (Runnable rr : new ArrayList<>(a.rowRefreshers)) rr.run();
            }
        });
        return r;
    }

    /** Scène Home Assistant (page Maison) : son nom ; la dernière lancée reste soulignée dans la couleur d'accent. */
    static final class Pill extends android.widget.TextView {
        private final MainActivity a;
        private boolean active;

        Pill(final MainActivity a, String name, boolean active, final View.OnClickListener click) {
            super(a);
            this.a = a;
            this.active = active;
            setText(name);
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 28 * a.unit * a.textScale);
            setTypeface(Fonts.get("sans-serif-light", android.graphics.Typeface.NORMAL));
            setIncludeFontPadding(false);
            setSingleLine(true);
            setEllipsize(TextUtils.TruncateAt.END);
            setMaxWidth(a.u(360));
            setFocusable(true);
            setClickable(true);
            setSoundEffectsEnabled(false);
            setPadding(0, a.u(14), a.u(22), a.u(16));
            setOnFocusChangeListener(new OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean f) { if (f) Sounds.get(a).tick(); paint(); }
            });
            setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { Sounds.get(a).tock(); click.onClick(v); }
            });
            paint();
        }

        void setActive(boolean on) { if (on != active) { active = on; paint(); } }

        private void paint() {
            LineBg.style(a, this, active, isFocused());
            ((LineBg) getBackground()).color(active ? Palette.ACCENT : 0);
        }
    }

    interface Bool { boolean get(); }
    interface IntValue { int get(); }
    interface IntSetter { void set(int i); }

    /**
     * Ligne de réglage à deux états : à droite, un point glisse sur son propre trait et s'allume
     * (lisible de loin, sans lire « Oui / Non »). OK bascule ; l'appelant change le réglage dans click.
     */
    LinearLayout toggleRow(final String label, final Bool get, final View.OnClickListener click) {
        final Row r = listRow(label, null, click);
        final Toggle t = new Toggle(a);
        t.setOn(get.get(), false);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(a.u(84), a.u(40));
        tl.leftMargin = a.u(20);
        r.addView(t, tl);
        r.setContentDescription(label + ", " + (get.get() ? "activé" : "désactivé"));
        a.rowRefreshers.add(new Runnable() {
            @Override public void run() { t.setOn(get.get(), true); r.setContentDescription(label + ", " + (get.get() ? "activé" : "désactivé")); }
        });
        return r;
    }

    /**
     * Ligne de réglage à plusieurs valeurs : toutes écrites sur la ligne quand elles tiennent, celle
     * choisie en plein ; sinon « ‹  valeur  › ». ◀ et ▶ changent la valeur sans quitter la ligne, OK
     * passe à la suivante.
     */
    LinearLayout choiceRow(final String label, final String[] names, final IntValue get, final IntSetter set) {
        final Row r = listRow(label, null, new View.OnClickListener() {
            @Override public void onClick(View view) { set.set((get.get() + 1) % names.length); }
        });
        final Options o = new Options(a, names, ((TextView) r.getChildAt(0)));
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ol.leftMargin = a.u(24);
        r.addView(o, ol);
        final Runnable refresh = new Runnable() {
            @Override public void run() {
                int i = Math.max(0, Math.min(names.length - 1, get.get()));
                o.choose(i);
                r.setContentDescription(label + ", " + names[i]);
            }
        };
        refresh.run();
        a.rowRefreshers.add(refresh);
        r.follow(new Row.Tint() { @Override public void at(float t) { o.setFocusLevel(t); } });
        r.setTag("choice"); // MainActivity : ◀ ne revient pas en arrière sur cette ligne
        r.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View view, int code, android.view.KeyEvent e) {
                if (e.getAction() != android.view.KeyEvent.ACTION_DOWN) return false;
                int n = names.length;
                if (code == android.view.KeyEvent.KEYCODE_DPAD_LEFT) set.set((get.get() + n - 1) % n);
                else if (code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) set.set((get.get() + 1) % n);
                else return false;
                Sounds.get(a).tick();
                for (Runnable rr : new ArrayList<>(a.rowRefreshers)) rr.run();
                return true;
            }
        });
        return r;
    }

    /** Les valeurs d'un choix, écrites côte à côte ; une seule entre chevrons si la place manque. */
    private static final class Options extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Typeface rest = Fonts.get("sans-serif", android.graphics.Typeface.NORMAL), bold = Fonts.get("sans-serif-medium", android.graphics.Typeface.NORMAL);
        private final String[] names;
        private final TextView label;
        private final float gap;
        private float focus, widest;
        private int chosen;
        private boolean inline;

        Options(MainActivity a, String[] names, TextView label) {
            super(a);
            this.names = names;
            this.label = label;
            gap = a.u(34);
            p.setTextSize(26 * a.unit * a.textScale);
        }

        void choose(int i) { if (i != chosen) { chosen = i; invalidate(); } }
        void setFocusLevel(float f) { focus = f; invalidate(); }

        @Override protected void onMeasure(int ws, int hs) {
            float all = -gap;
            widest = 0;
            p.setTypeface(bold); // la plus large des deux graisses : rien ne bouge quand le choix change
            for (String n : names) { float w = p.measureText(n); widest = Math.max(widest, w); all += w + gap; }
            float room = MeasureSpec.getMode(ws) == MeasureSpec.UNSPECIFIED ? Float.MAX_VALUE
                    : MeasureSpec.getSize(ws) - label.getPaint().measureText(label.getText().toString()) - gap;
            inline = names.length <= 5 && all <= room;
            float w = inline ? all : Math.min(widest + 2 * gap, Math.max(room, MeasureSpec.getSize(ws) * 0.4f));
            setMeasuredDimension((int) Math.ceil(w), (int) Math.ceil(p.getFontSpacing()));
        }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float y = -p.ascent() + (getHeight() - p.descent() + p.ascent()) / 2f;
            if (inline) {
                float x = 0;
                for (int i = 0; i < names.length; i++) {
                    p.setTypeface(bold);
                    float w = p.measureText(names[i]);
                    p.setTypeface(i == chosen ? bold : rest);
                    p.setColor(i == chosen ? 0xFFFFFFFF : Palette.mix(0x59FFFFFF, 0x8CFFFFFF, focus));
                    c.drawText(names[i], x + (w - p.measureText(names[i])) / 2f, y, p);
                    x += w + gap;
                }
                return;
            }
            p.setTypeface(bold);
            p.setColor(Palette.mix(0x40FFFFFF, 0xE6FFFFFF, focus));
            float arrow = p.measureText("›");
            c.drawText("‹", 0, y, p);
            c.drawText("›", getWidth() - arrow, y, p);
            p.setColor(0xFFFFFFFF);
            String n = TextUtils.ellipsize(names[chosen], new android.text.TextPaint(p), getWidth() - 2 * gap, TextUtils.TruncateAt.END).toString();
            c.drawText(n, (getWidth() - p.measureText(n)) / 2f, y, p);
        }
    }

    /** Interrupteur : un point sur un trait. À gauche et creux, éteint ; à droite, plein et le trait allumé. */
    static final class Toggle extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private float pos;          // 0 = éteint, 1 = allumé
        private boolean on;
        private android.animation.ValueAnimator anim;

        Toggle(android.content.Context c) { super(c); }

        void setOn(boolean value, boolean animate) {
            if (on == value && (animate || pos == (value ? 1f : 0f))) return;
            on = value;
            if (anim != null) anim.cancel();
            if (!animate) { pos = on ? 1f : 0f; invalidate(); return; }
            anim = android.animation.ValueAnimator.ofFloat(pos, on ? 1f : 0f);
            anim.setDuration(Motion.FAST);
            anim.setInterpolator(Motion.EASE);
            anim.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(android.animation.ValueAnimator va) { pos = (Float) va.getAnimatedValue(); invalidate(); }
            });
            anim.start();
        }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth(), y = getHeight() / 2f, r = getHeight() * 0.24f, t = Math.max(2f, getHeight() * 0.075f);
            float x = r + pos * (w - 2 * r);
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(0x47FFFFFF);
            c.drawRect(x + r, y - t / 2, w, y + t / 2, p);
            p.setColor(Palette.ACCENT);
            c.drawRect(0, y - t / 2, Math.max(0, x - r), y + t / 2, p);
            p.setColor(Palette.mix(0x00FFFFFF, Palette.ACCENT, pos));
            c.drawCircle(x, y, r, p);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(t);
            p.setColor(Palette.mix(0xB3FFFFFF, Palette.ACCENT, pos));
            c.drawCircle(x, y, r - t / 2, p);
        }
    }

    /** Ligne d'action d'un menu. danger = action qui retire quelque chose (en rouge doux). */
    LinearLayout actionRow(String label, MainActivity.Value value, View.OnClickListener click, boolean danger) {
        return row(label, value, click, danger);
    }

    /** Titre d'un panneau, aligné sur ses lignes. */
    TextView heading(String s) {
        TextView t = a.text(56, "sans-serif-light", Palette.TEXT);
        t.setText(s);
        t.setLetterSpacing(-0.03f);
        t.setPadding(a.u(INSET), 0, a.u(INSET), 0);
        return t;
    }

    /** En-tête des petits menus : le nom en grand, une précision dessous. */
    LinearLayout menuHeader(String title, String sub) {
        LinearLayout h = new LinearLayout(a);
        h.setOrientation(LinearLayout.VERTICAL);
        h.setPadding(a.u(INSET), 0, a.u(INSET), a.u(30));
        TextView t = heading(title);
        t.setPadding(0, 0, 0, 0);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        h.addView(t);
        if (sub != null && !sub.isEmpty()) {
            TextView st = a.text(24, "sans-serif", Palette.TEXT_2);
            st.setText(sub);
            st.setLineSpacing(0, 1.2f);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sl.topMargin = a.u(12);
            h.addView(st, sl);
        }
        return h;
    }

    /** Respiration entre groupes d'actions d'un menu. */
    View menuDivider() {
        View d = new View(a);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.u(34));
        d.setLayoutParams(lp);
        return d;
    }

    TextView section(String s) {
        TextView t = a.text(24, "sans-serif", Palette.TEXT_2);
        t.setText(s);
        t.setPadding(a.u(INSET), a.u(46), 0, a.u(6));
        return t;
    }

    LinearLayout.LayoutParams rowLp() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.u(94 * a.textScale));
    }
}
