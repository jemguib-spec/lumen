// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Lecture des états de Home Assistant (/api/states). */
final class HaStates {
    private HaStates() { }

    static List<HomeAssistant.Entity> load(String base, String token) throws Exception {
        List<HomeAssistant.Entity> l = parseStates(HomeAssistant.request(base, token, "GET", "/api/states", null), areas(base, token));
        cache = l;
        cacheTime = System.currentTimeMillis();
        return l;
    }

    private static volatile Map<String, String> areaCache;
    private static volatile long areaTime;
    private static volatile String areaBase = "";

    /** Pièces des appareils, relues toutes les 10 minutes ; sans réponse (vieux Home Assistant…) : pas de pièces. */
    private static Map<String, String> areas(String base, String token) {
        long now = System.currentTimeMillis();
        if (areaCache != null && areaBase.equals(base) && now - areaTime < 600_000) return areaCache;
        Map<String, String> got = null;
        try { got = HomeAssistant.parseAreas(HomeAssistant.request(base, token, "POST", "/api/template", HomeAssistant.AREA_BODY)); }
        catch (Exception ignored) { }
        if (got == null) got = areaCache != null && areaBase.equals(base) ? areaCache : new HashMap<String, String>();
        areaCache = got;
        areaBase = base;
        areaTime = now;
        return got;
    }

    // dernier état connu (recherche : pas d'attente réseau à chaque lettre)
    private static volatile List<HomeAssistant.Entity> cache;
    private static volatile long cacheTime;
    private static volatile boolean loading;

    static List<HomeAssistant.Entity> cached() { return cache; }
    static boolean stale() { return System.currentTimeMillis() - cacheTime > 60_000; }
    static void invalidate() { cacheTime = 0; }

    /** Relit les états en arrière-plan (une seule lecture à la fois), puis prévient. */
    static void refresh(final String base, final String token, final Runnable done) {
        if (loading) return;
        loading = true;
        new Thread(new Runnable() {
            @Override public void run() {
                try { load(base, token); if (done != null) done.run(); }
                catch (Exception ignored) { }
                finally { loading = false; }
            }
        }, "lumen-ha-search").start();
    }

    /** Nombre d'un attribut, NaN s'il manque ou n'en est pas un. */
    private static double num(JSONObject at, String k) {
        if (!at.has(k) || at.isNull(k)) return Double.NaN;
        double v = at.optDouble(k, Double.NaN);
        return Double.isInfinite(v) ? Double.NaN : v;
    }

    private static int pct(double v) { return (int) Math.max(0, Math.min(100, Math.round(v))); }
    private static int byteOf(JSONArray a, int i) { return Math.max(0, Math.min(255, a.optInt(i, 0))); }

    /** Réponse de /api/states → appareils pilotables, triés par type puis par nom. */
    static List<HomeAssistant.Entity> parseStates(String json) throws Exception { return parseStates(json, null); }

    static List<HomeAssistant.Entity> parseStates(String json, Map<String, String> areas) throws Exception {
        JSONArray a = new JSONArray(json);
        List<HomeAssistant.Entity> out = new ArrayList<>();
        for (int i = 0; i < a.length() && i < 5000; i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("entity_id");
            if (!HomeAssistant.validEntityId(id)) continue;
            JSONObject at = o.optJSONObject("attributes");
            if (at != null && at.optBoolean("hidden", false)) continue;
            // capteurs : seulement les températures et l'humidité (une maison en compte des centaines d'autres)
            String kind = at == null ? "" : at.optString("device_class", "");
            if (id.startsWith("sensor.") && !"temperature".equals(kind) && !"humidity".equals(kind)) continue;
            String name = at == null ? "" : at.optString("friendly_name", "");
            if (name.trim().isEmpty()) name = id.substring(id.indexOf('.') + 1).replace('_', ' ');
            name = HomeAssistant.clean(name, 60);
            int level = -1, color = 0, minK = 2200, maxK = 6500, kelvin = -1;
            boolean dim = false, group = false, whites = false, colorful = false;
            if (at != null) {
                if (id.startsWith("light.")) {
                    // un groupe annonce ses ampoules (« entity_id ») ; les pièces et zones Hue se déclarent comme telles
                    JSONArray members = at.optJSONArray("entity_id");
                    group = members != null && members.length() > 0 || at.optBoolean("is_hue_group", false);
                    if (at.has("brightness") && !at.isNull("brightness")) level = (int) Math.round(at.optDouble("brightness", 0) * 100 / 255.0);
                    JSONArray modes = at.optJSONArray("supported_color_modes");
                    if (modes == null) dim = level >= 0;
                    else for (int m = 0; m < modes.length(); m++) {
                        String md = modes.optString(m);
                        if (!"onoff".equals(md)) dim = true;
                        if ("color_temp".equals(md)) whites = true;
                        if ("hs".equals(md) || "rgb".equals(md) || "rgbw".equals(md) || "rgbww".equals(md) || "xy".equals(md)) colorful = true;
                    }
                    if (at.has("min_color_temp_kelvin") && !at.isNull("min_color_temp_kelvin")) minK = at.optInt("min_color_temp_kelvin", minK);
                    if (at.has("max_color_temp_kelvin") && !at.isNull("max_color_temp_kelvin")) maxK = at.optInt("max_color_temp_kelvin", maxK);
                    if (at.has("color_temp_kelvin") && !at.isNull("color_temp_kelvin")) kelvin = at.optInt("color_temp_kelvin", -1);
                    // en blanc (color_mode « color_temp »), la couleur rvb annoncée est une approximation trop orangée :
                    // le blanc à l'écran vient de sa température en kelvins, plus fidèle à l'ampoule
                    JSONArray rgb = at.optJSONArray("rgb_color");
                    boolean white = "color_temp".equals(at.optString("color_mode", "")) && at.has("color_temp_kelvin") && !at.isNull("color_temp_kelvin");
                    if (white) color = HomeAssistant.kelvinColor(at.optInt("color_temp_kelvin", 3000));
                    else if (rgb != null && rgb.length() >= 3) color = 0xFF000000 | (byteOf(rgb, 0) << 16) | (byteOf(rgb, 1) << 8) | byteOf(rgb, 2);
                    else if (at.has("color_temp_kelvin") && !at.isNull("color_temp_kelvin")) color = HomeAssistant.kelvinColor(at.optInt("color_temp_kelvin", 3000));
                } else if (id.startsWith("cover.")) {
                    if (at.has("current_position") && !at.isNull("current_position")) level = pct(at.optDouble("current_position", 0));
                } else if (id.startsWith("fan.")) {
                    if (at.has("percentage") && !at.isNull("percentage")) level = pct(at.optDouble("percentage", 0));
                }
            }
            String area = areas == null ? null : areas.get(id);
            if (group && (area == null || area.isEmpty())) {
                List<String> ids = new ArrayList<>();
                JSONArray members = at.optJSONArray("entity_id");
                for (int m = 0; members != null && m < members.length() && m < 200; m++) ids.add(members.optString(m));
                area = HomeAssistant.groupArea(name, ids, areas);
            }
            String state = HomeAssistant.clean(o.optString("state", ""), 30);
            HomeAssistant.Entity e = new HomeAssistant.Entity(id, name, state, level, color, area, dim, group);
            if (id.startsWith("light.")) {
                e.whites = whites;
                e.colors = colorful;
                if (minK >= 1000 && maxK <= 12000 && minK < maxK) { e.minK = minK; e.maxK = maxK; }
                e.kelvin = kelvin;
            }
            if (at != null && id.startsWith("climate.")) {
                e.current = num(at, "current_temperature");
                e.target = num(at, "temperature"); // NaN en mode « plage » (deux consignes) : pas de réglage depuis la TV
                double lo = num(at, "min_temp"), hi = num(at, "max_temp"), st = num(at, "target_temp_step");
                if (!Double.isNaN(lo) && !Double.isNaN(hi) && lo < hi) { e.min = lo; e.max = hi; }
                if (!Double.isNaN(st) && st > 0 && st <= 5) e.step = st;
                else if (e.max > 50) e.step = 1; // Fahrenheit : degré entier
                e.action = HomeAssistant.clean(at.optString("hvac_action", ""), 20);
                JSONArray pm = at.optJSONArray("preset_modes");
                List<String> ps = new ArrayList<>();
                for (int k = 0; pm != null && k < pm.length() && ps.size() < 6; k++) {
                    String v = pm.optString(k, "");
                    if (HomeAssistant.validPreset(v) && !"none".equalsIgnoreCase(v)) ps.add(v);
                }
                e.presets = ps.toArray(new String[0]);
                String cur = at.optString("preset_mode", "");
                e.preset = HomeAssistant.validPreset(cur) ? cur : "";
            } else if (id.startsWith("cover.")) {
                e.kind = HomeAssistant.clean(kind, 20);
            } else if (id.startsWith("sensor.")) {
                e.kind = kind;
                e.unit = at == null ? "" : HomeAssistant.clean(at.optString("unit_of_measurement", ""), 6);
                try { e.value = Double.parseDouble(state); } catch (NumberFormatException ignored) { }
                if (Double.isInfinite(e.value)) e.value = Double.NaN;
            }
            out.add(e);
        }
        Collections.sort(out, new Comparator<HomeAssistant.Entity>() {
            @Override public int compare(HomeAssistant.Entity x, HomeAssistant.Entity y) {
                int d = HomeAssistant.DOMAINS.indexOf(x.domain) - HomeAssistant.DOMAINS.indexOf(y.domain);
                return d != 0 ? d : x.name.compareToIgnoreCase(y.name);
            }
        });
        return out;
    }

}
