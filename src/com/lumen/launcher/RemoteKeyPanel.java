// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * « Relier ce bouton ? » : quand on appuie sur une touche de la télécommande que Lumen ne connaît
 * pas, ce panneau propose de lui donner une fonction (réglages, retour, une appli…). Il lance aussi
 * la fonction d'une touche déjà reliée. Les règles (quelles touches, quelles fonctions) : RemoteKeys.
 */
final class RemoteKeyPanel {
    private RemoteKeyPanel() { }

    /** Depuis l'accueil : ouvre le choix de la fonction pour la touche qui vient d'être pressée. */
    static void ask(final MainActivity a, final String id) {
        FrameLayout o = a.openOverlay(null);
        LinearLayout card = a.panel();
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(a.u(760), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        cl.topMargin = cl.bottomMargin = cl.rightMargin = a.u(48);
        o.addView(card, cl);
        actions(a, card, id, false);
    }

    /**
     * Remplit « card » avec les fonctions possibles. inSettings : on est dans la carte des réglages
     * (déjà ouverts avec le code), on revient à la page Télécommande après le choix ; sinon le
     * panneau se ferme et le code PIN est demandé avant d'enregistrer.
     */
    static void actions(final MainActivity a, final LinearLayout card, final String id, final boolean inSettings) {
        card.removeAllViews();
        a.rowRefreshers.clear();
        LinearLayout col = SettingsPanel.scrollColumn(a, card, 44);
        final String current = RemoteKeys.find(a.prefs.remoteKeys(), id);
        TextView title = a.text(44, "sans-serif-light", Palette.TEXT);
        title.setText((inSettings ? "‹  " : "") + RemoteKeys.name(id));
        title.setPadding(a.u(32), 0, a.u(32), a.u(8));
        col.addView(title);
        TextView hint = a.text(22, "sans-serif", Palette.TEXT_2);
        hint.setText(current == null
                ? L.t("Cette touche n'a pas encore de rôle dans Lumen. Veux-tu la relier à une fonction ?")
                : L.t("Reliée à : ") + label(a, current));
        hint.setLineSpacing(0, 1.25f);
        hint.setPadding(a.u(32), 0, a.u(32), a.u(20));
        col.addView(hint);

        // les trois choix les plus probables d'abord ; le reste dans « Autres fonctions »
        View first;
        LinearLayout tv = a.actionRow(RemoteKeys.actionName(RemoteKeys.TV_SETTINGS), null, new View.OnClickListener() {
            @Override public void onClick(View v) { save(a, card, id, RemoteKeys.TV_SETTINGS, inSettings); }
        }, false);
        col.addView(tv, a.rowLp());
        first = tv;
        // boutons d'appli des télécommandes (Netflix, Prime Video, YouTube…) : ces applis d'abord, celles déjà reliées à un autre bouton en dernier
        for (final AppRepo.App sug : suggestions(a, id, 3)) {
            LinearLayout r = a.actionRow(sug.label, null, new View.OnClickListener() {
                @Override public void onClick(View v) { save(a, card, id, RemoteKeys.APP_PREFIX + sug.key, inSettings); }
            }, false);
            col.addView(r, a.rowLp());
            if ((RemoteKeys.APP_PREFIX + sug.key).equals(current)) first = r;
        }
        LinearLayout app = a.actionRow(L.t("Autre appli"), new MainActivity.Value() {
            @Override public String get() { return RemoteKeys.isApp(current) ? label(a, current) + "   ›" : "›"; }
        }, new View.OnClickListener() {
            @Override public void onClick(View v) { apps(a, card, id, inSettings); }
        }, false);
        col.addView(app, a.rowLp());
        if (RemoteKeys.isApp(current)) first = app;
        // chaînes, chiffres, couleurs : pour l'appli de télé à l'écran
        if (TvKeys.available(a)) {
            LinearLayout keys = a.actionRow(L.t("Touches de télé"), new MainActivity.Value() {
                @Override public String get() { return RemoteKeys.isTv(current) ? label(a, current) + "   ›" : "›"; }
            }, new View.OnClickListener() {
                @Override public void onClick(View v) { more(a, card, id, inSettings, L.t("Touches de télé"), RemoteKeys.TV_KEYS); }
            }, false);
            col.addView(keys, a.rowLp());
            if (RemoteKeys.isTv(current)) first = keys;
        }
        LinearLayout none = a.actionRow(RemoteKeys.actionName(RemoteKeys.NONE), null, new View.OnClickListener() {
            @Override public void onClick(View v) { save(a, card, id, RemoteKeys.NONE, inSettings); }
        }, false);
        col.addView(none, a.rowLp());
        if (RemoteKeys.NONE.equals(current)) first = none;
        final boolean inMore = current != null && !RemoteKeys.tvSettings(current) && !RemoteKeys.isApp(current) && !RemoteKeys.isTv(current) && !RemoteKeys.NONE.equals(current);
        LinearLayout more = a.actionRow(L.t("Autres fonctions"), new MainActivity.Value() {
            @Override public String get() { return inMore ? label(a, current) + "   ›" : "›"; }
        }, new View.OnClickListener() {
            @Override public void onClick(View v) { more(a, card, id, inSettings, L.t("Autres fonctions"), RemoteKeys.MORE); }
        }, false);
        col.addView(more, a.rowLp());
        if (inMore) first = more;
        if (inSettings) {
            col.addView(a.actionRow(L.t("Oublier cette touche"), null, new View.OnClickListener() {
                @Override public void onClick(View v) { save(a, card, id, null, inSettings); }
            }, true), a.rowLp());
        }
        TextView foot = a.text(21, "sans-serif", Palette.TEXT_3);
        foot.setText(L.t("À changer quand tu veux dans Réglages › Système › Télécommande."));
        foot.setLineSpacing(0, 1.25f);
        foot.setPadding(a.u(32), a.u(28), a.u(32), 0);
        col.addView(foot);
        if (first != null) first.requestFocus();
    }

    /** Applis des boutons de télécommande, dans l'ordre où on les trouve le plus souvent sur les télécommandes. */
    private static final String[] BUTTON_APPS = {"com.netflix.ninja", "com.amazon.amazonvideo.livingroom", "com.google.android.youtube.tv",
            "com.disney.disneyplus", "com.tcl.waterfall.overseas", "com.canal.android.canal", "com.plexapp.android"};

    /** Jusqu'à max applis installées et permises de BUTTON_APPS ; celles déjà reliées à une autre touche passent après. */
    static java.util.List<AppRepo.App> suggestions(MainActivity a, String id, int max) {
        java.util.Map<String, String> keys = a.prefs.remoteKeys();
        java.util.Set<String> taken = new java.util.HashSet<>();
        for (java.util.Map.Entry<String, String> k : keys.entrySet()) if (!k.getKey().equals(id) && RemoteKeys.isApp(k.getValue())) taken.add(RemoteKeys.appKey(k.getValue()));
        java.util.List<AppRepo.App> free = new java.util.ArrayList<>(), used = new java.util.ArrayList<>();
        for (String pkg : BUTTON_APPS) {
            AppRepo.App app = a.repo.findByPackage(pkg);
            if (app == null || !a.prefs.appAllowed(app.key) || !RemoteKeys.validAction(RemoteKeys.APP_PREFIX + app.key)) continue;
            (taken.contains(app.key) ? used : free).add(app);
        }
        free.addAll(used);
        return free.size() > max ? free.subList(0, max) : free;
    }

    /** Deuxième étape : une liste de fonctions (touches de télé, ou celles de Lumen qui servent moins souvent). */
    private static void more(final MainActivity a, final LinearLayout card, final String id, final boolean inSettings, String heading, String[] actions) {
        card.removeAllViews();
        a.rowRefreshers.clear();
        LinearLayout col = SettingsPanel.scrollColumn(a, card, 48);
        LinearLayout back = a.listRow("‹  " + RemoteKeys.name(id), null, new View.OnClickListener() {
            @Override public void onClick(View v) { actions(a, card, id, inSettings); }
        });
        col.addView(back, a.rowLp());
        TextView title = a.text(44, "sans-serif-light", Palette.TEXT);
        title.setText(heading);
        title.setPadding(a.u(32), a.u(24), 0, a.u(20));
        col.addView(title);
        final String current = RemoteKeys.find(a.prefs.remoteKeys(), id);
        View focus = null;
        for (final String action : actions) {
            if (RemoteKeys.HOME.equals(action) && !a.prefs.haConfigured()) continue; // pas de Home Assistant : pas de page Maison
            LinearLayout r = a.actionRow(RemoteKeys.actionName(action), null, new View.OnClickListener() {
                @Override public void onClick(View v) { save(a, card, id, action, inSettings); }
            }, false);
            col.addView(r, a.rowLp());
            if (focus == null || action.equals(current)) focus = r;
        }
        (focus != null ? focus : back).requestFocus();
    }

    /** Deuxième étape : l'appli à ouvrir (celles que le profil a le droit de voir). */
    private static void apps(final MainActivity a, final LinearLayout card, final String id, final boolean inSettings) {
        card.removeAllViews();
        a.rowRefreshers.clear();
        LinearLayout col = SettingsPanel.scrollColumn(a, card, 48);
        LinearLayout back = a.listRow("‹  " + RemoteKeys.name(id), null, new View.OnClickListener() {
            @Override public void onClick(View v) { actions(a, card, id, inSettings); }
        });
        col.addView(back, a.rowLp());
        TextView title = a.text(44, "sans-serif-light", Palette.TEXT);
        title.setText(L.t("Ouvrir une appli"));
        title.setPadding(a.u(32), a.u(24), 0, a.u(20));
        col.addView(title);
        final String current = RemoteKeys.appKey(RemoteKeys.find(a.prefs.remoteKeys(), id));
        View focus = back;
        for (final AppRepo.App app : a.repo.all()) {
            if (!a.prefs.appAllowed(app.key) || !RemoteKeys.validAction(RemoteKeys.APP_PREFIX + app.key)) continue;
            LinearLayout r = a.listRow(app.label, null, new View.OnClickListener() {
                @Override public void onClick(View v) { save(a, card, id, RemoteKeys.APP_PREFIX + app.key, inSettings); }
            });
            col.addView(r, a.rowLp());
            if (app.key.equals(current)) focus = r;
        }
        focus.requestFocus();
    }

    /** Enregistre le choix (action null : la touche est oubliée). Relier une touche est un réglage : code PIN s'il existe. */
    private static void save(final MainActivity a, final LinearLayout card, final String id, final String action, final boolean inSettings) {
        Runnable r = new Runnable() {
            @Override public void run() {
                a.prefs.setRemoteKey(id, action);
                if (inSettings) SettingsPanel.page(a, card, SettingsPanel.TOUCHES); else a.closeOverlay(true);
                String name = RemoteKeys.name(id);
                a.showNotice(action == null ? name + L.t(" : oubliée")
                        : RemoteKeys.NONE.equals(action) ? name + L.t(" : laissée à la TV, Lumen ne demandera plus")
                        : name + "  →  " + label(a, action), 3200);
                if (RemoteKeys.isTv(action)) prepareTv(a);
            }
        };
        if (inSettings) r.run(); else PinDialog.ask(a, L.t("Code pour les réglages"), r);
    }

    /** Première touche de télé reliée : la TV demande son code tout de suite, plutôt qu'au milieu d'une émission. */
    private static void prepareTv(MainActivity a) {
        if (!RemoteService.connected()) a.showNotice(L.t("Active d'abord « Boutons de la télécommande partout »"), 5000);
        else if (!TvKeys.remote(a).paired()) TvKeys.link(a);
    }

    /** Nom de la fonction reliée, avec le nom de l'appli quand c'en est une. */
    static String label(MainActivity a, String action) {
        if (!RemoteKeys.isApp(action)) return RemoteKeys.actionName(action);
        AppRepo.App app = a.repo.get(RemoteKeys.appKey(action));
        return app != null ? app.label : L.t("Appli désinstallée");
    }

    /** Lance la fonction reliée à une touche. */
    static void run(final MainActivity a, String action) {
        if (RemoteKeys.isApp(action)) {
            AppRepo.App app = a.repo.get(RemoteKeys.appKey(action));
            if (app == null) { // bouton d'appli par défaut : retrouvée par son paquet si l'activité diffère
                android.content.ComponentName cn = android.content.ComponentName.unflattenFromString(RemoteKeys.appKey(action));
                if (cn != null) app = a.repo.findByPackage(cn.getPackageName());
            }
            // même règle que partout : une appli masquée ou hors du profil enfant ne s'ouvre pas, une appli verrouillée demande le code
            if (app == null || !a.prefs.appAllowed(app.key)) { a.showNotice(L.t("Cette appli n'est plus disponible · Réglages › Système › Télécommande")); return; }
            a.launchAnimated(app, null);
            return;
        }
        if (RemoteKeys.isTv(action)) { a.showNotice(L.t("Cette touche agit dans ton appli de télé : ouvre-la d'abord")); return; }
        switch (action) {
            case RemoteKeys.SETTINGS: SettingsPanel.openSettings(a); break;
            case RemoteKeys.BACK: a.onBackPressed(); break;
            case RemoteKeys.APPS: a.openApps(); break;
            case RemoteKeys.SEARCH: a.startVoiceSearch(); break;
            case RemoteKeys.RESUME: ResumePanel.openResume(a); break;
            case RemoteKeys.RECO: RecoPanel.open(a); break;
            case RemoteKeys.MATCH: SwipePanel.open(a); break; // sans clé : la page d'activation d'À l'affiche
            case RemoteKeys.HOME:
                if (a.prefs.haConfigured()) HomePanel.open(a); else a.showNotice(L.t("Home Assistant n'est pas relié"));
                break;
            case RemoteKeys.VEILLE: a.enterAmbient(); break;
            case RemoteKeys.AMBIANCE: a.openAmbiance(); break;
            case RemoteKeys.SOUNDS: a.toggleSounds(); break;
            case RemoteKeys.INPUTS:
                if (InputsPanel.inputs(a).isEmpty()) a.showNotice(L.t("Pas d'entrée HDMI ni de chaîne sur cette TV"));
                else InputsPanel.openInputs(a);
                break;
            case RemoteKeys.TV_SETTINGS:
            case RemoteKeys.ANDROID_SETTINGS:
                // le vrai menu Paramètres de la TV (Android / fabricant), derrière le code PIN s'il y en a un
                TvQuickPanel.openAndroidSettings(a);
                break;
            default: break;
        }
    }
}
