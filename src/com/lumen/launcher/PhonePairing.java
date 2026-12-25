// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

/**
 * Téléphone relié, tel que la TV le garde (chiffré par Vault) pour qu'il se reconnecte sans
 * rescanner le QR code après une veille, un redémarrage de Lumen ou une coupure du Wi-Fi.
 * Java pur, testé.
 */
final class PhonePairing {
    /**
     * Avance prise sur les numéros déjà utilisés, enregistrée avec la liaison (numéros en
     * microsecondes : une minute). Après un redémarrage, tout numéro sous cette borne est refusé :
     * une requête captée avant ne peut pas être rejouée, et la TV n'écrit qu'une fois par minute.
     */
    static final long RESERVE = 60_000_000L;

    final String sid, key;
    /** Port d'écoute : la page déjà ouverte sur le téléphone ne connaît que lui. */
    final int port;
    /** Adresse du téléphone sur le Wi-Fi (suivie quand elle change). */
    volatile String ip;
    volatile String name;
    /** « Autoriser et se souvenir » : gardé bien plus longtemps. */
    volatile boolean remembered;
    volatile long lastUsed;
    /** Numéros de message refusés jusqu'à celui-ci au prochain démarrage. */
    volatile long floor;

    PhonePairing(String sid, String key, int port, String ip, String name, boolean remembered, long lastUsed, long floor) {
        this.sid = sid;
        this.key = key;
        this.port = port;
        this.ip = ip;
        this.name = name;
        this.remembered = remembered;
        this.lastUsed = lastUsed;
        this.floor = floor;
    }

    /** Le numéro accepté dépasse-t-il l'avance enregistrée ? Si oui, elle est repoussée et la liaison est à enregistrer. */
    synchronized boolean reserve(long seq) {
        if (seq <= floor) return false;
        floor = seq + RESERVE;
        return true;
    }

    String encode() {
        return "1|" + sid + "|" + key + "|" + port + "|" + ip + "|" + (remembered ? 1 : 0) + "|" + lastUsed + "|" + floor + "|" + name;
    }

    /** Liaison relue, ou null si rien n'est enregistré ou si la valeur est abîmée. */
    static PhonePairing decode(String s) {
        if (s == null) return null;
        String[] p = s.split("\\|", 9);
        if (p.length != 9 || !p[0].equals("1") || !p[1].matches("[A-Za-z0-9]{32}") || !p[2].matches("[A-Za-z0-9]{32}")
                || !p[4].matches("[0-9.]{7,15}")) return null;
        try {
            int port = Integer.parseInt(p[3]);
            if (port < 1 || port > 65535) return null;
            return new PhonePairing(p[1], p[2], port, p[4], p[8], p[5].equals("1"), Long.parseLong(p[6]), Long.parseLong(p[7]));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
