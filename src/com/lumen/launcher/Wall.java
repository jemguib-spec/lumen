// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * Moteur de fond d'écran : enchaîne images (avec lent zoom), scènes animées et vidéos,
 * en fondu. Prévient l'interface du fond affiché (légende + image floutée pour le verre).
 */
final class Wall {

    interface Listener {
        void onWallShown(WallItem item, Bitmap backdrop);
        /** Le même paysage, dans une lumière un peu plus avancée. */
        void onLight(Bitmap backdrop);
    }

    private static final long FADE_MS = 3200, VEILLE_FADE_MS = 4800;
    private long fade() { return veille ? VEILLE_FADE_MS : FADE_MS; }
    private final Context ctx;
    private final Prefs prefs;
    private final Online online;
    private final FrameLayout host;
    private final Handler h = new Handler(Looper.getMainLooper());
    private Listener listener;

    private List<WallItem> items = new ArrayList<>();
    private int index = -1;
    private WallItem current;
    private View currentView;
    private Bitmap currentBitmap;
    private LivingScene currentScene;
    /** Le vol, s'il est à l'écran. */
    private FilmView film;
    private MediaPlayer player;
    private boolean running;
    private int generation;
    private String lastPeriod = Library.period();
    private static final long TICK_MS = 10_000;
    private int ticks;
    /** Lumière des images affichées (Light.key), repeinte en cours, hauteur du soleil du verre de l'interface. */
    private String paintedKey = "";
    private boolean repainting;
    private float glassAlt;
    private boolean usingFallback;
    /** Fond du mode veille : images seulement, source réglée à part. */
    private boolean veille;
    private final Weather weather;
    /** Largeur des paysages chargés, par rapport à leurs 1920 pixels. */
    private final float sceneScale;

    Wall(Context ctx, Prefs prefs, Online online, FrameLayout host) {
        this.ctx = ctx;
        this.prefs = prefs;
        this.online = online;
        this.host = host;
        weather = new Weather(ctx);
        sceneScale = sceneScale(ctx);
    }

    void setListener(Listener l) { listener = l; }
    void setVeilleMode(boolean on) { veille = on; }
    private int source() { return veille ? Library.veilleSource(prefs) : prefs.source(); }
    WallItem current() { return current; }
    int position() { return index; }
    int count() { return items.size(); }
    boolean usingFallback() { return usingFallback; }

    // ------------------------------------------------------------------ cycle

    void start() {
        if (running) return;
        running = true;
        LivingScene.paused = false;
        if (items.isEmpty()) rebuild();
        if (current == null) next();
        else { resumeCurrent(); schedule(); moodChanged(); follow(); }
        ticks = 0;
        h.postDelayed(clock, TICK_MS);
    }

    void stop() {
        running = false;
        LivingScene.paused = true; // plus aucune image calculée quand le fond n'est pas visible
        generation++;
        repainting = false;
        h.removeCallbacksAndMessages(null);
        if (film != null) film.pause();
        if (player != null) try { player.pause(); } catch (Exception ignored) { }
    }

    /** Le vol est-il à l'écran ? */
    boolean flying() { return film != null; }
    /** Finesse et vitesse du vol, pour l'affichage des performances. */
    String filmReport() { return film == null ? "" : film.report(); }

    /** Relance l'animation du paysage Lumen affiché (après une pause). */
    void resumeLiving() { if (running) resumeScene(); }

    private void resumeScene() {
        if (film != null) film.resume();
        if (currentScene == null) return;
        currentScene.resume();
        FrameLayout f = (FrameLayout) currentView;
        for (int i = 0; i < f.getChildCount(); i++) if (f.getChildAt(i) instanceof WeatherFx) ((WeatherFx) f.getChildAt(i)).resume();
    }

    /** Ce que la météo et la date font au paysage en ce moment (voir Mood). */
    private Mood mood() {
        int code = prefs.weatherFx() ? weather.freshCode() : -1;
        return Mood.of(Calendar.getInstance(), code, weather.lastTemp(), weather.lastWind(), prefs.seasonal());
    }

    /** La météo, la date ou un réglage a changé : le même paysage revient en fondu avec sa nouvelle humeur. */
    void moodChanged() {
        if (film != null) film.refresh();
        if (!running || currentScene == null || current == null || items.isEmpty() || currentScene.travelling()) return;
        if (!mood().key().equals(currentScene.art().mood.key())) show(current);
    }

    /** Le temps a tourné tout seul : rien ne presse, le prochain paysage de la visite arrivera avec. */
    private void moodDrifted() { if (film != null || !prefs.livingScenes() || items.size() < 2) moodChanged(); }

    /** Une TV 720p ou peu dotée en mémoire charge des images plus petites : moins de pixels à garder et à dessiner. */
    private static float sceneScale(Context c) {
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        float k = Math.max(dm.widthPixels, dm.heightPixels) / SceneArt.W;
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(m);
        if (m.totalMem > 0 && m.totalMem < 1600L << 20) return Math.min(k, .667f);
        if (k < .9f) return Math.max(.5f, k);
        // un peu plus de pixels que l'écran, pour la caméra ; la puce graphique les garde seule depuis Android 8
        return android.os.Build.VERSION.SDK_INT >= 26 ? SceneArt.DETAIL : 1f;
    }

    /** Démarre sur une liste neuve, en commençant si possible par ce fond (mode veille : pas de saut d'image). */
    void startWith(WallItem first) {
        rebuild();
        if (first != null && first.kind != WallItem.VIDEO_FILE)
            for (int i = 0; i < items.size(); i++)
                if (items.get(i).id.equals(first.id)) { items.add(0, items.remove(i)); break; }
        current = null;
        start();
    }

    /** Arrête et libère tout ce qui est affiché (images, scène, vidéo), sans toucher aux autres fonds. */
    void release() {
        running = false;
        generation++;
        repainting = false;
        h.removeCallbacksAndMessages(null);
        host.removeAllViews();
        if (currentScene != null) currentScene.recycle();
        if (film != null) film.release();
        film = null;
        if (player != null) release(player);
        current = null;
        currentView = null;
        currentScene = null;
        currentBitmap = null;
        player = null;
    }

    private void resumeCurrent() {
        resumeScene();
        if (player != null) try { player.start(); } catch (Exception ignored) { }
    }

    /** Recharge la liste (changement de source, d'heure, de masquage) et affiche un nouveau fond. */
    void restart() {
        rebuild();
        if (film != null && isFilm(items.get(0))) { index = 0; current = items.get(0); film.refresh(); } // le vol continue, avec ses nouveaux réglages
        else if (running) next();
    }

    private static boolean isFilm(WallItem item) { return Library.FILM.equals(item.id); }

    /** Recharge la liste sans changer le fond affiché (ex. nouvelles photos téléchargées). */
    void refreshList() {
        boolean wasFallback = usingFallback;
        rebuild();
        if (wasFallback && !usingFallback && running) next();
    }

    private void rebuild() {
        items = veille ? Library.buildVeille(ctx, prefs, online) : Library.build(ctx, prefs, online);
        usingFallback = items.isEmpty();
        if (usingFallback) items = Library.fallback(ctx, prefs);
        index = -1;
    }

    private final Runnable clock = new Runnable() {
        @Override public void run() {
            follow();
            if (++ticks % 6 == 0) {
                String p = Library.period();
                if (!p.equals(lastPeriod)) { lastPeriod = p; periodChanged(); }
                else moodDrifted(); // une fête commence ou finit, la météo a tourné
            }
            if (running) h.postDelayed(this, TICK_MS);
        }
    };

    /** Le nom du moment change (« Lac · Soir ») : la liste suit, le paysage affiché reste, sa lumière glisse déjà. */
    private void periodChanged() {
        int src = source();
        if (!prefs.followTime() || src != Prefs.SRC_LUMEN && !usingFallback) return;
        if (film != null) { rebuild(); index = 0; current = items.get(0); film.refresh(); return; }
        String scene = currentScene == null || current == null ? "" : folder(current.path);
        rebuild();
        for (int i = 0; i < items.size(); i++) if (items.get(i).kind == WallItem.SCENE && folder(items.get(i).path).equals(scene)) {
            index = i;
            current = items.get(i);
            schedule();
            return;
        }
        next(); // ce paysage est masqué à ce moment de la journée
    }

    private static String folder(String path) { return path.substring(0, path.lastIndexOf('/')); }

    // ------------------------------------------------------------------ lumière du jour

    /** La lumière d'un paysage : celle du vrai soleil, ou celle de son nom si l'on ne suit pas l'heure. */
    private Light light(WallItem item) {
        return prefs.followTime() ? Light.at(Calendar.getInstance()) : Light.of(item.path.substring(item.path.lastIndexOf('/') + 1));
    }

    /**
     * Le soleil avance toutes les dix secondes. Les images, elles, ne sont repeintes que quand la différence
     * se verrait : toutes les trois à cinq minutes matin et soir, jamais en plein jour ni en pleine nuit.
     */
    private void follow() {
        if (!running || currentScene == null || current == null || !prefs.followTime() || currentScene.travelling()) return;
        final Light now = Light.at(Calendar.getInstance());
        final LivingScene scene = currentScene;
        scene.light(now);
        FrameLayout f = (FrameLayout) currentView;
        for (int i = 0; i < f.getChildCount(); i++) if (f.getChildAt(i) instanceof WeatherFx) ((WeatherFx) f.getChildAt(i)).light(now);
        if (repainting || now.key().equals(paintedKey)) return;
        repainting = true;
        paintedKey = now.key(); // même si la mémoire manque : on attend la lumière suivante, sans insister
        final WallItem item = current;
        final SceneArt like = scene.art();
        final int gen = generation;
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                final SceneArt next = scene(item, now, like);
                h.post(new Runnable() {
                    @Override public void run() {
                        repainting = false;
                        if (next == null) return;
                        if (gen != generation || !running || scene != currentScene) { next.recycle(); return; }
                        scene.glide(next);
                        if (Math.abs(now.alt - glassAlt) > 2.5f) { // le verre de l'interface suit de plus loin
                            glassAlt = now.alt;
                            currentBitmap = next.glass;
                            if (listener != null) listener.onLight(next.glass);
                        }
                    }
                });
            }
        }, "lumen-lumiere");
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** Le même paysage dans une autre lumière : même humeur, même taille, pour se fondre dans le précédent. */
    private SceneArt scene(WallItem item, Light light, SceneArt like) {
        SceneArt a = SceneArt.load(ctx, item.path, light, like.mood, like.k);
        if (a != null) a.toGpu();
        return a;
    }

    private void schedule() {
        h.removeCallbacks(nextRun);
        if (items.size() < 2 || current == null || film != null) return;
        // les paysages Lumen : une seule visite, sans fin ; le réglage ne concerne que les photos et vidéos
        long ms = current.kind == WallItem.SCENE ? LivingScene.STAY_MS : prefs.intervalSeconds() * 1000L;
        if (ms <= 0) return;
        if (current.kind == WallItem.VIDEO_FILE) return; // la vidéo passe à la suivante à la fin
        h.postDelayed(nextRun, ms);
    }

    private final Runnable nextRun = new Runnable() { @Override public void run() { next(); } };

    void next() {
        if (items.isEmpty()) return;
        if (film != null && isFilm(items.get(0))) { film.hurry(); return; }
        index = (index + 1) % items.size();
        for (int i = 0; i < items.size() && samePlace(items.get(index)); i++) index = (index + 1) % items.size(); // ailleurs, pas ici à une autre heure
        WallItem item = items.get(index);
        if (current != null && current != item && item.kind == WallItem.SCENE && currentScene != null && prefs.livingScenes()) travel(item);
        else show(item);
    }

    private boolean samePlace(WallItem item) {
        return current != null && current.kind == WallItem.SCENE && item.kind == WallItem.SCENE && folder(item.path).equals(folder(current.path));
    }

    /** Vers un autre paysage sans coupure : la caméra se lève, passe dans les nuages et redescend ailleurs. */
    private void travel(final WallItem item) {
        final LivingScene scene = currentScene;
        if (scene.travelling()) return; // déjà en route
        final int gen = ++generation;
        repainting = false;
        final Light light = light(item);
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                final SceneArt art = scene(item, light);
                h.post(new Runnable() {
                    @Override public void run() {
                        if (gen != generation || !running || scene != currentScene) { recycleLoaded(art); return; }
                        if (art == null) { items.remove(item); schedule(); return; }
                        scene.travel(art, new Runnable() {
                            @Override public void run() { if (scene == currentScene) arrived(item, art); }
                        });
                        h.removeCallbacks(nextRun);
                        h.postDelayed(nextRun, LivingScene.TRIP_MS + LivingScene.STAY_MS);
                    }
                });
            }
        }, "lumen-voyage");
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** Dans les nuages, le nouveau paysage a pris la place de l'ancien : le reste de Lumen suit. */
    private void arrived(WallItem item, SceneArt art) {
        boolean sameWeather = weatherKey.equals(art.mood.key());
        current = item;
        currentBitmap = art.glass;
        paintedKey = art.light.key();
        glassAlt = art.light.alt;
        if (!sameWeather) { // le temps a tourné pendant la visite
            FrameLayout f = (FrameLayout) currentView;
            for (int i = f.getChildCount() - 1; i >= 0; i--) if (f.getChildAt(i) instanceof WeatherFx) f.removeViewAt(i);
            weather(f, art);
        }
        if (listener != null) listener.onWallShown(item, art.glass);
    }

    private String weatherKey = "";

    /** La pluie, la neige : une vue posée devant le paysage. */
    private void weather(FrameLayout f, SceneArt art) {
        weatherKey = art.mood.key();
        if (!prefs.livingScenes() || art.mood.falling == Mood.DRY) return;
        f.addView(new WeatherFx(ctx, art.mood, art.light), new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private void show(final WallItem item) {
        final int gen = ++generation;
        if (item.kind == WallItem.VIDEO_FILE) { showVideo(item, gen); return; }
        if (isFilm(item)) { showFilm(item, gen); return; }
        final Light light = item.kind == WallItem.SCENE ? light(item) : null;
        new Thread(new Runnable() {
            @Override public void run() {
                final Object loaded = item.kind == WallItem.SCENE ? scene(item, light) : decode(item);
                h.post(new Runnable() {
                    @Override public void run() {
                        if (gen != generation || !running) { recycleLoaded(loaded); return; }
                        if (loaded == null) { items.remove(item); if (!items.isEmpty()) next(); return; }
                        if (loaded instanceof Bitmap) showImage(item, (Bitmap) loaded);
                        else showScene(item, (SceneArt) loaded);
                        schedule();
                    }
                });
            }
        }, "lumen-wall").start();
    }

    /** Masque le fond affiché et passe au suivant. */
    void hideCurrent() {
        if (current == null || film != null) return; // le vol est d'un seul tenant : rien à masquer
        prefs.hideWall(current.id); // le fichier est gardé : on peut le réafficher depuis la galerie
        items.remove(current);
        if (items.isEmpty()) rebuild();
        index = Math.max(-1, Math.min(index - 1, items.size() - 1));
        next();
    }

    private static void recycleLoaded(Object o) {
        if (o instanceof Bitmap) ((Bitmap) o).recycle();
        else if (o instanceof SceneArt) ((SceneArt) o).recycle();
    }

    // ------------------------------------------------------------------ images

    /** Un paysage à l'humeur du moment ; si la mémoire manque, le même en plus petit. */
    private SceneArt scene(WallItem item, Light light) {
        Mood m = mood();
        long from = android.os.SystemClock.uptimeMillis();
        SceneArt a = SceneArt.load(ctx, item.path, light, m, sceneScale);
        if (a == null) a = SceneArt.load(ctx, item.path, light, m, sceneScale / 2);
        if (a != null) a.toGpu();
        android.util.Log.i("Lumen", "paysage: " + item.path + (a == null ? " illisible" : " prêt en " + (android.os.SystemClock.uptimeMillis() - from) + " ms, échelle " + a.k)); // lu par tools/smoke.sh
        return a;
    }

    private Bitmap decode(WallItem item) {
        try {
            DisplayMetrics dm = new DisplayMetrics();
            ((WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
            // taille de l'écran (1280 px sur une TV 720p) : au-delà, la TV la réduirait de toute façon à
            // l'affichage ; une image plus grande ne fait que coûter de la mémoire (16 Mo pour 2688 px)
            int target = Math.max(1280, Math.max(dm.widthPixels, dm.heightPixels));
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(item.path, o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= target) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap b = BitmapFactory.decodeFile(item.path, o);
            b = trimBorders(b);
            if (b != null && b.getWidth() > target * 1.15f) { // marge : le lent zoom grossit l'image de 7 %
                Bitmap s = Bitmap.createScaledBitmap(b, target, (int) (b.getHeight() * (target / (float) b.getWidth())), true);
                if (s != b) b.recycle();
                b = s;
            }
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Rogne les marges unies (blanches, noires…) que contiennent certaines photos,
     * pour que l'image remplisse vraiment l'écran.
     */
    static Bitmap trimBorders(Bitmap b) {
        if (b == null) return null;
        try {
            int w = b.getWidth(), h = b.getHeight();
            int left = 0, right = w - 1, top = 0, bottom = h - 1;
            int maxX = (int) (w * 0.4f), maxY = (int) (h * 0.4f);
            int ref = b.getPixel(0, 0);
            while (left < maxX && uniformCol(b, left, ref)) left++;
            ref = b.getPixel(w - 1, 0);
            while (w - 1 - right < maxX && uniformCol(b, right, ref)) right--;
            ref = b.getPixel(0, 0);
            while (top < maxY && uniformRow(b, top, ref)) top++;
            ref = b.getPixel(0, h - 1);
            while (h - 1 - bottom < maxY && uniformRow(b, bottom, ref)) bottom--;
            // marge de sécurité de 2 px pour ne pas garder un liseré
            if (left > 0) left += 2;
            if (top > 0) top += 2;
            if (right < w - 1) right -= 2;
            if (bottom < h - 1) bottom -= 2;
            int nw = right - left + 1, nh = bottom - top + 1;
            if (nw >= w - 4 && nh >= h - 4) return b;
            if (nw < w * 0.3f || nh < h * 0.3f) return b;
            Bitmap out = Bitmap.createBitmap(b, left, top, nw, nh);
            if (out != b) b.recycle();
            return out;
        } catch (Throwable t) {
            return b;
        }
    }

    private static boolean close(int a, int c) {
        return Math.abs(((a >> 16) & 255) - ((c >> 16) & 255)) < 22
                && Math.abs(((a >> 8) & 255) - ((c >> 8) & 255)) < 22
                && Math.abs((a & 255) - (c & 255)) < 22;
    }

    private static boolean uniformCol(Bitmap b, int x, int ref) {
        int h = b.getHeight(), step = Math.max(1, h / 120);
        for (int y = 0; y < h; y += step) if (!close(b.getPixel(x, y), ref)) return false;
        return true;
    }

    private static boolean uniformRow(Bitmap b, int y, int ref) {
        int w = b.getWidth(), step = Math.max(1, w / 160);
        for (int x = 0; x < w; x += step) if (!close(b.getPixel(x, y), ref)) return false;
        return true;
    }

    private void showImage(WallItem item, Bitmap bmp) {
        ImageView iv = new ImageView(ctx);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setImageBitmap(bmp);
        boolean still = prefs.intervalSeconds() <= 0;
        long dur = (still ? 60 : prefs.intervalSeconds()) * 1000L + fade() * 2;
        float drift = still ? 0 : (Math.random() < 0.5 ? 1 : -1) * Tile.dp(ctx, 14);
        AnimatorSet kb = new AnimatorSet();
        kb.playTogether(
                ObjectAnimator.ofFloat(iv, "scaleX", 1f, still ? 1f : 1.07f),
                ObjectAnimator.ofFloat(iv, "scaleY", 1f, still ? 1f : 1.07f),
                ObjectAnimator.ofFloat(iv, "translationX", -drift / 2, drift / 2));
        kb.setDuration(dur);
        kb.setInterpolator(new LinearInterpolator());
        iv.setTag(kb);
        kb.start();
        swapIn(item, iv, bmp, null, null);
    }

    // ------------------------------------------------------------------ paysages Lumen

    private void showScene(WallItem item, SceneArt art) {
        FrameLayout f = new FrameLayout(ctx);
        boolean living = prefs.livingScenes();
        LivingScene s = new LivingScene(ctx, art, living);
        f.addView(s, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        weather(f, art);
        swapIn(item, f, art.glass, s, null);
        paintedKey = art.light.key();
        glassAlt = art.light.alt;
    }

    /** Le vol. Au démarrage, l'image où il s'était arrêté attend à l'écran pendant que le monde se charge. */
    private void showFilm(final WallItem item, final int gen) {
        new Thread(new Runnable() {
            @Override public void run() {
                final Bitmap last = FilmView.lastImage(ctx);
                final Bitmap glass = last == null ? null : Bitmap.createScaledBitmap(last, 320, 180, true);
                h.post(new Runnable() {
                    @Override public void run() {
                        if (gen != generation || !running) return;
                        FilmView f = new FilmView(ctx, last, filmHost);
                        swapIn(item, f, glass, null, null);
                        film = f;
                        f.resume();
                    }
                });
            }
        }, "lumen-wall").start();
    }

    private final FilmView.Host filmHost = new FilmView.Host() {
        @Override public Light still() { return prefs.followTime() ? null : Light.of("jour"); }
        @Override public Mood mood() { return Wall.this.mood(); }
        @Override public void glass(Bitmap b) {
            if (film == null) return;
            currentBitmap = b;
            if (listener != null) listener.onLight(b);
        }
        @Override public void tooSlow() { // cette TV garde les paysages peints
            rebuild();
            if (running) next();
        }
    };

    // ------------------------------------------------------------------ vidéo

    private void showVideo(final WallItem item, final int gen) {
        final TextureView tv = new TextureView(ctx);
        final MediaPlayer mp = new MediaPlayer();
        tv.setAlpha(0f);
        host.addView(tv, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int hh) {
                try {
                    mp.setSurface(new Surface(st));
                    mp.setDataSource(item.path);
                    mp.setVolume(0f, 0f);
                    mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                        @Override public void onPrepared(MediaPlayer p) {
                            if (gen != generation || !running) { release(mp); host.removeView(tv); return; }
                            cropVideo(tv, p.getVideoWidth(), p.getVideoHeight());
                            p.setLooping(items.size() < 2);
                            p.start();
                        }
                    });
                    mp.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                        @Override public boolean onInfo(MediaPlayer p, int what, int extra) {
                            if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && gen == generation) {
                                Bitmap snap = null;
                                try { snap = tv.getBitmap(320, 180); } catch (Exception ignored) { }
                                swapIn(item, tv, snap, null, mp);
                            }
                            return false;
                        }
                    });
                    mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                        @Override public void onCompletion(MediaPlayer p) { if (gen == generation) next(); }
                    });
                    mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                        @Override public boolean onError(MediaPlayer p, int a, int b) {
                            release(mp);
                            host.removeView(tv);
                            if (gen == generation) { items.remove(item); if (!items.isEmpty()) next(); }
                            return true;
                        }
                    });
                    mp.prepareAsync();
                } catch (Exception e) {
                    release(mp);
                    host.removeView(tv);
                    if (gen == generation) { items.remove(item); if (!items.isEmpty()) next(); }
                }
            }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int hh) { }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture st) { }
        });
    }

    private static void cropVideo(TextureView tv, int vw, int vh) {
        int w = tv.getWidth(), hh = tv.getHeight();
        if (vw <= 0 || vh <= 0 || w == 0 || hh == 0) return;
        float s = Math.max(w / (float) vw, hh / (float) vh);
        Matrix m = new Matrix();
        m.setScale(vw * s / w, vh * s / hh, w / 2f, hh / 2f);
        tv.setTransform(m);
    }

    private static void release(MediaPlayer mp) {
        try { mp.stop(); } catch (Exception ignored) { }
        try { mp.release(); } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ fondu enchaîné

    /** Couche floue de la nouvelle image, posée juste sous elle pendant la transition. */
    private ImageView softLayer(Bitmap sharp, View incoming) {
        Bitmap b = Glass.soft(sharp);
        if (b == null) return null;
        ImageView v = new ImageView(ctx);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setImageBitmap(b);
        v.setAlpha(0f);
        v.setScaleX(1.04f);
        v.setScaleY(1.04f);
        host.addView(v, host.indexOfChild(incoming), new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        return v;
    }

    private void swapIn(WallItem item, final View incoming, Bitmap backdrop, LivingScene scene, MediaPlayer mp) {
        final View outgoing = currentView;
        final Bitmap oldBitmap = currentBitmap;
        final LivingScene oldScene = currentScene;
        final MediaPlayer oldPlayer = player;
        final FilmView oldFilm = film;
        if (oldFilm != null) oldFilm.pause();
        film = null;

        if (incoming.getParent() == null) {
            host.addView(incoming, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        } else {
            incoming.bringToFront();
        }
        incoming.setAlpha(0f);
        // entre deux images : la nouvelle arrive d'abord floue, puis devient nette (mise au point)
        final long fd = outgoing == null ? 900 : fade();
        final ImageView softView = outgoing != null && mp == null && scene == null ? softLayer(backdrop, incoming) : null;
        if (softView != null) {
            softView.animate().alpha(1f).setStartDelay(0).setDuration(fd * 45 / 100)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.4f)).start();
        }
        incoming.animate().alpha(1f).setStartDelay(softView != null ? fd * 30 / 100 : 0)
                .setDuration(softView != null ? fd * 70 / 100 : fd).withEndAction(new Runnable() {
            @Override public void run() {
                if (softView != null) host.removeView(softView);
                if (outgoing != null) {
                    Object a = outgoing.getTag();
                    if (a instanceof Animator) ((Animator) a).cancel();
                    host.removeView(outgoing);
                }
                if (oldScene != null) oldScene.recycle();
                if (oldFilm != null) oldFilm.release();
                if (oldBitmap != null && !oldBitmap.isRecycled() && oldPlayer == null) oldBitmap.recycle();
                if (oldPlayer != null) release(oldPlayer);
            }
        }).start();

        current = item;
        currentView = incoming;
        currentScene = scene;
        player = mp;
        currentBitmap = mp == null ? backdrop : null;
        if (listener != null) listener.onWallShown(item, backdrop);
    }
}
