// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Films et séries du moment (TMDB). Tout passe par Net (HTTPS, liste blanche, TMDB permis seulement
 * avec une clé). Réponses gardées 6 h en mémoire, affiches en mémoire (8 Mo au plus) et sur la TV
 * (cache de l'appli, 300 images au plus) : Ciné-Match s'ouvre avec ses affiches déjà là.
 */
final class Tmdb {
    private Tmdb() { }

    static final class Title {
        String id, type, name, year, overview, poster, backdrop, genres = "", lang = "";
        double rating, popularity;
        int[] genreIds = new int[0];
        String[] provider; // service connu (filtre par appli), sinon null
    }

    private static final long TTL = 6 * 3600_000L;
    private static final Map<String, Object[]> cache = new HashMap<>();
    private static final LruCache<String, Bitmap> posters = new LruCache<String, Bitmap>(8 << 20) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    private static JSONObject get(String path, String key) throws Exception {
        String url = TmdbPolicy.url(path, key);
        synchronized (cache) {
            Object[] c = cache.get(url);
            if (c != null && System.currentTimeMillis() - (Long) c[0] < TTL) return (JSONObject) c[1];
        }
        JSONObject o = Net.getJson(url, TmdbPolicy.bearer(key) ? "Bearer " + key : null);
        synchronized (cache) { cache.put(url, new Object[]{System.currentTimeMillis(), o}); }
        return o;
    }

    private static List<Title> parse(JSONObject o, String forceType, String[] provider) {
        List<Title> out = new ArrayList<>();
        JSONArray a = o.optJSONArray("results");
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) {
            JSONObject r = a.optJSONObject(i);
            if (r == null || r.optBoolean("adult")) continue;
            String type = forceType != null ? forceType : r.optString("media_type");
            if (!"movie".equals(type) && !"tv".equals(type)) continue;
            Title t = new Title();
            t.id = String.valueOf(r.optLong("id"));
            t.type = type;
            t.name = r.optString("movie".equals(type) ? "title" : "name");
            String date = r.optString("movie".equals(type) ? "release_date" : "first_air_date");
            t.year = date.length() >= 4 ? date.substring(0, 4) : "";
            t.overview = r.optString("overview");
            t.poster = r.isNull("poster_path") ? "" : r.optString("poster_path");
            t.backdrop = r.isNull("backdrop_path") ? "" : r.optString("backdrop_path");
            t.rating = r.optDouble("vote_average", 0);
            t.lang = r.optString("original_language", "").replaceAll("[^a-z]", "");
            t.popularity = r.optDouble("popularity", 0);
            JSONArray g = r.optJSONArray("genre_ids");
            if (g != null) {
                t.genreIds = new int[Math.min(g.length(), 6)];
                for (int k = 0; k < t.genreIds.length; k++) t.genreIds[k] = g.optInt(k);
                StringBuilder gb = new StringBuilder();
                for (int k = 0, n = 0; k < g.length() && n < 2; k++) {
                    String gn = GENRES.get(g.optInt(k));
                    if (gn != null) { gb.append(n++ > 0 ? " · " : "").append(gn); }
                }
                t.genres = gb.toString();
            }
            t.provider = provider;
            if (t.name.isEmpty() || t.poster.isEmpty()) continue;
            out.add(t);
        }
        return out;
    }

    /** Genres TMDB (films et séries) en français. */
    static final Map<Integer, String> GENRES = new HashMap<>();
    static {
        Object[] g = {28, "Action", 12, "Aventure", 16, "Animation", 35, "Comédie", 80, "Policier", 99, "Documentaire",
                18, "Drame", 10751, "Famille", 14, "Fantastique", 36, "Histoire", 27, "Horreur", 10402, "Musique",
                9648, "Mystère", 10749, "Romance", 878, "Science-fiction", 53, "Thriller", 10752, "Guerre", 37, "Western",
                10759, "Action", 10762, "Enfants", 10763, "Actualités", 10764, "Téléréalité", 10765, "Science-fiction",
                10766, "Feuilleton", 10767, "Talk-show", 10768, "Guerre"};
        for (int i = 0; i < g.length; i += 2) GENRES.put((Integer) g[i], (String) g[i + 1]);
    }

    /** Le plus regardé cette semaine, partout. type : "" (tout), "movie" ou "tv". */
    static List<Title> trending(String key, String type) throws Exception {
        return parse(get("/trending/" + (type.isEmpty() ? "all" : type) + "/week", key), type.isEmpty() ? null : type, null);
    }

    /** Le plus populaire sur un service (films et séries mêlés, ou un seul des deux). */
    static List<Title> onProvider(String key, String[] provider, int perType, String type) throws Exception {
        String q = "?with_watch_providers=" + provider[1] + "&watch_region=FR&sort_by=popularity.desc&vote_count.gte=30";
        if (!type.isEmpty()) {
            List<Title> one = parse(get("/discover/" + type + q, key), type, provider);
            return one.size() > perType * 2 ? new ArrayList<>(one.subList(0, perType * 2)) : one;
        }
        List<Title> m = parse(get("/discover/movie" + q, key), "movie", provider);
        List<Title> s = parse(get("/discover/tv" + q, key), "tv", provider);
        List<Title> out = new ArrayList<>();
        for (int i = 0; i < Math.max(m.size(), s.size()) && out.size() < perType * 2; i++) {
            if (i < m.size() && i < perType) out.add(m.get(i));
            if (i < s.size() && i < perType) out.add(s.get(i));
        }
        return out;
    }

    /** Sur mes applis : les meilleurs de chaque service, mêlés, sans doublon. */
    static List<Title> mine(String key, List<String[]> providers, String type) throws Exception {
        List<List<Title>> per = new ArrayList<>();
        for (String[] p : providers) {
            try { per.add(onProvider(key, p, 5, type)); } catch (Exception ignored) { }
        }
        List<Title> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 10; i++)
            for (List<Title> l : per)
                if (i < l.size() && seen.add(l.get(i).type + l.get(i).id)) out.add(l.get(i));
        return out;
    }

    /** Services (France, abonnement) qui proposent ce titre, parmi ceux connus de Lumen. */
    static List<String[]> providersOf(String key, Title t) throws Exception {
        List<String[]> out = new ArrayList<>();
        JSONObject r = get("/" + t.type + "/" + t.id + "/watch/providers", key).optJSONObject("results");
        JSONObject fr = r == null ? null : r.optJSONObject("FR");
        JSONArray flat = fr == null ? null : fr.optJSONArray("flatrate");
        if (flat != null) for (int i = 0; i < flat.length(); i++) {
            String[] p = TmdbPolicy.byProviderId(flat.optJSONObject(i).optInt("provider_id"));
            if (p != null) out.add(p);
        }
        return out;
    }

    // ------------------------------------------------------------------ modes : nouveautés, mieux notés

    static final String POPULAR = "popular", NEW = "new", TOP = "top", FOR_YOU = "foryou", TOP10 = "top10", MY_LIST = "mylist";

    /**
     * Découverte selon le mode, partout (abonnements disponibles en France) ou sur un service.
     * provider null = partout.
     */
    static List<Title> discover(String key, String type, String mode, String[] provider) throws Exception { return discover(key, type, mode, provider, ""); }

    /** mood : envie (RecoMoods) — genres, durée ; les types sans équivalent sont sautés. */
    static List<Title> discover(String key, String type, String mode, String[] provider, String mood) throws Exception {
        List<Title> out = new ArrayList<>();
        List<String> types = RecoMoods.types(mood, type);
        List<List<Title>> per = new ArrayList<>();
        String today = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date());
        for (String ty : types) {
            StringBuilder q = new StringBuilder("/discover/").append(ty).append("?watch_region=FR&with_watch_monetization_types=flatrate");
            if (provider != null) q.append("&with_watch_providers=").append(provider[1]);
            q.append(RecoMoods.query(mood, ty));
            String date = "movie".equals(ty) ? "primary_release_date" : "first_air_date";
            if (NEW.equals(mode)) q.append("&sort_by=").append(date).append(".desc&").append(date).append(".lte=").append(today).append("&vote_count.gte=15");
            else if (TOP.equals(mode)) q.append("&sort_by=vote_average.desc&vote_count.gte=").append(provider == null ? 2000 : 300);
            else q.append("&sort_by=popularity.desc&vote_count.gte=30");
            per.add(parse(get(q.toString(), key), ty, provider));
        }
        for (int i = 0; i < 20 && out.size() < 20; i++) for (List<Title> l : per) if (i < l.size()) out.add(l.get(i));
        return out;
    }

    /** Sur toutes mes applis, selon le mode (les meilleurs de chaque service, mêlés, sans doublon). */
    static List<Title> discoverMine(String key, String type, String mode, List<String[]> providers) throws Exception { return discoverMine(key, type, mode, providers, ""); }

    static List<Title> discoverMine(String key, String type, String mode, List<String[]> providers, String mood) throws Exception {
        List<List<Title>> per = new ArrayList<>();
        for (String[] p : providers) { try { per.add(discover(key, type, mode, p, mood)); } catch (Exception ignored) { } }
        List<Title> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 20 && out.size() < 24; i++)
            for (List<Title> l : per) if (i < l.size() && seen.add(l.get(i).type + l.get(i).id)) out.add(l.get(i));
        return out;
    }

    /** Titres proches de celui-ci (« Titres similaires »). */
    static List<Title> similar(String key, Title t) throws Exception {
        return parse(get("/" + t.type + "/" + t.id + "/recommendations", key), t.type, null);
    }

    /**
     * « Pour toi » : à partir des derniers titres ouverts depuis Lumen (gardés sur la TV seulement),
     * les recommandations de chacun, mêlées, sans ce que tu as déjà ouvert.
     */
    static List<Title> forYou(String key, List<String> history, String type) throws Exception { return forYou(key, history, type, new HashSet<String>()); }

    /** seeds : titres aimés d'abord, puis ouverts ; exclude : déjà vus, pas pour moi (jamais proposés). */
    static List<Title> forYou(String key, List<String> history, String type, Set<String> exclude) throws Exception {
        List<List<Title>> per = new ArrayList<>();
        Set<String> seen = new HashSet<>(history);
        seen.addAll(exclude);
        for (int i = 0; i < history.size() && i < 5; i++) {
            String[] p = history.get(i).split(":");
            if (p.length != 2) continue;
            Title t = new Title();
            t.type = p[0];
            t.id = p[1];
            try { per.add(similar(key, t)); } catch (Exception ignored) { }
        }
        List<Title> out = new ArrayList<>();
        for (int i = 0; i < 20 && out.size() < 20; i++)
            for (List<Title> l : per) {
                if (i >= l.size()) continue;
                Title x = l.get(i);
                if ((type.isEmpty() || type.equals(x.type)) && seen.add(x.type + ":" + x.id)) out.add(x);
            }
        return out;
    }

    /** Détails d'une fiche : durée, âge conseillé en France, distribution, saga, saisons. */
    static final class Details {
        int runtime, seasons;
        String cert = "", collectionId = "", collectionName = "";
        final List<String> cast = new ArrayList<>();
    }

    static Details details(String key, Title t) throws Exception {
        boolean movie = "movie".equals(t.type);
        JSONObject o = get("/" + t.type + "/" + t.id + "?append_to_response=credits," + (movie ? "release_dates" : "content_ratings"), key);
        Details d = new Details();
        if (movie) d.runtime = o.optInt("runtime", 0);
        else {
            JSONArray rt = o.optJSONArray("episode_run_time");
            if (rt != null && rt.length() > 0) d.runtime = rt.optInt(0, 0);
            d.seasons = o.optInt("number_of_seasons", 0);
        }
        JSONObject col = o.optJSONObject("belongs_to_collection");
        if (col != null && col.optLong("id") > 0) { d.collectionId = String.valueOf(col.optLong("id")); d.collectionName = col.optString("name"); }
        JSONObject credits = o.optJSONObject("credits");
        JSONArray cast = credits == null ? null : credits.optJSONArray("cast");
        for (int i = 0; cast != null && i < cast.length() && d.cast.size() < 4; i++) {
            String n = cast.optJSONObject(i) == null ? "" : cast.optJSONObject(i).optString("name");
            if (!n.isEmpty()) d.cast.add(n);
        }
        // âge conseillé : la classification française
        JSONObject ratings = o.optJSONObject(movie ? "release_dates" : "content_ratings");
        JSONArray rs = ratings == null ? null : ratings.optJSONArray("results");
        for (int i = 0; rs != null && i < rs.length(); i++) {
            JSONObject r = rs.optJSONObject(i);
            if (r == null || !"FR".equals(r.optString("iso_3166_1"))) continue;
            if (movie) {
                JSONArray rd = r.optJSONArray("release_dates");
                for (int k = 0; rd != null && k < rd.length() && d.cert.isEmpty(); k++) d.cert = rd.optJSONObject(k).optString("certification", "");
            } else d.cert = r.optString("rating", "");
        }
        return d;
    }

    /** Le titre le plus connu qui correspond à ce nom (« Inception »), ou null. */
    static Title search(String key, String query) throws Exception {
        String q = query == null ? "" : query.trim();
        if (q.length() < 2 || q.length() > 80) return null;
        List<Title> l = parse(get("/search/multi?query=" + java.net.URLEncoder.encode(q, "UTF-8") + "&include_adult=false", key), null, null);
        return l.isEmpty() ? null : l.get(0);
    }

    /**
     * Traits d'un titre pour les goûts (TasteModel). Sans « full » : ce que donnent les listes (genres,
     * époque, langue, popularité, type), sans requête. Avec : mots-clés, acteurs, réalisateur, durée
     * (une requête, gardée 6 h comme les autres).
     */
    static TasteModel.Traits traits(String key, Title t, boolean full, boolean available) {
        TasteModel.Traits tr = new TasteModel.Traits();
        tr.rating = t.rating;
        tr.available = available;
        boolean movie = "movie".equals(t.type);
        tr.keys.add("t:" + t.type);
        for (int g : t.genreIds) { tr.keys.add("g:" + g); if (GENRES.containsKey(g)) tr.names.put("g:" + g, GENRES.get(g)); }
        String d = TasteModel.decade(t.year);
        if (d != null) tr.keys.add(d);
        if (t.lang != null && t.lang.matches("[a-z]{2,3}")) tr.keys.add("l:" + t.lang);
        String p = TasteModel.popularity(t.popularity, t.rating);
        if (p != null) tr.keys.add(p);
        if (!full || key == null) return tr;
        try {
            JSONObject o = get("/" + t.type + "/" + t.id + "?append_to_response=keywords,credits", key);
            if (t.genreIds.length == 0) {
                JSONArray gs = o.optJSONArray("genres");
                for (int i = 0; gs != null && i < gs.length() && i < 6; i++) {
                    tr.keys.add("g:" + gs.optJSONObject(i).optInt("id"));
                    tr.names.put("g:" + gs.optJSONObject(i).optInt("id"), gs.optJSONObject(i).optString("name"));
                }
            }
            JSONObject kw = o.optJSONObject("keywords");
            JSONArray ks = kw == null ? null : kw.optJSONArray(movie ? "keywords" : "results");
            for (int i = 0; ks != null && i < ks.length() && i < 15; i++) tr.keys.add("k:" + ks.optJSONObject(i).optLong("id"));
            JSONObject cr = o.optJSONObject("credits");
            JSONArray cast = cr == null ? null : cr.optJSONArray("cast");
            for (int i = 0; cast != null && i < cast.length() && i < 3; i++) {
                tr.keys.add("c:" + cast.optJSONObject(i).optLong("id"));
                tr.names.put("c:" + cast.optJSONObject(i).optLong("id"), cast.optJSONObject(i).optString("name"));
            }
            JSONArray crew = cr == null ? null : cr.optJSONArray("crew");
            for (int i = 0; crew != null && i < crew.length(); i++) {
                JSONObject c = crew.optJSONObject(i);
                if (c != null && "Director".equals(c.optString("job"))) { tr.keys.add("m:" + c.optLong("id")); tr.names.put("m:" + c.optLong("id"), c.optString("name")); break; }
            }
            JSONArray by = o.optJSONArray("created_by"); // séries : leurs créateurs
            for (int i = 0; by != null && i < by.length() && i < 2; i++) {
                tr.keys.add("m:" + by.optJSONObject(i).optLong("id"));
                tr.names.put("m:" + by.optJSONObject(i).optLong("id"), by.optJSONObject(i).optString("name"));
            }
            int rt = movie ? o.optInt("runtime", 0) : (o.optJSONArray("episode_run_time") != null && o.optJSONArray("episode_run_time").length() > 0 ? o.optJSONArray("episode_run_time").optInt(0) : 0);
            String r = TasteModel.runtime(rt, movie);
            if (r != null) tr.keys.add(r);
        } catch (Exception ignored) { }
        return tr;
    }

    /**
     * Nom lisible d'un trait des goûts (« Science-Fiction », « Christopher Nolan », « Années 90 »…),
     * ou null s'il n'en a pas (les mots-clés TMDB sont en anglais : ils comptent sans être affichés).
     */
    static String traitLabel(String k, Map<String, String> names) {
        if (names != null && names.containsKey(k) && !names.get(k).isEmpty()) return names.get(k);
        try {
            switch (k.charAt(0)) {
                case 'g': { String n = GENRES.get(Integer.parseInt(k.substring(2))); return n; }
                case 'd': { int y = Integer.parseInt(k.substring(2)); return L.t("Années ") + (y < 2000 ? String.valueOf(y % 100) : String.valueOf(y)); }
                case 't': return "tv".equals(k.substring(2)) ? L.t("Séries") : L.t("Films");
                case 'r': return "r:court".equals(k) ? L.t("Formats courts") : null;
                case 'p': return "p:pepite".equals(k) ? L.t("Pépites peu connues") : "p:grandpublic".equals(k) ? L.t("Grands succès") : null;
                case 'l': {
                    String l = k.substring(2);
                    return "fr".equals(l) ? L.t("Cinéma français") : "ja".equals(l) ? L.t("Japonais") : "ko".equals(l) ? L.t("Coréen")
                            : "es".equals(l) ? L.t("Espagnol") : "it".equals(l) ? L.t("Italien") : "de".equals(l) ? L.t("Allemand") : null;
                }
                default: return null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** « Science-Fiction · Christopher Nolan · Années 2010 » (traits sans nom ignorés). */
    static String labels(List<String> keys, Map<String, String> names) {
        StringBuilder b = new StringBuilder();
        for (String k : keys) {
            String n = traitLabel(k, names);
            if (n == null) continue;
            b.append(b.length() > 0 ? "  ·  " : "").append(n);
        }
        return b.toString();
    }

    /** Une page de découverte (réservoir du mode Coup de cœur) : page 1, 2… ; genres « 35|18 » ou « ». */
    static List<Title> discoverPage(String key, String type, String[] provider, String genres, int page, String sort) throws Exception {
        return discoverQuery(key, type, provider, genres == null || genres.isEmpty() ? "" : "&with_genres=" + genres.replace("|", "%7C"), page, sort);
    }

    /**
     * Découverte avec des critères en plus (extra : « &with_keywords=… », « &with_crew=… », une envie de
     * RecoMoods…). provider null : partout, ou sur plusieurs applis avec « &with_watch_providers=8|119 » dans extra.
     */
    static List<Title> discoverQuery(String key, String type, String[] provider, String extra, int page, String sort) throws Exception {
        return discoverQuery(key, type, provider, extra, page, sort, "vote_average.desc".equals(sort) ? 400 : 40, 0);
    }

    /** minVotes, minRating : la note minimale (Ciné-Match : pas de navet populaire ; 0 : pas de note minimale). */
    static List<Title> discoverQuery(String key, String type, String[] provider, String extra, int page, String sort, int minVotes, double minRating) throws Exception {
        StringBuilder q = new StringBuilder("/discover/").append(type).append("?watch_region=FR&with_watch_monetization_types=flatrate&page=").append(Math.max(1, Math.min(page, 20)));
        if (provider != null) q.append("&with_watch_providers=").append(provider[1]);
        if (extra != null) {
            String ex = extra.replace("|", "%7C");
            // une envie a déjà sa note minimale (« &vote_average.gte=6 ») : la plus exigeante des deux suffit
            if (minRating > 0) ex = ex.replaceAll("&vote_average\\.gte=[0-9.]+", "");
            q.append(ex);
        }
        if (minRating > 0) q.append("&vote_average.gte=").append(String.format(java.util.Locale.ROOT, "%.1f", minRating));
        q.append("&sort_by=").append(sort == null ? "popularity.desc" : sort).append("&vote_count.gte=").append(Math.max(0, minVotes));
        return parse(get(q.toString(), key), type, provider);
    }

    // ------------------------------------------------------------------ enregistrer un titre (Ciné-Match)

    static JSONObject toJson(Title t) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", t.id).put("type", t.type).put("name", t.name).put("year", t.year).put("overview", t.overview == null ? "" : t.overview)
                .put("poster", t.poster).put("backdrop", t.backdrop).put("genres", t.genres).put("lang", t.lang)
                .put("rating", t.rating).put("pop", t.popularity);
        JSONArray g = new JSONArray();
        for (int x : t.genreIds) g.put(x);
        o.put("g", g);
        if (t.provider != null && t.provider.length == 3) o.put("prov", new JSONArray().put(t.provider[0]).put(t.provider[1]).put(t.provider[2]));
        return o;
    }

    /** null si l'enregistrement est abîmé (le titre est alors simplement oublié). */
    static Title fromJson(JSONObject o) {
        if (o == null) return null;
        Title t = new Title();
        t.id = o.optString("id");
        t.type = o.optString("type");
        if (!t.id.matches("[0-9]{1,10}") || !("movie".equals(t.type) || "tv".equals(t.type))) return null;
        t.name = o.optString("name");
        t.year = o.optString("year");
        t.overview = o.optString("overview");
        t.poster = o.optString("poster");
        t.backdrop = o.optString("backdrop");
        t.genres = o.optString("genres");
        t.lang = o.optString("lang");
        t.rating = o.optDouble("rating", 0);
        t.popularity = o.optDouble("pop", 0);
        JSONArray g = o.optJSONArray("g");
        if (g != null) {
            t.genreIds = new int[Math.min(g.length(), 6)];
            for (int k = 0; k < t.genreIds.length; k++) t.genreIds[k] = g.optInt(k);
        }
        JSONArray p = o.optJSONArray("prov");
        if (p != null && p.length() == 3) t.provider = new String[]{p.optString(0), p.optString(1), p.optString(2)};
        if (t.name.isEmpty() || !validPath(t.poster) || (!t.backdrop.isEmpty() && !validPath(t.backdrop))) return null;
        return t;
    }

    /** Chemin d'image TMDB (« /abc123.jpg ») : rien d'autre ne va dans une adresse ni dans un nom de fichier. */
    static boolean validPath(String p) { return p != null && p.matches("/[A-Za-z0-9_-]{1,64}\\.(jpg|png)"); }

    /** Série : { nom, nombre de saisons, date du dernier épisode diffusé, saison de ce dernier épisode } (alerte « nouvelle saison »). */
    static String[] seasonInfo(String key, String id) throws Exception {
        if (!id.matches("[0-9]{1,10}")) return null;
        JSONObject o = get("/tv/" + id, key);
        JSONObject last = o.optJSONObject("last_episode_to_air");
        return new String[]{o.optString("name"), String.valueOf(o.optInt("number_of_seasons", 0)),
                last == null ? "" : last.optString("air_date", ""), last == null ? "0" : String.valueOf(last.optInt("season_number", 0))};
    }

    /** Les titres les plus connus d'un genre (les plus notés sur TMDB, où qu'ils soient) : « Faisons connaissance ». */
    static List<Title> famous(String key, String type, int genre, int page) throws Exception {
        return parse(get("/discover/" + type + "?sort_by=vote_count.desc&with_genres=" + genre + "&page=" + Math.max(1, Math.min(page, 5)), key), type, null);
    }

    /** Les films d'une saga, dans l'ordre de sortie. */
    static List<Title> collection(String key, String id) throws Exception {
        if (!id.matches("[0-9]{1,10}")) return new ArrayList<>();
        JSONObject o = get("/collection/" + id, key);
        JSONArray parts = o.optJSONArray("parts");
        JSONObject wrap = new JSONObject();
        wrap.put("results", parts == null ? new JSONArray() : parts);
        List<Title> l = parse(wrap, "movie", null);
        java.util.Collections.sort(l, new java.util.Comparator<Title>() {
            @Override public int compare(Title x, Title y) { return x.year.compareTo(y.year); }
        });
        return l;
    }

    /** Bande-annonce YouTube (clé vidéo), en français de préférence ; null s'il n'y en a pas. */
    static String trailer(String key, Title t) {
        for (String lang : new String[]{"fr-FR", "en-US"}) {
            try {
                JSONArray r = get("/" + t.type + "/" + t.id + "/videos?language=" + lang, key).optJSONArray("results");
                if (r == null) continue;
                for (int i = 0; i < r.length(); i++) {
                    JSONObject v = r.optJSONObject(i);
                    if (v != null && "YouTube".equals(v.optString("site")) && "Trailer".equals(v.optString("type"))
                            && v.optString("key").matches("[A-Za-z0-9_-]{6,20}")) return v.optString("key");
                }
            } catch (Exception ignored) { }
        }
        return null;
    }

    /** Logo officiel du titre (PNG transparent), en français de préférence ; null s'il n'y en a pas. */
    static Bitmap logo(String key, Title t) {
        try {
            JSONObject o = get("/" + t.type + "/" + t.id + "/images?include_image_language=fr,en,null", key);
            JSONArray l = o.optJSONArray("logos");
            if (l == null || l.length() == 0) return null;
            String path = null;
            for (String lang : new String[]{"fr", "en"}) {
                for (int i = 0; i < l.length() && path == null; i++) {
                    JSONObject x = l.optJSONObject(i);
                    if (x != null && lang.equals(x.optString("iso_639_1")) && x.optString("file_path").endsWith(".png")) path = x.optString("file_path");
                }
                if (path != null) break;
            }
            return path == null ? null : poster(path, 500);
        } catch (Exception e) {
            return null;
        }
    }

    /** Affiche (petite taille), gardée en mémoire. */
    static Bitmap poster(String path, int width) {
        if (path == null || path.isEmpty()) return null;
        String k = width + path;
        Bitmap b = posters.get(k);
        if (b != null) return b;
        java.io.File f = diskFile(path, width);
        if (f != null && f.isFile()) {
            b = BitmapFactory.decodeFile(f.getAbsolutePath());
            if (b != null) { posters.put(k, b); f.setLastModified(System.currentTimeMillis()); return b; }
        }
        try {
            byte[] d = Net.getBytes("https://image.tmdb.org/t/p/w" + width + path, 2 << 20);
            b = BitmapFactory.decodeByteArray(d, 0, d.length);
            if (b != null) { posters.put(k, b); keep(f, d); }
            return b;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ affiches gardées sur la TV

    private static volatile java.io.File disk;
    private static int writes;
    private static final int DISK_MAX = 300;

    /** Dossier du cache des affiches (cache de l'appli : Android peut le vider, rien n'en dépend). */
    static void diskCache(java.io.File dir) { disk = dir; }

    private static java.io.File diskFile(String path, int width) {
        java.io.File d = disk;
        if (d == null || !validPath(path)) return null;
        return new java.io.File(d, "w" + width + "_" + path.substring(1));
    }

    private static void keep(java.io.File f, byte[] data) {
        if (f == null) return;
        try {
            java.io.File dir = f.getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return;
            java.io.File tmp = new java.io.File(dir, f.getName() + ".part");
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(tmp)) { o.write(data); }
            if (!tmp.renameTo(f)) tmp.delete();
            synchronized (Tmdb.class) { if (++writes % 40 == 0) prune(dir); }
        } catch (Exception ignored) { }
    }

    /** Au-delà de 300 images, les moins récemment vues partent. */
    private static void prune(java.io.File dir) {
        java.io.File[] all = dir.listFiles();
        if (all == null || all.length <= DISK_MAX) return;
        java.util.Arrays.sort(all, new java.util.Comparator<java.io.File>() {
            @Override public int compare(java.io.File x, java.io.File y) { return Long.compare(x.lastModified(), y.lastModified()); }
        });
        for (int i = 0; i < all.length - DISK_MAX * 3 / 4; i++) all[i].delete();
    }
}
