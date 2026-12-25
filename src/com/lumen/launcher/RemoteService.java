// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.view.KeyEvent;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Télécommande du téléphone dans les autres applis (facultatif, à activer par l'utilisateur dans
 * Paramètres › Accessibilité). Il ne traite aucun événement et ne lit rien de lui-même :
 * il appuie sur Retour, Accueil, Veille et, à partir d'Android 13, sur les flèches et OK ; et quand le
 * téléphone envoie du texte, il cherche le champ de saisie de l'appli à l'écran pour y écrire.
 * Les touches viennent uniquement de la page du téléphone (session authentifiée, liste fermée).
 *
 * Boutons de la télécommande : sur Google TV, l'engrenage et les boutons Netflix, Prime Video,
 * YouTube… sont gérés par l'accueil Google. Quand il est désactivé pour laisser la place à Lumen,
 * ces boutons ne font plus rien et n'arrivent même pas jusqu'à l'accueil. Le service les voit passer
 * (onKeyEvent) : seules les touches que l'on peut relier (RemoteKeys.id) sont regardées, toutes les
 * autres (flèches, OK, Retour, volume, lecture, lettres) passent sans être lues. Une touche reliée
 * lance sa fonction, partout ; une touche non reliée continue vers la TV, et sur l'accueil Lumen
 * propose de la relier. Rien n'est enregistré ni envoyé.
 */
public class RemoteService extends AccessibilityService {
    // Actions globales d'Android (constantes absentes du SDK 23 utilisé pour compiler)
    static final int BACK = 1, HOME = 2, LOCK_SCREEN = 8, DPAD_UP = 16, DPAD_DOWN = 17, DPAD_LEFT = 18, DPAD_RIGHT = 19, DPAD_CENTER = 20;

    private static volatile RemoteService instance;

    static boolean connected() { return instance != null; }

    /** Flèches et OK dans les autres applis : Android 13 (API 33) et plus. */
    static boolean dpadSupported() { return Build.VERSION.SDK_INT >= 33; }

    /** Appuie sur une touche globale ; false si le service n'est pas actif ou si la TV ne le permet pas. */
    static boolean perform(int action) {
        RemoteService s = instance;
        if (s == null) return false;
        if (action >= DPAD_UP && !dpadSupported()) return false;
        if (action == LOCK_SCREEN && Build.VERSION.SDK_INT < 28) return false;
        try { return s.performGlobalAction(action); } catch (Exception e) { return false; }
    }

    /** Écrit dans le champ de saisie de l'appli à l'écran : 1 écrit, 0 aucun champ, -1 service inactif. */
    static int typeText(String text, boolean enter) {
        RemoteService s = instance;
        if (s == null) return -1;
        try {
            AccessibilityNodeInfo n = s.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (n == null || !n.isEditable()) n = firstEditable(s.getRootInActiveWindow());
            if (n == null) return 0;
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
            boolean ok = n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
            if (ok && enter && Build.VERSION.SDK_INT >= 30) n.performAction(IME_ENTER);
            return ok ? 1 : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Action « Entrée » du clavier (Android 11+), absente du SDK 23. */
    private static final int IME_ENTER = 0x01020036;

    /** Premier champ modifiable de la fenêtre (parcours borné). */
    private static AccessibilityNodeInfo firstEditable(AccessibilityNodeInfo root) {
        if (root == null) return null;
        java.util.ArrayDeque<AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
        q.add(root);
        int seen = 0;
        while (!q.isEmpty() && seen++ < 400) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null) continue;
            if (n.isEditable() && n.isVisibleToUser()) return n;
            for (int i = 0; i < n.getChildCount(); i++) q.add(n.getChild(i));
        }
        return null;
    }

    /**
     * Écran « lumen + nom de l'appli » posé AU-DESSUS de l'appli qui démarre (fenêtre réservée aux
     * services d'accessibilité) : l'appli se charge derrière, puis l'écran s'efface. Un seul
     * chargement visible au lieu de deux. Ne capte ni les touches ni rien de l'écran.
     */
    static boolean showSplash(String appName, final long holdMs) {
        final RemoteService s = instance;
        if (s == null) return false;
        try {
            final android.view.WindowManager wm = (android.view.WindowManager) s.getSystemService(WINDOW_SERVICE);
            android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(dm);
            float unit = Math.max(dm.widthPixels, dm.heightPixels) / 1920f;
            Fonts.init(s);
            final android.widget.FrameLayout z = new android.widget.FrameLayout(s);
            z.setBackgroundColor(0xFF000000);
            android.widget.LinearLayout col = new android.widget.LinearLayout(s);
            col.setOrientation(android.widget.LinearLayout.VERTICAL);
            col.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            android.widget.TextView word = new android.widget.TextView(s);
            word.setText("lumen");
            word.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 84 * unit);
            word.setTypeface(Fonts.get("sans-serif-thin", android.graphics.Typeface.NORMAL));
            word.setTextColor(0xFFFFFFFF);
            word.setLetterSpacing(0.35f);
            word.setIncludeFontPadding(false);
            word.setSingleLine(true);
            col.addView(word, new android.widget.LinearLayout.LayoutParams(-2, -2)); // largeur propre (sinon coupée à celle du nom)
            android.widget.TextView name = new android.widget.TextView(s);
            name.setText(appName == null ? "" : appName.toUpperCase(java.util.Locale.FRANCE));
            name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 24 * unit);
            name.setTypeface(Fonts.get("sans-serif-light", android.graphics.Typeface.NORMAL));
            name.setTextColor(0x99FFFFFF);
            name.setLetterSpacing(0.3f);
            name.setSingleLine(true);
            android.widget.LinearLayout.LayoutParams nl = new android.widget.LinearLayout.LayoutParams(-2, -2);
            nl.topMargin = Math.round(18 * unit);
            col.addView(name, nl);
            z.addView(col, new android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.CENTER));
            android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams(
                    android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.MATCH_PARENT,
                    2032 /* TYPE_ACCESSIBILITY_OVERLAY */,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN,
                    android.graphics.PixelFormat.TRANSLUCENT);
            wm.addView(z, lp);
            android.view.animation.DecelerateInterpolator di = new android.view.animation.DecelerateInterpolator(1.6f);
            word.setAlpha(0f); word.setScaleX(0.96f); word.setScaleY(0.96f);
            word.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(60).setDuration(600).setInterpolator(di).start();
            name.setAlpha(0f); name.setTranslationY(8 * unit);
            name.animate().alpha(1f).translationY(0).setStartDelay(260).setDuration(500).setInterpolator(di).start();
            z.setAlpha(0f);
            z.animate().alpha(1f).setDuration(220).withEndAction(new Runnable() {
                @Override public void run() {
                    z.animate().alpha(0f).setStartDelay(holdMs).setDuration(550).withEndAction(new Runnable() {
                        @Override public void run() { try { wm.removeView(z); } catch (Exception ignored) { } }
                    }).start();
                }
            }).start();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ boutons de la télécommande

    private static final String GOOGLE_HOME = "com.google.android.apps.tv.launcherx", ANDROID_TV_HOME = "com.google.android.tvlauncher";
    private static volatile long homeCheckedAt;
    private static volatile boolean googleHomeOff;

    /**
     * L'accueil Google (Google TV ou Android TV) est-il désactivé ou absent ? C'est lui qui gère
     * l'engrenage : sans lui, Lumen prend le relais. Relu au plus une fois par minute.
     */
    static boolean googleHomeOff(Context c) {
        long now = System.currentTimeMillis();
        if (now - homeCheckedAt < 60_000) return googleHomeOff;
        googleHomeOff = !enabled(c, GOOGLE_HOME) && !enabled(c, ANDROID_TV_HOME);
        homeCheckedAt = now;
        return googleHomeOff;
    }

    private static boolean enabled(Context c, String pkg) {
        try {
            int st = c.getPackageManager().getApplicationEnabledSetting(pkg);
            return st != PackageManager.COMPONENT_ENABLED_STATE_DISABLED && st != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                    && c.getPackageManager().getApplicationInfo(pkg, 0).enabled;
        } catch (Exception e) {
            return false; // pas installé
        }
    }

    /** Fonction d'une touche jamais reliée : l'engrenage ouvre les Paramètres de la TV quand l'accueil Google ne le fait plus. */
    static String defaultAction(Context c, String id) {
        boolean googleOff = googleHomeOff(c);
        // ⚙ : seulement sans l'accueil Google (sinon il ouvre son propre panneau)
        if (RemoteKeys.settingsKey(id)) return googleOff ? RemoteKeys.TV_SETTINGS : null;
        // bouton d'appli (Netflix, Prime Video, YouTube…) : dès que Lumen est l'accueil, quelle que soit la
        // marque (Philips, Sony, Hisense… ont aussi leur propre accueil) ; au pire l'appli s'ouvre deux fois
        if (!googleOff && !isLumenHome(c)) return null;
        String pkg = RemoteKeys.appButton(id, Build.MANUFACTURER);
        String key = pkg == null ? null : launchKey(c, pkg);
        return key == null ? null : RemoteKeys.APP_PREFIX + key;
    }

    private static volatile long homeAt;
    private static volatile boolean lumenHome;

    /** Lumen est-il l'écran d'accueil choisi ? (relu au plus une fois par minute) */
    static boolean isLumenHome(Context c) {
        long now = System.currentTimeMillis();
        if (now - homeAt > 60_000) { lumenHome = Install.isHome(c); homeAt = now; }
        return lumenHome;
    }

    /** « paquet/activité » de l'écran d'accueil TV d'une appli installée et activée, ou null. */
    static String launchKey(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) i = pm.getLaunchIntentForPackage(pkg);
            if (i == null || i.getComponent() == null) return null;
            return i.getComponent().flattenToShortString();
        } catch (Exception e) {
            return null;
        }
    }

    /** Idem, avec les rôles qui ne valent que sur l'accueil de Lumen (LIST, ⓘ, 📺). */
    static String defaultAction(Context c, String id, boolean onHome) {
        String d = defaultAction(c, id);
        return d != null || !onHome ? d : RemoteKeys.homeDefault(id);
    }

    /** Touche enfoncée que le service a gardée, en attente de son relâchement. */
    private String pendingKey;

    @Override protected boolean onKeyEvent(KeyEvent ev) {
        if (ev.getKeyCode() == KeyEvent.KEYCODE_BACK && DoorCamera.showing()) { // Retour ferme d'abord la caméra de la porte
            if (ev.getAction() == KeyEvent.ACTION_UP) DoorCamera.close();
            return true;
        }
        if (TvKeys.echo(ev.getKeyCode())) return false; // touche que Lumen vient d'envoyer : elle va à l'appli
        if (TvPad.key(ev)) return true;
        try { return onRemoteButton(ev); } catch (Throwable t) { return false; }
    }

    private boolean onRemoteButton(KeyEvent ev) {
        String id = RemoteKeys.id(ev.getKeyCode(), ev.getScanCode());
        if (id == null) return false; // navigation, volume, lecture, lettres… : jamais regardées
        boolean up = ev.getAction() == KeyEvent.ACTION_UP;
        MainActivity m = MainActivity.live;
        boolean home = m != null && m.resumedNow;
        // « Configurer mes boutons » ou « Relier un bouton… » attend une touche : elle lui revient
        if (home && m.keyCapture != null) {
            if (up) { final MainActivity mm = m; final String cid = id; m.h.post(new Runnable() { @Override public void run() { if (mm.keyCapture != null) mm.keyCapture.onKey(cid); } }); }
            return true;
        }
        Prefs p = new Prefs(this);
        String action = RemoteKeys.find(p.remoteKeys(), id);
        // jamais reliée : rôle par défaut ; « laissée à la TV » : seul l'engrenage est repris (la TV n'en fait plus rien)
        String d = action == null ? defaultAction(this, id, home) : RemoteKeys.NONE.equals(action) ? defaultAction(this, id) : null;
        if (d != null) action = d;
        boolean linked = action != null && !RemoteKeys.NONE.equals(action);
        if (!linked) {
            // la TV la garde peut-être pour elle : on la laisse passer ; sur l'accueil, Lumen proposera de la relier
            if (up && home && action == null) m.scheduleRemoteAsk(id);
            return false;
        }
        // sur l'accueil, un panneau ouvert (code PIN aux chiffres, champ de saisie) passe d'abord
        if (home && (m.overlay != null || m.getCurrentFocus() instanceof android.widget.EditText)) return false;
        if (!up) {
            if (ev.getRepeatCount() == 0) pendingKey = id;
            return true;
        }
        if (!id.equals(pendingKey)) return true;
        pendingKey = null;
        runAction(p, action, home ? m : null);
        return true;
    }

    /** Lance la fonction d'une touche : directement quand c'est possible, sinon par l'accueil Lumen. */
    private void runAction(Prefs p, final String action, final MainActivity home) {
        if (home != null) { RemoteKeyPanel.run(home, action); return; }
        if (RemoteKeys.BACK.equals(action)) { performGlobalAction(BACK); return; }
        if (RemoteKeys.PAD.equals(action)) { TvPad.digits(this); return; }
        if (RemoteKeys.isTv(action)) { TvKeys.send(this, RemoteKeys.tvCode(action)); return; }
        if (RemoteKeys.tvSettings(action) && !p.hasPin()) {
            if (startSettings()) return;
        }
        String key = RemoteKeys.appKey(action);
        // appli autorisée et sans code : ouverte tout de suite, sans repasser par l'accueil
        if (key != null && !key.startsWith(AppRepo.INPUT_PREFIX) && p.appAllowed(key) && !p.isLocked(key)) {
            android.content.ComponentName cn = android.content.ComponentName.unflattenFromString(key);
            if (cn != null) {
                try {
                    startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(cn)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
                    p.addRecent(key);
                    return;
                } catch (Exception ignored) { }
            }
        }
        // le reste (code PIN, profil enfant, fonctions de Lumen, entrées HDMI) : par l'accueil, qui applique les règles
        try {
            startActivity(new Intent(this, MainActivity.class).putExtra(MainActivity.EXTRA_REMOTE_ACTION, action)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) { }
    }

    private boolean startSettings() {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (i.resolveActivity(getPackageManager()) == null) return false;
            startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Active « Lumen télécommande » sans passer par les menus d'Android, si la permission
     * WRITE_SECURE_SETTINGS a été accordée une fois par ADB (comme pour les notifications). Seulement
     * sur demande de l'utilisateur ; les autres services d'accessibilité restent comme ils sont.
     */
    static boolean enableSelf(Context c) {
        if (c.checkCallingOrSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) return false;
        try {
            String me = new android.content.ComponentName(c, RemoteService.class).flattenToString();
            android.content.ContentResolver cr = c.getContentResolver();
            String v = android.provider.Settings.Secure.getString(cr, "enabled_accessibility_services");
            if (v == null || !(":" + v + ":").contains(":" + me + ":")) {
                android.provider.Settings.Secure.putString(cr, "enabled_accessibility_services", v == null || v.trim().isEmpty() ? me : v + ":" + me);
            }
            android.provider.Settings.Secure.putInt(cr, "accessibility_enabled", 1);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Ouvre « Accessibilité » d'Android, pour activer « Lumen télécommande » à la main. */
    static boolean openSystemScreen(Context c) {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (i.resolveActivity(c.getPackageManager()) == null) return false;
            c.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Pose une carte en haut à droite, par-dessus l'appli à l'écran ; false si le service n'est pas actif. */
    static boolean addPanel(android.view.View v, int right, int top) { return addPanel(v, android.view.Gravity.TOP | android.view.Gravity.END, right, top); }

    /** Change une carte de coin, à la même distance des bords. */
    static void movePanel(android.view.View v, int gravity) {
        RemoteService s = instance;
        if (s == null) return;
        try {
            android.view.WindowManager.LayoutParams lp = (android.view.WindowManager.LayoutParams) v.getLayoutParams();
            lp.gravity = gravity;
            ((android.view.WindowManager) s.getSystemService(WINDOW_SERVICE)).updateViewLayout(v, lp);
        } catch (Throwable ignored) { }
    }

    static boolean addPanel(android.view.View v, int gravity, int x, int y) {
        RemoteService s = instance;
        if (s == null) return false;
        try {
            android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams(-2, -2, 2032 /* TYPE_ACCESSIBILITY_OVERLAY */,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, android.graphics.PixelFormat.TRANSLUCENT);
            lp.gravity = gravity;
            lp.x = x;
            lp.y = y;
            ((android.view.WindowManager) s.getSystemService(WINDOW_SERVICE)).addView(v, lp);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    static void removePanel(android.view.View v) {
        RemoteService s = instance;
        if (s == null) return;
        try { ((android.view.WindowManager) s.getSystemService(WINDOW_SERVICE)).removeViewImmediate(v); } catch (Throwable ignored) { }
    }

    /**
     * Petit bandeau en haut à droite, par-dessus l'appli à l'écran (Netflix…) : alerte de la maison,
     * temps d'écran, minuterie. Ne prend ni la sélection ni les touches ; disparaît seul. false si
     * le service n'est pas actif.
     */
    static boolean showBanner(final String title, final String text, final int accent, final long holdMs) {
        final RemoteService s = instance;
        if (s == null) return false;
        try {
            final android.view.WindowManager wm = (android.view.WindowManager) s.getSystemService(WINDOW_SERVICE);
            android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(dm);
            float unit = Math.max(dm.widthPixels, dm.heightPixels) / 1920f;
            Fonts.init(s);
            android.widget.LinearLayout card = new android.widget.LinearLayout(s);
            card.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            card.setGravity(android.view.Gravity.CENTER_VERTICAL);
            int pad = Math.round(26 * unit);
            card.setPadding(pad, Math.round(22 * unit), Math.round(34 * unit), Math.round(22 * unit));
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(36 * unit);
            bg.setColor(0xF01A2029);
            bg.setStroke(Math.max(1, Math.round(2 * unit)), (accent & 0x00FFFFFF) | 0x99000000);
            card.setBackground(bg);
            android.view.View dot = new android.view.View(s);
            android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
            d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            d.setColor(accent);
            dot.setBackground(d);
            android.widget.LinearLayout.LayoutParams dl = new android.widget.LinearLayout.LayoutParams(Math.round(18 * unit), Math.round(18 * unit));
            dl.rightMargin = Math.round(20 * unit);
            card.addView(dot, dl);
            android.widget.LinearLayout col = new android.widget.LinearLayout(s);
            col.setOrientation(android.widget.LinearLayout.VERTICAL);
            android.widget.TextView t = new android.widget.TextView(s);
            t.setText(title);
            t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 30 * unit);
            t.setTypeface(Fonts.get("sans-serif-medium", android.graphics.Typeface.NORMAL));
            t.setTextColor(0xFFFFFFFF);
            t.setSingleLine(true);
            col.addView(t);
            if (text != null && !text.isEmpty()) {
                android.widget.TextView b = new android.widget.TextView(s);
                b.setText(text);
                b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 23 * unit);
                b.setTypeface(Fonts.get("sans-serif", android.graphics.Typeface.NORMAL));
                b.setTextColor(0xCCFFFFFF);
                b.setMaxLines(2);
                b.setMaxWidth(Math.round(620 * unit));
                col.addView(b);
            }
            card.addView(col);
            final android.widget.FrameLayout z = new android.widget.FrameLayout(s);
            android.widget.FrameLayout.LayoutParams cl = new android.widget.FrameLayout.LayoutParams(-2, -2);
            z.addView(card, cl);
            android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams(-2, -2, 2032 /* TYPE_ACCESSIBILITY_OVERLAY */,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, android.graphics.PixelFormat.TRANSLUCENT);
            lp.gravity = android.view.Gravity.TOP | android.view.Gravity.END;
            lp.x = Math.round(64 * unit);
            lp.y = Math.round(56 * unit);
            wm.addView(z, lp);
            z.setAlpha(0f);
            z.setTranslationY(-20 * unit);
            z.animate().alpha(1f).translationY(0).setDuration(260).withEndAction(new Runnable() {
                @Override public void run() {
                    z.animate().alpha(0f).setStartDelay(holdMs).setDuration(400).withEndAction(new Runnable() {
                        @Override public void run() { try { wm.removeView(z); } catch (Exception ignored) { } }
                    }).start();
                }
            }).start();
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    @Override protected void onServiceConnected() {
        instance = this;
        // juste après une mise à jour, Android relie de nouveau ce service : on ramène Lumen à l'écran
        try {
            if (!new Prefs(this).updatePending().isEmpty()) {
                // le service vient d'être relié : on laisse Android finir, puis Accueil → Lumen
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                    @Override public void run() { if (!new Prefs(RemoteService.this).updatePending().isEmpty()) Updater.backHome(RemoteService.this); }
                }, 600);
            }
        } catch (Exception ignored) { }
    }
    @Override public boolean onUnbind(android.content.Intent i) { instance = null; return super.onUnbind(i); }
    @Override public void onDestroy() { instance = null; super.onDestroy(); }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }
}
