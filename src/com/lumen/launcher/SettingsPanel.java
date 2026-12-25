// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;


/** Panneau des réglages (à droite) et ses sous-pages : villes, applis masquées. */
final class SettingsPanel {
    private SettingsPanel() { }


    /** Ouvre les réglages (code PIN demandé s'il y en a un). */
    static void openSettings(final MainActivity a) {
        PinDialog.ask(a, L.t("Code pour les réglages"), new Runnable() {
            @Override public void run() { openUnlocked(a); }
        });
    }

    private static void openUnlocked(final MainActivity a) {
        FrameLayout o = a.openOverlay(new Runnable() {
            @Override public void run() {
                a.clockBox.setVisibility(a.prefs.showClock() ? View.VISIBLE : View.GONE);
                Sounds.get(a).apply(a.prefs);
                a.updateSoundButton();
                a.content.screen(); // clé TMDB ajoutée ou retirée
                a.rows.settle(); // le halo de la ligne suit « Effets visuels »
                if (!a.prefs.immersive()) a.immersive.clear(true);
                a.backdropChanged(); // « Couleurs accordées au fond » a pu changer
                SyncLink.stopFinding(a); // plus de recherche des autres TV une fois les réglages fermés
                a.rowRefreshers.clear();
            }
        });
        build(a, o);
    }

    // ------------------------------------------------------------------ écran : rubriques à gauche, lignes à droite

    /** Haut de la première rubrique et de la première ligne (écran de 1080). */
    private static final int TOP = 196, SIDE = 112, LINES_X = 720;
    private static Tile[] nav;
    /** La sélection est dans les lignes de droite (sinon : dans la colonne des rubriques). */
    private static boolean inside;
    private static Runnable pendingShow;

    private static void build(final MainActivity a, FrameLayout o) {
        FrameLayout screen = new FrameLayout(a);
        o.addView(screen, MainActivity.match());
        TextView title = a.text(76, "sans-serif-light", Palette.TEXT);
        title.setText(L.t("Réglages"));
        title.setLetterSpacing(-0.03f);
        FrameLayout.LayoutParams tl = MainActivity.wrap(Gravity.TOP | Gravity.START);
        tl.leftMargin = a.u(SIDE);
        tl.topMargin = a.u(64);
        screen.addView(title, tl);

        final Pane lines = new Pane(a);
        final LinearLayout card = a.panel();
        lines.addView(card, MainActivity.match());
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        float inset = Radius.PAD + GlassUi.INSET; // les filets, pas la colonne, s'alignent sur les marges de l'écran
        cl.leftMargin = a.u(LINES_X - inset);
        cl.rightMargin = a.u(SIDE - inset);
        screen.addView(lines, cl);

        Pane left = new Pane(a);
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout col = a.panel();
        int spill = a.u(GlassUi.INSET); // la plaque de la rubrique choisie dépasse du mot de chaque côté
        col.setPadding(spill, 0, spill, 0);
        col.setClipToPadding(false);
        col.setClipChildren(false);
        nav = new Tile[RUBRICS_ROOT.length];
        for (int i = 0; i < nav.length; i++) {
            final int target = RUBRICS_ROOT[i];
            final Tile t = nav[i] = Tile.word(a, L.t(TITLES[target]), 38 * a.unit * a.textScale, a.u(460));
            t.onFocus = new Runnable() { @Override public void run() { preview(a, card, target); } };
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { Sounds.get(a).tock(); page(a, card, target); }
            });
            t.setOnKeyListener(new View.OnKeyListener() {
                @Override public boolean onKey(View v, int code, android.view.KeyEvent e) {
                    if (code != android.view.KeyEvent.KEYCODE_DPAD_RIGHT) return false;
                    if (e.getAction() == android.view.KeyEvent.ACTION_DOWN) page(a, card, target);
                    return true;
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, a.u(66 * a.textScale));
            lp.bottomMargin = a.u(12);
            col.addView(t, lp);
        }
        sv.addView(col);
        left.addView(sv, MainActivity.match());
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(a.u(480) + 2 * spill, ViewGroup.LayoutParams.MATCH_PARENT);
        ll.leftMargin = a.u(SIDE) - spill;
        ll.topMargin = a.u(TOP);
        ll.bottomMargin = a.u(120);
        screen.addView(left, ll);

        TextView foot = a.text(20, "sans-serif", Palette.TEXT_3);
        foot.setText(L.t("Lumen ") + a.updater.currentVersion() + L.t(" · aucune publicité, aucune télémétrie"));
        FrameLayout.LayoutParams fl = MainActivity.wrap(Gravity.BOTTOM | Gravity.START);
        fl.leftMargin = a.u(SIDE);
        fl.bottomMargin = a.u(64);
        screen.addView(foot, fl);

        openCard = null;
        page = ROOT;
        inside = false;
        if (reopenPage > ROOT) { int p = reopenPage; reopenPage = -1; page(a, card, p); }
        else { reopenPage = -1; openCard = card; toNav(a); }
    }

    /** Moitié de l'écran dont la sélection ne sort pas toute seule (▲ en haut des lignes n'atterrit pas dans les rubriques). */
    private static final class Pane extends FrameLayout {
        Pane(MainActivity a) { super(a); }
        @Override public View focusSearch(View focused, int direction) {
            View next = super.focusSearch(focused, direction);
            return next != null && MainActivity.isInside(next, this) ? next : focused;
        }
    }

    /** Rubrique de premier niveau d'une page (Télécommande → Système). */
    private static int top(int which) {
        while (which != ROOT && PARENT[which] != ROOT) which = PARENT[which];
        return which;
    }

    private static Tile rubricTile(int which) {
        for (int i = 0; i < RUBRICS_ROOT.length; i++) if (RUBRICS_ROOT[i] == which) return nav[i];
        return nav[0];
    }

    /** La sélection revient dans la colonne des rubriques, sur celle dont on sort. */
    private static void toNav(MainActivity a) {
        inside = false;
        rubricTile(top(page)).requestFocus();
        keepLit();
    }

    /** Pendant qu'on est dans les lignes, leur rubrique reste éclairée. */
    private static void keepLit() {
        for (Tile t : nav) t.keep(inside && t == rubricTile(top(page)));
    }

    /** Une rubrique est sélectionnée : ses lignes apparaissent à droite, sans prendre la sélection. */
    private static void preview(final MainActivity a, final LinearLayout card, final int target) {
        if (pendingShow != null) a.h.removeCallbacks(pendingShow);
        if (page == target && card.getChildCount() > 0) return;
        pendingShow = new Runnable() {
            @Override public void run() {
                pendingShow = null;
                if (!card.isAttachedToWindow() || inside) return;
                fill(a, card, target, false);
            }
        };
        // touche maintenue : seules les lignes de la rubrique où l'on s'arrête sont construites
        a.h.postDelayed(pendingShow, 70);
    }

    /** Page à rouvrir après la reconstruction de l'interface (taille du texte, contraste). */
    static int reopenPage = -1;

    /** Rouvre les réglages sans redemander le code : on vient d'y être, l'interface a seulement été reconstruite. */
    static void reopen(MainActivity a) { if (reopenPage >= 0) openUnlocked(a); }

    /** Ouvre directement une page (assistant d'installation au premier démarrage). */
    static void openAt(MainActivity a, int which) { reopenPage = which; openUnlocked(a); }

    /** Applique tout de suite un changement de fond (source, heure, rythme). */
    static void applyWallChange(final MainActivity a) {
        for (String t : Library.themesFor(a.prefs.source())) a.online.refreshIfNeeded(t, false);
        a.wall.restart();
        a.updateWeatherFx();
        if (a.wall.usingFallback() && Library.themesFor(a.prefs.source()).length > 0) {
            String low = lowSpaceNotice(a);
            a.showNotice(low != null ? low : L.t("Téléchargement des photos en cours"));
        }
    }

    /** Message si la source choisie ne peut pas se télécharger faute de place sur la TV, sinon null. */
    static String lowSpaceNotice(MainActivity a) {
        for (String t : Library.themesFor(a.prefs.source()))
            if (a.online.lowSpace(t))
                return L.t("Plus assez de place sur la TV (") + Online.human(a.getFilesDir().getUsableSpace()) + L.t(" libres) · Réglages › Système › Stockage");
        return null;
    }

    // ------------------------------------------------------------------ pages

    // numéros repris dans SettingsIndex (recherche) : à garder identiques
    static final int ROOT = 0, FOND = 1, ACCUEIL = 2, VEILLE = 3, AMBIANCES = 4, SYSTEME = 5,
            ABOUT = 6, LICENCES = 7, CREDITS = 8, LICENCE_INTER = 9, CITIES = 10, HIDDEN = 11, SCREENSAVER = 12, LICENCE_GPL = 13, INSTALL = 14,
            PAYSAGES = 15, FOND_AVANCE = 16, PROFILS = 17, REPRENDRE = 18, LISIBILITE = 19, DIAG = 20, AFFICHE = 21, TOUCHES = 22, TOUCHE = 23, SONS = 24,
            NOTIFS = 25, NOTIF_APPS = 26, BOUTONS = 27, SYNC = 28, MAJ = 29, TELEPHONE = 30, MAISON = 31, ACCUEIL_AVANCE = 32;
    private static final String[] TITLES = {"Réglages", "Fonds et veille", "Accueil et applis", "Mode veille", "Ambiances",
            "Système", "À propos", "À propos et licences", "Crédits des fonds", "Police Inter", "Villes", "Applis masquées", "Économiseur d'écran", "Licence de Lumen", "Installation",
            "Paysages Lumen", "Avancé", "Profils", "Reprendre", "Langue et lisibilité", "Diagnostic", "À l'affiche", "Télécommande", "Fonction de la touche", "Sons",
            "Notifications", "Applis qui notifient", "Boutons de l'accueil", "Autres TV", "Mises à jour", "Téléphone", "Maison", "Avancé"};
    // fonds, veille et ambiances ensemble ; sons, langue et télécommande dans Système ; À propos sous les licences
    private static final int[] PARENT = {ROOT, ROOT, ROOT, FOND, FOND, ROOT, LICENCES, SYSTEME, LICENCES, LICENCES, FOND_AVANCE, ACCUEIL_AVANCE, VEILLE, LICENCES, DIAG,
            FOND, FOND, ROOT, ACCUEIL, SYSTEME, SYSTEME, ACCUEIL, SYSTEME, TOUCHES, SYSTEME,
            ROOT, NOTIFS, ACCUEIL, SYSTEME, SYSTEME, ROOT, ROOT, ACCUEIL};
    /** Les rubriques, dans l'ordre de la colonne de gauche. */
    private static final int[] RUBRICS_ROOT = {FOND, ACCUEIL, MAISON, NOTIFS, PROFILS, TELEPHONE, SYSTEME};
    private static boolean[] citiesChanged;
    private static int page = ROOT;
    private static LinearLayout openCard;

    /** Retour (ou ◀) dans les lignes : on remonte d'un niveau. false si on est déjà dans la colonne des rubriques. */
    static boolean back(MainActivity a) {
        if (!inSubPage()) return false;
        if (page == CITIES && citiesChanged != null && citiesChanged[0]) a.online.refreshIfNeeded(Online.VIDEO, true);
        if (PARENT[page] == ROOT) toNav(a); else page(a, openCard, PARENT[page]);
        return true;
    }

    static boolean inSubPage() { return openCard != null && openCard.isAttachedToWindow() && inside; }

    /**
     * Colonne qui défile (sans barre, bords estompés) remplissant la carte des réglages. Tant qu'il
     * reste des lignes plus bas, un petit chevron l'indique en bas de la carte.
     */
    static LinearLayout scrollColumn(MainActivity a, LinearLayout card, int top) {
        final Runnable[] onScroll = new Runnable[1];
        final ScrollView sv = new ScrollView(a) {
            @Override protected void onScrollChanged(int l, int t, int ol, int ot) {
                super.onScrollChanged(l, t, ol, ot);
                if (onScroll[0] != null) onScroll[0].run();
            }
        };
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalFadingEdgeEnabled(true);
        sv.setFadingEdgeLength(a.u(70));
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setPadding(a.u(24), a.u(top), a.u(24), a.u(48));
        sv.addView(col);
        FrameLayout holder = new FrameLayout(a);
        holder.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        final ImageView more = new ImageView(a);
        more.setImageDrawable(new Glyph(Glyph.CHEVRON_DOWN, Palette.TEXT_2));
        more.setAlpha(0f);
        more.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(a.u(36), a.u(36), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        ml.bottomMargin = a.u(10);
        holder.addView(more, ml);
        final Runnable check = new Runnable() {
            @Override public void run() {
                Boolean want = sv.canScrollVertically(1);
                if (want.equals(more.getTag())) return;
                more.setTag(want);
                more.animate().alpha(want ? 1f : 0f).setDuration(Motion.FAST).start();
            }
        };
        onScroll[0] = check;
        col.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) { sv.post(check); }
        });
        card.addView(holder, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return col;
    }

    /** Cadre commun : liste qui défile, arrivée en glissant ; le nom de la page en tête des sous-pages (celui d'une rubrique est déjà à gauche). */
    private static LinearLayout frame(final MainActivity a, final LinearLayout card, int which) {
        int from = page;
        if (which != SYNC) SyncLink.stopFinding(a); // la recherche des autres TV ne vit que sur leur page
        page = which;
        openCard = card;
        card.removeAllViews();
        a.rowRefreshers.clear();
        boolean sub = PARENT[which] != ROOT;
        LinearLayout col = scrollColumn(a, card, sub ? 78 : TOP - 14);
        if (sub) {
            TextView title = a.text(46, "sans-serif-light", Palette.TEXT);
            title.setText("‹  " + L.t(TITLES[which]));
            title.setPadding(a.u(GlassUi.INSET), 0, 0, a.u(44));
            col.addView(title);
        }
        // glisse depuis la droite en entrant dans une sous-page, depuis la gauche en revenant
        int move = PARENT[which] == from ? 48 : PARENT[from] == which && from != ROOT ? -48 : 0; // d'une rubrique à l'autre : un simple fondu
        col.setTranslationX(a.u(move));
        col.setAlpha(0f);
        col.animate().translationX(0).alpha(1f).setDuration(Motion.FAST).setInterpolator(new DecelerateInterpolator(2f)).start();
        return col;
    }

    private static void focusFirst(LinearLayout col, View preferred) {
        if (preferred != null) { preferred.requestFocus(); return; }
        for (int i = 0; i < col.getChildCount(); i++) if (col.getChildAt(i).isFocusable()) { col.getChildAt(i).requestFocus(); return; }
    }

    /** Ligne à interrupteur : get lit l'état, toggle le change (puis les lignes se rafraîchissent). */
    private static LinearLayout toggle(final MainActivity a, String label, GlassUi.Bool get, final Runnable toggle) {
        return a.ui.toggleRow(label, get, new View.OnClickListener() {
            @Override public void onClick(View v) { toggle.run(); }
        });
    }

    /** Position d'une valeur dans un tableau de choix (0 si absente). */
    private static int indexOf(int[] values, int v) {
        for (int i = 0; i < values.length; i++) if (values[i] == v) return i;
        return 0;
    }

    /** Phrase d'aide discrète en bas d'une page. */
    private static void hint(MainActivity a, LinearLayout col, String text) {
        TextView t = a.text(21, "sans-serif", Palette.TEXT_3);
        t.setText(text);
        t.setLineSpacing(0, 1.25f);
        t.setPadding(a.u(32), a.u(28), a.u(32), 0);
        col.addView(t);
    }

    /** Ligne de rubrique : nom, état actuel, et « › ». */
    private static LinearLayout rubric(final MainActivity a, final LinearLayout card, String label, MainActivity.Value value, final int target) {
        final MainActivity.Value v = value;
        LinearLayout row = a.listRow(label, new MainActivity.Value() {
            @Override public String get() { return (v == null ? "" : v.get() + "   ") + "›"; }
        }, new View.OnClickListener() {
            @Override public void onClick(View view) { page(a, card, target); }
        });
        RUBRICS.put(row, target);
        return row;
    }

    /** Rubrique → page qu'elle ouvre : au retour d'une sous-page, la sélection revient sur sa rubrique. */
    private static final java.util.Map<View, Integer> RUBRICS = new java.util.WeakHashMap<>();

    /** Ligne de rubrique de col qui mène à la page target (null s'il n'y en a pas). */
    private static View rubricFor(ViewGroup col, int target) {
        for (int i = 0; i < col.getChildCount(); i++) {
            View c = col.getChildAt(i);
            Integer t = RUBRICS.get(c);
            if (t != null && t == target && c.isFocusable()) return c;
            if (c instanceof ViewGroup) { View in = rubricFor((ViewGroup) c, target); if (in != null) return in; }
        }
        return null;
    }

    /** Ouvre une page et y entre : la sélection va sur sa première ligne (ou sur la rubrique d'où l'on remonte). */
    static void page(final MainActivity a, final LinearLayout card, final int which) {
        if (pendingShow != null) { a.h.removeCallbacks(pendingShow); pendingShow = null; }
        fill(a, card, which, true);
    }

    private static void fill(final MainActivity a, final LinearLayout card, final int which, boolean enter) {
        // on remonte d'une sous-page dans le même panneau : la sélection reviendra sur sa rubrique,
        // pas en haut de la page (Système › Télécommande › Retour → « Télécommande »)
        final int from = openCard == card && card.isAttachedToWindow() && page != which ? page : -1;
        final LinearLayout col = frame(a, card, which);
        inside = enter;
        keepLit();
        View focus = null;
        switch (which) {
            case PROFILS: {
                col.addView(a.listRow(L.t("Gérer les profils"), new MainActivity.Value() {
                    @Override public String get() { return a.prefs.hasProfiles() ? a.prefs.activeProfileName() : "Un seul"; }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { a.closeOverlay(false); ProfilePanel.manage(a); }
                }), a.rowLp());
                hint(a, col, L.t("Chacun ses favoris, son fond et ses goûts ; un profil enfant ne montre que les applis choisies."));
                break;
            }
            case TELEPHONE: {
                col.addView(a.listRow(L.t("Relier un téléphone"), new MainActivity.Value() {
                    @Override public String get() { return a.phone.connected() ? "Connecté" : "QR code"; }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { PhonePanel.openPhonePanel(a); }
                }), a.rowLp());
                hint(a, col, L.t("Télécommande, clavier et réglages depuis le téléphone, sans rien installer."));
                break;
            }
            case FOND: {
                col.addView(a.ui.choiceRow(L.t("Source"), L.all(Prefs.SRC_NAMES), new GlassUi.IntValue() {
                    @Override public int get() { return a.prefs.source(); }
                }, new GlassUi.IntSetter() {
                    @Override public void set(int i) { a.prefs.setSource(i); applyWallChange(a); }
                }), a.rowLp());
                final String[] intervalNames = new String[Prefs.INTERVALS.length];
                for (int i = 0; i < intervalNames.length; i++) {
                    int sec = Prefs.INTERVALS[i];
                    intervalNames[i] = sec <= 0 ? L.t("Jamais") : sec < 60 ? L.t("Toutes les ") + sec + L.t(" s") : L.t("Toutes les ") + (sec / 60) + L.t(" min");
                }
                col.addView(a.ui.choiceRow(L.t("Changer de fond"), intervalNames, new GlassUi.IntValue() {
                    @Override public int get() { return indexOf(Prefs.INTERVALS, a.prefs.intervalSeconds()); }
                }, new GlassUi.IntSetter() {
                    @Override public void set(int i) { a.prefs.setIntervalSeconds(Prefs.INTERVALS[i]); applyWallChange(a); }
                }), a.rowLp());
                col.addView(rubric(a, card, L.t("Paysages Lumen"), new MainActivity.Value() {
                    @Override public String get() { return a.prefs.livingScenes() ? "Animés" : "Fixes"; }
                }, PAYSAGES), a.rowLp());
                col.addView(a.listRow(L.t("Choisir les fonds"), new MainActivity.Value() {
                    @Override public String get() { return "Galerie"; }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        // fonds vidéo : on choisit sur aperçus avant tout téléchargement
                        if (a.prefs.source() == Prefs.SRC_VIDEO) VideoPicker.open(a, Online.SCOPE_FONDS, null);
                        else GalleryPanel.openGallery(a);
                    }
                }), a.rowLp());
                col.addView(a.section(L.t("Plus")));
                col.addView(rubric(a, card, L.t("Mode veille"), new MainActivity.Value() {
                    @Override public String get() { int m = a.prefs.ambientMinutes(); return m <= 0 ? L.t("Jamais") : m + L.t(" min"); }
                }, VEILLE), a.rowLp());
                col.addView(rubric(a, card, L.t("Ambiances"), new MainActivity.Value() {
                    @Override public String get() { return a.prefs.ambianceSound() ? L.t("Avec le son") : L.t("Sans le son"); }
                }, AMBIANCES), a.rowLp());
                col.addView(rubric(a, card, L.t("Avancé"), new MainActivity.Value() {
                    @Override public String get() { return (a.prefs.video4k() ? "4K" : "HD") + " · " + a.prefs.videoDiskGb() + " Go"; }
                }, FOND_AVANCE), a.rowLp());
                break;
            }
            case PAYSAGES: {
                col.addView(toggle(a, L.t("Paysages Lumen animés"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.livingScenes(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setLivingScenes(!a.prefs.livingScenes()); a.wall.restart(); }
                }), a.rowLp());
                if (a.weather.hasCity()) {
                    col.addView(toggle(a, L.t("Météo dans le paysage"), new GlassUi.Bool() {
                        @Override public boolean get() { return a.prefs.weatherFx(); }
                    }, new Runnable() {
                        @Override public void run() { a.prefs.setWeatherFx(!a.prefs.weatherFx()); a.updateWeatherFx(); }
                    }), a.rowLp());
                } else {
                    col.addView(a.listRow(L.t("Météo dans le paysage"), new MainActivity.Value() {
                        @Override public String get() { return "Choisir une ville d'abord"; }
                    }, new View.OnClickListener() {
                        @Override public void onClick(View v) { CityPanel.openCityInput(a); }
                    }), a.rowLp());
                }
                col.addView(toggle(a, L.t("Décors de saison"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.seasonal(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setSeasonal(!a.prefs.seasonal()); a.updateWeatherFx(); }
                }), a.rowLp());
                hint(a, col, L.t("Les paysages suivent le soleil de ta ville ; animés, les nuages et l'eau bougent."));
                break;
            }
            case FOND_AVANCE: {
                col.addView(toggle(a, L.t("Suivre l'heure de la journée"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.followTime(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setFollowTime(!a.prefs.followTime()); applyWallChange(a); }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Fonds vidéo"), new MainActivity.Value() {
                    @Override public String get() { return "Aperçus"; }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { VideoPicker.open(a, Online.SCOPE_FONDS, null); }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Fond suivant"), null, new View.OnClickListener() {
                    @Override public void onClick(View v) { a.wall.next(); a.showNotice("Fond suivant"); }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Masquer ce fond"), null, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        WallItem c = a.wall.current();
                        if (c == null) return;
                        a.wall.hideCurrent();
                        a.showNotice("« " + c.title + L.t(" » ne s'affichera plus"));
                    }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Fonds masqués"), new MainActivity.Value() {
                    @Override public String get() {
                        int n = a.prefs.hiddenWalls().size();
                        return n == 0 ? L.t("Aucun") : n + L.t(" · Tout réafficher");
                    }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (a.prefs.hiddenWalls().isEmpty()) return;
                        a.prefs.unhideAllWalls();
                        a.wall.refreshList();
                        a.showNotice(L.t("Tous les fonds sont de nouveau affichés"));
                    }
                }), a.rowLp());
                col.addView(toggle(a, L.t("Vidéos en 4K"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.video4k(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setVideo4k(!a.prefs.video4k()); }
                }), a.rowLp());
                final String[] diskNames = new String[Prefs.DISK_GB.length];
                for (int i = 0; i < diskNames.length; i++) diskNames[i] = Prefs.DISK_GB[i] + L.t(" Go");
                col.addView(a.ui.choiceRow(L.t("Espace pour les vidéos"), diskNames, new GlassUi.IntValue() {
                    @Override public int get() { return indexOf(Prefs.DISK_GB, a.prefs.videoDiskGb()); }
                }, new GlassUi.IntSetter() {
                    @Override public void set(int i) { a.prefs.setVideoDiskGb(Prefs.DISK_GB[i]); }
                }), a.rowLp());
                col.addView(a.ui.choiceRow(L.t("Thème des vidéos"), L.all(Prefs.VT_NAMES), new GlassUi.IntValue() {
                    @Override public int get() { return a.prefs.videoTheme(); }
                }, new GlassUi.IntSetter() {
                    @Override public void set(int i) { a.prefs.setVideoTheme(i); a.online.refreshIfNeeded(Online.VIDEO, true); }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Villes"), new MainActivity.Value() {
                    @Override public String get() {
                        int n = a.prefs.cities().size();
                        return n == Online.CITIES.length ? L.t("Toutes") : n + L.t(" sur ") + Online.CITIES.length;
                    }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { fillCities(a, card); }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Télécharger de nouveaux fonds"), new MainActivity.Value() {
                    @Override public String get() {
                        String[] th = Library.themesFor(a.prefs.source());
                        if (th.length == 0) return "—";
                        for (String t : th) if (a.online.isBusy(t)) return a.online.status(t);
                        return a.online.status(th[0]);
                    }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        String[] th = Library.themesFor(a.prefs.source());
                        if (th.length == 0) { a.showNotice(L.t("Uniquement pour les sources photo")); return; }
                        for (String t : th) a.online.refreshIfNeeded(t, true);
                        a.showNotice(L.t("Téléchargement lancé"));
                    }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Pexels"), new MainActivity.Value() {
                    @Override public String get() { return a.prefs.pexelsKey().isEmpty() ? "Désactivé · ajouter une clé" : "Activé"; }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { KeyPanel.open(a, KeyPanel.PEXELS); }
                }), a.rowLp());
                break;
            }
            case ACCUEIL: {
                col.addView(rubric(a, card, L.t("Boutons de l'accueil"), new MainActivity.Value() {
                    @Override public String get() {
                        int n = 0;
                        for (String id : HomeButtons.IDS) if (a.prefs.button(id)) n++;
                        return n + L.t(" sur ") + HomeButtons.IDS.length;
                    }
                }, BOUTONS), a.rowLp());
                col.addView(rubric(a, card, L.t("Reprendre"), new MainActivity.Value() {
                    @Override public String get() { return a.prefs.topShelf() ? "Activé" : "Désactivé"; }
                }, REPRENDRE), a.rowLp());
                col.addView(rubric(a, card, L.t("À l'affiche"), new MainActivity.Value() {
                    @Override public String get() { return a.prefs.tmdbKey().isEmpty() ? "Désactivé" : a.prefs.tmdbOwnKey().isEmpty() ? "Clé partagée" : "Ma clé"; }
                }, AFFICHE), a.rowLp());
                col.addView(rubric(a, card, L.t("Avancé"), null, ACCUEIL_AVANCE), a.rowLp());
                break;
            }
            case ACCUEIL_AVANCE: {
                col.addView(toggle(a, L.t("Bandeau d'accueil"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.greeting(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setGreeting(!a.prefs.greeting()); a.refreshGreeting(); }
                }), a.rowLp());
                col.addView(toggle(a, L.t("Horloge"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.showClock(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setShowClock(!a.prefs.showClock()); }
                }), a.rowLp());
                col.addView(toggle(a, L.t("Estomper l'interface au repos"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.idleFade(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setIdleFade(!a.prefs.idleFade()); }
                }), a.rowLp());
                col.addView(toggle(a, L.t("Applis selon l'heure"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.habitsOn(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setHabitsOn(!a.prefs.habitsOn()); a.markAppsDirty(); }
                }), a.rowLp());
                // halo sous le mot choisi et couleurs accordées au fond : d'un seul interrupteur
                col.addView(toggle(a, L.t("Effets visuels"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.appGlow() || a.prefs.tintUi(); }
                }, new Runnable() {
                    @Override public void run() {
                        boolean on = !(a.prefs.appGlow() || a.prefs.tintUi());
                        a.prefs.setAppGlow(on);
                        a.prefs.setTintUi(on);
                    }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Applis masquées"), new MainActivity.Value() {
                    @Override public String get() { int n = a.prefs.hiddenApps().size(); return n == 0 ? "Aucune" : String.valueOf(n); }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { if (!a.prefs.hiddenApps().isEmpty()) fillHiddenApps(a, card); }
                }), a.rowLp());
                break;
            }
            case AFFICHE: {
                final boolean hasKey = !a.prefs.tmdbKey().isEmpty();
                col.addView(a.listRow(L.t("Ma clé TMDB"), new MainActivity.Value() {
                    @Override public String get() {
                        String k = a.prefs.tmdbOwnKey();
                        return k.isEmpty() ? L.t("Aucune · OK pour en saisir une") : "····" + k.substring(Math.max(0, k.length() - 4)) + L.t(" · OK pour changer");
                    }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { KeyPanel.open(a, KeyPanel.TMDB); }
                }), a.rowLp());
                col.addView(toggle(a, L.t("Clé partagée du projet Lumen"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.tmdbSharedOk(); }
                }, new Runnable() {
                    @Override public void run() {
                        a.prefs.setTmdbSharedOk(!a.prefs.tmdbSharedOk());
                        if (a.prefs.tmdbSharedOk() && a.prefs.tmdbSharedKey().isEmpty()) new Thread(new Runnable() {
                            @Override public void run() { a.updater.refreshServices(); a.h.post(new Runnable() { @Override public void run() { page(a, card, AFFICHE); } }); }
                        }, "lumen-services").start();
                        else page(a, card, AFFICHE);
                    }
                }), a.rowLp());
                if (!a.prefs.tmdbOwnKey().isEmpty()) hint(a, col, L.t("Ta clé passe avant la clé partagée."));
                else if (a.prefs.tmdbSharedOk() && a.prefs.tmdbSharedKey().isEmpty()) hint(a, col, L.t("Le projet ne fournit pas de clé pour l'instant : « À l'affiche » reste fermé sans clé personnelle."));
                if (hasKey) {
                    col.addView(a.listRow(L.t("Ouvrir À l'affiche"), null, new View.OnClickListener() {
                        @Override public void onClick(View v) { a.closeOverlay(false); RecoPanel.open(a); }
                    }), a.rowLp());
                    col.addView(a.section(L.t("Vie privée")));
                    col.addView(a.listRow(L.t("Historique « Pour toi »"), new MainActivity.Value() {
                        @Override public String get() { int n = a.prefs.recoHistory().size(); return n == 0 ? "Vide" : n + (n > 1 ? " titres" : " titre") + " · OK pour effacer"; }
                    }, new View.OnClickListener() {
                        @Override public void onClick(View v) { a.prefs.clearRecoHistory(); a.showNotice("Historique « Pour toi » effacé"); }
                    }), a.rowLp());
                    col.addView(a.actionRow(L.t("Tout désactiver"), null, new View.OnClickListener() {
                        @Override public void onClick(View v) { a.prefs.setTmdbKey(""); a.prefs.setTmdbSharedOk(false); a.prefs.clearRecoHistory(); page(a, card, AFFICHE); a.showNotice("À l'affiche désactivé · Lumen ne contacte plus TMDB"); }
                    }, true), a.rowLp());
                    hint(a, col, L.t("« Pour toi » reste sur la TV : TMDB ne sait jamais ce que tu regardes."));
                } else {
                    hint(a, col, L.t("Films et séries du moment, filtrés sur tes applis : active la clé partagée, ou saisis ta clé TMDB."));
                }
                break;
            }
            case REPRENDRE: {
                col.addView(toggle(a, L.t("Rangée Reprendre"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.topShelf(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setTopShelf(!a.prefs.topShelf()); a.shelf.reload(); }
                }), a.rowLp());
                if (a.prefs.topShelf() && !WatchNext.granted(a)) {
                    col.addView(a.listRow(L.t("Autorisation « programmes TV »"), new MainActivity.Value() {
                        @Override public String get() { return "À donner · OK"; }
                    }, new View.OnClickListener() {
                        @Override public void onClick(View v) { a.requestWatchNext(); }
                    }), a.rowLp());
                }
                col.addView(toggle(a, L.t("Affiches des épisodes"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.shelfPosters(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setShelfPosters(!a.prefs.shelfPosters()); a.shelf.reload(); }
                }), a.rowLp());
                col.addView(toggle(a, L.t("Fond de l'épisode en cours"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.immersive(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setImmersive(!a.prefs.immersive()); }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Historique complet pour Reprendre"), new MainActivity.Value() {
                    @Override public String get() { return ResumePanel.usageAllowed(a) ? "Autorisé" : "Non autorisé · OK pour autoriser"; }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (ResumePanel.usageAllowed(a)) return;
                        try {
                            Intent i = new Intent("android.settings.USAGE_ACCESS_SETTINGS");
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            a.startActivity(i);
                        } catch (Exception e) { a.showNotice(L.t("À autoriser par ADB : Réglages › Système › Installation")); }
                    }
                }), a.rowLp());
                hint(a, col, L.t("Les épisodes en cours de l'appli sélectionnée s'affichent au-dessus."));
                break;
            }
            case LISIBILITE: {
                col.addView(a.ui.choiceRow(L.t("Langue"), Lang.NAMES, new GlassUi.IntValue() {
                    @Override public int get() { return Math.max(0, java.util.Arrays.asList(Lang.CODES).indexOf(a.prefs.lang())); }
                }, new GlassUi.IntSetter() {
                    @Override public void set(int i) { a.prefs.setLang(Lang.CODES[i]); a.restyle(); }
                }), a.rowLp());
                col.addView(a.ui.choiceRow(L.t("Taille du texte"), L.all(Prefs.TEXT_SCALE_NAMES), new GlassUi.IntValue() {
                    @Override public int get() { return a.prefs.textScale(); }
                }, new GlassUi.IntSetter() {
                    @Override public void set(int i) { a.prefs.setTextScale(i); a.restyle(); }
                }), a.rowLp());
                col.addView(toggle(a, L.t("Contraste renforcé"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.highContrast(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setHighContrast(!a.prefs.highContrast()); a.restyle(); }
                }), a.rowLp());
                hint(a, col, L.t("Avec TalkBack (Paramètres de la TV › Accessibilité), chaque élément est annoncé avec sa valeur."));
                break;
            }
            case SONS: {
                col.addView(toggle(a, L.t("Sons de l'interface"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.sounds(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setSounds(!a.prefs.sounds()); Sounds.get(a).apply(a.prefs); }
                }), a.rowLp());
                col.addView(a.ui.choiceRow(L.t("Jeu de sons"), L.all(SoundDesign.THEME_NAMES), new GlassUi.IntValue() {
                    @Override public int get() { return a.prefs.soundTheme(); }
                }, new GlassUi.IntSetter() {
                    @Override public void set(int i) { a.prefs.setSoundTheme(i); Sounds.get(a).apply(a.prefs); Sounds.get(a).preview(); }
                }), a.rowLp());
                col.addView(a.ui.choiceRow(L.t("Volume"), L.all(SoundDesign.VOLUME_NAMES), new GlassUi.IntValue() {
                    @Override public int get() { return a.prefs.soundVolume(); }
                }, new GlassUi.IntSetter() {
                    @Override public void set(int i) { a.prefs.setSoundVolume(i); Sounds.get(a).apply(a.prefs); Sounds.get(a).preview(); }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Écouter"), null, new View.OnClickListener() {
                    @Override public void onClick(View v) { Sounds.get(a).preview(); }
                }), a.rowLp());
                hint(a, col, L.t("◀ ▶ changent le jeu ou le volume : tu l'entends aussitôt. Seuls les sons de Lumen changent."));
                break;
            }
            case BOUTONS: {
                for (int i = 0; i < HomeButtons.IDS.length; i++) {
                    final String id = HomeButtons.IDS[i];
                    String when = HomeButtons.WHEN[i];
                    String label = L.t(HomeButtons.NAMES[i]) + (when.isEmpty() ? "" : " · " + L.t(when));
                    col.addView(toggle(a, label, new GlassUi.Bool() {
                        @Override public boolean get() { return a.prefs.button(id); }
                    }, new Runnable() {
                        @Override public void run() {
                            boolean on = !a.prefs.button(id);
                            if (HomeButtons.HOUSE.equals(id)) {
                                a.setHouseButton(on);
                                if (on && !a.prefs.haConfigured()) a.showNotice(L.t("À relier depuis le téléphone : Plus › Home Assistant"));
                            } else {
                                a.prefs.setButton(id, on);
                                a.updateSoundButton(); // pictogramme du haut-parleur, puis tous les boutons
                            }
                            if (HomeButtons.SETTINGS.equals(id) && !on)
                                a.showNotice(L.t("Réglages toujours là : touche Menu, ou ▼ puis rechercher « réglages »"), 5000);
                        }
                    }), a.rowLp());
                }
                hint(a, col, L.t("Chaque bouton rond s'affiche ou se masque, pour ce profil. Réglages masqués : touche Menu."));
                break;
            }
            case MAISON: {
                if (!a.prefs.haConfigured()) {
                    col.addView(a.listRow(L.t("Relier Home Assistant"), new MainActivity.Value() {
                        @Override public String get() { return L.t("Depuis le téléphone"); }
                    }, new View.OnClickListener() {
                        @Override public void onClick(View v) { PhonePanel.openPhonePanel(a); }
                    }), a.rowLp());
                    hint(a, col, L.t("Lumières, volets, sonnette et soirée film : relie d'abord ton Home Assistant."));
                    break;
                }
                final java.util.List<String[]> cams = DoorCamera.cameras();
                final String[] camNames = new String[cams.size() + 2];
                camNames[0] = L.t("Automatique");
                camNames[1] = L.t("Jamais");
          for (int i = 0; i < cams.size(); i++) camNames[i + 2] = cams.get(i)[1];
                col.addView(a.ui.choiceRow(L.t("Caméra quand on sonne"), camNames, new GlassUi.IntValue() {
                    @Override public int get() {
                        if (!a.prefs.doorCamera()) return 1;
                  for (int i = 0; i < cams.size(); i++) if (cams.get(i)[0].equals(a.prefs.doorCameraId())) return i + 2;
                        return 0;
                    }
                }, new GlassUi.IntSetter() {
                    @Override public void set(int i) { a.prefs.setDoorCamera(i != 1, i < 2 ? "" : cams.get(i - 2)[0]); }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Essayer la caméra"), null, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        String cam = DoorCamera.forBell(a.prefs, "event.sonnette", "");
                        if (!DoorCamera.show(a, L.t("On sonne à la porte"), L.t("Essai · Retour pour fermer"), cam))
                            a.showNotice(cams.isEmpty() ? L.t("Aucune caméra trouvée dans Home Assistant") : L.t("Choisis la caméra de la porte juste au-dessus"), 4000);
                    }
                }), a.rowLp());
                col.addView(toggle(a, L.t("Alertes de la maison"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.haAlerts(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setHaAlerts(!a.prefs.haAlerts()); }
                }), a.rowLp());
                col.addView(a.section(L.t("Soirée film")));
                final java.util.List<String> rooms = FilmPlan.rooms(HaStates.cached());
                String guess = FilmPlan.room(HaStates.cached(), "");
                final String[] roomNames = new String[rooms.size() + 1];
                roomNames[0] = guess.isEmpty() ? L.t("Aucune") : L.t("Automatique") + " (" + guess + ")";
                for (int i = 0; i < rooms.size(); i++) roomNames[i + 1] = rooms.get(i);
                col.addView(a.ui.choiceRow(L.t("Pièce de la TV"), roomNames, new GlassUi.IntValue() {
                    @Override public int get() { return rooms.indexOf(a.prefs.filmRoom()) + 1; }
                }, new GlassUi.IntSetter() {
                    @Override public void set(int i) { a.prefs.setFilmRoom(i == 0 ? "" : rooms.get(i - 1)); a.markScenes(); }
                }), a.rowLp());
                final java.util.List<AppRepo.App> apps = MovieNight.apps(a);
                final String[] appNames = new String[apps.size() + 1];
                appNames[0] = L.t("La dernière utilisée");
                for (int i = 0; i < apps.size(); i++) appNames[i + 1] = apps.get(i).label;
                col.addView(a.ui.choiceRow(L.t("Appli à ouvrir"), appNames, new GlassUi.IntValue() {
                    @Override public int get() {
                        for (int i = 0; i < apps.size(); i++) if (apps.get(i).pkg.equals(a.prefs.filmApp())) return i + 1;
                        return 0;
                    }
                }, new GlassUi.IntSetter() {
                    @Override public void set(int i) { a.prefs.setFilmApp(i == 0 ? "" : apps.get(i - 1).pkg); a.markScenes(); }
                }), a.rowLp());
                col.addView(toggle(a, L.t("Fermer les volets"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.filmCovers(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setFilmCovers(!a.prefs.filmCovers()); a.markScenes(); }
                }), a.rowLp());
                hint(a, col, L.t("Un appui sur « Soirée film », dans la rangée Maison : la lumière baisse dans cette pièce, les volets se ferment, l'appli s'ouvre. La lumière revient quand tu reviens sur l'accueil."));
                // caméras pas encore lues (Lumen vient de démarrer) : la page se complète dès qu'elles arrivent
                if (cams.isEmpty()) DoorCamera.refresh(a, new Runnable() {
                    @Override public void run() { if (!DoorCamera.cameras().isEmpty() && page == MAISON && openCard == card && card.isAttachedToWindow()) fill(a, card, MAISON, inside); }
                });
                break;
            }
            case NOTIFS: {
                col.addView(toggle(a, L.t("Afficher les notifications sur l'accueil"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.notifyOn(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setNotifyOn(!a.prefs.notifyOn()); a.notify.updateBell(); if (!a.prefs.notifyOn()) a.notify.hideCard(); }
                }), a.rowLp());
                final boolean granted = NotifyService.granted(a);
                col.addView(a.listRow(L.t("Accès aux notifications"), new MainActivity.Value() {
                    @Override public String get() { return NotifyService.granted(a) ? L.t("Autorisé") : L.t("À autoriser · OK"); }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (NotifyService.granted(a)) { a.showNotice(L.t("Lumen a déjà accès aux notifications")); return; }
                        if (NotifyService.grantSelf(a)) { a.showNotice(L.t("Accès aux notifications autorisé")); page(a, card, NOTIFS); return; }
                        if (NotifyService.openSystemScreen(a)) { a.closeOverlay(false); a.showNotice(L.t("Autorisez « Lumen » dans la liste"), 4000); return; }
                        a.showNotice(L.t("Cette TV cache le réglage : voir la commande ci-dessous"), 4000);
                    }
                }), a.rowLp());
                final String[] secNames = new String[NotifyPolicy.SECONDS.length];
                for (int i = 0; i < secNames.length; i++) secNames[i] = NotifyPolicy.SECONDS[i] + L.t(" s");
                col.addView(a.ui.choiceRow(L.t("Durée à l'écran"), secNames, new GlassUi.IntValue() {
                    @Override public int get() { return NotifyPolicy.secondsIndex(a.prefs.notifySeconds()); }
                }, new GlassUi.IntSetter() {
                    @Override public void set(int i) { a.prefs.setNotifySeconds(NotifyPolicy.SECONDS[i]); }
                }), a.rowLp());
                col.addView(rubric(a, card, L.t("Applis qui notifient"), new MainActivity.Value() {
                    @Override public String get() { int n = a.prefs.notifyMuted().size(); return n == 0 ? L.t("Toutes") : n + (n > 1 ? L.t(" coupées") : L.t(" coupée")); }
                }, NOTIF_APPS), a.rowLp());
                hint(a, col, granted
                        ? L.t("Les nouveautés des applis s'affichent sur l'accueil, puis restent dans le volet (▲ depuis les boutons du haut).")
                        : L.t("Android doit d'abord autoriser Lumen à lire les notifications. Si la TV ne propose pas l'écran d'autorisation, depuis un ordinateur : ") + NotifyService.adbCommand(a));
                break;
            }
            case NOTIF_APPS: {
                java.util.List<String> pkgs = new java.util.ArrayList<>(a.prefs.notifySeen());
                final java.util.Map<String, String> names = new java.util.HashMap<>();
                for (String p : pkgs) names.put(p, Install.label(a, p));
                java.util.Collections.sort(pkgs, new java.util.Comparator<String>() {
                    @Override public int compare(String x, String y) { return names.get(x).compareToIgnoreCase(names.get(y)); }
                });
                for (final String p : pkgs) {
                    col.addView(toggle(a, names.get(p), new GlassUi.Bool() {
                        @Override public boolean get() { return !a.prefs.notifyMuted().contains(p); }
                    }, new Runnable() {
                        @Override public void run() { a.prefs.setNotifyMuted(p, !a.prefs.notifyMuted().contains(p)); a.notify.updateBell(); }
                    }), a.rowLp());
                }
                hint(a, col, pkgs.isEmpty() ? L.t("Chaque appli apparaît ici dès sa première notification : tu pourras alors la couper.")
                        : L.t("Une appli coupée n'apparaît plus sur l'accueil ni sous la cloche."));
                break;
            }
            case VEILLE: {
                final String[] afterNames = new String[Prefs.AMBIENT_MIN.length];
                for (int i = 0; i < afterNames.length; i++) afterNames[i] = Prefs.AMBIENT_MIN[i] <= 0 ? L.t("Jamais") : Prefs.AMBIENT_MIN[i] + L.t(" min sans activité");
                col.addView(a.ui.choiceRow(L.t("Activer après"), afterNames, new GlassUi.IntValue() {
                    @Override public int get() { return indexOf(Prefs.AMBIENT_MIN, a.prefs.ambientMinutes()); }
                }, new GlassUi.IntSetter() {
                    @Override public void set(int i) { a.prefs.setAmbientMinutes(Prefs.AMBIENT_MIN[i]); }
                }), a.rowLp());
                final String[] veilleNames = new String[Prefs.VEILLE_CHOICES.length];
                for (int i = 0; i < veilleNames.length; i++) veilleNames[i] = Prefs.veilleName(Prefs.VEILLE_CHOICES[i]);
                col.addView(a.ui.choiceRow(L.t("Images du mode veille"), veilleNames, new GlassUi.IntValue() {
                    @Override public int get() { return indexOf(Prefs.VEILLE_CHOICES, a.prefs.veilleSource()); }
                }, new GlassUi.IntSetter() {
                    @Override public void set(int i) {
                        int next = Prefs.VEILLE_CHOICES[i];
                        a.prefs.setVeilleSource(next);
                        if (next >= 0) for (String t : Library.themesFor(Library.veilleSource(a.prefs))) a.online.refreshIfNeeded(t, false);
                    }
                }), a.rowLp());
                final String[] nightNames = new String[Prefs.NIGHT_HOURS.length];
                for (int i = 0; i < nightNames.length; i++) {
                    int hh = Prefs.NIGHT_HOURS[i];
                    nightNames[i] = hh < 0 ? L.t("Désactivé") : (hh == 0 ? L.t("De minuit") : L.t("De ") + hh + L.t(" h")) + L.t(" à 7 h");
                }
                col.addView(a.ui.choiceRow(L.t("Écran de nuit"), nightNames, new GlassUi.IntValue() {
                    @Override public int get() { return indexOf(Prefs.NIGHT_HOURS, a.prefs.nightHour()); }
                }, new GlassUi.IntSetter() {
                    @Override public void set(int i) { a.prefs.setNightHour(Prefs.NIGHT_HOURS[i]); }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Lancer le mode veille"), null, new View.OnClickListener() {
                    @Override public void onClick(View v) { a.closeOverlay(false); a.enterAmbient(); }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Météo"), new MainActivity.Value() {
                    @Override public String get() { return a.weather.hasCity() ? a.weather.city() : "Choisir une ville"; }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { CityPanel.openCityInput(a); }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Économiseur d'écran de la TV"), new MainActivity.Value() {
                    @Override public String get() { return ScreenSaver.state(a); }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (ScreenSaver.isLumen(a)) { a.showNotice(L.t("Lumen est déjà l'économiseur d'écran")); return; }
                        if (ScreenSaver.setLumen(a)) { a.showNotice(L.t("Lumen est maintenant l'économiseur d'écran")); return; }
                        if (ScreenSaver.openSystemScreen(a)) { a.closeOverlay(false); a.showNotice(L.t("Choisissez « Lumen » dans la liste")); return; }
                        page(a, card, SCREENSAVER); // Google TV cache ce choix : marche à suivre
                    }
                }), a.rowLp());
                break;
            }
            case AMBIANCES: {
                col.addView(a.listRow(L.t("Ouvrir les ambiances"), null, new View.OnClickListener() {
                    @Override public void onClick(View v) { a.closeOverlay(false); a.openAmbiance(); }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Vidéos des ambiances"), new MainActivity.Value() {
                    @Override public String get() { return "Aperçus"; }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { VideoPicker.open(a, Online.SCOPE_COSY, null); }
                }), a.rowLp());
                col.addView(toggle(a, L.t("Son de la vidéo"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.ambianceSound(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setAmbianceSound(!a.prefs.ambianceSound()); }
                }), a.rowLp());
                hint(a, col, L.t("Cheminée, pluie, aquarium, nuit étoilée, vagues, neige : de vraies vidéos en plein écran, avec minuterie de sommeil."));
                break;
            }
            case SYSTEME: {
                a.updater.checkSoon(); // une nouvelle version se voit dès qu'on ouvre cette page
                col.addView(rubric(a, card, L.t("Mises à jour"), new MainActivity.Value() {
                    @Override public String get() { return a.updater.state(); }
                }, MAJ), a.rowLp());
                col.addView(a.listRow(L.t("Stockage"), new MainActivity.Value() {
                    @Override public String get() { long[] s = a.online.storage(); return Online.human(s[0] + s[1] + s[2] + s[3]) + " utilisés"; }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { StoragePanel.open(a); }
                }), a.rowLp());
                col.addView(rubric(a, card, L.t("Langue et lisibilité"), new MainActivity.Value() {
                    @Override public String get() { return Lang.NAMES[Math.max(0, java.util.Arrays.asList(Lang.CODES).indexOf(a.prefs.lang()))]; }
                }, LISIBILITE), a.rowLp());
                col.addView(rubric(a, card, L.t("Sons"), new MainActivity.Value() {
                    @Override public String get() { return a.prefs.sounds() ? L.t("Activé") : L.t("Désactivé"); }
                }, SONS), a.rowLp());
                col.addView(rubric(a, card, L.t("Télécommande"), new MainActivity.Value() {
                    @Override public String get() { int n = linkedKeys(a); return n == 0 ? "" : n + (n > 1 ? L.t(" touches reliées") : L.t(" touche reliée")); }
                }, TOUCHES), a.rowLp());
                col.addView(a.listRow(L.t("Paramètres de la TV"), new MainActivity.Value() {
                    @Override public String get() { return "›"; }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { a.closeOverlay(false); TvQuickPanel.openLocked(a); }
                }), a.rowLp());
                col.addView(a.section(L.t("Sécurité")));
                col.addView(a.listRow(L.t("Code PIN"), new MainActivity.Value() {
                    @Override public String get() { return a.prefs.hasPin() ? "Activé · OK pour le retirer" : "Désactivé"; }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (a.prefs.hasPin()) {
                            // les réglages viennent d'être ouverts avec le code : on le redemande quand même pour le retirer
                            PinDialog.ask(a, L.t("Code actuel"), new Runnable() {
                                @Override public void run() { a.prefs.setPin(null); a.showNotice("Code PIN retiré"); }
                            });
                        } else {
                            PinDialog.create(a, new Runnable() {
                                @Override public void run() { a.showNotice("Code PIN activé · réglages et désinstallation protégés"); }
                            });
                        }
                    }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Sauvegarde des réglages"), new MainActivity.Value() {
                    @Override public String get() { return "Sur le téléphone › Régler"; }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { PhonePanel.openPhonePanel(a); }
                }), a.rowLp());
                col.addView(rubric(a, card, L.t("Autres TV"), new MainActivity.Value() {
                    @Override public String get() { return a.pair.paired() ? L.t("Reliée à « ") + a.pair.peerName() + L.t(" »") : L.t("Relier deux TV"); }
                }, SYNC), a.rowLp());
                col.addView(a.section(L.t("Plus")));
                col.addView(rubric(a, card, L.t("Diagnostic"), new MainActivity.Value() {
                    @Override public String get() { int n = CrashLog.count(a); return n == 0 ? "Aucune erreur" : n + (n > 1 ? " erreurs" : " erreur"); }
                }, DIAG), a.rowLp());
                col.addView(rubric(a, card, L.t("À propos et licences"), null, LICENCES), a.rowLp());
                break;
            }
            case MAJ: {
                a.updater.checkSoon();
                col.addView(a.listRow(L.t("Rechercher une mise à jour"), new MainActivity.Value() {
                    @Override public String get() { return a.updater.state(); }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (a.updater.ready() != null) { a.closeOverlay(false); a.installUpdate(); } else a.updater.check(true);
                    }
                }), a.rowLp());
                final String notesFor = a.updater.ready() != null ? a.updater.readyVersion() : a.updater.currentVersion();
                final String notes = a.prefs.updateNotes(notesFor);
                if (!notes.isEmpty()) {
                    col.addView(a.listRow(L.t("Nouveautés"), new MainActivity.Value() {
                        @Override public String get() { return notesFor; }
                    }, new View.OnClickListener() {
                        @Override public void onClick(View v) { About.showNotes(a, notesFor, notes); }
                    }), a.rowLp());
                }
                col.addView(toggle(a, L.t("Mises à jour automatiques"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.autoUpdate(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setAutoUpdate(!a.prefs.autoUpdate()); }
                }), a.rowLp());
                break;
            }
            case TOUCHES: {
                // sans le service, l'engrenage et les boutons d'appli n'arrivent pas jusqu'à Lumen (Google TV les garde)
                col.addView(a.listRow(L.t("Boutons de la télécommande partout"), new MainActivity.Value() {
                    @Override public String get() { return RemoteService.connected() ? L.t("Activé") : L.t("À activer · OK"); }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (RemoteService.connected()) { a.showNotice(L.t("Déjà activé : appuie sur un bouton (⚙, Netflix, YouTube…) depuis l'accueil")); return; }
                        if (RemoteService.enableSelf(a)) {
                            // Android peut refuser juste après (paramètres restreints) : on ne l'annonce qu'une fois relié
                            a.h.postDelayed(new Runnable() { @Override public void run() {
                                a.showNotice(RemoteService.connected() ? L.t("Activé : appuie maintenant sur chaque bouton depuis l'accueil pour le relier")
                                        : L.t("La TV a refusé d'activer « Lumen télécommande »"), 5000);
                                if (a.overlay != null && page == TOUCHES) page(a, card, TOUCHES);
                            } }, 1500);
                            return;
                        }
                        if (RemoteService.openSystemScreen(a)) { a.closeOverlay(false); a.showNotice(L.t("Choisis « Lumen télécommande » et active-le"), 5000); return; }
                        a.showNotice(L.t("Paramètres de la TV › Accessibilité › Lumen télécommande"), 5000);
                    }
                }), a.rowLp());
                if (!RemoteService.connected() && InstallPolicy.serviceMayBeBlocked(android.os.Build.VERSION.SDK_INT)) {
                    hint(a, col, L.t("Si l'interrupteur revient tout seul sur Non : Android bloque ce service pour les applis installées hors du Play Store. À débloquer depuis un ordinateur du même Wi-Fi (débogage USB activé sur la TV), puis active-le à nouveau :"));
                    java.net.InetAddress ip = PhoneServer.localAddress();
                    View cmds = Install.code(a, InstallPolicy.unblockServiceCommands(ip == null ? null : ip.getHostAddress()));
                    ((LinearLayout.LayoutParams) cmds.getLayoutParams()).setMargins(a.u(32), a.u(14), a.u(32), a.u(20));
                    col.addView(cmds);
                }
                col.addView(a.listRow(L.t("Configurer mes boutons"), new MainActivity.Value() {
                    @Override public String get() { return "Netflix, Prime Video, YouTube…   ›"; }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { ButtonSetup.open(a); }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Relier un bouton…"), new MainActivity.Value() {
                    @Override public String get() { return "LIST, ⓘ, 📺…   ›"; }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { ButtonSetup.pickAny(a); }
                }), a.rowLp());
                col.addView(toggle(a, L.t("Proposer de relier une touche inconnue"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.remoteAsk(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setRemoteAsk(!a.prefs.remoteAsk()); }
                }), a.rowLp());
                java.util.Map<String, String> keys = a.prefs.remoteKeys();
                if (!keys.isEmpty()) col.addView(a.section(L.t("Touches connues")));
                for (final java.util.Map.Entry<String, String> k : keys.entrySet()) {
                    col.addView(a.listRow(RemoteKeys.name(k.getKey()), new MainActivity.Value() {
                        @Override public String get() { return RemoteKeyPanel.label(a, k.getValue()) + "   ›"; }
                    }, new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            page = TOUCHE; // sous-page : Retour (ou ◀) revient à la liste des touches
                            RemoteKeyPanel.actions(a, card, k.getKey(), true);
                        }
                    }), a.rowLp());
                }
                hint(a, col, L.t("Depuis l'accueil, appuie sur un bouton (⚙, Netflix, Prime Video, YouTube, Guide, couleur…) : Lumen propose de le relier, puis il marche partout. Sur Google TV, active d'abord « Boutons de la télécommande partout »."));
                break;
            }
            case DIAG: {
                col.addView(a.listRow(L.t("Redémarrer Lumen"), null, new View.OnClickListener() {
                    @Override public void onClick(View v) { a.restartLumenNicely(); }
                }), a.rowLp());
                col.addView(toggle(a, L.t("Mesures à l'écran"), new GlassUi.Bool() {
                    @Override public boolean get() { return a.prefs.showPerf(); }
                }, new Runnable() {
                    @Override public void run() { a.prefs.setShowPerf(!a.prefs.showPerf()); a.perf.setOn(a.prefs.showPerf()); }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Journal d'erreurs"), new MainActivity.Value() {
                    @Override public String get() {
                        int n = CrashLog.count(a);
                        return n == 0 ? L.t("Aucune erreur") : n + (n > 1 ? L.t(" erreurs") : L.t(" erreur")) + L.t(" · OK pour effacer");
                    }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { CrashLog.clear(a); a.showNotice("Journal effacé"); }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Revoir les conseils"), new MainActivity.Value() {
                    @Override public String get() { return a.prefs.tipStep() >= Tips.ALL.length ? "Tous vus" : "En cours"; }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { Tips.reset(a); a.showNotice("Les conseils reviendront aux prochains démarrages"); }
                }), a.rowLp());
                col.addView(a.listRow(L.t("Assistant de premier démarrage"), new MainActivity.Value() {
                    @Override public String get() { return L.t("Recommencer"); }
                }, new View.OnClickListener() {
                    @Override public void onClick(View v) { a.closeOverlay(false); Onboarding.restart(a); }
                }), a.rowLp());
                col.addView(rubric(a, card, L.t("Installation"), new MainActivity.Value() {
                    @Override public String get() { return Install.isHome(a) ? "Terminée" : "À finir"; }
                }, INSTALL), a.rowLp());
                hint(a, col, L.t("Mesures : démarrage, images par seconde et mémoire, en haut à gauche."));
                break;
            }
            case SYNC: SyncPanel.fill(a, col); break;
            case ABOUT: About.fillAbout(a, col); break;
            case INSTALL: Install.fill(a, card, col); break;
            case LICENCES:
                col.addView(rubric(a, card, L.t("À propos"), null, ABOUT), a.rowLp());
                About.fillLicences(a, card, col);
                break;
            case CREDITS: About.fillCredits(a, col); break;
            case LICENCE_INTER: About.fillText(a, col, "fonts/LICENCE-Inter.txt"); break;
            case LICENCE_GPL: About.fillText(a, col, "LICENSE.txt"); break;
            case SCREENSAVER: About.fillText(a, col, "docs/economiseur.txt"); break;
        }
        if (!enter) return;
        if (focus == null && from >= 0) focus = rubricFor(col, from);
        focusFirst(col, focus);
    }

    /** Nombre de touches de la télécommande reliées à une fonction (celles laissées sans rôle ne comptent pas). */
    private static int linkedKeys(MainActivity a) {
        int n = 0;
        for (String action : a.prefs.remoteKeys().values()) if (!RemoteKeys.NONE.equals(action)) n++;
        return n;
    }

    /** Choix des villes pour les vidéos aériennes. */
    static void fillCities(final MainActivity a, final LinearLayout card) {
        card.removeAllViews();
        a.rowRefreshers.clear();
        LinearLayout col = scrollColumn(a, card, 78);
        final boolean[] changed = {false};
        page = CITIES;
        inside = true;
        openCard = card;
        citiesChanged = changed;
        LinearLayout back = a.listRow(L.t("‹  Avancé"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { back(a); }
        });
        col.addView(back, a.rowLp());
        TextView title = a.text(44, "sans-serif-light", Palette.TEXT);
        title.setText(L.t("Villes"));
        title.setPadding(a.u(32), a.u(24), 0, a.u(20));
        col.addView(title);
        for (String[] c : Online.CITIES) {
            final String name = c[0];
            col.addView(a.listRow(name, new MainActivity.Value() {
                @Override public String get() { return a.prefs.cities().contains(name) ? "✓" : ""; }
            }, new View.OnClickListener() {
                @Override public void onClick(View v) { a.prefs.setCity(name, !a.prefs.cities().contains(name)); changed[0] = true; }
            }), a.rowLp());
        }
        back.requestFocus();
    }

    static void fillHiddenApps(final MainActivity a, final LinearLayout card) {
        card.removeAllViews();
        a.rowRefreshers.clear();
        LinearLayout col = scrollColumn(a, card, 78);

        page = HIDDEN;
        inside = true;
        openCard = card;
        LinearLayout back = a.listRow(L.t("‹  Avancé"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { back(a); }
        });
        col.addView(back, a.rowLp());
        TextView title = a.text(44, "sans-serif-light", Palette.TEXT);
        title.setText(L.t("Applis masquées"));
        title.setPadding(a.u(32), a.u(24), 0, a.u(8));
        col.addView(title);
        TextView hint = a.text(22, "sans-serif", Palette.TEXT_2);
        hint.setText(L.t("OK pour réafficher l'appli"));
        hint.setPadding(a.u(32), 0, 0, a.u(20));
        col.addView(hint);
        for (final String key : a.prefs.hiddenApps()) {
            AppRepo.App app = a.repo.get(key);
            final String name = app != null ? app.label : key;
            final LinearLayout[] holder = new LinearLayout[1];
            holder[0] = a.listRow(name, new MainActivity.Value() {
                @Override public String get() { return a.prefs.hiddenApps().contains(key) ? "Masquée" : "Visible"; }
            }, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    boolean nowHidden = !a.prefs.hiddenApps().contains(key);
                    a.prefs.setAppHidden(key, nowHidden);
                    a.dirtyRow = true;
                    a.markAppsDirty();
                }
            });
            col.addView(holder[0], a.rowLp());
        }
        back.requestFocus();
    }

}
