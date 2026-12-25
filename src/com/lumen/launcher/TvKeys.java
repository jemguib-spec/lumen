// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.net.InetAddress;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Touches de télé (chaînes, chiffres, couleurs) envoyées à l'appli à l'écran : par la page du téléphone,
 * et par les boutons de la télécommande qu'on leur a reliés. Une seule liaison pour les deux (GoogleRemote).
 */
final class TvKeys {
    private TvKeys() { }

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    static final Handler UI = new Handler(Looper.getMainLooper());
    private static GoogleRemote remote;

    interface Done { void with(GoogleRemote.Result r); }

    static synchronized GoogleRemote remote(Context c) {
        if (remote == null) {
            final Prefs p = new Prefs(c.getApplicationContext());
            InetAddress loop = null;
            try { loop = InetAddress.getByName("127.0.0.1"); } catch (Exception ignored) { }
            remote = new GoogleRemote(new GoogleRemote.Store() {
                @Override public String load() { return p.tvRemote(); }
                @Override public void save(String v) { p.setTvRemote(v); }
            }, GoogleRemote.KEY_PORT, GoogleRemote.PAIR_PORT, loop, PhoneServer.localAddress());
        }
        return remote;
    }

    /** Le service de télécommande de Google est-il sur cette TV ? (absent sur Fire TV, par exemple) */
    static boolean available(Context c) {
        try { return c.getPackageManager().getApplicationInfo("com.google.android.tv.remote.service", 0).enabled; }
        catch (Exception e) { return false; }
    }

    // ---- une touche envoyée revient au service d'accessibilité comme si on l'avait pressée : la relire
    // relancerait la fonction qui lui est reliée, sans fin

    private static final long ECHO_MS = 1500;
    private static final ConcurrentHashMap<Integer, Long> SENT = new ConcurrentHashMap<>();

    static boolean echo(int code) {
        Long at = SENT.get(code);
        return at != null && SystemClock.uptimeMillis() - at < ECHO_MS;
    }

    /** Appuie sur la touche. Jamais sur le fil d'affichage. */
    static GoogleRemote.Result press(Context c, int code) {
        SENT.put(code, SystemClock.uptimeMillis());
        GoogleRemote.Result r = remote(c).press(code);
        SENT.put(code, SystemClock.uptimeMillis()); // l'ouverture de la connexion a pu prendre du temps
        return r;
    }

    /** Depuis un bouton de la télécommande : si la TV n'est pas encore reliée, elle affiche son code. */
    static void send(final Context c, final int code) {
        IO.execute(new Runnable() {
            @Override public void run() {
                final GoogleRemote.Result r = press(c, code);
                if (r == GoogleRemote.Result.OK) return;
                UI.post(new Runnable() {
                    @Override public void run() { if (r == GoogleRemote.Result.UNPAIRED) link(c); else down(); }
                });
            }
        });
    }

    /** Fait afficher son code à la TV, puis le pavé pour le recopier. Sans effet si c'est déjà relié. */
    static void link(final Context c) {
        if (!RemoteService.connected()) return;
        ask(c, new Done() {
            @Override public void with(GoogleRemote.Result r) { if (r == GoogleRemote.Result.OK) TvPad.code(c); else down(); }
        });
    }

    private static void ask(final Context c, final Done done) {
        IO.execute(new Runnable() {
            @Override public void run() {
                final GoogleRemote.Result r = remote(c).startPairing();
                UI.post(new Runnable() { @Override public void run() { done.with(r); } });
            }
        });
    }

    static void finish(final Context c, final String code, final Done done) {
        IO.execute(new Runnable() {
            @Override public void run() {
                final GoogleRemote.Result r = remote(c).finishPairing(code);
                UI.post(new Runnable() { @Override public void run() { done.with(r); } });
            }
        });
    }

    static void cancel(final Context c) {
        IO.execute(new Runnable() { @Override public void run() { remote(c).cancelPairing(); } });
    }

    private static void down() {
        RemoteService.showBanner(L.t("Touches de télé"), L.t("La TV ne répond pas. Redémarre-la, puis réessaie."), Palette.DANGER, 4000);
    }
}
