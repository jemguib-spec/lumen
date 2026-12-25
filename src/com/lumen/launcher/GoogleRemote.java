// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509KeyManager;
import javax.net.ssl.X509TrustManager;

/**
 * Chaîne +/−, chiffres et couleurs dans les autres applis. Le service d'accessibilité d'Android ne
 * sait pas appuyer sur ces touches ; le service de télécommande de Google déjà présent sur la TV (celui
 * de l'appli Google Home) sait le faire. Lumen lui parle sur la TV même, sans passer par Internet :
 * - port 6467, une seule fois : la TV affiche un code, recopié sur le téléphone, qui relie les deux ;
 * - port 6466 ensuite : une connexion chiffrée, ouverte au premier appui et gardée quelques minutes.
 * Protocole « Android TV Remote v2 » (messages protobuf précédés de leur longueur), écrit ici à la
 * main : une poignée de champs suffit. Java pur, testé (tests/GoogleRemoteTest.java).
 */
final class GoogleRemote {
    /** Ce que Lumen garde d'une fois sur l'autre : son certificat, sa clé, et si la TV l'a accepté. */
    interface Store { String load(); void save(String v); }

    enum Result { OK, UNPAIRED, DOWN, BAD_CODE }

    static final int KEY_PORT = 6466, PAIR_PORT = 6467;
    private static final int CONNECT_MS = 1500, START_MS = 4000, PAIR_MS = 10_000;
    private static final long KEEP_MS = 5 * 60_000L;
    /** Signe de vie, touches, marche/arrêt, volume, liens : les fonctions annoncées par les télécommandes connues. */
    private static final int FEATURES = 1 | 2 | 32 | 64 | 512;

    private final Store store;
    private final InetAddress[] hosts;
    private final int keyPort, pairPort;
    private Pairing pairing;
    private Link link;

    GoogleRemote(Store store, int keyPort, int pairPort, InetAddress... hosts) {
        this.store = store;
        this.keyPort = keyPort;
        this.pairPort = pairPort;
        this.hosts = hosts;
    }

    boolean paired() { return store.load().startsWith("1|"); }

    /** Demande à la TV d'afficher son code. */
    synchronized Result startPairing() {
        cancelPairing();
        try {
            Identity id = Identity.parse(store.load());
            if (id == null) { id = Identity.create(); store.save("0|" + id.encode()); }
            pairing = new Pairing(open(id, pairPort), id);
            pairing.begin();
            return Result.OK;
        } catch (Exception e) {
            cancelPairing();
            return Result.DOWN;
        }
    }

    /** Code lu sur la TV. BAD_CODE : on peut le retaper ; DOWN : la TV a refermé son code, il en faut un nouveau. */
    synchronized Result finishPairing(String code) {
        if (pairing == null) return Result.DOWN;
        try {
            if (!pairing.finish(code)) return Result.BAD_CODE;
            store.save("1|" + pairing.id.encode());
            if (link != null) { link.close(); link = null; }
            cancelPairing();
            return Result.OK;
        } catch (Exception e) {
            cancelPairing();
            return Result.DOWN;
        }
    }

    synchronized void cancelPairing() {
        if (pairing != null) close(pairing.sock);
        pairing = null;
    }

    /** Appuie sur une touche (KeyEvent.KEYCODE_…) dans l'appli à l'écran. Jamais sur le fil d'affichage. */
    synchronized Result press(int keyCode) {
        if (!paired()) return Result.UNPAIRED;
        Result r = Result.DOWN;
        for (int i = 0; i < 2; i++) { // la connexion gardée a pu se fermer entre-temps : on en ouvre une autre
            try {
                if (link == null || link.closed) link = new Link(open(Identity.parse(store.load()), keyPort));
                link.press(keyCode);
                return Result.OK;
            } catch (SSLException e) { r = Result.UNPAIRED; // la TV ne reconnaît plus Lumen (service réinitialisé)
            } catch (Exception e) { r = Result.DOWN; }
            if (link != null) link.close();
            link = null;
        }
        return r;
    }

    private SSLSocket open(final Identity id, int port) throws Exception {
        if (id == null) throw new SSLException("identité illisible");
        IOException last = new IOException("aucune adresse");
        for (InetAddress host : hosts) {
            if (host == null) continue;
            Socket raw = new Socket();
            try {
                raw.connect(new InetSocketAddress(host, port), CONNECT_MS);
                raw.setSoTimeout(PAIR_MS);
                raw.setTcpNoDelay(true);
                SSLContext c = SSLContext.getInstance("TLS");
                c.init(new KeyManager[]{id}, new TrustManager[]{ANY}, null);
                SSLSocket s = (SSLSocket) c.getSocketFactory().createSocket(raw, host.getHostAddress(), port, true);
                s.startHandshake();
                return s;
            } catch (IOException e) {
                close(raw);
                if (e instanceof SSLException) throw e;
                last = e;
            }
        }
        throw last;
    }

    private static void close(Socket s) { try { s.close(); } catch (Exception ignored) { } }

    /**
     * Le service présente un certificat fabriqué par la TV, qu'aucune autorité ne signe. La connexion ne
     * quitte pas la TV, et le code affiché lie les deux certificats entre eux au moment de la liaison.
     */
    private static final X509TrustManager ANY = new X509TrustManager() {
        @Override public void checkClientTrusted(X509Certificate[] c, String t) { }
        @Override public void checkServerTrusted(X509Certificate[] c, String t) { }
        @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    };

    // ------------------------------------------------------------------ liaison (une fois)

    private static final class Pairing {
        final SSLSocket sock;
        final Identity id;

        Pairing(SSLSocket s, Identity id) { sock = s; this.id = id; }

        private void send(Msg body) throws IOException { write(sock.getOutputStream(), new Msg().num(1, 2).num(2, 200).add(body)); }

        /** Réponse attendue : le champ « field », avec le statut 200. */
        private void expect(int field) throws IOException {
            byte[] m = read(sock.getInputStream());
            if (num(m, 2, 0) != 200 || bytes(m, field) == null) throw new IOException("liaison refusée");
        }

        void begin() throws IOException {
            Msg hexa = new Msg().num(1, 3).num(2, 6); // code hexadécimal de 6 caractères
            send(new Msg().msg(10, new Msg().text(1, "atvremote").text(2, "Lumen")));
            expect(11);
            send(new Msg().msg(20, new Msg().msg(1, hexa).num(3, 1)));
            expect(20);
            send(new Msg().msg(30, new Msg().msg(1, hexa).num(2, 1)));
            expect(31); // la TV affiche son code
        }

        /** Faux si le code est mal recopié (il porte sa propre vérification) : rien n'est alors envoyé. */
        boolean finish(String code) throws Exception {
            byte[] secret = secret((RSAPublicKey) id.cert.getPublicKey(),
                    (RSAPublicKey) sock.getSession().getPeerCertificates()[0].getPublicKey(), code);
            if (secret == null) return false;
            send(new Msg().msg(40, new Msg().bytes(1, secret)));
            expect(41);
            return true;
        }
    }

    /** Preuve envoyée à la TV : SHA-256 des deux clés publiques et de la fin du code ; null si le début du code ne correspond pas. */
    static byte[] secret(RSAPublicKey client, RSAPublicKey server, String code) throws Exception {
        if (code == null || !code.matches("[0-9A-Fa-f]{6}")) return null;
        MessageDigest h = MessageDigest.getInstance("SHA-256");
        for (RSAPublicKey k : new RSAPublicKey[]{client, server}) {
            h.update(unsigned(k.getModulus()));
            h.update(unsigned(k.getPublicExponent()));
        }
        h.update((byte) Integer.parseInt(code.substring(2, 4), 16));
        h.update((byte) Integer.parseInt(code.substring(4, 6), 16));
        byte[] d = h.digest();
        return (d[0] & 0xFF) == Integer.parseInt(code.substring(0, 2), 16) ? d : null;
    }

    private static byte[] unsigned(BigInteger n) {
        byte[] b = n.toByteArray();
        return b[0] == 0 && b.length > 1 ? java.util.Arrays.copyOfRange(b, 1, b.length) : b;
    }

    // ------------------------------------------------------------------ touches

    private static final class Link implements Runnable {
        final SSLSocket sock;
        final CountDownLatch ready = new CountDownLatch(1);
        volatile boolean closed, started;
        volatile IOException error;
        volatile long usedAt = System.nanoTime();

        Link(SSLSocket s) throws IOException {
            sock = s;
            sock.setSoTimeout(60_000); // la TV donne signe de vie toutes les quelques secondes
            Thread t = new Thread(this, "lumen-touches-tv");
            t.setDaemon(true);
            t.start();
            try { ready.await(START_MS, TimeUnit.MILLISECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            if (started) return;
            close();
            throw error != null ? error : new IOException("la TV ne répond pas");
        }

        void press(int keyCode) throws IOException {
            usedAt = System.nanoTime();
            send(new Msg().msg(10, new Msg().num(1, keyCode).num(2, 3))); // 3 : appui court
        }

        private void send(Msg m) throws IOException {
            synchronized (sock) { write(sock.getOutputStream(), m); }
        }

        void close() { closed = true; GoogleRemote.close(sock); }

        @Override public void run() {
            boolean heard = false;
            int features = FEATURES;
            try {
                InputStream in = sock.getInputStream();
                while (!closed) {
                    byte[] m = read(in);
                    heard = true;
                    byte[] b;
                    if ((b = bytes(m, 1)) != null) { // présentation : on répond avec les fonctions communes
                        features &= (int) num(b, 1, 0);
                        send(new Msg().msg(1, new Msg().num(1, features).msg(2, new Msg().num(3, 1).text(4, "1").text(5, "atvremote").text(6, "1.0.0"))));
                    } else if (bytes(m, 2) != null) send(new Msg().msg(2, new Msg().num(1, features)));
                    else if ((b = bytes(m, 8)) != null) send(new Msg().msg(9, new Msg().num(1, num(b, 1, 0)))); // signe de vie
                    else if (bytes(m, 40) != null) { started = true; ready.countDown(); }
                    if (started && System.nanoTime() - usedAt > KEEP_MS * 1_000_000L) break;
                }
            } catch (IOException e) {
                // fermée avant le premier mot : la TV ne connaît pas (ou plus) ce certificat
                error = !heard && e instanceof EOFException ? new SSLException("certificat refusé") : e;
            } catch (RuntimeException e) {
                error = new IOException("réponse illisible");
            }
            close();
            ready.countDown();
        }
    }

    // ------------------------------------------------------------------ messages protobuf

    /** Message en construction : seulement les types utiles (nombre, texte, octets, sous-message). */
    static final class Msg {
        private final ByteArrayOutputStream b = new ByteArrayOutputStream();
        Msg num(int field, long v) { varint(b, field << 3); varint(b, v); return this; }
        Msg bytes(int field, byte[] v) { varint(b, field << 3 | 2); varint(b, v.length); b.write(v, 0, v.length); return this; }
        Msg text(int field, String v) { return bytes(field, v.getBytes(java.nio.charset.Charset.forName("UTF-8"))); }
        Msg msg(int field, Msg v) { return bytes(field, v.done()); }
        Msg add(Msg o) { byte[] v = o.done(); b.write(v, 0, v.length); return this; }
        byte[] done() { return b.toByteArray(); }
    }

    private static void varint(ByteArrayOutputStream b, long v) {
        while ((v & ~0x7FL) != 0) { b.write((int) (v & 0x7F) | 0x80); v >>>= 7; }
        b.write((int) v);
    }

    static void write(OutputStream out, Msg m) throws IOException {
        byte[] v = m.done();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        varint(b, v.length);
        b.write(v, 0, v.length);
        out.write(b.toByteArray()); // en une fois : longueur et message dans le même envoi
        out.flush();
    }

    static byte[] read(InputStream in) throws IOException {
        int len = 0;
        for (int shift = 0; ; shift += 7) {
            int c = in.read();
            if (c < 0) throw new EOFException();
            len |= (c & 0x7F) << shift;
            if (c < 0x80) break;
            if (shift >= 21) throw new IOException("message trop long");
        }
        if (len > 256 * 1024) throw new IOException("message trop long");
        byte[] m = new byte[len];
        for (int n = 0; n < len; ) {
            int k = in.read(m, n, len - n);
            if (k < 0) throw new EOFException();
            n += k;
        }
        return m;
    }

    /** Valeur du champ numérique, ou « none » s'il est absent. */
    static long num(byte[] m, int field, long none) throws IOException { Object v = find(m, field); return v instanceof Long ? (Long) v : none; }

    /** Contenu du champ texte, octets ou sous-message, ou null s'il est absent. */
    static byte[] bytes(byte[] m, int field) throws IOException { Object v = find(m, field); return v instanceof byte[] ? (byte[]) v : null; }

    private static Object find(byte[] m, int field) throws IOException {
        int[] p = {0};
        while (p[0] < m.length) {
            long tag = varint(m, p);
            Object v = null;
            switch ((int) (tag & 7)) {
                case 0: v = varint(m, p); break;
                case 1: p[0] += 8; break;
                case 5: p[0] += 4; break;
                case 2:
                    long n = varint(m, p);
                    if (n < 0 || n > m.length - p[0]) throw new IOException("message abîmé");
                    v = java.util.Arrays.copyOfRange(m, p[0], p[0] + (int) n);
                    p[0] += (int) n;
                    break;
                default: throw new IOException("message abîmé");
            }
            if (tag >>> 3 == field && v != null) return v;
        }
        return null;
    }

    private static long varint(byte[] m, int[] p) throws IOException {
        long v = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            if (p[0] >= m.length) throw new IOException("message abîmé");
            byte c = m[p[0]++];
            v |= (long) (c & 0x7F) << shift;
            if (c >= 0) return v;
        }
        throw new IOException("message abîmé");
    }

    // ------------------------------------------------------------------ identité de Lumen

    /** Certificat et clé de Lumen, créés sur la TV à la première liaison ; c'est à eux que la TV le reconnaît. */
    static final class Identity implements X509KeyManager {
        final X509Certificate cert;
        final PrivateKey key;

        private Identity(X509Certificate c, PrivateKey k) { cert = c; key = k; }

        static Identity create() throws Exception {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            KeyPair kp = g.generateKeyPair();
            byte[] alg = der(0x30, new byte[]{0x06, 0x09, 0x2A, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xF7, 0x0D, 0x01, 0x01, 0x0B}, new byte[]{0x05, 0}); // sha256WithRSA
            byte[] name = der(0x30, der(0x31, der(0x30, new byte[]{0x06, 0x03, 0x55, 0x04, 0x03}, der(0x0C, ascii("Lumen")))));
            // dates larges : l'horloge d'une TV qui démarre peut être fausse
            byte[] dates = der(0x30, der(0x17, ascii("200101000000Z")), der(0x17, ascii("491231235959Z")));
            byte[] serial = new BigInteger(63, new SecureRandom()).add(BigInteger.ONE).toByteArray();
            byte[] tbs = der(0x30, der(0xA0, der(0x02, new byte[]{2})), der(0x02, serial), alg, name, dates, name, kp.getPublic().getEncoded());
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initSign(kp.getPrivate());
            s.update(tbs);
            return new Identity(x509(der(0x30, tbs, alg, der(0x03, new byte[]{0}, s.sign()))), kp.getPrivate());
        }

        String encode() throws Exception { return Signer.hex(cert.getEncoded()) + "|" + Signer.hex(key.getEncoded()); }

        /** Lit « accepté|certificat|clé » ; null si vide ou abîmé. */
        static Identity parse(String v) {
            try {
                String[] p = v.split("\\|");
                return p.length != 3 ? null : new Identity(x509(unhex(p[1])),
                        KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(unhex(p[2]))));
            } catch (Exception e) {
                return null;
            }
        }

        private static X509Certificate x509(byte[] der) throws Exception {
            Certificate c = CertificateFactory.getInstance("X.509").generateCertificate(new java.io.ByteArrayInputStream(der));
            return (X509Certificate) c;
        }

        private static byte[] unhex(String h) {
            byte[] b = new byte[h.length() / 2];
            for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
            return b;
        }

        private static byte[] ascii(String s) { return s.getBytes(java.nio.charset.Charset.forName("US-ASCII")); }

        /** Élément ASN.1 : type, longueur, contenu. */
        private static byte[] der(int tag, byte[]... parts) {
            ByteArrayOutputStream c = new ByteArrayOutputStream(), out = new ByteArrayOutputStream();
            for (byte[] p : parts) c.write(p, 0, p.length);
            int n = c.size();
            out.write(tag);
            if (n < 0x80) out.write(n);
            else if (n < 0x100) { out.write(0x81); out.write(n); }
            else { out.write(0x82); out.write(n >> 8); out.write(n); }
            byte[] b = c.toByteArray();
            out.write(b, 0, n);
            return out.toByteArray();
        }

        // un seul certificat, toujours présenté
        @Override public String chooseClientAlias(String[] types, Principal[] issuers, Socket s) { return "lumen"; }
        @Override public String[] getClientAliases(String type, Principal[] issuers) { return new String[]{"lumen"}; }
        @Override public X509Certificate[] getCertificateChain(String alias) { return new X509Certificate[]{cert}; }
        @Override public PrivateKey getPrivateKey(String alias) { return key; }
        @Override public String chooseServerAlias(String type, Principal[] issuers, Socket s) { return "lumen"; }
        @Override public String[] getServerAliases(String type, Principal[] issuers) { return new String[]{"lumen"}; }
    }
}
