// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Home Assistant de la maison (API REST officielle, jeton « longue durée » créé par l'utilisateur).
 *
 * Sécurité :
 * - Seule exception à la liste blanche de Lumen : l'adresse de SON Home Assistant, réglée par lui.
 * - En HTTP (réseau local), l'adresse doit être privée (192.168.x, 10.x…) : le jeton ne part jamais
 *   en clair sur Internet. En HTTPS, n'importe quel hôte (ex. accès à distance Nabu Casa).
 * - Jamais de redirection suivie (le jeton n'irait pas ailleurs).
 * - Actions en liste fermée : allumer/éteindre, scène, script, bouton, volet, lecture, chauffage
 *   (marche/arrêt, température voulue). Les capteurs (température, humidité) sont seulement lus.
 *   Pas de serrure ni d'alarme depuis la TV.
 * - Le jeton n'est jamais renvoyé au téléphone.
 * Java pur, testé (la lecture JSON des états est dans HaStates).
 */
final class HomeAssistant {
    private HomeAssistant() { }

    static final int TIMEOUT_MS = 6000;
    static final int MAX_BODY = 3 << 20;
    /** Domaines pilotables depuis la TV, dans l'ordre d'affichage. */
    static final List<String> DOMAINS = Collections.unmodifiableList(java.util.Arrays.asList(
            "scene", "light", "climate", "sensor", "switch", "fan", "cover", "media_player", "script", "input_boolean", "button"));
    private static final String[] DOMAIN_NAMES = {"Scènes", "Lumières", "Chauffage et climatisation", "Températures et humidité",
            "Prises et interrupteurs", "Ventilateurs", "Volets", "Lecteurs", "Scripts", "Commutateurs", "Boutons"};

    static String domainName(String d) {
        int i = DOMAINS.indexOf(d);
        return i < 0 ? d : DOMAIN_NAMES[i];
    }

    // ------------------------------------------------------------------ adresse et jeton

    /**
     * « homeassistant.local:8123 », « 192.168.1.20:8123 », « https://maison.ui.nabu.casa » → adresse
     * de base normalisée (« http://192.168.1.20:8123 »), ou null si refusée.
     */
    static String normalizeUrl(String in) {
        if (in == null) return null;
        String s = in.trim();
        if (s.isEmpty() || s.length() > 200) return null;
        if (!s.contains("://")) s = "http://" + s;
        try {
            URL u = new URL(s);
            String scheme = u.getProtocol().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https")) return null;
            if (u.getUserInfo() != null || u.getQuery() != null || u.getRef() != null) return null;
            String path = u.getPath();
            if (path != null && !path.isEmpty() && !path.equals("/")) return null;
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            if (!host.matches("[a-z0-9.-]{1,120}") || host.startsWith(".") || host.endsWith(".")) return null;
            if (scheme.equals("http") && !localHostName(host)) return null; // en clair : réseau local uniquement
            int port = u.getPort();
            if (port == 0 || port > 65535) return null;
            return scheme + "://" + host + (port > 0 ? ":" + port : "");
        } catch (Exception e) {
            return null;
        }
    }

    /** Nom ou adresse qui désigne le réseau local (vérifié à nouveau après résolution). */
    static boolean localHostName(String host) {
        if (host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home.arpa") || host.endsWith(".home")) return true;
        if (!host.contains(".")) return true; // nom court du réseau (« homeassistant »)
        return privateIpv4(host);
    }

    static boolean privateIpv4(String host) {
        String[] p = host.split("\\.");
        if (p.length != 4) return false;
        int[] b = new int[4];
        try { for (int i = 0; i < 4; i++) { b[i] = Integer.parseInt(p[i]); if (b[i] < 0 || b[i] > 255) return false; } }
        catch (NumberFormatException e) { return false; }
        return b[0] == 10 || (b[0] == 172 && b[1] >= 16 && b[1] <= 31) || (b[0] == 192 && b[1] == 168);
    }

    /** Jeton longue durée de Home Assistant (JWT) : caractères sûrs, longueur raisonnable. */
    static boolean validToken(String t) {
        return t != null && t.length() >= 20 && t.length() <= 600 && t.matches("[A-Za-z0-9._-]+");
    }

    static boolean validEntityId(String id) {
        if (id == null || id.length() > 120 || !id.matches("[a-z0-9_]+\\.[a-z0-9_]+")) return false;
        return DOMAINS.contains(id.substring(0, id.indexOf('.')));
    }

    // ------------------------------------------------------------------ appareils

    static final class Entity {
        final String id, domain, name, state;
        final int brightness; // lumière : 0..100, -1 si inconnu
        /** Niveau réglable, 0..100 (-1 si inconnu) : intensité d'une lumière, position d'un volet, vitesse d'un ventilateur. */
        final int level;
        /** Couleur d'une lumière allumée (opaque), 0 si elle n'en annonce pas. */
        final int color;
        /** Pièce où Home Assistant range l'appareil (« » si aucune). */
        final String area;
        /** Lumière dont l'intensité se règle (pas seulement allumée ou éteinte). */
        final boolean dim;
        /** Groupe de lumières déclaré dans Home Assistant (une pièce, une zone, un groupe) : pilote plusieurs ampoules d'un coup. */
        final boolean group;
        /** Chauffage : température mesurée et voulue (NaN si inconnues), bornes et pas du réglage. */
        double current = Double.NaN, target = Double.NaN, min = 7, max = 35, step = 0.5;
        /** Chauffage : ce qu'il fait en ce moment (« heating », « cooling », « idle »… ; « » si inconnu). */
        String action = "";
        /** Chauffage : préréglages proposés par le thermostat (« comfort », « eco »…) et celui en cours (« » si aucun). */
        String[] presets = new String[0];
        String preset = "";
        /** Lumière : blancs réglables (chaud à froid), en kelvins entre minK et maxK, et blanc actuel (-1 : inconnu). */
        boolean whites;
        int minK = 2200, maxK = 6500, kelvin = -1;
        /** Lumière : couleurs possibles (rvb, teinte…). */
        boolean colors;
        /** Capteur : valeur lue (NaN si ce n'est pas un nombre) et son unité (« °C », « % »…). */
        double value = Double.NaN;
        String unit = "";
        /** Capteur : « temperature » ou « humidity » ; volet : « shutter », « garage »… (« » si inconnu). */
        String kind = "";

        Entity(String id, String name, String state, int brightness) { this(id, name, state, brightness, 0, "", brightness >= 0); }

        Entity(String id, String name, String state, int level, int color, String area, boolean dim) { this(id, name, state, level, color, area, dim, false); }

        Entity(String id, String name, String state, int level, int color, String area, boolean dim, boolean group) {
            this.group = group;
            this.id = id;
            this.domain = id.substring(0, id.indexOf('.'));
            this.name = name;
            this.state = state;
            this.level = level;
            this.brightness = "light".equals(domain) ? level : -1;
            this.color = color;
            this.area = area == null ? "" : area;
            this.dim = dim;
        }

        /** Scène, script ou bouton : on le lance, il n'a pas d'état allumé ou éteint. */
        boolean trigger() { return "scene".equals(domain) || "script".equals(domain) || "button".equals(domain); }

        boolean on() {
            if ("climate".equals(domain)) return !"off".equals(state) && !"unavailable".equals(state) && !"unknown".equals(state) && !state.isEmpty();
            return "on".equals(state) || "open".equals(state) || "playing".equals(state);
        }

        /** Capteur : seulement lu, rien à allumer ni à régler. */
        boolean readOnly() { return "sensor".equals(domain); }

        /** Chauffage dont on peut changer la température voulue. */
        boolean thermostat() { return "climate".equals(domain) && !Double.isNaN(target); }
        boolean available() { return !"unavailable".equals(state) && !"unknown".equals(state) || "scene".equals(domain) || "script".equals(domain) || "button".equals(domain); }
    }

    /** Le niveau de cet appareil se règle-t-il depuis la TV (intensité, position, vitesse) ? */
    static boolean adjustable(Entity e) {
        if (!e.available() || "unavailable".equals(e.state)) return false;
        if ("climate".equals(e.domain)) return false; // réglé dans sa carte (ClimateCard), pas par le geste des tuiles
        if ("light".equals(e.domain)) return e.dim;
        return ("cover".equals(e.domain) || "fan".equals(e.domain)) && e.level >= 0;
    }

    /** { chemin du service, corps JSON } pour amener l'appareil au niveau pct (0 à 100) ; null s'il ne se règle pas. */
    static String[] levelRequest(Entity e, int pct) {
        if (!validEntityId(e.id)) return null;
        pct = Math.max(0, Math.min(100, pct));
        String id = "{\"entity_id\":\"" + e.id + "\"";
        switch (e.domain) {
            case "light": return pct == 0 ? new String[]{"/api/services/light/turn_off", id + "}"}
                    : new String[]{"/api/services/light/turn_on", id + ",\"brightness_pct\":" + pct + "}"};
            case "cover": return new String[]{"/api/services/cover/set_cover_position", id + ",\"position\":" + pct + "}"};
            case "fan": return pct == 0 ? new String[]{"/api/services/fan/turn_off", id + "}"}
                    : new String[]{"/api/services/fan/set_percentage", id + ",\"percentage\":" + pct + "}"};
            default: return null;
        }
    }

    /** Température voulue ramenée dans les bornes du chauffage, au pas près. */
    static double clampTemp(Entity e, double t) {
        double step = e.step > 0 && e.step <= 5 ? e.step : 0.5;
        t = Math.round(t / step) * step;
        return Math.max(e.min, Math.min(e.max, t));
    }

    /** { chemin du service, corps JSON } pour demander la température t au chauffage ; null si refusé. */
    static String[] temperatureRequest(Entity e, double t) {
        if (!validEntityId(e.id) || !"climate".equals(e.domain) || Double.isNaN(t) || Double.isInfinite(t)) return null;
        t = clampTemp(e, t);
        return new String[]{"/api/services/climate/set_temperature",
                "{\"entity_id\":\"" + e.id + "\",\"temperature\":" + String.format(Locale.ROOT, "%.1f", t) + "}"};
    }

    /** Nom d'un préréglage tel que Home Assistant le donne : lettres, chiffres, espace, _ et - seulement (il part dans du JSON). */
    static boolean validPreset(String p) { return p != null && p.matches("[A-Za-z0-9_ -]{1,30}"); }

    /** { chemin, corps } pour passer le chauffage sur un de SES préréglages ; null si ce n'en est pas un. */
    static String[] presetRequest(Entity e, String preset) {
        if (!validEntityId(e.id) || !"climate".equals(e.domain) || !validPreset(preset)) return null;
        boolean known = false;
        for (String p : e.presets) if (p.equals(preset)) known = true;
        if (!known) return null;
        return new String[]{"/api/services/climate/set_preset_mode", "{\"entity_id\":\"" + e.id + "\",\"preset_mode\":\"" + preset + "\"}"};
    }

    static void setPreset(String base, String token, Entity e, String preset) throws Exception {
        String[] r = presetRequest(e, preset);
        if (r == null) throw new IOException("Appareil refusé");
        request(base, token, "POST", r[0], r[1]);
    }

    /** Noms des préréglages courants des thermostats ; les autres gardent le nom donné par Home Assistant. */
    static final String[] PRESET_NAMES = {"Confort", "Éco", "Absent", "Maison", "Nuit", "Boost", "Hors-gel", "Activité"};

    static String presetName(String p) {
        switch (p == null ? "" : p.toLowerCase(Locale.ROOT)) {
            case "comfort": case "confort": return PRESET_NAMES[0];
            case "eco": return PRESET_NAMES[1];
            case "away": return PRESET_NAMES[2];
            case "home": return PRESET_NAMES[3];
            case "sleep": case "night": return PRESET_NAMES[4];
            case "boost": return PRESET_NAMES[5];
            case "frost_protection": case "frost": case "hg": case "hors_gel": return PRESET_NAMES[6];
            case "activity": return PRESET_NAMES[7];
            default: return p == null || p.isEmpty() ? "" : Character.toUpperCase(p.charAt(0)) + p.substring(1).replace('_', ' ');
        }
    }

    /** Température d'une pièce : celle mesurée par son chauffage, sinon son thermomètre ; NaN sans aucun des deux. */
    static double roomTemp(List<Entity> inRoom) {
        for (Entity e : inRoom) if ("climate".equals(e.domain) && livable(e.current, e.max >= 80 && e.min >= 40)) return e.current;
        for (Entity e : inRoom) if ("sensor".equals(e.domain) && "temperature".equals(e.kind) && livable(e.value, e.unit.contains("F"))) return e.value;
        return Double.NaN;
    }

    /** Température d'une pièce où l'on vit : écarte l'eau d'une chaudière, un four, un processeur, un congélateur. */
    private static boolean livable(double t, boolean fahrenheit) { return fahrenheit ? t >= 41 && t <= 104 : t >= 5 && t <= 40; }

    /**
     * Température de la maison entière : comme pour une pièce, mais un thermomètre ne compte que s'il est
     * rangé dans une pièce (sinon c'est souvent celui d'un appareil ou du dehors).
     */
    static double houseTemp(List<Entity> all) {
        Entity e = houseThermometer(all);
        return e == null ? Double.NaN : "climate".equals(e.domain) ? e.current : e.value;
    }

    /** L'appareil qui donne la température de la maison ; null si aucun ne convient. */
    static Entity houseThermometer(List<Entity> all) {
        for (Entity e : all)
            if ("climate".equals(e.domain) && !Double.isNaN(roomTemp(java.util.Collections.singletonList(e)))) return e;
        for (Entity e : all)
            if ("sensor".equals(e.domain) && !e.area.isEmpty() && !Double.isNaN(roomTemp(java.util.Collections.singletonList(e)))) return e;
        return null;
    }

    /** Lumières éteintes d'un coup : toute la maison (null) ou celles allumées dans une liste ; null s'il n'y a rien à éteindre. */
    static String[] lightsOffRequest(List<Entity> scope) {
        if (scope == null) return new String[]{"/api/services/light/turn_off", "{\"entity_id\":\"all\"}"};
        StringBuilder ids = new StringBuilder();
        int n = 0;
        for (Entity e : scope) {
            if (!"light".equals(e.domain) || !e.on() || !validEntityId(e.id) || n >= 100) continue;
            ids.append(n++ == 0 ? "" : ",").append('"').append(e.id).append('"');
        }
        return n == 0 ? null : new String[]{"/api/services/light/turn_off", "{\"entity_id\":[" + ids + "]}"};
    }

    static void post(String base, String token, String[] req) throws Exception {
        if (req == null) throw new IOException("Appareil refusé");
        request(base, token, "POST", req[0], req[1]);
    }

    /** { chemin, corps } pour un blanc de k kelvins (borné à ce que la lumière sait faire) ; null si elle n'a qu'un blanc. */
    static String[] kelvinRequest(Entity e, int k) {
        if (!validEntityId(e.id) || !"light".equals(e.domain) || !e.whites) return null;
        k = Math.max(e.minK, Math.min(e.maxK, k));
        return new String[]{"/api/services/light/turn_on", "{\"entity_id\":\"" + e.id + "\",\"color_temp_kelvin\":" + k + "}"};
    }

    /** { chemin, corps } pour une couleur (0xRRGGBB) ; null si la lumière n'a pas de couleurs. */
    static String[] colorRequest(Entity e, int rgb) {
        if (!validEntityId(e.id) || !"light".equals(e.domain) || !e.colors) return null;
        return new String[]{"/api/services/light/turn_on", "{\"entity_id\":\"" + e.id + "\",\"rgb_color\":["
                + ((rgb >> 16) & 0xFF) + "," + ((rgb >> 8) & 0xFF) + "," + (rgb & 0xFF) + "]}"};
    }

    static void setTemperature(String base, String token, Entity e, double t) throws Exception {
        String[] r = temperatureRequest(e, t);
        if (r == null) throw new IOException("Appareil refusé");
        request(base, token, "POST", r[0], r[1]);
    }

    /** « 21,5 °C » (virgule en français), « 48 % » ; « — » si inconnu. Unité « ° » si elle n'est pas connue. */
    static String number(double v, String unit) { return number(v, unit, true); }

    static String number(double v, String unit, boolean comma) {
        if (Double.isNaN(v)) return "—";
        double r = Math.round(v * 10) / 10.0;
        String n = r == Math.rint(r) ? String.valueOf((long) r) : String.format(Locale.ROOT, "%.1f", r);
        if (comma) n = n.replace('.', ',');
        if (unit == null || unit.isEmpty()) return n;
        return "%".equals(unit) ? n + " %" : n + " " + unit;
    }

    /** Unité d'un chauffage (Home Assistant ne la donne pas) : en Fahrenheit, les bornes dépassent 50. */
    static String climateUnit(Entity e) { return e.max > 50 ? "°F" : "°C"; }

    static void setLevel(String base, String token, Entity e, int pct) throws Exception {
        String[] r = levelRequest(e, pct);
        if (r == null) throw new IOException("Appareil refusé");
        request(base, token, "POST", r[0], r[1]);
    }

    /** Couleur à l'écran d'un blanc donné en kelvins : ambré (2000 K), blanc chaud, puis bleuté (6500 K). */
    static int kelvinColor(int k) {
        k = Math.max(2000, Math.min(6500, k));
        return k < 4000 ? Palette.mix(0xFFFFB066, 0xFFFFF1DC, (k - 2000) / 2000f) : Palette.mix(0xFFFFF1DC, 0xFFDCE8FF, (k - 4000) / 2500f);
    }

    /**
     * Demande à Home Assistant la pièce de chaque appareil pilotable (son moteur de modèles sait la
     * donner ; la liste des états ne la contient pas). Réponse : une ligne « appareil|pièce ».
     */
    static final String AREA_BODY = "{\"template\":\"{% for d in ['scene','light','climate','sensor','switch','fan','cover','media_player','script','input_boolean','button'] %}"
            + "{% for s in states[d] %}{{ s.entity_id }}|{{ area_name(s.entity_id) or '' }}\\n{% endfor %}{% endfor %}\"}";

    static java.util.Map<String, String> parseAreas(String text) {
        java.util.Map<String, String> out = new java.util.HashMap<>();
        if (text == null) return out;
        for (String line : text.split("\n")) {
            int bar = line.indexOf('|');
            if (bar <= 0 || out.size() >= 5000) continue;
            String id = line.substring(0, bar).trim(), area = clean(line.substring(bar + 1), 30);
            if (validEntityId(id) && !area.isEmpty() && !"None".equals(area)) out.put(id, area);
        }
        return out;
    }

    /** Appareils à montrer sur la TV : ceux choisis, sinon tout (borné), les ampoules laissant la place à leurs groupes. */
    static List<Entity> shown(List<Entity> all, Set<String> pinned, int max) { return shown(all, pinned, max, false); }

    /**
     * Sans choix fait sur le téléphone, une maison qui a des groupes de lumières ne montre que ces
     * groupes : trente ampoules une à une noient la page. everyBulb les montre toutes quand même.
     */
    static List<Entity> shown(List<Entity> all, Set<String> pinned, int max, boolean everyBulb) {
        List<Entity> out = new ArrayList<>();
        boolean any = false;
        for (Entity e : all) if (pinned.contains(e.id)) { any = true; break; }
        boolean groupsOnly = !any && !everyBulb && hiddenBulbs(all, pinned) > 0;
        for (Entity e : all) {
            if (any && !pinned.contains(e.id)) continue;
            if (groupsOnly && "light".equals(e.domain) && !e.group) continue;
            // sans choix : les thermomètres des pièces, pas tous les capteurs de la maison (humidité, sans pièce…)
            if (!any && e.readOnly() && (!"temperature".equals(e.kind) || e.area.isEmpty())) continue;
            out.add(e);
            if (out.size() >= max) break;
        }
        return out;
    }

    /** Les appareils rangés dans cette pièce. */
    static List<Entity> inRoom(List<Entity> all, String room) {
        List<Entity> out = new ArrayList<>();
        for (Entity e : all) if (e.area.equals(room)) out.add(e);
        return out;
    }

    /**
     * Pièce d'un groupe de lumières que Home Assistant n'a rangé nulle part : celle de la plupart
     * de ses ampoules, sinon la pièce qui porte son nom (groupe « Cuisine » → pièce « Cuisine »).
     */
    static String groupArea(String name, List<String> members, java.util.Map<String, String> areas) {
        if (areas == null) return "";
        java.util.Map<String, Integer> votes = new java.util.HashMap<>();
        String best = "";
        int most = 0;
        for (String m : members) {
            String ar = areas.get(m);
            if (ar == null || ar.isEmpty()) continue;
            Integer n = votes.get(ar);
            int v = n == null ? 1 : n + 1;
            votes.put(ar, v);
            if (v > most) { most = v; best = ar; }
        }
        if (!best.isEmpty()) return best;
        for (String ar : areas.values()) if (ar.equalsIgnoreCase(name.trim())) return ar;
        return "";
    }

    /** Lumières allumées dans la maison : les ampoules, sans recompter les groupes qui les pilotent. */
    static int lightsOn(List<Entity> all) {
        int bulbs = 0, bulbsOn = 0, groupsOn = 0;
        for (Entity e : all) {
            if (!"light".equals(e.domain)) continue;
            if (e.group) { if (e.on()) groupsOn++; }
            else { bulbs++; if (e.on()) bulbsOn++; }
        }
        return bulbs > 0 ? bulbsOn : groupsOn;
    }

    /** Nombre d'ampoules masquées derrière les groupes de lumières (0 : pas de groupe, ou appareils choisis à la main). */
    static int hiddenBulbs(List<Entity> all, Set<String> pinned) {
        int groups = 0, bulbs = 0;
        for (Entity e : all) {
            if (pinned.contains(e.id)) return 0;
            if ("light".equals(e.domain)) { if (e.group) groups++; else bulbs++; }
        }
        return groups > 0 ? bulbs : 0;
    }

    static String clean(String s, int max) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && b.length() < max; i++) { char c = s.charAt(i); if (c >= 0x20) b.append(c); }
        return b.toString().trim();
    }

    /** Service appelé quand on appuie sur OK. */
    static String service(Entity e) {
        switch (e.domain) {
            case "climate": return "off".equals(e.state) ? "turn_on" : "turn_off";
            case "sensor": return null; // lu seulement
            case "scene": case "script": return "turn_on";
            case "button": return "press";
            case "media_player": return "media_play_pause";
            default: return "toggle"; // light, switch, fan, cover, input_boolean
        }
    }

    /** État lisible : « Allumée · 60 % », « Fermé », « Activer »… */
    static String label(Entity e) {
        if ("scene".equals(e.domain) || "script".equals(e.domain) || "button".equals(e.domain)) return "Activer";
        if ("sensor".equals(e.domain)) return "unavailable".equals(e.state) ? "Indisponible" : number(e.value, e.unit);
        if ("climate".equals(e.domain) && !"unavailable".equals(e.state)) {
            String now = number(e.current, climateUnit(e));
            if (!e.on()) return Double.isNaN(e.current) ? "Éteint" : "Éteint · " + now;
            String doing = climateDoing(e);
            String want = Double.isNaN(e.target) ? "" : " → " + number(e.target, climateUnit(e));
            return doing + (Double.isNaN(e.current) ? "" : " · " + now) + want;
        }
        switch (e.state) {
            case "on": return "light".equals(e.domain) && e.brightness > 0 ? "Allumée · " + e.brightness + " %" : "light".equals(e.domain) ? "Allumée" : "Allumé";
            case "off": return "light".equals(e.domain) ? "Éteinte" : "Éteint";
            case "open": return "Ouvert";
            case "opening": return "Ouverture…";
            case "closed": return "Fermé";
            case "closing": return "Fermeture…";
            case "playing": return "Lecture";
            case "paused": return "Pause";
            case "idle": case "standby": return "En veille";
            case "unavailable": return "Indisponible";
            case "unknown": return "—";
            default: return e.state;
        }
    }

    /** Tous les textes que climateDoing peut rendre (traduits à l'affichage ; vérifiés par tools/i18n_check.py). */
    static final String[] DOING_NAMES = {"Chauffe", "Refroidit", "Déshumidifie", "Ventile", "En pause", "Éteint",
            "Chauffage", "Climatisation", "Automatique", "Déshumidification", "Ventilation", "Allumé"};

    /** Ce que fait le chauffage : « Chauffe », « Refroidit », « En pause »… (texte à traduire). */
    static String climateDoing(Entity e) {
        switch (e.action) {
            case "heating": case "preheating": return "Chauffe";
            case "cooling": return "Refroidit";
            case "drying": return "Déshumidifie";
            case "fan": return "Ventile";
            case "idle": return "En pause";
            case "off": return "Éteint";
            default:
                switch (e.state) {
                    case "heat": return "Chauffage";
                    case "cool": return "Climatisation";
                    case "heat_cool": case "auto": return "Automatique";
                    case "dry": return "Déshumidification";
                    case "fan_only": return "Ventilation";
                    default: return "Allumé";
                }
        }
    }

    // ------------------------------------------------------------------ réseau

    static void call(String base, String token, Entity e) throws Exception {
        if (!validEntityId(e.id) || service(e) == null) throw new IOException("Appareil refusé");
        request(base, token, "POST", "/api/services/" + e.domain + "/" + service(e),
                "{\"entity_id\":\"" + e.id + "\"}"); // identifiant déjà vérifié (lettres, chiffres, _ et .)
    }

    /** Vérifie l'adresse et le jeton (« API running. »). */
    static void ping(String base, String token) throws Exception { request(base, token, "GET", "/api/", null); }

    /** Requête vers Home Assistant. Lève une exception claire en cas de refus. */
    static String request(String base, String token, String method, String path, String body) throws Exception {
        return new String(send(base, token, method, path, body), "UTF-8");
    }

    /** Un fichier lu tel quel (image d'une caméra). */
    static byte[] bytes(String base, String token, String path) throws Exception { return send(base, token, "GET", path, null); }

    private static byte[] send(String base, String token, String method, String path, String body) throws Exception {
        String b = normalizeUrl(base);
        if (b == null || !validToken(token)) throw new IOException("Adresse ou jeton invalide");
        if (b.startsWith("https://")) return https(b + path, token, method, body);
        URL u = new URL(b);
        return http(u.getHost(), u.getPort() > 0 ? u.getPort() : 80, path, token, method, body);
    }

    // ------------------------------------------------------------------ certificat auto-signé

    /**
     * Certificats auto-signés acceptés, par adresse : empreinte SHA-256 du certificat vu à la
     * configuration. Seul ce certificat-là est accepté ensuite (un autre = connexion refusée).
     */
    private static final java.util.Map<String, String> PINS = new java.util.concurrent.ConcurrentHashMap<>();

    /** Retient (ou oublie, si vide) l'empreinte du certificat accepté pour cette adresse. */
    static void trust(String base, String pin) {
        if (base == null || base.isEmpty()) return;
        if (pin == null || pin.isEmpty()) PINS.remove(base); else PINS.put(base, pin);
    }

    static String fingerprint(byte[] der) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(der);
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format(Locale.ROOT, "%02x", x & 0xff));
            return b.toString();
        } catch (Exception e) { return ""; }
    }

    /**
     * Home Assistant en HTTPS sur le réseau local avec un certificat que la TV ne reconnaît pas
     * (auto-signé) : lit ce certificat, sans rien envoyer, et rend son empreinte. null si l'adresse
     * n'est pas en HTTPS ou n'est pas sur le réseau local (sur Internet, un vrai certificat est exigé).
     */
    static String localCertPin(String base) {
        try {
            String b = normalizeUrl(base);
            if (b == null || !b.startsWith("https://")) return null;
            URL u = new URL(b);
            if (!localHostName(u.getHost())) return null;
            InetAddress ip = InetAddress.getByName(u.getHost());
            if (!(ip instanceof Inet4Address) || !(ip.isSiteLocalAddress() || ip.isLinkLocalAddress())) return null;
            final String[] seen = new String[1];
            javax.net.ssl.SSLContext ctx = javax.net.ssl.SSLContext.getInstance("TLS");
            ctx.init(null, new javax.net.ssl.TrustManager[]{new javax.net.ssl.X509TrustManager() {
                @Override public void checkClientTrusted(java.security.cert.X509Certificate[] c, String t) throws java.security.cert.CertificateException { throw new java.security.cert.CertificateException(); }
                @Override public void checkServerTrusted(java.security.cert.X509Certificate[] c, String t) throws java.security.cert.CertificateException {
                    if (c == null || c.length == 0) throw new java.security.cert.CertificateException();
                    seen[0] = fingerprint(c[0].getEncoded());
                }
                @Override public java.security.cert.X509Certificate[] getAcceptedIssuers() { return new java.security.cert.X509Certificate[0]; }
            }}, null);
            try (Socket raw = new Socket()) {
                raw.connect(new InetSocketAddress(ip, u.getPort() > 0 ? u.getPort() : 443), TIMEOUT_MS);
                raw.setSoTimeout(TIMEOUT_MS);
                try (javax.net.ssl.SSLSocket s = (javax.net.ssl.SSLSocket) ctx.getSocketFactory().createSocket(raw, u.getHost(), raw.getPort(), true)) {
                    s.startHandshake(); // poignée de main seulement : ni jeton ni requête
                }
            }
            return seen[0] == null || seen[0].isEmpty() ? null : seen[0];
        } catch (Exception e) { return null; }
    }

    /** Validation habituelle, sauf pour le certificat exact retenu à la configuration. */
    private static javax.net.ssl.SSLSocketFactory pinnedFactory(final String pin) throws Exception {
        javax.net.ssl.TrustManagerFactory f = javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());
        f.init((java.security.KeyStore) null);
        javax.net.ssl.X509TrustManager found = null;
        for (javax.net.ssl.TrustManager t : f.getTrustManagers()) if (t instanceof javax.net.ssl.X509TrustManager) { found = (javax.net.ssl.X509TrustManager) t; break; }
        final javax.net.ssl.X509TrustManager def = found;
        javax.net.ssl.SSLContext ctx = javax.net.ssl.SSLContext.getInstance("TLS");
        ctx.init(null, new javax.net.ssl.TrustManager[]{new javax.net.ssl.X509TrustManager() {
            @Override public void checkClientTrusted(java.security.cert.X509Certificate[] c, String t) throws java.security.cert.CertificateException { throw new java.security.cert.CertificateException(); }
            @Override public void checkServerTrusted(java.security.cert.X509Certificate[] c, String t) throws java.security.cert.CertificateException {
                if (c != null && c.length > 0 && pin.equals(fingerprint(c[0].getEncoded()))) return;
                if (def == null) throw new java.security.cert.CertificateException();
                def.checkServerTrusted(c, t);
            }
            @Override public java.security.cert.X509Certificate[] getAcceptedIssuers() { return def == null ? new java.security.cert.X509Certificate[0] : def.getAcceptedIssuers(); }
        }}, null);
        return ctx.getSocketFactory();
    }

    private static byte[] https(String url, String token, String method, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        final String pin = PINS.get(normalizeUrl(url.substring(0, url.indexOf('/', 8))));
        if (pin != null && c instanceof javax.net.ssl.HttpsURLConnection) {
            javax.net.ssl.HttpsURLConnection hc = (javax.net.ssl.HttpsURLConnection) c;
            try { hc.setSSLSocketFactory(pinnedFactory(pin)); } catch (Exception e) { throw new IOException("Connexion chiffrée impossible"); }
            final javax.net.ssl.HostnameVerifier def = javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier();
            hc.setHostnameVerifier(new javax.net.ssl.HostnameVerifier() {
                @Override public boolean verify(String host, javax.net.ssl.SSLSession s) {
                    try { // un certificat auto-signé pour une adresse IP n'a souvent pas le bon nom : l'empreinte fait foi
                        java.security.cert.Certificate[] chain = s.getPeerCertificates();
                        if (chain.length > 0 && pin.equals(fingerprint(chain[0].getEncoded()))) return true;
                    } catch (Exception ignored) { }
                    return def.verify(host, s);
                }
            });
        }
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS);
        c.setRequestMethod(method);
        c.setRequestProperty("Authorization", "Bearer " + token);
        c.setRequestProperty("Accept", "application/json, image/*");
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = c.getOutputStream()) { o.write(body.getBytes("UTF-8")); }
        }
        int code = c.getResponseCode();
        checkStatus(code);
        try (InputStream in = c.getInputStream()) { return readAll(in, MAX_BODY); }
        finally { c.disconnect(); }
    }

    /**
     * HTTP/1.1 minimal sur le réseau local (le HTTP en clair est désactivé pour le reste de Lumen) :
     * l'adresse résolue doit être privée, sinon rien n'est envoyé.
     */
    private static byte[] http(String host, int port, String path, String token, String method, String body) throws IOException {
        InetAddress ip = InetAddress.getByName(host);
        if (!(ip instanceof Inet4Address) || !(ip.isSiteLocalAddress() || ip.isLinkLocalAddress()))
            throw new IOException("Adresse hors du réseau local");
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, port), TIMEOUT_MS);
            s.setSoTimeout(TIMEOUT_MS);
            byte[] data = body == null ? new byte[0] : body.getBytes("UTF-8");
            StringBuilder h = new StringBuilder();
            h.append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
                    .append("Host: ").append(host).append(port == 80 ? "" : ":" + port).append("\r\n")
                    .append("Authorization: Bearer ").append(token).append("\r\n")
                    .append("Accept: application/json, image/*\r\nConnection: close\r\nUser-Agent: LumenTV\r\n");
            if (body != null) h.append("Content-Type: application/json\r\nContent-Length: ").append(data.length).append("\r\n");
            h.append("\r\n");
            OutputStream o = s.getOutputStream();
            o.write(h.toString().getBytes("UTF-8"));
            o.write(data);
            o.flush();
            return parseHttpBytes(s.getInputStream());
        }
    }

    /** Lit une réponse HTTP/1.1 (Content-Length, « chunked » ou jusqu'à la fermeture). */
    static String parseHttpResponse(InputStream in) throws IOException { return new String(parseHttpBytes(in), "UTF-8"); }

    static byte[] parseHttpBytes(InputStream in) throws IOException {
        String status = line(in);
        String[] sp = status.split(" ");
        if (sp.length < 2 || !sp[0].startsWith("HTTP/")) throw new IOException("Réponse inattendue");
        int code;
        try { code = Integer.parseInt(sp[1]); } catch (NumberFormatException e) { throw new IOException("Réponse inattendue"); }
        long len = -1;
        boolean chunked = false;
        for (int i = 0; i < 100; i++) {
            String l = line(in);
            if (l.isEmpty()) break;
            int c = l.indexOf(':');
            if (c < 0) continue;
            String k = l.substring(0, c).trim().toLowerCase(Locale.ROOT), v = l.substring(c + 1).trim();
            if (k.equals("content-length")) try { len = Long.parseLong(v); } catch (NumberFormatException ignored) { }
            if (k.equals("transfer-encoding") && v.toLowerCase(Locale.ROOT).contains("chunked")) chunked = true;
        }
        checkStatus(code);
        byte[] body;
        if (chunked) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            while (true) {
                String sz = line(in);
                int semi = sz.indexOf(';');
                int n;
                try { n = Integer.parseInt((semi < 0 ? sz : sz.substring(0, semi)).trim(), 16); } catch (NumberFormatException e) { throw new IOException("Réponse inattendue"); }
                if (n == 0) break;
                if (b.size() + n > MAX_BODY) throw new IOException("Réponse trop grande");
                byte[] chunk = readN(in, n);
                b.write(chunk);
                line(in);
            }
            body = b.toByteArray();
        } else if (len >= 0) {
            if (len > MAX_BODY) throw new IOException("Réponse trop grande");
            body = readN(in, (int) len);
        } else {
            body = readAll(in, MAX_BODY);
        }
        return body;
    }

    private static void checkStatus(int code) throws IOException {
        if (code == 401 || code == 403) throw new IOException("Jeton refusé par Home Assistant");
        if (code >= 300 && code < 400) throw new IOException("Redirection refusée");
        if (code == 404) throw new IOException("Adresse sans Home Assistant");
        if (code >= 400) throw new IOException("Home Assistant a répondu " + code);
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') b.append((char) c);
            if (b.length() > 8192) throw new IOException("Ligne trop longue");
        }
        if (c == -1 && b.length() == 0) throw new IOException("Connexion fermée");
        return b.toString();
    }

    private static byte[] readN(InputStream in, int n) throws IOException {
        byte[] out = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(out, off, n - off);
            if (r < 0) throw new IOException("Réponse incomplète");
            off += r;
        }
        return out;
    }

    private static byte[] readAll(InputStream in, int max) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r;
        while ((r = in.read(buf)) > 0) {
            b.write(buf, 0, r);
            if (b.size() > max) throw new IOException("Réponse trop grande");
        }
        return b.toByteArray();
    }

    /** Message pour l'écran (jamais technique). */
    static String human(Exception e) {
        String m = e.getMessage() == null ? "" : e.getMessage();
        if (m.startsWith("Jeton") || m.startsWith("Adresse") || m.startsWith("Redirection") || m.startsWith("Home Assistant")) return m;
        if (e instanceof java.net.UnknownHostException) return "Home Assistant introuvable sur le réseau";
        if (e instanceof javax.net.ssl.SSLException) return "Certificat de Home Assistant refusé : refais la liaison depuis le téléphone";
        if (e instanceof java.net.SocketTimeoutException || e instanceof java.net.ConnectException) return "Home Assistant ne répond pas";
        return "Connexion à Home Assistant impossible";
    }
}
