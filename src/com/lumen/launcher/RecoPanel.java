// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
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
 * « À l'affiche » : panneau qui glisse depuis la droite (pendant de « Reprendre » à gauche) avec
 * les films et séries du moment, partout ou seulement sur les applis de la TV (Netflix, Prime…).
 * OK : le titre s'ouvre dans l'appli qui le propose (sa recherche), sinon dans la recherche de la TV.
 */
final class RecoPanel {
    private RecoPanel() { }

    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private static final ExecutorService img = Executors.newFixedThreadPool(2);

    // ouverture réglée d'avance : depuis la rangée de l'accueil (un titre) ou une phrase de la recherche
    private static String presetFilter, presetType, presetMood, presetMode, pendingLike;
    private static Tmdb.Title pendingTitle;

    /** « une comédie sur Netflix » : À l'affiche réglé ainsi (sans changer les choix enregistrés). */
    static void openWith(MainActivity a, String filter, String type, String mood, String like) {
        presetFilter = filter; presetType = type; presetMood = mood; presetMode = Tmdb.POPULAR; pendingLike = like == null || like.isEmpty() ? null : like;
        open(a);
    }

    /** Un titre de la rangée de l'accueil : À l'affiche s'ouvre directement sur sa fiche. */
    static void openTitle(MainActivity a, Tmdb.Title t) {
        pendingTitle = t;
        open(a);
    }

    static void open(final MainActivity a) {
        // profil enfant : seulement l'envie « Enfants » (films tous publics, séries jeunesse)
        final boolean kid = a.prefs.isKidProfile();
        a.recoOpen = true;
        detailsBack = null;
        FrameLayout o = a.openOverlay(new Runnable() { @Override public void run() { a.recoOpen = false; detailsBack = null; } });
        hero = new Hero(a, o);
        final LinearLayout card = a.glassCard(Radius.CARD);
        card.setPadding(a.u(24), a.u(48), a.u(24), a.u(28));
        // en-tête : le titre, et à droite le choix Tout · Films · Séries
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = a.text(44, "sans-serif-light", Palette.TEXT);
        title.setText(L.t("À l'affiche"));
        title.setPadding(a.u(28), 0, 0, a.u(6));
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final LinearLayout seg = new LinearLayout(a);
        GradientDrawable segBg = new GradientDrawable();
        segBg.setCornerRadius(a.u(Radius.SEG)); // pastille + marge du rail
        segBg.setColor(0x14FFFFFF);
        segBg.setStroke(Math.max(1, a.u(1.5f)), 0x1FFFFFFF);
        seg.setBackground(segBg);
        final int segPad = a.u(Radius.SEG_PAD);
        seg.setPadding(segPad, segPad, segPad, segPad);
        head.addView(seg, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(head);
        // modes : de simples mots, le mode choisi en blanc et souligné (sobre, comme des onglets)
        final LinearLayout modes = new LinearLayout(a);
        modes.setPadding(a.u(24), a.u(4), a.u(24), a.u(6));
        HorizontalScrollView modesScroll = new HorizontalScrollView(a);
        modesScroll.setHorizontalScrollBarEnabled(false);
        modesScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        modesScroll.setHorizontalFadingEdgeEnabled(true);
        modesScroll.setFadingEdgeLength(a.u(60));
        modesScroll.addView(modes);
        card.addView(modesScroll);
        final TextView sub = a.text(18, "sans-serif-medium", Palette.TEXT_3);
        sub.setLetterSpacing(0.12f);
        sub.setPadding(a.u(28), 0, 0, a.u(20));
        card.addView(sub);

        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(a.u(640), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        cl.rightMargin = cl.topMargin = cl.bottomMargin = a.u(48);
        o.addView(card, cl);
        card.setTranslationX(a.u(700));
        card.animate().translationX(0).setStartDelay(0).setDuration(380).setInterpolator(new DecelerateInterpolator(2.2f)).start();

        final String key = a.prefs.tmdbKey();
        if (key.isEmpty()) {
            seg.setVisibility(View.GONE);
            modesScroll.setVisibility(View.GONE);
            sub.setText(L.t("FILMS ET SÉRIES DU MOMENT"));
            TextView how = a.text(24, "sans-serif", 0xB3FFFFFF);
            how.setText(L.t("Les films et séries les plus regardés en ce moment, sur toutes les plateformes ou seulement sur tes applis. ")
                    + L.t("Les listes viennent de TMDB (themoviedb.org) : Lumen ne lui envoie jamais ce que tu regardes.\n\n")
                    + L.t("Le plus simple : utiliser la clé partagée du projet Lumen. Ou ta propre clé gratuite (themoviedb.org › Compte › Paramètres › API), saisie ici ou collée depuis le téléphone."));
            how.setPadding(a.u(28), a.u(10), a.u(28), a.u(24));
            card.addView(how);
            LinearLayout shared = a.iconRow(Glyph.SPARK, L.t("Utiliser la clé partagée de Lumen"), null, new View.OnClickListener() {
                @Override public void onClick(View v) { useSharedKey(a); }
            }, false);
            card.addView(shared, a.rowLp());
            LinearLayout r = a.iconRow(Glyph.UNLOCK, L.t("Saisir ma propre clé sur la TV"), null, new View.OnClickListener() {
                @Override public void onClick(View v) { a.closeOverlay(false); KeyPanel.open(a, KeyPanel.TMDB); }
            }, false);
            card.addView(r, a.rowLp());
            r = shared;
            card.addView(a.iconRow(Glyph.PHONE, L.t("La coller depuis le téléphone"), null, new View.OnClickListener() {
                @Override public void onClick(View v) { a.closeOverlay(false); PhonePanel.openPhonePanel(a); }
            }, false), a.rowLp());
            r.requestFocus();
            return;
        }

        // filtres : mes applis, partout, puis chaque service présent sur la TV
        final List<String[]> mine = TmdbPolicy.installed(visiblePackages(a));
        final List<String[]> filters = new ArrayList<>();
        if (!mine.isEmpty()) filters.add(new String[]{"mine", L.t("Mes applis")});
        filters.add(new String[]{"", L.t("Partout")});
        for (String[] p : mine) filters.add(new String[]{p[0], p[2]});
        String f0 = presetFilter != null ? presetFilter : a.prefs.recoFilter();
        boolean known = false;
        for (String[] f : filters) if (f[0].equals(f0)) known = true;
        if (!known) f0 = filters.get(0)[0];

        HorizontalScrollView chipsScroll = new HorizontalScrollView(a);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        chipsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        // un bouton qui dépasse s'efface en douceur au bord (la rangée défile), au lieu d'être coupé net
        chipsScroll.setHorizontalFadingEdgeEnabled(true);
        chipsScroll.setFadingEdgeLength(a.u(70));
        final LinearLayout chips = new LinearLayout(a);
        chips.setPadding(a.u(20), a.u(6), a.u(20), a.u(18));
        chipsScroll.addView(chips);
        card.addView(chipsScroll);
        // envies : humeurs (Rire, Frissons…) et genres
        HorizontalScrollView moodScroll = new HorizontalScrollView(a);
        moodScroll.setHorizontalScrollBarEnabled(false);
        moodScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        moodScroll.setHorizontalFadingEdgeEnabled(true);
        moodScroll.setFadingEdgeLength(a.u(70));
        final LinearLayout moods = new LinearLayout(a);
        moods.setPadding(a.u(20), 0, a.u(20), a.u(16));
        moodScroll.addView(moods);
        card.addView(moodScroll);

        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalFadingEdgeEnabled(true);
        sv.setFadingEdgeLength(a.u(60));
        final LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        card.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final String[] current = {f0};
        final List<TextView> chipViews = new ArrayList<>();
        for (final String[] f : filters) {
            final TextView c = a.text(22, "sans-serif-medium", Palette.TEXT);
            c.setText(f[1]);
            c.setSingleLine(true);
            c.setFocusable(true);
            c.setClickable(true);
            c.setSoundEffectsEnabled(false);
            c.setPadding(a.u(26), a.u(12), a.u(26), a.u(12));
            final GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(a.u(Radius.PILL));
            c.setBackground(bg);
            c.setTag(f[0]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = a.u(12);
            chips.addView(c, lp);
            chipViews.add(c);
            c.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean has) {
                    if (has) Sounds.get(a).tick();
                    styleChip(a, c, f[0].equals(current[0]), has);
                }
            });
            c.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Sounds.get(a).tock();
                    current[0] = f[0];
                    a.prefs.setRecoFilter(f[0]);
                    for (TextView x : chipViews) styleChip(a, x, x.getTag().equals(current[0]), x.isFocused());
                    load(a, card, list, sub, key, f, mine, false);
                }
            });
            styleChip(a, c, f[0].equals(f0), false);
        }
        mood = kid ? "enfants" : presetMood != null ? presetMood : a.prefs.recoMood();
        if (kid) moodScroll.setVisibility(View.GONE);
        final List<TextView> moodViews = new ArrayList<>();
        for (int mi = 0; mi < RecoMoods.ALL.length; mi++) {
            final String code = RecoMoods.ALL[mi][0];
            final TextView c = a.text(20, "sans-serif-medium", Palette.TEXT);
            c.setText(L.t(RecoMoods.NAMES[mi]));
            c.setSingleLine(true);
            c.setFocusable(true);
            c.setClickable(true);
            c.setSoundEffectsEnabled(false);
            c.setPadding(a.u(22), a.u(9), a.u(22), a.u(10));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(a.u(Radius.PILL));
            c.setBackground(bg);
            c.setTag(code);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = a.u(10);
            moods.addView(c, lp);
            moodViews.add(c);
            c.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean has) { if (has) Sounds.get(a).tick(); styleChip(a, c, code.equals(mood), has); }
            });
            c.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Sounds.get(a).tock();
                    mood = code;
                    if (!kid) a.prefs.setRecoMood(code);
                    for (TextView x : moodViews) styleChip(a, x, x.getTag().equals(mood), x.isFocused());
                    if (lastFilter != null) load(a, card, list, sub, key, lastFilter, mine, false);
                }
            });
            styleChip(a, c, code.equals(mood), false);
        }
        // Populaire · Top 10 · Nouveautés · Mieux notés · Pour toi · Ma liste
        mode = presetMode != null ? presetMode : a.prefs.recoMode();
        if (kid && Tmdb.FOR_YOU.equals(mode)) mode = Tmdb.POPULAR;
        final String[][] modeList = {{"swipe", L.t("Coup de cœur ♥")}, {Tmdb.POPULAR, L.t("Populaire")}, {Tmdb.TOP10, L.t("Top 10")}, {Tmdb.NEW, L.t("Nouveautés")},
                {Tmdb.TOP, L.t("Mieux notés")}, {Tmdb.FOR_YOU, L.t("Pour toi")}, {Tmdb.MY_LIST, L.t("Ma liste")}};
        final List<TextView> modeViews = new ArrayList<>();
        for (final String[] md : modeList) {
            if (kid && Tmdb.FOR_YOU.equals(md[0])) continue; // « Pour toi » ne filtre pas l'âge
            final TextView mv = a.text(22, "sans-serif-medium", Palette.TEXT_3);
            mv.setText(md[1]);
            mv.setSingleLine(true);
            mv.setFocusable(true);
            mv.setClickable(true);
            mv.setSoundEffectsEnabled(false);
            mv.setPadding(a.u(14), a.u(10), a.u(14), a.u(12));
            mv.setTag(md[0]);
            modes.addView(mv);
            modeViews.add(mv);
            mv.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean has) {
                    if (has) Sounds.get(a).tick();
                    styleMode(a, mv, md[0].equals(mode), has);
                }
            });
            mv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Sounds.get(a).tock();
                    if ("swipe".equals(md[0])) { SwipePanel.open(a); return; } // un écran à part, pas une liste
                    mode = md[0];
                    a.prefs.setRecoMode(mode);
                    for (TextView x : modeViews) styleMode(a, x, x.getTag().equals(mode), x.isFocused());
                    if (lastFilter != null) load(a, card, list, sub, key, lastFilter, mine, false);
                }
            });
            styleMode(a, mv, md[0].equals(mode), false);
        }
        // Tout · Films · Séries
        type = presetType != null ? presetType : a.prefs.recoType();
        presetFilter = presetType = presetMood = presetMode = null;
        final String[][] types = {{"", L.t("Tout")}, {"movie", L.t("Films")}, {"tv", L.t("Séries")}};
        final List<TextView> segViews = new ArrayList<>();
        for (final String[] ty : types) {
            final TextView s = a.text(18, "sans-serif-medium", 0xB3FFFFFF);
            s.setText(ty[1]);
            s.setSingleLine(true);
            s.setFocusable(true);
            s.setClickable(true);
            s.setSoundEffectsEnabled(false);
            s.setPadding(a.u(20), a.u(8), a.u(20), a.u(8));
            GradientDrawable sb = new GradientDrawable();
            sb.setCornerRadius(a.u(Radius.SEG_ITEM));
            s.setBackground(sb);
            s.setTag(ty[0]);
            seg.addView(s);
            segViews.add(s);
            s.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean has) {
                    if (has) Sounds.get(a).tick();
                    styleSeg(s, ty[0].equals(type), has);
                }
            });
            s.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Sounds.get(a).tock();
                    type = ty[0];
                    a.prefs.setRecoType(type);
                    for (TextView x : segViews) styleSeg(x, x.getTag().equals(type), x.isFocused());
                    if (lastFilter != null) load(a, card, list, sub, key, lastFilter, mine, false);
                }
            });
            styleSeg(s, ty[0].equals(type), false);
        }
        for (String[] f : filters) if (f[0].equals(f0)) load(a, card, list, sub, key, f, mine, true);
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

    private static String type = "", mode = Tmdb.POPULAR, mood = "";

    private static void styleMode(MainActivity a, TextView v, boolean selected, boolean focused) {
        v.setTextColor(focused ? Palette.ON_SELECTED : selected ? 0xFFFFFFFF : Palette.TEXT_3);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.PILL));
        bg.setColor(focused ? Palette.SELECTED : 0x00FFFFFF);
        // trait fin sous le mode choisi
        android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{bg, line(a, selected && !focused)});
        ld.setLayerInset(1, a.u(14), 0, a.u(14), 0);
        v.setBackground(ld);
    }

    private static android.graphics.drawable.Drawable line(final MainActivity a, final boolean on) {
        return new android.graphics.drawable.Drawable() {
            final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override public void draw(android.graphics.Canvas c) {
                if (!on) return;
                p.setColor(0xFFFFFFFF);
                android.graphics.Rect b = getBounds();
                float lh = a.u(3), lr = lh / 2f; // trait arrondi en entier : rayon = moitié de sa hauteur
                c.drawRoundRect(new android.graphics.RectF(b.left, b.bottom - lh, b.right, b.bottom), lr, lr, p);
            }
            @Override public void setAlpha(int x) { }
            @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }
    private static String[] lastFilter;
    private static List<Tmdb.Title> currentList;
    private static final String KEY_REFUSED = "Clé TMDB refusée : elle est peut-être incomplète ou désactivée.";

    private static void styleSeg(TextView s, boolean selected, boolean focused) {
        ((GradientDrawable) s.getBackground()).setColor(focused ? Palette.SELECTED : selected ? 0x40FFFFFF : 0x00FFFFFF);
        s.setTextColor(focused ? Palette.ON_SELECTED : selected ? 0xFFFFFFFF : Palette.TEXT_2);
    }

    private static void styleChip(MainActivity a, TextView c, boolean selected, boolean focused) {
        GradientDrawable bg = (GradientDrawable) c.getBackground();
        bg.setColor(focused ? Palette.SELECTED : selected ? 0x40FFFFFF : 0x14FFFFFF);
        bg.setStroke(Math.max(1, a.u(1.5f)), selected && !focused ? Palette.TEXT_3 : 0x1FFFFFFF);
        c.setTextColor(focused ? Palette.ON_SELECTED : selected ? 0xFFFFFFFF : 0xB3FFFFFF);
    }

    static Set<String> visiblePackages(MainActivity a) {
        Set<String> hidden = a.prefs.hiddenApps(), out = new HashSet<>();
        for (AppRepo.App x : a.repo.all()) if (!x.isInput() && a.prefs.appAllowed(x.key)) out.add(x.pkg);
        return out;
    }

    private static void load(final MainActivity a, final LinearLayout card, final LinearLayout list, final TextView sub,
                             final String key, final String[] filter, final List<String[]> mine, final boolean focusFirst) {
        list.removeAllViews();
        lastFilter = filter;
        final String ty = type, md = mode, mo = mood;
        String what = ty.isEmpty() ? "" : ty.equals("movie") ? "FILMS · " : "SÉRIES · ";
        String where = filter[0].isEmpty() ? "PARTOUT" : filter[0].equals("mine") ? "SUR TES APPLIS" : "SUR " + filter[1].toUpperCase(Locale.FRANCE);
        String envie = mo.isEmpty() || Tmdb.MY_LIST.equals(md) || Tmdb.FOR_YOU.equals(md) ? "" : L.t(RecoMoods.find(mo)[1]).toUpperCase(Locale.FRANCE) + " · ";
        sub.setText(envie + what + (Tmdb.MY_LIST.equals(md) ? L.t("MA LISTE")
                : Tmdb.TOP10.equals(md) ? L.t("LE TOP 10 ") + where
                : Tmdb.FOR_YOU.equals(md) ? L.t("D'APRÈS TES GOÛTS")
                : Tmdb.NEW.equals(md) ? L.t("LES NOUVEAUTÉS ") + where
                : Tmdb.TOP.equals(md) ? L.t("LES MIEUX NOTÉS ") + where
                : filter[0].isEmpty() ? L.t("LES PLUS REGARDÉS CETTE SEMAINE") : L.t("LES PLUS POPULAIRES ") + where));
        final TextView wait = a.text(24, "sans-serif", Palette.TEXT_2);
        wait.setText(L.t("Chargement…"));
        wait.setPadding(a.u(28), a.u(16), 0, 0);
        list.addView(wait);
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
                        if (got.isEmpty()) err = L.t("Ta liste est vide : sur la fiche d'un titre, « Ajouter à ma liste ». Lumen te prévient quand il arrive sur tes applis.");
                    } else if (Tmdb.FOR_YOU.equals(md)) {
                        // les titres aimés d'abord, puis ceux ouverts ; jamais ce qui est déjà vu ou écarté
                        List<String> seeds = new ArrayList<>(a.prefs.recoSet("likes"));
                        java.util.Collections.reverse(seeds);
                        for (String h : a.prefs.recoHistory()) if (!seeds.contains(h)) seeds.add(h);
                        if (seeds.isEmpty()) err = L.t("Ouvre ou aime quelques films et séries (« J'aime » sur leur fiche) : Lumen te proposera ensuite des titres à ton goût, calculés sur la TV.");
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
                                for (Tmdb.Title t : got) sc.put(t.type + ":" + t.id, m.score(Tmdb.traits(null, t, false, t.provider != null)));
                                java.util.Collections.sort(got, new java.util.Comparator<Tmdb.Title>() {
                                    @Override public int compare(Tmdb.Title x, Tmdb.Title y) { return Double.compare(sc.get(y.type + ":" + y.id), sc.get(x.type + ":" + x.id)); }
                                });
                                if (got.size() > 24) got = new ArrayList<>(got.subList(0, 24));
                            }
                        }
                    } else if ((Tmdb.POPULAR.equals(md) || Tmdb.TOP10.equals(md)) && !mo.isEmpty()) {
                        // une envie choisie : la découverte, filtrée par genre et durée
                        if (filter[0].isEmpty()) got = Tmdb.discover(key, ty, Tmdb.POPULAR, null, mo);
                        else if (filter[0].equals("mine")) got = Tmdb.discoverMine(key, ty, Tmdb.POPULAR, mine, mo);
                        else for (String[] p : mine) if (p[0].equals(filter[0])) got = Tmdb.discover(key, ty, Tmdb.POPULAR, p, mo);
                    } else if (Tmdb.POPULAR.equals(md) || Tmdb.TOP10.equals(md)) {
                        if (filter[0].isEmpty()) got = Tmdb.trending(key, ty);
                        else if (filter[0].equals("mine")) got = Tmdb.mine(key, mine, ty);
                        else for (String[] p : mine) if (p[0].equals(filter[0])) got = Tmdb.onProvider(key, p, 10, ty);
                    } else {
                        if (filter[0].isEmpty()) got = Tmdb.discover(key, ty, md, null, mo);
                        else if (filter[0].equals("mine")) got = Tmdb.discoverMine(key, ty, md, mine, mo);
                        else for (String[] p : mine) if (p[0].equals(filter[0])) got = Tmdb.discover(key, ty, md, p, mo);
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
                        if (!card.isAttachedToWindow() || lastFilter != filter || !ty.equals(type) || !md.equals(mode) || !mo.equals(mood)) return; // filtre changé entre-temps
                        list.removeAllViews();
                        if (titles == null || titles.isEmpty()) {
                            wait.setText(error != null ? error : L.t("Rien à afficher avec ce filtre · essaie « Partout » ou un autre type"));
                            list.addView(wait);
                            if (KEY_REFUSED.equals(error)) {
                                LinearLayout fix = a.iconRow(Glyph.UNLOCK, L.t("Changer la clé"), null, new View.OnClickListener() {
                                    @Override public void onClick(View v) { a.closeOverlay(false); KeyPanel.open(a, KeyPanel.TMDB); }
                                }, false);
                                LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.u(88));
                                fl.topMargin = a.u(20);
                                list.addView(fix, fl);
                                fix.requestFocus();
                            }
                            return;
                        }
                        currentList = titles;
                        View first = null;
                        int n = 0;
                        for (Tmdb.Title t : titles) {
                            View r = row(a, t, key, n + 1);
                            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.u(124));
                            lp.bottomMargin = a.u(6);
                            list.addView(r, lp);
                            // arrivée en cascade
                            r.setAlpha(0f);
                            r.setTranslationX(a.u(30));
                            r.animate().alpha(1f).translationX(0).setStartDelay(Math.min(n++, 8) * 45L).setDuration(380)
                                    .setInterpolator(new DecelerateInterpolator(2f)).start();
                            if (first == null) first = r;
                        }
                        if (focusFirst && first != null) first.requestFocus();
                        // ouverture réglée d'avance : la fiche d'un titre, ou « comme … »
                        if (pendingTitle != null) {
                            Tmdb.Title t = pendingTitle;
                            pendingTitle = null;
                            details(a, list, t, key, first != null ? first : list);
                        } else if (pendingLike != null) {
                            final String like = pendingLike;
                            pendingLike = null;
                            titles(a, list, key, L.t("Dans le même esprit que ") + like, new Loader() {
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

    private static View row(final MainActivity a, final Tmdb.Title t, final String key, int rank) {
        final LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setFocusable(true);
        r.setClickable(true);
        r.setSoundEffectsEnabled(false);
        r.setPadding(a.u(16), a.u(Radius.POSTER_PAD), a.u(24), a.u(Radius.POSTER_PAD));
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.ROW));
        bg.setColor(0x00FFFFFF);
        r.setBackground(bg);

        // classement (1 à 10) en chiffres fins, à la manière d'un « top 10 »
        final TextView num = a.text(40, "sans-serif-thin", Palette.TEXT_3);
        num.setText(rank <= 10 ? String.valueOf(rank) : "");
        num.setGravity(Gravity.CENTER);
        num.setIncludeFontPadding(false);
        r.addView(num, new LinearLayout.LayoutParams(a.u(52), ViewGroup.LayoutParams.WRAP_CONTENT));

        final ImageView poster = new ImageView(a);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setBackgroundColor(Palette.LINE);
        poster.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), a.u(Radius.POSTER)); } // ligne − marge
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
        final TextView name = a.text(24, "sans-serif-medium", Palette.TEXT);
        name.setText(t.name);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(name);
        final String meta = metaShort(t);
        final TextView m = a.text(18, "sans-serif", Palette.TEXT_2);
        m.setText(meta);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ml.topMargin = a.u(6);
        // l'icône de l'appli qui propose le titre (quand on la connaît), comme une signature
        LinearLayout metaRow = new LinearLayout(a);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        AppRepo.App owner = t.provider == null ? null : a.repo.findByPackage(t.provider[0]);
        if (owner != null) {
            ImageView ic = new ImageView(a);
            ic.setImageDrawable(owner.icon(a.getPackageManager()));
            ic.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), a.u(Radius.ICON_SMALL)); }
            });
            ic.setClipToOutline(true);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(a.u(26), a.u(26));
            il.rightMargin = a.u(10);
            metaRow.addView(ic, il);
        }
        metaRow.addView(m);
        txt.addView(metaRow, ml);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.leftMargin = a.u(24);
        r.addView(txt, tl);

        r.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                if (f) Sounds.get(a).tick();
                bg.setColor(f ? Palette.SELECTED : 0x00FFFFFF);
                name.setTextColor(f ? Palette.ON_SELECTED : Palette.TEXT);
                m.setTextColor(f ? Palette.ON_SELECTED_2 : Palette.TEXT_2);
                num.setTextColor(f ? 0xFFFFFFFF : Palette.TEXT_3);
                r.animate().scaleX(f ? 1.02f : 1f).scaleY(f ? 1.02f : 1f).setStartDelay(0).setDuration(Motion.FAST).start();
                if (f && hero != null) hero.show(t);
            }
        });
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Sounds.get(a).tock(); details(a, (LinearLayout) r.getParent(), t, key, r); }
        });
        return r;
    }

    /** Ligne courte des listes : type, année, note (l'appli est montrée par son icône). */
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
     * Grande image du titre sélectionné, à gauche du panneau : elle arrive en fondu (avec un très
     * léger zoom), assombrie vers le panneau et vers le bas ; dessus, le titre en lettres fines,
     * une ligne d'infos et trois lignes de résumé. Même esprit que l'accueil : sobre et lumineux.
     */
    private static final class Hero {
        final MainActivity a;
        final FrameLayout layer;
        final ImageView[] pics = new ImageView[2];
        int front = 0;
        final TextView title, meta, overview;
        final ImageView logo;
        final LinearLayout text;
        Tmdb.Title shown;
        private final Runnable pending = new Runnable() { @Override public void run() { load(); } };
        private Tmdb.Title want;

        Hero(final MainActivity a, FrameLayout o) {
            this.a = a;
            layer = new FrameLayout(a);
            for (int i = 0; i < 2; i++) {
                pics[i] = new ImageView(a);
                pics[i].setScaleType(ImageView.ScaleType.CENTER_CROP);
                pics[i].setAlpha(0f);
                layer.addView(pics[i], MainActivity.match());
            }
            // voiles : vers le panneau (droite) et vers le bas, pour que le texte reste lisible
            View side = new View(a);
            side.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0x6605060A, 0x2205060A, 0xE605060A}));
            layer.addView(side, MainActivity.match());
            View bottom = new View(a);
            bottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xD905060A, 0x0005060A}));
            layer.addView(bottom, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.u(620), Gravity.BOTTOM));

            text = new LinearLayout(a);
            text.setOrientation(LinearLayout.VERTICAL);
            title = a.text(56, "sans-serif-light", Palette.TEXT);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setShadowLayer(a.u(12), 0, 0, Palette.SHADOW);
            text.addView(title);
            // logo officiel du titre (s'il existe) à la place du texte, comme sur les grandes plateformes
            logo = new ImageView(a);
            logo.setScaleType(ImageView.ScaleType.FIT_START);
            logo.setAdjustViewBounds(true);
            logo.setMaxHeight(a.u(170));
            logo.setMaxWidth(a.u(720));
            logo.setVisibility(View.GONE);
            text.addView(logo, 0, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            meta = a.text(20, "sans-serif-medium", 0xB3FFFFFF);
            meta.setLetterSpacing(0.06f);
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ml.topMargin = a.u(14);
            text.addView(meta, ml);
            overview = a.text(22, "sans-serif", 0xB3FFFFFF);
            overview.setMaxLines(3);
            overview.setEllipsize(TextUtils.TruncateAt.END);
            overview.setLineSpacing(a.u(4), 1f);
            LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ol.topMargin = a.u(18);
            text.addView(overview, ol);
            FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(a.u(980), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
            tl.leftMargin = a.u(112);
            tl.bottomMargin = a.u(96);
            layer.addView(text, tl);
            text.setAlpha(0f);
            o.addView(layer, MainActivity.match());
        }

        /** Titre sélectionné : on attend un instant (défilement rapide) avant de changer l'image. */
        void show(Tmdb.Title t) {
            want = t;
            a.h.removeCallbacks(pending);
            a.h.postDelayed(pending, shown == null ? 0 : 260);
        }

        private void load() {
            final Tmdb.Title t = want;
            if (t == null || t == shown) return;
            shown = t;
            // texte : léger fondu croisé
            text.animate().alpha(0f).setStartDelay(0).setDuration(140).withEndAction(new Runnable() {
                @Override public void run() {
                    if (shown != t) return;
                    title.setText(t.name);
                    title.setVisibility(View.VISIBLE);
                    logo.setVisibility(View.GONE);
                    meta.setText(meta(t).toUpperCase(Locale.FRANCE));
                    overview.setText(t.overview);
                    overview.setVisibility(t.overview == null || t.overview.isEmpty() ? View.GONE : View.VISIBLE);
                    text.setTranslationY(a.u(10));
                    text.animate().alpha(1f).translationY(0).setDuration(Motion.MEDIUM).setInterpolator(new DecelerateInterpolator(2f)).start();
                }
            }).start();
            RecoPanel.img.execute(new Runnable() {
                @Override public void run() {
                    final Bitmap b = Tmdb.poster(t.backdrop.isEmpty() ? t.poster : t.backdrop, t.backdrop.isEmpty() ? 500 : 1280);
                    final Bitmap lg = Tmdb.logo(a.prefs.tmdbKey(), t);
                    // « Disponible sur … » pour les titres dont l'appli n'est pas encore connue
                    if (t.provider == null) {
                        try {
                            final List<String[]> ps = Tmdb.providersOf(a.prefs.tmdbKey(), t);
                            if (!ps.isEmpty()) a.h.post(new Runnable() {
                                @Override public void run() { if (shown == t) meta.setText((meta(t) + "  ·  SUR " + names(ps)).toUpperCase(Locale.FRANCE)); }
                            });
                        } catch (Exception ignored) { }
                    }
                    if (lg != null) a.h.post(new Runnable() {
                        @Override public void run() {
                            if (shown != t) return;
                            logo.setImageBitmap(lg);
                            logo.setAlpha(0f);
                            logo.setVisibility(View.VISIBLE);
                            title.setVisibility(View.GONE);
                            logo.animate().alpha(1f).setDuration(Motion.MEDIUM).start();
                        }
                    });
                    a.h.post(new Runnable() {
                        @Override public void run() {
                            if (shown != t || b == null || !layer.isAttachedToWindow()) return;
                            final ImageView in = RecoPanel.Hero.this.pics[1 - front], out = RecoPanel.Hero.this.pics[front];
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

    /** Retour (◀ ou Retour) : de la fiche vers la liste. false s'il n'y a pas de fiche ouverte. */
    static boolean back() {
        if (detailsBack == null) return false;
        Runnable r = detailsBack;
        detailsBack = null;
        r.run();
        return true;
    }

    /**
     * OK sur un titre : la liste laisse place à sa fiche (l'image reste à gauche) : regarder sur
     * chaque appli qui le propose, bande-annonce, titres similaires, recherche de la TV.
     */
    private static void details(final MainActivity a, final LinearLayout list, final Tmdb.Title t, final String key, final View fromRow) {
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
        TextView name = a.text(32, "sans-serif-light", Palette.TEXT);
        name.setText(t.name);
        name.setPadding(a.u(28), a.u(8), a.u(20), 0);
        list.addView(name);
        TextView meta = a.text(18, "sans-serif-medium", Palette.TEXT_3);
        meta.setText(meta(t).toUpperCase(Locale.FRANCE));
        meta.setLetterSpacing(0.06f);
        meta.setPadding(a.u(28), a.u(8), a.u(20), a.u(22));
        list.addView(meta);

        // durée, âge conseillé, saisons, distribution : remplis dès que TMDB répond
        final TextView facts = a.text(20, "sans-serif", Palette.TEXT_2);
        facts.setPadding(a.u(28), 0, a.u(20), a.u(18));
        facts.setLineSpacing(a.u(6), 1f);
        facts.setVisibility(View.GONE);
        list.addView(facts);
        final LinearLayout actions = new LinearLayout(a);
        actions.setOrientation(LinearLayout.VERTICAL);
        list.addView(actions);
        final TextView wait = a.text(22, "sans-serif", Palette.TEXT_3);
        wait.setText(L.t("Recherche des applis qui le proposent…"));
        wait.setPadding(a.u(28), 0, 0, a.u(12));
        actions.addView(wait);

        // Ma liste et goûts : gardés sur la TV
        final String tid = t.type + ":" + t.id;
        list.addView(a.iconRow(Glyph.PLUS, L.t("Ma liste"), new MainActivity.Value() {
            @Override public String get() { return RecoLists.contains(a.prefs.recoList(), tid) ? L.t("Ajouté ✓") : L.t("Ajouter"); }
        }, new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean had = RecoLists.contains(a.prefs.recoList(), tid);
                a.prefs.setRecoList(RecoLists.toggle(a.prefs.recoList(), new RecoLists.Item(tid, t.name, t.poster, t.year, "")));
                a.showNotice(had ? L.t("Retiré de ta liste") : L.t("Dans ta liste : Lumen te prévient quand il arrive sur tes applis"), 3200);
                WatchList.checkSoon(a);
            }
        }, false), a.rowLp());
        list.addView(a.iconRow(Glyph.STAR, L.t("J'aime"), new MainActivity.Value() {
            @Override public String get() { return a.prefs.recoSet("likes").contains(tid) ? "✓" : ""; }
        }, new View.OnClickListener() {
            @Override public void onClick(View v) { if (toggleSet(a, "likes", tid, "nope")) learn(a, key, t, true); }
        }, false), a.rowLp());
        list.addView(a.iconRow(Glyph.CLOSE, L.t("Pas pour moi"), new MainActivity.Value() {
            @Override public String get() { return a.prefs.recoSet("nope").contains(tid) ? "✓" : ""; }
        }, new View.OnClickListener() {
            @Override public void onClick(View v) { if (toggleSet(a, "nope", tid, "likes")) learn(a, key, t, false); }
        }, false), a.rowLp());
        list.addView(a.iconRow(Glyph.HIDE, L.t("Déjà vu"), new MainActivity.Value() {
            @Override public String get() { return a.prefs.recoSet("seen").contains(tid) ? "✓" : ""; }
        }, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleSet(a, "seen", tid, null); }
        }, false), a.rowLp());
        final LinearLayout sagaBox = new LinearLayout(a);
        sagaBox.setOrientation(LinearLayout.VERTICAL);
        list.addView(sagaBox);
        // toujours présents : titres similaires, recherche de la TV, retour
        list.addView(a.iconRow(Glyph.SPARK, L.t("Titres similaires"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { similar(a, list, t, key); }
        }, false), a.rowLp());
        if (!a.prefs.isKidProfile()) list.addView(a.iconRow(Glyph.SEARCH, L.t("Chercher sur la TV"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { a.prefs.addRecoHistory(t.type + ":" + t.id); globalSearch(a, t.name); }
        }, false), a.rowLp());
        final LinearLayout backRow = a.iconRow(Glyph.MOVE, L.t("Retour à la liste"), null, new View.OnClickListener() {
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
                                sagaBox.addView(a.iconRow(Glyph.GRID, L.t("La saga"), new MainActivity.Value() {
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
                            LinearLayout r = a.iconRow(Glyph.SPARK, L.t("Regarder sur ") + p[2], null, new View.OnClickListener() {
                                @Override public void onClick(View v) { a.prefs.addRecoHistory(t.type + ":" + t.id); openIn(a, p, t.name); }
                            }, false);
                            AppRepo.App app = a.repo.findByPackage(p[0]);
                            if (app != null) ((ImageView) r.getChildAt(0)).setImageDrawable(app.icon(a.getPackageManager()));
                            actions.addView(r, a.rowLp());
                            if (first == null) first = r;
                        }
                        if (first == null) {
                            TextView none = a.text(22, "sans-serif", Palette.TEXT_3);
                            boolean elsewhere = !provs.isEmpty();
                            none.setText(elsewhere ? L.t("Pas sur tes applis : disponible sur ") + names(provs) : L.t("Pas disponible en abonnement en France pour l'instant"));
                            none.setPadding(a.u(28), 0, a.u(20), a.u(14));
                            actions.addView(none);
                        }
                        if (trailer != null) {
                            LinearLayout tr = a.iconRow(Glyph.IMAGE, L.t("Bande-annonce"), null, new View.OnClickListener() {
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
        final TextView head = a.text(18, "sans-serif-medium", Palette.TEXT_3);
        head.setText(heading.toUpperCase(Locale.FRANCE));
        head.setLetterSpacing(0.06f);
        head.setPadding(a.u(28), a.u(8), a.u(20), a.u(16));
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
                            lp.bottomMargin = a.u(6);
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
                final TasteModel.Traits tr = Tmdb.traits(key, t, true, false);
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
        if (t.provider != null) { openIn(a, t.provider, t.name); return; }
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
                    @Override public void run() { if (chosen != null) openIn(a, chosen, t.name); else globalSearch(a, t.name); }
                });
            }
        });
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
