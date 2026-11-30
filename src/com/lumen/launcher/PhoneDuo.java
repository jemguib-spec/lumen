// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.Bitmap;

import org.json.JSONObject;

/**
 * Ciné-Match à deux : une personne vote avec la télécommande, l'autre sur la page du téléphone,
 * chacune sur son propre paquet de titres (personne n'attend l'autre). Un oui de l'un passe en tête
 * du paquet de l'autre ; deux « oui » font un « Match ! ». Au duel, les deux choisissent : même
 * choix, il gagne ; sinon Lumen départage avec les goûts des deux. Tout passe par la session
 * authentifiée du téléphone. Appels sur le fil principal (sauf les affiches, préparées à côté).
 */
final class PhoneDuo {
    private PhoneDuo() { }

    private static volatile boolean on;
    /** Le titre du téléphone (ou le gagnant), et le duel en cours (deux titres) s'il y en a un. */
    private static JSONObject card, duel;
    private static volatile byte[] poster, posterX, posterY;
    private static int version, matches;
    private static String lastMatch = "";

    static boolean active() { return on && SwipePanel.live != null; }

    /** Le mode à deux vient d'être lancé depuis le téléphone (Ciné-Match peut demander avec quel profil). */
    static boolean on() { return on; }

    /** Le téléphone lance le mode à deux : Ciné-Match s'ouvre sur la TV s'il ne l'est pas. */
    static String start(MainActivity a) {
        if (a.prefs.tmdbKey().isEmpty()) return "{\"ok\":false,\"error\":\"" + L.t("À l'affiche n'est pas activé sur la TV") + "\"}";
        on = true;
        card = duel = null;
        matches = 0;
        lastMatch = "";
        if (SwipePanel.live == null) SwipePanel.open(a, false); // le dernier choix Films / Séries : on commence tout de suite
        else SwipePanel.live.duoStarted();
        a.showNotice(L.t("À deux : chacun son paquet, un oui des deux fait un match"), 4000);
        return "{\"ok\":true}";
    }

    static void stop() { on = false; card = duel = null; poster = posterX = posterY = null; }

    /** Nouveau titre pour le téléphone (d les détails, quand ils arrivent). */
    static void card(final Tmdb.Title t, Tmdb.Details d) {
        if (!on || t == null) return;
        boolean same = card != null && (t.type + ":" + t.id).equals(card.optString("id")) && !card.optBoolean("winner");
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
        final int v = version;
        new Thread(new Runnable() {
            @Override public void run() { byte[] b = jpeg(path); if (v == version) poster = b; }
        }, "lumen-duo-poster").start();
    }

    /** Le gagnant du duel : le téléphone l'affiche, sans boutons de vote. */
    static void winner(Tmdb.Title t) {
        if (!on) return;
        duel = null;
        card = null;
        card(t, null);
        try { card.put("winner", true); } catch (Exception ignored) { }
    }

    /** Un match (affiché en notification sur le téléphone). */
    static void matched(String name) {
        matches++;
        lastMatch = name == null ? "" : name;
    }

    /** Une manche du duel : les deux affiches, à choisir aussi sur le téléphone. */
    static void duel(Tmdb.Title x, Tmdb.Title y, int left) {
        if (!on) return;
        try {
            duel = new JSONObject().put("x", x.name).put("y", y.name).put("left", left).put("picked", false);
        } catch (Exception ignored) { return; }
        version++;
        posterX = posterY = null;
        final String px = x.poster, py = y.poster;
        final int v = version;
        new Thread(new Runnable() {
            @Override public void run() {
                byte[] a = jpeg(px), b = jpeg(py);
                if (v == version) { posterX = a; posterY = b; }
            }
        }, "lumen-duo-duel").start();
    }

    /** Fin du duel (retour aux cartes). */
    static void duelDone() { duel = null; }

    static String phoneVote(boolean yes) {
        SwipePanel p = SwipePanel.live;
        if (!active() || p == null || card == null || card.optBoolean("winner") || duel != null) return "{\"ok\":false}";
        p.phoneVote(yes);
        return "{\"ok\":true}";
    }

    /** Choix du téléphone pendant le duel : 0 gauche, 1 droite. */
    static String phonePick(int side) {
        SwipePanel p = SwipePanel.live;
        if (!active() || p == null || duel == null || duel.optBoolean("picked")) return "{\"ok\":false}";
        String r = p.phonePicks(side);
        if (r.contains("true") && duel != null) try { duel.put("picked", true); } catch (Exception ignored) { }
        return r;
    }

    /** État pour la page du téléphone. */
    static String state() {
        try {
            JSONObject o = new JSONObject();
            o.put("active", active());
            if (active() && duel != null) o.put("duel", duel);
            else if (active() && card != null) o.put("card", card);
            o.put("v", version);
            o.put("matches", matches);
            o.put("lastMatch", lastMatch);
            return o.toString();
        } catch (Exception e) {
            return "{\"active\":false}";
        }
    }

    /** Affiche : « » le titre du téléphone, « 0 » / « 1 » celles du duel. */
    static byte[] poster(String which) {
        if (!active()) return null;
        return "0".equals(which) ? posterX : "1".equals(which) ? posterY : poster;
    }

    private static byte[] jpeg(String path) {
        Bitmap b = Tmdb.poster(path, 342);
        if (b == null) return null;
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 82, o);
        return o.toByteArray();
    }
}
