// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.Bitmap;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Ciné-Match : d'abord Films, Séries ou les deux (le dernier choix est présélectionné), puis un titre à la fois, en grand. ◀ non, ▶ oui, ▼ déjà vu, ▲ bande-annonce,
 * OK « on regarde ça ». Chaque vote apprend tes goûts (TasteModel) et choisit le titre suivant
 * parmi un réservoir varié (populaires et mieux notés sur tes applis, proches de ce que tu aimes,
 * tes genres préférés). Après quelques « oui », un duel entre tes coups de cœur désigne celui
 * de ce soir.
 */
final class SwipePanel {
    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private static final ExecutorService img = Executors.newFixedThreadPool(2);
    private static final int DUEL_AFTER = 4, POOL_LOW = 12;

    private final MainActivity a;
    private final String key;
    private final boolean kid;
    private final TasteModel model;
    private final Random rnd = new Random();
    private final List<String[]> mine;
    private final Set<String> have;
    private final Set<String> away = new HashSet<>();
    private final Set<String> shown = new HashSet<>();
    private final List<Tmdb.Title> pool = new ArrayList<>();
    private final Map<String, TasteModel.Traits> fullTraits = new HashMap<>();
    private final List<Tmdb.Title> liked = new ArrayList<>();
    private int page = 1, likesSinceDuel;
    /** « movie », « tv » ou « » (les deux) : choisi à l'ouverture. */
    private String type;
    private TextView title;
    private boolean loading;

    private FrameLayout root, stageBox;
    private ImageView backdrop;
    private View stage;
    private Tmdb.Title current;
    private TextView count, hint, reason;
    private boolean busyAnim, duelMode;
    /** ▼ Déjà vu : la carte attend « Tu as aimé ? » (◀ pas aimé, ▼ bof, ▶ adoré). */
    private View seenAsk;
    /** Moment où la carte est apparue : l'hésitation compte dans l'apprentissage. */
    private long shownAt;
    private final Set<String> trailered = new HashSet<>();
    /** Genres des dernières cartes : on varie, surtout au début (Lumen apprend plus vite). */
    private final java.util.LinkedList<Integer> recentGenres = new java.util.LinkedList<>();
    /** Mode à deux (téléphone) : null seul ; sinon le vote du téléphone pour le titre affiché. */
    static volatile SwipePanel live;

    private SwipePanel(MainActivity a) {
        this.a = a;
        key = a.prefs.tmdbKey();
        kid = a.prefs.isKidProfile();
        model = a.prefs.taste();
        have = RecoPanel.visiblePackages(a);
        mine = TmdbPolicy.installed(have);
        away.addAll(a.prefs.recoSet("seen"));
        away.addAll(a.prefs.recoSet("nope"));
        away.addAll(a.prefs.recoSet("swiped"));
    }

    static void open(MainActivity a) { open(a, true); }

    /** ask : demander d'abord Films, Séries ou les deux (sans : le dernier choix, ex. lancé depuis le téléphone). */
    static void open(MainActivity a, boolean ask) {
        if (a.prefs.tmdbKey().isEmpty()) { RecoPanel.open(a); return; } // pas de clé : À l'affiche explique comment en avoir une
        new SwipePanel(a).show(ask);
    }

    // ------------------------------------------------------------------ écran

    private void show(boolean ask) {
        root = a.openOverlay(new Runnable() { @Override public void run() { if (live == SwipePanel.this) { live = null; PhoneDuo.stop(); } } });
        live = this;
        // fond opaque : seule l'image du film se voit derrière la carte, jamais l'accueil
        View base = new View(a);
        base.setBackgroundColor(0xFF05070B);
        root.addView(base, MainActivity.match());
        backdrop = new ImageView(a);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdrop.setAlpha(0.45f);
        root.addView(backdrop, MainActivity.match());
        View shade = new View(a);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xF205070B, 0xCC05070B, 0x9905070B}));
        root.addView(shade, MainActivity.match());

        title = a.text(44, "sans-serif-light", Palette.TEXT);
        title.setText(L.t("Ciné-Match"));
        FrameLayout.LayoutParams tl = MainActivity.wrap(Gravity.TOP | Gravity.START);
        tl.leftMargin = a.u(112);
        tl.topMargin = a.u(56);
        root.addView(title, tl);
        count = a.text(26, "sans-serif-medium", Palette.TEXT_2);
        FrameLayout.LayoutParams cl = MainActivity.wrap(Gravity.TOP | Gravity.END);
        cl.rightMargin = a.u(112);
        cl.topMargin = a.u(66); // centré sur la ligne du titre
        root.addView(count, cl);

        stageBox = new FrameLayout(a);
        stageBox.setClipChildren(false);
        root.addView(stageBox, MainActivity.match());

        hint = a.text(22, "sans-serif", Palette.TEXT_2);
        hint.setText(L.t("◀ Non     ▶ Oui     ▼ Déjà vu     ▲ Bande-annonce     OK On regarde ça"));
        FrameLayout.LayoutParams hl = MainActivity.wrap(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hl.bottomMargin = a.u(48);
        root.addView(hint, hl);

        // une vue qui reçoit les touches : la carte change, la sélection reste ici
        final View keys = new View(a);
        keys.setFocusable(true);
        keys.setFocusableInTouchMode(true);
        root.addView(keys, new FrameLayout.LayoutParams(1, 1));
        keys.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int code, KeyEvent ev) { return onSwipeKey(code, ev); }
        });
        keys.requestFocus();
        stageKeys = keys;
        updateCount();
        type = a.prefs.matchType();
        if (ask) chooseType(); else start();
    }

    /** Films, Séries ou les deux : trois pastilles, le dernier choix déjà sélectionné (un seul OK pour commencer). */
    private void chooseType() {
        stageBox.removeAllViews();
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView t = a.text(46, "sans-serif-light", Palette.TEXT);
        t.setText(L.t("Ce soir, plutôt…"));
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        TextView s = a.text(26, "sans-serif", Palette.TEXT_2);
        s.setText(L.t("Un titre à la fois : ◀ non, ▶ oui, ▼ déjà vu. Lumen apprend tes goûts."));
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, a.u(12), 0, a.u(14));
        box.addView(s);
        // ce que Lumen a compris jusqu'ici (genres, époques… : les mots-clés comptent sans être affichés)
        TextView knows = a.text(22, "sans-serif-medium", 0xFFFFB3C6);
        knows.setGravity(Gravity.CENTER);
        knows.setMaxWidth(a.u(1300));
        knows.setPadding(0, 0, 0, a.u(36));
        String love = Tmdb.labels(model.summary(true, 4), null), less = Tmdb.labels(model.summary(false, 3), null);
        if (model.votes < 5) knows.setText(L.t("Plus tu votes, plus Lumen te connaît : une quinzaine de votes suffisent."));
        else knows.setText("♥  " + L.t("Lumen te connaît") + " (" + model.votes + L.t(" votes)") + (love.isEmpty() ? "" : "  ·  " + L.t("Tu aimes : ") + love)
                + (less.isEmpty() ? "" : "  ·  " + L.t("Moins : ") + less));
        box.addView(knows);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        String[][] choices = {{"movie", L.t("Films")}, {"tv", L.t("Séries")}, {"", L.t("Les deux")}};
        View focus = null;
        for (final String[] c : choices) {
            View p = pill(row, c[1], new Runnable() {
                @Override public void run() { type = c[0]; a.prefs.setMatchType(type); start(); }
            });
            if (c[0].equals(type)) focus = p;
        }
        box.addView(row);
        stageBox.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setDuel(true); // les flèches passent d'une pastille à l'autre (pas de vote)
        hint.setText(L.t("OK pour commencer"));
        if (focus != null) focus.requestFocus();
    }

    private void start() {
        setDuel(false);
        title.setText(L.t("Ciné-Match") + ("movie".equals(type) ? "  ·  " + L.t("Films") : "tv".equals(type) ? "  ·  " + L.t("Séries") : ""));
        hint.setText(L.t("◀ Non     ▶ Oui     ▼ Déjà vu     ▲ Bande-annonce     OK On regarde ça"));
        stageKeys.requestFocus();
        message(L.t("Je cherche des titres pour toi…"));
        refill(true);
    }

    private View stageKeys;

    /**
     * Pastilles à l'écran (Films / Séries, duel, gagnant) : les flèches passent de l'une à l'autre et la
     * vue des touches (invisible) ne peut plus recevoir la sélection ; sinon elle la garde pour voter.
     */
    private void setDuel(boolean on) {
        duelMode = on;
        if (stageKeys != null) stageKeys.setFocusable(!on);
    }

    private boolean onSwipeKey(int code, KeyEvent ev) {
        if (duelMode) return false;
        if (seenAsk != null) {
            // « Tu as aimé ? » : ◀ pas aimé, ▶ adoré, ▼ ou OK bof ; Retour revient à la carte
            if (ev.getAction() != KeyEvent.ACTION_UP) return code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN && code != KeyEvent.KEYCODE_VOLUME_MUTE;
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT: rateSeen(-1); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT: rateSeen(1); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: rateSeen(0); return true;
                case KeyEvent.KEYCODE_BACK: closeSeenAsk(); return true;
                case KeyEvent.KEYCODE_VOLUME_UP: case KeyEvent.KEYCODE_VOLUME_DOWN: case KeyEvent.KEYCODE_VOLUME_MUTE: return false;
                default: return true;
            }
        }
        if (code == KeyEvent.KEYCODE_BACK) return false; // Retour ferme (MainActivity)
        boolean dpad = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_UP
                || code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER;
        if (!dpad) return false;
        if (ev.getAction() != KeyEvent.ACTION_UP) return true;
        if (current == null || busyAnim) return true;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: vote(false, false); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: vote(true, false); break;
            case KeyEvent.KEYCODE_DPAD_DOWN: askSeen(); break;
            case KeyEvent.KEYCODE_DPAD_UP: trailer(current); break;
            default: watch(current); break;
        }
        return true;
    }

    private void updateCount() {
        int n = liked.size();
        count.setText((PhoneDuo.active() ? L.t("À deux") + "   ·   " : "") + (n == 0 ? "" : "♥  " + n));
    }

    private void message(String text) {
        stageBox.removeAllViews();
        TextView t = a.text(28, "sans-serif-light", Palette.TEXT_2);
        t.setText(text);
        t.setGravity(Gravity.CENTER);
        stageBox.addView(t, new FrameLayout.LayoutParams(a.u(900), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    // ------------------------------------------------------------------ réservoir de candidats

    private void refill(final boolean showWhenReady) {
        if (loading) return;
        loading = true;
        final int p = page++;
        final List<String> genres = model.topGenres(3);
        final List<String> seeds = new ArrayList<>(a.prefs.recoSet("likes"));
        java.util.Collections.reverse(seeds);
        io.execute(new Runnable() {
            @Override public void run() {
                List<Tmdb.Title> got = new ArrayList<>();
                List<String[]> where = new ArrayList<>(mine);
                if (where.isEmpty()) where.add(null); // pas d'appli connue : partout
                try {
                    if (kid) got.addAll(Tmdb.discoverMine(key, type, Tmdb.POPULAR, mine, "enfants"));
                    else {
                        for (String[] pr : where) {
                            for (String ty : type.isEmpty() ? new String[]{"movie", "tv"} : new String[]{type}) {
                                try { got.addAll(Tmdb.discoverPage(key, ty, pr, "", p, "popularity.desc")); } catch (Exception ignored) { }
                                try { got.addAll(Tmdb.discoverPage(key, ty, pr, "", p, "vote_average.desc")); } catch (Exception ignored) { }
                                if (!genres.isEmpty()) {
                                    try { got.addAll(Tmdb.discoverPage(key, ty, pr, android.text.TextUtils.join("|", genres), p, "popularity.desc")); } catch (Exception ignored) { }
                                }
                            }
                        }
                        // proches de ce que tu aimes (les plus récents d'abord)
                        for (int i = 0; i < seeds.size() && i < 3; i++) {
                            String[] s = seeds.get((i + p - 1) % seeds.size()).split(":");
                            Tmdb.Title t = new Tmdb.Title();
                            t.type = s[0];
                            t.id = s[1];
                            try { got.addAll(Tmdb.similar(key, t)); } catch (Exception ignored) { }
                        }
                    }
                } catch (Exception ignored) { }
                final List<Tmdb.Title> add = new ArrayList<>();
                Set<String> ids = new HashSet<>();
                for (Tmdb.Title t : pool) ids.add(t.type + ":" + t.id);
                for (Tmdb.Title t : got) {
                    String id = t.type + ":" + t.id;
                    if (away.contains(id) || shown.contains(id) || !ids.add(id) || t.poster.isEmpty()) continue;
                    if (!type.isEmpty() && !type.equals(t.type)) continue; // les titres proches peuvent être de l'autre type
                    add.add(t);
                }
                a.h.post(new Runnable() {
                    @Override public void run() {
                        loading = false;
                        pool.addAll(add);
                        if (showWhenReady && current == null) next();
                    }
                });
            }
        });
    }

    /** Titre suivant : le mieux noté selon tes goûts, avec un peu d'exploration. */
    private void next() {
        if (pool.isEmpty()) {
            if (!loading && page > 6) { message(L.t("Plus rien à proposer pour l'instant · essaie « À l'affiche »")); current = null; return; }
            message(L.t("Je cherche d'autres titres…"));
            current = null;
            refill(true);
            return;
        }
        List<Double> scores = new ArrayList<>();
        // varier les genres : au début surtout, deux cartes de suite du même genre apprennent peu
        double same = model.votes < 12 ? 0.9 : 0.3;
        for (Tmdb.Title t : pool) {
            double sc = model.score(Tmdb.traits(null, t, false, t.provider != null || mine.isEmpty()));
            if (t.genreIds.length > 0 && recentGenres.contains(t.genreIds[0])) sc -= same;
            scores.add(sc);
        }
        int i = TasteModel.pick(scores, rnd);
        current = pool.remove(i);
        shown.add(current.type + ":" + current.id);
        if (current.genreIds.length > 0) { recentGenres.addFirst(current.genreIds[0]); while (recentGenres.size() > 2) recentGenres.removeLast(); }
        showCard(current);
        PhoneDuo.card(current, null);
        if (pool.size() < POOL_LOW) refill(false);
        // traits complets (mots-clés, acteurs…) pour apprendre de ton vote
        final Tmdb.Title t = current;
        io.execute(new Runnable() {
            @Override public void run() {
                final TasteModel.Traits tr = Tmdb.traits(key, t, true, t.provider != null);
                a.h.post(new Runnable() {
                    @Override public void run() {
                        fullTraits.put(t.type + ":" + t.id, tr);
                        if (current == t) showReason(tr);
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------------ carte

    private void showCard(final Tmdb.Title t) {
        stageBox.removeAllViews();
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setClipChildren(false);
        final ImageView poster = new ImageView(a);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setBackgroundColor(0x22FFFFFF);
        final float r = a.u(Radius.CARD);
        poster.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); }
        });
        poster.setClipToOutline(true);
        poster.setElevation(a.u(30));
        card.addView(poster, new LinearLayout.LayoutParams(a.u(420), a.u(630)));
        LinearLayout info = new LinearLayout(a);
        info.setOrientation(LinearLayout.VERTICAL);
        TextView name = a.text(54, "sans-serif-light", Palette.TEXT);
        name.setText(t.name);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(name);
        TextView meta = a.text(22, "sans-serif-medium", Palette.TEXT_2);
        meta.setText(RecoPanel.meta(t));
        meta.setPadding(0, a.u(14), 0, a.u(10));
        info.addView(meta);
        final TextView facts = a.text(22, "sans-serif", Palette.TEXT_2);
        info.addView(facts);
        TextView over = a.text(24, "sans-serif-light", Palette.TEXT);
        over.setText(t.overview);
        over.setMaxLines(5);
        over.setEllipsize(TextUtils.TruncateAt.END);
        over.setLineSpacing(a.u(6), 1f);
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ol.topMargin = a.u(18);
        info.addView(over, ol);
        final TextView where = a.text(24, "sans-serif-medium", Palette.TEXT);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wl.topMargin = a.u(26);
        info.addView(where, wl);
        if (t.provider != null) where.setText(L.t("Sur ") + t.provider[2]);
        // « Parce que tu aimes … » : rempli quand les traits complets arrivent (voir showReason)
        reason = a.text(22, "sans-serif-medium", 0xFFFFB3C6);
        reason.setMaxLines(2);
        reason.setEllipsize(TextUtils.TruncateAt.END);
        reason.setVisibility(View.GONE);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = a.u(14);
        info.addView(reason, rl);
        TasteModel.Traits known = fullTraits.get(t.type + ":" + t.id);
        if (known != null) showReason(known);
        shownAt = android.os.SystemClock.uptimeMillis();
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(a.u(820), ViewGroup.LayoutParams.WRAP_CONTENT);
        il.leftMargin = a.u(64);
        card.addView(info, il);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        cl.topMargin = a.u(10);
        stageBox.addView(card, cl);
        stage = card;
        card.setAlpha(0f);
        card.setScaleX(0.94f);
        card.setScaleY(0.94f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(new DecelerateInterpolator(2f)).start();
        img.execute(new Runnable() {
            @Override public void run() {
                final Bitmap p = Tmdb.poster(t.poster, 500);
                final Bitmap b = Tmdb.poster(t.backdrop, 780);
                a.h.post(new Runnable() {
                    @Override public void run() {
                        if (current != t) return;
                        if (p != null) poster.setImageBitmap(p);
                        if (b != null) backdrop.setImageBitmap(b);
                    }
                });
            }
        });
        io.execute(new Runnable() {
            @Override public void run() {
                Tmdb.Details d = null;
                List<String[]> ps = null;
                try { d = Tmdb.details(key, t); } catch (Exception ignored) { }
                if (t.provider == null) try { ps = Tmdb.providersOf(key, t); } catch (Exception ignored) { }
                final Tmdb.Details det = d;
                final List<String[]> provs = ps;
                a.h.post(new Runnable() {
                    @Override public void run() {
                        if (current != t) return;
                        if (det != null) facts.setText(RecoPanel.factsLine(det, t));
                        if (provs != null) for (String[] p : provs) if (have.contains(p[0])) { t.provider = p; where.setText(L.t("Sur ") + p[2]); break; }
                        if (t.provider == null) where.setText(L.t("Pas sur tes applis"));
                        if (live == SwipePanel.this) PhoneDuo.card(t, det);
                    }
                });
            }
        });
    }

    /** La preuve que Lumen apprend : les goûts qui ont fait choisir ce titre. */
    private void showReason(TasteModel.Traits tr) {
        if (reason == null) return;
        String why = Tmdb.labels(model.reasons(tr, 3), tr.names);
        if (why.isEmpty()) { reason.setVisibility(View.GONE); return; }
        reason.setText("♥  " + L.t("Parce que tu aimes : ") + why);
        reason.setAlpha(0f);
        reason.setVisibility(View.VISIBLE);
        reason.animate().alpha(1f).setDuration(Motion.MEDIUM).start();
    }

    // ------------------------------------------------------------------ votes

    /** Oui ou non (fromPhone : vote de la deuxième personne, en mode à deux). */
    void vote(final boolean yes, boolean fromPhone) {
        if (current == null || busyAnim) return;
        final Tmdb.Title t = current;
        if (seenAsk != null) closeSeenAsk();
        if (PhoneDuo.active() && !fromPhone) { PhoneDuo.tvVote(this, yes); return; } // à deux : on attend l'autre vote
        final String id = t.type + ":" + t.id;
        TasteModel.Traits tr = fullTraits.containsKey(id) ? fullTraits.get(id) : Tmdb.traits(null, t, false, t.provider != null);
        // seul devant la TV, l'hésitation compte (à deux, le temps d'attente de l'autre ne dit rien)
        double k = PhoneDuo.active() ? 1 : TasteModel.hesitation(yes, android.os.SystemClock.uptimeMillis() - shownAt);
        if (yes) { model.rate(tr, TasteModel.LIKE * k); liked.add(t); likesSinceDuel++; addTo("likes", id); }
        else { model.rate(tr, TasteModel.NOPE * k); addTo("swiped", id); }
        a.prefs.setTaste(model);
        updateCount();
        Sounds.get(a).tick();
        animateOut(yes, new Runnable() {
            @Override public void run() {
                if (yes && likesSinceDuel >= DUEL_AFTER && liked.size() >= 2) { likesSinceDuel = 0; askDuel(); }
                else next();
            }
        });
    }

    /** À deux : tous les deux ont dit oui. */
    void match() {
        final Tmdb.Title t = current;
        if (t == null) return;
        vote(true, true);
        a.showNotice("♥  " + L.t("Match ! ") + t.name, 4000);
    }

    /** ▼ Déjà vu : une vraie catégorie. « Tu as aimé ? » : c'est ce qui en dit le plus sur tes goûts. */
    private void askSeen() {
        if (current == null || stage == null) return;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(a.u(56), a.u(36), a.u(56), a.u(40));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.CARD));
        bg.setColor(0xF0101620);
        bg.setStroke(Math.max(1, a.u(2)), SEEN);
        box.setBackground(bg);
        box.setElevation(a.u(40));
        TextView stamp = stamp(L.t("DÉJÀ VU"), SEEN);
        box.addView(stamp, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView q = a.text(40, "sans-serif-light", Palette.TEXT);
        q.setText(L.t("Tu as aimé ?"));
        q.setPadding(0, a.u(24), 0, a.u(28));
        box.addView(q);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        choice(row, "◀", L.t("Pas aimé"));
        choice(row, "▼", L.t("Bof"));
        choice(row, "▶", L.t("Adoré"));
        box.addView(row);
        stageBox.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        box.setAlpha(0f);
        box.setScaleX(0.9f);
        box.setScaleY(0.9f);
        box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(new DecelerateInterpolator(2f)).start();
        stage.animate().alpha(0.35f).setDuration(220).start();
        seenAsk = box;
        hint.setText(L.t("◀ Pas aimé     ▼ Bof     ▶ Adoré     Retour : revenir à la carte"));
    }

    private static final int SEEN = 0xFF4C8DFF;

    private void choice(LinearLayout row, String key, String label) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView k = a.text(34, "sans-serif-medium", Palette.TEXT);
        k.setText(key);
        c.addView(k);
        TextView l = a.text(22, "sans-serif-medium", Palette.TEXT_2);
        l.setText(label);
        l.setPadding(0, a.u(6), 0, 0);
        c.addView(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.u(170), ViewGroup.LayoutParams.WRAP_CONTENT);
        row.addView(c, lp);
    }

    private void closeSeenAsk() {
        if (seenAsk == null) return;
        stageBox.removeView(seenAsk);
        seenAsk = null;
        if (stage != null) stage.animate().alpha(1f).setDuration(160).start();
        hint.setText(L.t("◀ Non     ▶ Oui     ▼ Déjà vu     ▲ Bande-annonce     OK On regarde ça"));
    }

    /** -1 pas aimé, 0 bof, 1 adoré : appris plus fort qu'un oui ou un non (tu l'as vraiment vu). */
    private void rateSeen(int r) {
        final Tmdb.Title t = current;
        if (t == null) return;
        closeSeenAsk();
        String id = t.type + ":" + t.id;
        addTo("seen", id);
        TasteModel.Traits tr = fullTraits.containsKey(id) ? fullTraits.get(id) : Tmdb.traits(null, t, false, t.provider != null);
        if (r > 0) { model.rate(tr, TasteModel.LOVED); addTo("likes", id); } // et ses titres proches viendront
        else if (r < 0) model.rate(tr, TasteModel.DISLIKED);
        if (r != 0) a.prefs.setTaste(model);
        Sounds.get(a).tick();
        animateOut(0, r > 0 ? L.t("DÉJÀ VU ♥") : L.t("DÉJÀ VU"), SEEN, new Runnable() { @Override public void run() { next(); } });
    }

    private void addTo(String which, String id) {
        Set<String> s = new java.util.LinkedHashSet<>(a.prefs.recoSet(which));
        s.remove(id);
        s.add(id);
        // « swiped » ne garde que les 300 derniers « non » : ils pourront revenir un jour
        while ("swiped".equals(which) && s.size() > 280) s.remove(s.iterator().next());
        a.prefs.setRecoSet(which, s);
    }

    private void animateOut(boolean right, final Runnable then) {
        animateOut(right ? 1 : -1, right ? L.t("OUI ♥") : L.t("NON"), right ? 0xFF2FA36B : 0xFFE0534A, then);
    }

    private TextView stamp(String text, int color) {
        TextView stamp = a.text(40, "sans-serif-medium", 0xFFFFFFFF);
        stamp.setText(text);
        stamp.setPadding(a.u(26), a.u(10), a.u(26), a.u(12));
        GradientDrawable sb = new GradientDrawable();
        sb.setCornerRadius(a.u(Radius.PILL));
        sb.setColor(color);
        stamp.setBackground(sb);
        return stamp;
    }

    /** La carte part à gauche (dir -1, non), à droite (1, oui) ou vers le bas (0, déjà vu), avec son tampon. */
    private void animateOut(int dir, String text, int color, final Runnable then) {
        if (stage == null) { then.run(); return; }
        busyAnim = true;
        final View s = stage;
        TextView stamp = stamp(text, color);
        FrameLayout.LayoutParams stl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        stageBox.addView(stamp, stl);
        stamp.setRotation(dir * -8);
        s.animate().translationX(dir * a.u(1400)).translationY(dir == 0 ? a.u(900) : 0).rotation(dir * 10).alpha(0f).setDuration(320)
                .setInterpolator(new android.view.animation.AccelerateInterpolator(1.4f)).withEndAction(new Runnable() {
                    @Override public void run() { busyAnim = false; then.run(); }
                }).start();
        stamp.animate().alpha(0f).setStartDelay(160).setDuration(200).start();
    }

    private void watch(Tmdb.Title t) {
        if (t.provider != null && have.contains(t.provider[0])) {
            addTo("likes", t.type + ":" + t.id);
            model.like(fullTraits.containsKey(t.type + ":" + t.id) ? fullTraits.get(t.type + ":" + t.id) : Tmdb.traits(null, t, false, true));
            a.prefs.setTaste(model);
            a.prefs.addRecoHistory(t.type + ":" + t.id);
            RecoPanel.openIn(a, t.provider, t.name);
        } else a.showNotice(L.t("Pas sur tes applis · ▶ pour le garder, ◀ pour passer"));
    }

    private void trailer(final Tmdb.Title t) {
        // regarder la bande-annonce : un petit signe d'intérêt (une fois par titre)
        String id = t.type + ":" + t.id;
        if (trailered.add(id)) {
            model.rate(fullTraits.containsKey(id) ? fullTraits.get(id) : Tmdb.traits(null, t, false, t.provider != null), TasteModel.TRAILER);
            a.prefs.setTaste(model);
        }
        io.execute(new Runnable() {
            @Override public void run() {
                final String k = Tmdb.trailer(key, t);
                a.h.post(new Runnable() {
                    @Override public void run() { if (k != null) RecoPanel.playTrailer(a, k); else a.showNotice(L.t("Pas de bande-annonce pour ce titre")); }
                });
            }
        });
    }

    // ------------------------------------------------------------------ duel

    private void askDuel() {
        stageBox.removeAllViews();
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView t = a.text(46, "sans-serif-light", Palette.TEXT);
        t.setText(liked.size() + L.t(" coups de cœur !"));
        box.addView(t);
        TextView s = a.text(26, "sans-serif", Palette.TEXT_2);
        s.setText(L.t("On choisit celui de ce soir, en duel ?"));
        s.setPadding(0, a.u(12), 0, a.u(36));
        box.addView(s);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        final View duel = pill(row, L.t("Le duel"), new Runnable() { @Override public void run() { duel(new ArrayList<>(liked)); } });
        pill(row, L.t("Continuer"), new Runnable() { @Override public void run() { setDuel(false); stageKeys.requestFocus(); next(); } });
        box.addView(row);
        stageBox.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setDuel(true);
        hint.setText("");
        duel.requestFocus();
    }

    /** Deux affiches côte à côte : ◀ garde celle de gauche, ▶ celle de droite ; la gagnante affronte la suivante. */
    private void duel(final List<Tmdb.Title> left) {
        setDuel(true);
        if (left.size() == 1) { winner(left.get(0)); return; }
        stageBox.removeAllViews();
        final Tmdb.Title x = left.get(0), y = left.get(1);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        row.setClipChildren(false);
        final View vx = duelCard(row, x, new Runnable() { @Override public void run() { left.remove(y); duel(left); } });
        TextView vs = a.text(40, "sans-serif-thin", Palette.TEXT_2);
        vs.setText(L.t("ou"));
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vl.leftMargin = vl.rightMargin = a.u(56);
        row.addView(vs, vl);
        duelCard(row, y, new Runnable() { @Override public void run() { left.remove(x); duel(left); } });
        stageBox.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        hint.setText(L.t("◀ ▶ choisir     OK garder     ") + (left.size() - 1) + L.t(" duel(s) restant(s)"));
        vx.requestFocus();
    }

    private View duelCard(LinearLayout row, final Tmdb.Title t, final Runnable pick) {
        final LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setFocusable(true);
        c.setClickable(true);
        c.setSoundEffectsEnabled(false);
        final ImageView p = new ImageView(a);
        p.setScaleType(ImageView.ScaleType.CENTER_CROP);
        final float r = a.u(Radius.CARD);
        p.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); }
        });
        p.setClipToOutline(true);
        p.setBackgroundColor(0x22FFFFFF);
        c.addView(p, new LinearLayout.LayoutParams(a.u(360), a.u(540)));
        TextView n = a.text(28, "sans-serif-light", Palette.TEXT);
        n.setText(t.name);
        n.setMaxLines(2);
        n.setGravity(Gravity.CENTER);
        n.setPadding(0, a.u(16), 0, 0);
        c.addView(n, new LinearLayout.LayoutParams(a.u(380), ViewGroup.LayoutParams.WRAP_CONTENT));
        img.execute(new Runnable() {
            @Override public void run() {
                final Bitmap b = Tmdb.poster(t.poster, 500);
                if (b != null) a.h.post(new Runnable() { @Override public void run() { p.setImageBitmap(b); } });
            }
        });
        c.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                if (f) Sounds.get(a).tick();
                c.animate().scaleX(f ? 1.07f : 0.94f).scaleY(f ? 1.07f : 0.94f).alpha(f ? 1f : 0.7f).setDuration(Motion.FAST).start();
                p.setForeground(f ? CheckCell.ring(a, r) : null);
            }
        });
        c.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Sounds.get(a).tock(); pick.run(); } });
        c.setScaleX(0.94f);
        c.setScaleY(0.94f);
        c.setAlpha(0.7f);
        row.addView(c);
        return c;
    }

    private void winner(final Tmdb.Title t) {
        stageBox.removeAllViews();
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView h = a.text(26, "sans-serif-medium", Palette.TEXT_2);
        h.setText(L.t("CE SOIR"));
        h.setLetterSpacing(0.2f);
        box.addView(h);
        final ImageView p = new ImageView(a);
        p.setScaleType(ImageView.ScaleType.CENTER_CROP);
        final float r = a.u(Radius.CARD);
        p.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); }
        });
        p.setClipToOutline(true);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(a.u(320), a.u(480));
        pl.topMargin = a.u(16);
        box.addView(p, pl);
        TextView n = a.text(40, "sans-serif-light", Palette.TEXT);
        n.setText(t.name);
        n.setGravity(Gravity.CENTER);
        n.setPadding(0, a.u(18), 0, a.u(24));
        box.addView(n);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        View go = pill(row, t.provider != null ? L.t("Regarder sur ") + t.provider[2] : L.t("Chercher sur la TV"), new Runnable() {
            @Override public void run() { watchOrSearch(t); }
        });
        pill(row, L.t("Bande-annonce"), new Runnable() { @Override public void run() { trailer(t); } });
        pill(row, L.t("Rejouer"), new Runnable() {
            @Override public void run() { setDuel(false); liked.clear(); updateCount(); hint.setText(L.t("◀ Non     ▶ Oui     ▼ Déjà vu     ▲ Bande-annonce     OK On regarde ça")); stageKeys.requestFocus(); next(); }
        });
        box.addView(row);
        stageBox.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        hint.setText("");
        go.requestFocus();
        img.execute(new Runnable() {
            @Override public void run() {
                final Bitmap b = Tmdb.poster(t.poster, 500);
                final Bitmap bd = Tmdb.poster(t.backdrop, 780);
                a.h.post(new Runnable() { @Override public void run() { if (b != null) p.setImageBitmap(b); if (bd != null) backdrop.setImageBitmap(bd); } });
            }
        });
        if (live == this) PhoneDuo.winner(t);
    }

    private void watchOrSearch(Tmdb.Title t) {
        a.prefs.addRecoHistory(t.type + ":" + t.id);
        if (t.provider != null && have.contains(t.provider[0])) RecoPanel.openIn(a, t.provider, t.name);
        else RecoPanel.globalSearchTitle(a, t.name);
    }

    private View pill(LinearLayout row, String text, final Runnable click) {
        final TextView b = a.text(24, "sans-serif-medium", Palette.TEXT);
        b.setText(text);
        b.setFocusable(true);
        b.setClickable(true);
        b.setSoundEffectsEnabled(false);
        b.setPadding(a.u(34), a.u(16), a.u(34), a.u(18));
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.PILL));
        bg.setColor(0x1FFFFFFF);
        b.setBackground(bg);
        b.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                if (f) Sounds.get(a).tick();
                bg.setColor(f ? Palette.SELECTED : 0x1FFFFFFF);
                b.setTextColor(f ? Palette.ON_SELECTED : Palette.TEXT);
            }
        });
        b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Sounds.get(a).tock(); click.run(); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = lp.rightMargin = a.u(10);
        row.addView(b, lp);
        return b;
    }

    /** À deux : qui a déjà voté pour le titre affiché. */
    void duoWaiting(boolean tvVoted, boolean phoneVoted) {
        count.setText(L.t("À deux") + "   ·   " + L.t("TV ") + (tvVoted ? "✓" : "…") + "   ·   " + L.t("Téléphone ") + (phoneVoted ? "✓" : "…"));
    }

    /** Titre affiché (mode à deux). */
    Tmdb.Title current() { return current; }
}
