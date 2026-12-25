// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import android.view.TextureView;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Calendar;

/**
 * Le vol à l'écran : une vue OpenGL qui dessine le monde Lumen (World) trente fois par seconde, sur son propre fil.
 * Elle mesure ce que chaque image coûte à la TV et ajuste la finesse ; si même la plus légère est trop lourde,
 * elle prévient (Host.tooSlow) et Lumen revient à ses paysages peints. Le vol reprend toujours là où il s'était
 * arrêté.
 */
final class FilmView extends FrameLayout implements TextureView.SurfaceTextureListener {

    /** Tout est appelé sur le fil principal. */
    interface Host {
        /** L'heure du paysage : null pour la vraie, sinon un moment fixe. */
        Light still();
        Mood mood();
        /** Une petite image de ce qu'on voit, pour le verre de l'interface. */
        void glass(Bitmap b);
        /** Cette TV ne sait pas, ou pas assez vite. */
        void tooSlow();
    }

    /** Du plus fin au plus léger : part de la définition de l'écran ; les deux derniers allègent aussi forêts et reflets. */
    private static final float[] SCALE = {1, .84f, .70f, .60f, .50f};
    /** Temps visé pour une image, en ms : il en reste pour l'interface, dessinée par la même puce. Au-delà de SLOW, on renonce. */
    private static final float ROOM = 25, SLOW = 60;
    private static final long GLASS_MS = 20_000, KEEP_MS = 20_000;

    private static final String KEY_TAU = "endroit", KEY_LEVEL = "finesse", KEY_OFF = "refuse", KEY_TRY = "essais";
    /** Un échec dans cette séance : on n'insiste pas avant le prochain démarrage de Lumen. */
    private static boolean broken;

    private final Host host;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final boolean small;
    private final TextureView screen;
    /** Dernière image vue : elle attend à l'écran pendant que le monde se charge. */
    private final ImageView last;
    private Engine engine;
    /** Surface gardée quand l'accueil est caché : au retour, le vol reprend sans rien recharger. */
    private SurfaceTexture held;
    private boolean wanted, shown;

    /** last : dernière image du vol (voir lastImage), ou null. */
    FilmView(Context c, Bitmap last, Host host) {
        super(c);
        this.host = host;
        small = small(c);
        this.last = new ImageView(c);
        this.last.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (last != null) this.last.setImageBitmap(last);
        addView(this.last, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        screen = new TextureView(c);
        screen.setAlpha(0f);
        screen.setSurfaceTextureListener(this);
        addView(screen, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    private static SharedPreferences memory(Context c) { return c.getSharedPreferences("lumen_vol", Context.MODE_PRIVATE); }

    private static int version(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
    }

    /**
     * Cette TV peut-elle essayer ? Non si elle a déjà renoncé avec cette version de Lumen, ou si l'appli s'est
     * arrêtée net trois fois de suite pendant le chargement (pilote graphique défaillant).
     */
    static boolean possible(Context c) {
        if (broken) return false;
        SharedPreferences p = memory(c);
        android.content.pm.ConfigurationInfo i = ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getDeviceConfigurationInfo();
        return i != null && i.reqGlEsVersion >= 0x20000 && p.getInt(KEY_OFF, -1) != version(c) && p.getInt(KEY_TRY, 0) < 3;
    }

    /** Un nouvel essai est permis : « Paysages animés » vient d'être remis en route à la main. */
    static void retry(Context c) {
        broken = false;
        memory(c).edit().remove(KEY_OFF).remove(KEY_TRY).remove(KEY_LEVEL).apply();
    }

    private static boolean small(Context c) {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(m);
        return m.totalMem > 0 && m.totalMem < 1600L << 20;
    }

    private static File file(Context c) { return new File(c.getCacheDir(), "vol.jpg"); }

    /** L'image où le vol s'est arrêté la dernière fois, ou null (à lire hors du fil principal). */
    static Bitmap lastImage(Context c) { return BitmapFactory.decodeFile(file(c).getPath()); }

    // ------------------------------------------------------------------ vie de la vue (fil principal)

    /** Le vol avance ; sans effet s'il avance déjà. */
    void resume() {
        wanted = true;
        ui.removeCallbacks(letGo);
        if (engine == null) begin();
        else engine.pause(false);
        ui.removeCallbacks(glass);
        ui.postDelayed(glass, GLASS_MS);
    }

    /** Le vol s'arrête sur sa dernière image ; un peu plus tard, la mémoire de la puce graphique est rendue. */
    void pause() {
        wanted = false;
        ui.removeCallbacks(glass);
        if (engine == null) return;
        engine.pause(true);
        remember();
        ui.removeCallbacks(letGo);
        ui.postDelayed(letGo, KEEP_MS);
    }

    private final Runnable letGo = new Runnable() {
        @Override public void run() {
            if (wanted) return;
            end();
            shown = false;
            screen.setAlpha(0f);
        }
    };

    /** Libère tout ; la vue ne sert plus. */
    void release() {
        wanted = false;
        ui.removeCallbacksAndMessages(null);
        end();
    }

    /** « Fond suivant » : la troupe file quelques secondes vers la suite du voyage. */
    void hurry() { if (engine != null) engine.rush = 12; }

    /** Finesse et vitesse mesurées, pour l'affichage des performances. */
    String report() { return engine == null ? "en pause" : engine.report; }

    /** Un réglage, la météo ou la date ont changé : le ciel suit, sans rien recharger. */
    void refresh() { if (engine != null) engine.look(host.still(), host.mood()); }

    private void begin() {
        SurfaceTexture st = screen.getSurfaceTexture();
        if (st == null || screen.getWidth() == 0) return; // onSurfaceTextureAvailable nous rappellera
        engine = new Engine(st, screen.getWidth(), screen.getHeight());
        engine.look(host.still(), host.mood());
        engine.begin();
    }

    private void end() {
        if (engine != null) engine.end();
        engine = null;
        if (held != null) held.release();
        held = null;
    }

    /** Garde la dernière image, à l'écran et sur le disque, pour le prochain chargement. */
    private void remember() {
        if (!shown) return;
        final Bitmap b;
        try { b = screen.getBitmap(960, 540); } catch (Throwable e) { return; } // mémoire : on garde la précédente
        if (b == null) return;
        last.setImageBitmap(b);
        final File f = file(getContext());
        new Thread(new Runnable() {
            @Override public void run() {
                File part = new File(f.getPath() + ".tmp");
                try {
                    FileOutputStream o = new FileOutputStream(part);
                    try { b.compress(Bitmap.CompressFormat.JPEG, 88, o); } finally { o.close(); }
                    if (!part.renameTo(f)) part.delete();
                } catch (Exception e) { part.delete(); }
            }
        }, "lumen-vol-image").start();
    }

    /** Le verre de l'interface suit le paysage, de loin. */
    private final Runnable glass = new Runnable() {
        @Override public void run() {
            if (!wanted) return;
            if (shown && !LivingScene.paused) glassNow();
            ui.postDelayed(this, GLASS_MS);
        }
    };

    private void glassNow() {
        try {
            Bitmap b = screen.getBitmap(320, 180);
            if (b != null) host.glass(b);
        } catch (Throwable ignored) { } // mémoire : le verre garde ses couleurs
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
        if (held != null && engine != null) { // retour à l'accueil : on rend sa surface à la vue
            screen.setSurfaceTexture(held);
            held = null;
        } else if (wanted && engine == null) begin();
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
        if (engine == null || w == engine.viewW && h == engine.viewH) return;
        end();
        if (wanted) begin();
    }

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        if (engine == null) return true;
        held = st;
        return false;
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {
        if (shown || engine == null || !wanted) return;
        shown = true;
        screen.animate().alpha(1f).setDuration(1200).withEndAction(new Runnable() {
            @Override public void run() { if (shown && wanted) glassNow(); }
        }).start();
    }

    private long rescued = -600_000;

    /** L'image n'est pas sortie : la puce a pu être coupée par la mise en veille. On recommence une fois, puis on renonce. */
    private void failed(final Engine e, final String why, final boolean again) {
        Log.w("Lumen", (again ? "vol: interrompu, " : "vol: abandon, ") + why);
        ui.post(new Runnable() {
            @Override public void run() {
                if (engine != e) return;
                end();
                if (again && SystemClock.uptimeMillis() - rescued > 600_000) {
                    rescued = SystemClock.uptimeMillis();
                    if (wanted) begin();
                    return;
                }
                broken = true;
                host.tooSlow();
            }
        });
    }

    // ------------------------------------------------------------------ le fil de dessin

    private final class Engine implements Choreographer.FrameCallback {
        private final SurfaceTexture texture;
        final int viewW, viewH;
        private final int fullW, fullH;
        private final HandlerThread thread = new HandlerThread("lumen-vol", android.os.Process.THREAD_PRIORITY_DISPLAY);
        private Handler h;
        private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
        private EGLContext context = EGL14.EGL_NO_CONTEXT;
        private EGLSurface surface = EGL14.EGL_NO_SURFACE;
        private EGLConfig config;
        private World world;
        private final FilmLight light = new FilmLight();
        private volatile Light still;
        private volatile Mood mood;
        private volatile boolean paused, ended;
        volatile float rush;
        volatile String report = "chargement";
        private Choreographer clock;
        private boolean ticking, told;
        private int w, h2, level, frame, slowRuns, fastRuns, drawn;
        private long before, second;
        private float cost, tau, speed = 1;
        private double t = 100;
        // ombres : calculées à part, posées ici
        private volatile byte[] shade;
        private float shadeAz = 99;
        private volatile boolean shading;

        Engine(SurfaceTexture st, int w, int h) { texture = st; viewW = w; viewH = h; fullW = Math.min(1920, w); fullH = Math.round(h * (fullW / (float) w)); }

        void look(Light still, Mood mood) { this.still = still; this.mood = mood; }

        void begin() {
            thread.start();
            h = new Handler(thread.getLooper());
            h.post(new Runnable() {
                @Override public void run() {
                    long from = SystemClock.uptimeMillis();
                    try {
                        SharedPreferences p = memory(getContext());
                        p.edit().putInt(KEY_TRY, p.getInt(KEY_TRY, 0) + 1).commit(); // effacé dès que le vol tourne
                        tau = p.getFloat(KEY_TAU, 20);
                        level = Math.max(0, Math.min(SCALE.length - 1, p.getInt(KEY_LEVEL, small ? 3 : 0)));
                        open();
                        world = new World(getContext(), small);
                        if (tau < 0 || tau >= world.flight.lap) tau = 20;
                        light.now(Calendar.getInstance(), still, mood);
                        shadeAz = light.shadowAz;
                        world.shade(world.horizon(shadeAz), world.shadeSize());
                    } catch (Throwable e) { // puce trop ancienne, mémoire, fichier : les paysages peints prennent le relais
                        close();
                        failed(Engine.this, String.valueOf(e.getMessage() == null ? e : e.getMessage()), false);
                        return;
                    }
                    Log.i("Lumen", "paysage: vol prêt en " + (SystemClock.uptimeMillis() - from) + " ms, " + w + "x" + h2 + (small ? ", petite TV" : "")); // lu par tools/smoke.sh
                    clock = Choreographer.getInstance();
                    before = 0;
                    tick();
                }
            });
        }

        void pause(final boolean on) {
            paused = on;
            h.post(new Runnable() { @Override public void run() { if (on) save(); else if (!ticking) { before = 0; tick(); } } });
        }

        void end() {
            ended = true;
            h.post(new Runnable() {
                @Override public void run() {
                    save();
                    close();
                    thread.quit();
                }
            });
            try { thread.join(300); } catch (InterruptedException ignored) { } // une surface ne se dessine qu'à un seul
        }

        private void save() { if (world != null) memory(getContext()).edit().putFloat(KEY_TAU, tau).putInt(KEY_LEVEL, level).putInt(KEY_TRY, 0).apply(); }

        private void tick() {
            if (ticking || paused || ended || clock == null || LivingScene.paused) return;
            ticking = true;
            clock.postFrameCallback(this);
        }

        /** Une image sur deux rafraîchissements de l'écran : trente par seconde, sans à-coups. */
        @Override public void doFrame(long nanos) {
            ticking = false;
            if (paused || ended || surface == EGL14.EGL_NO_SURFACE) return;
            long gap = nanos - before;
            if (before == 0 || gap > 27_000_000L) {
                float dt = before == 0 ? .033f : Math.min(.1f, gap / 1e9f);
                before = nanos;
                try { draw(dt); }
                catch (Throwable e) { ended = true; close(); failed(this, "image impossible : " + e.getMessage(), true); return; }
            }
            tick();
        }

        private void draw(float dt) {
            World v = world;
            t += dt;
            // « Fond suivant » : une accélération souple, jamais pendant que la mouette se pose ou repart
            boolean free = tau > Flight.LAND + Flight.PAUSE + 24 || tau < Flight.LAND - 14;
            rush = Math.max(0, rush - dt);
            speed += ((rush > 0 && free ? 6 : 1) - speed) * Math.min(1, dt * .9f);
            tau += dt * speed;
            if (tau >= v.flight.lap) tau -= v.flight.lap;
            Mood m = mood;
            light.now(Calendar.getInstance(), still, m, dt);
            shadows();
            v.flight.bats = m.event == Mood.HALLOWEEN;
            v.flight.at(tau, t);
            long from = System.nanoTime();
            v.frame(light, m, t, w, h2, level < 3);
            boolean measure = frame % (cost > ROOM * 2 ? 3 : 12) == 0;
            if (measure) GLES20.glFinish(); // attend la puce : c'est le vrai coût de l'image
            float ms = (System.nanoTime() - from) / 1e6f;
            if (!EGL14.eglSwapBuffers(display, surface)) throw new IllegalStateException("EGL " + EGL14.eglGetError());
            frame++;
            drawn++;
            if (measure && frame > 20) adapt(ms);
            if (frame == 60) memory(getContext()).edit().putInt(KEY_TRY, 0).apply();
            long now = SystemClock.uptimeMillis();
            if (now - second >= 1000) {
                if (second != 0) report = w + "x" + h2 + ", " + Math.round(drawn * 1000f / (now - second)) + " i/s, " + Math.round(cost) + " ms";
                if (frame > 300 && !told) { told = true; Log.i("Lumen", "vol: " + report); }
                second = now;
                drawn = 0;
            }
        }

        /** Moins fin si la puce peine, plus fin si elle a de la marge ; renonce si le plus léger reste trop lent. */
        private void adapt(float ms) {
            cost = cost == 0 ? ms : cost * .6f + ms * .4f;
            if (cost > ROOM) { slowRuns++; fastRuns = 0; }
            else { slowRuns = 0; fastRuns = level > 0 && cost * SCALE[level - 1] * SCALE[level - 1] / (SCALE[level] * SCALE[level]) < ROOM * .62f ? fastRuns + 1 : 0; }
            if (slowRuns >= 4) {
                slowRuns = 0;
                if (level < SCALE.length - 1) { level = cost > ROOM * 3 ? SCALE.length - 1 : level + 1; resize(); }
                else if (cost > SLOW) { ended = true; close(); memory(getContext()).edit().putInt(KEY_OFF, version(getContext())).putInt(KEY_TRY, 0).apply(); failed(this, "trop lent, " + Math.round(cost) + " ms par image", false); }
            } else if (fastRuns >= 40) { // une bonne quinzaine de secondes de marge : on ne change pas d'avis sans cesse
                fastRuns = 0;
                level--;
                resize();
            }
        }

        private void resize() {
            cost = 0;
            closeSurface();
            openSurface();
            Log.i("Lumen", "vol: finesse " + w + "x" + h2);
        }

        /** L'ombre des montagnes suit le soleil : une nouvelle carte tous les deux degrés, calculée sans gêner le dessin. */
        private void shadows() {
            byte[] s = shade;
            if (s != null) { shade = null; world.shade(s, world.shadeSize()); shading = false; }
            final float az = light.shadowAz;
            if (shading || Math.abs(az - shadeAz) < .035f) return;
            shading = true;
            shadeAz = az;
            final World v = world;
            Thread q = new Thread(new Runnable() { @Override public void run() { try { shade = v.horizon(az); } catch (Throwable e) { shading = false; } } }, "lumen-ombres");
            q.setPriority(Thread.MIN_PRIORITY);
            q.start();
        }

        // -------------------------------------------------------------- EGL

        private void open() {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] v = new int[2];
            if (!EGL14.eglInitialize(display, v, 0, v, 1)) throw new IllegalStateException("EGL absent");
            config = config(small ? 2 : 4);
            if (config == null) config = config(0);
            if (config == null) throw new IllegalStateException("aucun format d'image");
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            if (context == null || context == EGL14.EGL_NO_CONTEXT) throw new IllegalStateException("OpenGL ES 2 refusé");
            openSurface();
            int[] range = new int[2], bits = new int[1];
            GLES20.glGetShaderPrecisionFormat(GLES20.GL_FRAGMENT_SHADER, GLES20.GL_HIGH_FLOAT, range, 0, bits, 0);
            if (bits[0] < 16) throw new IllegalStateException("calculs trop peu précis"); // vieilles puces : tout tremblerait
        }

        private EGLConfig config(int samples) {
            int[] want = {EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_DEPTH_SIZE, 24, EGL14.EGL_SAMPLE_BUFFERS, samples > 0 ? 1 : 0, EGL14.EGL_SAMPLES, samples, EGL14.EGL_NONE};
            EGLConfig[] c = new EGLConfig[1];
            int[] n = new int[1];
            return EGL14.eglChooseConfig(display, want, 0, c, 0, 1, n, 0) && n[0] > 0 ? c[0] : null;
        }

        private void openSurface() {
            w = Math.round(fullW * SCALE[level] / 8) * 8;
            h2 = Math.round(w * fullH / (float) fullW);
            texture.setDefaultBufferSize(w, h2);
            surface = EGL14.eglCreateWindowSurface(display, config, texture, new int[]{EGL14.EGL_NONE}, 0);
            if (surface == null || surface == EGL14.EGL_NO_SURFACE) throw new IllegalStateException("surface refusée");
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) throw new IllegalStateException("EGL " + EGL14.eglGetError());
            EGL14.eglSwapInterval(display, 0); // si l'écran ne prend pas l'image, on passe à la suivante sans attendre
        }

        private void closeSurface() {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
            surface = EGL14.EGL_NO_SURFACE;
        }

        /** Détruire le contexte rend d'un coup textures, tampons et shaders. */
        private void close() {
            world = null;
            if (display == EGL14.EGL_NO_DISPLAY) return;
            closeSurface();
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
            context = EGL14.EGL_NO_CONTEXT;
            display = EGL14.EGL_NO_DISPLAY; // l'affichage EGL est partagé avec le reste de l'appli : on n'y touche pas
        }
    }
}
