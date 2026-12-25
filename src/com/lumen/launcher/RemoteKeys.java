// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Touches de la télécommande que Lumen ne connaît pas (Guide, Info, boutons de couleur, chiffres,
 * boutons d'appli…) et la fonction que l'on a choisi de leur relier. Les touches de navigation,
 * de volume, de lecture et celles du clavier ne sont jamais proposées : elles gardent leur rôle.
 * Java pur, testé.
 */
final class RemoteKeys {
    private RemoteKeys() { }

    /** Fonctions que l'on peut relier à une touche ; « app:clé » ouvre une appli. */
    static final String NONE = "none", SETTINGS = "settings", BACK = "back", APPS = "apps", SEARCH = "search",
            RECO = "reco", MATCH = "match", RESUME = "resume", HOME = "maison", VEILLE = "veille", AMBIANCE = "ambiance", TV_SETTINGS = "tv", ANDROID_SETTINGS = "android", SOUNDS = "sons", INPUTS = "entrees";
    static final String APP_PREFIX = "app:";
    /** Touches de télé envoyées à l'appli à l'écran : « touche:166 » (code Android), ou le pavé de chiffres. */
    static final String KEY_PREFIX = "touche:", PAD = "pave";
    static final String[] TV_KEYS = {"touche:166", "touche:167", PAD, "touche:229", "touche:183", "touche:184", "touche:185", "touche:186", "touche:172", "touche:165"};
    static boolean isTv(String action) { return action != null && java.util.Arrays.asList(TV_KEYS).contains(action); }
    /** Code Android d'une fonction « touche:… », ou -1. */
    static int tvCode(String action) { return isTv(action) && action.startsWith(KEY_PREFIX) ? digits(action, KEY_PREFIX.length()) : -1; }
    /** Toutes les fonctions proposées. TV_SETTINGS est en tête du panneau ; les autres sont dans « Autres fonctions » (MORE). */
    static final String[] ACTIONS = {TV_SETTINGS, SETTINGS, BACK, APPS, SEARCH, RESUME, RECO, MATCH, HOME, VEILLE, AMBIANCE, SOUNDS, INPUTS};
    /** Sous « Autres fonctions » : ce qui sert moins souvent. */
    static final String[] MORE = {APPS, INPUTS, RESUME, SETTINGS, BACK, SEARCH, RECO, MATCH, HOME, VEILLE, AMBIANCE, SOUNDS};

    /**
     * Boutons d'appli des télécommandes TCL Google TV (relevés sur une télécommande Bluetooth RC813 :
     * codes Android ; sur les télécommandes infrarouges, codes matériels « s… ») → paquet de l'appli.
     * Sans l'accueil Google, ils ne faisaient plus rien : Lumen ouvre l'appli lui-même.
     */
    static String appButton(String id) { return appButton(id, ""); }

    static final String NETFLIX = "com.netflix.ninja", YOUTUBE = "com.google.android.youtube.tv",
            PRIME = "com.amazon.amazonvideo.livingroom", DISNEY = "com.disney.disneyplus";

    /**
     * Appli d'un bouton d'appli, selon la marque (Build.MANUFACTURER) : relevés communautaires sur les
     * vraies télécommandes. Les codes varient d'un modèle à l'autre : un bouton absent de la table
     * se relie en un geste (« Relier ce bouton ? », « Configurer mes boutons »).
     */
    static String appButton(String id, String manufacturer) {
        if (id == null) return null;
        String m = manufacturer == null ? "" : manufacturer.toLowerCase(java.util.Locale.ROOT);
        int k = keyOf(id), sc = scanOf(id);
        // TCL (télécommandes Bluetooth RC813… : codes propres ; infrarouges : codes matériels)
        switch (k) {
            case 4062: return NETFLIX;
            case 4065: return YOUTUBE;
            case 4099: return PRIME;
            case 4160: return "com.apple.atve.androidtv.appletv";
            case 4163: return "tv.pluto.android";
            case 4061: return DISNEY;
            default: break;
        }
        if (k == -1 && m.contains("tcl")) {
            if (sc == 566) return NETFLIX;
            if (sc == 569) return YOUTUBE;
        }
        // Sony BRAVIA : 196 porte plusieurs applis, le code matériel tranche
        if (m.contains("sony")) {
            if (k == 196 && sc == 485) return YOUTUBE;
            if (k == 196 && sc == 490) return PRIME;
            if (k == 196 && sc == 491) return DISNEY;
            if (k == 189) return PRIME;
            if (k == 201) return YOUTUBE;
        }
        if (m.contains("xiaomi") && k == 193) return NETFLIX;   // Mi Box S : BUTTON_6
        if (m.contains("nvidia") && k == 199) return NETFLIX;   // SHIELD : BUTTON_12
        // télécommandes Google TV (Chromecast, Streamer, et nombre de TV) : YouTube 190, Netflix 191
        if (k == 191) return NETFLIX;
        if (k == 190) return YOUTUBE;
        if (sc == 393) return NETFLIX;                          // KEY_VIDEO : Netflix sur SHIELD et Mi Box
        return null;
    }

    /** L'engrenage ⚙ : 176 (Android), 83 (télécommandes TCL Google TV), s561 (TCL infrarouge). */
    static boolean settingsKey(String id) { int k = keyOf(id); return k == 176 || k == 83 || "s561".equals(id); }

    /**
     * Rôle d'une touche jamais reliée, sur l'accueil de Lumen seulement (ailleurs, l'appli à l'écran
     * la garde) : LIST et Guide → toutes les applis, ⓘ → Reprendre, 📺 → entrées HDMI et TV.
     */
    static String homeDefault(String id) {
        if (id == null) return null;
        switch (id) {
            case "k165": return RESUME;                     // ⓘ Info
            case "k170": return INPUTS;                     // 📺 TV
            case "k172": case "k256": case "k257": return APPS; // Guide, LIST (menu des contenus de la TV)
            default: return null;
        }
    }
    /** Ancien nom (4.36.0) de TV_SETTINGS : toujours lu, plus proposé. */
    static boolean tvSettings(String action) { return TV_SETTINGS.equals(action) || ANDROID_SETTINGS.equals(action); }

    static final int MAX_KEYS = 64, MAX_APP_KEY = 300;

    /**
     * Identifiant d'une touche que l'on peut relier, ou null si elle doit garder son rôle habituel.
     * « k176 » pour un code Android ; « s412 » (code matériel) quand Android ne connaît pas la touche.
     */
    static String id(int keyCode, int scanCode) {
        if (keyCode == 0) return scanCode > 0 ? "s" + scanCode : null;
        if (!mappable(keyCode)) return null;
        // boutons « manette » 1 à 16 : plusieurs marques y mettent plusieurs boutons d'appli (Sony : YouTube,
        // Prime Video et Disney+ sur le même 196) ; le code matériel les distingue : « k196s485 »
        return ambiguous(keyCode) && scanCode > 0 && scanCode < 100000 ? "k" + keyCode + "s" + scanCode : "k" + keyCode;
    }

    /** Codes partagés par plusieurs boutons selon la marque (KEYCODE_BUTTON_1 à 16). */
    static boolean ambiguous(int keyCode) { return keyCode >= 188 && keyCode <= 203; }

    /** « k196s485 » → « k196 » (identifiant sans le code matériel) ; inchangé sinon. */
    static String base(String id) {
        if (id == null || id.length() < 2 || id.charAt(0) != 'k') return id;
        int s = id.indexOf('s');
        return s > 0 ? id.substring(0, s) : id;
    }

    /** Fonction reliée à une touche : celle du bouton précis, sinon celle de son code (liaisons d'avant la 4.42). */
    static String find(Map<String, String> keys, String id) {
        if (keys == null || id == null) return null;
        String a = keys.get(id);
        return a != null ? a : keys.get(base(id));
    }

    /** Code Android d'un identifiant (-1 pour un code matériel seul). */
    static int keyOf(String id) {
        if (id == null || id.length() < 2 || id.charAt(0) != 'k') return -1;
        return digits(base(id), 1);
    }

    /** Code matériel d'un identifiant (-1 s'il n'en a pas). */
    static int scanOf(String id) {
        if (id == null || id.length() < 2) return -1;
        if (id.charAt(0) == 's') return digits(id, 1);
        int s = id.indexOf('s');
        return s > 0 ? digits(id, s + 1) : -1;
    }

    private static int digits(String t, int from) {
        if (t == null || from >= t.length() || t.length() - from > 6) return -1;
        int n = 0;
        for (int i = from; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (ch < '0' || ch > '9') return -1;
            n = n * 10 + (ch - '0');
        }
        return n;
    }

    /** Codes Android (KeyEvent.KEYCODE_…) d'une télécommande qui n'ont pas de rôle dans Lumen. */
    static boolean mappable(int c) {
        return c == 83                    // Notification : l'engrenage ⚙ des télécommandes TCL Google TV
                || (c >= 7 && c <= 18)        // chiffres, étoile, dièse
                || (c >= 131 && c <= 142) // F1 à F12
                || (c >= 165 && c <= 176) // Info, chaînes, zoom, TV, fenêtre, guide, enregistreur, favoris, sous-titres, paramètres
                || c == 178 || c == 180 || c == 182 // source de la TV, du décodeur, de l'ampli
                || (c >= 183 && c <= 186) // rouge, vert, jaune, bleu
                || (c >= 188 && c <= 203) // boutons 1 à 16
                || (c >= 206 && c <= 210) // 3D, contacts, agenda, musique, calculatrice
                || c == 222               // piste audio
                || (c >= 226 && c <= 230) // menu du disque, 11, 12, chaîne précédente, services
                || (c >= 232 && c <= 262) // touches TV (télétexte, entrées HDMI, description audio, aide…)
                || (c >= 284 && c <= 304) // toutes les applis, actualiser, pouces, profil, boutons d'appli
                || (c >= 314 && c <= 317) // macros 1 à 4
                || (c >= 400 && c <= 9999); // touches propres au fabricant (boutons d'appli TCL : Netflix 4062, Prime Video 4099…)
    }

    /** Nom affiché d'une touche à partir de son identifiant. */
    static String name(String id) {
        int n = number(base(id));
        if (id == null || n < 0) return L.t("Touche inconnue");
        if (id.charAt(0) == 's') return L.t("Touche spéciale ") + n;
        String app = appButton(id);
        if (NETFLIX.equals(app)) return L.t("Bouton Netflix");
        if (YOUTUBE.equals(app)) return L.t("Bouton YouTube");
        if (PRIME.equals(app)) return L.t("Bouton Prime Video");
        if (n >= 7 && n <= 16) return L.t("Touche ") + (n - 7);
        if (n >= 131 && n <= 142) return L.t("Touche ") + "F" + (n - 130);
        if (n >= 188 && n <= 203) return L.t("Bouton ") + (n - 187);
        if (n >= 289 && n <= 296) return L.t("Bouton d'appli ") + (n - 288);
        if (n >= 297 && n <= 304) return L.t("Bouton d'appli ") + (n - 288);
        if (n >= 314 && n <= 317) return L.t("Bouton macro ") + (n - 313);
        switch (n) {
            case 17: return L.t("Touche étoile");
            case 18: return L.t("Touche dièse");
            case 165: return L.t("Touche Info");
            case 166: return L.t("Touche Chaîne +");
            case 167: return L.t("Touche Chaîne −");
            case 170: return L.t("Touche TV");
            case 172: return L.t("Touche Guide");
            case 174: return L.t("Touche Favoris");
            case 175: return L.t("Touche Sous-titres");
            case 176: case 83: return L.t("Touche Paramètres");
            case 4062: return L.t("Bouton Netflix");
            case 4065: return L.t("Bouton YouTube");
            case 4099: return L.t("Bouton Prime Video");
            case 4160: return L.t("Bouton Apple TV");
            case 4163: return L.t("Bouton Pluto TV");
            case 178: return L.t("Touche Source");
            case 183: return L.t("Bouton rouge");
            case 184: return L.t("Bouton vert");
            case 185: return L.t("Bouton jaune");
            case 186: return L.t("Bouton bleu");
            case 222: return L.t("Touche Piste audio");
            case 229: return L.t("Touche Chaîne précédente");
            case 233: return L.t("Touche Télétexte");
            case 262: return L.t("Touche Aide");
            case 284: return L.t("Touche Toutes les applis");
            case 288: return L.t("Touche Profil");
            default: return L.t("Touche n° ") + n;
        }
    }

    /** Nom d'une fonction (hors « ouvrir une appli », dont le nom vient de l'appli). */
    static String actionName(String action) {
        if (action == null) return "";
        switch (action) {
            case SETTINGS: return L.t("Réglages de Lumen");
            case BACK: return L.t("Retour");
            case APPS: return L.t("Toutes les applis");
            case SEARCH: return L.t("Recherche vocale");
            case RESUME: return L.t("Reprendre");
            case RECO: return L.t("À l'affiche");
            case MATCH: return L.t("Ciné-Match");
            case HOME: return L.t("Maison");
            case VEILLE: return L.t("Mode veille");
            case AMBIANCE: return L.t("Ambiances");
            case SOUNDS: return L.t("Couper ou remettre les sons");
            case ANDROID_SETTINGS:
            case TV_SETTINGS: return L.t("Paramètres de la TV");
            case INPUTS: return L.t("Entrées (HDMI, TV)");
            case NONE: return L.t("Laisser la TV s'en charger");
            case PAD: return L.t("Chiffres et couleurs");
            case "touche:166": return L.t("Chaîne +");
            case "touche:167": return L.t("Chaîne −");
            case "touche:229": return L.t("Dernière chaîne vue");
            case "touche:183": return L.t("Rouge");
            case "touche:184": return L.t("Vert");
            case "touche:185": return L.t("Jaune");
            case "touche:186": return L.t("Bleu");
            case "touche:172": return L.t("Guide");
            case "touche:165": return L.t("Info");
            default: return isApp(action) ? L.t("Ouvrir une appli") : "";
        }
    }

    static boolean isApp(String action) { return action != null && action.startsWith(APP_PREFIX) && action.length() > APP_PREFIX.length(); }
    static String appKey(String action) { return isApp(action) ? action.substring(APP_PREFIX.length()) : null; }

    static boolean validAction(String action) {
        if (action == null) return false;
        if (NONE.equals(action) || ANDROID_SETTINGS.equals(action) || isTv(action)) return true;
        for (String a : ACTIONS) if (a.equals(action)) return true;
        if (!isApp(action) || action.length() > APP_PREFIX.length() + MAX_APP_KEY) return false;
        for (int i = 0; i < action.length(); i++) {
            char ch = action.charAt(i);
            if (ch < 0x21 || ch == ';' || ch == '=') return false; // séparateurs du format, espaces, contrôles
        }
        return true;
    }

    static boolean validId(String id) {
        if (id == null || id.length() < 2 || id.length() > 14) return false;
        if (id.charAt(0) == 's') { int n = number(id); return n > 0; }
        int k = keyOf(id);
        if (k <= 0 || !mappable(k)) return false;
        return id.equals("k" + k) || (ambiguous(k) && scanOf(id) > 0 && id.equals("k" + k + "s" + scanOf(id)));
    }

    private static int number(String id) {
        if (id == null || id.length() < 2 || id.length() > 8 || (id.charAt(0) != 'k' && id.charAt(0) != 's')) return -1;
        int n = 0;
        for (int i = 1; i < id.length(); i++) {
            char ch = id.charAt(i);
            if (ch < '0' || ch > '9') return -1;
            n = n * 10 + (ch - '0');
        }
        return n;
    }

    /** Lit « k176=settings;k183=app:paquet/activité » ; tout ce qui est mal formé est ignoré. */
    static Map<String, String> parse(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String part : raw.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 0 || out.size() >= MAX_KEYS) continue;
            String id = part.substring(0, eq), action = part.substring(eq + 1);
            if (validId(id) && validAction(action)) out.put(id, action);
        }
        return out;
    }

    static String serialize(Map<String, String> keys) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : keys.entrySet()) {
            if (!validId(e.getKey()) || !validAction(e.getValue())) continue;
            if (b.length() > 0) b.append(';');
            b.append(e.getKey()).append('=').append(e.getValue());
        }
        return b.toString();
    }

    /** Nouvelle liste avec la touche reliée à « action » (null : liaison retirée, la question reviendra). */
    static String with(String raw, String id, String action) {
        Map<String, String> m = parse(raw);
        if (action == null) m.remove(id);
        else if (validId(id) && validAction(action) && (m.containsKey(id) || m.size() < MAX_KEYS)) m.put(id, action);
        return serialize(m);
    }
}
