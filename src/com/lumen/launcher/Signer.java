// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.security.MessageDigest;
import java.util.Locale;
import java.util.TreeSet;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Signature des échanges téléphone ↔ TV (HMAC-SHA256). La clé est dans le QR code, après « # » :
 * le navigateur ne l'envoie jamais sur le réseau. Chaque requête porte un numéro qui ne peut
 * servir qu'une fois (pas de rejeu) et une signature sur méthode, adresse, numéro et contenu.
 * Sans la clé, impossible de fabriquer ou de modifier une requête, même en écoutant le Wi-Fi.
 * Java pur, testé.
 */
final class Signer {
    private final byte[] key;
    /** Numéros refusés jusqu'à celui-ci (compris). */
    private long floor;
    private final TreeSet<Long> recent = new TreeSet<>();
    static final int WINDOW = 256;

    Signer(String key) throws Exception { this(key, 0); }

    /** floor : numéros déjà utilisés avant un redémarrage, refusés d'office. */
    Signer(String key, long floor) throws Exception { this.key = key.getBytes("UTF-8"); this.floor = floor; }

    static String hmacHex(byte[] key, String msg) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(key, "HmacSHA256"));
        return hex(m.doFinal(msg.getBytes("UTF-8")));
    }

    static String sha256Hex(byte[] data) throws Exception { return hex(MessageDigest.getInstance("SHA-256").digest(data)); }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format(Locale.ROOT, "%02x", x));
        return s.toString();
    }

    /** Texte signé d'une requête HTTP. body null = contenu non signé (envoi de fichiers). */
    static String httpMessage(String method, String target, long seq, String bodyHash) {
        return method + "\n" + target + "\n" + seq + "\n" + (bodyHash == null ? "-" : bodyHash);
    }

    static String wsMessage(long seq, String payload) { return "ws\n" + seq + "\n" + payload; }

    static final int OK = 0, STALE = 1, BAD = 2;

    /** Signature juste et numéro jamais vu. */
    boolean verify(long seq, String msg, String sigHex) { return check(seq, msg, sigHex) == OK; }

    /**
     * OK ; BAD : signature fausse ; STALE : signature juste, mais numéro déjà vu ou trop ancien
     * (rejeu, ou téléphone dont l'horloge a reculé : il repart alors de highest()).
     * On retient les derniers numéros vus : des requêtes parallèles arrivent dans le désordre.
     */
    synchronized int check(long seq, String msg, String sigHex) {
        try {
            if (seq <= 0 || sigHex == null || !sigHex.matches("[0-9a-f]{64}")) return BAD;
            if (!MessageDigest.isEqual(hmacHex(key, msg).getBytes("UTF-8"), sigHex.getBytes("UTF-8"))) return BAD;
            if (seq <= floor || !recent.add(seq)) return STALE;
            if (recent.size() > WINDOW) floor = recent.pollFirst();
            return OK;
        } catch (Exception e) {
            return BAD;
        }
    }

    /** Plus grand numéro connu : tout numéro au-dessus sera accepté. */
    synchronized long highest() { return recent.isEmpty() ? floor : recent.last(); }
}
