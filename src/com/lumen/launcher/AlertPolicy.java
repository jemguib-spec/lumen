// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.Locale;

/**
 * Alertes de la maison sur la TV : quels capteurs de Home Assistant comptent (porte, fenêtre,
 * garage, fuite d'eau, fumée, gaz, sonnette) et quel changement d'état les déclenche. Lumen ne
 * fait que lire ces capteurs. Java pur, testé.
 */
final class AlertPolicy {
    private AlertPolicy() { }

    static final String DOOR = "door", LEAK = "leak", DANGER = "danger", BELL = "bell";

    /** Identifiant d'un capteur lisible pour les alertes (binary_sensor ou event), vérifié avant tout envoi. */
    static boolean validId(String id) {
        return id != null && id.length() <= 120 && id.matches("(binary_sensor|event)\\.[a-z0-9_]+");
    }

    private static boolean bellName(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return n.contains("sonnette") || n.contains("doorbell") || n.contains("carillon") || n.contains("interphone");
    }

    static boolean validCamera(String id) { return id != null && id.length() <= 120 && id.matches("camera\\.[a-z0-9_]+"); }

    /**
     * Caméra à montrer quand cette sonnette appelle : celle du réglage, sinon celle qui porte le même
     * nom ou parle de la porte. Jamais une caméra au hasard (celle d'une chambre) : « » si aucune ne
     * convient. cams : { identifiant, nom }.
     */
    static String camera(String chosen, String bellId, String bellName, java.util.List<String[]> cams) {
        if (chosen != null && !chosen.isEmpty()) return validCamera(chosen) ? chosen : "";
        String best = "";
        int top = 0;
        String bell = AppCategory.fold((bellId == null ? "" : bellId.substring(bellId.indexOf('.') + 1)) + " " + (bellName == null ? "" : bellName)).replace('_', ' ');
        for (String[] c : cams) {
            if (!validCamera(c[0])) continue;
            String own = AppCategory.fold(c[0].substring(7) + " " + c[1]).replace('_', ' ');
            int score = 0;
            for (String k : DOOR_WORDS) if (own.contains(k)) { score += 10; break; }
            // un même appareil range sa sonnette et sa caméra sous le même nom
            for (String w : new java.util.HashSet<>(java.util.Arrays.asList(own.split("[^a-z0-9]+")))) if (w.length() > 3 && !w.startsWith("camera") && (" " + bell + " ").contains(" " + w + " ")) score += 4;
            if (score > top) { top = score; best = c[0]; }
        }
        return best;
    }

    private static final String[] DOOR_WORDS = {"sonnette", "doorbell", "interphone", "visiophone", "portier", "porte", "entree", "portail", "palier", "front door"};

    /** Genre d'alerte d'un capteur, ou null s'il ne compte pas. */
    static String kind(String id, String deviceClass, String name) {
        if (!validId(id)) return null;
        String dc = deviceClass == null ? "" : deviceClass;
        if (id.startsWith("event.")) return "doorbell".equals(dc) || bellName(name) ? BELL : null;
        if (bellName(name)) return BELL;
        switch (dc) {
            case "door": case "window": case "garage_door": case "opening": return DOOR;
            case "moisture": return LEAK;
            case "smoke": case "gas": case "carbon_monoxide": case "safety": return DANGER;
            default: return null;
        }
    }

    /** Ce changement d'état déclenche-t-il l'alerte ? (jamais à la première lecture) */
    static boolean fires(String id, String kind, String before, String after) {
        if (kind == null || before == null || after == null || after.equals(before)) return false;
        if ("unavailable".equals(after) || "unknown".equals(after) || "unavailable".equals(before) || "unknown".equals(before)) return false;
        if (id.startsWith("event.")) return true; // un événement : son état est l'heure du dernier appui
        return "on".equals(after) && "off".equals(before);
    }

    /** Titres des alertes (traduits à l'affichage ; vérifiés par tools/i18n_check.py). */
    static final String[] TITLES = {"On sonne à la porte", "Fuite d'eau", "Alerte", "Ouvert"};

    /** Titre de l'alerte (à traduire, puis complété du nom du capteur sauf pour la sonnette). */
    static String title(String kind) {
        switch (kind) {
            case BELL: return TITLES[0];
            case LEAK: return TITLES[1];
            case DANGER: return TITLES[2];
            default: return TITLES[3];
        }
    }

    /** Couleur du bandeau : chaude pour la sonnette, rouge pour un danger, bleue sinon. */
    static int color(String kind) {
        switch (kind) {
            case BELL: return 0xFFFFC77A;
            case DANGER: return 0xFFFF5A4E;
            case LEAK: return 0xFF4FA3FF;
            default: return 0xFF8CC8FF;
        }
    }
}
