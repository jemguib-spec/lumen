// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.ArrayList;
import java.util.List;

/**
 * Soirée film : ce qu'il faut demander à Home Assistant pour préparer la pièce de la TV, et pour lui
 * rendre sa lumière. Une seule pièce est touchée, jamais le reste de la maison ; un garage ou un
 * portail n'est pas un volet. Java pur, testé.
 */
final class FilmPlan {
    private FilmPlan() { }

    /** Lumière qui reste pendant le film, en %, quand l'ampoule sait baisser. */
    static final int DIM = 10;

    /** Pièces où il y a quelque chose à préparer, dans l'ordre alphabétique. */
    static List<String> rooms(List<HomeAssistant.Entity> all) {
        java.util.TreeSet<String> out = new java.util.TreeSet<>();
        if (all != null) for (HomeAssistant.Entity e : all)
            if (!e.area.isEmpty() && ("light".equals(e.domain) || shutter(e))) out.add(e.area);
        return new ArrayList<>(out);
    }

    /** La pièce choisie, sinon le salon, sinon celle où se trouve un lecteur ; « » si on ne sait pas. */
    static String room(List<HomeAssistant.Entity> all, String chosen) {
        List<String> rooms = rooms(all);
        if (chosen != null && !chosen.isEmpty()) return rooms.contains(chosen) ? chosen : "";
        for (String r : rooms) {
            String f = AppCategory.fold(r);
            if (f.contains("salon") || f.contains("sejour") || f.contains("living") || f.contains("cinema")) return r;
        }
        if (all != null) for (HomeAssistant.Entity e : all) if ("media_player".equals(e.domain) && rooms.contains(e.area)) return e.area;
        return "";
    }

    /** Un volet, un store ou un rideau : jamais une porte de garage, un portail ou une fenêtre motorisée. */
    static boolean shutter(HomeAssistant.Entity e) {
        if (!"cover".equals(e.domain)) return false;
        if ("shutter".equals(e.kind) || "blind".equals(e.kind) || "shade".equals(e.kind) || "curtain".equals(e.kind)) return true;
        if (!e.kind.isEmpty()) return false;
        String n = AppCategory.fold(e.name);
        return (n.contains("volet") || n.contains("store") || n.contains("rideau")) && !n.contains("garage") && !n.contains("portail");
    }

    /** Lumières allumées de la pièce. Une ampoule passe avant le groupe qui la contient : lui rallumerait les éteintes. */
    static List<HomeAssistant.Entity> lit(List<HomeAssistant.Entity> all, String room) {
        List<HomeAssistant.Entity> bulbs = new ArrayList<>(), groups = new ArrayList<>();
        if (all != null && !room.isEmpty()) for (HomeAssistant.Entity e : all)
            if ("light".equals(e.domain) && e.on() && room.equals(e.area) && HomeAssistant.validEntityId(e.id)) (e.group ? groups : bulbs).add(e);
        return bulbs.isEmpty() ? groups : bulbs;
    }

    /** Baisser ou éteindre les lumières allumées de la pièce. */
    static List<String[]> dim(List<HomeAssistant.Entity> all, String room) {
        List<String[]> out = new ArrayList<>();
        for (HomeAssistant.Entity e : lit(all, room))
            if (!e.dim) out.add(service("light", "turn_off", e.id, ""));
            else if (e.level > DIM || e.level < 0) out.add(service("light", "turn_on", e.id, ",\"brightness_pct\":" + DIM));
        return out;
    }

    /** Rendre à la pièce la lumière qu'elle avait. */
    static List<String[]> undim(List<HomeAssistant.Entity> before, String room) {
        List<String[]> out = new ArrayList<>();
        for (HomeAssistant.Entity e : lit(before, room))
            out.add(service("light", "turn_on", e.id, e.dim && e.level > 0 ? ",\"brightness_pct\":" + Math.min(100, e.level) : ""));
        return out;
    }

    /** Fermer les volets ouverts de la pièce. */
    static List<String[]> close(List<HomeAssistant.Entity> all, String room) {
        List<String[]> out = new ArrayList<>();
        if (all != null && !room.isEmpty()) for (HomeAssistant.Entity e : all)
            if (shutter(e) && e.on() && room.equals(e.area) && HomeAssistant.validEntityId(e.id)) out.add(service("cover", "close_cover", e.id, ""));
        return out;
    }

    private static String[] service(String domain, String name, String id, String more) {
        return new String[]{"/api/services/" + domain + "/" + name, "{\"entity_id\":\"" + id + "\"" + more + "}"};
    }
}
