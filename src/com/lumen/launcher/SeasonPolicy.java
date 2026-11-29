// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.HashMap;
import java.util.Map;

/** Alerte « nouvelle saison » : saisons connues et règle de l'alerte. Java pur, testé. */
final class SeasonPolicy {
    private SeasonPolicy() { }

    /** « 1399=8;66732=4 » ↔ table. Java pur. */
    static Map<String, Integer> parse(String raw) {
        Map<String, Integer> m = new HashMap<>();
        if (raw == null) return m;
        for (String p : raw.split(";")) {
            int eq = p.indexOf('=');
            if (eq <= 0) continue;
            try { m.put(p.substring(0, eq), Integer.parseInt(p.substring(eq + 1))); } catch (NumberFormatException ignored) { }
        }
        return m;
    }

    static String serialize(Map<String, Integer> m) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Integer> e : m.entrySet()) b.append(b.length() > 0 ? ";" : "").append(e.getKey()).append('=').append(e.getValue());
        return b.toString();
    }

    /** Une nouvelle saison vient-elle d'arriver ? (plus de saisons qu'avant, son dernier épisode diffusé il y a moins de 60 jours) */
    static boolean isNew(Integer known, int seasons, int lastSeason, long daysSinceLastAir) {
        return known != null && seasons > known && lastSeason == seasons && daysSinceLastAir >= 0 && daysSinceLastAir <= 60;
    }

}
