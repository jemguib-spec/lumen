// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Context;
import java.io.*;
import java.lang.reflect.Proxy;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * Un téléphone et la TV dans le même programme, avec le vrai serveur (PhoneServer) et de vrais
 * sockets : un seul scan du QR code doit suffire, quoi qu'il arrive ensuite (film de deux heures, TV
 * en veille, Lumen redémarré, nouvelle adresse Wi-Fi), et les protections doivent tenir.
 * Android est remplacé par des doublures (tests/doublures). Lancé par tests/run.sh.
 */
public class TelephoneRelie {
  static int ok, ko;
  static void check(String n, boolean c) { if (c) ok++; else { ko++; System.out.println("ÉCHEC : téléphone relié : " + n); } }

  /** La TV : ses réglages survivent aux redémarrages, pas le serveur. */
  static final Context ctx = new Context();
  static final List<String> keys = Collections.synchronizedList(new ArrayList<>());
  static volatile boolean allow = true, remember = true;
  static volatile int asked;
  static PhoneServer tv;

  static PhoneServer boot() {
    final Prefs prefs = new Prefs(ctx);
    final AppRepo repo = new AppRepo(ctx);
    final Online online = new Online(ctx, prefs);
    PhoneServer.Host host = (PhoneServer.Host) Proxy.newProxyInstance(TelephoneRelie.class.getClassLoader(), new Class<?>[]{PhoneServer.Host.class}, (p, m, a) -> {
      switch (m.getName()) {
        case "prefs": return prefs;
        case "repo": return repo;
        case "online": return online;
        case "onTvHome": return true;
        case "ambianceState": return new int[]{-1, 0, 0};
        case "phoneKey": keys.add((String) a[0]); return "{\"ok\":true}";
        case "askPhoneApproval": asked++; ((PhoneServer.Approval) a[1]).answer(allow, remember); return null;
        default: return m.getReturnType() == boolean.class ? (Object) false : null;
      }
    });
    return new PhoneServer(ctx, host);
  }

  /** Comme sur la TV : tout se passe sur le fil principal. */
  static <T> T onMain(Callable<T> c) throws Exception {
    FutureTask<T> f = new FutureTask<>(c); new android.os.Handler(null).post(f); return f.get(10, TimeUnit.SECONDS);
  }
  static void onMain(Runnable r) throws Exception { onMain(() -> { r.run(); return null; }); }
  static void restart() throws Exception { onMain(() -> { tv.close(); tv = boot(); tv.resume(); }); }

  // ---- le téléphone
  static String token, key, cookie, from = "127.0.0.5", host;
  static long seq;
  static long next() { return seq = Math.max(seq + 1, FakeNet.now() * 1000); }

  /** Réponse « code corps », ou null si la TV est injoignable. */
  static String send(String method, String path, long n, String withKey, String... more) {
    try (Socket s = new Socket()) {
      s.bind(new InetSocketAddress(from, 0));
      s.connect(new InetSocketAddress("127.0.0.1", Integer.parseInt(host.split(":")[1])), 2000);
      s.setSoTimeout(5000);
      StringBuilder b = new StringBuilder(method + " " + path + " HTTP/1.1\r\nHost: " + host + "\r\nX-Lumen: 1\r\n");
      if (cookie != null) b.append("Cookie: ").append(cookie).append("\r\n");
      if (withKey != null) b.append("X-Lumen-Seq: ").append(n).append("\r\nX-Lumen-Sig: ")
          .append(Signer.hmacHex(withKey.getBytes("UTF-8"), Signer.httpMessage(method, path, n, Signer.sha256Hex(new byte[0])))).append("\r\n");
      for (String h : more) b.append(h).append("\r\n");
      s.getOutputStream().write((b + "\r\n").getBytes("UTF-8"));
      ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] buf = new byte[4096]; int c;
      while ((c = s.getInputStream().read(buf)) > 0) o.write(buf, 0, c);
      String r = o.toString("UTF-8");
      if (r.isEmpty()) return null;
      for (String l : r.split("\r\n")) if (l.startsWith("Set-Cookie: ")) cookie = l.substring(12).split(";")[0];
      return r.split(" ")[1] + " " + r.substring(r.indexOf("\r\n\r\n") + 4);
    } catch (Exception e) { return null; }
  }
  /** Une touche, comme la page : si le numéro est dépassé, elle repart de celui de la TV. */
  static boolean press(String k) {
    int before = keys.size();
    String r = send("POST", "/api/key?k=" + k, next(), key);
    if (r != null && r.startsWith("409")) { seq = Math.max(seq, Long.parseLong(r.replaceAll(".*\"seq\":(\\d+).*", "$1"))); r = send("POST", "/api/key?k=" + k, next(), key); }
    return r != null && r.startsWith("200") && keys.size() == before + 1 && keys.get(before).equals(k);
  }
  static boolean soon(Callable<Boolean> c) throws Exception { for (int i = 0; i < 60; i++) { if (c.call()) return true; Thread.sleep(50); } return false; }
  static void scan() throws Exception {
    String url = onMain(() -> tv.start());
    host = url.substring(7, url.indexOf("/#"));
    String[] f = url.substring(url.indexOf('#') + 1).split("\\.");
    token = f[0]; key = f[1]; cookie = null;
    send("POST", "/api/session", 0, null, "X-Lumen-Token: " + token, "X-Lumen-Id: " + "a".repeat(32));
  }

  public static void main(String[] args) throws Exception {
    tv = onMain(() -> boot());
    scan();
    check("touche après le scan", soon(() -> press("up")));

    Thread.sleep(1500); // au-delà du délai d'arrêt sans activité (raccourci par run.sh)
    check("toujours relié après un long silence (film)", press("down"));
    FakeNet.ahead += 2 * 3_600_000L;
    check("toujours relié deux heures plus tard", press("left"));

    onMain(() -> tv.suspend());
    check("TV en veille : plus rien n'écoute", send("GET", "/api/state", next(), key) == null);
    onMain(() -> tv.resume());
    check("relié au réveil de la TV, sans QR code", soon(() -> press("ok")));

    long used = next();
    String captured = send("POST", "/api/key?k=home", used, key);
    check("requête signée acceptée une fois", captured != null && captured.startsWith("200"));
    restart();
    check("relié après un redémarrage de Lumen, sans QR code", soon(() -> press("right")));
    int n = keys.size();
    String again = send("POST", "/api/key?k=home", used, key);
    check("requête captée avant le redémarrage : jamais rejouée", again != null && again.startsWith("409") && keys.size() == n);

    FakeNet.down = true;
    onMain(() -> tv.stop()); // Android ferme l'écoute quand le Wi-Fi tombe
    Thread.sleep(400);
    FakeNet.down = false;
    check("relié au retour du Wi-Fi", soon(() -> press("up")));

    from = "127.0.0.6";
    String stolen = send("GET", "/api/state", next(), "x".repeat(32));
    check("cookie volé sans la clé, autre appareil : refusé", stolen != null && stolen.startsWith("401"));
    check("nouvelle adresse Wi-Fi du téléphone : suivie", press("down"));

    String good = cookie;
    for (int i = 0; i < 20; i++) { cookie = "lumen_s=" + "z".repeat(32); send("GET", "/api/icon?key=x", 0, null); }
    for (int i = 0; i < 20; i++) send("POST", "/api/session", 0, null, "X-Lumen-Token: faux");
    cookie = good;
    check("un autre appareil qui insiste ne déconnecte pas le téléphone", press("left"));

    FakeNet.ahead += PhoneAuth.SESSION_IDLE_MS + 60_000;
    check("téléphone mémorisé : encore relié le lendemain", press("ok"));
    onMain(() -> tv.forgetPhones());
    FakeNet.ahead += PhoneAuth.SESSION_IDLE_MS + 60_000;
    check("« Oublier les téléphones » : plus relié le lendemain", !press("ok"));

    asked = 0; allow = false;
    scan();
    Thread.sleep(200);
    String r = send("GET", "/api/state", next(), key);
    check("refusé sur la TV : la page l'apprend (401)", r != null && r.startsWith("401"));
    check("ancien téléphone oublié : la TV redemande", asked == 1);
    allow = true; remember = false;
    scan();
    check("nouveau téléphone accepté", soon(() -> press("up")));
    onMain(() -> tv.disconnect());
    r = send("GET", "/api/state", next(), key);
    check("déconnecté depuis la TV : la page l'apprend (401)", r != null && r.startsWith("401"));
    check("déconnecté depuis la TV : arrêt ensuite", soon(() -> !tv.running()));
    restart();
    Thread.sleep(200);
    check("déconnecté : rien ne revient après un redémarrage", !tv.running());

    System.out.println("Téléphone relié : " + ok + " vérifications" + (ko > 0 ? ", " + ko + " échecs" : ""));
    System.exit(ko > 0 ? 1 : 0);
  }
}
