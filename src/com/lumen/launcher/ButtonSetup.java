// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * « Configurer mes boutons » : Lumen demande d'appuyer sur le bouton Netflix, puis Prime Video,
 * YouTube… de la télécommande, et relie chacun à son appli. « Passer » saute un bouton absent.
 * Et « Relier un bouton… » : la prochaine touche pressée ouvre le choix de sa fonction.
 * La touche est attrapée par MainActivity.keyCapture (et par le service pour les boutons que
 * la TV garde pour elle).
 */
final class ButtonSetup {
    private ButtonSetup() { }

    /** Applis des boutons de télécommande, dans l'ordre où on les rencontre sur les télécommandes. */
    private static final String[] APPS = {"com.netflix.ninja", "com.amazon.amazonvideo.livingroom", "com.google.android.youtube.tv",
            "com.disney.disneyplus", "com.canal.android.canal"};

    static void open(final MainActivity a) {
        final List<AppRepo.App> steps = new ArrayList<>();
        for (String pkg : APPS) {
            AppRepo.App app = a.repo.findByPackage(pkg);
            if (app != null && RemoteKeys.validAction(RemoteKeys.APP_PREFIX + app.key)) steps.add(app);
        }
        if (steps.isEmpty()) { pickAny(a); return; }
        if (!RemoteService.connected())
            a.showNotice(L.t("Conseil : active d'abord « Boutons de la télécommande partout » pour les boutons que la TV garde pour elle"), 6000);
        FrameLayout o = a.openOverlay(new Runnable() { @Override public void run() { a.keyCapture = null; } });
        final LinearLayout card = a.menuCard(44);
        o.addView(card, new FrameLayout.LayoutParams(a.u(820), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        step(a, card, steps, 0, 0);
    }

    private static void step(final MainActivity a, final LinearLayout card, final List<AppRepo.App> steps, final int i, final int linked) {
        card.removeAllViews();
        a.rowRefreshers.clear();
        if (i >= steps.size()) {
            a.keyCapture = null;
            TextView done = a.heading(L.t("C'est prêt"));
            card.addView(done, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView t = a.text(24, "sans-serif", Palette.TEXT_2);
            t.setText(linked == 0 ? L.t("Aucun bouton relié.") : linked == 1 ? L.t("1 bouton relié : il marche partout.") : linked + L.t(" boutons reliés : ils marchent partout."));
            t.setPadding(a.u(GlassUi.INSET), a.u(14), a.u(GlassUi.INSET), a.u(28));
            card.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout ok = a.listRow(L.t("Terminer"), null, new View.OnClickListener() {
                @Override public void onClick(View v) { a.closeOverlay(true); }
            });
            card.addView(ok, a.rowLp());
            ok.requestFocus();
            return;
        }
        final AppRepo.App app = steps.get(i);
        TextView count = a.text(20, "sans-serif-medium", Palette.TEXT_3);
        count.setPadding(a.u(GlassUi.INSET), 0, 0, a.u(16));
        count.setText(L.t("Configurer mes boutons") + "  ·  " + (i + 1) + " / " + steps.size());
        card.addView(count, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Drawable icon = null;
        try { icon = a.getPackageManager().getApplicationBanner(app.pkg); } catch (Exception ignored) { }
        if (icon == null) try { icon = a.getPackageManager().getApplicationIcon(app.pkg); } catch (Exception ignored) { }
        if (icon != null) {
            ImageView iv = new ImageView(a);
            iv.setImageDrawable(icon);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(a.u(240), a.u(135));
            il.gravity = Gravity.START;
            il.leftMargin = a.u(GlassUi.INSET);
            il.topMargin = a.u(26);
            card.addView(iv, il);
        }
        TextView ask = a.heading(L.t("Appuie sur le bouton ") + app.label);
        ask.setPadding(a.u(GlassUi.INSET), a.u(22), a.u(GlassUi.INSET), a.u(8));
        card.addView(ask, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView how = a.text(22, "sans-serif", Palette.TEXT_2);
        how.setText(L.t("de ta télécommande. Pas de bouton ") + app.label + L.t(" ? « Passer ».")
                + (RemoteService.connected() ? "\n" + L.t("Si rien ne se passe, la TV ne transmet ce bouton à aucune appli.") : ""));
        how.setPadding(a.u(GlassUi.INSET), 0, a.u(GlassUi.INSET), a.u(26));
        card.addView(how, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout skip = a.listRow(L.t("Passer"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { step(a, card, steps, i + 1, linked); }
        });
        card.addView(skip, a.rowLp());
        // bouton réservé par la TV (souvent YouTube sur Google TV) : il n'arrive qu'au service, jamais à l'écran
        if (!RemoteService.connected()) card.addView(a.listRow(L.t("Rien ne se passe ?"), new MainActivity.Value() {
            @Override public String get() { return L.t("La TV garde ce bouton") + "   ›"; }
        }, new View.OnClickListener() {
            @Override public void onClick(View v) {
                a.closeOverlay(false);
                SettingsPanel.openAt(a, SettingsPanel.TOUCHES);
                a.showNotice(L.t("Active d'abord « Boutons de la télécommande partout », puis recommence"), 6000);
            }
        }), a.rowLp());
        card.addView(a.listRow(L.t("Arrêter"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { a.closeOverlay(true); }
        }), a.rowLp());
        skip.requestFocus();
        a.keyCapture = new MainActivity.KeyCapture() {
            @Override public void onKey(String id) {
                a.prefs.setRemoteKey(id, RemoteKeys.APP_PREFIX + app.key);
                Sounds.get(a).tock();
                a.showNotice(RemoteKeys.name(id) + "  →  " + app.label, 2200);
                step(a, card, steps, i + 1, linked + 1);
            }
        };
    }

    /** « Relier un bouton… » : la prochaine touche pressée ouvre le choix de sa fonction (rôles par défaut compris). */
    static void pickAny(final MainActivity a) {
        FrameLayout o = a.openOverlay(new Runnable() { @Override public void run() { a.keyCapture = null; } });
        LinearLayout card = a.menuCard(44);
        TextView t = a.heading(L.t("Appuie sur le bouton à relier"));
        card.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView h = a.text(22, "sans-serif", Palette.TEXT_2);
        h.setText(L.t("LIST, ⓘ, 📺, Guide, couleur, chiffre, bouton d'appli…"));
        h.setPadding(a.u(GlassUi.INSET), a.u(12), a.u(GlassUi.INSET), a.u(26));
        card.addView(h, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout cancel = a.listRow(L.t("Annuler"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { a.closeOverlay(true); }
        });
        card.addView(cancel, a.rowLp());
        o.addView(card, new FrameLayout.LayoutParams(a.u(760), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        cancel.requestFocus();
        a.keyCapture = new MainActivity.KeyCapture() {
            @Override public void onKey(String id) {
                a.keyCapture = null;
                Sounds.get(a).tock();
                RemoteKeyPanel.ask(a, id); // même panneau que pour une touche inconnue
            }
        };
    }
}
