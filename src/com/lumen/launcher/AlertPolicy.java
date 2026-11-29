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
