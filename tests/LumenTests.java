// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Tests des parties critiques de Lumen, exécutables sur n'importe quel JDK (sans Android) :
 * politique réseau, signatures de fichiers, parseur HTTP, authentification, QR code.
 * Lancer : tests/run.sh
 */
public class LumenTests {
    static int ok, ko;

    static int countAllowed(RateLimit r, long at) { int n = 0; for (int i = 0; i < 100; i++) if (r.allow(at)) n++; return n; }

    static HttpRequest req(String method, String target, String... headers) {
        StringBuilder b = new StringBuilder(method + " " + target + " HTTP/1.1\r\n");
        for (String h : headers) b.append(h).append("\r\n");
        b.append("\r\n");
        try { return HttpRequest.read(new ByteArrayInputStream(b.toString().getBytes(StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    static void phoneGate() throws Exception {
        final String H = "192.168.1.20:8765";
        // Host (DNS rebinding)
        check("page du téléphone : bon Host accepté", PhoneGate.host(req("GET", "/api/state", "Host: " + H), H) == null);
        check("page du téléphone : autre Host refusé (421)", PhoneGate.host(req("GET", "/api/state", "Host: evil.example:8765"), H) == PhoneGate.BAD_HOST);
        check("page du téléphone : Host absent refusé", PhoneGate.host(req("GET", "/api/state"), H) == PhoneGate.BAD_HOST);
        // X-Lumen
        check("API sans X-Lumen refusée (403)", PhoneGate.apiHeader(req("POST", "/api/key?k=up", "Host: " + H)) == PhoneGate.NO_HEADER);
        check("API avec X-Lumen: 0 refusée", PhoneGate.apiHeader(req("POST", "/api/key?k=up", "X-Lumen: 0")) == PhoneGate.NO_HEADER);
        check("API avec X-Lumen acceptée", PhoneGate.apiHeader(req("POST", "/api/key?k=up", "X-Lumen: 1")) == null);
        check("images sans X-Lumen acceptées (balise <img>)", PhoneGate.apiHeader(req("GET", "/api/icon?key=x")) == null);
        check("POST sur une adresse d'image : X-Lumen exigé", PhoneGate.apiHeader(req("POST", "/api/icon")) == PhoneGate.NO_HEADER);
        // session, appareil, acceptation
        HttpRequest key = req("POST", "/api/key?k=up", "X-Lumen: 1");
        check("sans session : 401", PhoneGate.access(key, false, true, true, false) == PhoneGate.NO_SESSION);
        check("cookie volé, autre appareil : 401", PhoneGate.access(key, true, false, true, false) == PhoneGate.NO_SESSION);
        check("pas encore accepté sur la TV : en attente", PhoneGate.access(key, true, true, false, false) == PhoneGate.PENDING);
        check("session acceptée : permis", PhoneGate.access(key, true, true, true, false) == null);
        // « télécommande seulement »
        check("télécommande seulement : touche permise", PhoneGate.access(key, true, true, true, true) == null);
        for (String p : new String[]{"/api/upload", "/api/favorites", "/api/backup", "/api/restore", "/api/ha", "/api/tmdb", "/api/pexels", "/api/log", "/api/lock", "/api/setting", "/api/storage/clear"})
            check("télécommande seulement : " + p + " refusé", PhoneGate.access(req("POST", p, "X-Lumen: 1"), true, true, true, true) == PhoneGate.LIMITED);
        // signature
        check("requête non signée refusée", PhoneGate.signature(key, false) == PhoneGate.BAD_SIG);
        check("requête signée acceptée", PhoneGate.signature(key, true) == null);
        check("images dispensées de signature", PhoneGate.signature(req("GET", "/api/thumb?id=1"), false) == null);
        Signer sg = new Signer("cle-du-qr");
        String sig = Signer.hmacHex("cle-du-qr".getBytes("UTF-8"), Signer.httpMessage("POST", "/api/key?k=up", 7, Signer.sha256Hex(new byte[0])));
        HttpRequest signed = req("POST", "/api/key?k=up", "X-Lumen: 1", "X-Lumen-Seq: 7", "X-Lumen-Sig: " + sig);
        check("signature d'une vraie requête vérifiée", sg.verify(7, Signer.httpMessage(signed.method, signed.target, 7, Signer.sha256Hex(new byte[0])), signed.header("x-lumen-sig")));
        HttpRequest moved = req("POST", "/api/key?k=down", "X-Lumen: 1", "X-Lumen-Seq: 8", "X-Lumen-Sig: " + sig);
        check("signature recopiée sur une autre adresse refusée", !sg.verify(8, Signer.httpMessage(moved.method, moved.target, 8, Signer.sha256Hex(new byte[0])), moved.header("x-lumen-sig")));
        // numéros à usage unique : le désordre est permis, pas le rejeu ; un numéro dépassé n'est pas une fausse signature
        Signer sq = new Signer("k", 1000);
        check("numéro d'avant le redémarrage : dépassé", sq.check(1000, "m", Signer.hmacHex("k".getBytes("UTF-8"), "m")) == Signer.STALE && sq.highest() == 1000);
        String mSig = Signer.hmacHex("k".getBytes("UTF-8"), "m");
        check("requêtes parallèles dans le désordre acceptées", sq.check(9_000_000, "m", mSig) == Signer.OK && sq.check(5_000_000, "m", mSig) == Signer.OK);
        check("numéro déjà vu : refusé", sq.check(5_000_000, "m", mSig) == Signer.STALE);
        check("signature fausse : refusée", sq.check(9_500_000, "m", mSig.replace(mSig.charAt(0), mSig.charAt(0) == 'a' ? 'b' : 'a')) == Signer.BAD);
        boolean inOrder = true;
        for (int i = 1; i <= 2 * Signer.WINDOW; i++) inOrder &= sq.check(9_000_000 + i, "m", mSig) == Signer.OK;
        check("vieux numéro sorti de la mémoire : toujours refusé", inOrder && sq.check(5_000_000, "m", mSig) == Signer.STALE && sq.check(6_000_000, "m", mSig) == Signer.STALE);
        // téléphone relié, enregistré sur la TV
        PhonePairing pp = PhonePairing.decode(new PhonePairing("s".repeat(32), "k".repeat(32), 8765, "192.168.1.9", "iPhone | de Jem", true, 5, 100).encode());
        check("téléphone relié : relu à l'identique", pp != null && pp.port == 8765 && pp.ip.equals("192.168.1.9") && pp.name.equals("iPhone | de Jem") && pp.remembered && pp.lastUsed == 5 && pp.floor == 100);
        check("téléphone relié : valeur vide ou abîmée ignorée", PhonePairing.decode("") == null && PhonePairing.decode("1|x|y|8765|1.1.1.1|1|0|0|n") == null);
        check("téléphone relié : avance sur les numéros enregistrée une fois par minute", !pp.reserve(100) && pp.reserve(101) && !pp.reserve(102) && pp.floor == 101 + PhonePairing.RESERVE);
        // limite de débit
        RateLimit actions = new RateLimit(4, 20, 0), keys = new RateLimit(12, 30, 0);
        int passed = 0;
        for (int i = 0; i < 50; i++) if (PhoneGate.rate(req("POST", "/api/setting?k=a&v=1", "X-Lumen: 1"), actions, keys, 1000) == null) passed++;
        check("actions : rafale de 20 puis 429", passed == 20 && PhoneGate.rate(req("POST", "/api/ping"), actions, keys, 1000) == PhoneGate.SLOW);
        check("touches : leur propre limite, encore libre", PhoneGate.rate(key, actions, keys, 1000) == null);
        check("images : jamais limitées", PhoneGate.rate(req("GET", "/api/icon?key=x"), actions, keys, 1000) == null);
        check("actions : reprennent après une seconde", PhoneGate.rate(req("POST", "/api/ping"), actions, keys, 2000) == null);
        // code PIN
        for (String p : new String[]{"/api/ha", "/api/tmdb", "/api/pexels", "/api/restore", "/api/lock"})
            check("code PIN exigé : " + p, PhoneGate.pin(req("POST", p), true) == PhoneGate.PIN && PhoneGate.pin(req("POST", p), false) == null);
        check("code PIN non exigé pour une touche", PhoneGate.pin(key, true) == null);
        // WebSocket : ouverture
        String[] ws = {"Host: " + H, "Upgrade: websocket", "Origin: http://" + H, "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ=="};
        check("WebSocket : ouverture permise", PhoneGate.webSocket(req("GET", "/ws", ws), H, true, true, true) == 0);
        check("WebSocket : Origin d'un autre site refusé", PhoneGate.webSocket(req("GET", "/ws", ws[0], ws[1], "Origin: http://evil.example", ws[3]), H, true, true, true) == 403);
        check("WebSocket : sans Origin refusé", PhoneGate.webSocket(req("GET", "/ws", ws[0], ws[1], ws[3]), H, true, true, true) == 403);
        check("WebSocket : sans Upgrade refusé", PhoneGate.webSocket(req("GET", "/ws", ws[0], ws[2], ws[3]), H, true, true, true) == 403);
        check("WebSocket : sans session refusé", PhoneGate.webSocket(req("GET", "/ws", ws), H, false, true, true) == 403);
        check("WebSocket : non accepté sur la TV refusé", PhoneGate.webSocket(req("GET", "/ws", ws), H, true, false, true) == 403);
        check("WebSocket : autre appareil refusé", PhoneGate.webSocket(req("GET", "/ws", ws), H, true, true, false) == 403);
        check("WebSocket : numéro lu dans le message", PhoneGate.wsSeq("S 12 abc k up") == 12 && PhoneGate.wsSeq("k up") == Long.MAX_VALUE && PhoneGate.wsSeq("S x") == Long.MAX_VALUE);
        // WebSocket : messages signés
        Signer wsSg = new Signer("cle-ws");
        String k1 = Signer.hmacHex("cle-ws".getBytes("UTF-8"), Signer.wsMessage(1, "k up"));
        check("WebSocket : touche signée acceptée", "k up".equals(PhoneGate.wsCommand("S 1 " + k1 + " k up", wsSg, null)));
        check("WebSocket : message rejoué refusé", PhoneGate.wsCommand("S 1 " + k1 + " k up", wsSg, null) == null);
        check("WebSocket : message non signé refusé", PhoneGate.wsCommand("k up", wsSg, null) == null);
        check("WebSocket : contenu modifié refusé", PhoneGate.wsCommand("S 2 " + k1 + " k down", wsSg, null) == null);
        String k3 = Signer.hmacHex("cle-ws".getBytes("UTF-8"), Signer.wsMessage(3, "k reboot"));
        check("WebSocket : touche hors liste refusée même signée", PhoneGate.wsCommand("S 3 " + k3 + " k reboot", wsSg, null) == null);
        byte[] wsKey = Seal.key("cle-ws");
        String t4 = "t1 " + Seal.seal(wsKey, "bonjour".getBytes("UTF-8"));
        String k4 = Signer.hmacHex("cle-ws".getBytes("UTF-8"), Signer.wsMessage(4, t4));
        check("WebSocket : texte signé et chiffré accepté", "t1 bonjour".equals(PhoneGate.wsCommand("S 4 " + k4 + " " + t4, wsSg, wsKey)));
        String k5 = Signer.hmacHex("cle-ws".getBytes("UTF-8"), Signer.wsMessage(5, "x"));
        check("WebSocket : commande inconnue refusée", PhoneGate.wsCommand("S 5 " + k5 + " x", wsSg, null) == null);
        check("WebSocket : sans clé, tout est refusé", PhoneGate.wsCommand("S 6 " + k1 + " k up", null, null) == null);
    }

    /** Profils : liste, prénoms, réglages personnels ou partagés. */
    static void profilesTests() {
        java.util.List<Profiles.Profile> l = Profiles.parse(null);
        check("profils : le principal existe toujours", l.size() == 1 && l.get(0).id == Profiles.MAIN);
        l = Profiles.add(l, "  Léa  ");
        check("profils : ajout", l != null && l.size() == 2 && l.get(1).id == 1 && "Léa".equals(l.get(1).name));
        check("profils : prénom déjà pris refusé (casse ignorée)", Profiles.add(l, "léa") == null);
        check("profils : prénom vide refusé", Profiles.add(l, "  ") == null && Profiles.add(l, "<>{}") == null);
        check("profils : prénom nettoyé et borné", "Jean-Pierre O'Neil".equals(Profiles.cleanName("Jean-Pierre <O'Neil>"))
                && Profiles.cleanName("abcdefghijklmnopqrstuvwxyz").length() == Profiles.MAX_NAME);
        l = Profiles.add(l, "Tom");
        check("profils : numéros jamais réutilisés", l.get(2).id == 2);
        String stored = Profiles.serialize(l);
        check("profils : enregistrement relu à l'identique", stored.equals(Profiles.serialize(Profiles.parse(stored))));
        check("profils : liste abîmée tolérée", Profiles.parse("x|1:|2:Ana|2:Bis|abc:Def|-3:Neg").size() == 2);
        check("profils : renommer", "Théo".equals(Profiles.find(Profiles.rename(l, 2, "Théo"), 2).name));
        check("profils : renommer vers un prénom pris refusé", Profiles.rename(l, 2, "Léa") == null);
        check("profils : le principal ne se supprime pas", Profiles.remove(l, Profiles.MAIN) == null);
        check("profils : supprimer", Profiles.remove(l, 1).size() == 2 && Profiles.find(Profiles.remove(l, 1), 1) == null);
        java.util.List<Profiles.Profile> full = Profiles.parse(null);
        for (int i = 0; i < 20; i++) { java.util.List<Profiles.Profile> n = Profiles.add(full, "P" + i); if (n != null) full = n; }
        check("profils : 8 au plus", full.size() == Profiles.MAX);
        // réglages personnels / communs
        check("profils : favoris personnels", Profiles.key("favorites", 3).equals("p3.favorites") && Profiles.key("favorites", 0).equals("favorites"));
        for (String shared : new String[]{"tmdb_key", "pexels_key", "ha_url", "ha_token", "pin", "pin_fails", "locked_apps", "trusted_phones", "phone_link", "tv_remote", "update_from", Profiles.LIST_KEY, Profiles.ACTIVE_KEY})
            check("profils : « " + shared + " » partagé", Profiles.key(shared, 3).equals(shared));
        check("profils : propriétaire d'un réglage", Profiles.ownerOf("p3.favorites") == 3 && Profiles.ownerOf("favorites") == -1
                && Profiles.ownerOf("p3.tmdb_key") == -1 && Profiles.ownerOf("p0.favorites") == -1 && Profiles.ownerOf("pin") == -1);
    }

    /** Déclarations de la première règle CSS dont le sélecteur est exactement sel (sans les accolades). */
    static String cssRule(String css, String sel) {
        int i = 0;
        while ((i = css.indexOf(sel + "{", i)) >= 0) {
            char before = i == 0 ? '\n' : css.charAt(i - 1);
            if (before == '\n' || before == '}') { int end = css.indexOf('}', i); return end < 0 ? "" : css.substring(i + sel.length() + 1, end); }
            i += sel.length();
        }
        return "";
    }

    static void check(String name, boolean cond) {
        if (cond) ok++; else { ko++; System.out.println("ÉCHEC : " + name); }
    }

    static boolean throwsOn(String raw) {
        try { HttpRequest.read(new ByteArrayInputStream(raw.getBytes(StandardCharsets.UTF_8))); return false; }
        catch (Exception e) { return true; }
    }

    /** Le vol : une boucle sans couture, sans à-coup, et une lumière qui glisse. */
    static void vol(java.util.TimeZone paris) throws Exception {
        java.nio.ByteBuffer vb = java.nio.ByteBuffer.wrap(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("assets/monde/vol.bin"))).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        float[] way = new float[vb.remaining() / 4];
        vb.asFloatBuffer().get(way);
        float length = 0, lake = 0;
        float[] post = null, home = null;
        for (String line : new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("assets/monde/plan.txt")), "UTF-8").split("\n")) {
            String[] kv = line.split("="), v = kv[1].split(" ");
            if (kv[0].equals("long")) length = Float.parseFloat(v[0]);
            if (kv[0].equals("lac")) lake = Float.parseFloat(v[0]);
            if (kv[0].equals("pieu")) post = new float[]{Float.parseFloat(v[0]), Float.parseFloat(v[1]), Float.parseFloat(v[2])};
            if (kv[0].equals("maison") && home == null) home = new float[]{Float.parseFloat(v[0]), Float.parseFloat(v[2])};
        }
        Flight f = new Flight(way, length, (int) post[0], post[1], post[2], lake, home[0], home[1]);
        check("un tour du monde dure un bon quart d'heure (" + Math.round(f.lap) + " s)", f.lap > 780 && f.lap < 1100);
        final float dt = 1 / 30f;
        float[] cam = null, dir = null, speed = null;
        float worstTurn = 0, worstJolt = 0;
        int out = 0, frames = 0, perched = 0;
        for (double tau = 0; tau < f.lap * 1.05; tau += dt, frames++) { // on dépasse la fin : le raccord compte comme le reste
            f.at((float) (tau % f.lap), tau);
            if (cam != null) {
                float[] v = new float[3];
                float turn = 0, jolt = 0;
                for (int k = 0; k < 3; k++) {
                    float d = f.cam[k] - cam[k];
                    if (k != 1) d -= 6144 * Math.round(d / 6144); // le monde se répète : passer d'un bord à l'autre ne se voit pas
                    v[k] = d / dt;
                    turn += (f.dir[k] - dir[k]) * (f.dir[k] - dir[k]);
                    if (speed != null) jolt += (v[k] - speed[k]) * (v[k] - speed[k]);
                }
                worstTurn = Math.max(worstTurn, (float) Math.toDegrees(Math.sqrt(turn)) / dt);
                worstJolt = Math.max(worstJolt, (float) Math.sqrt(jolt));
                speed = v;
            }
            cam = f.cam.clone();
            dir = f.dir.clone();
            float[] b = {f.bird[0] - cam[0], f.bird[1] - cam[1], f.bird[2] - cam[2]};
            for (int k = 0; k < 3; k += 2) b[k] -= 6144 * Math.round(b[k] / 6144);
            float ahead = b[0] * dir[0] + b[1] * dir[1] + b[2] * dir[2], away = (float) Math.sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2]);
            if (ahead < away * .74f) out++; // hors de l'écran (demi-angle de 49° en largeur)
            if (f.perched > .99f) perched++;
        }
        check("aucun saut de caméra de tout le tour, raccord compris (au pire " + worstJolt + " m/s d'une image à l'autre)", worstJolt < 1.2f);
        check("la caméra tourne doucement (au pire " + Math.round(worstTurn) + "°/s)", worstTurn < 40);
        check("l'oiseau suivi ne quitte presque jamais l'écran (" + out * 100 / frames + " %)", out < frames * .03f);
        check("il se pose une bonne demi-minute près de la maison (" + Math.round(perched * dt) + " s)", perched * dt > 30 && perched * dt < 70);

        short[] tri = Flight.triangles();
        int most = 0;
        for (short t : tri) most = Math.max(most, t & 0xFFFF);
        boolean finite = true;
        for (int i = 0; i < f.size; i++) finite &= !Float.isNaN(f.mesh[i]) && Math.abs(f.mesh[i]) < 1e5;
        check("chaque plume a sa place dans le dessin (" + tri.length / 3 + " triangles)", finite && f.size == f.mesh.length && most == f.size / Flight.STRIDE - 1);
        Flora flora = new Flora();
        boolean whole = true;
        for (int k = 0; k < Flora.KINDS; k++) {
            float top = 0, wide = 0;
            for (int i = flora.first[k] * Flora.STRIDE; i < (flora.first[k] + flora.count[k]) * Flora.STRIDE; i += Flora.STRIDE) { top = Math.max(top, flora.v[i + 1]); wide = Math.max(wide, Math.abs(flora.v[i])); }
            whole &= top > .9f && top < 1.07f && wide < (k < 4 ? Flora.NARROW : Flora.WIDE) * 1.15f && flora.count[k] < 12000;
        }
        check("les huit arbres tiennent dans leur image", whole);
        check("feuilles : là en juillet, tombées à Noël, à demi en novembre", FilmLight.leaves(196, false) == 1 && FilmLight.leaves(358, false) == 0 && FilmLight.leaves(318, false) > .2f && FilmLight.leaves(318, false) < .8f);
        check("et à l'inverse dans l'autre hémisphère", FilmLight.leaves(196, true) == 0 && FilmLight.leaves(20, true) == 1);

        FilmLight l = new FilmLight();
        java.util.Calendar cal = new java.util.GregorianCalendar(paris);
        boolean smooth = true, sane = true;
        for (int[] day : new int[][]{{6, 21}, {12, 21}}) {
            cal.clear();
            cal.set(2026, day[0] - 1, day[1], 0, 0);
            float[] before = null;
            for (int min = 0; min < 1440; min++, cal.add(java.util.Calendar.MINUTE, 1)) {
                l.now(cal, null, Mood.of(cal, 1, 12, 5, true));
                float[] now = {l.zen[0], l.zen[1], l.zen[2], l.horS[0], l.horS[1], l.horA[2], l.amb[0], l.amb[1], l.sunCol[0] / 4, l.lamps, l.stars};
                for (int k = 0; k < now.length; k++) {
                    if (!(now[k] >= 0 && now[k] < 20)) sane = false;
                    if (before != null && Math.abs(now[k] - before[k]) > .06f) smooth = false;
                }
                before = now;
            }
        }
        check("dans le vol aussi, la lumière glisse sans marche, minute par minute", smooth && sane);
        cal.clear();
        cal.set(2026, 5, 21, 13, 0);
        l.now(cal, null, Mood.of(cal, 1, 20, 5, true));
        float clear = l.sunCol[0], far = 1 / l.fogD;
        l.now(cal, null, Mood.of(cal, 63, 12, 20, true));
        check("sous la pluie : plus de soleil, l'horizon se rapproche, et il pleut", l.sunCol[0] < clear * .2f && 1 / l.fogD < far && l.rain > 0 && l.snow == 0);
        float step = 0, before = l.couv;
        int seconds = 0;
        for (; seconds < 600 && l.couv > .01f; seconds++, before = l.couv) { // la pluie s'en va
            l.now(cal, null, Mood.of(cal, 0, 20, 5, true), 1);
            step = Math.max(step, Math.abs(l.couv - before));
        }
        check("le ciel se dégage en douceur (" + seconds + " s, au plus " + step + " par seconde)", step < .08f && seconds > 30 && seconds < 240 && l.rain < .03f);
        cal.set(2026, 11, 24, 18, 0);
        l.now(cal, null, Mood.of(cal, 73, -1, 8, true));
        check("la veille de Noël sous la neige : flocons, sol blanc, fenêtres allumées", l.snow > 0 && l.winter == 1 && l.lamps > 1);
        float east = Light.azimuth(date(paris, 6, 21, 8), 48.8566, 2.3522), west = Light.azimuth(date(paris, 6, 21, 20), 48.8566, 2.3522);
        check("le soleil se lève à l'est et se couche à l'ouest", east < -60 && west > 60);
    }

    private static java.util.Calendar date(java.util.TimeZone zone, int month, int d, int h) {
        java.util.Calendar c = new java.util.GregorianCalendar(zone);
        c.clear();
        c.set(2026, month - 1, d, h, 0);
        return c;
    }

    static Light light(java.util.TimeZone zone, int y, int month, int d, int h, int min) {
        java.util.Calendar c = new java.util.GregorianCalendar(zone);
        c.clear();
        c.set(y, month - 1, d, h, min);
        return Light.at(c, 48.8566, 2.3522);
    }

    /** Copie des réglages entre TV : groupes, code, signature, essais, réponses (TvSync). */
    static void tvSync() throws Exception {
        // ce qui voyage : chaque réglage enregistré a sa place (copié ou propre à la TV) — voir aussi tools/sync_check.py
        java.util.List<String> all = new java.util.ArrayList<>();
        for (String[] t : new String[][]{Backup.BOOLS, Backup.INTS, Backup.STRINGS, Backup.SETS}) java.util.Collections.addAll(all, t);
        all.addAll(Profiles.PERSONAL);
        boolean placed = true, once = true;
        for (String k : all) {
            boolean y = SyncState.synced(k), l = SyncState.local(k);
            if (!y && !l) { placed = false; System.out.println("  synchro entre TV : réglage sans place « " + k + " »"); }
            if (y && l) once = false;
        }
        check("synchro entre TV : chaque réglage de la sauvegarde et des profils est classé", placed);
        check("synchro entre TV : un réglage est soit synchronisé, soit propre à la TV", once);
        check("synchro entre TV : propres à l'appareil (télécommande, place des vidéos, 4K)", SyncState.local("remote_keys") && SyncState.local("video_disk_gb")
                && SyncState.local("video_4k") && !SyncState.synced("remote_keys") && !SyncState.synced("video_4k"));
        check("synchro entre TV : tout le reste voyage (PIN, profils, habitudes, vidéos cochées, clés, météo)", SyncState.synced("pin") && SyncState.synced("profiles")
                && SyncState.synced("habits") && SyncState.synced("video_ok") && SyncState.synced("tmdb_key") && SyncState.synced("ha_token")
                && SyncState.synced("weather:city") && SyncState.synced("locked_apps"));
        check("synchro entre TV : profil affiché, tentatives de code et téléphones restent sur la TV", !SyncState.synced("profile_active")
                && !SyncState.synced("pin_fails") && !SyncState.synced("trusted_phones") && !SyncState.synced("phone_link") && !SyncState.synced("tv_remote") && Backup.typeOf("phone_link") == Backup.NONE && SyncState.local("refresh_space"));
        check("synchro entre TV : réglages des profils (personnels seulement)", SyncState.synced("p3.favorites") && SyncState.base("p3.favorites").equals("favorites")
                && !SyncState.synced("p3.pin") && !SyncState.synced("p3.remote_keys") && !SyncState.synced(null) && !SyncState.synced("inconnu"));
        // valeurs
        java.util.Set<String> set = new java.util.HashSet<>(java.util.Arrays.asList("b", "a", "c"));
        boolean round = true;
        for (Object v : new Object[]{true, false, 42, -7, 123456789012L, 4.5f, "texte\navec retour", "", set, new java.util.HashSet<String>()}) {
            Object back = SyncState.decode(SyncState.encode(v));
            if (!v.equals(back)) { round = false; System.out.println("  valeur mal relue : " + v + " → " + back); }
        }
        check("synchro entre TV : chaque type de valeur se relit à l'identique", round);
        check("synchro entre TV : un ensemble s'écrit toujours pareil (ordre fixe)", SyncState.encode(set).equals(SyncState.encode(new java.util.TreeSet<>(set))));
        check("synchro entre TV : valeurs mal formées refusées", SyncState.decode("x1") == null && SyncState.decode("iabc") == null && SyncState.decode("b2") == null
                && SyncState.decode("fNaN") == null && SyncState.decode("") == null && SyncState.decode(null) == null);
        check("synchro entre TV : contrôles des valeurs reçues", SyncState.acceptable("home_cols", 6) && !SyncState.acceptable("home_cols", 99)
                && !SyncState.acceptable("clock", "oui") && !SyncState.acceptable("ha_url", "http://exemple.com") && SyncState.acceptable("ha_url", "http://192.168.1.20:8123")
                && !SyncState.acceptable("tmdb_key", "pas une clé") && !SyncState.acceptable("pin", "1234") && SyncState.acceptable("weather:lat", 45.7f)
                && !SyncState.acceptable("weather:lat", 95f) && !SyncState.acceptable("remote_keys", "x"));
        // fusion : le plus récent gagne, les deux TV décident pareil
        java.util.Map<String, SyncState.Entry> A = new java.util.HashMap<>(), B = new java.util.HashMap<>();
        A.put("clock", new SyncState.Entry("b1", 100)); B.put("clock", new SyncState.Entry("b0", 200));
        A.put("home_cols", new SyncState.Entry("i5", 300)); B.put("home_cols", new SyncState.Entry("i7", 100));
        A.put("sounds", new SyncState.Entry("b1", 50)); B.put("sounds", new SyncState.Entry(null, 60));
        A.put("greeting", new SyncState.Entry("b1", 70)); B.put("greeting", new SyncState.Entry("b0", 70));
        B.put("remote_keys", new SyncState.Entry("sx", 999));
        String ia = "00000000000000aa", ib = "00000000000000bb";
        java.util.List<String> forA = SyncState.toApply(A, B, ia, ib, 1000), forB = SyncState.toApply(B, A, ib, ia, 1000);
        check("synchro entre TV : le plus récent gagne, dans les deux sens", forA.contains("clock") && !forA.contains("home_cols") && forB.contains("home_cols") && !forB.contains("clock"));
        check("synchro entre TV : une suppression plus récente l'emporte", forA.contains("sounds") && !forB.contains("sounds"));
        check("synchro entre TV : à égalité, les deux TV choisissent la même valeur", forA.contains("greeting") != forB.contains("greeting"));
        check("synchro entre TV : un réglage propre à l'autre TV n'est jamais pris", !forA.contains("remote_keys"));
        java.util.Map<String, SyncState.Entry> F = new java.util.HashMap<>();
        F.put("clock", new SyncState.Entry("b0", 1000 + 2 * 24 * 3600_000L));
        check("synchro entre TV : une date dans le futur lointain est ignorée", SyncState.toApply(A, F, ia, ib, 1000).isEmpty());
        java.util.Map<String, SyncState.Entry> AA = new java.util.HashMap<>(A);
        for (String k : forA) AA.put(k, B.get(k));
        check("synchro entre TV : après fusion, plus rien à échanger", SyncState.toApply(AA, B, ia, ib, 1000).isEmpty());
        check("synchro entre TV : identifiant de TV", SyncState.deviceIdOk("0123456789abcdef") && !SyncState.deviceIdOk("0123") && !SyncState.deviceIdOk(null));
        check("synchro entre TV : historique repris sans redessiner l'écran", SyncState.quiet("habits") && SyncState.quiet("p2.recents") && !SyncState.quiet("clock"));
        // code et chiffrement (SPAKE2 + AES-GCM)
        java.security.SecureRandom r = new java.security.SecureRandom();
        String code = TvSync.newCode(r), nonce = TvSync.newNonce(r);
        String other = code.equals("000000") ? "000001" : "000000";
        check("copie entre TV : code à 6 chiffres", TvSync.codeOk(code) && !TvSync.codeOk("12345") && !TvSync.codeOk("12a456") && !TvSync.codeOk(null));
        check("copie entre TV : code affiché en deux blocs", TvSync.spaced("427913").equals("427 913"));
        check("copie entre TV : numéro aléatoire bien formé", TvSync.nonceOk(nonce) && !nonce.equals(TvSync.newNonce(r)));
        java.math.BigInteger P = SyncCrypto.P, Q = SyncCrypto.Q;
        check("chiffrement entre TV : groupe RFC 3526 (p et q premiers, 2048 bits)", P.bitLength() == 2048 && P.isProbablePrime(40) && Q.isProbablePrime(40));
        check("chiffrement entre TV : g, M et N dans le sous-groupe, M ≠ N", SyncCrypto.valid(SyncCrypto.G) && SyncCrypto.valid(SyncCrypto.M)
                && SyncCrypto.valid(SyncCrypto.N) && !SyncCrypto.M.equals(SyncCrypto.N));
        byte[] body = "{\"settings\":{},\"keys\":{\"tmdb\":\"secret\"}}".getBytes("UTF-8");
        SyncCrypto.Receiver rx = new SyncCrypto.Receiver(code, nonce, r);
        byte[] wire = SyncCrypto.senderBody(code, nonce, rx.published(), body, r);
        byte[] got = rx.open(wire);
        check("chiffrement entre TV : bon code, contenu retrouvé", got != null && java.util.Arrays.equals(got, body));
        check("chiffrement entre TV : rien de lisible sur le réseau", !new String(wire, "UTF-8").contains("secret") && !new String(wire, "UTF-8").contains(code));
        check("chiffrement entre TV : mauvais code, rien n'est lisible", rx.open(SyncCrypto.senderBody(other, nonce, rx.published(), body, r)) == null);
        byte[] tampered = wire.clone();
        tampered[tampered.length - 3] = (byte) (tampered[tampered.length - 3] == '0' ? '1' : '0');
        check("chiffrement entre TV : contenu modifié refusé", rx.open(tampered) == null);
        check("chiffrement entre TV : envoi pour une autre réception refusé", new SyncCrypto.Receiver(code, TvSync.newNonce(r), r).open(wire) == null);
        String sealedPart = new String(wire, "UTF-8").substring(SyncCrypto.HEX);
        boolean traps = true;
        for (java.math.BigInteger bad : new java.math.BigInteger[]{java.math.BigInteger.ZERO, java.math.BigInteger.ONE, P.subtract(java.math.BigInteger.ONE), P.subtract(java.math.BigInteger.valueOf(2))})
            if (rx.open((SyncCrypto.hex(bad) + sealedPart).getBytes("UTF-8")) != null || SyncCrypto.valid(bad)) traps = false;
        check("chiffrement entre TV : valeurs piégées refusées (0, 1, p − 1, hors du sous-groupe)", traps);
        check("chiffrement entre TV : envoi mal formé refusé", rx.open("abc".getBytes("UTF-8")) == null && rx.open(new byte[0]) == null);
        rx.renew();
        check("chiffrement entre TV : après un mauvais code, l'ancien envoi ne passe plus", rx.open(wire) == null);
        check("chiffrement entre TV : même calcul avec la nouvelle valeur publique", rx.open(SyncCrypto.senderBody(code, nonce, rx.published(), body, r)) != null);
        // essais
        TvSync.Gate g = new TvSync.Gate(code, nonce, 1000, r);
        for (int i = 0; i < TvSync.MAX_TRIES - 1; i++)
            g.check(SyncCrypto.senderBody(other, nonce, SyncCrypto.parse(g.published()), body, r), 1000);
        check("copie entre TV : 4 mauvais codes, encore ouvert", !g.closed(1000)
                && g.check(SyncCrypto.senderBody(code, nonce, SyncCrypto.parse(g.published()), body, r), 1000) == TvSync.Gate.OK
                && java.util.Arrays.equals(g.plain(), body));
        check("copie entre TV : un seul envoi accepté", g.check(SyncCrypto.senderBody(code, nonce, SyncCrypto.parse(g.published()), body, r), 1000) == TvSync.Gate.CLOSED);
        TvSync.Gate g2 = new TvSync.Gate(code, nonce, 1000, r);
        for (int i = 0; i < TvSync.MAX_TRIES; i++) g2.check(SyncCrypto.senderBody(other, nonce, SyncCrypto.parse(g2.published()), body, r), 1000);
        check("copie entre TV : fermé après 5 mauvais codes, même avec le bon", g2.closed(1000)
                && g2.check(SyncCrypto.senderBody(code, nonce, SyncCrypto.parse(g2.published()), body, r), 1000) == TvSync.Gate.CLOSED);
        TvSync.Gate g3 = new TvSync.Gate(code, nonce, 1000, r);
        check("copie entre TV : fermé après 3 min", g3.check(SyncCrypto.senderBody(code, nonce, SyncCrypto.parse(g3.published()), body, r), 1000 + TvSync.OPEN_MS + 1) == TvSync.Gate.CLOSED);
        // clés et météo reçues
        check("copie entre TV : empreinte de certificat Home Assistant contrôlée", TvSync.certOk("") && TvSync.certOk(Signer.hex(new byte[32]))
                && !TvSync.certOk("zz") && !TvSync.certOk(null));
        // « bonjour », noms, adresses
        String pub = SyncCrypto.hex(rx.published());
        String[] hello = TvSync.parseHello(TvSync.helloBody(nonce, pub, "Salon", "0123456789abcdef"));
        check("copie entre TV : bonjour relu", hello != null && hello[0].equals(nonce) && hello[1].equals("Salon") && hello[2].equals(pub) && hello[3].equals("0123456789abcdef"));
        check("copie entre TV : bonjour d'une autre appli refusé", TvSync.parseHello("HTTP ok") == null && TvSync.parseHello("lumen-sync 4\n" + nonce + "\n" + pub + "\nX\n0123456789abcdef") == null
                && TvSync.parseHello("lumen-sync 3\nabc\n" + pub + "\nX\n0123456789abcdef") == null && TvSync.parseHello(null) == null
                && TvSync.parseHello("lumen-sync 3\n" + nonce + "\n" + pub + "\nX\nzz") == null
                && TvSync.parseHello("lumen-sync 3\n" + nonce + "\n" + SyncCrypto.hex(java.math.BigInteger.ONE) + "\nX\n0123456789abcdef") == null);
        check("copie entre TV : TV en Lumen 4.31 à 4.33 reconnue (à mettre à jour)", TvSync.olderPeer("lumen-sync 1\n" + nonce + "\nSalon")
                && TvSync.olderPeer("lumen-sync 2\n" + nonce + "\n" + pub + "\nSalon") && !TvSync.olderPeer(TvSync.helloBody(nonce, pub, "Salon", "0123456789abcdef")));
        // liaison : clé tirée de l'échange, messages de l'une à l'autre
        byte[] sk = rx.key();
        byte[][] skOut = new byte[1][];
        SyncCrypto.Receiver rx2 = new SyncCrypto.Receiver(code, nonce, r);
        rx2.open(SyncCrypto.senderBody(code, nonce, rx2.published(), body, r, skOut));
        check("liaison : les deux TV obtiennent la même clé", skOut[0] != null && java.util.Arrays.equals(skOut[0], rx2.key()));
        byte[] pk = SyncCrypto.pairKey(skOut[0]);
        check("liaison : clé de liaison différente de la clé de l'échange", pk.length == 32 && !java.util.Arrays.equals(pk, skOut[0]));
        byte[] msg = "{\"entries\":{}}".getBytes("UTF-8");
        byte[] sealedMsg = SyncCrypto.pairSeal(pk, msg, ia, ib, r);
        check("liaison : message relu par l'autre TV", java.util.Arrays.equals(SyncCrypto.pairOpen(pk, sealedMsg, ia, ib), msg));
        check("liaison : message renvoyé à l'envers refusé", SyncCrypto.pairOpen(pk, sealedMsg, ib, ia) == null);
        check("liaison : autre clé refusée", SyncCrypto.pairOpen(SyncCrypto.pairKey(sk == null ? new byte[32] : sk), sealedMsg, ia, ib) == null);
        check("liaison : message abîmé refusé", SyncCrypto.pairOpen(pk, "zz".getBytes("UTF-8"), ia, ib) == null && SyncCrypto.pairOpen(null, sealedMsg, ia, ib) == null);
        check("copie entre TV : nom nettoyé et borné", TvSync.cleanName("  Salon\u0000 \n TV ").equals("Salon TV") && TvSync.cleanName("").equals("TV")
                && TvSync.cleanName("abcdefghijklmnopqrstuvwxyz0123456789").length() == 30);
        Object[] ad = TvSync.address(" 192.168.1.20 ");
        check("copie entre TV : adresse locale tapée", ad != null && ad[0].equals("192.168.1.20") && (Integer) ad[1] == TvSync.PORT);
        Object[] ap = TvSync.address("10.0.0.7:8767");
        check("copie entre TV : adresse avec port", ap != null && ap[0].equals("10.0.0.7") && (Integer) ap[1] == 8767);
        check("copie entre TV : adresses hors réseau local refusées", TvSync.address("8.8.8.8") == null && TvSync.address("172.32.0.1") == null
                && TvSync.address("192.168.1.300") == null && TvSync.address("exemple.fr") == null && TvSync.address("10.0.0.1:80") == null
                && TvSync.address("127.0.0.1") == null && TvSync.address(null) == null);
        // réponse HTTP
        Object[] resp = TvSync.readResponse(new ByteArrayInputStream("HTTP/1.1 403 Error\r\nContent-Length: 4\r\n\r\ncode".getBytes("UTF-8")), 100);
        check("copie entre TV : réponse lue", (Integer) resp[0] == 403 && resp[1].equals("code"));
        boolean refused = false;
        try { TvSync.readResponse(new ByteArrayInputStream("HTTP/1.1 200 OK\r\nContent-Length: 9999\r\n\r\n".getBytes("UTF-8")), 100); } catch (java.io.IOException e) { refused = true; }
        check("copie entre TV : réponse trop longue refusée", refused);
        refused = false;
        try { TvSync.readResponse(new ByteArrayInputStream("SSH-2.0\r\n\r\n".getBytes("UTF-8")), 100); } catch (java.io.IOException e) { refused = true; }
        check("copie entre TV : réponse non HTTP refusée", refused);
        check("sauvegarde : durée des notifications restaurée (bornée)", Backup.intOk("notif_secs", 10) && !Backup.intOk("notif_secs", 0) && !Backup.intOk("notif_secs", 999));
    }

    /** Assistant du premier démarrage : quand il s'affiche, ordre des étapes (SetupFlow). */
    static void setupFlow() {
        check("assistant : installation neuve → page d'accueil", SetupFlow.start(SetupFlow.UNSET, 5000, 5000) == SetupFlow.WELCOME);
        check("assistant : TV qui avait déjà Lumen (mise à jour) → pas d'assistant", SetupFlow.start(SetupFlow.UNSET, 5000, 9000) == SetupFlow.DONE);
        check("assistant : date d'installation inconnue → pas d'assistant", SetupFlow.start(SetupFlow.UNSET, 0, 0) == SetupFlow.DONE);
        check("assistant : reprend à l'étape enregistrée, même après une mise à jour", SetupFlow.start(SetupFlow.LOOK, 5000, 9000) == SetupFlow.LOOK);
        check("assistant : terminé reste terminé", SetupFlow.start(SetupFlow.DONE, 5000, 5000) == SetupFlow.DONE);
        check("assistant : étape enregistrée abîmée ignorée", SetupFlow.start(42, 5000, 9000) == SetupFlow.DONE);
        check("assistant : ordre accueil → profil → accueil → boutons → clés → prêt → fin",
                SetupFlow.next(SetupFlow.WELCOME) == SetupFlow.PROFILE && SetupFlow.next(SetupFlow.PROFILE) == SetupFlow.LOOK
                && SetupFlow.next(SetupFlow.LOOK) == SetupFlow.BUTTONS && SetupFlow.next(SetupFlow.BUTTONS) == SetupFlow.KEYS
                && SetupFlow.next(SetupFlow.KEYS) == SetupFlow.READY && SetupFlow.next(SetupFlow.READY) == SetupFlow.DONE);
        check("assistant : Retour remonte d'une étape, l'accueil reste l'accueil", SetupFlow.prev(SetupFlow.KEYS) == SetupFlow.BUTTONS
                && SetupFlow.prev(SetupFlow.PROFILE) == SetupFlow.WELCOME && SetupFlow.prev(SetupFlow.WELCOME) == SetupFlow.WELCOME);
        check("assistant : « Étape n sur 4 » seulement pour les étapes de zéro", SetupFlow.number(SetupFlow.WELCOME) == 0 && SetupFlow.number(SetupFlow.PROFILE) == 1
                && SetupFlow.number(SetupFlow.KEYS) == SetupFlow.count() && SetupFlow.number(SetupFlow.READY) == 0);
        check("assistant : après la liaison avec une autre TV, on vérifie les clés reçues", SetupFlow.afterSync() == SetupFlow.KEYS
                && SyncState.synced("tmdb_key") && SyncState.synced("pexels_key"));
        check("assistant : l'étape n'est pas dans la sauvegarde ni copiée", Backup.typeOf("setup_step") == Backup.NONE && !SyncState.synced("setup_step") && SyncState.local("setup_step"));
    }

    public static void main(String[] args) throws Exception {
        // ---- politique réseau
        // ---- catalogue fermé des vidéos d'ambiance
        int total = 0;
        java.util.Set<String> uniq = new java.util.HashSet<>();
        boolean shape = true;
        for (int k = 0; k < CosyCatalog.FILES.length; k++) {
            check("ambiance « " + CosyCatalog.NAMES[k] + " » : au moins 3 vidéos au catalogue", CosyCatalog.FILES[k].length >= 3);
            for (String f : CosyCatalog.FILES[k]) {
                total++;
                uniq.add(f);
                if (!f.startsWith("File:") || !f.matches(".*\\.(webm|ogv|ogg)$") || f.contains("_")) shape = false;
                if (CosyCatalog.kindOf(f) != k) shape = false;
            }
        }
        check("ambiances : un nom par ambiance", CosyCatalog.NAMES.length == CosyCatalog.FILES.length);
        check("ambiances : titres bien formés et retrouvés", shape);
        check("ambiances : aucun doublon", uniq.size() == total);
        check("ambiances : une seule requête suffit (50 titres max)", total <= 50);
        check("ambiances : titre avec soulignés reconnu", CosyCatalog.kindOf("File:Varna_Aquarium_video.webm") == 2);
        check("ambiances : vidéo hors catalogue refusée", CosyCatalog.kindOf("File:Black Desert Mobile Campfire.webm") == -1);
        check("ambiances : visualisation NASA refusée",
                CosyCatalog.kindOf("File:Fermi's 14-Year Time-Lapse of the Gamma-Ray Sky (SVS14399 Fermi 14Year Fireplace 4k).webm") == -1);

        // ---- code PIN
        String stored = Pin.store("4821");
        check("pin : le bon code est accepté", Pin.check("4821", stored));
        check("pin : un mauvais code est refusé", !Pin.check("4822", stored));
        check("pin : jamais stocké en clair", !stored.contains("4821"));
        check("pin : sel différent à chaque fois", !stored.equals(Pin.store("4821")));
        check("pin : format 4 chiffres exigé", !Pin.wellFormed("12a4") && !Pin.wellFormed("123") && Pin.wellFormed("0000"));
        check("pin : valeur enregistrée abîmée refusée", !Pin.check("4821", "zz:zz") && !Pin.check("4821", "") && !Pin.check("4821", null));
        check("pin : 4 erreurs sans attente", Pin.lockMillis(4) == 0);
        check("pin : 5 erreurs → 30 s", Pin.lockMillis(5) == 30_000);
        check("pin : l'attente double", Pin.lockMillis(6) == 60_000);
        check("pin : attente plafonnée à 1 h", Pin.lockMillis(50) == 3_600_000L);

        // ---- habitudes selon l'heure
        check("habitudes : 20 h = soirée", Habits.slot(20) == 4 && Habits.slot(23) == 5 && Habits.slot(3) == 0 && Habits.slot(8) == 1);
        Habits hb = new Habits("");
        for (int i = 0; i < 5; i++) hb.record("netflix/A", 20);
        for (int i = 0; i < 3; i++) hb.record("plex/B", 19);
        hb.record("canal/C", 9);
        check("habitudes : la plus ouverte le soir d'abord", hb.top(20, 3, 1).equals(java.util.Arrays.asList("netflix/A", "plex/B")));
        check("habitudes : le matin est séparé du soir", hb.top(9, 3, 1).equals(java.util.Collections.singletonList("canal/C")));
        check("habitudes : seuil minimal respecté", hb.top(9, 3, 2).isEmpty());
        check("habitudes : relues à l'identique", new Habits(hb.serialize()).serialize().equals(hb.serialize()));
        check("habitudes : texte abîmé ignoré", new Habits("x;9:a:1;4:;4:b:-2;4:c:2").serialize().equals("4:c:2"));
        Habits often = new Habits("");
        for (int i = 0; i < 100; i++) often.record("app/X", 21);
        check("habitudes : les vieilles habitudes s'estompent", often.top(21, 1, 1).size() == 1 && often.serialize().matches("5:app/X:\\d+") && Integer.parseInt(often.serialize().split(":")[2]) < 60);

        // ---- sauvegarde des réglages
        check("sauvegarde : le code PIN n'est jamais exporté", Backup.typeOf("pin") == Backup.NONE && Backup.typeOf("pin_fails") == Backup.NONE);
        check("sauvegarde : la clé Pexels n'est jamais exportée", Backup.typeOf("pexels_key") == Backup.NONE);
        check("sauvegarde : les mises à jour sont exclues", Backup.typeOf("update_ready") == Backup.NONE);
        check("sauvegarde : favoris et villes repris", Backup.typeOf("favorites") == Backup.STRING && Backup.typeOf("cities") == Backup.SET);
        check("sauvegarde : entiers hors bornes refusés", !Backup.intOk("home_cols", 99) && Backup.intOk("home_cols", 6) && !Backup.intOk("inconnu", 1));
        check("sauvegarde : images du mode veille", Backup.intOk("veille_src", -1) && Backup.intOk("veille_src", -2) && !Backup.intOk("veille_src", -3));
        check("sauvegarde : texte avec caractères de contrôle refusé", !Backup.textOk("a\u0000b", 10) && Backup.textOk("Paris", 10) && !Backup.textOk("long", 3));

        // ---- sources HDMI
        check("sources : rangée Sources en premier", AppCategory.ORDER[0] == AppCategory.SOURCES);
        check("sources : chaque rangée a un nom", AppCategory.NAMES.length == AppCategory.ORDER.length);

        // ---- aperçus des vidéos Commons
        check("aperçu : dossier MD5 comme Commons", CommonsThumb.url("File:Example.jpg", 500).startsWith("https://upload.wikimedia.org/wikipedia/commons/thumb/a/a9/Example.jpg/"));
        check("aperçu : vidéo → image JPEG 500 px", CommonsThumb.url("File:Varna Aquarium video.webm", 500).endsWith("/500px--Varna_Aquarium_video.webm.jpg"));
        check("aperçu : accents encodés", CommonsThumb.url("File:Café.webm", 330).contains("Caf%C3%A9.webm"));
        check("aperçu : seulement des tailles standard", java.util.Arrays.equals(CommonsThumb.WIDTHS, new int[]{500, 330, 960}));
        check("aperçu : adresse de l'API essayée d'abord", CommonsThumb.candidates("https://x/a.jpg", "File:A.webm").get(0).equals("https://x/a.jpg"));
        check("aperçu : adresses construites autorisées", NetPolicy.allowed(CommonsThumb.url("File:A b.webm", 500)));

        // ---- mise à jour automatique
        check("version : v4.1.0 → 4.1.0", "4.1.0".equals(UpdatePolicy.version("v4.1.0")));
        check("version : étiquette fantaisiste refusée", UpdatePolicy.version("latest-build") == null);
        check("version : 4.10 plus récente que 4.9", UpdatePolicy.compare("4.10", "4.9") > 0);
        check("version : 4.0.1 plus récente que 4.0", UpdatePolicy.compare("4.0.1", "4.0") > 0);
        check("version : identiques", UpdatePolicy.compare("4.1.0", "4.1") == 0);
        check("empreinte SHA-256 valide", UpdatePolicy.sha256Ok("9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"));
        check("empreinte SHA-256 trop courte refusée", !UpdatePolicy.sha256Ok("9f86d0"));
        check("empreinte : hexadécimal", "00ff10".equals(UpdatePolicy.hex(new byte[]{0, (byte) 255, 16})));
        check("mise à jour : uniquement depuis le dépôt du projet", UpdatePolicy.APK.startsWith("https://raw.githubusercontent.com/jemguib-spec/lumen/main/"));
        check("mise à jour : fichier propre à la version", UpdatePolicy.apkUrl("Lumen-4.18.2.apk", "4.18.2").equals(UpdatePolicy.BASE + "Lumen-4.18.2.apk"));
        check("mise à jour : sans nom de fichier, Lumen.apk", UpdatePolicy.apkUrl(null, "4.18.2").equals(UpdatePolicy.APK));
        check("mise à jour : nom de fichier étranger ignoré", UpdatePolicy.apkUrl("../../evil.apk", "4.18.2").equals(UpdatePolicy.APK)
                && UpdatePolicy.apkUrl("Lumen-4.18.1.apk", "4.18.2").equals(UpdatePolicy.APK) && UpdatePolicy.apkUrl("Lumen-x.apk", "x").equals(UpdatePolicy.APK));
        check("fichier : signature ZIP reconnue", UpdatePolicy.looksLikeApk(new byte[]{'P', 'K', 3, 4}));
        check("fichier : autre format refusé", !UpdatePolicy.looksLikeApk(new byte[]{'<', 'h', 't', 'm'}));
        check("GitHub (fichiers du dépôt) autorisé pour la mise à jour", NetPolicy.allowed(UpdatePolicy.LATEST));
        check("API GitHub non nécessaire, refusée", !NetPolicy.allowed("https://api.github.com/repos/x/y"));
        // GitHub Releases : seulement les fichiers des Releases du dépôt de Lumen
        String rel = UpdatePolicy.releaseUrl("4.20.0");
        check("Release : adresse recomposée", "https://github.com/jemguib-spec/lumen/releases/download/v4.20.0/Lumen-4.20.0.apk".equals(rel));
        check("Release : fichier autorisé", NetPolicy.allowed(rel));
        check("Release : redirection vers objects.githubusercontent.com autorisée", NetPolicy.allowed("https://objects.githubusercontent.com/github-production-release-asset/abc"));
        check("Release : redirection vers release-assets.githubusercontent.com autorisée", NetPolicy.allowed("https://release-assets.githubusercontent.com/github-production-release-asset/abc"));
        check("github.com : page du dépôt refusée", !NetPolicy.allowed("https://github.com/jemguib-spec/lumen"));
        check("github.com : autre dépôt refusé", !NetPolicy.allowed("https://github.com/autre/depot/releases/download/v1/x.apk"));
        check("github.com : dossier des Releases sans fichier refusé", !NetPolicy.allowed("https://github.com/jemguib-spec/lumen/releases/download/"));
        check("github.com : remontée « .. » dans le chemin refusée", !NetPolicy.allowed("https://github.com/jemguib-spec/lumen/releases/download/../../autre/x.apk"));
        check("github.com : chemin encodé refusé", !NetPolicy.allowed("https://github.com/jemguib-spec/lumen/releases/download/%2e%2e/x.apk"));
        check("github.com : sous-domaine piégé refusé", !NetPolicy.allowed("https://github.com.evil.net/jemguib-spec/lumen/releases/download/v1/x.apk"));
        check("latest.json : url de la Release de cette version utilisée", rel.equals(UpdatePolicy.apkUrl(null, "4.20.0", rel)));
        check("latest.json : url d'une autre version ignorée (dist/Lumen.apk)", UpdatePolicy.APK.equals(UpdatePolicy.apkUrl(null, "4.20.0", UpdatePolicy.releaseUrl("4.19.0"))));
        check("latest.json : url étrangère ignorée", UpdatePolicy.APK.equals(UpdatePolicy.apkUrl(null, "4.20.0", "https://evil.example/Lumen-4.20.0.apk")));
        check("latest.json : url absente, file propre à la version", (UpdatePolicy.BASE + "Lumen-4.20.0.apk").equals(UpdatePolicy.apkUrl("Lumen-4.20.0.apk", "4.20.0", null)));
        check("latest.json : version invalide → pas d'adresse de Release", UpdatePolicy.releaseUrl("4.20.0/../x") == null);
        check("nouveautés : puces et titres nettoyés", "· Recherche vocale\n· Assistant d'installation".equals(UpdatePolicy.notes("## 4.20.0\n\n- Recherche vocale\r\n* Assistant d'installation\n")));
        check("nouveautés : caractères de contrôle retirés", "ab".equals(UpdatePolicy.notes("a\u0007b")));
        check("nouveautés : texte long coupé", UpdatePolicy.notes(new String(new char[1000]).replace('\0', 'x')).length() <= UpdatePolicy.NOTES_MAX);
        check("nouveautés : null → vide", UpdatePolicy.notes(null).isEmpty());
        // langue
        java.util.Map<String, String> en = L.parse("# commentaire\nBonjour\tHello\nLigne\\nsuite\tLine\\nnext\nsans tab\n");
        check("langue : dictionnaire lu", "Hello".equals(en.get("Bonjour")) && en.size() == 2);
        check("langue : retours à la ligne décodés", "Line\nnext".equals(en.get("Ligne\nsuite")));
        L.load("en", en);
        check("langue : traduit", "Hello".equals(L.t("Bonjour")) && "Good evening".equals(L.t("Good evening")) == true);
        check("langue : texte inconnu rendu tel quel", "Au revoir".equals(L.t("Au revoir")));
        check("langue : L.all", "Hello".equals(L.all(new String[]{"Bonjour", "x"})[0]));
        L.load("fr", null);
        check("langue : retour au français", "Bonjour".equals(L.t("Bonjour")) && L.french());
        check("langue : choix système", "fr".equals(L.choose("", "fr")) && "en".equals(L.choose("", "de")) && "fr".equals(L.choose("fr", "en")));
        // profil enfant
        java.util.List<Profiles.Profile> kl = Profiles.add(Profiles.parse(null), "Tom");
        check("profil enfant : non par défaut", !kl.get(1).kid);
        kl = Profiles.setKid(kl, kl.get(1).id, true);
        check("profil enfant : marqué et conservé après lecture", kl.get(1).kid && Profiles.parse(Profiles.serialize(kl)).get(1).kid);
        check("profil enfant : enregistré comme « :k »", Profiles.serialize(kl).endsWith(":Tom:k"));
        check("profil enfant : le principal ne peut pas l'être", Profiles.setKid(kl, Profiles.MAIN, true) == null && !Profiles.parse("0:Moi:k").get(0).kid);
        check("profil enfant : renommer garde le drapeau", Profiles.rename(kl, kl.get(1).id, "Tim").get(1).kid);
        check("profil enfant : retiré", !Profiles.setKid(kl, kl.get(1).id, false).get(1).kid);
        // coffre des secrets (format AES-GCM ; la clé Keystore est testée sur la TV, ici une clé AES ordinaire)
        javax.crypto.KeyGenerator kg = javax.crypto.KeyGenerator.getInstance("AES");
        kg.init(256);
        javax.crypto.SecretKey vk = kg.generateKey(), vk2 = kg.generateKey();
        String vsealed = VaultCrypto.seal(vk, "jeton-home-assistant-é");
        check("coffre : format K1.<nonce>.<chiffré>", vsealed.matches("K1\\.[0-9a-f]{24}\\.[0-9a-f]+"));
        check("coffre : déchiffré à l'identique", "jeton-home-assistant-é".equals(VaultCrypto.open(vk, vsealed)));
        check("coffre : deux chiffrements du même secret diffèrent (nonce)", !vsealed.equals(VaultCrypto.seal(vk, "jeton-home-assistant-é")));
        check("coffre : autre clé refusée", VaultCrypto.open(vk2, vsealed) == null);
        String tampered = vsealed.substring(0, vsealed.length() - 1) + (vsealed.endsWith("0") ? "1" : "0");
        check("coffre : secret altéré refusé", VaultCrypto.open(vk, tampered) == null);
        check("coffre : valeur en clair reconnue comme non chiffrée", !VaultCrypto.sealed("abcd1234") && VaultCrypto.open(vk, "abcd1234") == null);
        check("coffre : mal formé refusé", VaultCrypto.open(vk, "K1.zz.yy") == null && VaultCrypto.open(vk, null) == null);
        // assistant d'installation
        check("installation : Lumen est l'accueil", InstallPolicy.isHome("fr.lumen.accueil"));
        check("installation : choix non fait (android) ≠ accueil", !InstallPolicy.isHome("android") && !InstallPolicy.isHome(null));
        java.util.List<String> cmd = InstallPolicy.commands("192.168.1.42", "com.google.android.apps.tv.launcherx", true);
        check("installation : adb connect avec l'adresse de la TV", cmd.get(0).equals("adb connect 192.168.1.42:5555"));
        check("installation : accueil Google désactivé pour l'utilisateur 0", cmd.get(1).equals("adb shell pm disable-user --user 0 com.google.android.apps.tv.launcherx"));
        check("installation : assistant Google désactivé", cmd.get(2).contains("com.google.android.tungsten.setupwraith"));
        check("installation : historique pour Reprendre", cmd.get(3).equals("adb shell appops set fr.lumen.accueil GET_USAGE_STATS allow"));
        check("installation : adresse inconnue → marque-place", InstallPolicy.commands(null, null, false).get(0).contains("ADRESSE-IP-DE-LA-TV"));
        check("installation : Android TV ancien modèle", InstallPolicy.commands(null, "com.google.android.tvlauncher", false).get(1).endsWith("com.google.android.tvlauncher"));
        check("installation : sans assistant Google, 3 commandes", InstallPolicy.commands(null, null, false).size() == 3);
        check("installation : retour en arrière réactive l'accueil d'origine", InstallPolicy.undoCommands(null, true).get(0).equals("adb shell pm enable com.google.android.apps.tv.launcherx") && InstallPolicy.undoCommands(null, true).size() == 2);

        java.util.List<String> un = InstallPolicy.unblockServiceCommands("192.168.1.42");
        check("télécommande bloquée : seulement à partir d'Android 13", !InstallPolicy.serviceMayBeBlocked(32) && InstallPolicy.serviceMayBeBlocked(33));
        check("télécommande bloquée : déblocage de Lumen seulement, puis enregistrement", un.size() == 3 && un.get(0).equals("adb connect 192.168.1.42:5555")
                && un.get(1).equals("adb shell cmd appops set fr.lumen.accueil ACCESS_RESTRICTED_SETTINGS allow") && un.get(2).endsWith("appops write-settings"));

        // ---- page Applications : rangées et recherche
        check("rangée : Netflix en vidéo", AppCategory.of("com.netflix.ninja", "Netflix", -1) == AppCategory.VIDEO);
        check("rangée : Crunchyroll en vidéo", AppCategory.of("com.crunchyroll.crunchyroid", "Crunchyroll", -1) == AppCategory.VIDEO);
        check("rangée : Canal+ en vidéo", AppCategory.of("com.canal.android.canal", "CANAL+", -1) == AppCategory.VIDEO);
        check("rangée : YouTube Music en musique", AppCategory.of("com.google.android.youtube.tvmusic", "YouTube Music", -1) == AppCategory.MUSIC);
        check("rangée : Spotify en musique", AppCategory.of("com.spotify.tv.android", "Spotify", -1) == AppCategory.MUSIC);
        check("rangée : Proton VPN dans outils", AppCategory.of("ch.protonvpn.android", "Proton VPN", -1) == AppCategory.OTHER);
        check("rangée : paramètres TV dans outils", AppCategory.of("com.android.tv.settings", "Paramètres", -1) == AppCategory.OTHER);
        check("rangée : catégorie déclarée prioritaire", AppCategory.of("com.exemple.x", "X", 0) == AppCategory.GAMES);
        check("recherche : sans accents", AppCategory.matches("Paramètres", "parametres"));
        check("recherche : majuscules ignorées", AppCategory.matches("CANAL+", "canal"));
        check("recherche : « canal plus »", AppCategory.matches("CANAL+", "canal plus"));
        check("recherche : pas de faux positif", !AppCategory.matches("Netflix", "plex"));

        // ---- « Reprendre » au-dessus des applis
        check("épisode : S4 · É3 · titre", "S4 · É3 · Le Monstre".equals(WatchNextFormat.subtitle("4", "3", "Le Monstre")));
        check("épisode : film sans saison", "".equals(WatchNextFormat.subtitle(null, " ", null)));
        check("progression : moitié", Math.abs(WatchNextFormat.progress(30 * 60_000L, 60 * 60_000L) - 0.5f) < 0.001f);
        check("progression : inconnue sans durée", WatchNextFormat.progress(1000, 0) < 0);
        check("temps restant : 32 min", "Il reste 32 min".equals(WatchNextFormat.remaining(28 * 60_000L, 60 * 60_000L)));
        check("temps restant : 1 h 05", "Il reste 1 h 05".equals(WatchNextFormat.remaining(10 * 60_000L, 75 * 60_000L)));
        check("affiche : HTTPS d'un service accepté", WatchNextFormat.posterUrlOk("https://occ-0-56-55.1.nflxso.net/dnm/api/v6/x.jpg"));
        check("affiche : HTTP refusé", !WatchNextFormat.posterUrlOk("http://cdn.example.com/a.jpg"));
        check("affiche : réseau local refusé", !WatchNextFormat.posterUrlOk("https://192.168.1.10/a.jpg"));
        check("affiche : nom local refusé", !WatchNextFormat.posterUrlOk("https://nas.local/a.jpg"));
        check("affiche : identifiants refusés", !WatchNextFormat.posterUrlOk("https://user:pw@cdn.example.com/a.jpg"));
        check("affiche : port exotique refusé", !WatchNextFormat.posterUrlOk("https://cdn.example.com:8443/a.jpg"));

        // ---- Pexels (facultatif)
        NetPolicy.setPexelsEnabled(false);
        check("Pexels injoignable sans clé", !NetPolicy.allowed("https://api.pexels.com/videos/search?query=x"));
        NetPolicy.setPexelsEnabled(true);
        check("Pexels joignable avec clé", NetPolicy.allowed("https://api.pexels.com/videos/search?query=x"));
        check("Pexels : lecteur Vimeo toujours refusé", !NetPolicy.allowed("https://player.vimeo.com/external/1.hd.mp4"));
        check("Pexels : faux sous-domaine refusé", !NetPolicy.allowed("https://api.pexels.com.evil.net/x"));
        NetPolicy.setPexelsEnabled(false);
        check("clé Pexels valide acceptée", Pexels.validKey("AbCdEf0123456789AbCdEf0123456789AbCdEf0123456789AbCdEf01"));
        check("clé Pexels avec caractères spéciaux refusée", !Pexels.validKey("abc\r\nX-Evil: 1aaaaaaaaaaaaaaaaaaaa"));
        check("clé Pexels trop courte refusée", !Pexels.validKey("abc123"));
        java.util.List<Pexels.File> pf = new java.util.ArrayList<>();
        pf.add(new Pexels.File("https://videos.pexels.com/a.mp4", "video/mp4", 1920, 1080));
        pf.add(new Pexels.File("https://videos.pexels.com/b.mp4", "video/mp4", 3840, 2160));
        pf.add(new Pexels.File("http://videos.pexels.com/c.mp4", "video/mp4", 2560, 1440));
        pf.add(new Pexels.File("https://videos.pexels.com/d.mp4", "video/quicktime", 2560, 1440));
        check("Pexels : 4K choisie en mode 4K", Pexels.choose(pf, 2160, 720).height == 2160);
        check("Pexels : HD choisie en mode HD", Pexels.choose(pf, 1080, 720).height == 1080);
        check("Pexels : lien non chiffré ou format inconnu ignoré", Pexels.choose(pf, 1440, 1200) == null);
        check("Pexels : titre lisible tiré de l'adresse",
                "Aerial view of paris".equals(Pexels.titleFromUrl("https://www.pexels.com/video/aerial-view-of-paris-857195/", "x")));
        check("Pexels : une requête par ambiance", Pexels.COSY_QUERIES.length == CosyCatalog.NAMES.length);

        check("fonds vidéo : NASA SVS retiré des serveurs autorisés", !NetPolicy.allowed("https://svs.gsfc.nasa.gov/api/search/"));

        check("NASA retiré (photos Espace issues des sélections Commons)", !NetPolicy.allowed("https://images-api.nasa.gov/search?q=x"));
        check("https Commons autorisé", NetPolicy.allowed("https://commons.wikimedia.org/w/api.php"));
        check("https Wikimedia autorisé", NetPolicy.allowed("https://upload.wikimedia.org/a.jpg"));
        check("HA : adresse locale complétée", "http://192.168.1.20:8123".equals(HomeAssistant.normalizeUrl("192.168.1.20:8123"))
                && "http://homeassistant.local:8123".equals(HomeAssistant.normalizeUrl(" homeassistant.local:8123/ ")));
        check("HA : empreinte de certificat (SHA-256)", "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad".equals(HomeAssistant.fingerprint("abc".getBytes())));
        check("HA : certificat auto-signé jamais accepté hors du réseau local", HomeAssistant.localCertPin("https://maison.ui.nabu.casa") == null
                && HomeAssistant.localCertPin("http://192.168.1.20:8123") == null);
        check("HA : HTTPS distant accepté", "https://maison.ui.nabu.casa".equals(HomeAssistant.normalizeUrl("https://maison.ui.nabu.casa")));
        check("HA : jamais de jeton en clair sur Internet", HomeAssistant.normalizeUrl("http://exemple.com:8123") == null
                && HomeAssistant.normalizeUrl("http://8.8.8.8:8123") == null && HomeAssistant.normalizeUrl("http://172.32.0.1") == null);
        check("HA : adresses piégées refusées", HomeAssistant.normalizeUrl("http://user:pw@192.168.1.2") == null
                && HomeAssistant.normalizeUrl("http://192.168.1.2/api?x=1") == null && HomeAssistant.normalizeUrl("ftp://192.168.1.2") == null
                && HomeAssistant.normalizeUrl("javascript:alert(1)") == null);
        check("HA : jeton", HomeAssistant.validToken("eyJhbGciOiJIUzI1NiJ9.eyJpc3MiOiJ4In0.abc_DEF-123")
                && !HomeAssistant.validToken("court") && !HomeAssistant.validToken("eyJhbGciOiJIUzI1NiJ9\r\nX-Evil: 1"));
        check("HA : appareils en liste fermée (pas de serrure ni d'alarme)", HomeAssistant.validEntityId("light.salon")
                && HomeAssistant.validEntityId("scene.soiree_film") && !HomeAssistant.validEntityId("lock.porte")
                && !HomeAssistant.validEntityId("alarm_control_panel.maison") && !HomeAssistant.validEntityId("light.salon/../x"));
        HomeAssistant.Entity lamp = new HomeAssistant.Entity("light.salon", "Salon", "on", 60);
        check("HA : actions et états lisibles", "toggle".equals(HomeAssistant.service(lamp)) && "Allumée · 60 %".equals(HomeAssistant.label(lamp))
                && "turn_on".equals(HomeAssistant.service(new HomeAssistant.Entity("scene.film", "Film", "scening", -1)))
                && "Fermé".equals(HomeAssistant.label(new HomeAssistant.Entity("cover.volet", "Volet", "closed", -1))));
        // ---- Maison : niveau réglable, couleur, pièces
        HomeAssistant.Entity dimLamp = new HomeAssistant.Entity("light.salon", "Salon", "on", 60, 0xFFFF8800, "Salon", true);
        HomeAssistant.Entity plainLamp = new HomeAssistant.Entity("light.cave", "Cave", "on", -1, 0, "", false);
        HomeAssistant.Entity blind = new HomeAssistant.Entity("cover.volet", "Volet", "open", 40, 0, "Chambre", false);
        check("maison : seuls les appareils à niveau se règlent", HomeAssistant.adjustable(dimLamp) && !HomeAssistant.adjustable(plainLamp)
                && HomeAssistant.adjustable(blind) && !HomeAssistant.adjustable(new HomeAssistant.Entity("switch.prise", "Prise", "on", -1))
                && !HomeAssistant.adjustable(new HomeAssistant.Entity("light.x", "X", "unavailable", 50, 0, "", true)));
        String[] lr = HomeAssistant.levelRequest(dimLamp, 30), l0 = HomeAssistant.levelRequest(dimLamp, 0), cr = HomeAssistant.levelRequest(blind, 250);
        check("maison : réglage d'une lumière (0 = éteindre) et d'un volet (borné à 100)",
                "/api/services/light/turn_on".equals(lr[0]) && "{\"entity_id\":\"light.salon\",\"brightness_pct\":30}".equals(lr[1])
                && "/api/services/light/turn_off".equals(l0[0]) && "{\"entity_id\":\"light.salon\"}".equals(l0[1])
                && "/api/services/cover/set_cover_position".equals(cr[0]) && cr[1].endsWith("\"position\":100}"));
        check("maison : pas de réglage pour une prise ni pour un identifiant douteux",
                HomeAssistant.levelRequest(new HomeAssistant.Entity("switch.prise", "Prise", "on", -1), 50) == null);
        check("maison : blanc chaud ambré, blanc froid bleuté", ((HomeAssistant.kelvinColor(2200) >> 16) & 255) > (HomeAssistant.kelvinColor(2200) & 255) + 80
                && (HomeAssistant.kelvinColor(6500) & 255) > ((HomeAssistant.kelvinColor(6500) >> 16) & 255)
                && HomeAssistant.kelvinColor(100) == HomeAssistant.kelvinColor(2000));
        java.util.Map<String, String> areas = HomeAssistant.parseAreas("light.salon|Salon\nscene.film|\nlock.porte|Entrée\npas une ligne\ncover.volet|None\nswitch.prise| Cuisine \n");
        check("maison : pièces lues, appareils sans pièce ou non pilotables écartés", areas.size() == 2
                && "Salon".equals(areas.get("light.salon")) && "Cuisine".equals(areas.get("switch.prise")));
        check("maison : la demande des pièces est un JSON à une ligne, sans saut de ligne brut",
                HomeAssistant.AREA_BODY.startsWith("{\"template\":\"") && HomeAssistant.AREA_BODY.endsWith("\"}")
                && !HomeAssistant.AREA_BODY.contains("\n") && HomeAssistant.AREA_BODY.contains("\\n"));
        java.util.List<HomeAssistant.Entity> ents = java.util.Arrays.asList(lamp, new HomeAssistant.Entity("switch.prise", "Prise", "off", -1));
        check("HA : appareils choisis, sinon tous", HomeAssistant.shown(ents, new java.util.HashSet<String>(), 10).size() == 2
                && HomeAssistant.shown(ents, new java.util.HashSet<>(java.util.Arrays.asList("switch.prise")), 10).size() == 1);
        // chauffage : température voulue bornée et au pas, état lisible, marche/arrêt
        HomeAssistant.Entity thermo = new HomeAssistant.Entity("climate.salon", "Salon", "heat", -1, 0, "Salon", false);
        thermo.current = 19.5; thermo.target = 21; thermo.min = 7; thermo.max = 30; thermo.step = 0.5; thermo.action = "heating";
        String[] tReq = HomeAssistant.temperatureRequest(thermo, 21.74), tHigh = HomeAssistant.temperatureRequest(thermo, 80);
        check("HA chauffage : température voulue envoyée au pas, dans les bornes",
                tReq != null && "/api/services/climate/set_temperature".equals(tReq[0]) && tReq[1].equals("{\"entity_id\":\"climate.salon\",\"temperature\":21.5}")
                && tHigh[1].endsWith("\"temperature\":30.0}") && HomeAssistant.temperatureRequest(thermo, Double.NaN) == null
                && HomeAssistant.temperatureRequest(new HomeAssistant.Entity("light.x", "X", "on", 50), 20) == null);
        check("HA chauffage : réglable dans sa carte (pas par le geste des tuiles), allumé, éteint", !HomeAssistant.adjustable(thermo) && thermo.on() && thermo.thermostat()
                && "turn_off".equals(HomeAssistant.service(thermo)) && "°C".equals(HomeAssistant.climateUnit(thermo)));
        HomeAssistant.Entity thermoOff = new HomeAssistant.Entity("climate.chambre", "Chambre", "off", -1);
        check("HA chauffage éteint : OK le rallume ; sans consigne, pas de réglage", !thermoOff.on() && "turn_on".equals(HomeAssistant.service(thermoOff))
                && !HomeAssistant.adjustable(thermoOff) && HomeAssistant.validEntityId("climate.chambre"));
        HomeAssistant.Entity temp = new HomeAssistant.Entity("sensor.salon_temperature", "Température salon", "21.46", -1, 0, "Salon", false);
        temp.kind = "temperature"; temp.unit = "°C"; temp.value = 21.46;
        HomeAssistant.Entity hum = new HomeAssistant.Entity("sensor.salon_humidite", "Humidité salon", "48", -1, 0, "Salon", false);
        hum.kind = "humidity"; hum.unit = "%"; hum.value = 48;
        HomeAssistant.Entity tempNoRoom = new HomeAssistant.Entity("sensor.cpu", "Processeur", "52", -1);
        tempNoRoom.kind = "temperature"; tempNoRoom.unit = "°C"; tempNoRoom.value = 52;
        String n1 = HomeAssistant.number(21.46, "°C"), n2 = HomeAssistant.number(48, "%");
        check("HA capteurs : valeur arrondie au dixième, lue seulement", n1.equals("21,5 °C") && HomeAssistant.number(21.46, "°C", false).equals("21.5 °C") && n2.equals("48 %")
                && temp.readOnly() && !HomeAssistant.adjustable(temp) && HomeAssistant.service(temp) == null && !temp.on());
        thermo.presets = new String[]{"comfort", "eco", "away"};
        String[] pr = HomeAssistant.presetRequest(thermo, "eco");
        check("HA chauffage : préréglage du thermostat seulement, nom sûr", pr != null && "/api/services/climate/set_preset_mode".equals(pr[0])
                && pr[1].equals("{\"entity_id\":\"climate.salon\",\"preset_mode\":\"eco\"}")
                && HomeAssistant.presetRequest(thermo, "boost") == null && HomeAssistant.presetRequest(thermo, "eco\",\"x\":\"1") == null
                && "Éco".equals(HomeAssistant.presetName("eco")) && "Hors-gel".equals(HomeAssistant.presetName("frost_protection"))
                && "Vacances longues".equals(HomeAssistant.presetName("vacances_longues")));
        check("HA pièce : température du chauffage, sinon du thermomètre", HomeAssistant.roomTemp(java.util.Arrays.asList(temp, thermo)) == 19.5
                && HomeAssistant.roomTemp(java.util.Arrays.asList(hum, temp)) == 21.46 && Double.isNaN(HomeAssistant.roomTemp(java.util.Arrays.asList(hum))));
        HomeAssistant.Entity boiler = new HomeAssistant.Entity("climate.chaudiere", "Chaudière", "heat", -1, 0, "Cave", false);
        boiler.current = 61; boiler.min = 30; boiler.max = 80;
        HomeAssistant.Entity nas = new HomeAssistant.Entity("sensor.nas", "NAS", "61", -1, 0, "Bureau", false);
        nas.kind = "temperature"; nas.unit = "°C"; nas.value = 61;
        HomeAssistant.Entity warm = new HomeAssistant.Entity("sensor.box", "Box", "31", -1);
        warm.kind = "temperature"; warm.unit = "°C"; warm.value = 31;
        HomeAssistant.Entity us = new HomeAssistant.Entity("climate.us", "Salon", "heat", -1);
        us.current = 68; us.min = 45; us.max = 95;
        check("HA maison : ni processeur, ni chaudière, ni appareil hors d'une pièce ; Fahrenheit accepté",
                HomeAssistant.houseTemp(java.util.Arrays.asList(tempNoRoom, nas, boiler, warm, temp)) == 21.46
                && Double.isNaN(HomeAssistant.houseTemp(java.util.Arrays.asList(tempNoRoom, nas, boiler, warm)))
                && Double.isNaN(HomeAssistant.roomTemp(java.util.Arrays.asList(nas)))
                && HomeAssistant.houseTemp(java.util.Arrays.asList(temp, us)) == 68);
        HomeAssistant.Entity lampOn = new HomeAssistant.Entity("light.salon", "Salon", "on", 70), lampOff = new HomeAssistant.Entity("light.cuisine", "Cuisine", "off", -1);
        String[] offAll = HomeAssistant.lightsOffRequest(null), offRoom = HomeAssistant.lightsOffRequest(java.util.Arrays.asList(lampOn, lampOff, thermo));
        check("HA tout éteindre : toute la maison, ou seulement les lumières allumées d'une liste",
                offAll[1].equals("{\"entity_id\":\"all\"}") && offRoom[1].equals("{\"entity_id\":[\"light.salon\"]}")
                && HomeAssistant.lightsOffRequest(java.util.Arrays.asList(lampOff)) == null);
        HomeAssistant.Entity bulb = new HomeAssistant.Entity("light.plafonnier", "Plafonnier", "on", 70);
        check("HA lumière : sans blancs ni couleurs annoncés, rien d'autre que l'intensité", HomeAssistant.kelvinRequest(bulb, 2700) == null && HomeAssistant.colorRequest(bulb, 0xFF0000) == null);
        bulb.whites = true; bulb.colors = true; bulb.minK = 2700; bulb.maxK = 5000;
        check("HA lumière : blanc borné à ce qu'elle sait faire, couleur en rvb",
                HomeAssistant.kelvinRequest(bulb, 2200)[1].equals("{\"entity_id\":\"light.plafonnier\",\"color_temp_kelvin\":2700}")
                && HomeAssistant.kelvinRequest(bulb, 6000)[1].endsWith(":5000}")
                && HomeAssistant.colorRequest(bulb, 0xA47BFF)[1].equals("{\"entity_id\":\"light.plafonnier\",\"rgb_color\":[164,123,255]}")
                && HomeAssistant.colorRequest(thermo, 0xFF0000) == null);
        // page Maison sur un écran : ta maison (chauffage + 7 tuiles) en 4 colonnes sur 2 rangées, sans tuile seule
        GridFit.Layout g7 = GridFit.choose(7, 1, 1696, 550, 24, 150, 250, 0.55f);
        GridFit.Layout g3 = GridFit.choose(3, 1, 1696, 550, 24, 150, 250, 0.55f);
        GridFit.Layout g5 = GridFit.choose(5, 0, 1696, 550, 24, 150, 250, 0.55f);
        GridFit.Layout g40 = GridFit.choose(40, 0, 1696, 550, 24, 150, 250, 0.55f);
        check("Maison : tout tient sur un écran, sans tuile seule sur sa rangée",
                g7.fits && g7.cols == 4 && g7.rows == 2 && g7.height(24, 1) <= 550
                && g3.fits && g3.cols == 3 && g3.rows == 1
                && g5.fits && (5 - (g5.rows - 1) * g5.cols) != 1 && g5.height(24, 0) <= 550
                && !g40.fits && g40.th >= 150);
        // temps d'écran : compté par jour, remis à zéro le lendemain
        String st = ScreenTime.add("", "20261129", 1);
        for (int i = 0; i < 59; i++) st = ScreenTime.add(st, "20261129", 1);
        check("temps d'écran : minutes du jour, nouveau jour à zéro, limite atteinte",
                ScreenTime.used(st, "20261129") == 60 && ScreenTime.used(st, "20261130") == 0
                && ScreenTime.over(60, 60) && !ScreenTime.over(0, 500) && ScreenTime.left(90, 60) == 30
                && ScreenTime.left(0, 999) == Integer.MAX_VALUE && ScreenTime.used("abc", "20261129") == 0
                && ScreenTime.next(0) == 30 && ScreenTime.next(180) == 0 && "1 h 30".equals(ScreenTime.label(90)) && "45 min".equals(ScreenTime.label(45)));
        // alertes de la maison : seulement les capteurs qui comptent, seulement au changement
        check("alertes : porte, fuite, fumée, sonnette ; le reste ignoré",
                AlertPolicy.DOOR.equals(AlertPolicy.kind("binary_sensor.porte_entree", "door", "Porte d'entrée"))
                && AlertPolicy.LEAK.equals(AlertPolicy.kind("binary_sensor.fuite_cuisine", "moisture", "Fuite cuisine"))
                && AlertPolicy.DANGER.equals(AlertPolicy.kind("binary_sensor.detecteur", "smoke", "Détecteur"))
                && AlertPolicy.BELL.equals(AlertPolicy.kind("event.sonnette", "doorbell", "Sonnette"))
                && AlertPolicy.BELL.equals(AlertPolicy.kind("binary_sensor.carillon", "", "Sonnette du portail"))
                && AlertPolicy.kind("binary_sensor.mouvement", "motion", "Mouvement salon") == null
                && AlertPolicy.kind("light.salon", "door", "x") == null && !AlertPolicy.validId("binary_sensor.x'];{{"));
        check("alertes : à l'ouverture seulement, jamais à la première lecture ni au retour d'une panne",
                AlertPolicy.fires("binary_sensor.porte", AlertPolicy.DOOR, "off", "on")
                && !AlertPolicy.fires("binary_sensor.porte", AlertPolicy.DOOR, "on", "off")
                && !AlertPolicy.fires("binary_sensor.porte", AlertPolicy.DOOR, null, "on")
                && !AlertPolicy.fires("binary_sensor.porte", AlertPolicy.DOOR, "unavailable", "on")
                && AlertPolicy.fires("event.sonnette", AlertPolicy.BELL, "2026-11-29T20:00:00", "2026-11-29T21:12:03")
                && !AlertPolicy.fires("event.sonnette", AlertPolicy.BELL, "2026-11-29T20:00:00", "2026-11-29T20:00:00"));
        // À l'affiche : envies traduites en filtres TMDB (genres films ≠ séries)
        check("À l'affiche : envies → genres, durée, note ; sans équivalent séries, films seulement",
                RecoMoods.query("rire", "movie").contains("with_genres=35") && RecoMoods.query("action", "tv").contains("with_genres=10759")
                && RecoMoods.query("frissons", "movie").contains("27%7C53") && RecoMoods.query("horreur", "tv") == null
                && RecoMoods.types("horreur", "").equals(java.util.Arrays.asList("movie")) && RecoMoods.types("rire", "").size() == 2
                && RecoMoods.query("court", "movie").contains("with_runtime.lte=100") && "".equals(RecoMoods.query("", "tv"))
                && RecoMoods.query("inconnue", "movie").isEmpty() && !RecoMoods.valid("x") && RecoMoods.valid("famille")
                && RecoMoods.NAMES.length == RecoMoods.ALL.length && RecoMoods.NAMES[6].equals(RecoMoods.ALL[6][1]) && RecoMoods.NAMES[12].equals(RecoMoods.ALL[12][1]));
        java.util.List<RecoLists.Item> ml = RecoLists.toggle(new java.util.ArrayList<RecoLists.Item>(), new RecoLists.Item("movie:603", "Matrix\tX", "/abc.jpg", "1999", ""));
        ml = RecoLists.toggle(ml, new RecoLists.Item("tv:1399", "Game of Thrones", "/b.jpg", "2011", "com.netflix.ninja"));
        java.util.List<RecoLists.Item> back = RecoLists.parse(RecoLists.serialize(ml));
        check("À l'affiche : Ma liste relue telle quelle, le plus récent d'abord, sans caractères de séparation",
                back.size() == 2 && "tv:1399".equals(back.get(0).id) && "MatrixX".equals(back.get(1).name) && "/abc.jpg".equals(back.get(1).poster)
                && RecoLists.contains(back, "movie:603") && RecoLists.toggle(back, back.get(1)).size() == 1
                && RecoLists.parse("film:1\tx\t/a\t2000").isEmpty() && RecoLists.parse("movie:5\tx\tjavascript:x\t2000").get(0).poster.isEmpty());
        check("À l'affiche : arrivée sur une nouvelle appli repérée",
                RecoLists.arrived("com.a", java.util.Arrays.asList("com.a", "com.b")).equals(java.util.Arrays.asList("com.b"))
                && RecoLists.arrived("·", java.util.Arrays.asList("com.a")).size() == 1 && RecoLists.arrived("com.a", java.util.Arrays.asList("com.a")).isEmpty()
                && RecoLists.parseSet("movie:1,bad,tv:2").size() == 2);
        RecoQuery.Ask m1 = RecoQuery.parse("trouve-moi une comédie courte", TmdbPolicy.PROVIDERS), m2 = RecoQuery.parse("Ciné-Match", TmdbPolicy.PROVIDERS),
                m3 = RecoQuery.parse("surprends-moi", TmdbPolicy.PROVIDERS), m4 = RecoQuery.parse("propose-moi une série courte", TmdbPolicy.PROVIDERS);
        check("voix : « trouve-moi une comédie », « Ciné-Match », « surprends-moi » ouvrent Ciné-Match réglé",
                m1 != null && m1.match && "rire".equals(m1.mood) && m2 != null && m2.match && m3 != null && m3.match && "surprise".equals(m3.mood)
                && m4 != null && m4.match && "tv".equals(m4.type) && "court".equals(m4.mood)
                && !RecoQuery.parse("un film comme Inception", TmdbPolicy.PROVIDERS).match && !RecoQuery.parse("une comédie sur Netflix", TmdbPolicy.PROVIDERS).match);
        long fnow = 1_800_000_000_000L;
        String feedRaw = Feed.add("", new Feed.Item(fnow - 1000, Feed.SEASON, "Nouvelle saison de Lupin", "sur Netflix", "reco:tv:96677"), fnow);
        feedRaw = Feed.add(feedRaw, new Feed.Item(fnow - 500, Feed.HOUSE, "Fenêtre\touverte", "Salon\n", "home"), fnow);
        feedRaw = Feed.add(feedRaw, new Feed.Item(fnow, Feed.SEASON, "Nouvelle saison de Lupin", "sur Netflix", "reco:tv:96677"), fnow);
        java.util.List<Feed.Item> fl = Feed.parse(feedRaw, fnow);
        check("fil de Lumen : le plus récent d'abord, pas de doublon dans la journée, champs nettoyés",
                fl.size() == 2 && fl.get(0).title.equals("Nouvelle saison de Lupin") && fl.get(1).title.equals("Fenêtre ouverte") && fl.get(1).text.equals("Salon"));
        check("fil de Lumen : une semaine au plus, 20 au plus, retirer, non lus",
                Feed.parse(feedRaw, fnow + Feed.WEEK + 10).isEmpty() && Feed.parse(Feed.remove(feedRaw, fnow, fnow), fnow).isEmpty() == false
                && Feed.remove(feedRaw, -1, fnow).isEmpty() && Feed.unread(feedRaw, fnow - 600, fnow) == 2 && Feed.unread(feedRaw, fnow, fnow) == 0
                && Feed.parse("x\ty\n12\tz", fnow).isEmpty());
        String feedMany = "";
        for (int i = 0; i < 30; i++) feedMany = Feed.add(feedMany, new Feed.Item(fnow - i * 60_000L, Feed.LIST, "t" + i, "", ""), fnow);
        check("fil de Lumen : 20 nouvelles au plus", Feed.parse(feedMany, fnow).size() == Feed.MAX);
        check("volet : ordre selon l'heure", "matin".equals(Feed.moment(8)) && "soir".equals(Feed.moment(20)) && "nuit".equals(Feed.moment(23))
                && "nuit".equals(Feed.moment(1)) && "jour".equals(Feed.moment(14)));
        // vidéos de fond : définition selon la puce vidéo de la TV
        check("décodeurs logiciels reconnus", VideoPolicy.softwareCodec("OMX.google.vp9.decoder") && VideoPolicy.softwareCodec("c2.android.vp9.decoder")
                && VideoPolicy.softwareCodec(null) && !VideoPolicy.softwareCodec("OMX.amlogic.vp9.decoder.awesome") && !VideoPolicy.softwareCodec("c2.mtk.vp9.decoder"));
        check("VP9 sans puce : 720p", VideoPolicy.vp9Target(false, 0) == 720 && VideoPolicy.vp9Target(true, 0) == 720);
        check("VP9 avec puce : 1080p, 4K si la puce suit", VideoPolicy.vp9Target(false, 2160) == 1080 && VideoPolicy.vp9Target(true, 2160) == 2160
                && VideoPolicy.vp9Target(true, 1080) == 1080 && VideoPolicy.vp9Target(false, 720) == 720);
        java.util.Map<String, Integer> seas = SeasonPolicy.parse("1399=8;x;66732=4;bad=zz");
        check("nouvelle saison : saisons connues enregistrées, alerte seulement pour une saison qui vient d'arriver",
                seas.size() == 2 && seas.get("1399") == 8 && SeasonPolicy.parse(SeasonPolicy.serialize(seas)).equals(seas)
                && SeasonPolicy.isNew(8, 9, 9, 3) && !SeasonPolicy.isNew(null, 9, 9, 3) && !SeasonPolicy.isNew(9, 9, 9, 3)
                && !SeasonPolicy.isNew(8, 9, 9, 200) && !SeasonPolicy.isNew(8, 9, 8, 3) && !SeasonPolicy.isNew(8, 9, 9, -1));
        RecoQuery.Ask q1 = RecoQuery.parse("une comédie sur Netflix", TmdbPolicy.PROVIDERS);
        RecoQuery.Ask q2 = RecoQuery.parse("un film comme Inception", TmdbPolicy.PROVIDERS);
        RecoQuery.Ask q3 = RecoQuery.parse("des séries policières sur prime", TmdbPolicy.PROVIDERS);
        RecoQuery.Ask q4 = RecoQuery.parse("Films d'horreur", TmdbPolicy.PROVIDERS);
        check("recherche : phrases de films et séries comprises (envie, type, appli, « comme … »)",
                q1 != null && "rire".equals(q1.mood) && "com.netflix.ninja".equals(q1.provider) && q1.type.isEmpty()
                && q2 != null && "movie".equals(q2.type) && "inception".equals(q2.like)
                && q3 != null && "tv".equals(q3.type) && "policier".equals(q3.mood) && "com.amazon.amazonvideo.livingroom".equals(q3.provider)
                && q4 != null && "movie".equals(q4.type) && "horreur".equals(q4.mood)
                && RecoQuery.parse("netflix", TmdbPolicy.PROVIDERS) == null && RecoQuery.parse("plex", TmdbPolicy.PROVIDERS) == null
                && RecoQuery.parse("lumière salon", TmdbPolicy.PROVIDERS) == null
                && RecoMoods.query("enfants", "movie").contains("certification=U") && !RecoMoods.query("enfants", "tv").contains("certification"));
        // goûts appris : un « oui » fait monter ce qui lui ressemble, un « non » le fait baisser
        TasteModel tm = new TasteModel();
        TasteModel.Traits heist = new TasteModel.Traits(); heist.keys.add("g:80"); heist.keys.add("k:10051"); heist.keys.add("d:2000"); heist.rating = 7.5;
        TasteModel.Traits heist2 = new TasteModel.Traits(); heist2.keys.add("g:80"); heist2.keys.add("k:10051"); heist2.keys.add("d:2010"); heist2.rating = 7.0;
        TasteModel.Traits romcom = new TasteModel.Traits(); romcom.keys.add("g:35"); romcom.keys.add("g:10749"); romcom.keys.add("d:2010"); romcom.rating = 7.0;
        double before = tm.score(heist2);
        tm.like(heist);
        tm.nope(romcom);
        double after = tm.score(heist2);
        TasteModel back2 = TasteModel.parse(tm.serialize());
        check("goûts : « oui » rapproche, « non » éloigne, relus à l'identique",
                after > before && tm.score(romcom) < tm.score(heist2) && tm.weight("k:10051") > 0 && tm.weight("g:35") < 0
                && Math.abs(back2.score(heist2) - after) < 0.05 && back2.votes == 2 && "80".equals(tm.topGenres(1).get(0))
                && TasteModel.parse("x|g:35=abc;zz=1;g:28=99").weight("g:28") == 6 && TasteModel.parse(null).votes == 0
                && "d:1990".equals(TasteModel.decade("1994")) && "r:long".equals(TasteModel.runtime(150, true)) && "p:pepite".equals(TasteModel.popularity(10, 7.8)));
        java.util.Random rr = new java.util.Random(1);
        int bestHits = 0;
        for (int i = 0; i < 200; i++) if (TasteModel.pick(java.util.Arrays.asList(0.1, 2.0, 0.5, 0.3, 1.0, 0.2), rr) == 1) bestHits++;
        check("goûts : le meilleur titre la plupart du temps, un peu d'exploration", bestHits > 130 && bestHits < 195
                && TasteModel.pick(new java.util.ArrayList<Double>(), rr) == -1);
        check("goûts : l'hésitation compte (oui immédiat plus fort, non hésitant plus faible)",
                TasteModel.hesitation(true, 1000) > 1 && TasteModel.hesitation(true, 20000) < 1 && TasteModel.hesitation(true, 5000) == 1
                && TasteModel.hesitation(false, 15000) < TasteModel.hesitation(false, 4000) && TasteModel.hesitation(false, 0) == 1);
        TasteModel seenM = new TasteModel(), likeM = new TasteModel();
        seenM.rate(heist, TasteModel.LOVED);
        likeM.like(heist);
        TasteModel trM = new TasteModel();
        trM.rate(heist, TasteModel.TRAILER);
        check("goûts : un déjà-vu adoré compte plus qu'un oui ; une bande-annonce n'est pas un vote",
                seenM.weight("g:80") > likeM.weight("g:80") && trM.votes == 0 && trM.weight("g:80") > 0 && seenM.votes == 1);
        TasteModel why = new TasteModel();
        TasteModel.Traits nolan = new TasteModel.Traits();
        nolan.keys.add("g:878"); nolan.keys.add("m:525"); nolan.keys.add("k:4379"); nolan.keys.add("d:2010"); nolan.keys.add("l:en");
        nolan.names.put("g:878", "Science-Fiction"); nolan.names.put("m:525", "Christopher Nolan");
        check("goûts : pas de « parce que » tant que Lumen te connaît peu", why.reasons(nolan, 3).isEmpty());
        for (int i = 0; i < 6; i++) why.like(nolan);
        java.util.List<String> rs = why.reasons(nolan, 3);
        check("goûts : « parce que tu aimes » montre des traits nommés (pas les mots-clés anglais ni l'anglais)",
                rs.contains("g:878") && rs.contains("m:525") && !rs.contains("k:4379") && !rs.contains("l:en") && rs.size() <= 3);
        TasteModel sum = new TasteModel();
        for (int i = 0; i < 5; i++) { sum.like(heist); sum.nope(romcom); }
        check("goûts : le moment de la journée (semaine, soir, week-end)", "w".equals(TasteModel.context(7, 10)) && "w".equals(TasteModel.context(6, 20))
                && "s".equals(TasteModel.context(3, 21)) && "j".equals(TasteModel.context(3, 10)) && "w".equals(TasteModel.context(1, 15)) && "s".equals(TasteModel.context(1, 22)));
        TasteModel ctxM = new TasteModel();
        TasteModel.Traits shortEp = new TasteModel.Traits(); shortEp.keys.add("r:court"); shortEp.keys.add("t:tv"); shortEp.keys.add("k:1");
        for (int i = 0; i < 4; i++) ctxM.like(TasteModel.withContext(shortEp, "s"));
        check("goûts : appris selon le moment (court en semaine), sans dupliquer les mots-clés",
                ctxM.weight("r:court@s") > 0 && ctxM.weight("k:1@s") == 0 && ctxM.weight("r:court@w") == 0
                && ctxM.score(TasteModel.withContext(shortEp, "s")) > ctxM.score(TasteModel.withContext(shortEp, "w")));
        TasteModel ctxBack = TasteModel.parse(ctxM.serialize());
        check("goûts : traits du moment enregistrés", Math.abs(ctxBack.weight("r:court@s") - ctxM.weight("r:court@s")) < 0.01);
        TasteModel dec = new TasteModel();
        dec.like(heist);
        double decBefore = dec.weight("g:80");
        for (int i = 0; i < 50; i++) dec.like(romcom);
        check("goûts : les anciens votes s'estompent doucement", dec.weight("g:80") < decBefore && dec.weight("g:80") > decBefore * 0.7);
        TasteModel nm = new TasteModel();
        for (int i = 0; i < 6; i++) nm.like(nolan);
        TasteModel nmBack = TasteModel.parse(nm.serialize());
        check("goûts : noms gardés (Mes goûts), réalisateur dans le résumé", "Christopher Nolan".equals(nmBack.name("m:525"))
                && nmBack.summary(true, 6).contains("m:525") && nmBack.top("m:", 2).contains("525"));
        nmBack.forget("m:525");
        check("goûts : oublier un goût", nmBack.weight("m:525") == 0 && nmBack.name("m:525") == null);
        TasteModel ma = new TasteModel(), mb = new TasteModel();
        for (int i = 0; i < 5; i++) { ma.like(heist); mb.like(romcom); mb.nope(heist); }
        TasteModel.Traits both = new TasteModel.Traits(); both.keys.add("d:2010"); both.rating = 7;
        check("goûts à deux : un titre détesté par l'un passe après un titre neutre pour les deux",
                TasteModel.together(ma, mb, heist) < TasteModel.together(ma, mb, both));
        TasteModel inj = TasteModel.parse("3|g:35=1.00|g:35=Com;die=x|y");
        check("goûts : noms enregistrés sans caractères dangereux", inj.weight("g:35") == 1.0);
        check("goûts : résumé « tu aimes » / « moins », genres et époques, jamais film ou série",
                sum.summary(true, 4).contains("g:80") && sum.summary(false, 3).contains("g:35") && !sum.summary(true, 9).contains("k:10051")
                && !sum.summary(true, 9).contains("t:movie"));
        java.util.List<HomeAssistant.Entity> heat = java.util.Arrays.asList(thermo, temp, hum, tempNoRoom);
        check("HA capteurs : sans choix, seulement les thermomètres des pièces ; choisis, tous",
                HomeAssistant.shown(heat, new java.util.HashSet<String>(), 10).size() == 2
                && HomeAssistant.shown(heat, new java.util.HashSet<>(java.util.Arrays.asList("sensor.salon_humidite", "sensor.cpu")), 10).size() == 2);
        HomeAssistant.Entity salonGroup = new HomeAssistant.Entity("light.groupe_salon", "Salon", "on", 60, 0, "", true, true);
        java.util.List<HomeAssistant.Entity> house = java.util.Arrays.asList(salonGroup, lamp,
                new HomeAssistant.Entity("light.lumiere_10", "Lumière 10", "off", -1), new HomeAssistant.Entity("switch.prise", "Prise", "off", -1));
        java.util.Set<String> none = new java.util.HashSet<String>(), picked = new java.util.HashSet<>(java.util.Arrays.asList("light.lumiere_10"));
        check("HA : avec des groupes de lumières, les ampoules une à une sont masquées (sauf demande ou choix sur le téléphone)",
                HomeAssistant.shown(house, none, 10).size() == 2 && HomeAssistant.shown(house, none, 10).get(0) == salonGroup
                && HomeAssistant.hiddenBulbs(house, none) == 2 && HomeAssistant.shown(house, none, 10, true).size() == 4
                && HomeAssistant.shown(house, picked, 10).size() == 1 && HomeAssistant.hiddenBulbs(house, picked) == 0
                && HomeAssistant.hiddenBulbs(ents, none) == 0);
        java.util.Map<String, String> where = new java.util.HashMap<>();
        where.put("light.plan_de_travail", "Cuisine"); where.put("light.evier", "Cuisine"); where.put("light.couloir", "Entrée");
        check("HA : un groupe sans pièce prend celle de ses ampoules, sinon la pièce qui porte son nom",
                "Cuisine".equals(HomeAssistant.groupArea("Bas", java.util.Arrays.asList("light.plan_de_travail", "light.couloir", "light.evier"), where))
                && "Entrée".equals(HomeAssistant.groupArea("entrée", new java.util.ArrayList<String>(), where))
                && HomeAssistant.groupArea("Garage", java.util.Arrays.asList("light.inconnue"), where).isEmpty()
                && HomeAssistant.groupArea("Garage", new java.util.ArrayList<String>(), null).isEmpty());
        java.util.List<HomeAssistant.Entity> rooms = java.util.Arrays.asList(
                new HomeAssistant.Entity("light.groupe_salon", "Salon", "on", 60, 0, "Salon", true, true),
                new HomeAssistant.Entity("light.canape", "Canapé", "on", 60, 0, "Salon", true),
                new HomeAssistant.Entity("light.tele", "Télé", "off", 60, 0, "Salon", true),
                new HomeAssistant.Entity("light.toilette", "toilette", "on", -1, 0, "toilette", false));
        check("HA : chaque pièce montre ses appareils (une pièce sans groupe garde ses ampoules), lumières allumées sans doublon",
                HomeAssistant.inRoom(rooms, "Salon").size() == 3 && HomeAssistant.shown(HomeAssistant.inRoom(rooms, "Salon"), none, 10).size() == 1
                && HomeAssistant.shown(HomeAssistant.inRoom(rooms, "toilette"), none, 10).size() == 1
                && HomeAssistant.lightsOn(rooms) == 2 && HomeAssistant.lightsOn(java.util.Arrays.asList(salonGroup)) == 1);
        try {
            String chunked = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n4\r\n[{\"a\r\n3\r\n\":1\r\n2\r\n}]\r\n0\r\n\r\n";
            String plain = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\n[]";
            check("HA : réponses HTTP lues (chunked et longueur)", "[{\"a\":1}]".equals(HomeAssistant.parseHttpResponse(new java.io.ByteArrayInputStream(chunked.getBytes("UTF-8"))))
                    && "[]".equals(HomeAssistant.parseHttpResponse(new java.io.ByteArrayInputStream(plain.getBytes("UTF-8")))));
            boolean refused = false;
            try { HomeAssistant.parseHttpResponse(new java.io.ByteArrayInputStream("HTTP/1.1 302 Found\r\nLocation: http://ailleurs\r\n\r\n".getBytes("UTF-8"))); }
            catch (java.io.IOException e) { refused = true; }
            check("HA : redirection jamais suivie", refused);
        } catch (Exception e) { check("HA : réponses HTTP lues", false); }
        try {
            check("signature : HMAC-SHA256 (RFC 4231, cas 2)", "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843"
                    .equals(Signer.hmacHex("Jefe".getBytes("UTF-8"), "what do ya want for nothing?")));
            Signer sg = new Signer("cle-de-test");
            String msg = Signer.httpMessage("POST", "/api/key?k=up", 1, Signer.sha256Hex(new byte[0]));
            String sig = Signer.hmacHex("cle-de-test".getBytes("UTF-8"), msg);
            check("signature : requête juste acceptée", sg.verify(1, msg, sig));
            check("signature : rejeu refusé", !sg.verify(1, msg, sig));
            String msg2 = Signer.httpMessage("POST", "/api/key?k=down", 2, Signer.sha256Hex(new byte[0]));
            check("signature : requête modifiée refusée", !sg.verify(2, msg2, sig));
            check("signature : mauvaise clé refusée", !sg.verify(3, msg, Signer.hmacHex("autre".getBytes("UTF-8"), msg)));
            check("signature : SHA-256", "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855".equals(Signer.sha256Hex(new byte[0])));
        } catch (Exception e) { check("signature", false); }
        try {
            check("WebSocket : clé d'acceptation (exemple de la RFC 6455)", "s3pPLMBiTxaQ9kYGzzhZRbK+xOo=".equals(WsFrames.accept("dGhlIHNhbXBsZSBub25jZQ==")));
            check("WebSocket : clé du navigateur vérifiée", WsFrames.validKey("dGhlIHNhbXBsZSBub25jZQ==") && !WsFrames.validKey("x\r\nEvil: 1") && !WsFrames.validKey(null));
            // trame masquée « k up » (comme l'envoie le navigateur)
            byte[] msg = "k up".getBytes("UTF-8"), mask = {1, 2, 3, 4};
            byte[] fr = new byte[2 + 4 + msg.length];
            fr[0] = (byte) 0x81; fr[1] = (byte) (0x80 | msg.length);
            System.arraycopy(mask, 0, fr, 2, 4);
            for (int i = 0; i < msg.length; i++) fr[6 + i] = (byte) (msg[i] ^ mask[i & 3]);
            Object[] got = WsFrames.read(new java.io.ByteArrayInputStream(fr));
            check("WebSocket : trame masquée lue", (Integer) got[0] == WsFrames.TEXT && "k up".equals(new String((byte[]) got[1], "UTF-8")));
            boolean refused = false;
            try { WsFrames.read(new java.io.ByteArrayInputStream(new byte[]{(byte) 0x81, 4, 'k', ' ', 'u', 'p'})); } catch (java.io.IOException e) { refused = true; }
            check("WebSocket : trame non masquée refusée", refused);
            byte[] out = WsFrames.frame(WsFrames.TEXT, "ok".getBytes("UTF-8"));
            check("WebSocket : trame de la TV", out.length == 4 && (out[0] & 255) == 0x81 && out[1] == 2);
        } catch (Exception e) { check("WebSocket", false); }
        check("TMDB : clés acceptées", TmdbPolicy.validKey("0123456789abcdef0123456789abcdef")
                && TmdbPolicy.validKey("eyJhbGciOiJIUzI1NiJ9.eyJhdWQiOiIxMjM0NTY3ODkwYWJjZGVmIn0.abcdefghijklmnopqrstu-_")
                && !TmdbPolicy.validKey("abc") && !TmdbPolicy.validKey("0123456789abcdef0123456789abcdeG")
                && !TmdbPolicy.validKey("eyJ" + "a".repeat(80) + "\r\nX: y"));
        check("TMDB : clé v3 dans l'adresse, jeton v4 jamais dans l'adresse",
                TmdbPolicy.url("/trending/all/week", "0123456789abcdef0123456789abcdef").endsWith("&api_key=0123456789abcdef0123456789abcdef")
                && !TmdbPolicy.url("/x", "eyJabc").contains("eyJ") && TmdbPolicy.url("/x?a=1", "k").contains("?a=1&language=fr-FR"));
        check("TMDB : hôtes fermés sans clé", !NetPolicy.allowed("https://api.themoviedb.org/3/trending/all/week"));
        check("TMDB : mes applis seulement", TmdbPolicy.installed(new java.util.HashSet<>(java.util.Arrays.asList("com.netflix.ninja", "com.x"))).size() == 1
                && "Netflix".equals(TmdbPolicy.byProviderId(8)[2]));
        check("recherche : début de mot et initiales", SmartSearch.score("YouTube Music", "mus") > 0 && SmartSearch.score("YouTube Music", "ytm") > 0);
        check("recherche : fautes de frappe tolérées", SmartSearch.score("Netflix", "netflx") > 0 && SmartSearch.score("Disney+", "disnay") > 0
                && SmartSearch.score("Netflix", "zzz") == 0);
        check("recherche : classement (exact > début > milieu > faute)", SmartSearch.score("Plex", "plex") > SmartSearch.score("Plexamp", "plex")
                && SmartSearch.score("Prime Video", "prime") > SmartSearch.score("Amazon Prime Video", "prime")
                && SmartSearch.score("Netflix", "net") > SmartSearch.score("Netflix", "netflx"));
        check("recherche : + = plus", SmartSearch.score("CANAL+", "canal plus") >= 900 && SmartSearch.score("Disney+", "disney") > 0);
        java.util.List<String> labels = java.util.Arrays.asList("Netflix", "Plex", "CANAL+", "Prime Video");
        Object[] at = SmartSearch.appAndTitle("plex Dune", labels);
        check("recherche : « plex Dune » → Dune dans Plex", at != null && (Integer) at[0] == 1 && "Dune".equals(at[1]));
        Object[] at2 = SmartSearch.appAndTitle("canal+ Ligue 1", labels);
        Object[] at3 = SmartSearch.appAndTitle("prime video The Boys", labels);
        check("recherche : nom d'appli composé", at2 != null && "Ligue 1".equals(at2[1]) && at3 != null && "The Boys".equals(at3[1]));
        check("recherche : pas d'appli devant le titre", SmartSearch.appAndTitle("dune", labels) == null && SmartSearch.appAndTitle("netflix", labels) == null);
        check("recherche : réglages trouvés sans accents", !SettingsIndex.search("veille", 6).isEmpty()
                && SettingsIndex.search("stockage", 6).get(0).page == SettingsIndex.STORAGE
                && !SettingsIndex.search("ecran de nuit", 6).isEmpty() && SettingsIndex.search("x", 6).isEmpty()
                && SettingsIndex.search("zzzz", 6).isEmpty());
        check("recherche : au plus N réglages", SettingsIndex.search("ve", 3).size() <= 3);

        // ---- touches de la télécommande à relier
        check("télécommande : Guide, Info, couleurs, chiffres et boutons d'appli se relient",
                "k172".equals(RemoteKeys.id(172, 0)) && RemoteKeys.id(165, 0) != null && RemoteKeys.id(183, 0) != null
                && RemoteKeys.id(7, 0) != null && RemoteKeys.id(176, 0) != null && RemoteKeys.id(289, 0) != null);
        boolean kept = true;
        // flèches, OK, Retour, Accueil, volume, alimentation, Menu, recherche, lecture, micro : jamais proposées
        for (int c : new int[]{3, 4, 19, 20, 21, 22, 23, 24, 25, 26, 66, 82, 84, 85, 86, 87, 88, 89, 90, 126, 127, 164, 219, 231, 29, 54, 62, 67, 111})
            kept &= RemoteKeys.id(c, 0) == null;
        check("télécommande : navigation, volume, lecture et clavier gardent leur rôle", kept);
        check("télécommande TCL : ⚙ (83), Netflix (4062), YouTube (4065), Prime Video (4099), Apple TV (4160) reconnus",
                "k83".equals(RemoteKeys.id(83, 0)) && "k4062".equals(RemoteKeys.id(4062, 242)) && "k4065".equals(RemoteKeys.id(4065, 245))
                && "k4099".equals(RemoteKeys.id(4099, 752)) && "k4160".equals(RemoteKeys.id(4160, 652))
                && RemoteKeys.settingsKey("k83") && RemoteKeys.settingsKey("k176") && RemoteKeys.settingsKey("s561")
                && "com.netflix.ninja".equals(RemoteKeys.appButton("k4062")) && "com.amazon.amazonvideo.livingroom".equals(RemoteKeys.appButton("k4099"))
                && "com.google.android.youtube.tv".equals(RemoteKeys.appButton("k4065")) && "com.netflix.ninja".equals(RemoteKeys.appButton("s566", "TCL"))
                && RemoteKeys.appButton("k172") == null && RemoteKeys.validId("k4099"));
        // toutes marques : boutons qui partagent un code (Sony 196) distingués par le code matériel
        java.util.Map<String, String> old = new java.util.HashMap<>();
        old.put("k191", RemoteKeys.APP_PREFIX + "com.netflix.ninja/.Main");
        check("télécommande : boutons au même code distingués, anciennes liaisons toujours lues",
                "k196s485".equals(RemoteKeys.id(196, 485)) && "k196s490".equals(RemoteKeys.id(196, 490)) && "k196".equals(RemoteKeys.id(196, 0))
                && RemoteKeys.validId("k196s485") && !RemoteKeys.validId("k4062s242") && !RemoteKeys.validId("k196s")
                && "k196".equals(RemoteKeys.base("k196s485")) && RemoteKeys.scanOf("k196s485") == 485 && RemoteKeys.keyOf("k196s485") == 196
                && RemoteKeys.find(old, "k191s758") != null && RemoteKeys.find(old, "k190s1") == null
                && "k196s485".equals(RemoteKeys.parse(RemoteKeys.with("", "k196s485", RemoteKeys.APPS)).keySet().iterator().next()));
        check("télécommande : boutons d'appli selon la marque (Google, Sony, Xiaomi, NVIDIA, TCL)",
                RemoteKeys.YOUTUBE.equals(RemoteKeys.appButton("k190s119", "Google")) && RemoteKeys.NETFLIX.equals(RemoteKeys.appButton("k191s758", "Sony"))
                && RemoteKeys.YOUTUBE.equals(RemoteKeys.appButton("k196s485", "Sony")) && RemoteKeys.PRIME.equals(RemoteKeys.appButton("k196s490", "Sony"))
                && RemoteKeys.DISNEY.equals(RemoteKeys.appButton("k196s491", "Sony")) && RemoteKeys.appButton("k196s485", "Philips") == null
                && RemoteKeys.PRIME.equals(RemoteKeys.appButton("k189s652", "Sony")) && RemoteKeys.NETFLIX.equals(RemoteKeys.appButton("k193s393", "Xiaomi"))
                && RemoteKeys.NETFLIX.equals(RemoteKeys.appButton("k199s393", "NVIDIA")) && RemoteKeys.NETFLIX.equals(RemoteKeys.appButton("k4062", "TCL"))
                && RemoteKeys.NETFLIX.equals(RemoteKeys.appButton("s566", "TCL")) && RemoteKeys.appButton("s566", "Philips") == null
                && RemoteKeys.settingsKey("k176") && RemoteKeys.settingsKey("k83"));
        check("télécommande : bouton propre au fabricant de la TV repérable", "k2001".equals(RemoteKeys.id(2001, 0)) && RemoteKeys.validId("k2001"));
        check("télécommande : ancien nom des Paramètres de la TV toujours lu", RemoteKeys.validAction(RemoteKeys.ANDROID_SETTINGS)
                && RemoteKeys.tvSettings(RemoteKeys.ANDROID_SETTINGS) && RemoteKeys.tvSettings(RemoteKeys.TV_SETTINGS));
        check("télécommande : touche inconnue d'Android repérée par son code matériel", "s412".equals(RemoteKeys.id(0, 412)) && RemoteKeys.id(0, 0) == null);
        String rk = RemoteKeys.with("", "k172", RemoteKeys.SETTINGS);
        rk = RemoteKeys.with(rk, "s412", RemoteKeys.APP_PREFIX + "com.exemple.tv/.Main");
        rk = RemoteKeys.with(rk, "k183", RemoteKeys.NONE);
        java.util.Map<String, String> rm = RemoteKeys.parse(rk);
        check("télécommande : liaisons relues telles qu'enregistrées", rm.size() == 3 && RemoteKeys.SETTINGS.equals(rm.get("k172"))
                && "com.exemple.tv/.Main".equals(RemoteKeys.appKey(rm.get("s412"))) && RemoteKeys.NONE.equals(rm.get("k183")));
        check("télécommande : oublier une touche la retire", !RemoteKeys.parse(RemoteKeys.with(rk, "k172", null)).containsKey("k172"));
        check("télécommande : changer une liaison remplace l'ancienne", RemoteKeys.BACK.equals(RemoteKeys.parse(RemoteKeys.with(rk, "k172", RemoteKeys.BACK)).get("k172")));
        check("télécommande : fonction inconnue ou touche de navigation refusée",
                RemoteKeys.with("", "k172", "formater").isEmpty() && RemoteKeys.with("", "k4", RemoteKeys.SETTINGS).isEmpty()
                && RemoteKeys.with("", "k172", "app:").isEmpty() && RemoteKeys.with("", "k172", "app:a;k4=back").isEmpty());
        check("télécommande : réglage abîmé ignoré sans erreur", RemoteKeys.parse("k172;=x;k4=back;kx=apps;k99999999999=apps;k172=reco;;").size() == 1
                && RemoteKeys.parse(null).isEmpty());
        StringBuilder manyKeys = new StringBuilder();
        for (int i = 1; i <= 200; i++) manyKeys.append("s").append(i).append("=apps;");
        check("télécommande : nombre de liaisons borné", RemoteKeys.parse(manyKeys.toString()).size() == RemoteKeys.MAX_KEYS);
        boolean tvNamed = RemoteKeys.tvCode("touche:166") == 166 && RemoteKeys.tvCode(RemoteKeys.PAD) == -1;
        for (String act : RemoteKeys.TV_KEYS) tvNamed &= RemoteKeys.validAction(act) && !RemoteKeys.actionName(act).isEmpty()
                && (RemoteKeys.PAD.equals(act) || RemoteKeys.tvCode(act) > 0) && RemoteKeys.with("", "k172", act).equals("k172=" + act);
        check("télécommande : touches de télé reliables, liste fermée", tvNamed && !RemoteKeys.validAction("touche:26") && !RemoteKeys.validAction("touche:3") && RemoteKeys.tvCode("touche:26") == -1);
        boolean named = true;
        for (String act : RemoteKeys.ACTIONS) named &= RemoteKeys.validAction(act) && !RemoteKeys.actionName(act).isEmpty();
        check("télécommande : chaque fonction a un nom", named && !RemoteKeys.actionName(RemoteKeys.NONE).isEmpty());
        check("télécommande : nom des touches", RemoteKeys.name("k172").equals("Touche Guide") && RemoteKeys.name("k12").equals("Touche 5")
                && RemoteKeys.name("k185").equals("Bouton jaune") && RemoteKeys.name("s412").equals("Touche spéciale 412") && RemoteKeys.name("k240").equals("Touche n° 240"));
        check("télécommande : liaisons reprises dans la sauvegarde", Backup.typeOf("remote_keys") == Backup.STRING && Backup.typeOf("remote_ask") == Backup.BOOL);
        check("recherche : « télécommande » mène à la page des touches", !SettingsIndex.search("telecommande", 6).isEmpty()
                && SettingsIndex.search("touches", 6).get(0).page == SettingsIndex.TOUCHES);
        // ---- sons de l'interface : jeux et volume
        boolean sndOk = true;
        for (int th = 0; th < SoundDesign.THEME_NAMES.length; th++)
            for (int sd = 0; sd < SoundDesign.COUNT; sd++) {
                short[] pcm = SoundDesign.synth(th, sd);
                int peak = 0;
                for (short x : pcm) peak = Math.max(peak, Math.abs(x));
                // un son audible, jamais saturé, qui finit en silence (pas de clic), en moins de 2 s
                sndOk &= pcm.length > 0 && pcm.length < 2 * SoundDesign.RATE && peak > 500 && peak < 16000
                        && Math.abs(pcm[pcm.length - 1]) < 100 && SoundDesign.fileName(th, sd).endsWith(".wav");
            }
        check("sons : chaque jeu a ses cinq sons, doux et sans clic", sndOk);
        check("sons : le jeu d'origine est inchangé", java.util.Arrays.equals(SoundDesign.synth(SoundDesign.CRISTAL, SoundDesign.TICK),
                SoundDesign.tone(0.03f, 0.002f, 70f, 0.055f, 1760f)));
        check("sons : jeux distincts (fichiers et timbres)", !SoundDesign.fileName(0, 1).equals(SoundDesign.fileName(1, 1))
                && !java.util.Arrays.equals(SoundDesign.synth(0, 1), SoundDesign.synth(2, 1)));
        boolean rising = true;
        for (int v = 1; v < SoundDesign.VOLUME_NAMES.length; v++) rising &= SoundDesign.gain(SoundDesign.TOCK, v) > SoundDesign.gain(SoundDesign.TOCK, v - 1);
        check("sons : le volume monte d'un cran à l'autre, sans dépasser 1", rising && SoundDesign.gain(SoundDesign.TOCK, 4) <= 1f
                && SoundDesign.gain(SoundDesign.TOCK, SoundDesign.DEFAULT_VOLUME) == 0.6f && SoundDesign.gain(SoundDesign.TICK, 0) > 0f);
        check("sons : valeurs inconnues ramenées au défaut", SoundDesign.theme(99) == SoundDesign.CRISTAL && SoundDesign.theme(-1) == SoundDesign.CRISTAL
                && SoundDesign.volume(99) == SoundDesign.DEFAULT_VOLUME && SoundDesign.volume(3) == 3);
        check("sons : jeu et volume repris dans la sauvegarde, bornés", Backup.typeOf("sound_theme") == Backup.INT && Backup.intOk("sound_volume", 4)
                && !Backup.intOk("sound_volume", 5) && !Backup.intOk("sound_theme", -1));
        check("sons : « bip » trouve la page des sons", !SettingsIndex.search("bip", 6).isEmpty() && SettingsIndex.search("bip", 6).get(0).page == SettingsIndex.SONS);
        check("sons : une touche peut couper ou remettre les sons", RemoteKeys.validAction(RemoteKeys.SOUNDS) && !RemoteKeys.actionName(RemoteKeys.SOUNDS).isEmpty());
        check("recherche : « volume » et « muet » mènent à la page des sons", !SettingsIndex.search("volume", 6).isEmpty()
                && SettingsIndex.search("volume", 6).get(0).page == SettingsIndex.SONS && SettingsIndex.search("muet", 6).get(0).page == SettingsIndex.SONS);
        check("soleil : la ligne de la veille avance du lever au coucher, puis du coucher au lever",
                Sky.course(480, 480, 1020) == 0f && Sky.course(750, 480, 1020) == 0.5f && Sky.course(1020, 480, 1020) == 0f
                && Math.abs(Sky.course(30, 480, 1020) - 0.5f) < 0.001f && Sky.course(479, 480, 1020) < 1f && Sky.course(100, -1, -1) == -1f
                && Sky.isDay(480, 480, 1020) && !Sky.isDay(1020, 480, 1020) && !Sky.isDay(100, -1, -1));
        // arrondis imbriqués : rayon externe = rayon interne + marge, partout
        check("arrondis : rayon externe = interne + marge", Radius.outer(24, 24) == 48 && Radius.inner(48, 24) == 24 && Radius.pad(48, 24) == 24
                && Radius.inner(10, 30) == 0 && Radius.pad(10, 30) == 0);
        check("arrondis : vignette à cocher = coche + marge", Radius.CHECK_CELL == Radius.CHECK / 2 + Radius.CHECK_INSET);
        check("arrondis : contour tracé au bord = rayon − demi-épaisseur", Radius.stroke(18, 4) == 16 && Radius.stroke(1, 4) == 0);
        check("arrondis : carte de notification = icône + marge", Radius.NOTE == Radius.NOTE_ICON + Radius.NOTE_PAD);
        // la même règle partout : aucun rayon écrit en dur dans l'interface (cartes, fonds, contours, dessins)
        boolean noLiteral = true;
        java.util.regex.Pattern literal = java.util.regex.Pattern.compile(
                "glassCard\\(\\s*\\d|Glass\\.Surface\\([^;]*\\bu\\(\\s*\\d|setCornerRadius\\(\\s*(a\\.)?u\\(\\s*\\d|(setRoundRect|drawRoundRect)\\([^;]*\\bu\\(\\s*\\d");
        try (java.util.stream.Stream<java.nio.file.Path> files = Files.list(new File("src/com/lumen/launcher").toPath())) {
            for (java.nio.file.Path f : (Iterable<java.nio.file.Path>) files::iterator) {
                java.util.regex.Matcher m = literal.matcher(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
                while (m.find()) { noLiteral = false; System.out.println("  rayon en dur : " + f.getFileName() + " : " + m.group()); }
            }
        } catch (java.io.IOException e) { noLiteral = false; }
        check("arrondis : aucun rayon en dur dans l'interface (passer par Radius)", noLiteral);
        String css;
        try { css = new String(Files.readAllBytes(new File("assets/phone.css").toPath()), StandardCharsets.UTF_8); }
        catch (java.io.IOException e) { css = ""; }
        boolean cssNoLiteral = true;
        java.util.regex.Matcher rad = java.util.regex.Pattern.compile("border-radius:([^;}]*)").matcher(css);
        while (rad.find()) if (java.util.regex.Pattern.compile("(?<![\\w.-])(?!0px)\\d+(\\.\\d+)?px").matcher(rad.group(1)).find()) {
            cssNoLiteral = false; System.out.println("  rayon en dur (phone.css) : " + rad.group());
        }
        check("arrondis (téléphone) : aucun rayon en dur, tout passe par les jetons de :root", cssNoLiteral && cssRule(css, ":root").contains("--pill:"));
        check("arrondis (téléphone) : vignettes = rond ou pastille du coin + marge",
                cssRule(css, ".thumb").contains("border-radius:calc(var(--ring) + var(--gap))") && cssRule(css, ".thumb .ring").contains("top:var(--gap)")
                && cssRule(css, ".tile").contains("border-radius:calc(var(--x) + var(--gap))") && cssRule(css, ".tile .x").contains("top:var(--gap)"));
        check("bandeau : salutation selon l'heure", Greeting.hello(8).equals("Bonjour") && Greeting.hello(14).equals("Bon après-midi")
                && Greeting.hello(20).equals("Bonsoir") && Greeting.hello(23).equals("Bonne nuit") && Greeting.hello(3).equals("Bonne nuit"));
        check("bandeau : ligne complète", Greeting.line(21, "", "12° · Pluie · Paris", "The Bear")
                .equals("Bonsoir   ·   Pluie 12°   ·   Reprendre The Bear"));
        check("bandeau : rien d'inventé sans météo ni épisode", Greeting.line(9, "", "", null).equals("Bonjour"));
        // ---- fondu de sélection : mélange de couleurs
        check("fondu : extrémités exactes", Palette.mix(0x00F5F5F7, 0xFFF5F5F7, 0f) == 0x00F5F5F7 && Palette.mix(0x00F5F5F7, 0xFFF5F5F7, 1f) == 0xFFF5F5F7
                && Palette.mix(0x12345678, 0xFFFFFFFF, -1f) == 0x12345678 && Palette.mix(0x12345678, 0xFFFFFFFF, 2f) == 0xFFFFFFFF);
        // ---- couleurs accordées au fond
        int[] grey = new int[200], orange = new int[200], blue = new int[200], red = new int[200], mixed = new int[200];
        for (int i = 0; i < 200; i++) {
            grey[i] = 0xFF303030; orange[i] = 0xFF5A3A14; blue[i] = 0xFF101E4A; red[i] = 0xFF5A1010;
            mixed[i] = i % 2 == 0 ? 0xFF5A1010 : 0xFF105A5A; // deux teintes opposées : pas de dominante
        }
        check("teinte : image grise ou sans dominante → couleurs neutres", Palette.tintFor(grey) == null && Palette.tintFor(mixed) == null
                && Palette.tintFor(new int[]{0xFF000000}) == null);
        int[] to = Palette.tintFor(orange), tb = Palette.tintFor(blue), tr = Palette.tintFor(red);
        check("teinte : fond chaud → blanc chaud, fond bleu → blanc bleuté, toujours presque blanc", to != null && tb != null
                && ((to[0] >> 16) & 255) > (to[0] & 255) && (tb[0] & 255) > ((tb[0] >> 16) & 255)
                && (to[0] >>> 24) == 255 && (to[0] & 255) >= 220 && ((tb[0] >> 16) & 255) >= 220);
        check("teinte : l'accent n'est jamais rouge (réservé aux actions qui retirent)", tr != null
                && ((tr[1] >> 8) & 255) - (tr[1] & 255) >= 30);
        Palette.tint(orange);
        boolean tinted = Palette.SELECTED == to[0] && Palette.ACCENT == to[1];
        Palette.tint(null);
        check("teinte : appliquée puis remise au neutre", tinted && Palette.SELECTED == Palette.SELECTED_NEUTRAL && Palette.ACCENT == Palette.ACCENT_NEUTRAL);
        check("teinte : hsv", Palette.hsv(0, 1, 1) == 0xFFFF0000 && Palette.hsv(120, 1, 1) == 0xFF00FF00 && Palette.hsv(240, 1, 1) == 0xFF0000FF
                && Palette.hsv(200, 0, 1) == 0xFFFFFFFF);
        check("fondu : milieu, transparence comprise", Palette.mix(0x00000000, 0xFF204060, 0.5f) == 0x80102030
                && Palette.mix(0xFFFFFFFF, 0xFF111216, 0.5f) == 0xFF88898B);
        check("bandeau : titre long raccourci", Greeting.resume("Un titre vraiment très très long pour une seule ligne").endsWith("…"));
        check("écran de nuit : 23 h à 7 h", Greeting.night(23, 23) && Greeting.night(3, 23) && !Greeting.night(7, 23) && !Greeting.night(22, 23));
        java.util.Calendar dl = new java.util.GregorianCalendar(2026, java.util.Calendar.NOVEMBER, 11);
        check("date : dans la langue de Lumen, pas celle d'Android", DateLine.format(dl, "fr").equals("Mercredi 11 novembre")
                && DateLine.format(dl, "en").equals("Wednesday 11 November"));
        check("date : « 1er » en français", DateLine.format(new java.util.GregorianCalendar(2026, java.util.Calendar.AUGUST, 1), "fr").equals("Samedi 1er août"));
        String own = "fr.lumen.accueil";
        check("notifications : une nouvelle sortie s'affiche", NotifyPolicy.show("com.netflix.ninja", own, "Nouvelle saison", "Disponible maintenant", null, false, false, false));
        check("notifications : ni Lumen, ni lecture en cours, ni résumé de groupe", !NotifyPolicy.show(own, own, "x", "y", null, false, false, false)
                && !NotifyPolicy.show("com.app", own, "Lecture", "", "transport", false, false, false)
                && !NotifyPolicy.show("com.app", own, "x", "y", null, true, false, false)
                && !NotifyPolicy.show("com.app", own, "x", "y", null, false, true, false)
                && !NotifyPolicy.show("com.app", own, "x", "y", null, false, false, true));
        check("notifications : ni recommandations ni téléchargements ni système", !NotifyPolicy.show("com.app", own, "Film", "", "recommendation", false, false, false)
                && !NotifyPolicy.show("com.app", own, "50 %", "", "progress", false, false, false) && !NotifyPolicy.show("android", own, "x", "y", null, false, false, false));
        check("notifications : rien de vide", !NotifyPolicy.show("com.app", own, "  ", null, null, false, false, false));
        check("notifications : même contenu, même empreinte (une mise à jour ne resurgit pas)",
                NotifyPolicy.fingerprint("p", "Titre ", " texte  long") .equals(NotifyPolicy.fingerprint("p", "Titre", "texte long"))
                && !NotifyPolicy.fingerprint("p", "Titre", "a").equals(NotifyPolicy.fingerprint("q", "Titre", "a")));
        check("notifications : durée selon le réglage, plus longue pour un long texte", NotifyPolicy.displayMs(10, "t", "x") == 10000
                && NotifyPolicy.displayMs(6, "t", new String(new char[200]).replace('\0', 'a')) == 10000 && NotifyPolicy.displayMs(0, "", "") == 10000);
        java.util.List<String> nkept = new java.util.ArrayList<>();
        NotifyPolicy.KeyOf<String> self = new NotifyPolicy.KeyOf<String>() { @Override public String key(String t) { return t; } };
        for (int i = 0; i < 30; i++) nkept = NotifyPolicy.push(nkept, "n" + i, "n" + i, self);
        nkept = NotifyPolicy.push(nkept, "n25", "n25", self);
        check("notifications : la plus récente d'abord, sans doublon, au plus " + NotifyPolicy.MAX_KEPT, nkept.size() == NotifyPolicy.MAX_KEPT
                && nkept.get(0).equals("n25") && nkept.indexOf("n25") == nkept.lastIndexOf("n25") && nkept.get(1).equals("n29"));
        check("notifications : « il y a »", NotifyPolicy.ago(0, 30000, true).equals("à l'instant") && NotifyPolicy.ago(0, 5 * 60000, true).equals("il y a 5 min")
                && NotifyPolicy.ago(0, 3 * 3600000L, true).equals("il y a 3 h") && NotifyPolicy.ago(0, 30 * 3600000L, false).equals("yesterday"));
        check("notifications : durée inconnue → 10 s", NotifyPolicy.SECONDS[NotifyPolicy.secondsIndex(42)] == 10 && NotifyPolicy.SECONDS[NotifyPolicy.secondsIndex(20)] == 20);
        boolean btnOk = HomeButtons.IDS.length == HomeButtons.NAMES.length && HomeButtons.IDS.length == HomeButtons.WHEN.length;
        java.util.Set<String> btnKeys = new java.util.HashSet<>(java.util.Arrays.asList(HomeButtons.prefKeys()));
        java.util.Set<String> backupBools = new java.util.HashSet<>(java.util.Arrays.asList(Backup.BOOLS));
        for (String k : HomeButtons.prefKeys()) if (!Profiles.personal(k) || !backupBools.contains(k)) btnOk = false;
        check("boutons de l'accueil : un nom et un réglage par bouton, propres au profil et sauvegardés", btnOk && btnKeys.size() == HomeButtons.IDS.length);
        check("boutons de l'accueil : Maison et Sons gardent leur ancien réglage ; par défaut, l'essentiel",
                HomeButtons.prefKey(HomeButtons.HOUSE).equals("ha_button") && HomeButtons.prefKey(HomeButtons.SOUNDS).equals("sound_button")
                && HomeButtons.byDefault(HomeButtons.HOUSE) && !HomeButtons.byDefault(HomeButtons.SOUNDS)
                && !HomeButtons.byDefault(HomeButtons.TV) && !HomeButtons.byDefault(HomeButtons.APPS) && HomeButtons.byDefault(HomeButtons.SEARCH) && HomeButtons.byDefault(HomeButtons.PROFILES) && HomeButtons.byDefault(HomeButtons.SETTINGS));
        filmTests();
        doorTests();
        logoTests();
        check("boutons de l'accueil : affiché seulement s'il est activé et utile", HomeButtons.shown(true, true) && !HomeButtons.shown(false, true) && !HomeButtons.shown(true, false));
        check("boutons de l'accueil : ordre à l'écran", HomeButtons.index(HomeButtons.NOTIFS) == 0 && HomeButtons.index(HomeButtons.SETTINGS) == HomeButtons.IDS.length - 1 && HomeButtons.index("x") == -1);
        check("recherche : « boutons » mène à la page des boutons de l'accueil", !SettingsIndex.search("boutons", 6).isEmpty() && SettingsIndex.search("boutons", 6).get(0).page == SettingsIndex.BOUTONS);
        check("recherche : « réglages » ouvre les réglages même sans leur bouton", !SettingsIndex.search("reglages", 6).isEmpty());
        check("météo : mot et pictogramme selon le code", Forecast.describe(0).equals("Ciel dégagé") && Forecast.kind(0) == Forecast.CLEAR
                && Forecast.kind(2) == Forecast.PARTLY && Forecast.kind(3) == Forecast.CLOUDY && Forecast.kind(45) == Forecast.FOG
                && Forecast.kind(63) == Forecast.RAIN && Forecast.kind(81) == Forecast.RAIN && Forecast.kind(73) == Forecast.SNOW
                && Forecast.kind(95) == Forecast.STORM && Forecast.describe(-1).equals("—") && Forecast.kind(-1) == Forecast.CLOUDY);
        check("météo : chaque code connu a son mot", Forecast.condition(86) == 9 && Forecast.CONDITIONS[Forecast.condition(99)].equals("Orage"));
        check("météo : degrés arrondis, sans « -0° »", Forecast.degrees(13.6).equals("14°") && Forecast.degrees(-0.4).equals("0°") && Forecast.degrees(-3.5).equals("-3°"));
        Forecast fc = new Forecast(12, 2, new int[]{14, 15, 9, 8}, new int[]{6, 7, 3, 1}, new int[]{2, 61, 3, 0}, 123456789L);
        Forecast fc2 = Forecast.parse(fc.compact());
        check("météo : le cache se relit à l'identique", fc2 != null && fc2.temp == 12 && fc2.code == 2 && fc2.max[3] == 8 && fc2.min[1] == 7
                && fc2.codes[1] == 61 && fc2.time == 123456789L);
        check("météo : cache abîmé ignoré", Forecast.parse("") == null && Forecast.parse("x;y") == null && Forecast.parse("1;2;3,4;5;6;7") == null && Forecast.parse(null) == null);
        check("date : jour court pour la prévision", DateLine.shortDay(new java.util.GregorianCalendar(2026, java.util.Calendar.NOVEMBER, 12), "fr").equals("Jeu.")
                && DateLine.shortDay(new java.util.GregorianCalendar(2026, java.util.Calendar.NOVEMBER, 12), "en").equals("Thu"));
        // ---- images de profil
        check("images de profil : un nom par image", AvatarArt.NAMES.length == AvatarArt.ART.length && AvatarArt.count() >= 12);
        boolean artOk = true, inside = true;
        for (int i = 0; i < AvatarArt.count(); i++) {
            final float[] box = {1e9f, 1e9f, -1e9f, -1e9f};
            final int[] shapes = {0};
            try {
                AvatarArt.draw(i, new AvatarArt.Sink() {
                    void at(float x, float y) { box[0] = Math.min(box[0], x); box[1] = Math.min(box[1], y); box[2] = Math.max(box[2], x); box[3] = Math.max(box[3], y); }
                    public void begin(int tone, float stroke) { shapes[0]++; }
                    public void moveTo(float x, float y) { at(x, y); }
                    public void lineTo(float x, float y) { at(x, y); }
                    public void quadTo(float x1, float y1, float x, float y) { at(x1, y1); at(x, y); }
                    public void cubicTo(float x1, float y1, float x2, float y2, float x, float y) { at(x, y); }
                    public void close() { }
                    public void end() { }
                });
            } catch (RuntimeException e) { artOk = false; System.out.println("image " + AvatarArt.NAMES[i] + " : " + e.getMessage()); }
            if (shapes[0] == 0) artOk = false;
            if (box[0] < 0 || box[1] < 0 || box[2] > 100 || box[3] > 100) { inside = false; System.out.println("image " + AvatarArt.NAMES[i] + " déborde"); }
        }
        check("images de profil : toutes se lisent", artOk);
        check("images de profil : toutes tiennent dans le disque", inside);
        check("images de profil : hors catalogue, l'initiale", !AvatarArt.valid(AvatarArt.NONE) && !AvatarArt.valid(AvatarArt.count()) && AvatarArt.valid(0));
        check("images de profil : propres à chaque profil et synchronisées", Profiles.personal("avatar") && SyncState.synced("p3.avatar") && SyncState.synced("avatar"));

        // ---- « Qui regarde ? » : une seule fois par séance
        long H = 3600_000L, M = 60_000L, boot = 1_000_000_000L, t = boot + 5 * H;
        check("qui regarde : premier lancement, on demande", WhoPolicy.askAtLaunch(t, boot, 0, 0, 0));
        check("qui regarde : Lumen relancé juste après le choix, on ne redemande pas", !WhoPolicy.askAtLaunch(t, boot, t - 10_000, boot, 0));
        check("qui regarde : relancé pendant un film, on ne redemande pas", !WhoPolicy.askAtLaunch(t, boot + 3_000, t - 2 * H, boot, t - 4 * H));
        check("qui regarde : mise en veille depuis le choix, on redemande", WhoPolicy.askAtLaunch(t, boot, t - 2 * H, boot, t - H));
        check("qui regarde : TV redémarrée, on redemande", WhoPolicy.askAtLaunch(t, boot + H, t - 10 * M, boot, 0));
        check("qui regarde : choix trop ancien, on redemande", WhoPolicy.askAtLaunch(t, boot, t - 7 * H, boot, 0));
        check("qui regarde : horloge revenue en arrière, on redemande", WhoPolicy.askAtLaunch(t, boot, t + H, boot, 0));
        check("qui regarde : réveil après une vraie veille", WhoPolicy.askAtWake(30 * M, 2 * H));
        check("qui regarde : réveil sans choix connu", WhoPolicy.askAtWake(30 * M, -1));
        check("qui regarde : écran qui clignote (HDMI-CEC), rien", !WhoPolicy.askAtWake(3_000, 2 * H));
        check("qui regarde : avis « écran allumé » juste après le choix, rien", !WhoPolicy.askAtWake(-1, 15_000));
        check("qui regarde : avis « écran allumé » sans veille vue, longtemps après", WhoPolicy.askAtWake(-1, 2 * H));

        check("écran de nuit : minuit et désactivé", Greeting.night(0, 0) && !Greeting.night(23, 0) && !Greeting.night(2, -1));
        check("messages : jamais technique", !Messages.download("Hôte non autorisé : thumb.wikimedia.org").contains("Hôte")
                && Messages.download("java.net.UnknownHostException").startsWith("Pas d'accès"));
        check("messages : pause demandée (429)", Messages.download("HTTP 429").contains("pause"));
        check("nom du téléphone : iPhone", DeviceName.from("Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X)").equals("iPhone"));
        check("nom du téléphone : modèle Android", DeviceName.from("Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A) Chrome").equals("Pixel 8"));
        check("nom du téléphone : modèle masqué par Chrome", DeviceName.from("Mozilla/5.0 (Linux; Android 10; K) Chrome").equals("un téléphone Android"));
        check("nom du téléphone : nom choisi prioritaire et propre", DeviceName.pick("  iPhone   de Jem ", "x").equals("iPhone de Jem")
                && DeviceName.pick("a\u0001b", null).equals("un téléphone") && DeviceName.clean("x".repeat(40)) == null);
        check("aperçus Wikimedia (thumb.wikimedia.org) autorisés", NetPolicy.allowed("https://thumb.wikimedia.org/wikipedia/commons/thumb/a/a9/Example.jpg/500px-Example.jpg"));
        check("http refusé", !NetPolicy.allowed("http://images-api.nasa.gov/search"));
        check("hôte inconnu refusé", !NetPolicy.allowed("https://evil.example.com/x"));
        check("sous-domaine piégé refusé", !NetPolicy.allowed("https://images-api.nasa.gov.evil.com/x"));
        check("identifiants dans l'URL refusés", !NetPolicy.allowed("https://user@upload.wikimedia.org/x"));
        check("port exotique refusé", !NetPolicy.allowed("https://upload.wikimedia.org:8443/x"));
        check("file:// refusé", !NetPolicy.allowed("file:///etc/passwd"));
        check("normalisation //", NetPolicy.https("//upload.wikimedia.org/a").equals("https://upload.wikimedia.org/a"));
        check("licence CC BY-SA 4.0", NetPolicy.freeLicense("CC BY-SA 4.0"));
        check("licence CC0", NetPolicy.freeLicense("CC0"));
        check("domaine public", NetPolicy.freeLicense("Public domain"));
        check("licence NC refusée", !NetPolicy.freeLicense("CC BY-NC 2.0"));
        check("licence ND refusée", !NetPolicy.freeLicense("CC BY-ND 4.0"));
        check("licence inconnue refusée", !NetPolicy.freeLicense("All rights reserved"));
        check("licence vide refusée", !NetPolicy.freeLicense(""));

        // ---- signatures de fichiers
        byte[] jpg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0, 0, 0, 0, 0, 0, 0};
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
        byte[] mp4 = {0, 0, 0, 0x20, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};
        byte[] webm = {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 0, 0, 0, 0, 0, 0, 0, 0};
        byte[] apk = {'P', 'K', 3, 4, 0, 0, 0, 0, 0, 0, 0, 0};
        byte[] elf = {0x7F, 'E', 'L', 'F', 0, 0, 0, 0, 0, 0, 0, 0};
        byte[] html = "<html><script>".getBytes(StandardCharsets.US_ASCII);
        byte[] heic = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'h', 'e', 'i', 'c'};
        check("JPEG reconnu", MediaSniff.sniff(jpg, jpg.length) == MediaSniff.Type.JPEG);
        check("PNG reconnu", MediaSniff.sniff(png, png.length) == MediaSniff.Type.PNG);
        check("MP4 reconnu", MediaSniff.sniff(mp4, mp4.length) == MediaSniff.Type.MP4);
        check("WebM reconnu", MediaSniff.sniff(webm, webm.length) == MediaSniff.Type.WEBM);
        check("APK/ZIP refusé", MediaSniff.sniff(apk, apk.length) == MediaSniff.Type.UNKNOWN);
        check("exécutable ELF refusé", MediaSniff.sniff(elf, elf.length) == MediaSniff.Type.UNKNOWN);
        check("HTML/script refusé", MediaSniff.sniff(html, html.length) == MediaSniff.Type.UNKNOWN);
        check("HEIC refusé (non décodable partout)", MediaSniff.sniff(heic, heic.length) == MediaSniff.Type.UNKNOWN);
        check("fichier tronqué refusé", MediaSniff.sniff(jpg, 2) == MediaSniff.Type.UNKNOWN);
        File f = File.createTempFile("lumen", ".jpg");
        Files.write(f.toPath(), elf);
        check("extension .jpg mensongère refusée", MediaSniff.sniff(f) == MediaSniff.Type.UNKNOWN);
        f.delete();

        // ---- parseur HTTP
        HttpRequest r = HttpRequest.read(new ByteArrayInputStream(
                "GET /api/icon?key=a%2Fb HTTP/1.1\r\nHost: 192.168.1.2:8765\r\nCookie: x=1; lumen_s=abc\r\n\r\n".getBytes(StandardCharsets.UTF_8)));
        check("méthode", r.method.equals("GET"));
        check("chemin", r.path.equals("/api/icon"));
        check("paramètre décodé", "a/b".equals(r.query.get("key")));
        check("en-tête insensible à la casse", "192.168.1.2:8765".equals(r.header("HOST")));
        check("cookie", "abc".equals(r.cookie("lumen_s")));
        check("méthode PUT refusée", throwsOn("PUT / HTTP/1.1\r\n\r\n"));
        check("remontée de dossier refusée", throwsOn("GET /../../data HTTP/1.1\r\n\r\n"));
        check("chemin relatif refusé", throwsOn("GET api HTTP/1.1\r\n\r\n"));
        check("caractère de contrôle refusé", throwsOn("GET /a\u0001b HTTP/1.1\r\n\r\n"));
        check("chunked refusé", throwsOn("POST /api/upload HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n"));
        check("longueur négative refusée", throwsOn("POST /x HTTP/1.1\r\nContent-Length: -5\r\n\r\n"));
        check("longueur invalide refusée", throwsOn("POST /x HTTP/1.1\r\nContent-Length: abc\r\n\r\n"));
        StringBuilder big = new StringBuilder("GET /");
        for (int i = 0; i < 5000; i++) big.append('a');
        check("ligne trop longue refusée", throwsOn(big + " HTTP/1.1\r\n\r\n"));
        StringBuilder many = new StringBuilder("GET / HTTP/1.1\r\n");
        for (int i = 0; i < 60; i++) many.append("X-H").append(i).append(": v\r\n");
        check("trop d'en-têtes refusés", throwsOn(many + "\r\n"));
        check("requête incomplète refusée", throwsOn("GET / HTTP/1.1\r\nHost: a"));
        boolean bodyLimit;
        try { HttpRequest.readBody(new ByteArrayInputStream(new byte[10]), 100_000, 64 * 1024); bodyLimit = false; }
        catch (Exception e) { bodyLimit = true; }
        check("corps trop gros refusé", bodyLimit);

        // ---- authentification
        final long[] now = {1_000_000L};
        PhoneAuth a = new PhoneAuth(new PhoneAuth.Clock() { public long now() { return now[0]; } });
        String tok = a.newToken();
        check("jeton long (≥ 22 caractères)", tok.length() >= 22);
        check("mauvais jeton refusé", a.openSession("faux") == null);
        String sid = a.openSession(tok);
        check("bon jeton accepté", sid != null);
        check("session valide", a.check(sid));
        check("jeton à usage unique", a.openSession(tok) == null);
        check("session inconnue refusée", !a.check("xyz"));
        now[0] += PhoneAuth.SESSION_IDLE_MS + 1;
        check("session expirée", !a.check(sid));
        PhoneAuth b = new PhoneAuth(new PhoneAuth.Clock() { public long now() { return now[0]; } });
        String t2 = b.newToken();
        now[0] += PhoneAuth.TOKEN_TTL_MS + 1;
        check("jeton expiré refusé", b.openSession(t2) == null);
        PhoneAuth c = new PhoneAuth(new PhoneAuth.Clock() { public long now() { return now[0]; } });
        String t3 = c.newToken();
        for (int i = 0; i < PhoneAuth.MAX_FAILURES; i++) c.openSession("x" + i);
        check("verrouillage après échecs", c.locked());
        check("même le bon jeton est refusé une fois verrouillé", c.openSession(t3) == null);
        check("comparaison constante", PhoneAuth.equal("abc", "abc") && !PhoneAuth.equal("abc", "abd"));
        PhoneAuth e = new PhoneAuth(new PhoneAuth.Clock() { public long now() { return now[0]; } });
        String s1 = e.openSession(e.newToken());
        check("téléphone : une seule session à la fois", PhoneAuth.MAX_SESSIONS == 1 && s1 != null);
        check("code PIN : pas d'élévation par défaut", !e.isElevated(s1));
        e.elevate(s1);
        check("code PIN : élévation après saisie", e.isElevated(s1));
        check("code PIN : élévation liée à la session", !e.isElevated("autre"));
        now[0] += PhoneAuth.ELEVATION_MS + 1;
        check("code PIN : élévation expire après 5 min", !e.isElevated(s1) && e.check(s1));
        e.elevate(s1);
        e.revokeAll();
        check("déconnexion : session et élévation supprimées", !e.check(s1) && !e.isElevated(s1));
        check("déconnexion : l'ancien QR code ne sert plus", !e.hasSessions());

        // ---- limite de débit
        RateLimit rl = new RateLimit(4, 20, 0);
        int passed = 0;
        for (int i = 0; i < 100; i++) if (rl.allow(0)) passed++;
        check("débit : rafale limitée à 20", passed == 20);
        check("débit : bloqué juste après", !rl.allow(100));
        check("débit : 4 actions par seconde ensuite", rl.allow(1000) && rl.allow(1000) && rl.allow(1000) && rl.allow(1000) && !rl.allow(1000));
        check("débit : jamais plus que la rafale après une pause", countAllowed(new RateLimit(4, 20, 0), 3_600_000L) == 20);

        // ---- QR code (rendu vérifié par zbarimg si disponible)
        String url = "http://192.168.1.23:8765/#AbCdEfGhIjKlMnOpQrStUv";
        QrCode q = QrCode.encode(url);
        check("QR généré", q.size >= 21);
        File png2 = new File(System.getProperty("java.io.tmpdir"), "lumen_qr_test.pgm");
        int s = 6, quiet = 4, n = (q.size + quiet * 2) * s;
        StringBuilder pgm = new StringBuilder("P2\n" + n + " " + n + "\n1\n");
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int mx = x / s - quiet, my = y / s - quiet;
                boolean dark = mx >= 0 && my >= 0 && mx < q.size && my < q.size && q.get(mx, my);
                pgm.append(dark ? "0 " : "1 ");
            }
            pgm.append('\n');
        }
        Files.write(png2.toPath(), pgm.toString().getBytes(StandardCharsets.US_ASCII));
        System.out.println("QR_FILE=" + png2.getAbsolutePath() + " QR_EXPECT=" + url);

        try {
            File sdir = Files.createTempDirectory("lumen-safe").toFile();
            File idx = new File(sdir, "index.json");
            check("écriture sûre : fichier écrit", SafeFile.write(idx, "[1]".getBytes("UTF-8")) && "[1]".equals(new String(Files.readAllBytes(idx.toPath()), "UTF-8")));
            check("écriture sûre : remplacé d'un coup", SafeFile.write(idx, "[2]".getBytes("UTF-8")) && "[2]".equals(new String(Files.readAllBytes(idx.toPath()), "UTF-8")));
            check("écriture sûre : aucun fichier temporaire laissé", sdir.list().length == 1);
            File gone = new File(new File(sdir, "absent"), "x.json");
            check("écriture sûre : échec signalé, rien d'écrit", !SafeFile.write(gone, new byte[1]) && !gone.exists());
            idx.delete(); sdir.delete();
        } catch (Exception safeErr) { check("écriture sûre : " + safeErr, false); }
        try {
            byte[] sk = Seal.key("cle-du-qr"), nonce = new byte[16];
            for (int i = 0; i < 16; i++) nonce[i] = (byte) i;
            // mêmes valeurs que tests/phone_crypto.js (vrai code de phone.js) : la page et la TV s'accordent
            check("chiffrement : identique à la page du téléphone",
                    "E1.000102030405060708090a0b0c0d0e0f.81e378f003adf5a9b1dfe53f7b65bb".equals(Seal.seal(sk, "jeton secret é".getBytes("UTF-8"), nonce)));
            String longText = "Jeton Home Assistant très long : eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.abc";
            check("chiffrement : identique sur plusieurs blocs",
                    "E1.000102030405060708090a0b0c0d0e0f.a1e378f003adcea3bfc8a00a28d57ba7f7829ef224653e0e66809b149f9b6f53b25036bd009c1b24ac8fe96b882099f04a6d1e625db33eb9ea691ff1964b919b92e4b7c7c702ad3363f8"
                            .equals(Seal.seal(sk, longText.getBytes("UTF-8"), nonce)));
            String sealed = Seal.seal(sk, longText.getBytes("UTF-8"));
            check("chiffrement : aller-retour", longText.equals(new String(Seal.open(sk, sealed), "UTF-8")));
            check("chiffrement : le secret n'apparaît pas", !sealed.contains("eyJ") && !sealed.contains("Jeton"));
            check("chiffrement : deux envois différents (nonce aléatoire)", !sealed.equals(Seal.seal(sk, longText.getBytes("UTF-8"))));
            check("chiffrement : texte vide", Seal.open(sk, Seal.seal(sk, new byte[0])).length == 0);
            check("chiffrement : autre clé, pas le bon texte", !longText.equals(new String(Seal.open(Seal.key("autre"), sealed), "UTF-8")));
            check("chiffrement : texte en clair refusé", Seal.open(sk, "abc") == null && Seal.open(sk, "") == null && Seal.open(sk, null) == null);
            check("chiffrement : format abîmé refusé", Seal.open(sk, "E1.00.zz") == null && Seal.open(sk, "E1.000102030405060708090a0b0c0d0e0f.abc") == null
                    && Seal.open(sk, "E1.000102030405060708090a0b0c0d0e0f.ab.cd") == null);
            StringBuilder huge = new StringBuilder("E1.000102030405060708090a0b0c0d0e0f.");
            for (int i = 0; i <= Seal.MAX; i++) huge.append("00");
            check("chiffrement : trop long refusé", Seal.open(sk, huge.toString()) == null);
            // la page du téléphone : secrets refusés en clair, acceptés chiffrés
            check("envoi secret en clair refusé", PhoneGate.unseal("abcd".getBytes("UTF-8"), sk) == null);
            check("envoi secret chiffré accepté", "1234".equals(new String(PhoneGate.unseal(Seal.seal(sk, "1234".getBytes("UTF-8")).getBytes("UTF-8"), sk), "UTF-8")));
            for (String path : new String[]{"/api/ha", "/api/tmdb", "/api/pexels", "/api/pin", "/api/text"})
                check("secret chiffré exigé : " + path, PhoneGate.isSealed(req("POST", path)));
            check("pas de chiffrement pour une touche", !PhoneGate.isSealed(req("POST", "/api/key?k=up")));
            // connexion permanente : texte chiffré
            Signer ws = new Signer("cle-du-qr");
            String payload = "t1 " + Seal.seal(sk, "mot de passe".getBytes("UTF-8"));
            String sig = Signer.hmacHex("cle-du-qr".getBytes("UTF-8"), Signer.wsMessage(9, payload));
            check("WebSocket : texte chiffré déchiffré", "t1 mot de passe".equals(PhoneGate.wsCommand("S 9 " + sig + " " + payload, ws, sk)));
            String clear = "t1 mot de passe";
            String sig2 = Signer.hmacHex("cle-du-qr".getBytes("UTF-8"), Signer.wsMessage(10, clear));
            check("WebSocket : texte en clair refusé", PhoneGate.wsCommand("S 10 " + sig2 + " " + clear, ws, sk) == null);
        } catch (Exception sealErr) { check("chiffrement : " + sealErr, false); }
        try { phoneGate(); } catch (Exception gateErr) { check("contrôles de la page du téléphone : " + gateErr, false); }
        try { tvSync(); } catch (Exception syncErr) { check("copie entre TV : " + syncErr, false); }
        setupFlow();

        profilesTests();

        // ---- ciel (références : éphémérides publiées, tolérance 4 min)
        java.util.TimeZone paris = java.util.TimeZone.getTimeZone("Europe/Paris");
        java.util.Calendar d = java.util.Calendar.getInstance(paris);
        // IMCCE, Paris 2026 (heures TU) : 9 janvier lever 7:43,8 / coucher 16:12,0 ; 7 juin lever 3:50,2 / coucher 19:49,2
        d.clear(); d.set(2026, java.util.Calendar.JANUARY, 9, 12, 0);
        int rise = Sky.sunMinutes(d, true, 48.8566, 2.3522), set = Sky.sunMinutes(d, false, 48.8566, 2.3522);
        check("lever Paris 9 janv ≈ 8:44 (IMCCE)", Math.abs(rise - (8 * 60 + 44)) <= 3);
        check("coucher Paris 9 janv ≈ 17:12 (IMCCE)", Math.abs(set - (17 * 60 + 12)) <= 3);
        d.clear(); d.set(2026, java.util.Calendar.JUNE, 7, 12, 0);
        rise = Sky.sunMinutes(d, true, 48.8566, 2.3522); set = Sky.sunMinutes(d, false, 48.8566, 2.3522);
        check("lever Paris 7 juin ≈ 5:50 (IMCCE)", Math.abs(rise - (5 * 60 + 50)) <= 3);
        check("coucher Paris 7 juin ≈ 21:49 (IMCCE)", Math.abs(set - (21 * 60 + 49)) <= 3);
        java.util.Calendar ny = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("America/New_York"));
        ny.clear(); ny.set(2026, java.util.Calendar.NOVEMBER, 9, 12, 0);
        rise = Sky.sunMinutes(ny, true, 40.7128, -74.0060); set = Sky.sunMinutes(ny, false, 40.7128, -74.0060);
        check("lever New York 9 nov ≈ 6:36", Math.abs(rise - (6 * 60 + 36)) <= 3);
        check("coucher New York 9 nov ≈ 16:43", Math.abs(set - (16 * 60 + 43)) <= 3);
        java.util.Calendar polar = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Europe/Oslo"));
        polar.clear(); polar.set(2026, java.util.Calendar.DECEMBER, 21, 12, 0);
        check("nuit polaire à Tromsø", Sky.sunMinutes(polar, true, 69.65, 18.96) == -1);
        // pleine lune connue : 24 novembre 2026 ? on vérifie plutôt des dates sûres
        check("pleine lune 25 janvier 2024", Sky.moonPhase(1706183100000L).equals("Pleine lune"));
        check("nouvelle lune 11 janvier 2024", Sky.moonPhase(1704986400000L).equals("Nouvelle lune"));
        java.util.Calendar noel = new java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 21, 0);
        java.util.Calendar mai = new java.util.GregorianCalendar(2026, java.util.Calendar.MAY, 10, 14, 0);
        Mood m = Mood.of(noel, -1, 10, 0, true);
        check("24 décembre sans ville : neige au sol, flocons épars, étoile", m.winter && m.star && m.event == Mood.NOEL && m.falling == Mood.FLURRY);
        m = Mood.of(noel, 63, 8, 20, true);
        check("à Noël, la vraie pluie passe avant les flocons", m.falling == Mood.RAIN && m.winter && m.overcast > .8f);
        m = Mood.of(noel, 63, 8, 20, false);
        check("décors de saison coupés : rien de Noël", m.event == Mood.NONE && !m.winter && !m.star);
        check("neige réelle = neige au sol, en toute saison", Mood.of(mai, 73, 1, 10, true).winter && Mood.of(mai, 0, -3, 10, true).winter);
        m = Mood.of(mai, -1, -5, 90, true);
        check("sans météo connue, température et vent ignorés", !m.winter && m.falling == Mood.DRY && m.wind < .2f && m.overcast == 0);
        check("codes météo", Mood.falling(55) == Mood.DRIZZLE && Mood.falling(81) == Mood.RAIN && Mood.falling(86) == Mood.SNOW
                && Mood.falling(95) == Mood.STORM && Mood.falling(3) == Mood.DRY && Mood.of(mai, 45, 9, 5, true).fog == 1f);
        check("moments de l'année",
                Mood.event(new java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 31, 19, 0)) == Mood.NOEL
                && Mood.event(new java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 31, 23, 0)) == Mood.REVEILLON
                && Mood.event(new java.util.GregorianCalendar(2027, java.util.Calendar.JANUARY, 1, 1, 0)) == Mood.REVEILLON
                && Mood.event(new java.util.GregorianCalendar(2026, java.util.Calendar.OCTOBER, 31, 20, 0)) == Mood.HALLOWEEN
                && Mood.event(new java.util.GregorianCalendar(2026, java.util.Calendar.NOVEMBER, 2, 20, 0)) == Mood.NONE
                && Mood.event(new java.util.GregorianCalendar(2026, java.util.Calendar.JULY, 14, 22, 0)) == Mood.QUATORZE_JUILLET
                && Mood.event(new java.util.GregorianCalendar(2026, java.util.Calendar.AUGUST, 12, 22, 0)) == Mood.PERSEIDES);
        java.util.Calendar oct = new java.util.GregorianCalendar(2026, java.util.Calendar.OCTOBER, 20, 14, 0);
        check("mélèzes dorés en octobre, sauf sous la neige ou décors coupés", Mood.of(oct, 1, 9, 5, true).autumn && !Mood.of(oct, 1, 9, 5, false).autumn
                && !Mood.of(oct, 73, 0, 5, true).autumn && !Mood.of(mai, 1, 9, 5, true).autumn && !Mood.of(noel, 1, 9, 5, true).autumn
                && Mood.of(new java.util.GregorianCalendar(2026, java.util.Calendar.NOVEMBER, 18, 9, 0), 1, 9, 5, true).autumn);
        Light noon = light(paris, 2026, 6, 21, 14, 0), midnight = light(paris, 2026, 12, 21, 0, 50);
        check("hauteur du soleil à Paris : 64,6° le 21 juin, -64,6° une nuit de décembre", Math.abs(noon.alt - 64.6f) < .4f && Math.abs(midnight.alt + 64.6f) < .4f);
        check("plein jour et pleine nuit : une seule image", noon.from == Light.JOUR && noon.mix == 0 && midnight.from == Light.NUIT && midnight.mix == 0
                && midnight.dark() == 1 && midnight.lamps() == 1 && noon.dark() == 0 && noon.lamps() == 0 && noon.disc() == 0);
        check("à midi en décembre, il fait plein jour malgré le soleil bas", light(paris, 2026, 12, 21, 12, 50).from == Light.JOUR);
        Light up = light(paris, 2026, 3, 20, 7, 5), down = light(paris, 2026, 3, 20, 18, 50);
        check("le matin passe par l'aube, le soir par le soir", up.rising && !down.rising && (up.to == Light.AUBE || up.from == Light.AUBE) && (down.to == Light.SOIR || down.from == Light.SOIR));
        java.util.Calendar cal = new java.util.GregorianCalendar(paris);
        boolean smooth = true;
        int repaints = 0;
        String key = "";
        for (int[] day : new int[][]{{3, 20}, {6, 21}, {10, 20}, {12, 21}}) { // minute par minute : jamais de saut de couleur
            cal.clear();
            cal.set(2026, day[0] - 1, day[1], 0, 0);
            float shadeBefore = -1, darkBefore = -1;
            for (int min = 0; min < 1440; min++, cal.add(java.util.Calendar.MINUTE, 1)) {
                Light l = Light.at(cal, 48.8566, 2.3522);
                float shade = l.pick(0, 60, 150, 150, 255);
                if (shadeBefore >= 0 && (Math.abs(shade - shadeBefore) > 4 || Math.abs(l.dark() - darkBefore) > .06f)) smooth = false;
                shadeBefore = shade; darkBefore = l.dark();
                if (day[0] == 12 && !l.key().equals(key)) { key = l.key(); repaints++; }
            }
        }
        check("la lumière glisse sans marche, à toutes les saisons", smooth);
        check("au plus une centaine d'images repeintes dans la journée (" + repaints + ")", repaints > 40 && repaints < 130);
        check("moments fixes : l'image telle quelle", Light.of("aube").from == Light.AUBE && Light.of("aube").mix == 0 && Light.of("soir").from == Light.SOIR
                && Light.of("nuit").from == Light.NUIT && Light.of("jour").from == Light.JOUR && Light.of("jour").mix == 0);
        check("nuit polaire, jour polaire : une lumière quand même", Light.at(cal, 78, 15).from <= Light.BLEUE && Light.at(cal, -78, 15).from >= Light.AUBE);
        check("l'humeur ne change de clé que si l'image change", Mood.of(mai, 2, 12, 10, true).key().equals(Mood.of(mai, 2, 14, 11, true).key())
                && !Mood.of(mai, 2, 12, 10, true).key().equals(Mood.of(mai, 63, 12, 10, true).key()));
        vol(paris);
        check("décembre = fêtes", Sky.festive(new java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 15)));
        check("juillet ≠ fêtes", !Sky.festive(new java.util.GregorianCalendar(2026, java.util.Calendar.JULY, 15)));

        System.out.println(ok + " tests réussis, " + ko + " échec(s)");
        if (ko > 0) System.exit(1);
    }

    private static HomeAssistant.Entity ha(String id, String name, String state, int level, String area, String kind) {
        HomeAssistant.Entity e = new HomeAssistant.Entity(id, name, state, level, 0, area, level >= 0 && id.startsWith("light."), kind.equals("groupe"));
        if (!kind.equals("groupe")) e.kind = kind;
        return e;
    }

    private static String all(java.util.List<String[]> reqs) {
        StringBuilder b = new StringBuilder();
        for (String[] r : reqs) b.append(r[0]).append(r[1]).append('\n');
        return b.toString();
    }

    private static void filmTests() {
        java.util.List<HomeAssistant.Entity> l = new java.util.ArrayList<>();
        l.add(ha("light.salon", "Salon", "on", 80, "Salon", "groupe"));
        l.add(ha("light.lampe", "Lampe", "on", 60, "Salon", ""));
        l.add(ha("light.guirlande", "Guirlande", "on", -1, "Salon", ""));
        l.add(ha("light.veilleuse", "Veilleuse", "on", 5, "Salon", ""));
        l.add(ha("light.plafond", "Plafond", "off", 0, "Salon", ""));
        l.add(ha("light.bebe", "Chambre bébé", "on", 20, "Chambre", ""));
        l.add(ha("cover.volet", "Baie", "open", 100, "Salon", "shutter"));
        l.add(ha("cover.volet_ferme", "Volet nord", "closed", 0, "Salon", ""));
        l.add(ha("cover.volet_sud", "Volet sud", "open", 100, "Salon", ""));
        l.add(ha("cover.garage", "Porte de garage", "open", 100, "Salon", "garage"));
        l.add(ha("cover.portail", "Portail", "open", 100, "Salon", ""));
        l.add(ha("cover.chambre", "Volet chambre", "open", 100, "Chambre", "shutter"));
        check("soirée film : le salon deviné, une pièce choisie respectée, une pièce disparue ne touche à rien",
                FilmPlan.room(l, "").equals("Salon") && FilmPlan.room(l, "Chambre").equals("Chambre") && FilmPlan.room(l, "Grenier").isEmpty() && FilmPlan.room(null, "").isEmpty());
        String d = all(FilmPlan.dim(l, "Salon"));
        check("soirée film : les ampoules allumées baissent, celles sans variateur s'éteignent", d.contains("turn_on{\"entity_id\":\"light.lampe\",\"brightness_pct\":10}")
                && d.contains("turn_off{\"entity_id\":\"light.guirlande\"}"));
        check("soirée film : jamais une lumière éteinte, déjà basse, d'une autre pièce, ni un groupe qui rallumerait les siennes",
                !d.contains("plafond") && !d.contains("veilleuse") && !d.contains("bebe") && !d.contains("light.salon"));
        String c = all(FilmPlan.close(l, "Salon"));
        check("soirée film : les volets ouverts de la pièce se ferment, jamais un garage ni un portail", c.contains("cover.volet\"") && c.contains("cover.volet_sud")
                && !c.contains("garage") && !c.contains("portail") && !c.contains("chambre") && !c.contains("volet_ferme"));
        String u = all(FilmPlan.undim(l, "Salon"));
        check("soirée film : la lumière revient comme avant", u.contains("light.lampe\",\"brightness_pct\":60") && u.contains("turn_on{\"entity_id\":\"light.guirlande\"}") && !u.contains("plafond"));
        check("soirée film : sans pièce connue, rien n'est envoyé", FilmPlan.dim(l, "").isEmpty() && FilmPlan.close(l, "").isEmpty() && FilmPlan.undim(l, "").isEmpty());
    }

    private static void doorTests() {
        java.util.List<String[]> cams = new java.util.ArrayList<>();
        cams.add(new String[]{"camera.chambre_bebe", "Chambre bébé"});
        check("sonnette : jamais une caméra au hasard", AlertPolicy.camera("", "event.sonnette", "Sonnette", cams).isEmpty());
        cams.add(new String[]{"camera.jardin", "Jardin"});
        cams.add(new String[]{"camera.entree", "Porte d'entrée"});
        check("sonnette : la caméra de la porte est trouvée", AlertPolicy.camera("", "binary_sensor.carillon", "Carillon", cams).equals("camera.entree"));
        cams.add(new String[]{"camera.g4_doorbell", "G4 Doorbell"});
        check("sonnette : la caméra du même appareil passe devant", AlertPolicy.camera("", "event.g4_doorbell_sonnerie", "G4 Doorbell", cams).equals("camera.g4_doorbell"));
        check("sonnette : la caméra choisie passe avant tout, un identifiant douteux est refusé", AlertPolicy.camera("camera.jardin", "event.sonnette", "", cams).equals("camera.jardin")
                && AlertPolicy.camera("camera.x/../../api", "event.sonnette", "", cams).isEmpty() && !AlertPolicy.validCamera("light.salon"));
    }

    private static void logoTests() {
        int w = 160, h = 90;
        int[] flat = new int[w * h], photo = new int[w * h];
        java.util.Random r = new java.util.Random(4);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            boolean logo = x > 50 && x < 110 && y > 35 && y < 55;
            flat[y * w + x] = logo ? 0xFFE50914 : 0xFF101010;
            photo[y * w + x] = 0xFF000000 | r.nextInt(0x1000000);
        }
        int[] m = LogoCut.matte(flat, w, h);
        check("icônes : le logo se détache d'une bannière unie", m != null && (m[45 * w + 80] >>> 24) > 200 && (m[45 * w + 80] & 0xFFFFFF) == 0xFFFFFF && (m[10 * w + 10] >>> 24) < 20);
        check("icônes : une bannière trop chargée garde le nom de l'appli", LogoCut.matte(photo, w, h) == null);
        // un logo qui touche le bord droit (Netflix, Crunchyroll) ne doit pas s'étirer avec la carte ouverte
        int[] touch = new int[w * h], shade = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            touch[y * w + x] = x > 20 && y > 30 && y < 60 ? 0xFFE50914 : 0xFFFFFFFF;
            shade[y * w + x] = 0xFF000000 | y << 8;
        }
        int[] cut = LogoCut.matte(touch, w, h);
        check("icônes : au repos aussi, le logo collé au bord est net", cut != null && (cut[45 * w + 10] >>> 24) < 20 && (cut[45 * w + 100] >>> 24) > 200);
        LogoCut.clearEdge(touch, w, h);
        LogoCut.clearEdge(shade, w, h);
        LogoCut.clearEdge(photo, w, h);
        boolean clean = true, kept = true, calm = true;
        for (int y = 0; y < h; y++) {
            clean &= touch[y * w + w - 1] == 0xFFFFFFFF;
            kept &= shade[y * w + w - 1] == (0xFF000000 | y << 8);
            if (y > 0) calm &= Math.abs((photo[y * w + w - 1] & 255) - (photo[(y - 1) * w + w - 1] & 255)) < 12;
        }
        check("icônes : un logo collé au bord ne bave pas", clean && touch[45 * w + w - 12] == 0xFFE50914);
        check("icônes : le dégradé d'une bannière se prolonge tel quel, une photo en couleur calme", kept && calm);
        int[] square = new int[64 * 64];
        java.util.Arrays.fill(square, 0xFF2040A0);
        for (int y = 24; y < 40; y++) for (int x = 24; x < 40; x++) square[y * 64 + x] = 0xFFFFFFFF;
        square[0] = square[63] = 0; // coins arrondis
        check("icônes : le carré uni d'une icône est reconnu, pas un logo sur du transparent", LogoCut.plate(square, 64, 64) == 0xFF2040A0 && LogoCut.plate(new int[64 * 64], 64, 64) == 0);
    }
}
