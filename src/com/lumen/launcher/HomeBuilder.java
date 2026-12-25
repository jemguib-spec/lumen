// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

/** Construction de l'écran d'accueil : calques, fond, rangées, boutons du haut, légende, horloge, page des applis, mode veille ; et l'écran de démarrage. */
final class HomeBuilder {
    private final MainActivity a;

    HomeBuilder(MainActivity a) { this.a = a; }

    /** Un bouton rond du haut. */
    private RoundButton lumen(String id, int glyph, String title, final Runnable open) {
        RoundButton t = a.rows.addButton(new HomeRows.Word(id, title) {
            @Override void open() { Sounds.get(a).tock(); open.run(); }
        }, glyph);
        a.buttons.put(id, t);
        return t;
    }

    void buildUi() {
        a.root = new FrameLayout(a);
        a.root.setBackgroundColor(Color.BLACK);
        a.root.setClipChildren(false);

        a.wallLayer = new FrameLayout(a);
        a.wallLayer.setScaleX(1.04f); // marge pour l'effet de profondeur (le fond glisse sans montrer ses bords)
        a.wallLayer.setScaleY(1.04f);
        a.root.addView(a.wallLayer, MainActivity.match());
        a.wall = new Wall(a, a.prefs, a.online, a.wallLayer);
        a.wall.setListener(a);
        a.immersive = new Immersive(a);
        a.root.addView(a.immersive.view, MainActivity.match());

        // ---- accueil
        a.homeLayer = new FrameLayout(a);
        a.homeLayer.setClipChildren(false);
        a.root.addView(a.homeLayer, MainActivity.match());

        a.scrim = new View(a);
        a.scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0xDB04040A, 0x8004040A, 0x0004040A}));
        a.homeLayer.addView(a.scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.u(620), Gravity.BOTTOM));

        // les rangées d'icônes ; posées depuis le bas de l'écran, quel que soit son format
        a.shelf = new TopShelf(a);
        a.rows = new HomeRows(a);
        a.homeLayer.addView(a.rows.view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.u(1080), Gravity.BOTTOM));
        // les boutons ronds du haut, chacun masquable dans les réglages
        a.bellButton = lumen(HomeButtons.NOTIFS, Glyph.BELL, L.t("Notifications"), new Runnable() { @Override public void run() { a.notify.openShade(); } }).dotted();
        lumen(HomeButtons.SEARCH, Glyph.SEARCH, L.t("Rechercher"), new Runnable() { @Override public void run() { a.openSearch(); } });
        lumen(HomeButtons.AMBIANCES, Glyph.SPARK, L.t("Ambiances"), new Runnable() { @Override public void run() { a.openAmbiance(); } });
        // Ciné-Match : trouver un film en quelques ◀ ▶ (seulement quand À l'affiche est activé)
        lumen(HomeButtons.MATCH, Glyph.HEART, L.t("Ciné-Match"), new Runnable() { @Override public void run() { SwipePanel.open(a); } });
        lumen(HomeButtons.INPUTS, Glyph.INPUT, L.t("Entrées"), new Runnable() { @Override public void run() { InputsPanel.openInputs(a); } });
        lumen(HomeButtons.HOUSE, Glyph.HOME, L.t("Maison"), new Runnable() { @Override public void run() { HomePanel.open(a); } });
        lumen(HomeButtons.PROFILES, Glyph.PERSON, L.t("Profils"), new Runnable() { @Override public void run() { WhoPage.show(a, true); } });
        lumen(HomeButtons.APPS, Glyph.GRID, L.t("Toutes les applis"), new Runnable() { @Override public void run() { a.openApps(); } });
        // un appui coupe ou remet les sons de Lumen (le jeu et le volume restent dans Réglages › Système › Sons)
        a.soundButton = lumen(HomeButtons.SOUNDS, Glyph.SOUND, L.t("Sons activés"), new Runnable() { @Override public void run() { a.toggleSounds(); } });
        lumen(HomeButtons.SETTINGS, Glyph.SLIDERS, L.t("Réglages"), new Runnable() { @Override public void run() { SettingsPanel.openSettings(a); } });
        // réseau, Bluetooth, son, image de la TV en un appui
        lumen(HomeButtons.TV, Glyph.TV, L.t("Paramètres de la TV"), new Runnable() { @Override public void run() { TvQuickPanel.openLocked(a); } });

        // ---- légende du fond, en bas à droite : le nom de la photo et son auteur
        a.captionBox = new LinearLayout(a);
        a.captionBox.setOrientation(LinearLayout.HORIZONTAL);
        a.captionBox.setGravity(Gravity.END);
        a.captionTitle = a.text(18, "sans-serif-medium", Palette.TEXT_2);
        a.captionCredit = a.text(18, "sans-serif", Palette.TEXT_3);
        for (TextView t : new TextView[]{a.captionTitle, a.captionCredit}) {
            t.setShadowLayer(a.u(8), 0, 0, Palette.SHADOW);
            t.setMaxLines(1);
            t.setMaxWidth(a.u(560));
            t.setEllipsize(TextUtils.TruncateAt.END);
        }
        a.captionBox.addView(a.captionTitle);
        LinearLayout.LayoutParams cl2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl2.leftMargin = a.u(16);
        a.captionBox.addView(a.captionCredit, cl2);
        FrameLayout.LayoutParams capl = MainActivity.wrap(Gravity.BOTTOM | Gravity.END);
        capl.rightMargin = a.u(HomeRows.SIDE);
        capl.bottomMargin = a.u(44);
        a.root.addView(a.captionBox, capl);

        // ---- horloge, en haut à droite
        a.clockBox = new LinearLayout(a);
        a.clockBox.setOrientation(LinearLayout.VERTICAL);
        a.clockBox.setGravity(Gravity.END);
        TextClock time = new TextClock(a);
        time.setFormat24Hour("H:mm");
        time.setFormat12Hour("h:mm");
        time.setTextSize(TypedValue.COMPLEX_UNIT_PX, 60 * a.unit);
        time.setTypeface(Fonts.get("sans-serif-light", Typeface.NORMAL));
        time.setTextColor(Palette.TEXT);
        time.setIncludeFontPadding(false);
        time.setGravity(Gravity.END);
        time.setShadowLayer(a.u(12), 0, 0, Palette.SHADOW);
        DateClock date = new DateClock(a); // dans la langue de Lumen, pas celle d'Android
        date.setTextSize(TypedValue.COMPLEX_UNIT_PX, 24 * a.unit);
        date.setTypeface(Fonts.get("sans-serif", Typeface.NORMAL));
        date.setTextColor(0xCCFFFFFF);
        date.setShadowLayer(a.u(8), 0, 0, Palette.SHADOW);
        a.clockBox.addView(time);
        LinearLayout.LayoutParams dtl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dtl.topMargin = a.u(8);
        a.clockBox.addView(date, dtl);
        // la maison en un coup d'œil (Home Assistant relié) : température et lumières
        a.houseSummaryText = a.text(22, "sans-serif", Palette.TEXT_2);
        a.houseSummaryText.setSingleLine(true);
        a.houseSummaryText.setShadowLayer(a.u(8), 0, 0, Palette.SHADOW);
        a.houseSummaryText.setVisibility(View.GONE);
        LinearLayout.LayoutParams hsl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hsl.topMargin = a.u(8);
        a.clockBox.addView(a.houseSummaryText, hsl);
        // état de la TV (réseau, pile de la télécommande, mise à jour) : sous la date, seulement si besoin
        a.status = new TvStatus(a);
        LinearLayout.LayoutParams stl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stl.topMargin = a.u(12);
        a.clockBox.addView(a.status, stl);
        FrameLayout.LayoutParams ckl = MainActivity.wrap(Gravity.TOP | Gravity.END);
        ckl.topMargin = a.u(64);
        ckl.rightMargin = a.u(112);
        a.root.addView(a.clockBox, ckl);

        // ---- page « Toutes les applications »
        a.appsLayer = new FrameLayout(a);
        a.appsLayer.setVisibility(View.GONE);
        a.appsBg = new ImageView(a);
        a.appsBg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        a.appsLayer.addView(a.appsBg, MainActivity.match());
        a.appsTint = new View(a);
        a.appsTint.setBackgroundColor(0x9905060A);
        a.appsLayer.addView(a.appsTint, MainActivity.match());
        a.root.addView(a.appsLayer, a.root.indexOfChild(a.captionBox), MainActivity.match());

        // ---- mode veille
        a.ambient = new AmbientView(a, a.unit, a.weather);
        a.ambient.setVisibility(View.GONE);
        a.root.addView(a.ambient, MainActivity.match());
        a.veilleWall = new Wall(a, a.prefs, a.online, a.ambient.wallLayer());
        a.veilleWall.setVeilleMode(true);
        a.veilleWall.setListener(new Wall.Listener() {
            @Override public void onWallShown(WallItem item, Bitmap backdrop) { if (a.ambientOn) a.ambient.setCaption(item); }
            @Override public void onLight(Bitmap backdrop) { }
        });

        // ---- message bref hors de l'accueil : du texte en haut à droite, sans cadre, jamais sur les icônes
        a.notice = a.text(24, "sans-serif-medium", Palette.TEXT);
        a.notice.setShadowLayer(a.u(10), 0, 0, 0xB3000000);
        a.notice.setMaxWidth(a.u(900));
        a.notice.setGravity(Gravity.END);
        a.notice.setAlpha(0f);
        a.notice.setElevation(a.u(40));
        FrameLayout.LayoutParams nl = MainActivity.wrap(Gravity.TOP | Gravity.END);
        nl.topMargin = a.u(40);
        nl.rightMargin = a.u(112);
        a.root.addView(a.notice, nl);

        a.perf = new Perf.Overlay(a);
        a.perf.setVisibility(View.GONE);
        FrameLayout.LayoutParams pl = MainActivity.wrap(Gravity.TOP | Gravity.START);
        pl.leftMargin = a.u(24);
        pl.topMargin = a.u(24);
        a.root.addView(a.perf, pl);

        a.updateSoundButton();  // son nom dit l'état des sons
        a.updateInputsButton(); // puis chaque bouton : activé dans les réglages, et utile en ce moment
        a.setContentView(a.root);
        a.intro();
        // première image affichée : on mesure le démarrage, puis on lance le reste
        a.root.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                a.root.getViewTreeObserver().removeOnPreDrawListener(this);
                a.root.post(new Runnable() { @Override public void run() { Perf.onFirstFrame(); } });
                return true;
            }
        });
        a.root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                int[] loc = new int[2];
                v.getLocationOnScreen(loc);
                Glass.setScreen(loc[0] + v.getWidth(), loc[1] + v.getHeight());
                if (r - l != or - ol || b - t != ob - ot) a.refreshGlass(a.root);
            }
        });
        showSplash();
    }

    /** Écran de démarrage : le mot « lumen » apparaît puis s'efface pendant que le fond arrive. */
    void showSplash() {
        a.splashing = true;
        final FrameLayout splash = new FrameLayout(a);
        splash.setBackgroundColor(Color.BLACK);
        final TextView word = a.text(84, "sans-serif-thin", 0xFFFFFFFF);
        word.setText("lumen");
        word.setLetterSpacing(0.35f);
        word.setAlpha(0f);
        // après « Redémarrer Lumen » : la même ligne qu'avant l'arrêt, pour enchaîner sans coupure
        final boolean restarted = a.prefs.restarting();
        if (restarted) {
            a.prefs.setRestarting(false);
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.addView(word, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            word.setAlpha(1f); // il était déjà à l'écran juste avant l'arrêt
            TextView sub = a.text(24, "sans-serif-light", Palette.TEXT_2);
            sub.setText(L.t("REDÉMARRAGE"));
            sub.setLetterSpacing(0.3f);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sl.topMargin = a.u(18);
            col.addView(sub, sl);
            sub.animate().alpha(0f).setStartDelay(700).setDuration(Motion.MEDIUM).start();
            splash.addView(col, MainActivity.wrap(Gravity.CENTER));
            a.h.postDelayed(new Runnable() { @Override public void run() { a.showNotice("Lumen a redémarré"); } }, 2200);
        } else splash.addView(word, MainActivity.wrap(Gravity.CENTER));
        a.root.addView(splash, MainActivity.match());
        word.setScaleX(0.96f);
        word.setScaleY(0.96f);
        word.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(Motion.SLOW).setInterpolator(new DecelerateInterpolator()).withEndAction(new Runnable() {
            @Override public void run() {
                word.animate().alpha(0f).setStartDelay(500).setDuration(Motion.SLOW).start();
                splash.animate().alpha(0f).setStartDelay(800).setDuration(Motion.SLOW).withEndAction(new Runnable() {
                    @Override public void run() {
                        a.root.removeView(splash);
                        a.splashing = false;
                        WhoPage.tryShow(a); // « Qui regarde ? » juste après l'écran « lumen »
                    }
                }).start();
            }
        }).start();
    }
}
