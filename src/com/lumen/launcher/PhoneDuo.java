// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.Bitmap;

import org.json.JSONObject;

/**
 * « Coup de cœur » à deux : une personne vote avec la télécommande, l'autre sur la page du
 * téléphone, pour le même titre. Le titre suivant arrive quand les deux ont voté ; deux « oui »
 * font un « Match ! ». Tout passe par la session authentifiée du téléphone. Appels sur le fil
 * principal (sauf l'affiche, préparée à côté).
 */
final class PhoneDuo {
    private PhoneDuo() { }

    private static volatile boolean on;
    private static Boolean tv, phone;
    private static JSONObject card;
    private static volatile byte[] poster;
    private static int version, matches;
    private static String lastMatch = "";

    static boolean active() { return on && SwipePanel.live != null; }

    /** Le mode à deux vient d'être lancé depuis le téléphone (Ciné-Match peut demander avec quel profil). */
    static boolean on() { return on; }

    /** Le téléphone lance le mode à deux : l'écran Coup de cœur s'ouvre sur la TV s'il ne l'est pas. */
    static String start(MainActivity a) {
        if (a.prefs.tmdbKey().isEmpty()) return "{\"ok\":false,\"error\":\"" + L.t("À l'affiche n'est pas activé sur la TV") + "\"}";
        on = true;
        tv = phone = null;
        matches = 0;
        lastMatch = "";
        if (SwipePanel.live == null) SwipePanel.open(a, false); // le dernier choix Films / Séries : on commence tout de suite
        else { Tmdb.Title t = SwipePanel.live.current(); if (t != null) card(t, null); SwipePanel.live.duoStarted(); }
        a.showNotice(L.t("À deux : chacun vote, la TV montre les matchs"), 4000);
        return "{\"ok\":true}";
    }

    static void stop() { on = false; tv = phone = null; card = null; poster = null; }

    /** Nouveau titre à l'écran : le téléphone le reçoit, les votes repartent de zéro. */
    static void card(final Tmdb.Title t, Tmdb.Details d) {
        if (!on || t == null) return;
        boolean same = card != null && (t.type + ":" + t.id).equals(card.optString("id"));
        if (!same) tv = phone = null;
        try {
            JSONObject c = new JSONObject();
            c.put("id", t.type + ":" + t.id);
            c.put("name", t.name);
            c.put("meta", RecoPanel.meta(t));
            c.put("overview", t.overview == null ? "" : t.overview.length() > 400 ? t.overview.substring(0, 400) + "…" : t.overview);
            if (d != null) c.put("facts", RecoPanel.factsLine(d, t));
            if (t.provider != null) c.put("where", t.provider[2]);
            card = c;
        } catch (Exception ignored) { }
        if (same) return;
        version++;
        poster = null;
        final String path = t.poster;
        new Thread(new Runnable() {
            @Override public void run() {
                Bitmap b = Tmdb.poster(path, 342);
                if (b == null) return;
                java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.JPEG, 82, o);
                poster = o.toByteArray();
            }
        }, "lumen-duo-poster").start();
    }

    /** Le gagnant du duel : le téléphone l'affiche, sans boutons de vote. */
    static void winner(Tmdb.Title t) {
        if (!on) return;
        card(t, null);
        try { card.put("winner", true); } catch (Exception ignored) { }
    }

    static void tvVote(SwipePanel p, boolean yes) { tv = yes; resolve(p); }

    static String phoneVote(boolean yes) {
        SwipePanel p = SwipePanel.live;
        if (!active() || p == null || card == null || card.optBoolean("winner")) return "{\"ok\":false}";
        phone = yes;
        p.partnerVote(yes); // les goûts du profil partenaire apprennent de son vote
        resolve(p);
        return "{\"ok\":true}";
    }

    private static void resolve(SwipePanel p) {
        if (tv == null || phone == null) { p.duoWaiting(tv != null, phone != null); return; }
        boolean both = tv && phone;
        tv = phone = null;
        if (both) {
            matches++;
            Tmdb.Title t = p.current();
            lastMatch = t == null ? "" : t.name;
            p.match();
        } else p.vote(false, true);
    }

    /** État pour la page du téléphone. */
    static String state() {
        try {
            JSONObject o = new JSONObject();
            o.put("active", active());
            if (active() && card != null) {
                o.put("card", card);
                o.put("tv", tv != null);
                o.put("me", phone != null);
                o.put("v", version);
            }
            o.put("matches", matches);
            o.put("lastMatch", lastMatch);
            return o.toString();
        } catch (Exception e) {
            return "{\"active\":false}";
        }
    }

    static byte[] poster() { return active() ? poster : null; }
}
