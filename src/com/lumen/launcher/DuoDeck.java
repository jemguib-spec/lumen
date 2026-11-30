// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Ciné-Match à deux : chacun son paquet de cartes (la TV et le téléphone), tirées du même réservoir.
 * Personne n'attend l'autre : on voit deux fois plus de titres. Quand l'un dit oui, le titre passe
 * en tête du paquet de l'autre ; s'il dit oui aussi : « Match ! ». Identifiants « movie:603 ». Java pur, testé.
 */
final class DuoDeck {
    private final Set<String> tvSeen = new HashSet<>(), phoneSeen = new HashSet<>();
    private final Set<String> tvYes = new LinkedHashSet<>(), phoneYes = new LinkedHashSet<>();
    private final Set<String> matches = new LinkedHashSet<>();

    /** La TV montre ce titre (il ne sera pas montré une deuxième fois à la TV). */
    void tvShows(String id) { tvSeen.add(id); }

    void phoneShows(String id) { phoneSeen.add(id); }

    /** Vote de la TV : true si c'est un match (le téléphone avait déjà dit oui). */
    boolean tv(String id, boolean yes) {
        tvSeen.add(id);
        if (!yes) return false;
        tvYes.add(id);
        return phoneYes.contains(id) && matches.add(id);
    }

    /** Vote du téléphone : true si c'est un match. */
    boolean phone(String id, boolean yes) {
        phoneSeen.add(id);
        if (!yes) return false;
        phoneYes.add(id);
        return tvYes.contains(id) && matches.add(id);
    }

    /** À montrer d'abord à la TV : un oui du téléphone qu'elle n'a pas encore vu (null : rien). */
    String forTv() { return firstUnseen(phoneYes, tvSeen); }

    /** À montrer d'abord au téléphone : un oui de la TV qu'il n'a pas encore vu. */
    String forPhone() { return firstUnseen(tvYes, phoneSeen); }

    private static String firstUnseen(Set<String> yes, Set<String> seen) {
        for (String id : yes) if (!seen.contains(id)) return id;
        return null;
    }

    List<String> matches() { return new ArrayList<>(matches); }

    /** Les titres qui n'ont plu qu'à l'un des deux (pour départager s'il n'y a pas de match). */
    List<String> singles() {
        List<String> out = new ArrayList<>();
        for (String id : tvYes) if (!matches.contains(id)) out.add(id);
        for (String id : phoneYes) if (!matches.contains(id) && !out.contains(id)) out.add(id);
        return out;
    }

    /** Déjà vu par l'un ou l'autre (ne plus tirer ce titre du réservoir). */
    boolean seenByAny(String id) { return tvSeen.contains(id) || phoneSeen.contains(id); }
}
