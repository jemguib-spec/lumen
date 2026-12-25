package com.lumen.launcher;

import java.io.IOException;
import java.net.InetAddress;
import java.security.interfaces.RSAPublicKey;
import java.security.MessageDigest;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/** Chaînes, chiffres, couleurs : GoogleRemote face à un faux service de télécommande de Google, vrais sockets chiffrés. */
public class GoogleRemoteTest {
    static int n = 0;
    static void check(String what, boolean ok) { if (!ok) { System.out.println("ÉCHEC : " + what); System.exit(1); } n++; }

    static volatile String shown = "";
    static volatile boolean trusted = false, dropNext = false;
    static volatile int hello = 0;
    static final List<Long> keys = new CopyOnWriteArrayList<>();
    static final List<Long> pongs = new CopyOnWriteArrayList<>();
    static GoogleRemote.Identity tv;

    static SSLServerSocket listen() throws Exception {
        SSLContext c = SSLContext.getInstance("TLS");
        c.init(new KeyManager[]{tv}, new TrustManager[]{new X509TrustManager() {
            public void checkClientTrusted(java.security.cert.X509Certificate[] x, String t) { }
            public void checkServerTrusted(java.security.cert.X509Certificate[] x, String t) { }
            public java.security.cert.X509Certificate[] getAcceptedIssuers() { return new java.security.cert.X509Certificate[0]; }
        }}, null);
        SSLServerSocket s = (SSLServerSocket) c.getServerSocketFactory().createServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        s.setNeedClientAuth(true);
        return s;
    }

    interface Talk { void with(SSLSocket s) throws Exception; }
    static void serve(final SSLServerSocket ss, final Talk t) {
        Thread th = new Thread(() -> { while (true) try {
            SSLSocket s = (SSLSocket) ss.accept();
            Thread one = new Thread(() -> { try (SSLSocket c = s) { t.with(c); } catch (Exception ignored) { } }); // une connexion ne bloque pas les autres
            one.setDaemon(true);
            one.start();
        } catch (IOException e) { return; } });
        th.setDaemon(true);
        th.start();
    }

    static GoogleRemote.Msg ok() { return new GoogleRemote.Msg().num(1, 2).num(2, 200); }
    static byte[] big(java.math.BigInteger b) { byte[] v = b.toByteArray(); return v[0] == 0 ? java.util.Arrays.copyOfRange(v, 1, v.length) : v; }

    static void pair(SSLSocket s) throws Exception {
        byte[] m = GoogleRemote.read(s.getInputStream());
        check("liaison : Lumen se présente", "Lumen".equals(new String(GoogleRemote.bytes(GoogleRemote.bytes(m, 10), 2), "UTF-8")));
        GoogleRemote.write(s.getOutputStream(), ok().msg(11, new GoogleRemote.Msg()));
        check("liaison : options", GoogleRemote.bytes(GoogleRemote.read(s.getInputStream()), 20) != null);
        GoogleRemote.write(s.getOutputStream(), ok().msg(20, new GoogleRemote.Msg().num(3, 2)));
        check("liaison : configuration", GoogleRemote.bytes(GoogleRemote.read(s.getInputStream()), 30) != null);
        MessageDigest h = MessageDigest.getInstance("SHA-256");
        for (RSAPublicKey k : new RSAPublicKey[]{(RSAPublicKey) s.getSession().getPeerCertificates()[0].getPublicKey(), (RSAPublicKey) tv.cert.getPublicKey()}) {
            h.update(big(k.getModulus())); h.update(big(k.getPublicExponent()));
        }
        h.update(new byte[]{(byte) 0xB1, 0x0C});
        byte[] want = h.digest();
        shown = String.format("%02X", want[0]) + "B10C";
        GoogleRemote.write(s.getOutputStream(), ok().msg(31, new GoogleRemote.Msg()));
        byte[] got = GoogleRemote.bytes(GoogleRemote.bytes(GoogleRemote.read(s.getInputStream()), 40), 1);
        if (!java.util.Arrays.equals(got, want)) { GoogleRemote.write(s.getOutputStream(), new GoogleRemote.Msg().num(1, 2).num(2, 402)); return; }
        trusted = true;
        GoogleRemote.write(s.getOutputStream(), ok().msg(41, new GoogleRemote.Msg()));
    }

    static void remote(SSLSocket s) throws Exception {
        s.startHandshake();
        if (!trusted) return; // le service coupe sans un mot
        hello++;
        GoogleRemote.write(s.getOutputStream(), new GoogleRemote.Msg().msg(1, new GoogleRemote.Msg().num(1, 2 + 1 + 4)));
        while (true) {
            byte[] m = GoogleRemote.read(s.getInputStream()), b;
            if ((b = GoogleRemote.bytes(m, 1)) != null) {
                check("fonctions communes seulement", GoogleRemote.num(b, 1, 0) == 3);
                GoogleRemote.write(s.getOutputStream(), new GoogleRemote.Msg().msg(2, new GoogleRemote.Msg()));
            } else if (GoogleRemote.bytes(m, 2) != null) {
                GoogleRemote.write(s.getOutputStream(), new GoogleRemote.Msg().msg(8, new GoogleRemote.Msg().num(1, 300)));
                GoogleRemote.write(s.getOutputStream(), new GoogleRemote.Msg().msg(40, new GoogleRemote.Msg().num(1, 1)));
            } else if ((b = GoogleRemote.bytes(m, 9)) != null) pongs.add(GoogleRemote.num(b, 1, 0));
            else if ((b = GoogleRemote.bytes(m, 10)) != null) {
                check("appui court", GoogleRemote.num(b, 2, 0) == 3);
                keys.add(GoogleRemote.num(b, 1, 0));
                if (dropNext) { dropNext = false; return; }
            }
        }
    }

    static void until(String what, java.util.function.BooleanSupplier ok) throws Exception {
        for (int i = 0; i < 300 && !ok.getAsBoolean(); i++) Thread.sleep(10);
        check(what, ok.getAsBoolean());
    }

    public static void main(String[] x) throws Exception {
        tv = GoogleRemote.Identity.create();
        SSLServerSocket p = listen(), k = listen();
        serve(p, GoogleRemoteTest::pair);
        serve(k, GoogleRemoteTest::remote);
        final String[] kept = {""};
        GoogleRemote.Store store = new GoogleRemote.Store() { public String load() { return kept[0]; } public void save(String v) { kept[0] = v; } };
        InetAddress lo = InetAddress.getByName("127.0.0.1");
        GoogleRemote r = new GoogleRemote(store, k.getLocalPort(), p.getLocalPort(), lo);

        check("jamais relié : la TV demandera son code", r.press(166) == GoogleRemote.Result.UNPAIRED);
        check("code sans demande", r.finishPairing("ABCDEF") == GoogleRemote.Result.DOWN);
        check("la TV affiche son code", r.startPairing() == GoogleRemote.Result.OK && shown.length() == 6 && !r.paired());
        String wrong = String.format("%02X", Integer.parseInt(shown.substring(0, 2), 16) ^ 1) + "B10C";
        check("mauvais code : on peut le retaper", r.finishPairing(wrong) == GoogleRemote.Result.BAD_CODE && r.finishPairing("12") == GoogleRemote.Result.BAD_CODE && r.finishPairing("ZZZZZZ") == GoogleRemote.Result.BAD_CODE);
        check("bon code, en minuscules", r.finishPairing(shown.toLowerCase()) == GoogleRemote.Result.OK && r.paired());

        for (String name : new String[]{"chup", "chdown", "n0", "n9", "red", "blue"}) check("touche " + name, r.press(PhoneGate.tvCode(name)) == GoogleRemote.Result.OK);
        until("touches reçues dans l'ordre", () -> keys.equals(java.util.Arrays.asList(166L, 167L, 7L, 16L, 183L, 186L)));
        check("une seule connexion pour toutes", hello == 1);
        until("signe de vie rendu", () -> pongs.contains(300L));

        dropNext = true; keys.clear();
        r.press(166);
        until("connexion coupée par la TV", () -> !dropNext);
        Thread.sleep(200);
        check("reconnexion toute seule", r.press(167) == GoogleRemote.Result.OK);
        until("touche reçue après reconnexion", () -> keys.contains(167L) && hello == 2);

        GoogleRemote again = new GoogleRemote(store, k.getLocalPort(), p.getLocalPort(), null, lo);
        check("après un redémarrage de Lumen : toujours relié", again.press(8) == GoogleRemote.Result.OK);
        trusted = false;
        GoogleRemote third = new GoogleRemote(store, k.getLocalPort(), p.getLocalPort(), lo);
        check("oublié par la TV : nouveau code demandé", third.press(8) == GoogleRemote.Result.UNPAIRED);
        k.close(); p.close();
        GoogleRemote off = new GoogleRemote(store, k.getLocalPort(), p.getLocalPort(), lo);
        check("service arrêté : dit clairement", off.press(8) == GoogleRemote.Result.DOWN && off.startPairing() == GoogleRemote.Result.DOWN);

        for (String key : PhoneGate.KEYS) if (PhoneGate.tvCode(key) > 0) check("touche " + key + " reliable à une fonction de Lumen", RemoteKeys.id(PhoneGate.tvCode(key), 0) != null);
        check("flèches et volume : pas par cette voie", PhoneGate.tvCode("up") < 0 && PhoneGate.tvCode("ok") < 0 && PhoneGate.tvCode("volup") < 0);
        System.out.println("Chaînes, chiffres et couleurs : " + n + " vérifications");
    }
}
