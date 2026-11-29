// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * « Ma liste », « J'aime », « Pas pour moi » et « Déjà vu » d'« À l'affiche », gardés sur la TV
 * (par profil). Ma liste garde aussi le nom, l'affiche et l'année, pour s'afficher sans réseau, et
 * les applis où le titre était déjà disponible (pour prévenir quand il arrive sur une nouvelle).
 * Java pur, testé.
 */
final class RecoLists {
    private RecoLists() { }

    static final int MAX_LIST = 100, MAX_SET = 300;

    /** Identifiant d'un titre : « movie:603 », « tv:1399 ». */
    static boolean validId(String id) { return id != null && id.matches("(movie|tv):[0-9]{1,10}"); }

    /** Un titre de Ma liste. */
    static final class Item {
        final String id, name, poster, year;
        /** Applis (paquets) où il était disponible à la dernière vérification, séparées par des virgules. */
        String on;
        Item(String id, String name, String poster, String year, String on) {
            this.id = id; this.name = name; this.poster = poster; this.year = year; this.on = on == null ? "" : on;
        }
        String type() { return id.substring(0, id.indexOf(':')); }
        String tmdbId() { return id.substring(id.indexOf(':') + 1); }
    }

    private static String clean(String s, int max) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && b.length() < max; i++) {
            char c = s.charAt(i);
            if (c >= 0x20 && c != '\t' && c != '\n') b.append(c);
        }
        return b.toString();
    }

    /** Lignes « id⇥nom⇥affiche⇥année⇥applis » ; ce qui est mal formé est ignoré. */
    static List<Item> parse(String raw) {
        List<Item> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        Set<String> seen = new LinkedHashSet<>();
        for (String line : raw.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length < 4 || !validId(f[0]) || !seen.add(f[0]) || out.size() >= MAX_LIST) continue;
            String poster = f[2].matches("/[A-Za-z0-9_.-]{1,80}") ? f[2] : "";
            out.add(new Item(f[0], clean(f[1], 120), poster, clean(f[3], 4), f.length > 4 ? clean(f[4], 600) : ""));
        }
        return out;
    }

    static String serialize(List<Item> items) {
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (Item i : items) {
            if (!validId(i.id) || n++ >= MAX_LIST) continue;
            if (b.length() > 0) b.append('\n');
            b.append(i.id).append('\t').append(clean(i.name, 120)).append('\t').append(i.poster == null ? "" : i.poster)
                    .append('\t').append(clean(i.year, 4)).append('\t').append(clean(i.on, 600));
        }
        return b.toString();
    }

    static boolean contains(List<Item> items, String id) {
        for (Item i : items) if (i.id.equals(id)) return true;
        return false;
    }

    /** Ajouté en tête (le plus récent d'abord), ou retiré s'il y était déjà. */
    static List<Item> toggle(List<Item> items, Item it) {
        List<Item> out = new ArrayList<>();
        boolean had = false;
        for (Item i : items) { if (i.id.equals(it.id)) had = true; else out.add(i); }
        if (!had) out.add(0, it);
        while (out.size() > MAX_LIST) out.remove(out.size() - 1);
        return out;
    }

    /** Applis où le titre vient d'arriver (présentes maintenant, absentes avant) ; vide sinon. */
    static List<String> arrived(String before, List<String> now) {
        List<String> out = new ArrayList<>();
        Set<String> old = new LinkedHashSet<>();
        for (String p : (before == null ? "" : before).split(",")) if (!p.isEmpty()) old.add(p);
        for (String p : now) if (!old.contains(p)) out.add(p);
        return out;
    }

    // ------------------------------------------------------------------ ensembles (j'aime, pas pour moi, déjà vu)

    static Set<String> parseSet(String raw) {
        Set<String> out = new LinkedHashSet<>();
        if (raw == null) return out;
        for (String s : raw.split(",")) if (validId(s) && out.size() < MAX_SET) out.add(s);
        return out;
    }

    static String serializeSet(Set<String> s) {
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (String x : s) {
            if (!validId(x) || n++ >= MAX_SET) continue;
            if (b.length() > 0) b.append(',');
            b.append(x);
        }
        return b.toString();
    }
}
