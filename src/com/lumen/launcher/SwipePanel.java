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

import org.json.JSONArray;
import org.json.JSONObject;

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
 * Ciné-Match : d'abord Films, Séries ou les deux (le dernier choix est présélectionné). Les deux
 * premières minutes, trois affiches à la fois (OK ♥ celle-là, ▼ aucune) ; ensuite un titre à la fois,
 * en grand : ◀ pas ce soir (maintenu : jamais), ▶ oui, ▼ déjà vu, ▲ bande-annonce, OK « on regarde ça ».
 * Chaque vote apprend tes goûts (TasteModel) et choisit le titre suivant parmi un réservoir varié et
 * bien noté (populaires et mieux notés sur tes applis, proches de ce que tu aimes, tes genres
 * préférés), gardé d'une fois à l'autre et préparé d'avance le soir. Après quelques « oui », un duel
 * entre tes coups de cœur désigne celui de ce soir ; ceux qui restent seront là la prochaine fois.
 * À deux (téléphone), chacun son paquet : un oui de l'un passe en tête chez l'autre, deux oui font un match.
 */
final class SwipePanel {
    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private static final ExecutorService img = Executors.newFixedThreadPool(2);
    /** 3 « oui » : on passe au duel ; à 4 minutes, Lumen fait choisir (le but : un film en 5 minutes). */
    private static final int DUEL_AFTER = 3, POOL_LOW = 12;
    private static final long GOAL_MS = 4 * 60_000L, GOAL_SHOWN_MIN = 5;
    /** Début de la séance (0 : pas encore commencée) ; en séance de cartes ; choisir dès que le réservoir est prêt. */
    private long sessionStart;
    private boolean swiping, pickWhenReady;
    /** Type du préchargement (lancé dès l'ouverture, pendant l'écran de départ). */
    private String prefetchType;
    /** Ce soir : genres refusés ou aimés pendant cette séance (Lumen s'adapte tout de suite, sans attendre d'apprendre). */
    private final Map<Integer, Integer> sesNo = new HashMap<>(), sesYes = new HashMap<>();
    /** Trois affiches à la fois (début de séance) : les titres, celle qui est sélectionnée, leurs vues. */
    private List<Tmdb.Title> trio;
    private int trioAt;
    private final List<View> trioViews = new ArrayList<>();
    private TextView trioName, trioMeta, trioFacts, trioOver, trioWhere;
    /** Fiches (durée, classification, acteurs) déjà demandées, par « type:id ». */
    private final Map<String, Tmdb.Details> dets = new HashMap<>();
    /** Tous les titres montrés ce soir, par « type:id » (à deux, un oui de l'un est montré à l'autre). */
    private final Map<String, Tmdb.Title> byId = new HashMap<>();
    /** Coups de cœur : depuis quand (ils restent quelques jours s'ils ne sont pas regardés). */
    private final Map<String, Long> heartAt = new HashMap<>();
    /** À deux : chacun son paquet ; le titre affiché sur le téléphone. */
    private DuoDeck deck;
    private Tmdb.Title phoneCard;
    /** Duel à deux : choix de la TV et du téléphone (-1 : pas encore), titres de la manche. */
    private int duelTv = -1, duelPhone = -1;
    private List<Tmdb.Title> duelLeft;
    private Tmdb.Title duelX, duelY;
    /** Note minimale assouplie : rien de bien noté sur tes applis pour cette envie. */
    private boolean relaxed;
    /** Préparation en coulisses (le soir, sans écran) : le réservoir est seulement enregistré. */
    private boolean headless;
    private static long lastWarm;

    private final MainActivity a;
    private final String key;
    private final boolean kid;
    private TasteModel model;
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
    /** Envie du soir (RecoMoods : « rire »…), « surprise » ou « » : oriente la soirée sans changer les goûts. */
    private String mood = "";
    /** Moment de la journée (TasteModel.context) : les goûts selon le moment. */
    private final String ctx;
    /** À deux avec un autre profil : ses goûts comptent autant, et le téléphone les fait apprendre. */
    private int partner = -1;
    private TasteModel partnerModel;
    /** Titres trouvés sur tes applis sans savoir laquelle (recherches par thème ou par personne). */
    private final Set<String> onMine = new HashSet<>();
    /** « Faisons connaissance » : titres très connus à noter (déjà vus ou non). */
    private List<Tmdb.Title> calib;
    private int calibAt;
    private static final int CALIB = 12;
    // ouverture réglée d'avance (la voix : « trouve-moi une comédie courte »)
    private static String presetType, presetMood;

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
        java.util.Calendar c = java.util.Calendar.getInstance();
        ctx = TasteModel.context(c.get(java.util.Calendar.DAY_OF_WEEK), c.get(java.util.Calendar.HOUR_OF_DAY));
    }

    /** « Trouve-moi une comédie courte » : Ciné-Match commence directement, réglé ainsi. */
    static void openWith(MainActivity a, String type, String mood) {
        presetType = type == null ? "" : type;
        presetMood = mood == null ? "" : mood;
        open(a, false);
    }

    static void open(MainActivity a) { open(a, true); }

    /** ask : demander d'abord Films, Séries ou les deux (sans : le dernier choix, ex. lancé depuis le téléphone). */
    static void open(MainActivity a, boolean ask) {
        if (a.prefs.tmdbKey().isEmpty()) { RecoPanel.open(a); return; } // pas de clé : À l'affiche explique comment en avoir une
        new SwipePanel(a).show(ask);
    }

    // ------------------------------------------------------------------ écran

    private void show(boolean ask) {
        root = a.openOverlay(new Runnable() {
            @Override public void run() {
                savePool(); // la prochaine fois, Ciné-Match repart d'ici : première carte immédiate
                if (live == SwipePanel.this) { live = null; PhoneDuo.stop(); }
            }
        });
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
        hint.setText(cardHint());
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
        if (presetType != null) { type = presetType; mood = presetMood; presetType = presetMood = null; }
        if (PhoneDuo.on()) deck = new DuoDeck();
        // les titres se chargent déjà pendant l'écran de départ : la première carte arrive aussitôt
        // (ceux de la dernière fois, ou préparés ce soir en coulisses, s'il y en a)
        prefetchType = type;
        if (mood.isEmpty() && !loadPool()) refill(false);
        if (!ask && PhoneDuo.on() && a.prefs.hasProfiles())
            askPartner(new Runnable() { @Override public void run() { start(); } }); // à deux : avec quel profil ?
        else if (ask) chooseType(); else start();
    }

    /**
     * L'écran de départ : ce que Lumen a compris de toi, l'envie du soir (facultative), puis Films,
     * Séries ou les deux (le dernier choix déjà sélectionné : un seul OK pour commencer). Dessous :
     * Mes goûts, et « Faisons connaissance » (12 titres connus à noter).
     */
    private void chooseType() {
        stageBox.removeAllViews();
        backAction = null;
        swiping = false;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView t = a.text(46, "sans-serif-light", Palette.TEXT);
        t.setText(L.t("Ce soir, plutôt…"));
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        TextView s = a.text(24, "sans-serif", Palette.TEXT_2);
        s.setText(L.t("Ton film en 5 minutes : d'abord trois affiches à la fois, OK pour ton coup de cœur. Au 3ᵉ, le duel désigne celui de ce soir."));
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, a.u(12), 0, a.u(12));
        box.addView(s);
        // ce que Lumen a compris jusqu'ici (genres, époques, réalisateurs… : les mots-clés comptent sans être affichés)
        TextView knows = a.text(22, "sans-serif-medium", 0xFFFFB3C6);
        knows.setGravity(Gravity.CENTER);
        knows.setMaxWidth(a.u(1400));
        knows.setPadding(0, 0, 0, a.u(34));
        String love = Tmdb.labels(model.summary(true, 4), model.names()), less = Tmdb.labels(model.summary(false, 3), model.names());
        if (model.votes < 5) knows.setText(L.t("Plus tu votes, plus Lumen te connaît : une quinzaine de votes suffisent."));
        else knows.setText("♥  " + L.t("Lumen te connaît") + " (" + model.votes + L.t(" votes)") + (love.isEmpty() ? "" : "  ·  " + L.t("Tu aimes : ") + love)
                + (less.isEmpty() ? "" : "  ·  " + L.t("Moins : ") + less));
        box.addView(knows);
        // l'envie du soir : facultative, elle oriente seulement cette séance
        if (!kid) {
            TextView el = a.text(17, "sans-serif-medium", Palette.TEXT_3);
            el.setLetterSpacing(0.18f);
            el.setText(L.t("ENVIE"));
            el.setPadding(0, 0, 0, a.u(12));
            box.addView(el);
            LinearLayout moods = new LinearLayout(a);
            moods.setGravity(Gravity.CENTER);
            final List<TextView> mv = new ArrayList<>();
            String[][] ms = {{"", L.t("Peu importe")}, {"rire", L.t("Rire")}, {"frissons", L.t("Frissons")}, {"emotion", L.t("Émotion")},
                    {"action", L.t("Action")}, {"court", L.t("Court")}, {"nouveau", L.t("Nouveau")}, {"surprise", L.t("Surprends-moi")}};
            for (final String[] m : ms) {
                final TextView c = chip(moods, m[1], m[0].equals(mood));
                c.setTag(m[0]);
                mv.add(c);
                c.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Sounds.get(a).tock();
                        mood = m[0];
                        for (TextView x : mv) styleChip(x, x.getTag().equals(mood), x.isFocused());
                    }
                });
            }
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ml.bottomMargin = a.u(30);
            box.addView(moods, ml);
        }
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
        LinearLayout more = new LinearLayout(a);
        more.setGravity(Gravity.CENTER);
        small(more, L.t("Choisis pour moi"), new Runnable() { @Override public void run() { updateTitle(); chooseForMe(); } });
        small(more, L.t("Mes goûts"), new Runnable() { @Override public void run() { myTastes(); } });
        if (!kid) small(more, a.prefs.matchCalibrated() ? L.t("Refaire connaissance") : L.t("Faisons connaissance"), new Runnable() {
            @Override public void run() { calibrate(); }
        });
        LinearLayout.LayoutParams mo = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mo.topMargin = a.u(30);
        box.addView(more, mo);
        stageBox.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setDuel(true); // les flèches passent d'une pastille à l'autre (pas de vote)
        hint.setText(kid ? L.t("OK pour commencer") : L.t("▲ une envie     OK pour commencer     ▼ Mes goûts"));
        if (focus != null) focus.requestFocus();
    }

    private void start() {
        backAction = null;
        setDuel(false);
        updateTitle();
        if (!type.equals(prefetchType) || !mood.isEmpty()) { resetPool(); prefetchType = null; } // autre choix que le préchargement
        // la première fois : quelques titres connus à noter, pour que les conseils soient bons tout de suite
        if (!kid && !PhoneDuo.active() && !a.prefs.matchCalibrated() && model.votes < 8) { calibrate(); return; }
        beginSwiping();
    }

    /** La séance de cartes commence : l'horloge des 5 minutes part. */
    private void beginSwiping() {
        hint.setText(cardHint());
        stageKeys.requestFocus();
        swiping = true;
        sessionStart = android.os.SystemClock.uptimeMillis();
        // les coups de cœur de la dernière fois, pas encore regardés : le duel est possible tout de suite
        int back = restoreHearts();
        if (back > 0) a.showNotice("♥  " + (back == 1 ? L.t("Ton coup de cœur de la dernière fois est encore là") : back + L.t(" coups de cœur de la dernière fois sont encore là")), 3500);
        updateCount();
        if (duo()) phoneNext();
        if (!pool.isEmpty()) { next(); return; }
        message(L.t("Je cherche des titres pour toi…"));
        refill(true);
    }

    private long elapsed() { return sessionStart > 0 ? android.os.SystemClock.uptimeMillis() - sessionStart : -1; }

    /** À deux, pour de vrai : le téléphone est là et chacun a son paquet. */
    private boolean duo() { return deck != null && PhoneDuo.active(); }

    private static String cardHint() { return L.t("◀ Pas ce soir (maintenu : jamais)     ▶ Oui     ▼ Déjà vu     ▲ Bande-annonce     OK On regarde ça"); }

    /** « Ciné-Match · Films · Rire · avec Marie » : ce qui règle la séance. */
    private void updateTitle() {
        String[] m = RecoMoods.find(mood);
        title.setText(L.t("Ciné-Match") + ("movie".equals(type) ? "  ·  " + L.t("Films") : "tv".equals(type) ? "  ·  " + L.t("Séries") : "")
                + ("surprise".equals(mood) ? "  ·  " + L.t("Surprends-moi") : m != null && !mood.isEmpty() ? "  ·  " + L.t(m[1]) : "")
                + (partnerName != null ? "  ·  " + L.t("avec ") + partnerName : ""));
    }

    private String partnerName;

    /** Retour depuis le duel ou le titre de ce soir : on continue à chercher (2 minutes de plus si l'heure était passée). */
    private final Runnable keepLooking = new Runnable() {
        @Override public void run() {
            setDuel(false);
            swiping = true;
            long now = android.os.SystemClock.uptimeMillis();
            if (now - sessionStart >= GOAL_MS - 30_000L) sessionStart = now - GOAL_MS + 120_000L;
            hint.setText(cardHint());
            stageKeys.requestFocus();
            current = null;
            if (duo()) { PhoneDuo.duelDone(); phoneCard = null; phoneNext(); }
            next();
        }
    };

    /** L'heure est venue : le duel entre tes coups de cœur, ton seul coup de cœur, ou le choix de Lumen. */
    private void decide() {
        swiping = false;
        trio = null;
        List<Tmdb.Title> cands = new ArrayList<>(liked);
        // à deux sans assez de matchs : les titres qui ont plu à l'un des deux, les mieux notés pour les deux
        if (duo() && cands.size() < 2) {
            List<Tmdb.Title> singles = new ArrayList<>();
            for (String id : deck.singles()) { Tmdb.Title t = byId.get(id); if (t != null && !cands.contains(t)) singles.add(t); }
            while (cands.size() < 3 && !singles.isEmpty()) {
                int best = 0;
                for (int k = 1; k < singles.size(); k++) if (scoreOf(singles.get(k), false) > scoreOf(singles.get(best), false)) best = k;
                cands.add(singles.remove(best));
            }
        }
        if (cands.size() >= 2) {
            a.showNotice(L.t("C'est l'heure de choisir !"), 2500);
            duel(cands);
        } else if (cands.size() == 1) winner(cands.get(0));
        else chooseForMeNow();
    }

    /** « Choisis pour moi » : le titre que Lumen te conseille le plus, tout de suite. */
    private void chooseForMe() {
        swiping = false;
        if (!pool.isEmpty() && !loading) { chooseForMeNow(); return; }
        setDuel(false);
        stageKeys.requestFocus();
        message(L.t("Je cherche le meilleur titre pour toi…"));
        hint.setText("");
        pickWhenReady = true;
        refill(false); // si le préchargement est en cours, il choisira en arrivant
    }

    private void chooseForMeNow() {
        if (pool.isEmpty()) { message(L.t("Rien à proposer pour l'instant · essaie une autre envie")); setDuel(false); return; }
        int best = -1;
        double top = -1e9;
        for (int k = 0; k < pool.size(); k++) {
            double sc = scoreOf(pool.get(k), false);
            if (sc > top) { top = sc; best = k; }
        }
        Tmdb.Title t = pool.remove(best);
        winner(t, L.t("LE CHOIX DE LUMEN"));
    }

    /** Retour sur un écran à pastilles (Mes goûts, choix du partenaire) : revenir plutôt que tout fermer. */
    private Runnable backAction;

    static boolean back() {
        SwipePanel p = live;
        if (p == null || p.backAction == null) return false;
        Runnable r = p.backAction;
        p.backAction = null;
        r.run();
        return true;
    }

    private TextView chip(LinearLayout row, String text, boolean selected) {
        final TextView c = a.text(21, "sans-serif-medium", Palette.TEXT);
        c.setText(text);
        c.setSingleLine(true);
        c.setFocusable(true);
        c.setClickable(true);
        c.setSoundEffectsEnabled(false);
        c.setPadding(a.u(22), a.u(11), a.u(22), a.u(12));
        c.setBackground(new GradientDrawable());
        styleChip(c, selected, false);
        c.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                if (f) Sounds.get(a).tick();
                Object tag = c.getTag();
                styleChip(c, tag != null && tag.equals(mood), f);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = lp.rightMargin = a.u(5);
        row.addView(c, lp);
        return c;
    }

    private void styleChip(TextView c, boolean selected, boolean focused) {
        GradientDrawable bg = (GradientDrawable) c.getBackground();
        bg.setCornerRadius(a.u(Radius.PILL));
        bg.setColor(focused ? Palette.SELECTED : selected ? 0x40FFFFFF : 0x14FFFFFF);
        bg.setStroke(Math.max(1, a.u(1.5f)), selected && !focused ? Palette.TEXT_3 : 0x1FFFFFFF);
        c.setTextColor(focused ? Palette.ON_SELECTED : selected ? 0xFFFFFFFF : 0xB3FFFFFF);
    }

    /** Petit lien sous les choix (Mes goûts, Faisons connaissance). */
    private View small(LinearLayout row, String text, final Runnable click) {
        final TextView b = a.text(20, "sans-serif-medium", Palette.TEXT_2);
        b.setText(text);
        b.setFocusable(true);
        b.setClickable(true);
        b.setSoundEffectsEnabled(false);
        b.setPadding(a.u(22), a.u(10), a.u(22), a.u(11));
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.PILL));
        bg.setColor(0x00FFFFFF);
        b.setBackground(bg);
        b.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                if (f) Sounds.get(a).tick();
                bg.setColor(f ? Palette.SELECTED : 0x00FFFFFF);
                b.setTextColor(f ? Palette.ON_SELECTED : Palette.TEXT_2);
            }
        });
        b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Sounds.get(a).tock(); click.run(); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = lp.rightMargin = a.u(8);
        row.addView(b, lp);
        return b;
    }

    // ------------------------------------------------------------------ faisons connaissance

    /** 12 titres très connus, de genres variés : « Tu l'as vu ? » ◀ pas aimé, ▼ pas vu, ▶ adoré. */
    private void calibrate() {
        backAction = null;
        swiping = false;
        setDuel(false);
        stageKeys.requestFocus();
        message(L.t("Je choisis des titres connus…"));
        hint.setText("");
        final String ty = type;
        io.execute(new Runnable() {
            @Override public void run() {
                int[] movieG = {28, 35, 18, 878, 27, 10749, 16, 80, 53, 12, 14, 10752};
                int[] tvG = {10759, 35, 18, 80, 10765, 16, 9648, 99, 10751, 10768};
                List<Tmdb.Title> got = new ArrayList<>();
                Set<String> ids = new HashSet<>();
                Random r = new Random();
                for (String t : ty.isEmpty() ? new String[]{"movie", "tv"} : new String[]{ty}) {
                    int[] gs = "movie".equals(t) ? movieG : tvG;
                    int per = ty.isEmpty() && "tv".equals(t) ? 1 : ty.isEmpty() ? 1 : 2;
                    for (int g : gs) {
                        try {
                            List<Tmdb.Title> l = Tmdb.famous(key, t, g, 1);
                            java.util.Collections.shuffle(l, r);
                            int n = 0;
                            for (Tmdb.Title x : l) {
                                String id = x.type + ":" + x.id;
                                if (n >= per || x.poster.isEmpty() || away.contains(id) || !ids.add(id)) continue;
                                got.add(x);
                                n++;
                            }
                        } catch (Exception ignored) { }
                    }
                }
                java.util.Collections.shuffle(got, r);
                final List<Tmdb.Title> list = got.size() > CALIB ? new ArrayList<>(got.subList(0, CALIB)) : got;
                a.h.post(new Runnable() {
                    @Override public void run() {
                        if (live != SwipePanel.this) return;
                        if (list.isEmpty()) { endCalib(false); return; }
                        calib = list;
                        calibAt = 0;
                        showCalib();
                    }
                });
            }
        });
    }

    private void showCalib() {
        final Tmdb.Title t = calib.get(calibAt);
        current = null;
        stageBox.removeAllViews();
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        final ImageView poster = new ImageView(a);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setBackgroundColor(0x22FFFFFF);
        final float r = a.u(Radius.CARD);
        poster.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); }
        });
        poster.setClipToOutline(true);
        poster.setElevation(a.u(30));
        card.addView(poster, new LinearLayout.LayoutParams(a.u(380), a.u(570)));
        LinearLayout info = new LinearLayout(a);
        info.setOrientation(LinearLayout.VERTICAL);
        TextView step = a.text(20, "sans-serif-medium", 0xFFFFB3C6);
        step.setLetterSpacing(0.12f);
        step.setText(L.t("FAISONS CONNAISSANCE") + "  ·  " + (calibAt + 1) + " / " + calib.size());
        info.addView(step);
        TextView name = a.text(54, "sans-serif-light", Palette.TEXT);
        name.setText(t.name);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(0, a.u(14), 0, 0);
        info.addView(name);
        TextView meta = a.text(22, "sans-serif-medium", Palette.TEXT_2);
        meta.setText(RecoPanel.metaShort(t) + (t.genres.isEmpty() ? "" : "  ·  " + t.genres));
        meta.setPadding(0, a.u(12), 0, 0);
        info.addView(meta);
        TextView q = a.text(36, "sans-serif-light", Palette.TEXT);
        q.setText(L.t("Tu l'as vu ?"));
        q.setPadding(0, a.u(44), 0, a.u(22));
        info.addView(q);
        calibTiles = new ChoiceTiles(a, new ChoiceTiles.Item[]{
                new ChoiceTiles.Item(Glyph.CROSS, L.t("Pas aimé"), "◀", ChoiceTiles.NO),
                new ChoiceTiles.Item(Glyph.HIDE, L.t("Pas vu"), "▼", ChoiceTiles.MEH),
                new ChoiceTiles.Item(Glyph.HEART, L.t("Adoré"), "▶", ChoiceTiles.YES)}, false, null);
        LinearLayout.LayoutParams ctl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctl.leftMargin = -a.u(8); // la première tuile s'aligne sur le texte
        info.addView(calibTiles.row, ctl);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(a.u(760), ViewGroup.LayoutParams.WRAP_CONTENT);
        il.leftMargin = a.u(64);
        card.addView(info, il);
        stageBox.addView(card, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        stage = card;
        card.setAlpha(0f);
        card.animate().alpha(1f).setDuration(220).start();
        hint.setText(L.t("Retour : passer cette étape"));
        img.execute(new Runnable() {
            @Override public void run() {
                final Bitmap p = Tmdb.poster(t.poster, 342);
                final Bitmap b = Tmdb.poster(t.backdrop, 780);
                a.h.post(new Runnable() {
                    @Override public void run() {
                        if (calib == null || calib.get(calibAt) != t) return;
                        if (p != null) poster.setImageBitmap(p);
                        if (b != null) backdrop.setImageBitmap(b);
                    }
                });
            }
        });
        // traits complets (réalisateur, acteurs, thèmes) : c'est ce qui rend la note utile
        io.execute(new Runnable() {
            @Override public void run() {
                final TasteModel.Traits tr = Tmdb.traits(key, t, true, false);
                a.h.post(new Runnable() { @Override public void run() { fullTraits.put(t.type + ":" + t.id, tr); } });
            }
        });
    }

    /** -1 pas aimé, 0 pas vu, 1 adoré. */
    private void calibRate(int r) {
        if (calib == null || busyAnim) return;
        Tmdb.Title t = calib.get(calibAt);
        String id = t.type + ":" + t.id;
        if (r != 0) {
            addTo("seen", id);
            away.add(id);
            TasteModel.Traits tr = fullTraits.containsKey(id) ? fullTraits.get(id) : Tmdb.traits(null, t, false, false);
            model.rate(tr, r > 0 ? TasteModel.LOVED : TasteModel.DISLIKED);
            if (r > 0) addTo("likes", id); // ses titres proches viendront ensuite
            a.prefs.setTaste(model);
        }
        Sounds.get(a).tick();
        animateOut(r == 0 ? 0 : r, r > 0 ? L.t("ADORÉ ♥") : r < 0 ? L.t("PAS AIMÉ") : L.t("PAS VU"), r > 0 ? 0xFF2FA36B : r < 0 ? 0xFFE0534A : 0xFF59606B, new Runnable() {
            @Override public void run() {
                if (calib == null) return;
                calibAt++;
                if (calibAt < calib.size()) showCalib(); else endCalib(true);
            }
        });
    }

    private void endCalib(boolean thanks) {
        calib = null;
        a.prefs.setMatchCalibrated(true);
        if (thanks) a.showNotice(L.t("Merci ! Lumen te connaît un peu mieux"), 3000);
        resetPool(); // le réservoir suit les goûts tout juste appris
        beginSwiping();
    }

    // ------------------------------------------------------------------ mes goûts

    /** Ce que Lumen a appris : OK sur un goût l'oublie ; « Repartir de zéro » efface tout (deux appuis). */
    private void myTastes() {
        stageBox.removeAllViews();
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView t = a.text(46, "sans-serif-light", Palette.TEXT);
        t.setText(L.t("Mes goûts"));
        box.addView(t);
        TextView s = a.text(22, "sans-serif", Palette.TEXT_2);
        s.setText(model.votes + L.t(" votes, appris sur la TV et jamais envoyés. OK sur un goût pour l'oublier."));
        s.setPadding(0, a.u(10), 0, a.u(30));
        box.addView(s);
        View first = null;
        for (int pass = 0; pass < 2; pass++) {
            final List<String> keys = model.summary(pass == 0, pass == 0 ? 14 : 8);
            TextView l = a.text(17, "sans-serif-medium", Palette.TEXT_3);
            l.setLetterSpacing(0.18f);
            l.setText(pass == 0 ? L.t("TU AIMES") : L.t("MOINS"));
            l.setPadding(0, 0, 0, a.u(12));
            box.addView(l);
            RecoPanel.Flow f = new RecoPanel.Flow(a, a.u(10));
            for (final String k : keys) {
                final String label = Tmdb.traitLabel(k, model.names());
                if (label == null) continue;
                final TextView c = a.text(21, "sans-serif-medium", Palette.TEXT);
                c.setText(label);
                c.setSingleLine(true);
                c.setFocusable(true);
                c.setClickable(true);
                c.setSoundEffectsEnabled(false);
                c.setPadding(a.u(22), a.u(11), a.u(22), a.u(12));
                c.setBackground(new GradientDrawable());
                styleChip(c, false, false);
                c.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                    @Override public void onFocusChange(View v, boolean fo) { if (fo) Sounds.get(a).tick(); styleChip(c, false, fo); }
                });
                c.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Sounds.get(a).tock();
                        model.forget(k);
                        a.prefs.setTaste(model);
                        a.showNotice(L.t("Oublié : ") + label, 2400);
                        View n = c.focusSearch(View.FOCUS_RIGHT);
                        if (n == null) n = c.focusSearch(View.FOCUS_DOWN);
                        c.setVisibility(View.GONE);
                        if (n != null) n.requestFocus();
                    }
                });
                f.addView(c);
                if (first == null) first = c;
            }
            if (f.getChildCount() == 0) {
                TextView none = a.text(21, "sans-serif", Palette.TEXT_3);
                none.setText(pass == 0 ? L.t("Pas encore assez de votes") : L.t("Rien pour l'instant"));
                box.addView(none);
            } else box.addView(f, new LinearLayout.LayoutParams(a.u(1300), ViewGroup.LayoutParams.WRAP_CONTENT));
            View gap = new View(a);
            box.addView(gap, new LinearLayout.LayoutParams(1, a.u(30)));
        }
        LinearLayout row = new LinearLayout(a);
        View back = pill(row, L.t("Retour"), new Runnable() { @Override public void run() { chooseType(); } });
        final boolean[] armed = {false};
        final TextView[] reset = new TextView[1];
        reset[0] = (TextView) pill(row, L.t("Repartir de zéro"), new Runnable() {
            @Override public void run() {
                if (!armed[0]) { armed[0] = true; reset[0].setText(L.t("Appuie encore pour tout effacer")); return; }
                model = new TasteModel();
                a.prefs.setTaste(model);
                a.prefs.setMatchCalibrated(false);
                a.showNotice(L.t("Goûts effacés : Lumen repart de zéro"), 3000);
                chooseType();
            }
        });
        box.addView(row);
        stageBox.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setDuel(true);
        hint.setText(L.t("OK : oublier ce goût     Retour : revenir"));
        backAction = new Runnable() { @Override public void run() { chooseType(); } };
        (first != null ? first : back).requestFocus();
    }

    // ------------------------------------------------------------------ à deux, avec un autre profil

    /** Le mode à deux vient de commencer alors que Ciné-Match était ouvert. */
    void duoStarted() {
        if (deck == null) deck = new DuoDeck();
        // à deux, une carte à la fois : les trois affiches retournent dans le réservoir
        if (trio != null && !busyAnim) {
            for (Tmdb.Title t : trio) { shown.remove(t.type + ":" + t.id); pool.add(0, t); }
            trio = null;
            current = null;
        }
        if (current != null) deck.tvShows(current.type + ":" + current.id);
        if (a.prefs.hasProfiles() && partner < 0) {
            final Tmdb.Title keep = current;
            final boolean wasSwiping = swiping;
            askPartner(new Runnable() {
                @Override public void run() {
                    setDuel(false);
                    stageKeys.requestFocus();
                    hint.setText(cardHint());
                    if (!wasSwiping) { start(); return; }
                    if (keep != null) { current = keep; showCard(keep); } else next();
                    phoneNext();
                    updateCount();
                }
            });
            return;
        }
        if (swiping && current == null && !duelMode) next();
        phoneNext();
        updateCount();
    }

    /** « À deux avec qui ? » : les goûts des deux comptent, et les votes du téléphone font apprendre l'autre profil. */
    private void askPartner(final Runnable then) {
        stageBox.removeAllViews();
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView t = a.text(46, "sans-serif-light", Palette.TEXT);
        t.setText(L.t("À deux avec qui ?"));
        box.addView(t);
        TextView s = a.text(24, "sans-serif", Palette.TEXT_2);
        s.setText(L.t("Lumen propose ce qui plaît aux deux. Les votes du téléphone apprennent les goûts de ce profil."));
        s.setGravity(Gravity.CENTER);
        s.setMaxWidth(a.u(1200));
        s.setPadding(0, a.u(12), 0, a.u(36));
        box.addView(s);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        View first = null;
        for (final Profiles.Profile p : a.prefs.profiles()) {
            if (p.id == a.prefs.activeProfile()) continue;
            View v = pill(row, p.name, new Runnable() {
                @Override public void run() { partner = p.id; partnerModel = a.prefs.tasteOf(p.id); partnerName = p.name; updateTitle(); then.run(); }
            });
            if (first == null) first = v;
        }
        View guest = pill(row, L.t("Un invité"), new Runnable() { @Override public void run() { partner = -1; partnerModel = null; partnerName = null; updateTitle(); then.run(); } });
        if (first == null) first = guest;
        box.addView(row);
        stageBox.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setDuel(true);
        hint.setText("");
        backAction = new Runnable() { @Override public void run() { partner = -1; partnerModel = null; then.run(); } };
        first.requestFocus();
    }

    /** Traits d'un titre : complets s'ils sont arrivés, sinon ceux de la découverte. */
    private TasteModel.Traits traitsOf(Tmdb.Title t) {
        String id = t.type + ":" + t.id;
        return TasteModel.withContext(fullTraits.containsKey(id) ? fullTraits.get(id) : Tmdb.traits(null, t, false, t.provider != null), ctx);
    }

    /** Les goûts du profil partenaire apprennent (s'il y en a un). */
    private void partnerLearn(Tmdb.Title t, double amount) {
        if (partnerModel == null || t == null) return;
        partnerModel.rate(traitsOf(t), amount);
        a.prefs.setTasteOf(partner, partnerModel);
    }

    // ------------------------------------------------------------------ à deux : le paquet du téléphone

    /** Le titre suivant pour le téléphone : un oui de la TV d'abord (un oui de plus et c'est un match), sinon le réservoir. */
    void phoneNext() {
        if (!duo() || !swiping || phoneCard != null) return;
        String id = deck.forPhone();
        Tmdb.Title t = id == null ? null : byId.get(id);
        if (t == null) {
            if (pool.isEmpty()) { refill(false); return; } // il arrivera avec le réservoir
            List<Double> scores = new ArrayList<>();
            for (Tmdb.Title c : pool) scores.add(scoreOf(c, true));
            t = pool.remove(TasteModel.pick(scores, rnd, 4));
        }
        final Tmdb.Title card = t;
        final String cid = card.type + ":" + card.id;
        phoneCard = card;
        byId.put(cid, card);
        shown.add(cid);
        deck.phoneShows(cid);
        PhoneDuo.card(card, null);
        io.execute(new Runnable() {
            @Override public void run() {
                Tmdb.Details d = null;
                List<String[]> ps = null;
                try { d = Tmdb.details(key, card); } catch (Exception ignored) { }
                if (card.provider == null) try { ps = Tmdb.providersOf(key, card); } catch (Exception ignored) { }
                final Tmdb.Details det = d;
                final List<String[]> provs = ps;
                a.h.post(new Runnable() {
                    @Override public void run() {
                        if (det != null) dets.put(cid, det);
                        if (provs != null) for (String[] p : provs) if (have.contains(p[0])) { card.provider = p; break; }
                        if (phoneCard == card) PhoneDuo.card(card, det);
                    }
                });
            }
        });
        if (pool.size() < POOL_LOW) refill(false);
    }

    /** Vote du téléphone, sur son propre titre : ses goûts apprennent, un oui des deux fait un match. */
    void phoneVote(boolean yes) {
        Tmdb.Title t = phoneCard;
        if (t == null || deck == null) return;
        partnerLearn(t, yes ? TasteModel.LIKE : TasteModel.NOPE);
        if (deck.phone(t.type + ":" + t.id, yes)) onMatch(t);
        phoneCard = null;
        updateCount();
        phoneNext();
    }

    /** Les deux ont dit oui : le titre rejoint le duel. */
    private void onMatch(Tmdb.Title t) {
        if (!liked.contains(t)) liked.add(t);
        likesSinceDuel++;
        PhoneDuo.matched(t.name);
        a.showNotice("♥  " + L.t("Match ! ") + t.name, 3500);
        Sounds.get(a).tock();
        updateCount();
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
        if (calib != null) {
            // « Faisons connaissance » : ◀ pas aimé, ▶ adoré, ▼ ou OK pas vu ; Retour passe l'étape
            boolean vol = code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_MUTE;
            if (vol) return false;
            if (ev.getAction() != KeyEvent.ACTION_UP) return true;
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT: answer(calibTiles, 0, new Runnable() { @Override public void run() { calibRate(-1); } }); break;
                case KeyEvent.KEYCODE_DPAD_RIGHT: answer(calibTiles, 2, new Runnable() { @Override public void run() { calibRate(1); } }); break;
                case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                    answer(calibTiles, 1, new Runnable() { @Override public void run() { calibRate(0); } }); break;
                case KeyEvent.KEYCODE_BACK: if (!busyAnim && (calibTiles == null || !calibTiles.done())) endCalib(false); break;
                default: break;
            }
            return true;
        }
        if (seenAsk != null) {
            // « Tu as aimé ? » : ◀ pas aimé, ▶ adoré, ▼ ou OK bof ; Retour revient à la carte
            if (ev.getAction() != KeyEvent.ACTION_UP) return code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN && code != KeyEvent.KEYCODE_VOLUME_MUTE;
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT: answer(seenTiles, 0, new Runnable() { @Override public void run() { rateSeen(-1); } }); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT: answer(seenTiles, 2, new Runnable() { @Override public void run() { rateSeen(1); } }); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                    answer(seenTiles, 1, new Runnable() { @Override public void run() { rateSeen(0); } }); return true;
                case KeyEvent.KEYCODE_BACK: if (seenTiles == null || !seenTiles.done()) closeSeenAsk(); return true;
                case KeyEvent.KEYCODE_VOLUME_UP: case KeyEvent.KEYCODE_VOLUME_DOWN: case KeyEvent.KEYCODE_VOLUME_MUTE: return false;
                default: return true;
            }
        }
        if (code == KeyEvent.KEYCODE_BACK) return false; // Retour ferme (MainActivity)
        boolean dpad = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_UP
                || code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER;
        if (!dpad) return false;
        if (trio != null) {
            // trois affiches : ◀ ▶ choisir, OK ♥ celle-là, ▼ aucune des trois, ▲ bande-annonce
            if (ev.getAction() != KeyEvent.ACTION_UP || busyAnim) return true;
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT: if (trioAt > 0) selectTrio(trioAt - 1); break;
                case KeyEvent.KEYCODE_DPAD_RIGHT: if (trioAt < trio.size() - 1) selectTrio(trioAt + 1); break;
                case KeyEvent.KEYCODE_DPAD_DOWN: trioNone(); break;
                case KeyEvent.KEYCODE_DPAD_UP: if (current != null) trailer(current); break;
                default: trioHeart(); break;
            }
            return true;
        }
        if (ev.getAction() != KeyEvent.ACTION_UP) return true;
        if (current == null || busyAnim) return true;
        switch (code) {
            // ◀ « pas ce soir » ; maintenu : « jamais » (il ne reviendra plus)
            case KeyEvent.KEYCODE_DPAD_LEFT: vote(false, MatchPolicy.never(ev.getEventTime() - ev.getDownTime())); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: vote(true, false); break;
            case KeyEvent.KEYCODE_DPAD_DOWN: askSeen(); break;
            case KeyEvent.KEYCODE_DPAD_UP: trailer(current); break;
            default: watch(current); break;
        }
        return true;
    }

    private void updateCount() {
        if (count == null) return;
        int n = liked.size();
        // l'objectif, visible : 3 coups de cœur puis le duel, ou Lumen fait choisir avant 5 minutes
        String goal = "";
        if (swiping && sessionStart > 0) {
            long left = GOAL_SHOWN_MIN - elapsed() / 60_000L;
            String time = left <= 1 ? L.t("on choisit bientôt") : L.t("ton film en ") + left + L.t(" min");
            goal = duo() ? "♥  " + (n == 1 ? L.t("1 match") : n + L.t(" matchs")) + "     " + time : "♥  " + n + " / " + DUEL_AFTER + "     " + time;
        } else if (n > 0) goal = "♥  " + n;
        count.setText((duo() ? L.t("À deux") + "   ·   " : "") + goal);
    }

    /** À deux, il faut moins de matchs que de coups de cœur seul : un match, c'est déjà deux oui. */
    private int duelAfter() { return duo() ? 2 : DUEL_AFTER; }

    private void message(String text) {
        stageBox.removeAllViews();
        TextView t = a.text(28, "sans-serif-light", Palette.TEXT_2);
        t.setText(text);
        t.setGravity(Gravity.CENTER);
        stageBox.addView(t, new FrameLayout.LayoutParams(a.u(900), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    // ------------------------------------------------------------------ réservoir de candidats

    /** Recherches TMDB en parallèle : la première carte arrive vite. */
    private static final ExecutorService net = Executors.newFixedThreadPool(5);
    /** Change quand le réservoir repart de zéro (autre type, autre envie) : les réponses d'avant sont ignorées. */
    private int generation;

    private interface Fetch { List<Tmdb.Title> get() throws Exception; }

    /** Repart de zéro (autre type ou autre envie que ceux du préchargement). */
    private void resetPool() {
        generation++;
        pool.clear();
        onMine.clear();
        page = 1;
        relaxed = false;
        loading = false;
    }

    private void refill(final boolean showWhenReady) {
        if (loading) return;
        loading = true;
        final int gen = generation;
        final int p = page++;
        final String ty0 = type;
        final List<String> genres = model.topGenres(3);
        final List<String> seeds = new ArrayList<>(a.prefs.recoSet("likes"));
        java.util.Collections.reverse(seeds);
        // pour chercher plus finement : tes thèmes (mots-clés), tes réalisateurs et acteurs préférés
        final List<String> themes = model.top("k:", 3), directors = model.top("m:", 2), actors = model.top("c:", 3);
        final String envie = "surprise".equals(mood) ? "" : mood;
        // une note minimale : un navet populaire, c'est une carte perdue (« Surprends-moi » : des pépites)
        final boolean surprise = "surprise".equals(mood), relax = relaxed;
        // copie prise ici (fil de l'écran) : le réservoir change pendant que les recherches tournent
        final Set<String> known = new HashSet<>();
        for (Tmdb.Title t : pool) known.add(t.type + ":" + t.id);
        final Set<String> shownNow = new HashSet<>(shown), awayNow = new HashSet<>(away);
        io.execute(new Runnable() {
            @Override public void run() {
                final Set<String> mineIds = new HashSet<>();
                List<String[]> where = new ArrayList<>(mine);
                if (where.isEmpty()) where.add(null); // pas d'appli connue : partout
                // toutes tes applis en une recherche (« 8|119 »)
                StringBuilder all = new StringBuilder();
                for (String[] m : mine) all.append(all.length() > 0 ? "|" : "").append(m[1]);
                final String onApps = all.length() > 0 ? "&with_watch_providers=" + all : "";
                List<Fetch> jobs = new ArrayList<>(), onAppsJobs = new ArrayList<>();
                if (kid) jobs.add(new Fetch() { public List<Tmdb.Title> get() throws Exception { return Tmdb.discoverMine(key, ty0, Tmdb.POPULAR, mine, "enfants"); } });
                else {
                    for (final String ty : RecoMoods.types(envie, ty0)) {
                        final String mq = RecoMoods.query(envie, ty);
                        if (mq == null) continue;
                        final double minR = MatchPolicy.minRating(surprise, relax);
                        final int minV = MatchPolicy.minVotes(ty, surprise, relax, false), minVr = MatchPolicy.minVotes(ty, surprise, relax, true);
                        // « Surprends-moi » : les mieux notés d'abord (les pépites ne sont pas les plus populaires)
                        final String popular = surprise ? "vote_average.desc" : "popularity.desc";
                        for (final String[] pr : where) {
                            jobs.add(new Fetch() { public List<Tmdb.Title> get() throws Exception { return Tmdb.discoverQuery(key, ty, pr, mq, p, popular, minV, minR); } });
                            jobs.add(new Fetch() { public List<Tmdb.Title> get() throws Exception { return Tmdb.discoverQuery(key, ty, pr, mq, p, "vote_average.desc", minVr, minR); } });
                            if (!genres.isEmpty() && envie.isEmpty())
                                jobs.add(new Fetch() { public List<Tmdb.Title> get() throws Exception { return Tmdb.discoverQuery(key, ty, pr, mq + "&with_genres=" + android.text.TextUtils.join("|", genres), p, popular, minV, minR); } });
                        }
                        // tes thèmes, réalisateurs et acteurs préférés, sur toutes tes applis en une fois
                        if (!themes.isEmpty())
                            onAppsJobs.add(new Fetch() { public List<Tmdb.Title> get() throws Exception { return Tmdb.discoverQuery(key, ty, null, mq + onApps + "&with_keywords=" + android.text.TextUtils.join("|", themes), p, popular, minV, minR); } });
                        if ("movie".equals(ty) && !directors.isEmpty())
                            onAppsJobs.add(new Fetch() { public List<Tmdb.Title> get() throws Exception { return Tmdb.discoverQuery(key, ty, null, mq + onApps + "&with_crew=" + android.text.TextUtils.join("|", directors), p, popular, minV, minR); } });
                        if ("movie".equals(ty) && !actors.isEmpty())
                            onAppsJobs.add(new Fetch() { public List<Tmdb.Title> get() throws Exception { return Tmdb.discoverQuery(key, ty, null, mq + onApps + "&with_cast=" + android.text.TextUtils.join("|", actors), p, popular, minV, minR); } });
                    }
                    // sans appli connue : les titres proches de ce que tu aimes (avec des applis, ils ne seraient
                    // peut-être pas dessus : une carte perdue, alors on ne les prend pas)
                    if (mine.isEmpty()) for (int i = 0; i < seeds.size() && i < 3; i++) {
                        String[] sd = seeds.get((i + p - 1) % seeds.size()).split(":");
                        final Tmdb.Title t = new Tmdb.Title();
                        t.type = sd[0];
                        t.id = sd[1];
                        jobs.add(new Fetch() { public List<Tmdb.Title> get() throws Exception { return Tmdb.similar(key, t); } });
                    }
                }
                // toutes les recherches partent ensemble ; on sait lesquelles portaient sur toutes tes applis
                int n0 = jobs.size();
                jobs.addAll(onAppsJobs);
                List<List<Tmdb.Title>> res = fetchAll(jobs);
                List<Tmdb.Title> got = new ArrayList<>(), fine = new ArrayList<>();
                for (int k = 0; k < res.size(); k++) (k < n0 ? got : fine).addAll(res.get(k));
                if (!onApps.isEmpty()) for (Tmdb.Title t : fine) mineIds.add(t.type + ":" + t.id);
                got.addAll(fine);
                final List<Tmdb.Title> add = new ArrayList<>();
                Set<String> ids = new HashSet<>(known);
                for (Tmdb.Title t : got) {
                    String id = t.type + ":" + t.id;
                    if (awayNow.contains(id) || shownNow.contains(id) || !ids.add(id) || t.poster.isEmpty()) continue;
                    if (!ty0.isEmpty() && !ty0.equals(t.type)) continue;
                    if (!fitsMood(t, envie)) continue; // l'envie du soir vaut aussi pour les titres proches
                    if (!kid && !MatchPolicy.goodEnough(t.rating, surprise, relax)) continue; // titres proches : même exigence
                    // seulement ce que tu peux regarder ce soir : un titre hors de tes applis, c'est une carte perdue
                    if (!mine.isEmpty() && t.provider == null && !mineIds.contains(id)) continue;
                    add.add(t);
                }
                a.h.post(new Runnable() {
                    @Override public void run() {
                        if (gen != generation) return; // repartis de zéro entre-temps
                        loading = false;
                        onMine.addAll(mineIds);
                        pool.addAll(add);
                        // rien de bien noté pour cette envie sur tes applis : on assouplit plutôt que de ne rien montrer
                        if (add.isEmpty() && !relaxed && !kid && pool.size() < 3) { relaxed = true; page = 1; refill(showWhenReady); return; }
                        if (headless) { savePool(); warmPosters(); return; }
                        if (pickWhenReady) { pickWhenReady = false; chooseForMeNow(); return; }
                        if (duo() && phoneCard == null && swiping && !duelMode) phoneNext();
                        if ((showWhenReady || swiping) && current == null && trio == null && calib == null && !duelMode) next();
                    }
                });
            }
        });
    }

    /** Lance les recherches ensemble (12 s au plus) ; une liste par recherche (vide si elle n'a pas répondu). */
    private static List<List<Tmdb.Title>> fetchAll(List<Fetch> jobs) {
        List<java.util.concurrent.Future<List<Tmdb.Title>>> fs = new ArrayList<>();
        for (final Fetch f : jobs) fs.add(net.submit(new java.util.concurrent.Callable<List<Tmdb.Title>>() {
            @Override public List<Tmdb.Title> call() { try { return f.get(); } catch (Exception e) { return new ArrayList<>(); } }
        }));
        List<List<Tmdb.Title>> out = new ArrayList<>();
        long end = System.currentTimeMillis() + 12_000;
        for (java.util.concurrent.Future<List<Tmdb.Title>> f : fs) {
            try { out.add(f.get(Math.max(1, end - System.currentTimeMillis()), java.util.concurrent.TimeUnit.MILLISECONDS)); }
            catch (Exception e) { f.cancel(true); out.add(new ArrayList<Tmdb.Title>()); }
        }
        return out;
    }

    /** Un titre correspond-il à l'envie du soir ? (genres de l'envie ; sans genre, comme « Court » : oui) */
    static boolean fitsMood(Tmdb.Title t, String mood) {
        String[] m = RecoMoods.find(mood);
        if (m == null || m[0].isEmpty()) return true;
        String gs = "movie".equals(t.type) ? m[2] : m[3];
        if (gs == null) return false;
        if ("nouveau".equals(m[0])) return RecoMoods.recent(t.year, java.util.Calendar.getInstance());
        if (gs.isEmpty()) return true;
        for (String g : gs.split("\\|")) for (int x : t.genreIds) if (String.valueOf(x).equals(g)) return true;
        return false;
    }

    /** Note d'un titre pour ce soir : tes goûts (et ceux du partenaire), le moment ; session : l'envie et les votes de ce soir. */
    private double scoreOf(Tmdb.Title t, boolean session) {
        boolean avail = t.provider != null || mine.isEmpty() || onMine.contains(t.type + ":" + t.id);
        // goûts selon le moment (un épisode court en semaine, un film le vendredi…)
        TasteModel.Traits tr = TasteModel.withContext(Tmdb.traits(null, t, false, avail), ctx);
        double sc = partnerModel != null ? TasteModel.together(model, partnerModel, tr) : model.score(tr);
        if (!session) return sc;
        if ("surprise".equals(mood) && tr.keys.contains("p:pepite")) sc += 0.6; // « Surprends-moi » : des pépites, moins évidentes
        // ce soir : les genres refusés reculent, ceux qui plaisent avancent, dès cette séance
        for (int g : t.genreIds) {
            Integer no = sesNo.get(g), yes = sesYes.get(g);
            if (no != null) sc -= 0.45 * no;
            if (yes != null) sc += 0.3 * yes;
        }
        return sc;
    }

    /** Notes de tout le réservoir, en variant les genres (deux cartes de suite du même genre apprennent peu). */
    private List<Double> poolScores() {
        List<Double> scores = new ArrayList<>();
        double same = model.votes < 12 ? 0.9 : 0.3;
        for (Tmdb.Title t : pool) {
            double sc = scoreOf(t, true);
            if (t.genreIds.length > 0 && recentGenres.contains(t.genreIds[0])) sc -= same;
            scores.add(sc);
        }
        return scores;
    }

    private static void inc(Map<Integer, Integer> m, int g) { Integer c = m.get(g); m.put(g, c == null ? 1 : c + 1); }

    /** Titre suivant (ou trois affiches au début) : le mieux noté selon tes goûts, avec un peu d'exploration. */
    private void next() {
        trio = null;
        updateCount();
        // le but : un film en 5 minutes. À 4 minutes, Lumen fait choisir parmi tes coups de cœur.
        if (swiping && sessionStart > 0 && elapsed() >= GOAL_MS) { decide(); return; }
        // assez de coups de cœur (ou de matchs à deux) : le duel désigne celui de ce soir
        if (swiping && likesSinceDuel >= duelAfter() && liked.size() >= 2) {
            likesSinceDuel = 0;
            a.showNotice("♥  " + (duo() ? liked.size() + L.t(" matchs : on choisit !") : liked.size() + L.t(" coups de cœur : on choisit !")), 2500);
            duel(new ArrayList<>(liked));
            return;
        }
        // à deux : un titre que le téléphone a aimé passe devant (un oui de plus et c'est un match)
        if (duo()) {
            String id = deck.forTv();
            Tmdb.Title t = id == null ? null : byId.get(id);
            if (t != null) { showOne(t); return; }
        }
        if (pool.isEmpty()) {
            if (!loading && page > 6) { message(L.t("Plus rien à proposer pour l'instant · essaie « À l'affiche »")); current = null; return; }
            message(L.t("Je cherche d'autres titres…"));
            current = null;
            refill(true);
            return;
        }
        List<Double> scores = poolScores();
        // les 2 premières minutes, seul : trois affiches à la fois, on en voit beaucoup plus
        if (swiping && calib == null && MatchPolicy.trio(elapsed(), duo()) && pool.size() >= 3) { showTrio(pick3(scores)); return; }
        int i = TasteModel.pick(scores, rnd, "surprise".equals(mood) ? 2 : 5);
        // l'affiche du titre suivant le plus probable se charge pendant que tu regardes celui-ci
        int j = -1;
        for (int k = 0; k < scores.size(); k++) if (k != i && (j < 0 || scores.get(k) > scores.get(j))) j = k;
        if (j >= 0) {
            final String nextPoster = pool.get(j).poster, nextBack = pool.get(j).backdrop;
            img.execute(new Runnable() { @Override public void run() { Tmdb.poster(nextPoster, 500); Tmdb.poster(nextBack, 780); } });
        }
        showOne(pool.remove(i));
    }

    /** Une carte, en grand. */
    private void showOne(Tmdb.Title t) {
        hint.setText(cardHint()); // après les trois affiches : les touches d'une carte
        current = t;
        String id = t.type + ":" + t.id;
        shown.add(id);
        byId.put(id, t);
        if (deck != null) deck.tvShows(id);
        if (t.genreIds.length > 0) { recentGenres.addFirst(t.genreIds[0]); while (recentGenres.size() > 2) recentGenres.removeLast(); }
        showCard(t);
        if (pool.size() < POOL_LOW) refill(false);
        learnTraits(t);
    }

    /** Traits complets (mots-clés, acteurs…) pour apprendre de ton vote, et « Parce que tu aimes… ». */
    private void learnTraits(final Tmdb.Title t) {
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

    // ------------------------------------------------------------------ trois affiches à la fois

    /** Trois titres bien notés pour toi, de genres différents (choisir entre trois en apprend plus). */
    private List<Tmdb.Title> pick3(List<Double> scores) {
        List<Tmdb.Title> cand = new ArrayList<>(pool);
        List<Double> sc = new ArrayList<>(scores);
        List<Tmdb.Title> out = new ArrayList<>();
        Set<Integer> genres = new HashSet<>();
        int oneIn = "surprise".equals(mood) ? 2 : 5;
        while (out.size() < 3 && !cand.isEmpty()) {
            List<Double> adj = new ArrayList<>();
            for (int k = 0; k < cand.size(); k++) {
                Tmdb.Title t = cand.get(k);
                adj.add(sc.get(k) - (t.genreIds.length > 0 && genres.contains(t.genreIds[0]) ? 0.8 : 0));
            }
            int i = TasteModel.pick(adj, rnd, oneIn);
            Tmdb.Title t = cand.remove(i);
            sc.remove(i);
            out.add(t);
            if (t.genreIds.length > 0) genres.add(t.genreIds[0]);
        }
        for (Tmdb.Title t : out) pool.remove(t);
        // le meilleur au milieu, sélectionné d'abord
        if (out.size() == 3) { Tmdb.Title best = out.remove(0); out.add(1, best); }
        return out;
    }

    private void showTrio(final List<Tmdb.Title> ts) {
        stageBox.removeAllViews();
        trio = ts;
        trioViews.clear();
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setClipChildren(false);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        for (Tmdb.Title t : ts) {
            String id = t.type + ":" + t.id;
            shown.add(id);
            byId.put(id, t);
            trioViews.add(trioCard(row, t));
        }
        box.addView(row);
        LinearLayout info = new LinearLayout(a);
        info.setOrientation(LinearLayout.VERTICAL);
        trioName = a.text(42, "sans-serif-light", Palette.TEXT);
        trioName.setMaxLines(2);
        trioName.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(trioName);
        trioMeta = a.text(21, "sans-serif-medium", Palette.TEXT_2);
        trioMeta.setPadding(0, a.u(12), 0, a.u(8));
        info.addView(trioMeta);
        trioFacts = a.text(21, "sans-serif", Palette.TEXT_2);
        info.addView(trioFacts);
        trioOver = a.text(22, "sans-serif-light", Palette.TEXT);
        trioOver.setMaxLines(4);
        trioOver.setEllipsize(TextUtils.TruncateAt.END);
        trioOver.setLineSpacing(a.u(5), 1f);
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ol.topMargin = a.u(16);
        info.addView(trioOver, ol);
        trioWhere = a.text(22, "sans-serif-medium", Palette.TEXT);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wl.topMargin = a.u(20);
        info.addView(trioWhere, wl);
        reason = a.text(21, "sans-serif-medium", 0xFFFFB3C6);
        reason.setMaxLines(2);
        reason.setEllipsize(TextUtils.TruncateAt.END);
        reason.setVisibility(View.GONE);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = a.u(12);
        info.addView(reason, rl);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(a.u(620), ViewGroup.LayoutParams.WRAP_CONTENT);
        il.leftMargin = a.u(56);
        box.addView(info, il);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        cl.topMargin = a.u(10);
        stageBox.addView(box, cl);
        stage = box;
        box.setAlpha(0f);
        box.animate().alpha(1f).setDuration(Motion.FAST).start();
        hint.setText(L.t("◀ ▶ choisir     OK ♥ Celui-là     ▼ Aucun des trois     ▲ Bande-annonce"));
        shownAt = android.os.SystemClock.uptimeMillis();
        selectTrio(ts.size() == 3 ? 1 : 0);
        // pour chacun : sa fiche (durée, heure de fin) et ses traits complets (ce qui fait apprendre)
        for (final Tmdb.Title t : ts) {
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
                            if (det != null) dets.put(t.type + ":" + t.id, det);
                            if (provs != null) for (String[] p : provs) if (have.contains(p[0])) { t.provider = p; break; }
                            if (trio != null && current == t) fillTrioInfo(t);
                        }
                    });
                }
            });
            learnTraits(t);
        }
        if (pool.size() < POOL_LOW) refill(false);
    }

    private View trioCard(LinearLayout row, final Tmdb.Title t) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setClipChildren(false);
        final ImageView p = new ImageView(a);
        p.setScaleType(ImageView.ScaleType.CENTER_CROP);
        p.setBackgroundColor(0x22FFFFFF);
        final float r = a.u(Radius.CARD);
        p.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); }
        });
        p.setClipToOutline(true);
        // l'anneau de sélection se pose sur un cadre (avant Android 6, une image n'a pas de premier plan)
        FrameLayout frame = new FrameLayout(a);
        frame.setElevation(a.u(20));
        frame.addView(p, MainActivity.match());
        c.addView(frame, new LinearLayout.LayoutParams(a.u(280), a.u(420)));
        TextView n = a.text(20, "sans-serif-medium", Palette.TEXT);
        n.setText(t.name);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        n.setGravity(Gravity.CENTER);
        n.setPadding(0, a.u(14), 0, 0);
        c.addView(n, new LinearLayout.LayoutParams(a.u(280), ViewGroup.LayoutParams.WRAP_CONTENT));
        c.setTag(frame);
        c.setContentDescription(t.name);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = lp.rightMargin = a.u(14);
        row.addView(c, lp);
        img.execute(new Runnable() {
            @Override public void run() {
                final Bitmap b = Tmdb.poster(t.poster, 500);
                if (b != null) a.h.post(new Runnable() { @Override public void run() { p.setImageBitmap(b); } });
            }
        });
        return c;
    }

    /** L'affiche sélectionnée grandit ; à droite, tout ce qu'il faut pour se décider. */
    private void selectTrio(int i) {
        if (trio == null || i < 0 || i >= trio.size()) return;
        boolean moved = current != null && trio.indexOf(current) >= 0 && trioAt != i;
        trioAt = i;
        final Tmdb.Title t = trio.get(i);
        current = t;
        final float r = a.u(Radius.CARD);
        for (int k = 0; k < trioViews.size(); k++) {
            View v = trioViews.get(k);
            boolean on = k == i;
            v.animate().scaleX(on ? 1.06f : 0.92f).scaleY(on ? 1.06f : 0.92f).alpha(on ? 1f : 0.55f).setDuration(Motion.FAST).start();
            ((FrameLayout) v.getTag()).setForeground(on ? CheckCell.ring(a, r) : null);
        }
        if (moved) Sounds.get(a).tick();
        fillTrioInfo(t);
        img.execute(new Runnable() {
            @Override public void run() {
                final Bitmap b = Tmdb.poster(t.backdrop, 780);
                a.h.post(new Runnable() { @Override public void run() { if (current == t && b != null) backdrop.setImageBitmap(b); } });
            }
        });
    }

    private void fillTrioInfo(Tmdb.Title t) {
        if (trioName == null) return;
        String id = t.type + ":" + t.id;
        trioName.setText(t.name);
        trioMeta.setText(RecoPanel.meta(t));
        Tmdb.Details d = dets.get(id);
        trioFacts.setText(d == null ? "" : factsWithEnd(d, t));
        trioOver.setText(t.overview);
        trioWhere.setText(t.provider != null ? L.t("Sur ") + t.provider[2] : "");
        TasteModel.Traits known = fullTraits.get(id);
        if (known != null) showReason(known); else reason.setVisibility(View.GONE);
    }

    /** OK : celui-là ! Un coup de cœur ; les deux autres comptent un peu moins (choisir, c'est préférer). */
    private void trioHeart() {
        if (trio == null || busyAnim) return;
        final Tmdb.Title t = trio.get(trioAt);
        for (Tmdb.Title o : trio) {
            if (o == t) { model.rate(traitsOf(o), TasteModel.LIKE); addTo("likes", o.type + ":" + o.id); }
            else model.rate(traitsOf(o), TasteModel.NOPE * MatchPolicy.TRIO_OTHER);
        }
        for (int g : t.genreIds) inc(sesYes, g);
        heart(t);
        a.prefs.setTaste(model);
        updateCount();
        Sounds.get(a).tick();
        animateTrio(true, L.t("OUI ♥"), 0xFF2FA36B);
    }

    /** ▼ : aucun des trois ce soir (appris doucement : ce n'est peut-être que l'humeur). */
    private void trioNone() {
        if (trio == null || busyAnim) return;
        for (Tmdb.Title o : trio) {
            model.rate(traitsOf(o), TasteModel.NOPE * MatchPolicy.TRIO_NONE);
            if (o.genreIds.length > 0) inc(sesNo, o.genreIds[0]);
        }
        a.prefs.setTaste(model);
        Sounds.get(a).tick();
        animateTrio(false, L.t("AUCUN"), 0xFFE0534A);
    }

    private void animateTrio(final boolean heart, String text, int color) {
        busyAnim = true;
        TextView stamp = stamp(text, color);
        stageBox.addView(stamp, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        stamp.setRotation(heart ? -6 : 6);
        stamp.animate().alpha(0f).setStartDelay(180).setDuration(200).start();
        for (int k = 0; k < trioViews.size(); k++) {
            View v = trioViews.get(k);
            if (heart && k == trioAt) v.animate().scaleX(1.18f).scaleY(1.18f).alpha(0f).setDuration(260).start();
            else v.animate().translationY(a.u(heart ? 600 : 700)).alpha(0f).setDuration(240).setStartDelay(heart ? 0 : k * 40L).start();
        }
        a.h.postDelayed(new Runnable() {
            @Override public void run() { busyAnim = false; trio = null; current = null; next(); }
        }, 330);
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
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(new DecelerateInterpolator(2f)).start();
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
                        if (det != null) dets.put(t.type + ":" + t.id, det);
                        if (current != t) return;
                        if (det != null) facts.setText(factsWithEnd(det, t));
                        if (provs != null) for (String[] p : provs) if (have.contains(p[0])) { t.provider = p; where.setText(L.t("Sur ") + p[2]); break; }
                        if (t.provider == null) where.setText(L.t("Pas sur tes applis"));
                    }
                });
            }
        });
    }

    /** « 2 h 16  ·  finit vers 22 h 47  ·  Tous publics » : le soir, c'est souvent ce qui décide. */
    private String factsWithEnd(Tmdb.Details d, Tmdb.Title t) {
        String f = RecoPanel.factsLine(d, t);
        if (!"movie".equals(t.type) || d.runtime <= 0) return f;
        java.util.Calendar c = java.util.Calendar.getInstance();
        int end = MatchPolicy.endsAt(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE), d.runtime);
        String e = (MatchPolicy.late(end) ? L.t("finit tard, vers ") : L.t("finit vers ")) + MatchPolicy.clock(end, L.french());
        int cut = f.indexOf("  ·  "), nl = f.indexOf('\n');
        int at = cut >= 0 && (nl < 0 || cut < nl) ? cut : nl >= 0 ? nl : f.length();
        return f.substring(0, at) + "  ·  " + e + f.substring(at);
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

    /**
     * Oui, ou non : « pas ce soir » (appris doucement, il pourra revenir un autre jour) ou, ◀ maintenu,
     * « jamais » (appris fort, il ne reviendra plus, ni ici ni dans À l'affiche).
     */
    void vote(final boolean yes, final boolean never) {
        if (current == null || busyAnim) return;
        final Tmdb.Title t = current;
        if (seenAsk != null) closeSeenAsk();
        final String id = t.type + ":" + t.id;
        // seul devant la TV, l'hésitation compte (à deux, on se parle : elle ne veut plus rien dire)
        double k = duo() ? 1 : TasteModel.hesitation(yes, android.os.SystemClock.uptimeMillis() - shownAt);
        model.rate(traitsOf(t), yes ? TasteModel.LIKE * k : never ? TasteModel.DISLIKED : TasteModel.NOPE * MatchPolicy.NOT_TONIGHT * k);
        if (yes) addTo("likes", id);
        else addTo(never ? "nope" : "swiped", id);
        for (int g : t.genreIds) inc(yes ? sesYes : sesNo, g);
        a.prefs.setTaste(model);
        boolean match = false;
        if (duo()) { match = deck.tv(id, yes); if (match) onMatch(t); }
        else if (yes) heart(t);
        updateCount();
        Sounds.get(a).tick();
        String text = yes ? (match ? L.t("MATCH ♥") : L.t("OUI ♥")) : never ? L.t("JAMAIS") : L.t("PAS CE SOIR");
        animateOut(yes ? 1 : -1, text, yes ? 0xFF2FA36B : never ? 0xFFB3261E : 0xFFE0534A, new Runnable() { @Override public void run() { next(); } });
    }

    /** Un coup de cœur (seul) : il rejoint le duel, et il sera encore là la prochaine fois s'il n'est pas regardé. */
    private void heart(Tmdb.Title t) {
        if (!liked.contains(t)) liked.add(t);
        likesSinceDuel++;
        heartAt.put(t.type + ":" + t.id, System.currentTimeMillis());
        saveHearts();
    }

    /** ▼ Déjà vu : une vraie catégorie. « Tu as aimé ? » : c'est ce qui en dit le plus sur tes goûts. */
    private void askSeen() {
        if (current == null || stage == null) return;
        final Tmdb.Title t = current;
        // la question, avec l'affiche du titre pour le contexte : « Tu as aimé Dune ? »
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(a.u(40), a.u(40), a.u(48), a.u(40));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.CARD));
        bg.setColor(0xF2101620);
        bg.setStroke(Math.max(1, a.u(2)), 0x804C8DFF);
        box.setBackground(bg);
        box.setElevation(a.u(40));
        box.setClipChildren(false);
        final ImageView poster = new ImageView(a);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setBackgroundColor(0x22FFFFFF);
        final float r = a.u(Radius.POSTER);
        poster.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); }
        });
        poster.setClipToOutline(true);
        box.addView(poster, new LinearLayout.LayoutParams(a.u(170), a.u(255)));
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        TextView stamp = stamp(L.t("DÉJÀ VU"), SEEN);
        stamp.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, a.u(20));
        stamp.setPadding(a.u(16), a.u(6), a.u(16), a.u(7));
        col.addView(stamp, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView q = a.text(38, "sans-serif-light", Palette.TEXT);
        q.setText(L.t("Tu as aimé ") + t.name + " ?");
        q.setMaxLines(2);
        q.setEllipsize(TextUtils.TruncateAt.END);
        q.setMaxWidth(a.u(640));
        q.setPadding(0, a.u(16), 0, a.u(6));
        col.addView(q);
        TextView s = a.text(20, "sans-serif", Palette.TEXT_2);
        s.setText(L.t("Ta réponse compte plus qu'un simple oui ou non."));
        s.setMaxWidth(a.u(640));
        s.setPadding(0, 0, 0, a.u(24));
        col.addView(s);
        seenTiles = new ChoiceTiles(a, new ChoiceTiles.Item[]{
                new ChoiceTiles.Item(Glyph.CROSS, L.t("Pas aimé"), "◀", ChoiceTiles.NO),
                new ChoiceTiles.Item(Glyph.MINUS, L.t("Bof"), "▼", ChoiceTiles.MEH),
                new ChoiceTiles.Item(Glyph.HEART, L.t("Adoré"), "▶", ChoiceTiles.YES)}, false, null);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.leftMargin = -a.u(8); // la première tuile s'aligne sur le texte
        col.addView(seenTiles.row, tl);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.leftMargin = a.u(36);
        box.addView(col, cl);
        stageBox.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        box.setAlpha(0f);
        box.setScaleX(0.92f);
        box.setScaleY(0.92f);
        box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(new DecelerateInterpolator(2f)).start();
        stage.animate().alpha(0.2f).setDuration(240).start();
        seenAsk = box;
        hint.setText(L.t("Retour : revenir à la carte"));
        img.execute(new Runnable() {
            @Override public void run() {
                final Bitmap b = Tmdb.poster(t.poster, 185);
                if (b != null) a.h.post(new Runnable() { @Override public void run() { poster.setImageBitmap(b); } });
            }
        });
    }

    private ChoiceTiles seenTiles, calibTiles;
    private static final int SEEN = 0xFF4C8DFF;

    /** Réponse aux touches : la tuile s'allume, puis la réponse s'applique. */
    private void answer(ChoiceTiles tiles, int index, Runnable then) {
        if (tiles == null) { then.run(); return; }
        tiles.flash(index, then);
    }

    private void closeSeenAsk() {
        if (seenAsk == null) return;
        stageBox.removeView(seenAsk);
        seenAsk = null;
        if (stage != null) stage.animate().alpha(1f).setDuration(160).start();
        hint.setText(cardHint());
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
        s.animate().translationX(dir * a.u(1400)).translationY(dir == 0 ? a.u(900) : 0).rotation(dir * 10).alpha(0f).setDuration(240)
                .setInterpolator(new android.view.animation.AccelerateInterpolator(1.4f)).withEndAction(new Runnable() {
                    @Override public void run() { busyAnim = false; then.run(); }
                }).start();
        stamp.animate().alpha(0f).setStartDelay(160).setDuration(200).start();
    }

    private void watch(Tmdb.Title t) {
        if (t.provider != null && have.contains(t.provider[0])) {
            forgetHeart(t);
            addTo("likes", t.type + ":" + t.id);
            model.like(TasteModel.withContext(fullTraits.containsKey(t.type + ":" + t.id) ? fullTraits.get(t.type + ":" + t.id) : Tmdb.traits(null, t, false, true), ctx));
            a.prefs.setTaste(model);
            a.prefs.addRecoHistory(t.type + ":" + t.id);
            RecoPanel.openIn(a, t.provider, t);
        } else a.showNotice(L.t("Pas sur tes applis · ▶ pour le garder, ◀ pour passer"));
    }

    private void trailer(final Tmdb.Title t) {
        // regarder la bande-annonce : un petit signe d'intérêt (une fois par titre)
        String id = t.type + ":" + t.id;
        if (trailered.add(id)) {
            model.rate(TasteModel.withContext(fullTraits.containsKey(id) ? fullTraits.get(id) : Tmdb.traits(null, t, false, t.provider != null), ctx), TasteModel.TRAILER);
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
        trio = null;
        backAction = keepLooking;
        if (left.size() == 1) { winner(left.get(0)); return; }
        stageBox.removeAllViews();
        final Tmdb.Title x = left.get(0), y = left.get(1);
        duelLeft = left;
        duelX = x;
        duelY = y;
        duelTv = duelPhone = -1;
        if (duo()) PhoneDuo.duel(x, y, left.size() - 1); // à deux : le téléphone choisit aussi
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        row.setClipChildren(false);
        final View vx = duelCard(row, x, new Runnable() { @Override public void run() { tvPicks(0); } });
        TextView vs = a.text(40, "sans-serif-thin", Palette.TEXT_2);
        vs.setText(L.t("ou"));
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vl.leftMargin = vl.rightMargin = a.u(56);
        row.addView(vs, vl);
        duelCard(row, y, new Runnable() { @Override public void run() { tvPicks(1); } });
        stageBox.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        hint.setText(L.t("◀ ▶ choisir     OK garder     ") + (left.size() - 1) + L.t(" duel(s) restant(s)"));
        vx.requestFocus();
    }

    /** La TV choisit (0 gauche, 1 droite). Seule : c'est fait. À deux : on attend le téléphone (15 s au plus). */
    private void tvPicks(int side) {
        if (duelLeft == null) return;
        if (!duo()) { duelChosen(side, false); return; }
        if (duelTv >= 0) return;
        duelTv = side;
        if (duelPhone >= 0) { resolveDuoDuel(); return; }
        count.setText(L.t("À deux") + "   ·   " + L.t("TV ") + "✓" + "   ·   " + L.t("Téléphone ") + "…");
        final List<Tmdb.Title> round = duelLeft;
        a.h.postDelayed(new Runnable() {
            @Override public void run() { if (duelLeft == round && duelTv >= 0 && duelPhone < 0) resolveDuoDuel(); }
        }, MatchPolicy.DUO_DUEL_WAIT_MS);
    }

    /** Le téléphone choisit pendant le duel à deux. */
    String phonePicks(int side) {
        if (duelLeft == null || !duo() || duelPhone >= 0 || (side != 0 && side != 1)) return "{\"ok\":false}";
        duelPhone = side;
        if (duelTv >= 0) resolveDuoDuel();
        else count.setText(L.t("À deux") + "   ·   " + L.t("TV ") + "…" + "   ·   " + L.t("Téléphone ") + "✓");
        return "{\"ok\":true}";
    }

    /** Même choix : il gagne. Pas d'accord : celui qui plaît le plus aux deux (Lumen départage). */
    private void resolveDuoDuel() {
        int side = MatchPolicy.duelPick(duelTv, duelPhone, scoreOf(duelX, false), scoreOf(duelY, false));
        boolean split = duelTv >= 0 && duelPhone >= 0 && duelTv != duelPhone;
        if (duelPhone >= 0) partnerLearn(duelPhone == 0 ? duelX : duelY, TasteModel.LIKE * MatchPolicy.DUEL_WIN);
        if (split) a.showNotice(L.t("Pas d'accord : Lumen départage avec vos goûts à tous les deux"), 3000);
        duelChosen(side, true);
    }

    /** Une manche gagnée : la gagnante est un peu préférée (la perdante ne perd rien, elle a plu aussi). */
    private void duelChosen(int side, boolean together) {
        List<Tmdb.Title> left = duelLeft;
        if (left == null) return;
        Tmdb.Title win = side == 0 ? duelX : duelY, lose = side == 0 ? duelY : duelX;
        if (!together || duelTv == side) { model.rate(traitsOf(win), TasteModel.LIKE * MatchPolicy.DUEL_WIN); a.prefs.setTaste(model); }
        duelLeft = null;
        left.remove(lose);
        updateCount();
        duel(left);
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
        final FrameLayout frame = new FrameLayout(a); // l'anneau de sélection (avant Android 6, une image n'a pas de premier plan)
        frame.addView(p, MainActivity.match());
        c.addView(frame, new LinearLayout.LayoutParams(a.u(360), a.u(540)));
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
                frame.setForeground(f ? CheckCell.ring(a, r) : null);
            }
        });
        c.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Sounds.get(a).tock(); pick.run(); } });
        c.setScaleX(0.94f);
        c.setScaleY(0.94f);
        c.setAlpha(0.7f);
        row.addView(c);
        return c;
    }

    private void winner(final Tmdb.Title t) { winner(t, L.t("CE SOIR")); }

    /** Le titre de ce soir (gagnant du duel, ou « le choix de Lumen ») : Regarder en un appui. */
    private void winner(final Tmdb.Title t, String header) {
        setDuel(true);
        trio = null;
        duelLeft = null;
        backAction = keepLooking;
        stageBox.removeAllViews();
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView h = a.text(26, "sans-serif-medium", Palette.TEXT_2);
        h.setText(header);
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
        final View go = pill(row, t.provider != null ? L.t("Regarder sur ") + t.provider[2] : L.t("Regarder"), new Runnable() {
            @Override public void run() { watchOrSearch(t); }
        });
        if (t.provider == null) io.execute(new Runnable() { // l'appli qui le propose, pour « Regarder sur … »
            @Override public void run() {
                try { for (String[] p : Tmdb.providersOf(key, t)) if (have.contains(p[0])) { t.provider = p; break; } } catch (Exception ignored) { }
                a.h.post(new Runnable() { @Override public void run() { if (t.provider != null && go.isAttachedToWindow()) ((TextView) go).setText(L.t("Regarder sur ") + t.provider[2]); } });
            }
        });
        pill(row, L.t("Bande-annonce"), new Runnable() { @Override public void run() { trailer(t); } });
        pill(row, L.t("Rejouer"), new Runnable() {
            @Override public void run() {
                setDuel(false);
                liked.clear();
                saveHearts();
                likesSinceDuel = 0;
                swiping = true;
                sessionStart = android.os.SystemClock.uptimeMillis(); // une nouvelle séance : trois affiches à la fois
                updateCount();
                hint.setText(cardHint());
                stageKeys.requestFocus();
                if (duo()) { PhoneDuo.duelDone(); phoneCard = null; phoneNext(); }
                next();
            }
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
        forgetHeart(t); // regardé : il ne reviendra pas la prochaine fois
        a.prefs.addRecoHistory(t.type + ":" + t.id);
        if (t.provider != null && have.contains(t.provider[0])) RecoPanel.openIn(a, t.provider, t);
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

    /** Titre affiché (mode à deux). */
    Tmdb.Title current() { return current; }

    // ------------------------------------------------------------------ coups de cœur gardés

    /** Coups de cœur pas encore regardés : enregistrés (par profil) pour la prochaine fois. */
    private void saveHearts() {
        if (headless || duo()) return; // à deux, les matchs sont pour ce soir
        try {
            JSONArray arr = new JSONArray();
            long now = System.currentTimeMillis();
            for (int i = Math.max(0, liked.size() - 6); i < liked.size(); i++) {
                Tmdb.Title t = liked.get(i);
                Long at = heartAt.get(t.type + ":" + t.id);
                arr.put(Tmdb.toJson(t).put("at", at == null ? now : at));
            }
            a.prefs.setMatchHearts(arr.length() == 0 ? "" : arr.toString());
        } catch (Exception ignored) { }
    }

    private void forgetHeart(Tmdb.Title t) {
        if (liked.remove(t)) saveHearts();
    }

    /** Les coups de cœur de la dernière fois (moins de 3 jours, ni vus ni écartés depuis) ; leur nombre. */
    private int restoreHearts() {
        if (!liked.isEmpty() || PhoneDuo.on() || kid) return 0;
        String raw = a.prefs.matchHearts();
        if (raw.isEmpty()) return 0;
        long now = System.currentTimeMillis();
        Set<String> gone = new HashSet<>(away);
        gone.addAll(a.prefs.recoSet("seen"));
        gone.addAll(a.prefs.recoSet("nope"));
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                Tmdb.Title t = Tmdb.fromJson(o);
                if (t == null || !MatchPolicy.heartsFresh(o.optLong("at"), now)) continue;
                String id = t.type + ":" + t.id;
                if (gone.contains(id) || (!type.isEmpty() && !type.equals(t.type)) || !fitsMood(t, "surprise".equals(mood) ? "" : mood)) continue;
                liked.add(t);
                heartAt.put(id, o.optLong("at"));
                shown.add(id);
                byId.put(id, t);
            }
        } catch (Exception ignored) { }
        // déjà coups de cœur : pas une deuxième fois en carte (le réservoir de la dernière fois peut les contenir)
        for (java.util.Iterator<Tmdb.Title> it = pool.iterator(); it.hasNext(); ) { Tmdb.Title t = it.next(); if (byId.containsKey(t.type + ":" + t.id)) it.remove(); }
        likesSinceDuel = Math.min(liked.size(), DUEL_AFTER - 1); // un oui de plus et le duel commence
        return liked.size();
    }

    // ------------------------------------------------------------------ réservoir gardé, préparé d'avance

    private static java.io.File poolFile(MainActivity a) { return new java.io.File(a.getCacheDir(), "cinematch-" + a.prefs.activeProfile() + ".json"); }

    /** Les titres pas encore montrés, pour la prochaine ouverture (sans envie : le réservoir de tous les soirs). */
    private void savePool() {
        if (!mood.isEmpty() || pool.isEmpty()) return;
        try {
            JSONArray arr = new JSONArray();
            for (int i = 0; i < pool.size() && i < 60; i++) arr.put(Tmdb.toJson(pool.get(i)));
            JSONObject o = new JSONObject().put("at", System.currentTimeMillis()).put("type", type == null ? "" : type)
                    .put("page", page).put("relaxed", relaxed).put("mine", new JSONArray(onMine)).put("t", arr);
            final byte[] data = o.toString().getBytes("UTF-8");
            final java.io.File f = poolFile(a);
            io.execute(new Runnable() {
                @Override public void run() {
                    java.io.File tmp = new java.io.File(f.getPath() + ".part");
                    try (java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) { out.write(data); } catch (Exception e) { tmp.delete(); return; }
                    if (!tmp.renameTo(f)) tmp.delete();
                }
            });
        } catch (Exception ignored) { }
    }

    /** Le réservoir de la dernière fois (ou préparé ce soir), s'il est récent et du même type : true s'il suffit. */
    private boolean loadPool() {
        java.io.File f = poolFile(a);
        if (!f.isFile() || f.length() > 512 * 1024) return false;
        try {
            byte[] data = new byte[(int) f.length()];
            try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.FileInputStream(f))) { in.readFully(data); }
            JSONObject o = new JSONObject(new String(data, "UTF-8"));
            if (!MatchPolicy.poolFresh(o.optLong("at"), System.currentTimeMillis()) || !o.optString("type").equals(type)) return false;
            JSONArray arr = o.optJSONArray("t");
            List<Tmdb.Title> got = new ArrayList<>();
            for (int i = 0; arr != null && i < arr.length(); i++) {
                Tmdb.Title t = Tmdb.fromJson(arr.optJSONObject(i));
                if (t == null) continue;
                String id = t.type + ":" + t.id;
                if (away.contains(id) || shown.contains(id)) continue;
                got.add(t);
            }
            if (got.size() < 3) return false;
            pool.addAll(got);
            JSONArray m = o.optJSONArray("mine");
            for (int i = 0; m != null && i < m.length(); i++) onMine.add(m.optString(i));
            page = Math.max(1, Math.min(o.optInt("page", 1), 20));
            relaxed = o.optBoolean("relaxed");
            if (pool.size() < POOL_LOW) refill(false);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Le soir, Lumen prépare Ciné-Match en coulisses (titres trouvés, affiches téléchargées) : à
     * l'ouverture, la première carte est déjà là. Au plus une fois toutes les 3 heures.
     */
    static void warm(MainActivity a) {
        if (live != null || a.prefs.tmdbKey().isEmpty()) return;
        long now = System.currentTimeMillis();
        java.io.File f = poolFile(a);
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        if (!MatchPolicy.warmNow(hour, f.isFile() ? f.lastModified() : 0, lastWarm, now)) return;
        lastWarm = now;
        SwipePanel p = new SwipePanel(a);
        p.headless = true;
        p.type = a.prefs.matchType();
        p.refill(false);
    }

    /** Les affiches des premiers titres probables, gardées sur la TV. */
    private void warmPosters() {
        List<Double> scores = poolScores();
        final List<String[]> paths = new ArrayList<>();
        List<Integer> idx = new ArrayList<>();
        for (int k = 0; k < scores.size(); k++) idx.add(k);
        final List<Double> sc = scores;
        java.util.Collections.sort(idx, new java.util.Comparator<Integer>() {
            @Override public int compare(Integer x, Integer y) { return Double.compare(sc.get(y), sc.get(x)); }
        });
        for (int k = 0; k < idx.size() && k < 6; k++) { Tmdb.Title t = pool.get(idx.get(k)); paths.add(new String[]{t.poster, t.backdrop}); }
        img.execute(new Runnable() {
            @Override public void run() { for (String[] pp : paths) { Tmdb.poster(pp[0], 500); Tmdb.poster(pp[1], 780); } }
        });
    }
}
