// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Authentification de la page téléphone (Java pur, testable).
 * - Le QR code contient un jeton aléatoire de 128 bits, à usage unique, valable 10 minutes.
 * - Il est placé après « # » dans l'adresse : le navigateur ne l'envoie jamais tel quel sur le
 *   réseau ; la page l'échange une seule fois contre une session (cookie HttpOnly).
 * - Une seule session (un seul téléphone à la fois), qui expire après 12 heures sans activité, ou
 *   30 jours pour un téléphone mémorisé (« Autoriser et se souvenir »).
 * - Si un code PIN existe, les actions sensibles exigent qu'il ait été saisi sur le téléphone
 *   depuis moins de 5 minutes (« élévation » attachée à la session, perdue avec elle).
 * - 5 jetons refusés → le QR code affiché ne sert plus. Une session ouverte n'est pas touchée : un
 *   vieil onglet ou un autre appareil du Wi-Fi ne doit pas pouvoir déconnecter le téléphone.
 */
final class PhoneAuth {
    static final long TOKEN_TTL_MS = 10 * 60_000L;
    static final long SESSION_IDLE_MS = 12 * 60 * 60_000L;
    static final long REMEMBERED_IDLE_MS = 30L * 24 * 60 * 60_000L;
    static final int MAX_SESSIONS = 1;
    static final long ELEVATION_MS = 5 * 60_000L;
    static final int MAX_FAILURES = 5;

    interface Clock { long now(); }

    private final SecureRandom rnd = new SecureRandom();
    private final Clock clock;
    private String token;
    private long tokenExpiry;
    private final Map<String, Long> sessions = new HashMap<>();
    private final Map<String, Long> elevated = new HashMap<>();
    /** Sessions de téléphones mémorisés (durée longue). */
    private final Set<String> remembered = new HashSet<>();
    private int failures;

    PhoneAuth(Clock clock) { this.clock = clock; }

    /** Nouveau jeton (annule l'ancien et toutes les sessions). */
    synchronized String newToken() {
        token = random(22);
        tokenExpiry = clock.now() + TOKEN_TTL_MS;
        sessions.clear();
        elevated.clear();
        remembered.clear();
        failures = 0;
        return token;
    }

    /** Échange le jeton contre une session ; null si refusé. Le jeton ne sert qu'une fois. */
    synchronized String openSession(String presented) {
        if (locked()) return null;
        boolean ok = token != null && presented != null && clock.now() < tokenExpiry && equal(token, presented);
        if (!ok) { failures++; return null; }
        token = null; // usage unique
        purge();
        if (sessions.size() >= MAX_SESSIONS) return null;
        String id = random(32);
        sessions.put(id, clock.now());
        return id;
    }

    /** Session valide ? Prolonge sa durée de vie. */
    synchronized boolean check(String sessionId) {
        String k = find(sessionId);
        if (k == null) return false;
        // jamais en arrière : au démarrage, l'heure de la TV est parfois fausse quelques instants
        sessions.put(k, Math.max(sessions.get(k), clock.now()));
        return true;
    }

    /** Téléphone mémorisé (ou oublié) : change la durée de sa session. */
    synchronized void remember(String sessionId, boolean on) {
        String k = find(sessionId);
        if (k == null) return;
        if (on) remembered.add(k); else remembered.remove(k);
    }

    /** Reprend une session enregistrée avant un redémarrage ; sans effet si elle a expiré. */
    synchronized void restore(String sessionId, long lastUsed, boolean isRemembered) {
        sessions.clear();
        elevated.clear();
        remembered.clear();
        sessions.put(sessionId, lastUsed);
        if (isRemembered) remembered.add(sessionId);
        purge();
    }

    /** Un QR code affiché attend-il encore son téléphone ? */
    synchronized boolean awaitingScan() { return token != null && !locked() && clock.now() < tokenExpiry; }

    synchronized boolean locked() { return failures >= MAX_FAILURES; }

    /** Code PIN correct saisi sur ce téléphone : actions sensibles permises pendant 5 minutes. */
    synchronized void elevate(String sessionId) {
        String k = find(sessionId);
        if (k != null) elevated.put(k, clock.now() + ELEVATION_MS);
    }

    synchronized boolean isElevated(String sessionId) {
        String k = find(sessionId);
        Long until = k == null ? null : elevated.get(k);
        return until != null && clock.now() < until;
    }

    /** Déconnecte tous les téléphones (le QR code devra être rescanné). */
    synchronized void revokeAll() {
        sessions.clear();
        elevated.clear();
        remembered.clear();
        token = null;
    }

    private String find(String sessionId) {
        if (sessionId == null) return null;
        purge();
        for (String k : sessions.keySet()) if (equal(k, sessionId)) return k;
        return null;
    }

    /** Session encore valable ? Sans prolonger sa durée. */
    synchronized boolean has(String sessionId) { return find(sessionId) != null; }

    synchronized boolean hasSessions() { purge(); return !sessions.isEmpty(); }

    private void purge() {
        long now = clock.now();
        for (Iterator<Map.Entry<String, Long>> it = sessions.entrySet().iterator(); it.hasNext(); )
        {
            Map.Entry<String, Long> e = it.next();
            long max = remembered.contains(e.getKey()) ? REMEMBERED_IDLE_MS : SESSION_IDLE_MS;
            if (now - e.getValue() > max) { elevated.remove(e.getKey()); remembered.remove(e.getKey()); it.remove(); }
        }
    }

    /** Comparaison en temps constant (pas de fuite d'information par la durée). */
    static boolean equal(String a, String b) {
        try {
            return MessageDigest.isEqual(a.getBytes("UTF-8"), b.getBytes("UTF-8"));
        } catch (Exception e) {
            return false;
        }
    }

    private String random(int len) {
        String a = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        StringBuilder b = new StringBuilder(len);
        for (int i = 0; i < len; i++) b.append(a.charAt(rnd.nextInt(a.length())));
        return b.toString();
    }
}
