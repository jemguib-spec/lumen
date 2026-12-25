// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Serveur web local pour régler Lumen depuis le téléphone.
 *
 * Sécurité :
 * - écoute uniquement sur l'adresse du réseau local de la TV, n'accepte que des clients du
 *   même réseau privé ; vérifie l'en-tête Host (protection contre le « DNS rebinding ») ;
 * - authentification par jeton à usage unique (PhoneAuth) puis cookie de session
 *   HttpOnly + SameSite=Strict ; toute requête d'écriture exige en plus l'en-tête X-Lumen
 *   (bloque les requêtes forgées depuis un autre site) ;
 * - en-têtes de sécurité stricts (CSP sans script externe ni inline, pas d'iframe) ;
 * - requêtes et corps bornés, 4 connexions simultanées au plus, délais d'attente courts ;
 * - fichiers reçus vérifiés et réécrits par MediaGuard ;
 * - sans téléphone relié : s'arrête dès que Lumen passe en arrière-plan, après 15 min sans
 *   activité ou après 5 jetons refusés ;
 * - avec un téléphone relié (accepté sur la TV) : reste à l'écoute tant que l'écran est allumé, et
 *   la liaison (PhonePairing) survit à la veille, au redémarrage de Lumen et aux coupures du Wi-Fi.
 */
final class PhoneServer {
    interface Host {
        AppRepo repo();
        Prefs prefs();
        Online online();
        void onFavoritesChanged();
        void onMineChanged(int received);
        void onSettingsRestored(int count);
        /** Lumen est-il à l'écran (accueil, applis, ambiances) ? Sinon, la TV affiche une autre appli. */
        boolean onTvHome();
        void phoneLaunch(AppRepo.App app);
        void phoneText(String text);
        /** n° d'ambiance à afficher, ou -1 pour quitter les ambiances. */
        void phoneAmbiance(int kind);
        boolean phoneTimer(int minutes);
        /** {ambiance affichée ou -1, minutes restantes de la minuterie, durée choisie} */
        int[] ambianceState();
        void phoneVeille(boolean on);
        boolean veilleOn();
        void phoneSource(int source);
        void phoneNextWall();
        void phonePicksChanged();
        void onPhoneConnected(boolean connected);
        /** Touche de la télécommande du téléphone ; renvoie la réponse JSON. */
        String phoneKey(String key);
        /** Le téléphone a changé de nom (page « Régler »). */
        void onPhoneName(String name);
        /** Home Assistant vient d'être relié : le bouton « Maison » apparaît. */
        void onHaLinked();
        /** Ferme l'appli ouverte depuis Lumen (retour à l'accueil puis arrêt). */
        String phoneCloseApp();
        /** Redémarre Lumen (écran « redémarrage », puis retour). */
        void phoneRestart();
        /** Un nouveau téléphone demande l'accès : la TV demande confirmation (réponse via cb). */
        void askPhoneApproval(String name, Approval cb);
        /** Un réglage a changé depuis le téléphone ; wall = le fond doit être rechargé. */
        void onSettingsChangedFromPhone(boolean wall);
        /** Profils : change de profil, en ajoute, renomme ou supprime ; renvoie la réponse JSON. */
        String phoneProfile(String action, int id, String name);
    }

    interface Approval { void answer(boolean allowed, boolean remember); }

    /**
     * Session liée à l'appareil qui a scanné le QR code (son adresse sur le Wi-Fi) : un cookie
     * intercepté sur le réseau ne sert à rien depuis un autre appareil. Quand le Wi-Fi donne une
     * nouvelle adresse au téléphone, une requête signée (clé du QR code) suffit à la faire suivre.
     */
    private final java.util.Map<String, InetAddress> sessionIp = java.util.Collections.synchronizedMap(new HashMap<String, InetAddress>());

    private boolean sameDevice(String sid, Socket sock) {
        InetAddress ip = sid == null ? null : sessionIp.get(sid);
        return ip != null && ip.equals(sock.getInetAddress());
    }

    /** Sessions acceptées sur la TV (les autres attendent la confirmation). */
    private final java.util.Set<String> approved = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /** Empreinte d'un identifiant de téléphone (on ne garde jamais l'identifiant). */
    static String fingerprint(String deviceId) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(("lumen-phone:" + deviceId).getBytes("UTF-8"));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 12; i++) b.append(String.format(java.util.Locale.ROOT, "%02x", d[i]));
            return b.toString();
        } catch (Exception e) { return ""; }
    }

    private void requestApproval(final String sid, String deviceId) {
        final String fp = deviceId != null && deviceId.matches("[A-Za-z0-9]{24,64}") ? fingerprint(deviceId) : "";
        if (!fp.isEmpty() && host.prefs().trustedPhones().contains(fp)) { approve(sid, true); return; }
        final String name = deviceName;
        main.post(new Runnable() {
            @Override public void run() {
                host.askPhoneApproval(name, new Approval() {
                    @Override public void answer(boolean allowed, boolean remember) {
                        if (!auth.has(sid)) return; // un autre QR code a été affiché entre-temps
                        if (allowed) {
                            if (remember && !fp.isEmpty()) host.prefs().trustPhone(fp);
                            approve(sid, remember);
                        } else disconnect();
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------------ téléphone relié

    /** Téléphone accepté sur la TV, ou null. Enregistré dans les réglages, chiffré. */
    private volatile PhonePairing pairing;
    private volatile String qrKey;

    private synchronized void approve(String sid, boolean remembered) {
        InetAddress ip = sessionIp.get(sid);
        if (ip == null || server == null || !auth.has(sid)) return;
        auth.remember(sid, remembered);
        Signer s = signer;
        pairing = new PhonePairing(sid, qrKey, server.getLocalPort(), ip.getHostAddress(), deviceName, remembered,
                System.currentTimeMillis(), (s == null ? 0 : s.highest()) + PhonePairing.RESERVE);
        savePairing();
        approved.add(sid);
        keepListening();
    }

    private void savePairing() {
        PhonePairing p = pairing;
        if (p == null) return;
        p.lastUsed = System.currentTimeMillis();
        host.prefs().setPhoneLink(p.encode());
    }

    /** Message signé accepté : enregistre de temps en temps où l'on en est (voir PhonePairing.RESERVE). */
    private void used() {
        PhonePairing p = pairing;
        Signer s = signer;
        if (p != null && s != null && p.reserve(s.highest())) savePairing();
    }

    /** Le téléphone relié a changé d'adresse sur le Wi-Fi (requête signée à l'appui). */
    private void followDevice(String sid, InetAddress ip) {
        sessionIp.put(sid, ip);
        PhonePairing p = pairing;
        if (p != null && p.sid.equals(sid)) { p.ip = ip.getHostAddress(); savePairing(); }
    }

    /** « Oublier les téléphones mémorisés » : celui qui est relié redevient un téléphone de passage. */
    void forgetPhones() {
        host.prefs().forgetPhones();
        PhonePairing p = pairing;
        if (p == null) return;
        auth.remember(p.sid, false);
        p.remembered = false;
        savePairing();
    }

    /** L'écran est allumé : le téléphone relié doit pouvoir joindre la TV. */
    private volatile boolean awake;

    /** Lumen démarre, revient ou la TV se rallume : le téléphone relié se reconnecte sans QR code. */
    synchronized void resume() {
        awake = true;
        if (pairing == null && !running()) {
            PhonePairing p = PhonePairing.decode(host.prefs().phoneLink());
            if (p == null) return;
            auth.restore(p.sid, p.lastUsed, p.remembered);
            try {
                signer = new Signer(p.key, p.floor);
                sealKey = Seal.key(p.key);
                sessionIp.put(p.sid, InetAddress.getByName(p.ip)); // adresse déjà en chiffres : aucune recherche de nom
            } catch (Exception e) { auth.revokeAll(); }
            if (!auth.has(p.sid)) { host.prefs().setPhoneLink(""); return; } // trop ancienne
            qrKey = p.key;
            deviceName = p.name;
            approved.add(p.sid);
            pairing = p;
        }
        if (pairing != null) keepListening();
    }

    /** Écran éteint : plus rien n'écoute, mais le téléphone relié n'est pas oublié. */
    void suspend() {
        awake = false;
        if (pairing == null) auth.revokeAll();
        stop();
    }

    /** Lumen se ferme ou se reconstruit : le prochain reprendra la liaison enregistrée. */
    void close() {
        savePairing();
        suspend();
    }

    private static final long KEEP_MS = 10_000L;

    private void keepListening() {
        main.removeCallbacks(keep);
        main.post(keep);
    }

    /**
     * Tant qu'un téléphone est relié : si le Wi-Fi a coupé l'écoute ou si la TV a changé d'adresse,
     * on écoute de nouveau, sur le même port (le seul que la page ouverte connaisse).
     */
    private final Runnable keep = new Runnable() {
        @Override public void run() {
            PhonePairing p = pairing;
            if (!awake || p == null) return;
            if (!auth.has(p.sid)) { disconnect(); return; } // trop longtemps sans servir
            synchronized (PhoneServer.this) {
                InetAddress ip = localAddress();
                if (ip != null && !(running() && ip.equals(server.getInetAddress()))) {
                    stop();
                    listen(ip, p.port, false);
                }
            }
            main.postDelayed(this, KEEP_MS);
        }
    };

    /** Sans nouvelle du téléphone depuis ce délai (page fermée, téléphone verrouillé), la pastille s'éteint. */
    private static final long SILENT_MS = 45_000L;

    private static final long IDLE_STOP_MS = 15 * 60_000L;
    private static final String COOKIE = "lumen_s";
    private static final int MAX_FAVORITES = 60;
    private static final int MAX_TEXT = 100;
    /** Actions : rafale de 20, puis 4 par seconde (images exclues). */
    private final RateLimit limiter = new RateLimit(4, 20, System.currentTimeMillis());
    /** Télécommande et frappe en direct : plus rapides (défilement continu), mais bornées aussi. */
    private final RateLimit keyLimiter = new RateLimit(12, 30, System.currentTimeMillis());

    private final Context ctx;
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final PhoneAuth auth = new PhoneAuth(new PhoneAuth.Clock() {
        @Override public long now() { return System.currentTimeMillis(); }
    });
    private final Map<String, byte[]> iconCache = Collections.synchronizedMap(new HashMap<String, byte[]>());
    private ThreadPoolExecutor pool;
    private ServerSocket server;
    private String hostHeader;
    private volatile long lastActivity;
    /** La TV montre-t-elle « téléphone connecté » ? (indépendant des sessions, pour toujours l'éteindre) */
    private volatile boolean shown;
    private volatile String deviceName = "un téléphone";

    /** Nom du téléphone connecté (« iPhone de Jem », « Pixel 8 »…). */
    String deviceName() { return deviceName; }

    PhoneServer(Context c, Host h) { ctx = c.getApplicationContext(); host = h; }

    synchronized boolean running() { return server != null && !server.isClosed(); }

    /** Un téléphone est-il relié (même si le Wi-Fi est coupé un instant) ? */
    boolean connected() { return auth.hasSessions(); }

    /** Lumen passe en arrière-plan : on garde la connexion seulement si un téléphone est relié. */
    void onBackground() { if (!connected()) stop(); }

    /** Oublie le téléphone relié (bouton sur la TV ou sur le téléphone, refus, trop longtemps sans servir). */
    synchronized void disconnect() {
        auth.revokeAll();
        approved.clear();
        sessionIp.clear();
        pairing = null;
        signer = null;
        sealKey = null;
        host.prefs().setPhoneLink("");
        setShown(false);
        closeWs();
        // encore quelques secondes : la page apprend qu'elle est déconnectée, au lieu de croire la TV injoignable
        main.removeCallbacks(farewell);
        main.postDelayed(farewell, 8_000);
    }

    private final Runnable farewell = new Runnable() {
        @Override public void run() { if (!auth.hasSessions() && !auth.awaitingScan()) stop(); }
    };

    /** Démarre avec un nouveau jeton et renvoie l'adresse du QR code, ou null sans réseau. */
    synchronized String start() {
        InetAddress ip = localAddress();
        if (ip == null) return null;
        stop();
        // nouveau QR code : l'ancien téléphone est oublié
        pairing = null;
        approved.clear();
        sessionIp.clear();
        host.prefs().setPhoneLink("");
        awake = true;
        if (!listen(ip, PORT, true)) return null;
        String token = auth.newToken();
        // clé de signature : seulement dans le QR code (après « # », jamais envoyée sur le réseau)
        try {
            String k = randomKey();
            signer = new Signer(k);
            sealKey = Seal.key(k);
            qrKey = k;
            touch();
            return "http://" + hostHeader + "/#" + token + "." + k;
        } catch (Exception e) {
            return null;
        }
    }

    private static final int PORT = 8765;

    /** Ouvre l'écoute sur cette adresse ; anyPort : un autre port convient si celui-ci est pris. */
    private boolean listen(InetAddress ip, int port, boolean anyPort) {
        ServerSocket bound = null;
        try {
            bound = new ServerSocket();
            bound.setReuseAddress(true);
            try { bound.bind(new InetSocketAddress(ip, port), 8); }
            catch (Exception e) {
                if (!anyPort) throw e;
                bound.bind(new InetSocketAddress(ip, 0), 8);
            }
            server = bound;
        } catch (Exception e) {
            try { if (bound != null) bound.close(); } catch (Exception ignored) { }
            return false;
        }
        hostHeader = ip.getHostAddress() + ":" + server.getLocalPort();
        wsSrc = " ws://" + hostHeader; // la page peut ouvrir sa connexion permanente vers la TV, et nulle part ailleurs
        // plusieurs requêtes traitées en même temps : une connexion ouverte d'avance par le navigateur (et
        // restée muette) ne bloque plus les touches de la télécommande qui suivent
        pool = new ThreadPoolExecutor(6, 6, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<Runnable>(16));
        pool.allowCoreThreadTimeOut(true);
        final ServerSocket s = server;
        final ThreadPoolExecutor p = pool;
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                while (!s.isClosed()) {
                    try {
                        final Socket c;
                        // Wi-Fi coupé : Android ferme l'écoute sans le dire ; « keep » la rouvrira
                        try { c = s.accept(); } catch (Exception cut) { s.close(); break; }
                        if (!allowedClient(c.getInetAddress())) { c.close(); continue; }
                        try { p.execute(new Runnable() { @Override public void run() { handle(c); } }); }
                        catch (RejectedExecutionException busy) { c.close(); }
                    } catch (Exception ignored) { }
                }
            }
        }, "lumen-phone");
        t.setDaemon(true);
        t.start();
        return true;
    }

    private void closeWs() {
        synchronized (wsOpen) { for (Socket s : wsOpen) try { s.close(); } catch (Exception ignored) { } wsOpen.clear(); }
    }

    synchronized void stop() {
        main.removeCallbacks(idleStop);
        main.removeCallbacks(silentCheck);
        setShown(false); // même si les sessions viennent d'être révoquées (bouton « Déconnecter »)
        try { if (server != null) server.close(); } catch (Exception ignored) { }
        closeWs();
        server = null;
        if (pool != null) pool.shutdownNow();
        pool = null;
        iconCache.clear();
    }

    /** Allume ou éteint la pastille sur la TV, une seule fois par changement. */
    private void setShown(final boolean on) {
        if (shown == on) return;
        shown = on;
        main.post(new Runnable() { @Override public void run() { host.onPhoneConnected(on); } });
        main.removeCallbacks(silentCheck);
        if (on) main.postDelayed(silentCheck, SILENT_MS);
    }

    private final Runnable silentCheck = new Runnable() {
        @Override public void run() {
            if (!shown) return;
            long quiet = System.currentTimeMillis() - lastActivity;
            if (quiet >= SILENT_MS - 1000 || !auth.hasSessions()) setShown(false);
            else main.postDelayed(this, SILENT_MS - quiet);
        }
    };

    private static String decode(String s) {
        if (s == null) return null;
        try { return java.net.URLDecoder.decode(s, "UTF-8"); } catch (Exception e) { return null; }
    }

    // ------------------------------------------------------------------ WebSocket (télécommande rapide)

    private final java.util.Set<Socket> wsOpen = new java.util.LinkedHashSet<>();
    private volatile Signer signer;
    /** Clé de chiffrement des secrets (tirée de la clé du QR code). */
    private volatile byte[] sealKey;

    private static String randomKey() {
        String a = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        java.security.SecureRandom r = new java.security.SecureRandom();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 32; i++) b.append(a.charAt(r.nextInt(a.length())));
        return b.toString();
    }

    /** Signature d'une requête (HMAC de la clé du QR code) : Signer.OK, STALE ou BAD. */
    private int signature(HttpRequest r, String bodyHash) {
        Signer s = signer;
        if (s == null) return Signer.BAD;
        long seq;
        try { seq = Long.parseLong(r.header("x-lumen-seq")); } catch (Exception e) { return Signer.BAD; }
        return s.check(seq, Signer.httpMessage(r.method, r.target, seq, bodyHash), r.header("x-lumen-sig"));
    }
    private static volatile String wsSrc = "";

    /**
     * Connexion permanente : même session (cookie) que le reste, page de la TV uniquement (Origin),
     * 2 connexions au plus (une nouvelle ferme la plus ancienne). Messages : « k up » (touche), « t0 texte » / « t1 texte » (texte en
     * direct / avec Entrée), « p » (signe de vie). Réponse seulement en cas de problème.
     */
    private void webSocket(HttpRequest r, InputStream in, OutputStream out, Socket sock) throws Exception {
        String sid = r.cookie(COOKIE);
        String key = r.header("sec-websocket-key");
        synchronized (wsOpen) {
            int refused = PhoneGate.webSocket(r, hostHeader, auth.check(sid), approved.contains(sid), sameDevice(sid, sock));
            if (refused != 0) { send(out, refused, "text/plain", new byte[0], null); return; }
            // la plus ancienne est souvent morte (téléphone verrouillé sans prévenir) : elle laisse sa place
            java.util.Iterator<Socket> it = wsOpen.iterator();
            while (wsOpen.size() >= 2) { Socket old = it.next(); it.remove(); try { old.close(); } catch (Exception ignored) { } }
            wsOpen.add(sock);
        }
        try {
            String h = "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: "
                    + WsFrames.accept(key) + "\r\n\r\n";
            out.write(h.getBytes("UTF-8"));
            out.flush();
            sock.setSoTimeout(60_000); // le téléphone donne signe de vie toutes les 20 s
            setShown(true);
            while (true) {
                Object[] f = WsFrames.read(in);
                int op = (Integer) f[0];
                byte[] data = (byte[]) f[1];
                if (op == WsFrames.CLOSE) { try { WsFrames.send(out, WsFrames.CLOSE, new byte[0]); } catch (Exception ignored) { } break; }
                if (op == WsFrames.PING) { WsFrames.send(out, WsFrames.PONG, data); continue; }
                if (op != WsFrames.TEXT) continue;
                if (!auth.check(sid)) break; // session terminée (déconnexion) : on coupe
                touch();
                setShown(true);
                String m = new String(data, "UTF-8");
                if (m.equals("p")) { WsFrames.sendText(out, "p"); continue; }
                // message signé « S <numéro> <signature> <contenu> », commande de la liste fermée
                Signer s = signer;
                long before = s == null ? 0 : s.highest();
                String c = PhoneGate.wsCommand(m, s, sealKey);
                if (c == null) {
                    // numéro dépassé : la page repart de celui de la TV et renvoie sa touche
                    if (PhoneGate.wsSeq(m) <= before) WsFrames.sendText(out, "{\"for\":\"seq\",\"seq\":" + before + "}");
                    continue;
                }
                m = c;
                used();
                if (!keyLimiter.allow(System.currentTimeMillis())) continue;
                String reply = null;
                if (m.startsWith("k ")) {
                    final String k = m.substring(2).trim();
                    reply = key(k);
                    if (reply != null && !reply.contains("\"ok\":false")) reply = null;
                    else if (reply != null) reply = reply.replaceFirst("\\{", "{\"for\":\"k\",");
                } else if (m.startsWith("t0 ") || m.startsWith("t1 ") || m.equals("t0") || m.equals("t1")) {
                    String body = m.length() > 3 ? m.substring(3) : "";
                    reply = text(body.getBytes("UTF-8"), true, m.charAt(1) == '1');
                    if (reply != null && !reply.contains("\"ok\":false")) reply = null;
                    else if (reply != null) reply = reply.replaceFirst("\\{", "{\"for\":\"t\",");
                }
                if (reply != null) WsFrames.sendText(out, reply);
            }
        } catch (Exception ignored) {
        } finally {
            synchronized (wsOpen) { wsOpen.remove(sock); }
        }
    }

    private void touch() {
        lastActivity = System.currentTimeMillis();
        main.removeCallbacks(idleStop);
        main.postDelayed(idleStop, IDLE_STOP_MS);
    }

    private final Runnable idleStop = new Runnable() {
        @Override public void run() {
            // un téléphone relié peut rester muet tout un film : seul un QR code sans suite s'éteint ici
            if (auth.hasSessions()) return;
            if (System.currentTimeMillis() - lastActivity >= IDLE_STOP_MS - 1000) stop();
            else main.postDelayed(this, IDLE_STOP_MS);
        }
    };

    // ------------------------------------------------------------------ réseau local

    /** Adresse IPv4 privée de la TV (Wi-Fi ou Ethernet de préférence). */
    static InetAddress localAddress() {
        try {
            InetAddress fallback = null;
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    String n = ni.getName();
                    if (n.startsWith("wlan") || n.startsWith("eth")) return a;
                    if (fallback == null) fallback = a;
                }
            }
            return fallback;
        } catch (Exception e) {
            return null;
        }
    }

    /** Seuls les appareils du réseau privé (10.x, 172.16-31.x, 192.168.x) sont acceptés. */
    private static boolean allowedClient(InetAddress a) {
        return a instanceof Inet4Address && a.isSiteLocalAddress();
    }

    // ------------------------------------------------------------------ requêtes

    private void handle(Socket sock) {
        try {
            sock.setTcpNoDelay(true);   // réponse envoyée aussitôt (sinon jusqu'à 200 ms d'attente réseau)
            sock.setSoTimeout(5_000);   // une connexion muette libère vite sa place
            InputStream in = new BufferedInputStream(sock.getInputStream());
            OutputStream out = sock.getOutputStream();
            HttpRequest r;
            try { r = HttpRequest.read(in); }
            catch (Exception bad) { send(out, 400, "text/plain", new byte[0], null); sock.close(); return; }
            sock.setSoTimeout(20_000);  // la requête est là : le corps a plus de temps

            // anti « DNS rebinding » : la page doit être demandée par l'adresse de la TV
            if (PhoneGate.host(r, hostHeader) != null) { send(out, 421, "text/plain", new byte[0], null); sock.close(); return; }
            touch();
            route(r, in, out, sock);
            out.flush();
        } catch (Exception ignored) {
        } finally {
            try { sock.close(); } catch (Exception ignored) { }
            // revérifié au moment d'arrêter : un nouveau QR code a pu être affiché entre-temps
            if (auth.locked()) main.post(new Runnable() { @Override public void run() { if (auth.locked() && !auth.hasSessions()) stop(); } });
        }
    }

    /** Cookie de session ; c'est la TV qui décide de sa fin (PhoneAuth), le navigateur le garde au plus long. */
    private static String cookie(String sid) {
        return COOKIE + "=" + sid + "; HttpOnly; SameSite=Strict; Path=/; Max-Age=" + PhoneAuth.REMEMBERED_IDLE_MS / 1000;
    }

    private void route(HttpRequest r, InputStream rawIn, OutputStream out, Socket sock) throws Exception {
        InputStream in = rawIn;
        long bodyLen = r.contentLength; // longueur du contenu à traiter (texte déchiffré compris)
        String p = r.path;
        boolean post = r.method.equals("POST");

        // ressources de la page (publiques, sans donnée)
        if (!post && (p.equals("/") || p.equals("/index.html"))) { send(out, 200, "text/html; charset=utf-8", asset("phone.html"), null); return; }
        if (!post && p.equals("/app.js")) { send(out, 200, "application/javascript; charset=utf-8", asset("phone.js"), null); return; }
        if (!post && p.equals("/app.css")) { send(out, 200, "text/css; charset=utf-8", asset("phone.css"), null); return; }
        if (!post && p.equals("/app.lang")) { // dictionnaire de la page (anglais) : fichier fixe, liste fermée de langues
            String l = r.query.get("l");
            byte[] d = "en".equals(l) ? asset("lang/phone-en.tsv") : new byte[0];
            send(out, 200, "text/tab-separated-values; charset=utf-8", d, null); return;
        }

        // toute requête d'API exige l'en-tête X-Lumen (une page d'un autre site ne peut pas l'ajouter sans autorisation)
        // connexion permanente de la télécommande (WebSocket) : chaque appui part aussitôt
        if (!post && p.equals("/ws")) { webSocket(r, in, out, sock); return; }

        // images (icônes, aperçus) : demandées par la page via <img>, qui ne peut pas ajouter d'en-tête ;
        // lecture seule, cookie de session (SameSite=Strict) et appareil vérifiés plus bas
        boolean image = PhoneGate.isImage(r);
        if (PhoneGate.apiHeader(r) != null) { send(out, 403, "text/plain", new byte[0], null); return; }

        if (post && p.equals("/api/session")) {
            String sid = auth.openSession(r.header("x-lumen-token"));
            if (sid == null) { send(out, 403, "application/json", "{\"ok\":false}".getBytes("UTF-8"), null); return; }
            deviceName = DeviceName.pick(decode(r.header("x-lumen-device")), r.header("user-agent"));
            approved.remove(sid);
            sessionIp.clear();
            sessionIp.put(sid, sock.getInetAddress());
            requestApproval(sid, r.header("x-lumen-id"));
            setShown(true);
            send(out, 200, "application/json", "{\"ok\":true}".getBytes("UTF-8"), cookie(sid));
            return;
        }

        final String sid = r.cookie(COOKIE);
        // session de cet appareil, acceptée sur la TV (sinon le téléphone attend), dans les droits
        // (« télécommande seulement » : tout le reste est refusé)
        boolean session = auth.check(sid);

        // signature (sauf les images, demandées par la page sans en-têtes) : contenu compris, sauf
        // pour l'envoi de fichiers (trop gros pour être relu ; protégés par la session et l'appareil)
        int signed = Signer.BAD;
        if (session && !image) {
            String bodyHash;
            if (post && !p.equals("/api/upload") && r.contentLength > 0) {
                byte[] body = HttpRequest.readBody(rawIn, r.contentLength, 256 * 1024);
                bodyHash = Signer.sha256Hex(body);
                in = new java.io.ByteArrayInputStream(body);
            } else bodyHash = p.equals("/api/upload") ? null : Signer.sha256Hex(new byte[0]);
            signed = signature(r, bodyHash);
            Signer s = signer;
            if (signed == Signer.STALE && s != null) { PhoneGate.Refusal st = PhoneGate.stale(s.highest()); json(out, st.code, st.body); return; }
            if (signed == Signer.OK) {
                used();
                if (!sameDevice(sid, sock)) followDevice(sid, sock.getInetAddress());
            }
        }
        PhoneGate.Refusal no = PhoneGate.access(r, session, sameDevice(sid, sock), approved.contains(sid), host.prefs().phoneRemoteOnly());
        if (no != null) { json(out, no.code, no.body); return; }
        setShown(true); // le téléphone revient (page rouverte, téléphone déverrouillé)

        no = PhoneGate.signature(r, signed == Signer.OK);
        if (no != null) { json(out, no.code, no.body); return; }
        // secrets (jeton Home Assistant, clés, code PIN, texte) : chiffrés par la page, refusés en clair
        if (PhoneGate.isSealed(r)) {
            byte[] plain = PhoneGate.unseal(HttpRequest.readBody(in, bodyLen, 256 * 1024), sealKey);
            if (plain == null) { json(out, PhoneGate.NOT_SEALED.code, PhoneGate.NOT_SEALED.body); return; }
            in = new java.io.ByteArrayInputStream(plain);
            bodyLen = plain.length;
        }
        // images : nombreuses mais inoffensives ; tout le reste passe par la limite de débit
        no = PhoneGate.rate(r, limiter, keyLimiter, System.currentTimeMillis());
        if (no != null) { json(out, no.code, no.body); return; }
        // action sensible avec un code PIN sur la TV : le code doit avoir été saisi sur ce téléphone
        final boolean pinNeeded = host.prefs().hasPin() && !auth.isElevated(sid);

        if (!post && p.equals("/api/state")) { send(out, 200, "application/json; charset=utf-8", state(sid).toString().getBytes("UTF-8"), cookie(sid)); return; } // cookie prolongé à chaque lecture
        if (!post && p.equals("/api/icon")) { byte[] b = icon(r.query.get("key")); send(out, b == null ? 404 : 200, "image/png", b == null ? new byte[0] : b, null); return; }
        if (!post && p.equals("/api/thumb")) { byte[] b = thumb(r.query.get("id")); send(out, b == null ? 404 : 200, "image/jpeg", b == null ? new byte[0] : b, null); return; }
        if (!post && p.equals("/api/pickthumb")) { byte[] b = pickThumb(r.query.get("scope"), r.query.get("key")); send(out, b == null ? 404 : 200, "image/jpeg", b == null ? new byte[0] : b, null); return; }
        if (!post && p.equals("/api/wallthumb")) { byte[] b = wallThumb(r.query.get("id")); send(out, b == null ? 404 : 200, "image/jpeg", b == null ? new byte[0] : b, null); return; }
        if (!post && p.equals("/api/settings")) { json(out, 200, settings().toString()); return; }
        if (!post && p.equals("/api/walls")) { json(out, 200, walls().toString()); return; }
        if (!post && p.equals("/api/picks")) { json(out, 200, picks(r.query.get("scope")).toString()); return; }
        if (!post && p.equals("/api/log")) { send(out, 200, "text/plain; charset=utf-8", CrashLog.read(ctx).getBytes("UTF-8"), null); return; }
        if (!post && p.equals("/api/ha/entities")) { json(out, 200, haEntities()); return; }
        // Coup de cœur à deux : l'état (titre, votes) et son affiche
        if (!post && p.equals("/api/duo")) {
            json(out, 200, onMain(new Callable<String>() { @Override public String call() { return PhoneDuo.state(); } }));
            return;
        }
        if (!post && p.equals("/api/duo/poster")) { byte[] b = PhoneDuo.poster(); send(out, b == null ? 404 : 200, "image/jpeg", b == null ? new byte[0] : b, null); return; }
        if (!post && p.equals("/api/backup")) { json(out, 200, host.prefs().exportBackup().toString(1)); return; }
        if (!post) { send(out, 404, "text/plain", new byte[0], null); return; }

        // ---- écritures
        switch (p) {
            case "/api/pin": json(out, 200, pin(HttpRequest.readBody(in, bodyLen, 16), sid)); return;
            case "/api/ping": json(out, 200, "{\"ok\":true}"); return;
            case "/api/duo/start": {
                final MainActivity m = MainActivity.live;
                if (m == null || !host.onTvHome()) { json(out, 200, "{\"ok\":false,\"busy\":true}"); return; }
                json(out, 200, onMain(new Callable<String>() { @Override public String call() { return PhoneDuo.start(m); } }));
                return;
            }
            case "/api/duo/vote": {
                final boolean yes = "1".equals(r.query.get("yes"));
                json(out, 200, onMain(new Callable<String>() { @Override public String call() { return PhoneDuo.phoneVote(yes); } }));
                return;
            }
            case "/api/duo/stop": onMain(new Callable<Void>() { @Override public Void call() { PhoneDuo.stop(); return null; } }); ok(out, true); return;
            case "/api/restart": json(out, 200, "{\"ok\":true}"); main.postDelayed(new Runnable() { @Override public void run() { host.phoneRestart(); } }, 300); return;
            case "/api/closeapp": json(out, 200, onMain(new Callable<String>() { @Override public String call() { return host.phoneCloseApp(); } })); return;
            case "/api/storage/clear": {
                host.online().clearCosy();
                ok(out, true);
                return;
            }
            case "/api/ha/home": {
                final String id = r.query.get("id"), name = DeviceName.clean(r.query.get("name"));
                if (!HomeAssistant.validEntityId(id) || !(id.startsWith("scene.") || id.startsWith("script."))) { ok(out, false); return; }
                host.prefs().setHaHome(id, name == null ? id : name, "1".equals(r.query.get("on")));
                main.post(new Runnable() { @Override public void run() { host.onHaLinked(); host.onFavoritesChanged(); } });
                ok(out, true);
                return;
            }
            case "/api/ha/cinema": {
                JSONObject c;
                try { c = new JSONObject(new String(HttpRequest.readBody(in, bodyLen, 16 * 1024), "UTF-8")); }
                catch (Exception e) { ok(out, false); return; }
                String film = c.optString("film"), pause = c.optString("pause");
                if (!film.isEmpty() && !HomeAssistant.validEntityId(film)) { ok(out, false); return; }
                if (!pause.isEmpty() && !HomeAssistant.validEntityId(pause)) { ok(out, false); return; }
                java.util.Set<String> apps = new java.util.HashSet<>();
                JSONArray ja = c.optJSONArray("apps");
                if (ja != null) for (int i = 0; i < ja.length() && i < 100; i++) { String pkg = ja.optString(i); if (pkg.matches("[A-Za-z0-9._]{1,150}")) apps.add(pkg); }
                host.prefs().setHaCinema(film, pause, c.optBoolean("onOpen"), apps);
                ok(out, true);
                return;
            }
            case "/api/ha/pin": {
                final String id = r.query.get("id");
                if (!HomeAssistant.validEntityId(id)) { ok(out, false); return; }
                host.prefs().setHaPinned(id, "1".equals(r.query.get("on")));
                ok(out, true);
                return;
            }
            case "/api/name": {
                final String n = DeviceName.clean(new String(HttpRequest.readBody(in, bodyLen, 4 * DeviceName.MAX), "UTF-8"));
                if (n == null) { ok(out, false); return; }
                deviceName = n;
                PhonePairing named = pairing;
                if (named != null) { named.name = n; savePairing(); }
                main.post(new Runnable() { @Override public void run() { host.onPhoneName(n); } });
                ok(out, true);
                return;
            }
            case "/api/key": {
                final String k = r.query.get("k");
                if (k == null || !PhoneGate.KEYS.contains(k)) { json(out, 400, "{\"ok\":false}"); return; }
                json(out, 200, key(k));
                return;
            }
            // touches de télévision : la TV affiche un code, recopié une fois sur le téléphone
            case "/api/tvlink/start": json(out, 200, tvAnswer(tvKeys().startPairing())); return;
            case "/api/tvlink/code": json(out, 200, tvAnswer(tvKeys().finishPairing(new String(HttpRequest.readBody(in, bodyLen, 32), "UTF-8").trim()))); return;
            case "/api/bye":
                json(out, 200, "{\"ok\":true}");
                main.post(new Runnable() { @Override public void run() { disconnect(); } });
                return;
            case "/api/favorites": { boolean ok = setFavorites(HttpRequest.readBody(in, bodyLen, 64 * 1024)); ok(out, ok); return; }
            case "/api/upload": {
                sock.setSoTimeout(60_000);
                ok(out, upload(in, bodyLen, r.header("x-lumen-name"), r.header("x-lumen-target")));
                return;
            }
            case "/api/delete": ok(out, deleteMine(r.query.get("id"))); return;
            case "/api/log/clear": CrashLog.clear(ctx); ok(out, true); return;
            case "/api/pick": ok(out, setPick(r.query.get("scope"), r.query.get("key"), "1".equals(r.query.get("on")))); return;
            case "/api/launch": json(out, 200, launch(r.query.get("key"), pinNeeded)); return;
            case "/api/text": json(out, 200, text(HttpRequest.readBody(in, bodyLen, 4 * MAX_TEXT),
                    "1".equals(r.query.get("live")), "1".equals(r.query.get("enter")))); return;
            case "/api/ambiance": json(out, 200, ambiance(intParam(r, "kind", -2))); return;
            case "/api/timer": json(out, 200, timer(intParam(r, "min", -1))); return;
            case "/api/veille": json(out, 200, veille("1".equals(r.query.get("on")))); return;
            case "/api/source": json(out, 200, source(intParam(r, "n", -1))); return;
            case "/api/setting": ok(out, setSetting(r.query.get("k"), intParam(r, "v", Integer.MIN_VALUE))); return;
            case "/api/wall": {
                final String id = r.query.get("id");
                final boolean hide = "1".equals(r.query.get("hidden"));
                if (id == null || id.length() > 300 || !wallIds().contains(id)) { ok(out, false); return; }
                onMain(new Callable<Void>() {
                    @Override public Void call() {
                        if (hide) host.prefs().hideWall(id); else host.prefs().unhideWall(id);
                        host.onSettingsChangedFromPhone(true);
                        return null;
                    }
                });
                ok(out, true);
                return;
            }
            case "/api/profile": {
                final int id = intParam(r, "id", -1);
                json(out, 200, onMain(new Callable<String>() { @Override public String call() { return host.phoneProfile("use", id, null); } }));
                return;
            }
            case "/api/next": json(out, 200, onTv(new Runnable() { @Override public void run() { host.phoneNextWall(); } })); return;
            default: break;
        }
        // ---- actions sensibles : code PIN exigé s'il existe
        no = PhoneGate.pin(r, pinNeeded);
        if (no != null) { HttpRequest.readBody(in, bodyLen, 256 * 1024); json(out, no.code, no.body); return; }
        if (p.equals("/api/ha")) { json(out, 200, setHa(HttpRequest.readBody(in, bodyLen, 2048))); return; }
        if (p.startsWith("/api/profile/")) {
            final String action = p.substring("/api/profile/".length());
            final String name = new String(HttpRequest.readBody(in, bodyLen, 4 * Profiles.MAX_NAME), "UTF-8");
            final int id = intParam(r, "id", -1);
            json(out, 200, onMain(new Callable<String>() { @Override public String call() { return host.phoneProfile(action, id, name); } }));
            return;
        }
        if (p.equals("/api/tmdb")) {
            final String k = new String(HttpRequest.readBody(in, bodyLen, 1024), "UTF-8").trim();
            if (!k.isEmpty() && !TmdbPolicy.validKey(k)) { json(out, 200, "{\"ok\":false,\"error\":\"Clé non reconnue : la clé API (32 caractères) ou le jeton de lecture\"}"); return; }
            host.prefs().setTmdbKey(k);
            ok(out, true);
            return;
        }
        if (p.equals("/api/pexels") || p.equals("/api/restore") || p.equals("/api/lock")) {
            if (p.equals("/api/pexels")) { ok(out, setPexels(HttpRequest.readBody(in, bodyLen, 256))); return; }
            if (p.equals("/api/lock")) { ok(out, setLock(r.query.get("key"), "1".equals(r.query.get("on")))); return; }
            int n = restore(HttpRequest.readBody(in, bodyLen, 256 * 1024));
            json(out, n >= 0 ? 200 : 400, "{\"ok\":" + (n >= 0) + ",\"count\":" + Math.max(0, n) + "}");
            return;
        }
        send(out, 404, "text/plain", new byte[0], null);
    }

    // ------------------------------------------------------------------ actions

    private JSONObject state(final String sid) throws Exception {
        final JSONObject o = new JSONObject();
        onMain(new Callable<Void>() {
            @Override public Void call() throws Exception {
                Prefs pr = host.prefs();
                Set<String> hidden = pr.hiddenApps();
                JSONArray apps = new JSONArray();
                for (AppRepo.App a : host.repo().all()) {
                    JSONObject j = new JSONObject();
                    j.put("key", a.key);
                    j.put("label", a.label);
                    if (!a.isInput()) j.put("pkg", a.pkg);
                    if (a.isInput()) j.put("input", true);
                    if (!pr.appAllowed(a.key)) j.put("hidden", true);
                    if (pr.isLocked(a.key)) j.put("locked", true);
                    apps.put(j);
                }
                o.put("apps", apps);
                o.put("favorites", new JSONArray(pr.favorites()));
                JSONObject tv = new JSONObject();
                int[] amb = host.ambianceState();
                tv.put("home", host.onTvHome());
                if (!host.onTvHome() && !pr.recents().isEmpty()) { // la dernière appli ouverte depuis Lumen
                    AppRepo.App last = host.repo().get(pr.recents().get(0)[0]);
                    if (last != null && pr.appAllowed(last.key)) tv.put("app", last.label);
                }
                tv.put("veille", host.veilleOn());
                tv.put("ambiance", amb[0]);
                tv.put("timer", amb[1]);
                tv.put("timerSet", amb[2]);
                tv.put("source", pr.source());
                tv.put("sources", new JSONArray(java.util.Arrays.asList(Prefs.SRC_NAMES)));
                JSONArray timers = new JSONArray();
                for (int m : AmbiancePanel.timerChoices()) timers.put(m);
                tv.put("timers", timers);
                tv.put("pin", pr.hasPin());
                tv.put("unlocked", pr.hasPin() && auth.isElevated(sid));
                tv.put("device", deviceName);
                JSONArray profiles = new JSONArray();
                for (Profiles.Profile p : pr.profiles()) profiles.put(new JSONObject().put("id", p.id).put("name", p.name));
                tv.put("profiles", profiles);
                tv.put("profile", pr.activeProfile());
                tv.put("remote", RemoteService.connected());
                tv.put("dpadOutside", RemoteService.connected() && RemoteService.dpadSupported());
                tv.put("tvKeys", !hasGoogleRemote() ? 0 : pr.tvRemote().startsWith("1|") ? 2 : 1);
                o.put("tv", tv);
                o.put("lang", L.lang());
                return null;
            }
        });
        JSONArray mine = new JSONArray();
        for (WallItem w : host.online().items(Online.MINE)) {
            JSONObject j = new JSONObject();
            j.put("id", w.id);
            j.put("title", w.title);
            j.put("video", w.kind == WallItem.VIDEO_FILE);
            mine.put(j);
        }
        for (WallItem w : host.online().cosyMine()) {
            JSONObject j = new JSONObject();
            j.put("id", w.id);
            j.put("title", w.title);
            j.put("video", true);
            j.put("cosy", true);
            mine.put(j);
        }
        o.put("mine", mine);
        JSONArray amb = new JSONArray();
        for (String n : Online.COSY_NAMES) amb.put(n);
        o.put("ambiances", amb);
        o.put("pexels", !host.prefs().pexelsKey().isEmpty());
        o.put("tmdb", !host.prefs().tmdbKey().isEmpty());
        o.put("ha", host.prefs().haConfigured() ? host.prefs().haUrl() : "");
        o.put("cinema", new JSONObject().put("film", host.prefs().haFilmScene()).put("pause", host.prefs().haPauseScene())
                .put("onOpen", host.prefs().haCinemaOnOpen()).put("apps", new JSONArray(host.prefs().haCinemaApps())));
        long[] st = host.online().storage();
        o.put("storage", new JSONObject().put("cosy", Online.human(st[0])).put("mine", Online.human(st[1]))
                .put("free", Online.human(ctx.getFilesDir().getUsableSpace())));
        return o;
    }

    /** Remplace les favoris : uniquement des applis réellement installées, sans doublon. */
    private boolean setFavorites(byte[] body) throws Exception {
        final JSONArray arr;
        try { arr = new JSONArray(new String(body, "UTF-8")); } catch (Exception e) { return false; }
        if (arr.length() > MAX_FAVORITES) return false;
        return onMain(new Callable<Boolean>() {
            @Override public Boolean call() throws Exception {
                List<String> keys = new ArrayList<>();
                Set<String> seen = new HashSet<>();
                for (int i = 0; i < arr.length(); i++) {
                    String k = arr.optString(i, null);
                    if (k == null || host.repo().get(k) == null || !seen.add(k)) continue;
                    keys.add(k);
                }
                host.prefs().setFavorites(keys);
                host.onFavoritesChanged();
                return true;
            }
        });
    }

    /** Restaure une sauvegarde de réglages (liste blanche de Backup). -1 si le fichier est refusé. */
    private int restore(byte[] body) throws Exception {
        final JSONObject o;
        try { o = new JSONObject(new String(body, "UTF-8")); } catch (Exception e) { return -1; }
        return onMain(new Callable<Integer>() {
            @Override public Integer call() {
                try {
                    int n = host.prefs().importBackup(o);
                    host.onSettingsRestored(n);
                    return n;
                } catch (Exception e) { return -1; }
            }
        });
    }

    /** Reçoit un fichier (corps brut), le fait vérifier par MediaGuard, puis l'ajoute. */
    /** target : « fond » (Mes photos et vidéos) ou « cosy:<n° d'ambiance> » (vidéos uniquement). */
    private boolean upload(InputStream in, long len, String name, String target) {
        if (len < 1024 || len > MediaGuard.MAX_VIDEO_BYTES) return false;
        int kind = -1;
        if (target != null && !target.equals("fond")) {
            if (!target.matches("cosy:[0-9]")) return false;
            kind = target.charAt(5) - '0';
            if (kind >= Online.COSY_NAMES.length) return false;
        }
        File dir = kind >= 0 ? host.online().cosyDir() : host.online().mineDir();
        if (dir.getUsableSpace() < len + (500L << 20)) return false; // garde 500 Mo libres
        String id = Long.toString(System.currentTimeMillis(), 36) + Integer.toString(new SecureRandom().nextInt(1 << 24), 36);
        File raw = new File(dir, id + ".upload");
        try (OutputStream o = new FileOutputStream(raw)) {
            byte[] buf = new byte[256 * 1024];
            long left = len;
            while (left > 0) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                if (n < 0) break;
                o.write(buf, 0, n);
                left -= n;
                lastActivity = System.currentTimeMillis();
            }
            if (left > 0) { raw.delete(); return false; }
        } catch (Exception e) {
            raw.delete();
            return false;
        }
        File ok = MediaGuard.accept(raw, dir, id, true, kind < 0); // une ambiance n'accepte que des vidéos
        if (ok == null) return false;
        if (kind >= 0) host.online().addCosyMine(kind, id, ok.getName(), cleanTitle(name));
        else host.online().addMine(id, ok.getName(), cleanTitle(name));
        main.post(new Runnable() { @Override public void run() { host.onMineChanged(1); } });
        return true;
    }

    /** Titre affiché : nom d'origine sans extension, caractères sûrs uniquement, 60 au plus. */
    private static String cleanTitle(String name) {
        if (name == null) return "Ma photo";
        String t;
        try { t = java.net.URLDecoder.decode(name, "UTF-8"); } catch (Exception e) { t = name; }
        t = t.replaceAll("\\.[A-Za-z0-9]{1,5}$", "").replaceAll("[^\\p{L}\\p{N} _\\-().,']", " ").replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) return "Ma photo";
        return t.length() > 60 ? t.substring(0, 60) : t;
    }

    private boolean deleteMine(String id) throws Exception {
        if (id == null || !id.matches("(perso|cosy):[A-Za-z0-9_-]{1,40}")) return false;
        if (id.startsWith("cosy:")) {
            boolean mine = false; // seules les vidéos envoyées du téléphone peuvent être supprimées d'ici
            for (WallItem w : host.online().cosyMine()) if (w.id.equals(id)) mine = true;
            if (!mine) return false;
            host.online().forget(id);
        } else host.online().removeMine(id);
        main.post(new Runnable() { @Override public void run() { host.onMineChanged(0); } });
        return true;
    }

    /**
     * Home Assistant : {"url":…,"token":…} vérifiés puis testés avant d'être gardés ; corps vide = délier.
     * Le jeton reste sur la TV et n'est jamais renvoyé.
     */
    private String setHa(byte[] body) throws Exception {
        String raw = new String(body, "UTF-8").trim();
        if (raw.isEmpty()) { HomeAssistant.trust(host.prefs().haUrl(), ""); host.prefs().setHa("", "", ""); return "{\"ok\":true}"; }
        JSONObject o;
        try { o = new JSONObject(raw); } catch (Exception e) { return "{\"ok\":false}"; }
        String url = HomeAssistant.normalizeUrl(o.optString("url"));
        String token = o.optString("token").trim();
        if (token.isEmpty()) token = host.prefs().haToken(); // changer seulement l'adresse
        if (url == null) return err("Adresse refusée : en http, seulement une adresse du réseau local (ex. 192.168.1.20:8123)");
        if (!HomeAssistant.validToken(token)) return err("Jeton invalide : crée un « jeton d'accès longue durée » dans ton profil Home Assistant");
        String cert = "";
        HomeAssistant.trust(url, ""); // nouvelle liaison : on repart de la validation habituelle
        try { HomeAssistant.ping(url, token); }
        catch (Exception e) {
            CrashLog.note(ctx, "Home Assistant : " + e);
            // HTTPS sur le réseau local avec un certificat auto-signé : on retient ce certificat, et lui seul
            String pin = e instanceof javax.net.ssl.SSLException ? HomeAssistant.localCertPin(url) : null;
            if (pin == null) return err(HomeAssistant.human(e));
            HomeAssistant.trust(url, pin);
            try { HomeAssistant.ping(url, token); }
            catch (Exception e2) { HomeAssistant.trust(url, ""); CrashLog.note(ctx, "Home Assistant : " + e2); return err(HomeAssistant.human(e2)); }
            cert = pin;
        }
        host.prefs().setHa(url, token, cert);
        main.post(new Runnable() { @Override public void run() { host.onHaLinked(); } });
        return "{\"ok\":true}";
    }

    private static String err(String m) throws Exception { return new JSONObject().put("ok", false).put("error", m).toString(); }

    /** Appareils pilotables, avec ceux choisis pour la TV (sans aucun jeton). */
    private String haEntities() throws Exception {
        Prefs pr = host.prefs();
        if (!pr.haConfigured()) return "{\"ok\":false,\"configured\":false}";
        try {
            java.util.Set<String> pinned = pr.haPinned();
            java.util.Set<String> home = new java.util.HashSet<>();
            for (String[] h : pr.haHome()) home.add(h[0]);
            JSONArray a = new JSONArray();
            for (HomeAssistant.Entity e : HaStates.load(pr.haUrl(), pr.haToken())) {
                JSONObject j = new JSONObject();
                j.put("id", e.id); j.put("name", e.name); j.put("group", HomeAssistant.domainName(e.domain));
                j.put("state", HomeAssistant.label(e)); j.put("pinned", pinned.contains(e.id));
                j.put("home", home.contains(e.id));
                a.put(j);
            }
            return new JSONObject().put("ok", true).put("entities", a).toString();
        } catch (Exception e) {
            return err(HomeAssistant.human(e));
        }
    }

    /** Clé Pexels envoyée du téléphone (vide = retirer). Format contrôlé ; jamais renvoyée. */
    private boolean setPexels(byte[] body) throws Exception {
        final String k = new String(body, "UTF-8").trim();
        if (!k.isEmpty() && !Pexels.validKey(k)) return false;
        return onMain(new Callable<Boolean>() {
            @Override public Boolean call() {
                host.prefs().setPexelsKey(k);
                return true;
            }
        });
    }

    private byte[] icon(final String key) throws Exception {
        if (key == null || key.length() > 300) return null;
        byte[] cached = iconCache.get(key);
        if (cached != null) return cached;
        final AtomicReference<Drawable> d = new AtomicReference<>();
        onMain(new Callable<Void>() {
            @Override public Void call() {
                AppRepo.App a = host.repo().get(key);
                if (a != null) d.set(a.icon(ctx.getPackageManager()));
                return null;
            }
        });
        if (d.get() == null) return null;
        Bitmap b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        Drawable dr = d.get().getConstantState() != null ? d.get().getConstantState().newDrawable().mutate() : d.get();
        dr.setBounds(0, 0, 96, 96);
        dr.draw(new Canvas(b));
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, o);
        b.recycle();
        byte[] r = o.toByteArray();
        if (iconCache.size() < 300) iconCache.put(key, r);
        return r;
    }

    private byte[] thumb(String id) {
        if (id == null) return null;
        List<WallItem> all = new ArrayList<>(host.online().items(Online.MINE));
        all.addAll(host.online().cosyMine());
        for (WallItem w : all) {
            if (!w.id.equals(id)) continue;
            Bitmap b = null;
            try {
                if (w.kind == WallItem.VIDEO_FILE) {
                    android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
                    try {
                        r.setDataSource(w.path);
                        b = r.getFrameAtTime(1_000_000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    } finally { r.release(); }
                } else {
                    android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                    o.inSampleSize = 8; // les images gardées font 3840 px au plus
                    b = android.graphics.BitmapFactory.decodeFile(w.path, o);
                }
                if (b == null) return null;
                if (b.getWidth() > 480) {
                    Bitmap sc = Bitmap.createScaledBitmap(b, 480, Math.max(1, b.getHeight() * 480 / b.getWidth()), true);
                    if (sc != b) b.recycle();
                    b = sc;
                }
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.JPEG, 80, o);
                return o.toByteArray();
            } catch (Throwable t) {
                return null;
            } finally {
                if (b != null) b.recycle();
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ télécommande

    /** Code PIN saisi sur le téléphone : mêmes règles que sur la TV (empreinte, attente croissante). */
    private String pin(byte[] body, final String sid) throws Exception {
        final String pin = new String(body, "UTF-8").trim();
        return onMain(new Callable<String>() {
            @Override public String call() {
                Prefs pr = host.prefs();
                if (!pr.hasPin()) return "{\"ok\":true}";
                long lock = Pin.lockMillis(pr.pinFails());
                long wait = lock <= 0 ? 0 : pr.pinLastFail() + lock - System.currentTimeMillis();
                if (wait > 0) return "{\"ok\":false,\"wait\":" + ((wait + 999) / 1000) + "}";
                if (Pin.check(pin, pr.pinStored())) { pr.pinOk(); auth.elevate(sid); return "{\"ok\":true}"; }
                pr.pinFailed();
                long next = Pin.lockMillis(pr.pinFails());
                return "{\"ok\":false" + (next > 0 ? ",\"wait\":" + (next / 1000) : "") + "}";
            }
        });
    }

    /** Lance une appli (ou une source HDMI) installée et visible ; une appli verrouillée exige le code. */
    private String launch(final String key, final boolean pinNeeded) throws Exception {
        if (key == null || key.length() > 300) return "{\"ok\":false}";
        return onMain(new Callable<String>() {
            @Override public String call() {
                AppRepo.App a = host.repo().get(key);
                if (a == null || !host.prefs().appAllowed(key)) return "{\"ok\":false}";
                if (host.prefs().isLocked(key) && pinNeeded) return "{\"ok\":false,\"pin\":true}";
                // autre appli à l'écran : possible seulement avec « Lumen télécommande » (Android le permet alors)
                if (!host.onTvHome() && !RemoteService.connected()) return "{\"ok\":false,\"busy\":true}";
                host.phoneLaunch(a);
                return "{\"ok\":true}";
            }
        });
    }

    /** Texte tapé sur le téléphone : uniquement vers les champs de Lumen (recherche d'appli, ville). */
    /**
     * Texte du téléphone. Lumen à l'écran : recherche d'appli ou champ ouvert. Autre appli : écrit
     * dans son champ de saisie (recherche…) par le service « Lumen télécommande ».
     * live = frappe en direct (le champ suit le téléphone, vide compris) ; enter = valider.
     */
    private String text(byte[] body, final boolean live, final boolean enter) throws Exception {
        final String t = new String(body, "UTF-8").trim();
        if ((t.isEmpty() && !live) || t.length() > MAX_TEXT || (!t.isEmpty() && !Backup.textOk(t, MAX_TEXT))) return "{\"ok\":false}";
        return onMain(new Callable<String>() {
            @Override public String call() {
                if (host.onTvHome()) {
                    if (!t.isEmpty() || live) host.phoneText(t);
                    return "{\"ok\":true}";
                }
                int r = RemoteService.typeText(t, enter);
                if (r > 0) return "{\"ok\":true}";
                return r == 0 ? "{\"ok\":false,\"nofield\":true}" : "{\"ok\":false,\"service\":false}";
            }
        });
    }

    private String ambiance(final int kind) throws Exception {
        if (kind < -1 || kind >= Online.COSY_NAMES.length) return "{\"ok\":false}";
        return onTv(new Runnable() { @Override public void run() { host.phoneAmbiance(kind); } });
    }

    private String timer(final int minutes) throws Exception {
        return onMain(new Callable<String>() {
            @Override public String call() {
                if (!host.onTvHome()) return "{\"ok\":false,\"busy\":true}";
                return "{\"ok\":" + host.phoneTimer(minutes) + "}";
            }
        });
    }

    private String veille(final boolean on) throws Exception {
        return onTv(new Runnable() { @Override public void run() { host.phoneVeille(on); } });
    }

    // ------------------------------------------------------------------ réglages depuis le téléphone

    /** Réglages modifiables depuis le téléphone (liste fermée) avec leurs choix possibles. */
    private JSONObject settings() throws Exception {
        Prefs pr = host.prefs();
        JSONObject o = new JSONObject();
        o.put("source", pr.source()).put("sources", new JSONArray(java.util.Arrays.asList(Prefs.SRC_NAMES)));
        o.put("interval", pr.intervalSeconds()).put("intervals", ints(Prefs.INTERVALS));
        o.put("follow", pr.followTime());
        o.put("veille", pr.veilleSource()).put("veilles", ints(Prefs.VEILLE_CHOICES));
        JSONArray vn = new JSONArray();
        for (int v : Prefs.VEILLE_CHOICES) vn.put(Prefs.veilleName(v));
        o.put("veilleNames", vn);
        o.put("ambient", pr.ambientMinutes()).put("ambients", ints(Prefs.AMBIENT_MIN));
        o.put("night", pr.nightHour()).put("nights", ints(Prefs.NIGHT_HOURS));
        o.put("greeting", pr.greeting()).put("clock", pr.showClock()).put("sounds", pr.sounds())
                .put("living", pr.livingScenes()).put("weatherFx", pr.weatherFx()).put("haButton", pr.haButton())
                .put("soundButton", pr.soundButton());
        o.put("soundTheme", pr.soundTheme()).put("soundThemes", new JSONArray(java.util.Arrays.asList(L.all(SoundDesign.THEME_NAMES))));
        o.put("soundVolume", pr.soundVolume()).put("soundVolumes", new JSONArray(java.util.Arrays.asList(L.all(SoundDesign.VOLUME_NAMES))));
        return o;
    }

    private static JSONArray ints(int[] a) { JSONArray j = new JSONArray(); for (int x : a) j.put(x); return j; }

    private static boolean in(int v, int[] a) { for (int x : a) if (x == v) return true; return false; }

    private boolean setSetting(final String k, final int v) throws Exception {
        if (k == null || v == Integer.MIN_VALUE) return false;
        final Prefs pr = host.prefs();
        final boolean b = v == 1;
        boolean okv;
        switch (k) {
            case "source": okv = v >= 0 && v < Prefs.SRC_NAMES.length; break;
            case "interval": okv = in(v, Prefs.INTERVALS); break;
            case "veille": okv = in(v, Prefs.VEILLE_CHOICES); break;
            case "ambient": okv = in(v, Prefs.AMBIENT_MIN); break;
            case "night": okv = in(v, Prefs.NIGHT_HOURS); break;
            case "soundTheme": okv = v >= 0 && v < SoundDesign.THEME_NAMES.length; break;
            case "soundVolume": okv = v >= 0 && v < SoundDesign.VOLUME_NAMES.length; break;
            case "follow": case "greeting": case "clock": case "sounds": case "living": case "weatherFx": case "haButton": case "soundButton": okv = v == 0 || v == 1; break;
            default: return false;
        }
        if (!okv) return false;
        return onMain(new Callable<Boolean>() {
            @Override public Boolean call() {
                boolean wall = false;
                switch (k) {
                    case "source": host.phoneSource(v); return true;
                    case "interval": pr.setIntervalSeconds(v); wall = true; break;
                    case "follow": pr.setFollowTime(b); wall = true; break;
                    case "veille": pr.setVeilleSource(v); break;
                    case "ambient": pr.setAmbientMinutes(v); break;
                    case "night": pr.setNightHour(v); break;
                    case "greeting": pr.setGreeting(b); break;
                    case "clock": pr.setShowClock(b); break;
                    case "sounds": pr.setSounds(b); break;
                    case "soundTheme": pr.setSoundTheme(v); break;
                    case "soundVolume": pr.setSoundVolume(v); break;
                    case "living": pr.setLivingScenes(b); wall = true; break;
                    case "weatherFx": pr.setWeatherFx(b); break;
                    case "haButton": pr.setHaButton(b); break;
                    case "soundButton": pr.setSoundButton(b); break;
                }
                host.onSettingsChangedFromPhone(wall);
                if (k.equals("soundTheme") || k.equals("soundVolume")) Sounds.get(ctx).preview(); // entendu sur la TV
                return true;
            }
        });
    }

    /** Fonds de la source actuelle (masqués compris), dans l'ordre de la galerie. */
    private List<WallItem> currentWalls() throws Exception {
        return onMain(new Callable<List<WallItem>>() {
            @Override public List<WallItem> call() { return Library.buildAll(ctx, host.prefs(), host.online()); }
        });
    }

    private java.util.Set<String> wallIds() throws Exception {
        java.util.Set<String> s = new java.util.HashSet<>();
        for (WallItem w : currentWalls()) s.add(w.id);
        return s;
    }

    private JSONObject walls() throws Exception {
        Set<String> hidden = host.prefs().hiddenWalls();
        JSONArray a = new JSONArray();
        for (WallItem w : currentWalls()) {
            JSONObject j = new JSONObject();
            j.put("id", w.id).put("title", w.title).put("video", w.kind == WallItem.VIDEO_FILE).put("hidden", hidden.contains(w.id));
            a.put(j);
        }
        return new JSONObject().put("source", Prefs.SRC_NAMES[host.prefs().source()]).put("walls", a);
    }

    /** Aperçu d'un fond (image embarquée, téléchargée ou vidéo), petite taille. */
    private byte[] wallThumb(String id) {
        if (id == null) return null;
        byte[] cached = iconCache.get("w:" + id);
        if (cached != null) return cached;
        try {
            for (WallItem w : currentWalls()) {
                if (!w.id.equals(id)) continue;
                Bitmap b = null;
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inSampleSize = 8;
                if (w.kind == WallItem.SCENE) {
                    b = SceneArt.flat(ctx, w.path, 400);
                } else if (w.kind == WallItem.IMAGE_FILE) {
                    b = android.graphics.BitmapFactory.decodeFile(w.path, o);
                } else if (w.kind == WallItem.VIDEO_FILE) {
                    android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
                    try { r.setDataSource(w.path); b = r.getFrameAtTime(1_000_000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC); }
                    finally { r.release(); }
                }
                if (b == null) return null;
                if (b.getWidth() > 400) {
                    Bitmap sc = Bitmap.createScaledBitmap(b, 400, Math.max(1, b.getHeight() * 400 / b.getWidth()), true);
                    if (sc != b) b.recycle();
                    b = sc;
                }
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.JPEG, 78, bo);
                b.recycle();
                byte[] out = bo.toByteArray();
                if (iconCache.size() < 300) iconCache.put("w:" + id, out);
                return out;
            }
        } catch (Exception ignored) { }
        return null;
    }

    private String source(final int n) throws Exception {
        if (n < 0 || n >= Prefs.SRC_NAMES.length) return "{\"ok\":false}";
        return onMain(new Callable<String>() {
            @Override public String call() { host.phoneSource(n); return "{\"ok\":true}"; }
        });
    }

    /** Action visible sur la TV : seulement si Lumen est à l'écran (sinon, on ne vole pas l'écran à l'appli en cours). */
    private String onTv(final Runnable r) throws Exception {
        return onMain(new Callable<String>() {
            @Override public String call() {
                if (!host.onTvHome()) return "{\"ok\":false,\"busy\":true}";
                r.run();
                return "{\"ok\":true}";
            }
        });
    }

    private boolean setLock(final String key, final boolean on) throws Exception {
        if (key == null || key.length() > 300) return false;
        return onMain(new Callable<Boolean>() {
            @Override public Boolean call() {
                if (!host.prefs().hasPin() || host.repo().get(key) == null) return false;
                host.prefs().setLocked(key, on);
                return true;
            }
        });
    }

    // ------------------------------------------------------------------ choix des vidéos

    private static String scopeOf(String s) {
        return Online.SCOPE_COSY.equals(s) ? Online.SCOPE_COSY : null;
    }

    /** Liste fermée des vidéos proposées (mêmes catalogues que sur la TV), avec l'état coché. */
    private JSONArray picks(String scope) throws Exception {
        String sc = scopeOf(scope);
        JSONArray arr = new JSONArray();
        if (sc == null) return arr;
        List<Online.Pick> list = host.online().picks(sc);
        Prefs pr = host.prefs();
        for (Online.Pick k : list) {
            JSONObject j = new JSONObject();
            j.put("key", k.key);
            j.put("title", k.title);
            j.put("group", k.group);
            j.put("dur", (int) k.duration);
            j.put("hd", k.height >= 1080 ? (k.height >= 2160 ? "4K" : "HD") : "");
            j.put("ok", pr.videoOk(k.key));
            j.put("img", host.online().thumbCached(k) != null);
            arr.put(j);
        }
        host.online().prefetchThumbs(list); // les aperçus manquants arrivent peu à peu
        return arr;
    }

    private Online.Pick findPick(String scope, String key) throws Exception {
        String sc = scopeOf(scope);
        if (sc == null || key == null || key.length() > 300) return null;
        for (Online.Pick k : host.online().picks(sc)) if (k.key.equals(key)) return k;
        return null;
    }

    /** Aperçu d'une vidéo du catalogue, seulement s'il est déjà sur la TV (jamais de téléchargement ici). */
    private byte[] pickThumb(String scope, String key) throws Exception {
        Online.Pick k = findPick(scope, key);
        File f = k == null ? null : host.online().thumbCached(k);
        if (f == null || f.length() > (2 << 20)) return null;
        try (InputStream in = new java.io.FileInputStream(f)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        }
    }

    /** Coche ou décoche une vidéo du catalogue (comme sur la TV : décocher l'efface). */
    private boolean setPick(final String scope, String key, final boolean on) throws Exception {
        final Online.Pick k = findPick(scope, key);
        if (k == null) return false;
        return onMain(new Callable<Boolean>() {
            @Override public Boolean call() {
                host.prefs().setVideoOk(k.key, on);
                host.phonePicksChanged();
                return true;
            }
        });
    }

    private static int intParam(HttpRequest r, String name, int def) {
        String v = r.query.get(name);
        if (v == null || !v.matches("-?[0-9]{1,4}")) return def;
        return Integer.parseInt(v);
    }

    private static void json(OutputStream out, int code, String body) throws Exception {
        send(out, code, "application/json; charset=utf-8", body.getBytes("UTF-8"), null);
    }

    private static void ok(OutputStream out, boolean ok) throws Exception {
        json(out, ok ? 200 : 400, "{\"ok\":" + ok + "}");
    }

    // ------------------------------------------------------------------ outils

    private GoogleRemote tvKeys;

    /** Chaînes, chiffres et couleurs : le service de télécommande de Google, sur cette TV. */
    private synchronized GoogleRemote tvKeys() throws Exception {
        if (tvKeys == null) {
            tvKeys = new GoogleRemote(new GoogleRemote.Store() {
                @Override public String load() { return host.prefs().tvRemote(); }
                @Override public void save(String v) { host.prefs().setTvRemote(v); }
            }, GoogleRemote.KEY_PORT, GoogleRemote.PAIR_PORT, InetAddress.getByName("127.0.0.1"), localAddress());
        }
        return tvKeys;
    }

    private boolean hasGoogleRemote() {
        try { return ctx.getPackageManager().getApplicationInfo("com.google.android.tv.remote.service", 0).enabled; }
        catch (Exception e) { return false; }
    }

    /** Joue une touche du téléphone et renvoie la réponse JSON. */
    private String key(final String k) throws Exception {
        String r = onMain(new Callable<String>() { @Override public String call() { return host.phoneKey(k); } });
        return PhoneRemote.TO_TV.equals(r) ? tvAnswer(tvKeys().press(PhoneGate.tvCode(k))) : r;
    }

    private static String tvAnswer(GoogleRemote.Result r) {
        switch (r) {
            case OK: return "{\"ok\":true}";
            case UNPAIRED: return "{\"ok\":false,\"tvlink\":true}";
            case BAD_CODE: return "{\"ok\":false,\"badcode\":true}";
            default: return "{\"ok\":false,\"tvdown\":true}";
        }
    }

    private <T> T onMain(final Callable<T> c) throws Exception {
        final AtomicReference<T> res = new AtomicReference<>();
        final AtomicReference<Exception> err = new AtomicReference<>();
        final CountDownLatch latch = new CountDownLatch(1);
        main.post(new Runnable() {
            @Override public void run() {
                try { res.set(c.call()); } catch (Exception e) { err.set(e); }
                latch.countDown();
            }
        });
        if (!latch.await(10, TimeUnit.SECONDS)) throw new Exception("Délai dépassé");
        if (err.get() != null) throw err.get();
        return res.get();
    }

    private byte[] asset(String name) throws Exception {
        try (InputStream in = ctx.getAssets().open(name)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        }
    }

    private static void send(OutputStream out, int code, String type, byte[] body, String setCookie) throws Exception {
        String status;
        switch (code) {
            case 200: status = "OK"; break;
            case 401: status = "Unauthorized"; break;
            case 403: status = "Forbidden"; break;
            case 404: status = "Not Found"; break;
            case 409: status = "Conflict"; break;
            case 421: status = "Misdirected Request"; break;
            case 429: status = "Too Many Requests"; break;
            default: status = "Bad Request";
        }
        StringBuilder h = new StringBuilder();
        h.append("HTTP/1.1 ").append(code).append(' ').append(status).append("\r\n");
        h.append("Content-Type: ").append(type).append("\r\n");
        h.append("Content-Length: ").append(body.length).append("\r\n");
        h.append("Cache-Control: no-store\r\n");
        h.append("X-Content-Type-Options: nosniff\r\n");
        h.append("X-Frame-Options: DENY\r\n");
        h.append("Referrer-Policy: no-referrer\r\n");
        h.append("Cross-Origin-Opener-Policy: same-origin\r\n");
        h.append("Cross-Origin-Resource-Policy: same-origin\r\n");
        h.append("Content-Security-Policy: default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; "
                + "connect-src 'self'" + wsSrc + "; base-uri 'none'; form-action 'none'; frame-ancestors 'none'\r\n");
        h.append("Permissions-Policy: camera=(), microphone=(), geolocation=()\r\n");
        if (setCookie != null) h.append("Set-Cookie: ").append(setCookie).append("\r\n");
        h.append("Connection: close\r\n\r\n");
        // en-tête et contenu en un seul envoi (un seul paquet pour les petites réponses)
        byte[] head = h.toString().getBytes("UTF-8");
        byte[] all = new byte[head.length + body.length];
        System.arraycopy(head, 0, all, 0, head.length);
        System.arraycopy(body, 0, all, head.length, body.length);
        out.write(all);
        out.flush();
    }
}
