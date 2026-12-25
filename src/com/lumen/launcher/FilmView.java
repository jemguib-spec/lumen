// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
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
import android.view.Display;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.Calendar;

/**
 * Le vol à l'écran : le monde Lumen (World) dessiné trente fois par seconde, sur son propre fil et sur son propre plan
 * d'affichage, à la vraie définition de la dalle (4K), même quand Android dessine ses menus en 1080p. Elle mesure ce que
 * chaque image coûte à la TV et ajuste la finesse ; si même la plus légère est trop lourde, elle prévient
 * (Host.tooSlow) et Lumen revient à ses paysages peints. Le vol reprend toujours là où il s'était arrêté.
 */
final class FilmView extends FrameLayout implements SurfaceHolder.Callback {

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

    /**
     * Du plus fin au plus léger : finesse de l'image et de chaque passe, en part de la dalle (voir World.weave) ;
     * les dernières marches allègent aussi forêts et reflets. Sur une dalle 4K, l'image reste en 4K jusqu'à la quatrième.
     */
    private static final float[][] SHARP = {{1, .667f, 1}, {1, .5f, 1}, {1, .417f, 0}, {1, .333f, 0}, {.667f, .333f, 0}, {.5f, .333f, 0}, {.5f, .25f, 0}},
            PLAIN = {{1, 1, 1}, {1, .84f, 1}, {1, .70f, 1}, {1, .60f, 0}, {1, .50f, 0}};
    /** Temps visé pour une image, en ms : il en reste pour l'interface, dessinée par la même puce. Au-delà de SLOW, on renonce. */
    private static final float ROOM = 25, SLOW = 60;
    private static final long GLASS_MS = 20_000, KEEP_MS = 20_000;

    private static final String KEY_TAU = "endroit", KEY_LEVEL = "finesse", KEY_OFF = "refuse", KEY_TRY = "essais";
    /** Un échec dans cette séance : on n'insiste pas avant le prochain démarrage de Lumen. */
    private static boolean broken;

    private final Host host;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final boolean small;
    private final SurfaceView screen;
    /** Dernière image vue : elle cache le plan du vol pendant que le monde se charge, puis s'efface. */
    private final ImageView last;
    private Engine engine;
    private boolean wanted, shown, ready;
    /** Définition de la dalle. */
    private final int panelW, panelH;

    /** last : dernière image du vol (voir lastImage), ou null. */
    FilmView(Context c, Bitmap last, Host host) {
        super(c);
        this.host = host;
        small = small(c);
        this.last = new ImageView(c);
        this.last.setScaleType(ImageView.ScaleType.CENTER_CROP);
        this.last.setBackgroundColor(Color.rgb(8, 11, 18));
        if (last != null) this.last.setImageBitmap(last);
        int[] p = panel(c);
        panelW = p[0]; panelH = p[1];
        screen = new SurfaceView(c);
        screen.getHolder().setFixedSize(panelW, panelH);
        screen.getHolder().addCallback(this);
        addView(screen, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        addView(this.last, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)); // par-dessus : le plan du vol perce la fenêtre
    }

    /**
     * La définition de la dalle, 3840 x 2160 au plus. Beaucoup de TV 4K annoncent 1920 x 1080 aux applis, la taille de
     * leurs menus : la vraie est dans une propriété du système (la même que lit le lecteur vidéo d'Android).
     */
    @SuppressWarnings("deprecation")
    static int[] panel(Context c) {
        Display d = ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay();
        android.graphics.Point real = new android.graphics.Point();
        d.getRealSize(real);
        int w = real.x, h = real.y;
        if (android.os.Build.VERSION.SDK_INT >= 23) { Display.Mode m = d.getMode(); w = Math.max(w, m.getPhysicalWidth()); h = Math.max(h, m.getPhysicalHeight()); }
        for (String key : new String[]{"vendor.display-size", "sys.display-size"}) {
            try {
                String v = (String) Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, key);
                String[] q = v.trim().split("x");
                if (q.length == 2 && Integer.parseInt(q[0]) > w) { w = Integer.parseInt(q[0]); h = Integer.parseInt(q[1]); }
            } catch (Throwable ignored) { } // propriété absente ou illisible : on garde ce qu'Android annonce
        }
        if (c.getPackageManager().hasSystemFeature("com.sony.dtv.hardware.panel.qfhd")) { w = 3840; h = 2160; }
        if (small(c) && w > 1920) { h = h * 1920 / w; w = 1920; } // trop peu de mémoire pour des images 4K
        if (w > 3840) { h = h * 3840 / w; w = 3840; }
        return new int[]{w, h};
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
        if (!ready) return; // surfaceChanged nous rappellera
        engine = new Engine(screen.getHolder());
        engine.look(host.still(), host.mood());
        engine.begin();
    }

    private void end() {
        if (engine != null) engine.end();
        engine = null;
        cover();
    }

    /** Remet la dernière image devant le vol. */
    private void cover() {
        shown = false;
        last.animate().cancel();
        last.setAlpha(1f);
        last.setVisibility(VISIBLE);
    }

    /** Garde la dernière image, à l'écran et sur le disque, pour le prochain chargement. */
    private void remember() {
        if (!shown) return;
        engine.shot(960, 540, new Shot() {
            @Override public void taken(final Bitmap b) {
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
        });
    }

    /** Une petite copie de l'image, rendue sur le fil principal. */
    private interface Shot { void taken(Bitmap b); }

    /** Le verre de l'interface suit le paysage, de loin. */
    private final Runnable glass = new Runnable() {
        @Override public void run() {
            if (!wanted) return;
            if (shown && !LivingScene.paused) glassNow();
            ui.postDelayed(this, GLASS_MS);
        }
    };

    private void glassNow() {
        if (engine != null) engine.shot(320, 180, new Shot() { @Override public void taken(Bitmap b) { if (wanted) host.glass(b); } });
    }

    @Override public void surfaceCreated(SurfaceHolder s) { }

    @Override public void surfaceChanged(SurfaceHolder s, int format, int w, int h) {
        ready = true;
        if (engine != null) engine.surface(true); // retour à l'accueil : le monde est resté chargé
        else if (wanted) begin();
    }

    /** Le plan disparaît dès le retour de cette méthode : le fil de dessin doit l'avoir lâché avant. */
    @Override public void surfaceDestroyed(SurfaceHolder s) {
        ready = false;
        if (engine != null) engine.surface(false);
        cover();
    }

    /** Une première image est prête sur le plan du vol : la photo qui le cachait s'efface. */
    private void arrived(Engine e) {
        if (shown || engine != e || !wanted || !ready) return;
        shown = true;
        last.animate().alpha(0f).setDuration(1200).withEndAction(new Runnable() {
            @Override public void run() { if (shown) { last.setVisibility(INVISIBLE); if (wanted) glassNow(); } }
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
        private final SurfaceHolder holder;
        private final float[][] steps = panelH > 1200 ? SHARP : PLAIN;
        private final HandlerThread thread = new HandlerThread("lumen-vol", android.os.Process.THREAD_PRIORITY_DISPLAY);
        private Handler h;
        private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
        private EGLContext context = EGL14.EGL_NO_CONTEXT;
        /** Le plan du vol, ou rien ; idle garde le monde chargé quand il n'y a plus de plan. */
        private EGLSurface surface = EGL14.EGL_NO_SURFACE, idle = EGL14.EGL_NO_SURFACE;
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
        private int level, frame, since, slowRuns, fastRuns, drawn;
        private long before, second;
        private float cost, tau, speed = 1;
        private double t = 100;
        // ombres : calculées à part, posées ici
        private volatile byte[] shade;
        private float shadeAz = 99;
        private volatile boolean shading;

        Engine(SurfaceHolder h) { holder = h; }

        private int sharp() { return Math.round(panelH * steps[level][0] / 4) * 4; }
        private int pass() { return Math.round(panelH * steps[level][1] / 4) * 4; }
        private String finesse() { return panelW + "x" + panelH + ", image " + sharp() + ", passes " + pass(); }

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
                        level = Math.max(0, Math.min(steps.length - 1, p.getInt(KEY_LEVEL, small ? 3 : 1)));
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
                    Log.i("Lumen", "paysage: vol prêt en " + (SystemClock.uptimeMillis() - from) + " ms, " + finesse() + (small ? ", petite TV" : "")); // lu par tools/smoke.sh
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

        /** Le plan d'affichage est là, ou s'en va : au retour, plus rien n'est dessiné dessus. */
        void surface(final boolean there) {
            final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            if (!h.post(new Runnable() {
                @Override public void run() {
                    try {
                        if (display == EGL14.EGL_NO_DISPLAY) return;
                        closeSurface();
                        if (there) { openSurface(); since = 0; before = 0; tick(); }
                    } catch (Throwable e) { ended = true; close(); failed(Engine.this, "plan refusé : " + e.getMessage(), true); }
                    finally { done.countDown(); }
                }
            })) return;
            if (!there) try { done.await(2, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        }

        void shot(final int w, final int h, final Shot to) {
            this.h.post(new Runnable() {
                @Override public void run() {
                    try {
                        ByteBuffer px = world == null || EGL14.eglGetCurrentContext() == EGL14.EGL_NO_CONTEXT ? null : world.shot(w, h);
                        if (px == null) return;
                        int[] c = new int[w * h];
                        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { int i = ((h - 1 - y) * w + x) * 4; c[y * w + x] = 0xFF000000 | (px.get(i) & 255) << 16 | (px.get(i + 1) & 255) << 8 | px.get(i + 2) & 255; }
                        final Bitmap b = Bitmap.createBitmap(c, w, h, Bitmap.Config.ARGB_8888);
                        ui.post(new Runnable() { @Override public void run() { to.taken(b); } });
                    } catch (Throwable ignored) { } // mémoire : on garde la précédente
                }
            });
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
            v.frame(light, m, t, panelW, panelH, sharp(), pass(), steps[level][2] > 0);
            boolean measure = frame % (cost > ROOM * 2 ? 3 : 12) == 0;
            if (measure) GLES20.glFinish(); // attend la puce : c'est le vrai coût de l'image
            float ms = (System.nanoTime() - from) / 1e6f;
            if (!EGL14.eglSwapBuffers(display, surface)) throw new IllegalStateException("EGL " + EGL14.eglGetError());
            frame++;
            drawn++;
            if (++since == 3) ui.post(new Runnable() { @Override public void run() { arrived(Engine.this); } });
            if (measure && frame > 20) adapt(ms);
            if (frame == 60) memory(getContext()).edit().putInt(KEY_TRY, 0).apply();
            long now = SystemClock.uptimeMillis();
            if (now - second >= 1000) {
                if (second != 0) report = finesse() + ", " + Math.round(drawn * 1000f / (now - second)) + " i/s, " + Math.round(cost) + " ms";
                if (frame > 300 && !told) { told = true; Log.i("Lumen", "vol: " + report); }
                second = now;
                drawn = 0;
            }
        }

        /** Moins fin si la puce peine, plus fin si elle a de la marge ; renonce si le plus léger reste trop lent. */
        private void adapt(float ms) {
            cost = cost == 0 ? ms : cost * .6f + ms * .4f;
            if (cost > ROOM) { slowRuns++; fastRuns = 0; }
            else { slowRuns = 0; fastRuns = level > 0 && cost * weight(level - 1) / weight(level) < ROOM * .72f ? fastRuns + 1 : 0; }
            if (slowRuns >= 4) {
                slowRuns = 0;
                if (level < steps.length - 1) { level = cost > ROOM * 3 ? steps.length - 1 : level + 1; resized(); }
                else if (cost > SLOW) { ended = true; close(); memory(getContext()).edit().putInt(KEY_OFF, version(getContext())).putInt(KEY_TRY, 0).apply(); failed(this, "trop lent, " + Math.round(cost) + " ms par image", false); }
            } else if (fastRuns >= 40) { // une bonne quinzaine de secondes de marge : on ne change pas d'avis sans cesse
                fastRuns = 0;
                level--;
                resized();
            }
        }

        /** Ce que pèse une marche : tous les points des passes, et un peu ceux de l'image finie. */
        private float weight(int i) { return steps[i][1] * steps[i][1] + .22f * steps[i][0] * steps[i][0]; }

        private void resized() {
            cost = 0;
            Log.i("Lumen", "vol: finesse " + finesse());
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
            for (int gl = 3; gl >= 2 && context == EGL14.EGL_NO_CONTEXT; gl--) { // la version 3 sait tisser les passes ; la 2 dessine d'un trait
                config = config(gl, small ? 0 : 4);
                if (config == null) config = config(gl, 0);
                if (config == null) continue;
                context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, gl, EGL14.EGL_NONE}, 0);
                if (context == null) context = EGL14.EGL_NO_CONTEXT;
            }
            if (context == EGL14.EGL_NO_CONTEXT) throw new IllegalStateException("OpenGL ES refusé");
            idle = EGL14.eglCreatePbufferSurface(display, config, new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
            openSurface();
            int[] range = new int[2], bits = new int[1];
            GLES20.glGetShaderPrecisionFormat(GLES20.GL_FRAGMENT_SHADER, GLES20.GL_HIGH_FLOAT, range, 0, bits, 0);
            if (bits[0] < 16) throw new IllegalStateException("calculs trop peu précis"); // vieilles puces : tout tremblerait
        }

        private EGLConfig config(int gl, int samples) {
            int[] want = {EGL14.EGL_RENDERABLE_TYPE, gl == 3 ? 0x40 : EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT | EGL14.EGL_PBUFFER_BIT, EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_SAMPLE_BUFFERS, samples > 0 ? 1 : 0, EGL14.EGL_SAMPLES, samples, EGL14.EGL_NONE};
            EGLConfig[] c = new EGLConfig[1];
            int[] n = new int[1];
            return EGL14.eglChooseConfig(display, want, 0, c, 0, 1, n, 0) && n[0] > 0 ? c[0] : null;
        }

        private void openSurface() {
            surface = EGL14.eglCreateWindowSurface(display, config, holder.getSurface(), new int[]{EGL14.EGL_NONE}, 0);
            if (surface == null || surface == EGL14.EGL_NO_SURFACE) throw new IllegalStateException("surface refusée");
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) throw new IllegalStateException("EGL " + EGL14.eglGetError());
            EGL14.eglSwapInterval(display, 0); // si l'écran ne prend pas l'image, on passe à la suivante sans attendre
        }

        private void closeSurface() {
            if (idle == null || idle == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(display, idle, idle, context)) EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
            surface = EGL14.EGL_NO_SURFACE;
        }

        /** Détruire le contexte rend d'un coup textures, tampons et shaders. */
        private void close() {
            world = null;
            if (display == EGL14.EGL_NO_DISPLAY) return;
            closeSurface();
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (idle != null && idle != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, idle);
            idle = EGL14.EGL_NO_SURFACE;
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
            context = EGL14.EGL_NO_CONTEXT;
            display = EGL14.EGL_NO_DISPLAY; // l'affichage EGL est partagé avec le reste de l'appli : on n'y touche pas
        }
    }
}
