// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Surveille, TV allumée, les capteurs d'alerte de Home Assistant (AlertPolicy) : une petite
 * requête toutes les quelques secondes pour leur seul état, la liste complète toutes les 10 minutes.
 * Une porte qui s'ouvre, une fuite, la sonnette : un message sur l'accueil, ou un bandeau par-dessus
 * l'appli à l'écran (service « Lumen télécommande ») ; pour la sonnette, l'image de la porte
 * (DoorCamera). Rien n'est enregistré ni envoyé ailleurs.
 */
final class HouseAlerts {
    private static final long EVERY_MS = 5000, IDLE_MS = 60_000, DISCOVER_MS = 600_000;
    private static final int MAX = 40;

    private final MainActivity a;
    private final java.util.concurrent.ExecutorService io = java.util.concurrent.Executors.newSingleThreadExecutor();
    /** Capteurs suivis : identifiant → { genre, nom }. */
    private final Map<String, String[]> watched = new LinkedHashMap<>();
    private final Map<String, String> last = new HashMap<>();
    private long discovered;
    private String base = "";
    private boolean running;

    HouseAlerts(MainActivity a) { this.a = a; }

    void start() {
        if (running) return;
        running = true;
        a.h.postDelayed(tick, 15_000);
    }

    void stop() {
        running = false;
        a.h.removeCallbacks(tick);
        io.shutdownNow();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            boolean on = a.prefs.haConfigured() && a.prefs.haAlerts() && screenOn();
            if (!running) return;
            if (!on) { a.h.postDelayed(this, IDLE_MS); return; }
            final String url = a.prefs.haUrl(), token = a.prefs.haToken();
            io.execute(new Runnable() {
                @Override public void run() {
                    try { poll(url, token); } catch (Exception ignored) { }
                    if (running) a.h.postDelayed(tick, EVERY_MS);
                }
            });
        }
    };

    private boolean screenOn() {
        try { return ((android.os.PowerManager) a.getSystemService(android.content.Context.POWER_SERVICE)).isInteractive(); }
        catch (Exception e) { return true; }
    }

    private void poll(String url, String token) throws Exception {
        long now = System.currentTimeMillis();
        if (!url.equals(base) || now - discovered > DISCOVER_MS) discover(url, token);
        if (watched.isEmpty()) return;
        // une seule petite requête : l'état des seuls capteurs suivis (identifiants déjà vérifiés)
        StringBuilder ids = new StringBuilder();
        for (String id : watched.keySet()) ids.append(ids.length() == 0 ? "" : ",").append('\'').append(id).append('\'');
        String body = "{\"template\":\"{% for e in [" + ids + "] %}{{ e }}={{ states(e) }};{% endfor %}\"}";
        String text = HomeAssistant.request(url, token, "POST", "/api/template", body);
        for (String part : text.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            String id = part.substring(0, eq).trim(), st = HomeAssistant.clean(part.substring(eq + 1), 40);
            String[] w = watched.get(id);
            if (w == null) continue;
            String before = last.put(id, st);
            if (AlertPolicy.fires(id, w[0], before, st)) show(w[0], w[1], id);
        }
    }

    private void discover(String url, String token) throws Exception {
        JSONArray all = new JSONArray(HomeAssistant.request(url, token, "GET", "/api/states", null));
        DoorCamera.remember(all);
        Map<String, String[]> found = new LinkedHashMap<>();
        for (int i = 0; i < all.length() && found.size() < MAX; i++) {
            JSONObject o = all.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("entity_id");
            JSONObject at = o.optJSONObject("attributes");
            String name = at == null ? "" : HomeAssistant.clean(at.optString("friendly_name", ""), 60);
            String kind = AlertPolicy.kind(id, at == null ? "" : at.optString("device_class", ""), name);
            if (kind == null) continue;
            found.put(id, new String[]{kind, name.isEmpty() ? id.substring(id.indexOf('.') + 1).replace('_', ' ') : name});
            if (!last.containsKey(id)) last.put(id, HomeAssistant.clean(o.optString("state", ""), 40)); // point de départ : pas d'alerte
        }
        watched.clear();
        watched.putAll(found);
        discovered = System.currentTimeMillis();
        base = url;
    }

    private void show(final String kind, final String name, final String id) {
        a.h.post(new Runnable() {
            @Override public void run() {
                String title = L.t(AlertPolicy.title(kind)) + (AlertPolicy.BELL.equals(kind) ? "" : " : " + name);
                String sub = AlertPolicy.BELL.equals(kind) ? name : L.t("Maison");
                a.feed(Feed.HOUSE, title, sub, "home");
                if (AlertPolicy.BELL.equals(kind) && DoorCamera.show(a, title, sub, DoorCamera.forBell(a.prefs, id, name))) {
                    if (a.resumedNow) Sounds.get(a).tock();
                    return; // la caméra dit déjà qui sonne
                }
                if (a.resumedNow) {
                    Sounds.get(a).tock();
                    a.showNotice(title, 8000);
                } else {
                    RemoteService.showBanner(title, sub, AlertPolicy.color(kind), 8000);
                }
            }
        });
    }
}
