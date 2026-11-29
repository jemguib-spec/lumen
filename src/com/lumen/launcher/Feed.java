// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.ArrayList;
import java.util.List;

/**
 * Le fil de Lumen dans le volet : ce que Lumen a remarqué pour toi (nouvelle saison, titre arrivé sur
 * tes applis, alerte de la maison, mise à jour), gardé une semaine au plus, 20 au plus, le plus récent
 * d'abord. Une même nouvelle dans la journée remplace l'ancienne. Enregistré sur la TV :
 * « quand\tgenre\ttitre\ttexte\taction » par ligne. Java pur, testé.
 */
final class Feed {
    private Feed() { }

    static final int MAX = 20;
    static final long WEEK = 7L * 24 * 3600_000L, DAY = 24 * 3600_000L;
    /** Genres : nouvelle saison, Ma liste, maison, mise à jour, Ciné-Match. */
    static final String SEASON = "saison", LIST = "liste", HOUSE = "maison", UPDATE = "maj", MATCH = "match";

    static final class Item {
        final long when;
        final String kind, title, text, action;
        Item(long when, String kind, String title, String text, String action) {
            this.when = when; this.kind = clean(kind); this.title = clean(title); this.text = clean(text); this.action = clean(action);
        }
    }

    private static String clean(String s) {
        String c = s == null ? "" : s.replaceAll("[\\t\\n\\r]", " ").trim();
        return c.length() > 160 ? c.substring(0, 160) : c;
    }

    static List<Item> parse(String raw, long now) {
        List<Item> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String line : raw.split("\n")) {
            String[] p = line.split("\t", -1);
            if (p.length < 5) continue;
            long w;
            try { w = Long.parseLong(p[0]); } catch (NumberFormatException e) { continue; }
            if (now - w > WEEK || w > now + DAY || p[2].isEmpty()) continue;
            out.add(new Item(w, p[1], p[2], p[3], p[4]));
            if (out.size() >= MAX) break;
        }
        return out;
    }

    static String serialize(List<Item> items) {
        StringBuilder b = new StringBuilder();
        for (Item i : items) {
            if (b.length() > 0) b.append('\n');
            b.append(i.when).append('\t').append(i.kind).append('\t').append(i.title).append('\t').append(i.text).append('\t').append(i.action);
        }
        return b.toString();
    }

    /** Ajoute en tête (une nouvelle de même titre dans les dernières 24 h est remplacée). */
    static String add(String raw, Item it, long now) {
        List<Item> l = parse(raw, now);
        List<Item> out = new ArrayList<>();
        out.add(it);
        for (Item x : l) {
            if (x.title.equals(it.title) && Math.abs(it.when - x.when) < DAY) continue;
            if (out.size() >= MAX) break;
            out.add(x);
        }
        return serialize(out);
    }

    /** Retire une nouvelle (OK dessus, ou « Tout effacer » : when = -1). */
    static String remove(String raw, long when, long now) {
        if (when < 0) return "";
        List<Item> out = new ArrayList<>();
        for (Item x : parse(raw, now)) if (x.when != when) out.add(x);
        return serialize(out);
    }

    /** Nouvelles arrivées depuis la dernière ouverture du volet (pour la cloche). */
    static int unread(String raw, long seen, long now) {
        int n = 0;
        for (Item x : parse(raw, now)) if (x.when > seen) n++;
        return n;
    }

    /**
     * Ordre du volet selon l'heure : « matin » (6-11 h : la météo d'abord), « soir » (18-22 h : ce soir
     * et la maison d'abord), « nuit » (22-3 h : la minuterie d'abord), sinon « jour ».
     */
    static String moment(int hour) {
        if (hour >= 6 && hour < 11) return "matin";
        if (hour >= 18 && hour < 22) return "soir";
        if (hour >= 22 || hour < 3) return "nuit";
        return "jour";
    }
}
