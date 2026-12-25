// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * « À l'affiche », en plein écran : en haut une seule ligne d'onglets (Ciné-Match, Pour toi,
 * Populaire, Top 10, Nouveautés, Ma liste) et un seul bouton Filtres ; au milieu le titre
 * sélectionné en grand sur son image, avec Regarder, Bande-annonce, Ma liste et Plus… ; en bas une
 * rangée d'affiches. Les filtres (où, type, envie) et la fiche d'un titre glissent depuis la droite.
 */
final class RecoPanel {
    private RecoPanel() { }

    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private static final ExecutorService img = Executors.newFixedThreadPool(2);

    // ouverture réglée d'avance : depuis une phrase de la recherche
    private static String presetFilter, presetType, presetMood, presetMode, pendingLike;
    private static Tmdb.Title pendingTitle;

    /** « une comédie sur Netflix » : À l'affiche réglé ainsi (sans changer les choix enregistrés). */
    static void openWith(MainActivity a, String filter, String type, String mood, String like) {
        presetFilter = filter; presetType = type; presetMood = mood; presetMode = Tmdb.POPULAR; pendingLike = like == null || like.isEmpty() ? null : like;
        open(a);
    }

    /** Un titre précis : À l'affiche s'ouvre directement sur sa fiche. */
    static void openTitle(MainActivity a, Tmdb.Title t) {
        pendingTitle = t;
        open(a);
    }

    // ------------------------------------------------------------------ écran

    private static String type = "", mode = Tmdb.POPULAR, mood = "", filterId = "";
    /** Onglets, image et affiches : leur sélection est bloquée quand un volet est ouvert. */
    private static FrameLayout mainLayer;
    /** Volet de droite : fiche d'un titre, titres similaires, saga. */
    private static LinearLayout sheet, sheetList;
    /** Voile derrière un volet ouvert : l'écran recule, le volet se lit seul. */
    private static View sheetDim;
    private static View sheetReturn, lastPoster, selectedTab;
    private static boolean sheetShown;
    private static LinearLayout posters;
    private static TextView sub, filterText;
    /** Volet des filtres ouvert : le refermer (Retour, ◀). */
    private static Runnable filtersClose;
    private static String[] lastFilter;
    private static List<Tmdb.Title> currentList;
    private static final String KEY_REFUSED = "Clé TMDB refusée : elle est peut-être incomplète ou désactivée.";
    private static final int PINK = 0xFFFF6F91;
    /**
     * Cotes verticales (écran de 1080) : la rangée d'affiches occupe le bas (marge 40, affiches 270 +
     * 44 au-dessus pour l'agrandissement + 16 dessous, titre de rangée ≈ 22), soit son haut à ≈ 688 ;
     * le bloc du titre se termine 44 plus haut.
     */
    /** Opacité des affiches qui ne sont pas sélectionnées. */
    private static final float POSTER_REST = 0.7f;
    private static final int ROW_BOTTOM = 40, BUTTONS_BOTTOM = 436;

    static void open(final MainActivity a) {
        // profil enfant : seulement l'envie « Enfants » (films tous publics, séries jeunesse)
        final boolean kid = a.prefs.isKidProfile();
        a.recoOpen = true;
        detailsBack = null;
        filtersClose = null;
        lastPoster = null;
        selectedTab = null;
        sheetShown = false;
        FrameLayout o = a.openOverlay(new Runnable() {
            @Override public void run() { a.recoOpen = false; a.lineRows.screen(); detailsBack = null; filtersClose = null; mainLayer = null; sheet = null; sheetList = null; sheetDim = null; posters = null; lastPoster = null; }
        });
        final String key = a.prefs.tmdbKey();
        if (key.isEmpty()) { setup(a, o); return; }
        a.updateButtons(); // le bouton Ciné-Match de l'accueil apparaît dès que la clé est là

        final FrameLayout screen = new FrameLayout(a);
        screen.setBackgroundColor(0xFF06080B);
        o.addView(screen, MainActivity.match());
        final FrameLayout main = mainLayer = new FrameLayout(a);
        main.setClipChildren(false);
        screen.addView(main, MainActivity.match());
        hero = new Hero(a, main, key);

        // filtres : mes applis, partout, puis chaque service présent sur la TV
        final List<String[]> mine = TmdbPolicy.installed(visiblePackages(a));
        final List<String[]> filters = new ArrayList<>();
        if (!mine.isEmpty()) filters.add(new String[]{"mine", L.t("Mes applis")});
        filters.add(new String[]{"", L.t("Partout")});
        for (String[] p : mine) filters.add(new String[]{p[0], p[2]});
        String f0 = presetFilter != null ? presetFilter : a.prefs.recoFilter();
        boolean known = false;
        for (String[] f : filters) if (f[0].equals(f0)) known = true;
        filterId = known ? f0 : filters.get(0)[0];
        mood = kid ? "enfants" : presetMood != null ? presetMood : a.prefs.recoMood();
        type = presetType != null ? presetType : a.prefs.recoType();
        mode = presetMode != null ? presetMode : a.prefs.recoMode();
        if (Tmdb.TOP.equals(mode) || (kid && Tmdb.FOR_YOU.equals(mode))) mode = Tmdb.POPULAR; // « Pour toi » ne filtre pas l'âge
        presetFilter = presetType = presetMood = presetMode = null;

        // ---- en haut : le titre, les onglets, le bouton des filtres
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClipChildren(false);
        TextView title = a.text(46, "sans-serif-light", Palette.TEXT);
        title.setLetterSpacing(-0.03f);
        title.setText(L.t("À l'affiche"));
        title.setSingleLine(true);
        title.setShadowLayer(a.u(10), 0, 0, Palette.SHADOW);
        LinearLayout.LayoutParams ttl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ttl.rightMargin = a.u(32);
        head.addView(title, ttl);
        final LinearLayout tabs = new LinearLayout(a);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabs.setClipChildren(false);
        head.addView(tabs);
        head.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
        // Tout · Films · Séries : directement dans la barre, un appui suffit (plus besoin d'ouvrir les filtres)
        final LinearLayout seg = new LinearLayout(a);
        seg.setGravity(Gravity.CENTER_VERTICAL);
        seg.setClipChildren(false);
        final List<TextView> segViews = new ArrayList<>();
        for (final String[] ty : new String[][]{{"", L.t("Tout")}, {"movie", L.t("Films")}, {"tv", L.t("Séries")}}) {
            final TextView sv = a.text(24, "sans-serif", Palette.TEXT_2);
            sv.setText(ty[1]);
            sv.setSingleLine(true);
            sv.setFocusable(true);
            sv.setClickable(true);
            sv.setSoundEffectsEnabled(false);
            sv.setPadding(a.u(14), a.u(9), a.u(14), a.u(12));
            sv.setTag(ty[0]);
            seg.addView(sv);
            segViews.add(sv);
            sv.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean has) { if (has) Sounds.get(a).tick(); LineBg.style(a, sv, ty[0].equals(type), has); }
            });
            sv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Sounds.get(a).tock();
                    if (ty[0].equals(type)) return;
                    type = ty[0];
                    a.prefs.setRecoType(type);
                    for (TextView x : segViews) LineBg.style(a, x, x.getTag().equals(type), x.isFocused());
                    load(a, key, mine, false);
                }
            });
            LineBg.style(a, sv, ty[0].equals(type), false);
        }
        LinearLayout.LayoutParams sgl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sgl.rightMargin = a.u(14);
        head.addView(seg, sgl);
        final TextView filterBtn = filterText = a.text(24, "sans-serif", Palette.TEXT_2);
        filterBtn.setFocusable(true);
        filterBtn.setClickable(true);
        filterBtn.setSoundEffectsEnabled(false);
        filterBtn.setPadding(a.u(14), a.u(9), 0, a.u(12));
        filterBtn.setSingleLine(true);
        filterBtn.setEllipsize(TextUtils.TruncateAt.END);
        filterBtn.setMaxWidth(a.u(230)); // assez court pour ne jamais toucher les onglets (il s'abrège)
        LineBg.style(a, filterBtn, false, false);
        filterBtn.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) { if (has) Sounds.get(a).tick(); LineBg.style(a, filterBtn, false, has); }
        });
        head.addView(filterBtn);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        hl.leftMargin = hl.rightMargin = a.u(112);
        hl.topMargin = a.u(56); // même hauteur de titre que l'écran Ciné-Match (centre ≈ 82)
        main.addView(head, hl);
        summary(filters);

        // ---- en bas : la rangée d'affiches
        LinearLayout bottom = new LinearLayout(a);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setClipChildren(false);
        sub = a.text(24, "sans-serif", Palette.TEXT_2);
        sub.setShadowLayer(a.u(8), 0, 0, Palette.SHADOW);
        sub.setPadding(a.u(112), 0, a.u(112), 0);
        bottom.addView(sub);
        HorizontalScrollView ps = new HorizontalScrollView(a);
        ps.setHorizontalScrollBarEnabled(false);
        ps.setOverScrollMode(View.OVER_SCROLL_NEVER);
        ps.setClipChildren(false);
        ps.setClipToPadding(false);
        posters = new LinearLayout(a);
        posters.setGravity(Gravity.CENTER_VERTICAL);
        posters.setClipChildren(false);
        posters.setClipToPadding(false); // sinon l'affiche sélectionnée, agrandie vers le haut, est coupée au bord de la marge
        // en haut : la place de l'affiche sélectionnée, agrandie de 8 % vers le haut (+ un vrai espace sous le titre de la rangée)
        posters.setPadding(a.u(112), a.u(44), a.u(112), a.u(16));
        ps.addView(posters);
        bottom.addView(ps, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        bl.bottomMargin = a.u(ROW_BOTTOM);
        main.addView(bottom, bl);

        // ---- volet de droite (fiche, similaires, saga) : caché tant qu'on n'ouvre pas une fiche
        sheet = a.panel();
        sheet.setPadding(0, a.u(56), 0, a.u(28));
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalFadingEdgeEnabled(true);
        sv.setFadingEdgeLength(a.u(60));
        sheetList = new LinearLayout(a);
        sheetList.setOrientation(LinearLayout.VERTICAL);
        sv.addView(sheetList);
        sheet.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(a.u(760 + 2 * GlassUi.INSET), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        sl.rightMargin = a.u(112 - GlassUi.INSET);
        sheet.setVisibility(View.GONE);
        sheetDim = dim(a);
        screen.addView(sheetDim, MainActivity.match());
        screen.addView(sheet, sl);

        // ---- onglets : Ciné-Match (mis en avant, en rose) puis les listes
        final String[][] modeList = {{"swipe", L.t("Ciné-Match ♥")}, {Tmdb.FOR_YOU, L.t("Pour toi")}, {Tmdb.POPULAR, L.t("Populaire")},
                {Tmdb.TOP10, L.t("Top 10")}, {Tmdb.NEW, L.t("Nouveautés")}, {Tmdb.MY_LIST, L.t("Ma liste")}};
        final List<TextView> tabViews = new ArrayList<>();
        final View.OnKeyListener down = new View.OnKeyListener() {
            @Override public boolean onKey(View v, int code, KeyEvent e) {
                if (code != KeyEvent.KEYCODE_DPAD_DOWN) return false;
                if (e.getAction() == KeyEvent.ACTION_DOWN) { if (!hero.focusButtons()) focusPosters(); }
                return true;
            }
        };
        filterBtn.setOnKeyListener(down);
        for (TextView x : segViews) x.setOnKeyListener(down);
        for (final String[] md : modeList) {
            if (kid && Tmdb.FOR_YOU.equals(md[0])) continue;
            final TextView tv = a.text(24, "sans-serif", Palette.TEXT_2);
            tv.setText(md[1]);
            tv.setSingleLine(true);
            tv.setFocusable(true);
            tv.setClickable(true);
            tv.setSoundEffectsEnabled(false);
            tv.setPadding(a.u(14), a.u(9), a.u(14), a.u(12));
            tv.setTag(md[0]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = a.u(6);
            tabs.addView(tv, lp);
            tabViews.add(tv);
            tv.setOnKeyListener(down);
            tv.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean has) {
                    if (has) Sounds.get(a).tick();
                    styleTab(a, tv, md[0].equals(mode), has);
                }
            });
            tv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Sounds.get(a).tock();
                    if ("swipe".equals(md[0])) { SwipePanel.open(a); return; } // un écran à part, pas une liste
                    mode = md[0];
                    a.prefs.setRecoMode(mode);
                    selectedTab = tv;
                    for (TextView x : tabViews) styleTab(a, x, x.getTag().equals(mode), x.isFocused());
                    load(a, key, mine, false);
                }
            });
            if (md[0].equals(mode)) selectedTab = tv;
            styleTab(a, tv, md[0].equals(mode), false);
        }
        if (selectedTab == null && !tabViews.isEmpty()) selectedTab = tabViews.get(Math.min(1, tabViews.size() - 1));

        filterBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Sounds.get(a).tock(); openFilters(a, screen, filterBtn, filters, mine, key, kid); }
        });
        if (selectedTab != null) selectedTab.requestFocus(); // en attendant les affiches (puis la première affiche)
        load(a, key, mine, true);
    }

    /** Sans clé TMDB : comment activer À l'affiche (clé partagée, la sienne, ou depuis le téléphone). */
    private static void setup(final MainActivity a, FrameLayout o) {
        final LinearLayout card = a.panel();
        card.setPadding(a.u(24), a.u(48), a.u(24), a.u(28));
        TextView title = a.heading(L.t("À l'affiche"));
        card.addView(title);
        TextView s = a.text(24, "sans-serif", Palette.TEXT_2);
        s.setPadding(a.u(GlassUi.INSET), a.u(12), 0, a.u(20));
        s.setText(L.t("Films et séries du moment"));
        card.addView(s);
        TextView how = a.text(24, "sans-serif", 0xB3FFFFFF);
        how.setText(L.t("Les films et séries les plus regardés en ce moment, sur toutes les plateformes ou seulement sur tes applis. ")
                + L.t("Les listes viennent de TMDB (themoviedb.org) : Lumen ne lui envoie jamais ce que tu regardes.\n\n")
                + L.t("Le plus simple : utiliser la clé partagée du projet Lumen. Ou ta propre clé gratuite (themoviedb.org › Compte › Paramètres › API), saisie ici ou collée depuis le téléphone."));
        how.setPadding(a.u(GlassUi.INSET), a.u(10), a.u(GlassUi.INSET), a.u(24));
        card.addView(how);
        LinearLayout shared = a.actionRow(L.t("Utiliser la clé partagée de Lumen"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { useSharedKey(a); }
        }, false);
        card.addView(shared, a.rowLp());
        card.addView(a.actionRow(L.t("Saisir ma propre clé sur la TV"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { a.closeOverlay(false); KeyPanel.open(a, KeyPanel.TMDB); }
        }, false), a.rowLp());
        card.addView(a.actionRow(L.t("La coller depuis le téléphone"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { a.closeOverlay(false); PhonePanel.openPhonePanel(a); }
        }, false), a.rowLp());
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(a.u(640), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        cl.rightMargin = cl.topMargin = cl.bottomMargin = a.u(48);
        o.addView(card, cl);
        shared.requestFocus();
    }

    /** Accord pour la clé partagée du projet ; si elle n'est pas encore sur la TV, on va la chercher maintenant. */
    private static void useSharedKey(final MainActivity a) {
        a.prefs.setTmdbSharedOk(true);
        if (!a.prefs.tmdbKey().isEmpty()) { a.closeOverlay(false); open(a); return; }
        a.showNotice(L.t("Recherche de la clé partagée…"));
        io.execute(new Runnable() {
            @Override public void run() {
                a.updater.refreshServices();
                a.h.post(new Runnable() {
                    @Override public void run() {
                        if (!a.prefs.tmdbKey().isEmpty()) { a.closeOverlay(false); open(a); }
                        else a.showNotice(L.t("Le projet ne fournit pas de clé pour l'instant · utilise ta propre clé"), 4000);
                    }
                });
            }
        });
    }

    private static View dim(MainActivity a) {
        View d = new View(a);
        // le volet n'a pas de cadre : la moitié droite de l'image s'assombrit sous lui, la gauche reste visible
        d.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0x9906080B, 0xF006080B, 0xFA06080B}));
        d.setVisibility(View.GONE);
        return d;
    }

    private static void fade(final View v, final boolean in) {
        if (v == null) return;
        v.animate().cancel();
        if (in) { v.setVisibility(View.VISIBLE); v.setAlpha(0f); v.animate().alpha(1f).setDuration(Motion.MEDIUM).start(); }
        else v.animate().alpha(0f).setDuration(Motion.MEDIUM).withEndAction(new Runnable() { @Override public void run() { v.setVisibility(View.GONE); } }).start();
    }

    /** « Mes applis · Films · Rire » : ce que montrent les affiches, sur le bouton des filtres. */
    private static void summary(List<String[]> filters) {
        if (filterText == null) return;
        // court (le type est déjà dans la barre) : « Filtres », ou ce qui s'écarte du choix habituel
        StringBuilder b = new StringBuilder(L.t("Filtres"));
        if (!filters.isEmpty() && !filters.get(0)[0].equals(filterId))
            for (String[] f : filters) if (f[0].equals(filterId)) b.append("  ·  ").append(f[1]);
        String[] m = RecoMoods.find(mood);
        if (m != null && !mood.isEmpty()) b.append("  ·  ").append(L.t(m[1]));
        filterText.setText(b.toString());
    }

    /** Onglet : un mot, éclairé s'il est choisi ; Ciné-Match garde son rose. */
    private static void styleTab(MainActivity a, TextView v, boolean selected, boolean focused) {
        LineBg.style(a, v, selected, focused);
        if (!"swipe".equals(v.getTag())) return;
        ((LineBg) v.getBackground()).color(PINK);
        v.setTextColor(focused ? 0xFFFFFFFF : 0xFFFFB3C6);
    }

    /** Premier élément visible de sa rangée (bouton du titre, affiche). */
    private static boolean isFirst(View v) {
        if (!(v.getParent() instanceof ViewGroup)) return false;
        ViewGroup g = (ViewGroup) v.getParent();
        for (int i = 0; i < g.getChildCount(); i++) if (g.getChildAt(i).getVisibility() == View.VISIBLE) return g.getChildAt(i) == v;
        return false;
    }

    /** ▼ vers la rangée : la dernière affiche choisie, sinon la première. */
    private static void focusPosters() {
        if (posters == null) return;
        if (lastPoster != null && lastPoster.isAttachedToWindow()) { lastPoster.requestFocus(); return; }
        for (int i = 0; i < posters.getChildCount(); i++) if (posters.getChildAt(i).isFocusable()) { posters.getChildAt(i).requestFocus(); return; }
    }

    static Set<String> visiblePackages(MainActivity a) {
        Set<String> out = new HashSet<>();
        for (AppRepo.App x : a.repo.all()) if (!x.isInput() && a.prefs.appAllowed(x.key)) out.add(x.pkg);
        return out;
    }

    // ------------------------------------------------------------------ volet des filtres

    /** Mots qui passent à la ligne quand ils ne tiennent plus. */
    static final class Flow extends ViewGroup {
        private final int gap, line;
        Flow(Context c, int gap, int line) { super(c); this.gap = gap; this.line = line; }

        @Override protected void onMeasure(int ws, int hs) {
            int max = MeasureSpec.getSize(ws), x = 0, y = 0, rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                v.measure(MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                if (x > 0 && x + v.getMeasuredWidth() > max) { x = 0; y += rowH + line; rowH = 0; }
                x += v.getMeasuredWidth() + gap;
                rowH = Math.max(rowH, v.getMeasuredHeight());
            }
            setMeasuredDimension(max, y + rowH);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int max = r - l, x = 0, y = 0, rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                int w = v.getMeasuredWidth(), h = v.getMeasuredHeight();
                if (x > 0 && x + w > max) { x = 0; y += rowH + line; rowH = 0; }
                v.layout(x, y, x + w, y + h);
                x += w + gap;
                rowH = Math.max(rowH, h);
            }
        }
    }

    /** Un groupe de mots (Où, Envie) dont un seul est choisi. */
    private interface Pick { String get(); void set(String code); }

    private static View group(final MainActivity a, String label, final String[][] items, final Pick pick, final Runnable changed) {
        LinearLayout g = new LinearLayout(a);
        g.setOrientation(LinearLayout.VERTICAL);
        TextView t = a.text(24, "sans-serif", Palette.TEXT_2);
        t.setText(label);
        t.setPadding(0, 0, 0, a.u(14));
        g.addView(t);
        Flow f = new Flow(a, a.u(36), a.u(8));
        final List<TextView> views = new ArrayList<>();
        for (final String[] it : items) {
            final TextView c = a.text(32, "sans-serif-light", Palette.TEXT);
            c.setText(it[1]);
            c.setSingleLine(true);
            c.setFocusable(true);
            c.setClickable(true);
            c.setSoundEffectsEnabled(false);
            c.setPadding(0, a.u(11), 0, a.u(14));
            c.setTag(it[0]);
            f.addView(c);
            views.add(c);
            c.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean has) { if (has) Sounds.get(a).tick(); LineBg.style(a, c, it[0].equals(pick.get()), has); }
            });
            c.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Sounds.get(a).tock();
                    pick.set(it[0]);
                    for (TextView x : views) LineBg.style(a, x, x.getTag().equals(pick.get()), x.isFocused());
                    changed.run();
                }
            });
            LineBg.style(a, c, it[0].equals(pick.get()), false);
        }
        g.addView(f, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return g;
    }

    /** Où, Type, Envie : un volet à droite ; les affiches se mettent à jour en le refermant. */
    private static void openFilters(final MainActivity a, final FrameLayout screen, final View from, final List<String[]> filters,
                                    final List<String[]> mine, final String key, boolean kid) {
        final LinearLayout card = a.panel();
        card.setPadding(0, a.u(64), 0, a.u(36));
        TextView title = a.heading(L.t("Filtres"));
        title.setPadding(0, 0, 0, a.u(36));
        card.addView(title);
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalFadingEdgeEnabled(true);
        sv.setFadingEdgeLength(a.u(40));
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        sv.addView(body);
        card.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final View fdim = dim(a);
        final boolean[] dirty = {false};
        final Runnable changed = new Runnable() { @Override public void run() { dirty[0] = true; summary(filters); } };
        String[][] where = new String[filters.size()][];
        for (int i = 0; i < where.length; i++) where[i] = filters.get(i);
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gl.bottomMargin = a.u(30);
        body.addView(group(a, L.t("Où"), where, new Pick() {
            @Override public String get() { return filterId; }
            @Override public void set(String c) { filterId = c; a.prefs.setRecoFilter(c); }
        }, changed), gl);
        if (!kid) {
            String[][] moods = new String[RecoMoods.ALL.length][];
            for (int i = 0; i < moods.length; i++) moods[i] = new String[]{RecoMoods.ALL[i][0], L.t(i == 0 ? "Toutes" : RecoMoods.NAMES[i])};
            body.addView(group(a, L.t("Envie"), moods, new Pick() {
                @Override public String get() { return mood; }
                @Override public void set(String c) { mood = c; a.prefs.setRecoMood(c); }
            }, changed), gl);
        }

        final Runnable close = new Runnable() {
            @Override public void run() {
                filtersClose = null;
                if (mainLayer != null) mainLayer.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                card.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS); // le volet qui s'efface ne reprend plus la sélection
                card.animate().translationX(a.u(40)).alpha(0f).setDuration(Motion.FAST).withEndAction(new Runnable() {
                    @Override public void run() { screen.removeView(card); screen.removeView(fdim); }
                }).start();
                fade(fdim, false);
                if (from.isAttachedToWindow()) from.requestFocus(); // tout de suite : le volet qui s'efface ne garde pas la sélection
                if (dirty[0]) load(a, key, mine, true);
            }
        };
        LinearLayout go = a.actionRow(L.t("Voir les titres"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { if (filtersClose != null) back(); }
        }, false);
        go.setPadding(0, 0, 0, 0);
        card.addView(go, a.rowLp());

        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(a.u(640), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        cl.rightMargin = a.u(112);
        screen.addView(fdim, MainActivity.match());
        fade(fdim, true);
        screen.addView(card, cl);
        card.setTranslationX(a.u(40));
        card.setAlpha(0f);
        card.animate().translationX(0).alpha(1f).setDuration(Motion.FAST).setInterpolator(Motion.EASE).start();
        filtersClose = close;
        // le mot choisi du premier groupe reçoit la sélection, puis le reste de l'écran est bloqué
        View first = null;
        Flow f0 = (Flow) ((LinearLayout) body.getChildAt(0)).getChildAt(1);
        for (int i = 0; i < f0.getChildCount(); i++) if (f0.getChildAt(i).getTag().equals(filterId)) first = f0.getChildAt(i);
        if (first == null && f0.getChildCount() > 0) first = f0.getChildAt(0);
        if (first != null) first.requestFocus();
        if (mainLayer != null) mainLayer.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
    }

    // ------------------------------------------------------------------ volet de la fiche

    /** La fiche (ou une liste de titres) s'ouvre dans le volet de droite ; le reste de l'écran attend. */
    private static void showSheet(MainActivity a) {
        if (sheet == null || sheetShown) return;
        sheetShown = true;
        sheetReturn = a.getCurrentFocus();
        fade(sheetDim, true);
        sheet.setVisibility(View.VISIBLE);
        sheet.setAlpha(0f);
        sheet.setTranslationX(a.u(40));
        sheet.animate().translationX(0).alpha(1f).setDuration(Motion.FAST).setInterpolator(Motion.EASE).start();
        // une fois la sélection passée dans le volet : onglets, image et affiches ne la reprennent plus
        a.h.post(new Runnable() {
            @Override public void run() { if (mainLayer != null && sheetShown) mainLayer.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS); }
        });
    }

    private static void hideSheet() {
        if (sheet == null) return;
        final LinearLayout s = sheet;
        sheetShown = false;
        fade(sheetDim, false);
        MainActivity a = (MainActivity) s.getContext();
        if (mainLayer != null) mainLayer.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        s.animate().translationX(a.u(40)).alpha(0f).setDuration(Motion.FAST).withEndAction(new Runnable() {
            @Override public void run() { if (!sheetShown) s.setVisibility(View.GONE); }
        }).start();
        if (sheetReturn != null && sheetReturn.isAttachedToWindow()) sheetReturn.requestFocus();
        else focusPosters();
    }

    // ------------------------------------------------------------------ affiches

    private static void load(final MainActivity a, final String key, final List<String[]> mine, final boolean focusFirst) {
        if (posters == null) return;
        final LinearLayout row = posters;
        String[] filter = null;
        for (String[] p : filtersOf(a, mine)) if (p[0].equals(filterId)) filter = p;
        if (filter == null) filter = new String[]{"", L.t("Partout")};
        final String[] fl = filter;
        lastFilter = fl;
        row.removeAllViews();
        lastPoster = null;
        final String ty = type, md = mode, mo = mood;
        String what = ty.isEmpty() ? "" : (ty.equals("movie") ? L.t("Films") : L.t("Séries")) + "  ·  ";
        String where = fl[0].isEmpty() ? L.t("partout") : fl[0].equals("mine") ? L.t("sur tes applis") : L.t("sur ") + fl[1];
        String envie = mo.isEmpty() || Tmdb.MY_LIST.equals(md) || Tmdb.FOR_YOU.equals(md) ? "" : L.t(RecoMoods.find(mo)[1]) + "  ·  ";
        sub.setText(envie + what + (Tmdb.MY_LIST.equals(md) ? L.t("Ma liste")
                : Tmdb.TOP10.equals(md) ? L.t("Le top 10 ") + where
                : Tmdb.FOR_YOU.equals(md) ? L.t("D'après tes goûts")
                : Tmdb.NEW.equals(md) ? L.t("Les nouveautés ") + where
                : fl[0].isEmpty() ? L.t("Les plus regardés cette semaine") : L.t("Les plus populaires ") + where));
        final TextView wait = a.text(24, "sans-serif", Palette.TEXT_2);
        wait.setText(L.t("Chargement…"));
        wait.setPadding(0, a.u(40), 0, a.u(40));
        row.addView(wait);
        io.execute(new Runnable() {
            @Override public void run() {
                List<Tmdb.Title> got = null;
                String err = null;
                try {
                    Set<String> away = new HashSet<>(a.prefs.recoSet("seen"));
                    away.addAll(a.prefs.recoSet("nope"));
                    if (Tmdb.MY_LIST.equals(md)) {
                        got = new ArrayList<>();
                        for (RecoLists.Item it : a.prefs.recoList()) {
                            if (!ty.isEmpty() && !ty.equals(it.type())) continue;
                            Tmdb.Title t = new Tmdb.Title();
                            t.id = it.tmdbId(); t.type = it.type(); t.name = it.name; t.poster = it.poster; t.year = it.year; t.overview = ""; t.backdrop = "";
                            got.add(t);
                        }
                        if (got.isEmpty()) err = L.t("Ta liste est vide : sur un titre, « + Ma liste ». Lumen te prévient quand il arrive sur tes applis.");
                    } else if (Tmdb.FOR_YOU.equals(md)) {
                        // les titres aimés d'abord, puis ceux ouverts ; jamais ce qui est déjà vu ou écarté
                        List<String> seeds = new ArrayList<>(a.prefs.recoSet("likes"));
                        java.util.Collections.reverse(seeds);
                        for (String h : a.prefs.recoHistory()) if (!seeds.contains(h)) seeds.add(h);
                        if (seeds.isEmpty()) err = L.t("Aime quelques films et séries (Ciné-Match, ou « J'aime » dans Plus…) : Lumen te proposera ensuite des titres à ton goût, calculés sur la TV.");
                        else {
                            got = Tmdb.forYou(key, seeds, ty, away);
                            // reclassés selon les goûts appris (et complétés par tes genres préférés, sur tes applis)
                            TasteModel m = a.prefs.taste();
                            if (m.votes >= 3) {
                                Set<String> ids = new HashSet<>();
                                for (Tmdb.Title t : got) ids.add(t.type + ":" + t.id);
                                List<String> g = m.topGenres(2);
                                if (!g.isEmpty() && !mine.isEmpty()) {
                                    for (String tt : ty.isEmpty() ? new String[]{"movie", "tv"} : new String[]{ty}) {
                                        try {
                                            for (Tmdb.Title t : Tmdb.discoverPage(key, tt, mine.get(0), android.text.TextUtils.join("|", g), 1, "vote_average.desc"))
                                                if (!away.contains(t.type + ":" + t.id) && ids.add(t.type + ":" + t.id)) got.add(t);
                                        } catch (Exception ignored) { }
                                    }
                                }
                                final java.util.Map<String, Double> sc = new java.util.HashMap<>();
                                String cx = now();
                                for (Tmdb.Title t : got) sc.put(t.type + ":" + t.id, m.score(TasteModel.withContext(Tmdb.traits(null, t, false, t.provider != null), cx)));
                                java.util.Collections.sort(got, new java.util.Comparator<Tmdb.Title>() {
                                    @Override public int compare(Tmdb.Title x, Tmdb.Title y) { return Double.compare(sc.get(y.type + ":" + y.id), sc.get(x.type + ":" + x.id)); }
                                });
                                if (got.size() > 24) got = new ArrayList<>(got.subList(0, 24));
                            }
                        }
                    } else if ((Tmdb.POPULAR.equals(md) || Tmdb.TOP10.equals(md)) && !mo.isEmpty()) {
                        // une envie choisie : la découverte, filtrée par genre et durée
                        if (fl[0].isEmpty()) got = Tmdb.discover(key, ty, Tmdb.POPULAR, null, mo);
                        else if (fl[0].equals("mine")) got = Tmdb.discoverMine(key, ty, Tmdb.POPULAR, mine, mo);
                        else for (String[] p : mine) if (p[0].equals(fl[0])) got = Tmdb.discover(key, ty, Tmdb.POPULAR, p, mo);
                    } else if (Tmdb.POPULAR.equals(md) || Tmdb.TOP10.equals(md)) {
                        if (fl[0].isEmpty()) got = Tmdb.trending(key, ty);
                        else if (fl[0].equals("mine")) got = Tmdb.mine(key, mine, ty);
                        else for (String[] p : mine) if (p[0].equals(fl[0])) got = Tmdb.onProvider(key, p, 10, ty);
                    } else {
                        if (fl[0].isEmpty()) got = Tmdb.discover(key, ty, md, null, mo);
                        else if (fl[0].equals("mine")) got = Tmdb.discoverMine(key, ty, md, mine, mo);
                        else for (String[] p : mine) if (p[0].equals(fl[0])) got = Tmdb.discover(key, ty, md, p, mo);
                    }
                    if (got != null && !Tmdb.MY_LIST.equals(md)) {
                        List<Tmdb.Title> kept = new ArrayList<>();
                        for (Tmdb.Title t : got) if (!away.contains(t.type + ":" + t.id)) kept.add(t);
                        got = Tmdb.TOP10.equals(md) && kept.size() > 10 ? new ArrayList<>(kept.subList(0, 10)) : kept;
                    }
                } catch (Net.HttpError e) {
                    err = e.code == 401 ? KEY_REFUSED : L.t("Service indisponible pour l'instant");
                } catch (Exception e) {
                    err = Messages.download(String.valueOf(e));
                    CrashLog.note(a, "TMDB : " + e);
                }
                final List<Tmdb.Title> titles = got;
                final String error = err;
                a.h.post(new Runnable() {
                    @Override public void run() {
                        if (!row.isAttachedToWindow() || lastFilter != fl || !ty.equals(type) || !md.equals(mode) || !mo.equals(mood)) return; // filtre changé entre-temps
                        row.removeAllViews();
                        if (titles == null || titles.isEmpty()) {
                            hero.clear();
                            wait.setText(error != null ? error : L.t("Rien à afficher avec ces filtres · essaie « Partout » ou un autre type"));
                            wait.setMaxWidth(a.u(1300));
                            row.addView(wait);
                            if (KEY_REFUSED.equals(error)) {
                                LinearLayout fix = a.actionRow(L.t("Changer la clé"), null, new View.OnClickListener() {
                                    @Override public void onClick(View v) { a.closeOverlay(false); KeyPanel.open(a, KeyPanel.TMDB); }
                                }, false);
                                LinearLayout.LayoutParams fxl = new LinearLayout.LayoutParams(a.u(420), a.u(88));
                                fxl.leftMargin = a.u(30);
                                row.addView(fix, fxl);
                                fix.requestFocus();
                            } else if (focusFirst && selectedTab != null) selectedTab.requestFocus();
                            return;
                        }
                        currentList = titles;
                        View first = null;
                        int n = 0;
                        boolean ranks = Tmdb.TOP10.equals(md);
                        for (Tmdb.Title t : titles) {
                            View p = poster(a, t, key, n + 1, ranks);
                            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.u(180), a.u(270));
                            lp.rightMargin = a.u(22);
                            row.addView(p, lp);
                            // arrivée en cascade
                            p.setAlpha(0f);
                            p.setTranslationY(a.u(24));
                            p.animate().alpha(POSTER_REST).translationY(0).setStartDelay(Math.min(n++, 8) * 25L).setDuration(Motion.MEDIUM)
                                    .setInterpolator(new DecelerateInterpolator(2f)).start();
                            if (first == null) first = p;
                        }
                        hero.show(titles.get(0));
                        if (focusFirst && first != null) first.requestFocus();
                        // ouverture réglée d'avance : la fiche d'un titre, ou « comme … »
                        if (pendingTitle != null) {
                            Tmdb.Title t = pendingTitle;
                            pendingTitle = null;
                            details(a, sheetList, t, key, first);
                        } else if (pendingLike != null) {
                            final String like = pendingLike;
                            pendingLike = null;
                            titles(a, sheetList, key, L.t("Dans le même esprit que ") + like, new Loader() {
                                @Override public List<Tmdb.Title> load() throws Exception {
                                    Tmdb.Title found = Tmdb.search(key, like);
                                    if (found == null) return new ArrayList<>();
                                    return Tmdb.similar(key, found);
                                }
                            });
                        }
                    }
                });
            }
        });
    }

    /** Moment de la journée pour les goûts (TasteModel.context). */
    static String now() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        return TasteModel.context(c.get(java.util.Calendar.DAY_OF_WEEK), c.get(java.util.Calendar.HOUR_OF_DAY));
    }

    private static List<String[]> filtersOf(MainActivity a, List<String[]> mine) {
        List<String[]> out = new ArrayList<>();
        if (!mine.isEmpty()) out.add(new String[]{"mine", L.t("Mes applis")});
        out.add(new String[]{"", L.t("Partout")});
        for (String[] p : mine) out.add(new String[]{p[0], p[2]});
        return out;
    }

    /** Une affiche de la rangée : le titre passe en grand au-dessus ; OK ouvre sa fiche dans le volet. */
    private static View poster(final MainActivity a, final Tmdb.Title t, final String key, int rank, boolean showRank) {
        final FrameLayout f = new FrameLayout(a);
        f.setFocusable(true);
        f.setClickable(true);
        f.setSoundEffectsEnabled(false);
        f.setClipChildren(false);
        final float r = a.u(Radius.ICON_SMALL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(r);
        bg.setColor(0xFF1C222B);
        f.setBackground(bg);
        // le nom, visible tant que l'affiche n'est pas arrivée (ou s'il n'y en a pas)
        TextView name = a.text(19, "sans-serif-medium", Palette.TEXT_2);
        name.setText(t.name);
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(4);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(a.u(14), a.u(14), a.u(14), a.u(14));
        f.addView(name, MainActivity.match());
        final ImageView pic = new ImageView(a);
        pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
        pic.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); }
        });
        pic.setClipToOutline(true);
        f.addView(pic, MainActivity.match());
        img.execute(new Runnable() {
            @Override public void run() {
                final Bitmap b = Tmdb.poster(t.poster, 185);
                if (b != null) a.h.post(new Runnable() { @Override public void run() { pic.setImageBitmap(b); } });
            }
        });
        if (showRank) {
            // classement en grands chiffres fins, à la manière d'un « top 10 »
            TextView num = a.text(76, "sans-serif-light", 0xFFFFFFFF);
            num.setText(String.valueOf(rank));
            num.setIncludeFontPadding(false);
            num.setShadowLayer(a.u(14), 0, 0, 0xCC000000);
            FrameLayout.LayoutParams nl = MainActivity.wrap(Gravity.BOTTOM | Gravity.START);
            nl.leftMargin = a.u(12);
            nl.bottomMargin = a.u(6);
            f.addView(num, nl);
        }
        f.setAlpha(POSTER_REST);
        Lit.noHighlight(f);
        final LineBg line = new LineBg(a, f);
        f.setForeground(line);
        f.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) {
                line.set(false, has);
                f.setPivotX(isFirst(f) ? 0 : f.getWidth() / 2f); // la première reste alignée sur la colonne de 112
                f.setPivotY(f.getHeight());
                f.animate().scaleX(has ? 1.08f : 1f).scaleY(has ? 1.08f : 1f).alpha(has ? 1f : POSTER_REST).setStartDelay(0).setDuration(Motion.FAST).start();
                if (has) {
                    Sounds.get(a).tick();
                    lastPoster = f;
                    if (hero != null) hero.show(t);
                }
            }
        });
        f.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int code, KeyEvent e) {
                if (code != KeyEvent.KEYCODE_DPAD_UP) return false;
                if (e.getAction() == KeyEvent.ACTION_DOWN && hero != null) hero.focusButtons();
                return true;
            }
        });
        f.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Sounds.get(a).tock(); details(a, sheetList, t, key, f); }
        });
        f.setContentDescription(t.name);
        return f;
    }

    /** Ligne d'un titre dans le volet (similaires, saga) : affichette, nom, infos. */
    private static View row(final MainActivity a, final Tmdb.Title t, final String key, int rank) {
        final GlassUi.Row r = new GlassUi.Row(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setFocusable(true);
        r.setClickable(true);
        r.setSoundEffectsEnabled(false);
        r.setPadding(a.u(GlassUi.INSET), a.u(Radius.POSTER_PAD), a.u(GlassUi.INSET), a.u(Radius.POSTER_PAD));
        final ImageView poster = new ImageView(a);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setBackgroundColor(Palette.LINE);
        poster.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), a.u(Radius.ICON_SMALL)); }
        });
        poster.setClipToOutline(true);
        r.addView(poster, new LinearLayout.LayoutParams(a.u(66), a.u(99)));
        img.execute(new Runnable() {
            @Override public void run() {
                final Bitmap b = Tmdb.poster(t.poster, 185);
                if (b != null) a.h.post(new Runnable() { @Override public void run() { poster.setImageBitmap(b); } });
            }
        });

        LinearLayout txt = new LinearLayout(a);
        txt.setOrientation(LinearLayout.VERTICAL);
        final TextView name = a.text(33, "sans-serif-light", Palette.TEXT);
        name.setText(t.name);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(name);
        final TextView m = a.text(22, "sans-serif", Palette.TEXT_2);
        m.setText(metaShort(t));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ml.topMargin = a.u(6);
        txt.addView(m, ml);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.leftMargin = a.u(24);
        r.addView(txt, tl);

        r.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                if (f) Sounds.get(a).tick();
                r.select(f);
                if (f && hero != null) hero.show(t);
            }
        });
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Sounds.get(a).tock(); details(a, (LinearLayout) r.getParent(), t, key, r); }
        });
        return r;
    }

    /** Ligne courte des listes : type, année, note. */
    static String metaShort(Tmdb.Title t) {
        StringBuilder b = new StringBuilder("movie".equals(t.type) ? L.t("Film") : L.t("Série"));
        if (!t.year.isEmpty()) b.append("  ·  ").append(t.year);
        if (t.rating > 0) b.append("  ·  ★ ").append(String.format(Locale.FRANCE, "%.1f", t.rating));
        return b.toString();
    }

    static String meta(Tmdb.Title t) {
        StringBuilder b = new StringBuilder("movie".equals(t.type) ? L.t("Film") : L.t("Série"));
        if (!t.year.isEmpty()) b.append("  ·  ").append(t.year);
        if (t.rating > 0) b.append("  ·  ★ ").append(String.format(Locale.FRANCE, "%.1f", t.rating));
        if (!t.genres.isEmpty()) b.append("  ·  ").append(t.genres);
        if (t.provider != null) b.append("  ·  ").append(t.provider[2]);
        return b.toString();
    }

    private static Hero hero;

    /**
     * Le titre sélectionné, en grand : son image en plein écran (fondu, très léger zoom), assombrie
     * vers la gauche et vers le bas ; dessus, le titre, une ligne d'infos, le résumé
     * et quatre boutons : Regarder, Bande-annonce, Ma liste, Plus… (la fiche complète).
     */
    private static final class Hero {
        final MainActivity a;
        final String key;
        final FrameLayout layer;
        final ImageView[] pics = new ImageView[2];
        int front = 0;
        final TextView title, meta, overview, watchLabel, listLabel;
        final LinearLayout text, buttons;
        final View watchBtn;
        Tmdb.Title shown;
        private final Runnable pending = new Runnable() { @Override public void run() { load(); } };
        private Tmdb.Title want;

        Hero(final MainActivity a, FrameLayout parent, String key) {
            this.a = a;
            this.key = key;
            layer = new FrameLayout(a);
            for (int i = 0; i < 2; i++) {
                pics[i] = new ImageView(a);
                pics[i].setScaleType(ImageView.ScaleType.CENTER_CROP);
                pics[i].setAlpha(0f);
                layer.addView(pics[i], MainActivity.match());
            }
            // voiles : vers la gauche (le texte), vers le bas (les affiches) et en haut (les onglets)
            View side = new View(a);
            side.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xF506080B, 0xC006080B, 0x3306080B, 0x0006080B}));
            layer.addView(side, MainActivity.match());
            View bottom = new View(a);
            bottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xFA06080B, 0xC006080B, 0x0006080B}));
            layer.addView(bottom, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.u(560), Gravity.BOTTOM));
            View top = new View(a);
            top.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xB306080B, 0x0006080B}));
            layer.addView(top, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.u(220), Gravity.TOP));

            text = new LinearLayout(a);
            text.setOrientation(LinearLayout.VERTICAL);
            text.setClipChildren(false);
            // titre, infos et résumé : une même colonne de 960, alignée à gauche sur le titre « À l'affiche »,
            // les affiches et le titre de la rangée (112 du bord)
            final int col = a.u(960);
            title = a.text(76, "sans-serif-thin", Palette.TEXT);
            title.setLetterSpacing(-0.04f);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setShadowLayer(a.u(12), 0, 0, Palette.SHADOW);
            title.setIncludeFontPadding(false);
            text.addView(title, new LinearLayout.LayoutParams(col, ViewGroup.LayoutParams.WRAP_CONTENT));
            meta = a.text(24, "sans-serif", 0xCCFFFFFF);
            meta.setShadowLayer(a.u(8), 0, 0, Palette.SHADOW);
            meta.setSingleLine(true); // une seule ligne : le résumé et les boutons ne descendent pas selon le titre
            meta.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(col, ViewGroup.LayoutParams.WRAP_CONTENT);
            ml.topMargin = a.u(18);
            text.addView(meta, ml);
            overview = a.text(25, "sans-serif-light", 0xD9FFFFFF);
            overview.setMaxLines(3);
            overview.setEllipsize(TextUtils.TruncateAt.END);
            overview.setLineSpacing(a.u(5), 1f);
            overview.setShadowLayer(a.u(8), 0, 0, Palette.SHADOW);
            LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(col, ViewGroup.LayoutParams.WRAP_CONTENT);
            ol.topMargin = a.u(16);
            text.addView(overview, ol);

            buttons = new LinearLayout(a);
            buttons.setClipChildren(false);
            buttons.setVisibility(View.GONE);
            watchLabel = a.text(34, "sans-serif-light", Palette.TEXT);
            watchBtn = button(watchLabel, L.t("Regarder"), new Runnable() {
                @Override public void run() { if (want != null) watch(a, want, Hero.this.key); }
            });
            button(a.text(34, "sans-serif-light", Palette.TEXT), L.t("Bande-annonce"), new Runnable() {
                @Override public void run() { if (want != null) trailer(want); }
            });
            listLabel = a.text(34, "sans-serif-light", Palette.TEXT);
            button(listLabel, "", new Runnable() {
                @Override public void run() { if (want != null) toggleList(want); }
            });
            final TextView moreLabel = a.text(34, "sans-serif-light", Palette.TEXT);
            button(moreLabel, L.t("Plus…"), new Runnable() {
                @Override public void run() {
                    if (want == null) return;
                    View f = a.getCurrentFocus();
                    details(a, sheetList, want, Hero.this.key, f != null ? f : moreLabel);
                }
            });
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bl.topMargin = a.u(28);
            text.addView(buttons, bl);

            // assez large pour « Regarder sur Prime Video », « Bande-annonce », « Dans ma liste » et « Plus… »
            // ancré en bas, juste au-dessus de la rangée d'affiches : les boutons restent à la même place
            // d'un titre à l'autre (un titre sur deux lignes ou un résumé court déplacent seulement le haut)
            FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(a.u(1100), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
            tl.leftMargin = a.u(112);
            tl.bottomMargin = a.u(BUTTONS_BOTTOM);
            layer.addView(text, tl);
            text.setAlpha(0f);
            parent.addView(layer, MainActivity.match());
        }

        /** Une action, en un mot, sous le résumé ; ▲ remonte aux onglets, ▼ redescend aux affiches. */
        private View button(final TextView label, String text, final Runnable click) {
            label.setText(text);
            label.setSingleLine(true);
            label.setFocusable(true);
            label.setClickable(true);
            label.setSoundEffectsEnabled(false);
            label.setPadding(0, a.u(10), 0, a.u(16));
            LineBg.style(a, label, false, false);
            label.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean has) {
                    if (has) { Sounds.get(a).tick(); if (want != shown) { a.h.removeCallbacks(pending); load(); } }
                    LineBg.style(a, label, false, has);
                }
            });
            label.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { Sounds.get(a).tock(); click.run(); }
            });
            label.setOnKeyListener(new View.OnKeyListener() {
                @Override public boolean onKey(View v, int code, KeyEvent e) {
                    if (code == KeyEvent.KEYCODE_DPAD_DOWN) { if (e.getAction() == KeyEvent.ACTION_DOWN) focusPosters(); return true; }
                    if (code == KeyEvent.KEYCODE_DPAD_UP) { if (e.getAction() == KeyEvent.ACTION_DOWN && selectedTab != null) selectedTab.requestFocus(); return true; }
                    return false;
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = a.u(44);
            buttons.addView(label, lp);
            return label;
        }

        /** ▲ depuis les affiches : le premier bouton (Regarder). false s'il n'y a pas de titre. */
        boolean focusButtons() {
            if (buttons.getVisibility() != View.VISIBLE) return false;
            watchBtn.requestFocus();
            return true;
        }

        /** Plus rien à montrer (liste vide, erreur). */
        void clear() {
            want = shown = null;
            a.h.removeCallbacks(pending);
            text.animate().alpha(0f).setDuration(Motion.FAST).start();
            buttons.setVisibility(View.GONE);
            for (ImageView p : pics) p.animate().alpha(0f).setDuration(Motion.SLOW).start();
        }

        /** Titre sélectionné : on attend un instant (défilement rapide) avant de changer l'image. */
        void show(Tmdb.Title t) {
            want = t;
            a.h.removeCallbacks(pending);
            a.h.postDelayed(pending, shown == null ? 0 : 260);
        }

        private void listText(Tmdb.Title t) {
            boolean in = RecoLists.contains(a.prefs.recoList(), t.type + ":" + t.id);
            listLabel.setText(in ? "✓  " + L.t("Dans ma liste") : L.t("Ma liste"));
        }

        private void toggleList(Tmdb.Title t) {
            String tid = t.type + ":" + t.id;
            boolean had = RecoLists.contains(a.prefs.recoList(), tid);
            a.prefs.setRecoList(RecoLists.toggle(a.prefs.recoList(), new RecoLists.Item(tid, t.name, t.poster, t.year, "")));
            a.showNotice(had ? L.t("Retiré de ta liste") : L.t("Dans ta liste : Lumen te prévient quand il arrive sur tes applis"), 3200);
            WatchList.checkSoon(a);
            listText(t);
        }

        private void trailer(final Tmdb.Title t) {
            a.showNotice(L.t("Recherche de la bande-annonce…"), 1500);
            io.execute(new Runnable() {
                @Override public void run() {
                    final String v = Tmdb.trailer(key, t);
                    a.h.post(new Runnable() {
                        @Override public void run() {
                            if (v == null) { a.showNotice(L.t("Pas de bande-annonce pour ce titre")); return; }
                            a.prefs.addRecoHistory(t.type + ":" + t.id);
                            playTrailer(a, v);
                        }
                    });
                }
            });
        }

        private void load() {
            final Tmdb.Title t = want;
            if (t == null || t == shown) return;
            shown = t;
            buttons.setVisibility(View.VISIBLE);
            watchLabel.setText(t.provider != null ? L.t("Regarder sur ") + t.provider[2] : L.t("Regarder"));
            listText(t);
            // texte : léger fondu croisé
            text.animate().alpha(0f).setStartDelay(0).setDuration(140).withEndAction(new Runnable() {
                @Override public void run() {
                    if (shown != t) return;
                    title.setText(t.name);
                    // le titre prend toute la place qu'il peut : très grand s'il est court
                    int len = t.name.length();
                    title.setTextSize(TypedValue.COMPLEX_UNIT_PX, (len <= 13 ? 168 : len <= 22 ? 116 : 76) * a.unit * a.textScale);
                    meta.setText(meta(t));
                    overview.setText(t.overview);
                    overview.setVisibility(t.overview == null || t.overview.isEmpty() ? View.GONE : View.VISIBLE);
                    text.setTranslationY(a.u(10));
                    text.animate().alpha(1f).translationY(0).setDuration(Motion.MEDIUM).setInterpolator(new DecelerateInterpolator(2f)).start();
                }
            }).start();
            RecoPanel.img.execute(new Runnable() {
                @Override public void run() {
                    final Bitmap b = Tmdb.poster(t.backdrop == null || t.backdrop.isEmpty() ? t.poster : t.backdrop, t.backdrop == null || t.backdrop.isEmpty() ? 500 : 1280);
                    // « Sur … » pour les titres dont l'appli n'est pas encore connue ; « Regarder sur » si elle est sur la TV
                    if (t.provider == null) {
                        try {
                            final List<String[]> ps = Tmdb.providersOf(key, t);
                            final Set<String> have = visiblePackages(a);
                            if (!ps.isEmpty()) a.h.post(new Runnable() {
                                @Override public void run() {
                                    if (shown != t) return;
                                    meta.setText(meta(t) + "  ·  " + L.t("sur ") + names(ps));
                                    for (String[] p : ps) if (have.contains(p[0])) { watchLabel.setText(L.t("Regarder sur ") + p[2]); break; }
                                }
                            });
                        } catch (Exception ignored) { }
                    }
                    a.h.post(new Runnable() {
                        @Override public void run() {
                            if (shown != t || b == null || !layer.isAttachedToWindow()) return;
                            final ImageView in = pics[1 - front], out = pics[front];
                            front = 1 - front;
                            in.setImageBitmap(b);
                            in.setScaleX(1.06f);
                            in.setScaleY(1.06f);
                            // fondu croisé entre les deux images (voiles et texte restent toujours devant)
                            in.setAlpha(0f);
                            in.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(Motion.SLOW).setInterpolator(new DecelerateInterpolator(1.6f))
                                    .withEndAction(new Runnable() {
                                        @Override public void run() {
                                            // lent mouvement de caméra tant que le titre reste sélectionné
                                            if (shown == t) in.animate().scaleX(1.07f).scaleY(1.07f).translationX(-a.u(24))
                                                    .setDuration(22_000).setInterpolator(new android.view.animation.LinearInterpolator()).start();
                                        }
                                    }).start();
                            in.setTranslationX(0);
                            out.animate().alpha(0f).setDuration(Motion.SLOW).start();
                        }
                    });
                }
            });
        }
    }

    // ------------------------------------------------------------------ fiche d'un titre

    private static Runnable detailsBack;

    /** Retour (◀ ou Retour) : referme les filtres, ou remonte d'un niveau dans le volet. false s'il n'y a rien d'ouvert. */
    static boolean back() {
        if (filtersClose != null) { Runnable r = filtersClose; filtersClose = null; r.run(); return true; }
        if (detailsBack == null) return false;
        Runnable r = detailsBack;
        detailsBack = null;
        r.run();
        if (sheetList != null && sheetList.getChildCount() == 0) hideSheet(); // dernier niveau : le volet se referme
        return true;
    }

    /**
     * La fiche d'un titre, dans le volet de droite : regarder sur chaque appli qui le propose,
     * bande-annonce, Ma liste, J'aime, Pas pour moi, Déjà vu, saga, titres similaires.
     */
    private static void details(final MainActivity a, final LinearLayout list, final Tmdb.Title t, final String key, final View fromRow) {
        if (list == null) return;
        showSheet(a);
        final List<View> saved = new ArrayList<>();
        for (int i = 0; i < list.getChildCount(); i++) saved.add(list.getChildAt(i));
        list.removeAllViews();
        final Runnable previous = detailsBack; // ex. retour vers « Titres similaires »
        detailsBack = new Runnable() {
            @Override public void run() {
                list.removeAllViews();
                for (View v : saved) list.addView(v);
                fromRow.requestFocus();
                detailsBack = previous;
            }
        };
        TextView name = a.heading(t.name);
        list.addView(name);
        TextView meta = a.text(23, "sans-serif", Palette.TEXT_2);
        meta.setText(meta(t));
        meta.setPadding(a.u(GlassUi.INSET), a.u(12), a.u(GlassUi.INSET), a.u(20));
        list.addView(meta);

        // durée, âge conseillé, saisons, distribution : remplis dès que TMDB répond
        final TextView facts = a.text(23, "sans-serif", Palette.TEXT_2);
        facts.setPadding(a.u(GlassUi.INSET), 0, a.u(20), a.u(18));
        facts.setLineSpacing(a.u(6), 1f);
        facts.setVisibility(View.GONE);
        list.addView(facts);
        final LinearLayout actions = new LinearLayout(a);
        actions.setOrientation(LinearLayout.VERTICAL);
        list.addView(actions);
        final TextView wait = a.text(22, "sans-serif", Palette.TEXT_3);
        wait.setText(L.t("Recherche des applis qui le proposent…"));
        wait.setPadding(a.u(GlassUi.INSET), 0, 0, a.u(12));
        actions.addView(wait);

        // Ma liste et goûts : gardés sur la TV
        final String tid = t.type + ":" + t.id;
        list.addView(a.actionRow(L.t("Ma liste"), new MainActivity.Value() {
            @Override public String get() { return RecoLists.contains(a.prefs.recoList(), tid) ? L.t("Ajouté ✓") : L.t("Ajouter"); }
        }, new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean had = RecoLists.contains(a.prefs.recoList(), tid);
                a.prefs.setRecoList(RecoLists.toggle(a.prefs.recoList(), new RecoLists.Item(tid, t.name, t.poster, t.year, "")));
                a.showNotice(had ? L.t("Retiré de ta liste") : L.t("Dans ta liste : Lumen te prévient quand il arrive sur tes applis"), 3200);
                WatchList.checkSoon(a);
            }
        }, false), a.rowLp());
        list.addView(a.actionRow(L.t("J'aime"), new MainActivity.Value() {
            @Override public String get() { return a.prefs.recoSet("likes").contains(tid) ? "✓" : ""; }
        }, new View.OnClickListener() {
            @Override public void onClick(View v) { if (toggleSet(a, "likes", tid, "nope")) learn(a, key, t, true); }
        }, false), a.rowLp());
        list.addView(a.actionRow(L.t("Pas pour moi"), new MainActivity.Value() {
            @Override public String get() { return a.prefs.recoSet("nope").contains(tid) ? "✓" : ""; }
        }, new View.OnClickListener() {
            @Override public void onClick(View v) { if (toggleSet(a, "nope", tid, "likes")) learn(a, key, t, false); }
        }, false), a.rowLp());
        list.addView(a.actionRow(L.t("Déjà vu"), new MainActivity.Value() {
            @Override public String get() { return a.prefs.recoSet("seen").contains(tid) ? "✓" : ""; }
        }, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleSet(a, "seen", tid, null); }
        }, false), a.rowLp());
        final LinearLayout sagaBox = new LinearLayout(a);
        sagaBox.setOrientation(LinearLayout.VERTICAL);
        list.addView(sagaBox);
        // toujours présents : titres similaires, recherche de la TV, retour
        list.addView(a.actionRow(L.t("Titres similaires"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { similar(a, list, t, key); }
        }, false), a.rowLp());
        if (!a.prefs.isKidProfile()) list.addView(a.actionRow(L.t("Chercher sur la TV"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { a.prefs.addRecoHistory(t.type + ":" + t.id); globalSearch(a, t.name); }
        }, false), a.rowLp());
        final LinearLayout backRow = a.actionRow(L.t("Retour"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { back(); }
        }, false);
        list.addView(backRow, a.rowLp());
        backRow.requestFocus();

        io.execute(new Runnable() {
            @Override public void run() {
                List<String[]> ps = new ArrayList<>();
                if (t.provider != null) ps.add(t.provider);
                try { for (String[] p : Tmdb.providersOf(key, t)) { boolean dup = false; for (String[] q : ps) if (q[0].equals(p[0])) dup = true; if (!dup) ps.add(p); } }
                catch (Exception ignored) { }
                final String trailer = Tmdb.trailer(key, t);
                Tmdb.Details dd = null;
                try { dd = Tmdb.details(key, t); } catch (Exception ignored) { }
                final Tmdb.Details det = dd;
                final Set<String> have = visiblePackages(a);
                final List<String[]> provs = ps;
                a.h.post(new Runnable() {
                    @Override public void run() {
                        if (!actions.isAttachedToWindow()) return;
                        if (det != null) {
                            String f = facts(det, t);
                            if (!f.isEmpty()) { facts.setText(f); facts.setVisibility(View.VISIBLE); }
                            if (!det.collectionId.isEmpty()) {
                                final String cid = det.collectionId, cname = det.collectionName;
                                sagaBox.addView(a.actionRow(L.t("La saga"), new MainActivity.Value() {
                                    @Override public String get() { return cname + "   ›"; }
                                }, new View.OnClickListener() {
                                    @Override public void onClick(View v) {
                                        titles(a, list, key, cname, new Loader() { @Override public List<Tmdb.Title> load() throws Exception { return Tmdb.collection(key, cid); } });
                                    }
                                }, false), a.rowLp());
                            }
                        }
                        actions.removeAllViews();
                        View first = null;
                        for (final String[] p : provs) {
                            if (!have.contains(p[0])) continue;
                            LinearLayout r = a.actionRow(L.t("Regarder sur ") + p[2], null, new View.OnClickListener() {
                                @Override public void onClick(View v) { a.prefs.addRecoHistory(t.type + ":" + t.id); openIn(a, p, t); }
                            }, false);
                            actions.addView(r, a.rowLp());
                            if (first == null) first = r;
                        }
                        if (first == null) {
                            TextView none = a.text(22, "sans-serif", Palette.TEXT_3);
                            boolean elsewhere = !provs.isEmpty();
                            none.setText(elsewhere ? L.t("Pas sur tes applis : disponible sur ") + names(provs) : L.t("Pas disponible en abonnement en France pour l'instant"));
                            none.setPadding(a.u(GlassUi.INSET), 0, a.u(20), a.u(14));
                            actions.addView(none);
                        }
                        if (trailer != null) {
                            LinearLayout tr = a.actionRow(L.t("Bande-annonce"), null, new View.OnClickListener() {
                                @Override public void onClick(View v) { a.prefs.addRecoHistory(t.type + ":" + t.id); playTrailer(a, trailer); }
                            }, false);
                            actions.addView(tr, a.rowLp());
                            if (first == null) first = tr;
                        }
                        if (first != null && backRow.isFocused()) first.requestFocus();
                    }
                });
            }
        });
    }

    private static String names(List<String[]> ps) {
        StringBuilder b = new StringBuilder();
        for (String[] p : ps) b.append(b.length() > 0 ? ", " : "").append(p[2]);
        return b.toString();
    }

    /** « Titres similaires » : la liste se remplit des titres proches ; Retour revient à la fiche. */
    /** Une liste de titres à charger (titres similaires, saga). */
    private interface Loader { List<Tmdb.Title> load() throws Exception; }

    /** « Dans le même esprit que… » */
    private static void similar(final MainActivity a, final LinearLayout list, final Tmdb.Title t, final String key) {
        titles(a, list, key, L.t("Dans le même esprit que ") + t.name, new Loader() {
            @Override public List<Tmdb.Title> load() throws Exception { return Tmdb.similar(key, t); }
        });
    }

    /** La liste se remplit de titres (similaires, saga) ; Retour revient à la fiche. */
    private static void titles(final MainActivity a, final LinearLayout list, final String key, String heading, final Loader loader) {
        if (list == null) return;
        showSheet(a);
        final List<View> saved = new ArrayList<>();
        for (int i = 0; i < list.getChildCount(); i++) saved.add(list.getChildAt(i));
        final View focused = a.getCurrentFocus();
        final Runnable previous = detailsBack;
        detailsBack = new Runnable() {
            @Override public void run() {
                list.removeAllViews();
                for (View v : saved) list.addView(v);
                if (focused != null) focused.requestFocus();
                detailsBack = previous;
            }
        };
        list.removeAllViews();
        final TextView head = a.text(46, "sans-serif-light", Palette.TEXT);
        head.setText(heading);
        head.setLetterSpacing(-0.03f);
        head.setPadding(a.u(GlassUi.INSET), 0, a.u(GlassUi.INSET), a.u(20));
        list.addView(head);
        io.execute(new Runnable() {
            @Override public void run() {
                List<Tmdb.Title> got = null;
                try { got = loader.load(); } catch (Exception ignored) { }
                final List<Tmdb.Title> titles = got;
                a.h.post(new Runnable() {
                    @Override public void run() {
                        if (!list.isAttachedToWindow()) return;
                        if (titles == null || titles.isEmpty()) { head.setText(L.t("Rien de proche pour l'instant")); return; }
                        View first = null;
                        int n = 0;
                        for (Tmdb.Title x : titles) {
                            View r = row(a, x, key, n + 1);
                            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.u(124));
                            list.addView(r, lp);
                            r.setAlpha(0f);
                            r.animate().alpha(1f).setStartDelay(Math.min(n++, 8) * 45L).setDuration(Motion.MEDIUM).start();
                            if (first == null) first = r;
                        }
                        if (first != null) first.requestFocus();
                    }
                });
            }
        });
    }

    /** Ligne d'infos de la fiche (mode Coup de cœur). */
    static String factsLine(Tmdb.Details d, Tmdb.Title t) { return facts(d, t); }

    /** Recherche de la TV (mode Coup de cœur, titre absent des applis). */
    static void globalSearchTitle(MainActivity a, String title) { globalSearch(a, title); }

    /** « 2 h 16 · Tous publics · 3 saisons » puis « Avec … ». */
    private static String facts(Tmdb.Details d, Tmdb.Title t) {
        StringBuilder b = new StringBuilder();
        if (d.runtime > 0) b.append("movie".equals(t.type) ? ScreenTime.label(d.runtime) : d.runtime + L.t(" min par épisode"));
        if (d.seasons > 0) b.append(b.length() > 0 ? "  ·  " : "").append(d.seasons == 1 ? L.t("1 saison") : d.seasons + L.t(" saisons"));
        String age = certName(d.cert);
        if (!age.isEmpty()) b.append(b.length() > 0 ? "  ·  " : "").append(age);
        if (!d.cast.isEmpty()) {
            b.append(b.length() > 0 ? "\n" : "").append(L.t("Avec ")).append(android.text.TextUtils.join(", ", d.cast));
        }
        return b.toString();
    }

    /** Classification française : « U » ou « TP » → Tous publics, « 12 » → Déconseillé aux moins de 12 ans. */
    static String certName(String c) {
        if (c == null || c.trim().isEmpty()) return "";
        String x = c.trim().toUpperCase(Locale.ROOT).replace("+", "").replace("-", "");
        if (x.equals("U") || x.equals("TP") || x.equals("TOUS PUBLICS") || x.equals("0") || x.equals("AL")) return L.t("Tous publics");
        if (x.matches("[0-9]{1,2}")) return L.t("Dès ") + x + L.t(" ans");
        return "";
    }

    /** J'aime, Pas pour moi, Déjà vu : bascule ; « J'aime » et « Pas pour moi » s'excluent. */
    /** « J'aime » ou « Pas pour moi » sur une fiche : les goûts apprennent aussi (mots-clés, acteurs…). */
    private static void learn(final MainActivity a, final String key, final Tmdb.Title t, final boolean like) {
        io.execute(new Runnable() {
            @Override public void run() {
                final TasteModel.Traits tr = TasteModel.withContext(Tmdb.traits(key, t, true, false), now());
                a.h.post(new Runnable() {
                    @Override public void run() {
                        TasteModel m = a.prefs.taste();
                        if (like) m.like(tr); else m.nope(tr);
                        a.prefs.setTaste(m);
                    }
                });
            }
        });
    }

    /** true si le titre vient d'être ajouté (et non retiré). */
    private static boolean toggleSet(MainActivity a, String which, String tid, String opposite) {
        Set<String> s = new java.util.LinkedHashSet<>(a.prefs.recoSet(which));
        boolean on = !s.remove(tid);
        if (on) s.add(tid);
        a.prefs.setRecoSet(which, s);
        if (on && opposite != null) {
            Set<String> o = new java.util.LinkedHashSet<>(a.prefs.recoSet(opposite));
            if (o.remove(tid)) a.prefs.setRecoSet(opposite, o);
        }
        if (on) a.showNotice("seen".equals(which) ? L.t("Déjà vu : il ne sera plus proposé") : "nope".equals(which)
                ? L.t("Écarté : il ne sera plus proposé") : L.t("Noté : « Pour toi » en tiendra compte"), 2600);
        return on;
    }

    static void playTrailer(MainActivity a, String videoKey) {
        Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/watch?v=" + videoKey));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        for (String pkg : new String[]{"com.google.android.youtube.tv", "com.google.android.youtube", null}) {
            try {
                if (pkg != null) i.setPackage(pkg); else i.setPackage(null);
                a.startActivity(i);
                return;
            } catch (Exception ignored) { }
        }
        a.showNotice(L.t("Installe YouTube pour voir les bandes-annonces"));
    }

    /** Ouvre le titre dans l'appli qui le propose (sa recherche) ; sinon la recherche de la TV. */
    private static void watch(final MainActivity a, final Tmdb.Title t, final String key) {
        a.prefs.addRecoHistory(t.type + ":" + t.id);
        if (t.provider != null) { openIn(a, t.provider, t); return; }
        a.showNotice(L.t("Recherche de « ") + t.name + " »…");
        io.execute(new Runnable() {
            @Override public void run() {
                List<String[]> ps = null;
                try { ps = Tmdb.providersOf(key, t); } catch (Exception ignored) { }
                Set<String> have = visiblePackages(a);
                String[] pick = null;
                if (ps != null) for (String[] p : ps) if (have.contains(p[0])) { pick = p; break; }
                final String[] chosen = pick;
                a.h.post(new Runnable() {
                    @Override public void run() {
                        if (chosen != null) openIn(a, chosen, t);
                        else if (a.prefs.isKidProfile()) a.showNotice(L.t("Ce titre n'est sur aucune de tes applis"));
                        else globalSearch(a, t.name);
                    }
                });
            }
        });
    }

    /** Comme openIn, en retenant le titre : au retour, « Alors, … ? » (WatchFeedback). */
    static void openIn(MainActivity a, String[] provider, Tmdb.Title t) {
        WatchFeedback.started(a, t);
        openIn(a, provider, t.name);
    }

    static void openIn(MainActivity a, String[] provider, String title) {
        a.closeOverlay(false);
        for (String action : new String[]{Intent.ACTION_SEARCH, "com.google.android.gms.actions.SEARCH_ACTION"}) {
            try {
                Intent i = new Intent(action).setPackage(provider[0]);
                i.putExtra(android.app.SearchManager.QUERY, title);
                i.putExtra("query", title);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                a.startActivity(i);
                a.showNotice(title + " · " + provider[2]);
                return;
            } catch (Exception ignored) { }
        }
        AppRepo.App app = a.repo.findByPackage(provider[0]);
        if (app != null) { a.showNotice(L.t("Cherche « ") + title + L.t(" » dans ") + provider[2]); a.launchAnimated(app, null); }
    }

    private static void globalSearch(MainActivity a, String title) {
        a.closeOverlay(false);
        try {
            Intent i = new Intent("android.search.action.GLOBAL_SEARCH");
            i.putExtra(android.app.SearchManager.QUERY, title);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
        } catch (Exception e) {
            a.showNotice("« " + title + L.t(" » n'est sur aucune de tes applis"));
        }
    }
}
