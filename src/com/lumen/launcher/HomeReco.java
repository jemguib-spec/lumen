// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.Bitmap;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * « Ce soir sur tes applis » : une rangée discrète au-dessus des applis de l'accueil, avec les
 * titres populaires du moment sur les applis de la TV (sans ceux déjà vus ou écartés). OK ouvre
 * la fiche dans « À l'affiche ». Seulement avec une clé TMDB ; profil enfant : l'envie « Enfants ».
 * Désactivable (Réglages › Accueil et applis).
 */
final class HomeReco {
    private HomeReco() { }

    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private static final ExecutorService img = Executors.newFixedThreadPool(2);
    private static final int MAX = 10;

    /** La rangée (vide et cachée jusqu'à l'arrivée des titres), ou null si elle n'a pas lieu d'être. */
    static View build(final MainActivity a) {
        final String key = a.prefs.tmdbKey();
        if (key.isEmpty() || !a.prefs.homeReco()) return null;
        final Set<String> pkgs = new HashSet<>();
        for (AppRepo.App x : a.repo.all()) if (!x.isInput() && a.prefs.appAllowed(x.key)) pkgs.add(x.pkg);
        final List<String[]> mine = TmdbPolicy.installed(pkgs);
        if (mine.isEmpty()) return null;
        final boolean kid = a.prefs.isKidProfile();

        final LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClipChildren(false);
        box.setClipToPadding(false);
        box.setVisibility(View.GONE);
        TextView label = a.text(17, "sans-serif-medium", 0xCCFFFFFF);
        label.setText(L.t("CE SOIR SUR TES APPLIS"));
        label.setLetterSpacing(0.12f);
        label.setShadowLayer(a.u(8), 0, 0, Palette.SHADOW);
        label.setPadding(a.u(112), 0, 0, a.u(10));
        box.addView(label);
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hs.setClipChildren(false);
        hs.setClipToPadding(false);
        hs.setHorizontalFadingEdgeEnabled(true);
        hs.setFadingEdgeLength(a.u(80));
        final LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(a.u(112), a.u(8), a.u(112), a.u(14));
        hs.addView(row);
        box.addView(hs);

        final Set<String> away = new HashSet<>(a.prefs.recoSet("seen"));
        away.addAll(a.prefs.recoSet("nope"));
        io.execute(new Runnable() {
            @Override public void run() {
                List<Tmdb.Title> got;
                try {
                    got = kid ? Tmdb.discoverMine(key, "", Tmdb.POPULAR, mine, "enfants") : Tmdb.mine(key, mine, "");
                } catch (Exception e) {
                    return; // pas de réseau, clé refusée : la rangée reste cachée
                }
                final List<Tmdb.Title> titles = new ArrayList<>();
                for (Tmdb.Title t : got) {
                    if (away.contains(t.type + ":" + t.id) || t.backdrop == null || t.backdrop.isEmpty()) continue;
                    titles.add(t);
                    if (titles.size() >= MAX) break;
                }
                if (titles.isEmpty()) return;
                a.h.post(new Runnable() {
                    @Override public void run() {
                        if (!box.isAttachedToWindow()) return;
                        for (Tmdb.Title t : titles) row.addView(card(a, t), cardLp(a, row));
                        box.setVisibility(View.VISIBLE);
                        box.setAlpha(0f);
                        box.animate().alpha(1f).setDuration(Motion.MEDIUM).start();
                    }
                });
            }
        });
        return box;
    }

    private static LinearLayout.LayoutParams cardLp(MainActivity a, LinearLayout row) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.u(232), ViewGroup.LayoutParams.WRAP_CONTENT);
        if (row.getChildCount() > 0) lp.leftMargin = a.u(18);
        return lp;
    }

    /** Une image du titre (16:9) et son nom ; sélectionnée, elle grandit et s'entoure d'un anneau. */
    private static View card(final MainActivity a, final Tmdb.Title t) {
        final LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setFocusable(true);
        c.setClickable(true);
        c.setSoundEffectsEnabled(false);
        c.setClipChildren(false);
        final float r = a.u(Radius.ROW);
        final FrameLayout frame = new FrameLayout(a);
        frame.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); }
        });
        frame.setClipToOutline(true);
        frame.setBackgroundColor(0x33000000);
        final ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frame.addView(iv, MainActivity.match());
        c.addView(frame, new LinearLayout.LayoutParams(a.u(232), a.u(130)));
        final TextView name = a.text(18, "sans-serif-medium", Palette.TEXT);
        name.setText(t.name);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setShadowLayer(a.u(6), 0, 0, Palette.SHADOW);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.topMargin = a.u(8);
        c.addView(name, nl);
        c.setContentDescription(t.name);
        img.execute(new Runnable() {
            @Override public void run() {
                final Bitmap b = Tmdb.poster(t.backdrop, 300);
                if (b != null) a.h.post(new Runnable() { @Override public void run() { iv.setImageBitmap(b); } });
            }
        });
        c.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                if (f) Sounds.get(a).tick();
                c.animate().scaleX(f ? 1.08f : 1f).scaleY(f ? 1.08f : 1f).translationZ(f ? a.u(20) : 0).setDuration(Motion.FAST).setInterpolator(Motion.EASE).start();
                frame.setForeground(f ? CheckCell.ring(a, r) : null);
            }
        });
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Sounds.get(a).tock(); RecoPanel.openTitle(a, t); }
        });
        return c;
    }
}
