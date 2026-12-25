// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.Html;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fichiers gardés sur la TV : les photos et vidéos envoyées du téléphone, et les vidéos des ambiances,
 * téléchargées en arrière-plan depuis Wikimedia Commons (licences libres, crédit affiché à l'écran).
 */
final class Online {
    static final String MINE = "perso", COSY = "cosy";
    /** Fonds que Lumen téléchargeait avant la 4.55 : leurs dossiers sont effacés de la TV. Jamais MINE. */
    private static final String[] RETIRED = {"espace", "nature", "animaux", "videos", "potd"};

    interface Listener { void onThemeUpdated(String theme); }

    private static final long DAY = 24L * 3600 * 1000;
    /** Espace toujours laissé libre sur la TV avant de télécharger une vidéo (fichiers de plusieurs centaines de Mo). */
    static final long RESERVE = 2L << 30;

    private final Context ctx;
    private final Prefs prefs;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Listener listener;

    Online(Context c, Prefs p) {
        ctx = c.getApplicationContext();
        prefs = p;
        NetPolicy.setPexelsEnabled(!prefs.pexelsKey().isEmpty());
        NetPolicy.setTmdbEnabled(!prefs.tmdbKey().isEmpty());
        sweepLater();
    }

    /** Au démarrage : efface les téléchargements interrompus et les fichiers que plus rien n'utilise. */
    void sweepLater() {
        exec.execute(new Runnable() { @Override public void run() { try { sweep(); } catch (Throwable ignored) { } } });
    }

    private synchronized void sweep() {
        dropRetired();
        if (cosyRunning) return; // « Mes photos et vidéos » n'est jamais balayé
        File[] fs = new File(ctx.getFilesDir(), "online/" + COSY).listFiles();
        if (fs == null) return;
        Set<String> used = new HashSet<>();
        JSONArray idx = readIndex(COSY);
        for (int i = 0; i < idx.length(); i++) { JSONObject o = idx.optJSONObject(i); if (o != null) used.add(o.optString("file")); }
        for (File f : fs) if (!f.isDirectory() && !f.getName().endsWith(".json") && !used.contains(f.getName())) f.delete();
    }

    /** Rend à la TV la place des fonds téléchargés par les versions précédentes, une fois pour toutes. */
    private void dropRetired() {
        boolean any = false;
        for (String t : RETIRED) {
            File d = new File(ctx.getFilesDir(), "online/" + t);
            File[] fs = d.listFiles();
            if (fs == null) continue;
            for (File f : fs) f.delete();
            any |= d.delete();
        }
        if (!any) return;
        new File(catalogDir(), "fonds.json").delete();
        clearThumbs(); // ceux des ambiances reviennent à la demande
    }

    private void clearThumbs() {
        File[] th = new File(catalogDir(), "thumbs").listFiles();
        if (th != null) for (File f : th) f.delete();
    }

    /** Place occupée par Lumen, par catégorie : {ambiances, mes envois} en octets. */
    long[] storage() {
        return new long[]{size(COSY) + size(new File(catalogDir(), "thumbs")), size(MINE)};
    }

    private long size(String theme) { return size(new File(ctx.getFilesDir(), "online/" + theme)); }

    private static long size(File d) {
        long t = 0;
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) t += f.isDirectory() ? size(f) : f.length();
        return t;
    }

    /**
     * Vide les vidéos d'ambiance téléchargées (jamais celles envoyées du téléphone).
     * Les vidéos choisies restent cochées : elles reviendront seulement si la place le permet.
     */
    synchronized void clearCosy() {
        JSONArray idx = readIndex(COSY), keep = new JSONArray();
        Set<String> kept = new HashSet<>();
        for (int i = 0; i < idx.length(); i++) {
            JSONObject o = idx.optJSONObject(i);
            if (o != null && o.optString("page").startsWith("mine:")) { keep.put(o); kept.add(o.optString("file")); }
        }
        File[] fs = dir(COSY).listFiles();
        if (fs != null) for (File f : fs) if (!f.getName().endsWith(".json") && !kept.contains(f.getName())) f.delete();
        writeIndex(COSY, keep);
        notifyUpdated(COSY);
        clearThumbs();
        File[] cache = ctx.getCacheDir().listFiles();
        if (cache != null) for (File f : cache) if (!f.getName().endsWith(".wav")) f.delete();
    }

    /** « 1,2 Go », « 340 Mo ». */
    static String human(long bytes) {
        if (bytes >= (1L << 30)) return String.format(java.util.Locale.FRANCE, "%.1f Go", bytes / (double) (1L << 30));
        return Math.max(0, bytes >> 20) + " Mo";
    }

    void setListener(Listener l) { listener = l; }

    /** Téléchargements uniquement quand Lumen est à l'écran : jamais pendant Netflix, Plex… */
    private volatile boolean active = true;
    void setActive(boolean a) { active = a; }

    private File dir(String theme) {
        File d = new File(ctx.getFilesDir(), "online/" + theme);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    // ------------------------------------------------------------------ index local

    private synchronized JSONArray readIndex(String theme) {
        try {
            File f = new File(dir(theme), "index.json");
            if (!f.exists()) return new JSONArray();
            if (f.length() > (4 << 20)) return new JSONArray();
            byte[] b = new byte[(int) f.length()];
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                int off = 0, n;
                while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
            }
            return new JSONArray(new String(b, "UTF-8"));
        } catch (Exception e) { return new JSONArray(); }
    }

    private synchronized void writeIndex(String theme, JSONArray a) {
        try { SafeFile.write(new File(dir(theme), "index.json"), a.toString().getBytes("UTF-8")); }
        catch (Exception ignored) { } // encodage UTF-8 : toujours disponible
    }

    /** Fonds déjà téléchargés pour un thème. */
    List<WallItem> items(String theme) {
        List<WallItem> out = new ArrayList<>();
        JSONArray a = readIndex(theme);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            File f = new File(dir(theme), o.optString("file"));
            if (!f.exists()) continue;
            String fn = o.optString("file").toLowerCase();
            boolean isVideo = fn.endsWith(".mp4") || fn.endsWith(".webm") || fn.endsWith(".mkv")
                    || fn.endsWith(".mov") || fn.endsWith(".m4v");
            int kind = isVideo ? WallItem.VIDEO_FILE : WallItem.IMAGE_FILE;
            out.add(new WallItem(kind, theme + ":" + o.optString("id"), f.getAbsolutePath(),
                    o.optString("title"), o.optString("credit")));
        }
        return out;
    }

    // État visible du téléchargement, par thème (ex. « Vidéo 2 sur 4 · 37 % »)
    private final java.util.Map<String, String> status = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile String lastError = "";

    String status(String theme) {
        String s = status.get(theme);
        return s == null ? "" : s;
    }

    private void setStatus(String theme, String s) { status.put(theme, s); }

    /** Téléchargement en cours (« Ambiances · Pluie · 37 % »), ou vide. Sert au petit indicateur de l'accueil. */
    String activity() {
        if (!cosyRunning) return "";
        String st = status(COSY);
        return "Ambiances" + (st.isEmpty() ? " · préparation…" : " · " + st);
    }

    // ------------------------------------------------------------------ téléchargement

    private static final class Candidate {
        String id, url, title, credit, ext, group = "";
        long maxBytes;
        int height;
        double duration;
        String page = "";
        String fallbackUrl;
        String thumb = "";
        boolean pexels;

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("url", url); o.put("title", title); o.put("credit", credit); o.put("ext", ext);
            o.put("group", group); o.put("max", maxBytes); o.put("h", height); o.put("dur", duration);
            o.put("page", page); o.put("fb", fallbackUrl == null ? "" : fallbackUrl); o.put("thumb", thumb);
            o.put("pexels", pexels);
            return o;
        }

        static Candidate fromJson(JSONObject o) {
            Candidate c = new Candidate();
            c.id = o.optString("id"); c.url = o.optString("url"); c.title = o.optString("title");
            c.credit = o.optString("credit"); c.ext = o.optString("ext", ".webm"); c.group = o.optString("group");
            c.maxBytes = o.optLong("max"); c.height = o.optInt("h"); c.duration = o.optDouble("dur", 0);
            c.page = o.optString("page"); c.fallbackUrl = o.optString("fb").isEmpty() ? null : o.optString("fb");
            c.thumb = o.optString("thumb"); c.pexels = o.optBoolean("pexels");
            return c;
        }
    }

    /** Une vidéo proposée dans le choix des vidéos (aperçu, titre, durée…). */
    static final class Pick {
        final String key, title, credit, group, thumbUrl;
        final int height;
        final double duration;
        final boolean pexels;
        Pick(Candidate c) {
            key = c.page; title = c.title; credit = c.credit; group = c.group; thumbUrl = c.thumb;
            height = c.height; duration = c.duration; pexels = c.pexels;
        }
    }

    /** Libère de la place : d'abord les fonds masqués, puis les plus anciens. */
    private JSONArray prune(String theme, JSONArray index) {
        int max = COSY_MAX;
        Set<String> hidden = prefs.hiddenWalls();
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < index.length(); i++)
            if (hidden.contains(theme + ":" + index.optJSONObject(i).optString("id"))) order.add(i);
        for (int i = 0; i < index.length(); i++) if (!order.contains(i)) order.add(i);
        int drop = Math.max(0, index.length() - max);
        long total = 0;
        for (int i = 0; i < index.length(); i++) total += new File(dir(theme), index.optJSONObject(i).optString("file")).length();
        // jamais au point de remplir la TV : on garde toujours RESERVE d'espace libre pour le système
        long cap = Math.min(COSY_DISK, Math.max(0, total + dir(theme).getUsableSpace() - RESERVE));
        int k = 0;
        while (total > cap && k < order.size() - 1) {
            total -= new File(dir(theme), index.optJSONObject(order.get(k)).optString("file")).length();
            k++;
        }
        drop = Math.max(drop, k);
        if (drop == 0) return index;
        Set<Integer> gone = new HashSet<>(order.subList(0, Math.min(drop, order.size())));
        JSONArray out = new JSONArray();
        for (int i = 0; i < index.length(); i++) {
            JSONObject o = index.optJSONObject(i);
            if (gone.contains(i)) new File(dir(theme), o.optString("file")).delete();
            else out.put(o);
        }
        return out;
    }

    // ------------------------------------------------------------------ mes photos et vidéos (envoyées du téléphone)

    File mineDir() { return dir(MINE); }

    synchronized void addMine(String id, String file, String title) {
        try {
            JSONArray index = readIndex(MINE);
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("file", file); o.put("title", title); o.put("credit", "");
            o.put("t", System.currentTimeMillis());
            index.put(o);
            writeIndex(MINE, index);
        } catch (Exception ignored) { }
    }

    synchronized void removeMine(String wallId) {
        if (wallId == null) return;
        forget(wallId.startsWith(MINE + ":") ? wallId : MINE + ":" + wallId);
    }

    /** Supprime du disque un fond masqué. */
    void forget(String wallId) {
        int c = wallId.indexOf(':');
        if (c < 0) return;
        String theme = wallId.substring(0, c), id = wallId.substring(c + 1);
        JSONArray index = readIndex(theme), out = new JSONArray();
        for (int i = 0; i < index.length(); i++) {
            JSONObject o = index.optJSONObject(i);
            if (id.equals(o.optString("id"))) new File(dir(theme), o.optString("file")).delete();
            else out.put(o);
        }
        writeIndex(theme, out);
    }

    private void notifyUpdated(final String theme) {
        main.post(new Runnable() {
            @Override public void run() { if (listener != null) listener.onThemeUpdated(theme); }
        });
    }

    // ------------------------------------------------------------------ vidéos Commons

    private boolean want4k() { return prefs.video4k(); }

    /**
     * Plus grande hauteur de vidéo VP9 que la TV décode avec sa puce vidéo (0 : aucune puce VP9).
     * Les vidéos Commons sont en VP9 ; beaucoup de box d'avant 2016 ne le décodent qu'au processeur,
     * et une 1080p y saccade et fait chauffer la TV. Calculé une fois.
     */
    private static int vp9Max = -1;
    static synchronized int vp9HardwareHeight() {
        if (vp9Max >= 0) return vp9Max;
        int best = 0;
        try {
            for (android.media.MediaCodecInfo info : new android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (info.isEncoder() || VideoPolicy.softwareCodec(info.getName())) continue;
                for (String type : info.getSupportedTypes()) {
                    if (!"video/x-vnd.on2.vp9".equalsIgnoreCase(type)) continue;
                    android.media.MediaCodecInfo.VideoCapabilities v = info.getCapabilitiesForType(type).getVideoCapabilities();
                    if (v == null) continue;
                    if (v.isSizeSupported(3840, 2160)) best = Math.max(best, 2160);
                    else if (v.isSizeSupported(1920, 1080)) best = Math.max(best, 1080);
                    else if (v.isSizeSupported(1280, 720)) best = Math.max(best, 720);
                }
            }
        } catch (Throwable t) {
            best = 1080; // liste illisible : on garde le comportement d'avant
        }
        vp9Max = best;
        return best;
    }

    /**
     * Requête vidéo Commons. exclude : mots interdits dans le titre ; include (facultatif) : au moins un
     * de ces mots doit figurer dans le titre ; minDur : durée minimale en secondes.
     */
    /**
     * Fichiers vidéo Commons d'un catalogue (generator = « &titles=… »). Choisit le transcodage VP9 le plus
     * net (2160p en mode 4K, sinon 1080p) dont la taille estimée tient sous la limite, avec en secours
     * la définition inférieure.
     */
    private List<Candidate> commonsVideoQuery(String generator, int minH) throws Exception {
        List<Candidate> out = new ArrayList<>();
        String url = "https://commons.wikimedia.org/w/api.php?action=query&format=json" + generator
                + "&prop=videoinfo&viprop=url|size|mime|derivatives|extmetadata&viurlwidth=500" // tailles standard Wikimedia seulement (sinon refus 429)
                + "&viextmetadatafilter=Artist|LicenseShortName|ObjectName";
        JSONObject q = getJson(url).optJSONObject("query");
        if (q == null) return out;
        JSONObject pages = q.getJSONObject("pages");
        Iterator<String> it = pages.keys();
        int targetH = VideoPolicy.vp9Target(want4k(), vp9HardwareHeight());
        while (it.hasNext()) {
            JSONObject p = pages.getJSONObject(it.next());
            JSONArray vi = p.optJSONArray("videoinfo");
            if (vi == null || vi.length() == 0) continue;
            JSONObject info = vi.getJSONObject(0);
            int w = info.optInt("width"), h = info.optInt("height");
            double dur = info.optDouble("duration", 0);
            if (h < minH || w < h * 1.6f) continue; // paysage, assez grand
            long cap = (want4k() ? 900L : 450L) << 20;
            JSONArray der = info.optJSONArray("derivatives");
            String best = null, second = null;
            int bestH = 0, secondH = 0;
            if (der != null) for (int k = 0; k < der.length(); k++) {
                JSONObject d = der.getJSONObject(k);
                String type = d.optString("type");
                int dh = d.optInt("height");
                if (!type.contains("webm") || !type.contains("vp9")) continue;
                if (dh > targetH || dh < minH) continue;
                long bw = d.optLong("bandwidth", 0);
                if (bw > 0 && dur > 0 && (long) (bw * dur / 8) > cap * 95 / 100) continue; // trop lourd
                String src = d.optString("src");
                if (dh > bestH) { second = best; secondH = bestH; bestH = dh; best = src; }
                else if (dh > secondH && dh < bestH) { secondH = dh; second = src; }
            }
            if (best == null) continue;
            JSONObject meta = info.optJSONObject("extmetadata");
            String title = meta != null ? value(meta, "ObjectName") : "";
            if (title.isEmpty()) title = p.optString("title").replaceFirst("^File:", "").replaceAll("\\.[A-Za-z0-9]+$", "");
            String artist = meta != null ? value(meta, "Artist") : "";
            String lic = meta != null ? value(meta, "LicenseShortName") : "";
            if (!NetPolicy.freeLicense(lic)) continue; // licences libres uniquement
            Candidate c = new Candidate();
            c.id = "wmv_" + p.optLong("pageid");
            c.url = best.startsWith("//") ? "https:" + best : best;
            if (second != null) c.fallbackUrl = second.startsWith("//") ? "https:" + second : second;
            c.maxBytes = cap;
            c.title = clean(title);
            c.credit = clean((artist.isEmpty() ? "Wikimedia Commons" : artist) + (lic.isEmpty() ? "" : " · " + lic));
            c.ext = ".webm";
            c.height = bestH;
            c.duration = dur;
            c.page = p.optString("title");
            String th = info.optString("thumburl");
            if (th.startsWith("//")) th = "https:" + th;
            c.thumb = th;
            out.add(c);
        }
        return out;
    }

    // ------------------------------------------------------------------ ambiances (catalogue fermé)

    static final String[] COSY_NAMES = CosyCatalog.NAMES;
    private static final int COSY_PER_KIND = 8, COSY_MAX = 6 * COSY_PER_KIND + 30;
    private static final long COSY_DISK = 2L << 30;
    private final ExecutorService cosyExec = Executors.newSingleThreadExecutor();
    private volatile boolean cosyRunning;

    /** Vidéos d'une ambiance : d'abord celles envoyées du téléphone, puis celles cochées. */
    List<WallItem> cosyItems(int kind) {
        List<WallItem> mine = new ArrayList<>(), chosen = new ArrayList<>();
        JSONArray a = readIndex(COSY);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || !String.valueOf(kind).equals(o.optString("group"))) continue;
            String page = o.optString("page");
            boolean isMine = page.startsWith("mine:");
            if (!isMine && !prefs.videoOk(page)) continue;
            File f = new File(dir(COSY), o.optString("file"));
            if (!f.exists()) continue;
            WallItem w = new WallItem(WallItem.VIDEO_FILE, COSY + ":" + o.optString("id"), f.getAbsolutePath(),
                    o.optString("title"), o.optString("credit"));
            (isMine ? mine : chosen).add(w);
        }
        mine.addAll(chosen);
        return mine;
    }

    /** Vidéos d'ambiance envoyées depuis le téléphone (toutes ambiances). */
    List<WallItem> cosyMine() {
        List<WallItem> out = new ArrayList<>();
        JSONArray a = readIndex(COSY);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || !o.optString("page").startsWith("mine:")) continue;
            File f = new File(dir(COSY), o.optString("file"));
            if (!f.exists()) continue;
            int k = o.optInt("group", 0);
            String amb = k >= 0 && k < COSY_NAMES.length ? COSY_NAMES[k] : "";
            out.add(new WallItem(WallItem.VIDEO_FILE, COSY + ":" + o.optString("id"), f.getAbsolutePath(),
                    o.optString("title") + " · " + amb, ""));
        }
        return out;
    }

    File cosyDir() { return dir(COSY); }

    /** « Ne plus montrer cette vidéo » : décoche la vidéo (ou supprime celle envoyée du téléphone) et l'efface. */
    void dismissCosy(String wallId) {
        if (wallId == null || !wallId.startsWith(COSY + ":")) return;
        String id = wallId.substring(COSY.length() + 1);
        JSONArray a = readIndex(COSY);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || !id.equals(o.optString("id"))) continue;
            String page = o.optString("page");
            if (!page.startsWith("mine:")) prefs.setVideoOk(page, false);
        }
        forget(wallId);
    }

    /** Ajoute une vidéo envoyée du téléphone à une ambiance (elle passe avant les autres). */
    synchronized void addCosyMine(int kind, String id, String file, String title) {
        try {
            JSONArray index = readIndex(COSY);
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("file", file); o.put("title", title); o.put("credit", "");
            o.put("page", "mine:" + id); o.put("group", String.valueOf(kind));
            o.put("t", System.currentTimeMillis());
            index.put(o);
            writeIndex(COSY, index);
        } catch (Exception ignored) { }
        notifyUpdated(COSY);
    }

    boolean cosyBusy() { return cosyRunning; }

    /**
     * Complète chaque ambiance jusqu'à COSY_PER_KIND vidéos, uniquement depuis CosyCatalog.
     * D'abord une vidéo par ambiance (pour que toutes soient vite disponibles), puis la suivante.
     * File séparée du reste : une grosse vidéo ne bloque rien d'autre.
     */
    void refreshCosy() {
        if (cosyRunning) return;
        cosyRunning = true;
        cosyExec.execute(new Runnable() {
            @Override public void run() {
                try {
                    purgeOffCatalog(COSY);
                    setStatus(COSY, "Préparation…");
                    lastError = "";
                    List<Candidate> all = catalog(SCOPE_COSY, false);
                    for (int round = 1; round <= COSY_PER_KIND && active; round++)
                        for (int k = 0; k < COSY_NAMES.length && active; k++)
                            if (cosyItems(k).size() < round) cosyFetchOne(k, all);
                    // on garde la raison d'un échec visible (sinon l'écran ne dit rien)
                    setStatus(COSY, lastError.isEmpty() ? "" : Messages.download(lastError));
                    if (!lastError.isEmpty()) CrashLog.note(ctx, "Ambiances : " + lastError);
                } catch (Throwable e) {
                    lastError = "Commons : " + e.getMessage();
                    CrashLog.note(ctx, "Ambiances : " + lastError);
                    setStatus(COSY, Messages.download(lastError));
                } finally { cosyRunning = false; }
            }
        });
    }

    /** Efface les vidéos qui ne sont plus cochées (ou qui viennent d'une version précédente sans choix). */
    private void purgeOffCatalog(String theme) {
        JSONArray idx = readIndex(theme), keep = new JSONArray();
        boolean changed = false;
        for (int i = 0; i < idx.length(); i++) {
            JSONObject o = idx.optJSONObject(i);
            if (o == null) continue;
            String page = o.optString("page");
            boolean ok = page.startsWith("mine:") || prefs.videoOk(page);
            if (!ok) {
                new File(dir(theme), o.optString("file")).delete();
                changed = true;
            } else keep.put(o);
        }
        if (changed) { writeIndex(theme, keep); notifyUpdated(theme); }
    }

    /** Télécharge la prochaine vidéo cochée pour cette ambiance (pas encore là). */
    private void cosyFetchOne(int kind, List<Candidate> all) {
        String name = COSY_NAMES[kind];
        JSONArray index = readIndex(COSY);
        Set<String> known = new HashSet<>();
        for (int i = 0; i < index.length(); i++) known.add(index.optJSONObject(i).optString("id"));
        for (Candidate c : all) {
            if (!active) return;
            if (!cosyGroup(kind).equals(c.group) || !prefs.videoOk(c.page) || known.contains(c.id)) continue;
            String file = fetchMedia(c, c.url, COSY, name);
            if (file == null && c.fallbackUrl != null) file = fetchMedia(c, c.fallbackUrl, COSY, name);
            if (file == null) continue;
            try {
                JSONObject o = new JSONObject();
                o.put("id", c.id); o.put("file", file); o.put("title", c.title); o.put("credit", c.credit);
                o.put("page", c.page);
                o.put("group", String.valueOf(kind));
                o.put("t", System.currentTimeMillis());
                JSONArray idx = readIndex(COSY);
                idx.put(o);
                writeIndex(COSY, prune(COSY, idx));
            } catch (Exception ignored) { }
            notifyUpdated(COSY);
            return;
        }
    }

    // ------------------------------------------------------------------ choix des vidéos (catalogue + Pexels)

    static final String SCOPE_COSY = "cosy";
    /** Groupe des vidéos d'ambiance : « cosy:<n° d'ambiance> ». */
    static String cosyGroup(int kind) { return "cosy:" + kind; }

    private File catalogDir() {
        File d = new File(ctx.getFilesDir(), "catalog");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /**
     * Vidéos proposées pour les ambiances : le catalogue fermé de Commons, plus les
     * suggestions Pexels si une clé est réglée. Mis en cache un jour. Ne télécharge aucune vidéo.
     */
    synchronized List<Candidate> catalog(String scope, boolean force) throws Exception {
        File f = new File(catalogDir(), scope + ".json");
        String sig = "v2" + (prefs.pexelsKey().isEmpty() ? "0" : "1") + (want4k() ? "4k" : "hd"); // v2 : aperçus en 500 px
        if (!force && f.exists() && System.currentTimeMillis() - f.lastModified() < DAY) {
            try {
                JSONObject o = new JSONObject(new String(readAll(f), "UTF-8"));
                if (sig.equals(o.optString("sig"))) {
                    List<Candidate> out = new ArrayList<>();
                    JSONArray a = o.getJSONArray("items");
                    for (int i = 0; i < a.length(); i++) out.add(Candidate.fromJson(a.getJSONObject(i)));
                    return out;
                }
            } catch (Exception ignored) { }
        }
        List<Candidate> out = new ArrayList<>();
        for (Candidate c : commonsVideoQuery("&titles=" + enc(CosyCatalog.allTitles()), 720)) {
            int k = CosyCatalog.kindOf(c.page);
            if (k >= 0) { c.group = cosyGroup(k); out.add(c); }
        }
        // ordre du catalogue (l'API renvoie les pages dans le désordre)
        final List<String> order = new ArrayList<>(java.util.Arrays.asList(CosyCatalog.allTitles().split("\\|")));
        java.util.Collections.sort(out, new java.util.Comparator<Candidate>() {
            @Override public int compare(Candidate x, Candidate y) { return order.indexOf(x.page) - order.indexOf(y.page); }
        });
        if (!prefs.pexelsKey().isEmpty()) {
            for (String[] q : Pexels.COSY_QUERIES) {
                try { out.addAll(pexelsSearch(q[1], q[0], 10)); }
                catch (Exception e) { lastError = "Pexels : " + e.getMessage(); }
            }
        }
        try {
            JSONObject o = new JSONObject();
            o.put("sig", sig);
            JSONArray a = new JSONArray();
            for (Candidate c : out) a.put(c.toJson());
            o.put("items", a);
            SafeFile.write(f, o.toString().getBytes("UTF-8"));
        } catch (Exception ignored) { }
        return out;
    }

    private volatile List<Pick> lastPicks = new ArrayList<>();
    void rememberPicks(List<Pick> p) { lastPicks = p; }
    List<Pick> lastPicks() { return lastPicks; }

    /** Pour l'écran de choix : la liste des vidéos proposées (appel bloquant, hors du fil principal). */
    List<Pick> picks(String scope) throws Exception {
        List<Pick> out = new ArrayList<>();
        for (Candidate c : catalog(scope, false)) out.add(new Pick(c));
        return out;
    }

    /** Aperçu d'une vidéo proposée : petite image JPEG téléchargée, vérifiée et réécrite (cache local). */
    File thumbOf(Pick p) {
        File d = new File(catalogDir(), "thumbs");
        if (!d.exists()) d.mkdirs();
        String name = "t" + Integer.toHexString(p.key.hashCode());
        File done = new File(d, name + ".jpg");
        if (done.exists() && done.length() > 0) return done;
        List<String> urls = p.pexels ? java.util.Collections.singletonList(p.thumbUrl) : CommonsThumb.candidates(p.thumbUrl, p.key);
        String why = "aucune adresse";
        for (String u : urls) {
            if (u == null || u.isEmpty()) continue;
            File raw = new File(d, name + ".raw");
            for (int attempt = 0; ; attempt++) {
                try {
                    politeWait();
                    byte[] b = Net.getBytes(NetPolicy.https(u), 3 << 20);
                    try (OutputStream o = new FileOutputStream(raw)) { o.write(b); }
                    File ok = MediaGuard.accept(raw, d, name, false, true);
                    if (ok != null) return ok;
                    why = "image refusée (" + b.length + " octets)";
                    break;
                } catch (Net.HttpError e) {
                    raw.delete();
                    why = e.getMessage();
                    if (!e.busy()) break;                 // 404… : on passe à la taille suivante
                    if (attempt >= 3) { thumbError = why; return null; } // le serveur sature : on réessaiera plus tard
                    // le serveur demande de ralentir : tout le monde attend, puis on redemande la même image
                    backOff(e.retryAfterSec > 0 ? e.retryAfterSec * 1000L : 2000L << attempt);
                } catch (Exception e) {
                    raw.delete();
                    why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                    break;
                }
            }
        }
        thumbError = why;
        CrashLog.note(ctx, "Aperçu indisponible : " + p.key + " → " + why);
        return null;
    }

    /** Aperçus Wikimedia : une demande à la fois, espacées, et pause commune quand le serveur dit « trop vite ». */
    private static final Object THUMB_LOCK = new Object();
    private static long thumbNext = 0;

    private static void politeWait() throws InterruptedException {
        long wait;
        synchronized (THUMB_LOCK) {
            long now = System.currentTimeMillis();
            long at = Math.max(now, thumbNext);
            thumbNext = at + 250;
            wait = at - now;
        }
        if (wait > 0) Thread.sleep(wait);
    }

    private static void backOff(long ms) {
        ms = Math.min(ms, 30_000);
        synchronized (THUMB_LOCK) { thumbNext = Math.max(thumbNext, System.currentTimeMillis() + ms); }
    }

    /** Aperçu déjà présent sur la TV (sans réseau), ou null. */
    File thumbCached(Pick p) {
        File f = new File(new File(catalogDir(), "thumbs"), "t" + Integer.toHexString(p.key.hashCode()) + ".jpg");
        return f.exists() && f.length() > 0 ? f : null;
    }

    /** Prépare en arrière-plan les aperçus manquants (un à la fois, file polie), pour le téléphone. */
    void prefetchThumbs(final List<Pick> picks) {
        if (!prefetching.compareAndSet(false, true)) return; // déjà en cours
        thumbWorker.execute(new Runnable() {
            @Override public void run() {
                try { for (Pick p : picks) if (thumbCached(p) == null) thumbOf(p); }
                finally { prefetching.set(false); }
            }
        });
    }

    private final java.util.concurrent.atomic.AtomicBoolean prefetching = new java.util.concurrent.atomic.AtomicBoolean();

    private final java.util.concurrent.ExecutorService thumbWorker = java.util.concurrent.Executors.newSingleThreadExecutor();

    /** Dernière raison d'échec d'un aperçu (affichée dans l'écran de choix). */
    volatile String thumbError = "";

    // ------------------------------------------------------------------ Pexels (facultatif, clé personnelle)

    /**
     * Recherche Pexels : uniquement si l'utilisateur a réglé sa propre clé. Les résultats ne sont que
     * des suggestions dans l'écran de choix : rien n'est téléchargé sans être coché.
     */
    private List<Candidate> pexelsSearch(String query, String group, int perPage) throws Exception {
        List<Candidate> out = new ArrayList<>();
        String url = "https://api.pexels.com/videos/search?orientation=landscape&size=" + (want4k() ? "large" : "medium")
                + "&per_page=" + perPage + "&query=" + enc(query);
        JSONObject r = Net.getJson(NetPolicy.https(url), prefs.pexelsKey());
        JSONArray vids = r.optJSONArray("videos");
        if (vids == null) return out;
        int targetH = want4k() ? 2160 : 1080;
        long cap = (want4k() ? 900L : 450L) << 20;
        for (int i = 0; i < vids.length(); i++) {
            JSONObject v = vids.getJSONObject(i);
            List<Pexels.File> files = new ArrayList<>();
            JSONArray vf = v.optJSONArray("video_files");
            if (vf != null) for (int k = 0; k < vf.length(); k++) {
                JSONObject f = vf.optJSONObject(k);
                if (f != null) files.add(new Pexels.File(f.optString("link"), f.optString("file_type"), f.optInt("width"), f.optInt("height")));
            }
            Pexels.File best = Pexels.choose(files, targetH, 720);
            if (best == null || v.optInt("width") < v.optInt("height") * 1.6f) continue;
            Pexels.File second = Pexels.choose(files, best.height - 1, 720);
            Candidate c = new Candidate();
            c.id = "px_" + v.optLong("id");
            c.page = "pexels:" + v.optLong("id");
            c.url = best.link;
            c.fallbackUrl = second == null ? null : second.link;
            c.maxBytes = cap;
            c.height = best.height;
            c.duration = v.optDouble("duration", 0);
            c.title = clean(Pexels.titleFromUrl(v.optString("url"), query));
            JSONObject user = v.optJSONObject("user");
            c.credit = clean((user == null ? "" : user.optString("name") + " · ") + "Pexels");
            String img = v.optString("image");
            c.thumb = img.isEmpty() || img.contains("?") ? img : img + "?auto=compress&cs=tinysrgb&w=480";
            c.ext = ".mp4";
            c.group = group;
            c.pexels = true;
            out.add(c);
        }
        return out;
    }

    private static byte[] readAll(File f) throws java.io.IOException {
        if (f.length() > (8 << 20)) throw new java.io.IOException("trop gros");
        byte[] b = new byte[(int) f.length()];
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            int off = 0, n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
        }
        return b;
    }

    private static String value(JSONObject meta, String key) {
        JSONObject o = meta.optJSONObject(key);
        return o == null ? "" : o.optString("value");
    }

    // ------------------------------------------------------------------ réseau (via Net) et contrôle des fichiers

    private static JSONObject getJson(String url) throws Exception {
        return Net.getJson(NetPolicy.https(url));
    }

    /**
     * Télécharge puis fait vérifier le fichier par MediaGuard (type réel, taille, ré-encodage
     * des images). Renvoie le nom du fichier final gardé, ou null si refusé.
     */
    private String fetchMedia(final Candidate c, String url, final String theme, final String prefix) {
        if (url == null) return null;
        File raw = new File(dir(theme), safe(c.id) + ".raw");
        if (dir(theme).getUsableSpace() < RESERVE + Math.max(c.maxBytes, 50L << 20)) {
            lastError = "Plus assez d'espace sur la TV";
            return null;
        }
        try {
            Net.download(NetPolicy.https(url), raw, c.maxBytes, new Net.Progress() {
                @Override public void onProgress(long done, long total) throws java.io.IOException {
                    if (!active) throw new java.io.IOException("En pause");
                    setStatus(theme, total > 0 ? prefix + " · " + (done * 100 / total) + " %" : prefix + " · " + (done >> 20) + " Mo");
                }
            });
        } catch (Exception e) {
            lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            raw.delete();
            return null;
        }
        File ok = MediaGuard.accept(raw, dir(theme), safe(c.id), true, false);
        if (ok == null) { lastError = "Fichier refusé (type non conforme)"; return null; }
        return ok.getName();
    }

    private static String enc(String s) throws Exception { return URLEncoder.encode(s, "UTF-8"); }
    private static String safe(String s) { return s.replaceAll("[^A-Za-z0-9_-]", "_"); }

    @SuppressWarnings("deprecation")
    static String clean(String s) {
        if (s == null) return "";
        String t = Html.fromHtml(s).toString().replaceAll("\\s+", " ").trim();
        return t.length() > 90 ? t.substring(0, 88) + "…" : t;
    }
}
