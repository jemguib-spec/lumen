// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class MainActivity extends Activity implements Wall.Listener, Online.Listener {

    // Favoris proposés au premier lancement, dans cet ordre, s'ils sont installés
    private static final String[] DEFAULT_FAVORITES = {
            "com.netflix.ninja", "com.amazon.amazonvideo.livingroom", "com.plexapp.android",
            "com.crunchyroll.crunchyroid", "com.canal.android.canal",
            "com.disney.disneyplus", "com.google.android.youtube.tv"
    };
    private static final long IDLE_MS = 45_000;

    Prefs prefs;
    AppRepo repo;
    Online online;
    Wall wall;
    final Handler h = new Handler(Looper.getMainLooper());
    float unit = 1f; // 1 px de la maquette 1920×1080

    FrameLayout root, homeLayer, appsLayer;
    LinearLayout captionBox, clockBox;
    TextView captionTitle, captionCredit, notice;
    /** L'accueil : les mots, la ligne, les rangées, et ce qu'elles contiennent. */
    LineHome line;
    final LineRows lineRows = new LineRows(this);
    FrameLayout wallLayer;
    View appsTint;
    Cinema cinema;
    Tile soundButton, bellButton;
    /** Résumé de la maison sous la date (« 20,5° · 24 lumières »). */
    TextView houseSummaryText;
    /** Notifications des applis affichées sur l'accueil (voir NotifyService). */
    final NotifyUi notify = new NotifyUi(this);

    /** Mots de la rangée Lumen, par identifiant (HomeButtons). */
    final java.util.Map<String, Tile> buttons = new java.util.HashMap<>();
    /** La TV a des entrées (HDMI, chaînes) : relu au retour sur l'accueil (appel système, pas à chaque image). */
    private boolean hasInputs;

    /** Le bouton sert-il en ce moment ? (en plus d'être activé dans les réglages) */
    private boolean useful(String id) {
        switch (id) {
            case HomeButtons.NOTIFS: return notify.pending() > 0;
            case HomeButtons.INPUTS: return hasInputs;
            case HomeButtons.PROFILES: return prefs.hasProfiles();
            case HomeButtons.MATCH: return !prefs.tmdbKey().isEmpty();
            default: return true;
        }
    }

    /**
     * Affiche ou masque chaque mot de la rangée Lumen : activé dans Réglages › Accueil et applis ›
     * Boutons de l'accueil, et utile en ce moment (notifications, Entrées, Profils).
     */
    void updateButtons() {
        for (String id : HomeButtons.IDS) {
            Tile t = buttons.get(id);
            if (t == null) continue;
            boolean show = HomeButtons.shown(prefs.button(id), useful(id));
            t.setVisibility(show ? View.VISIBLE : View.GONE);
        }
        if (line != null) line.lumenChanged();
    }

    /** Entrées de la TV relues (une source HDMI a pu apparaître), puis boutons mis à jour. */
    void updateInputsButton() {
        hasInputs = !InputsPanel.inputs(this).isEmpty();
        updateButtons();
    }

    /** Bouton Profils : dès qu'il y a plusieurs profils (et s'il est activé). */
    void updateProfileButton() { updateButtons(); }

    /** Bouton Sons de l'accueil : haut-parleur, ou haut-parleur barré quand les sons sont coupés. */
    void updateSoundButton() {
        if (soundButton == null) return;
        boolean on = prefs.sounds();
        soundButton.rename(on ? L.t("Sons activés") : L.t("Sons coupés"));
        updateButtons();
    }

    /** Coupe ou remet les sons de Lumen d'un seul appui (bouton de l'accueil, touche reliée). */
    void toggleSounds() {
        prefs.setSounds(!prefs.sounds());
        Sounds.get(this).apply(prefs);
        updateSoundButton();
        if (prefs.sounds()) { Sounds.get(this).tock(); showNotice(L.t("Sons activés · jeu et volume dans Réglages › Sons")); }
        else showNotice(L.t("Sons coupés"));
    }

    void setHouseButton(boolean on) {
        prefs.setHaButton(on);
        updateButtons();
        refreshHouse();
    }
    TvStatus status;
    ImageView appsBg;
    FrameLayout overlay;
    private Runnable onOverlayClosed;
    View focusBeforeOverlay;
    private View focusBeforeApps;
    private Tile movingTile;
    boolean appsOpen, idle, dirtyRow, dirtyApps, ambientOn;
    AmbientView ambient;
    Weather weather;
    View scrim;
    WeatherFx fx;
    Immersive immersive;
    FrameLayout zoomView;
    PhoneServer phone;
    /** Liaison avec une autre TV de la maison : les deux restent identiques (voir PairLink). */
    PairLink pair;
    /** Des réglages sont arrivés de l'autre TV pendant qu'un panneau était ouvert : l'écran sera relu à sa fermeture. */
    private boolean reloadAfterOverlay;
    /** Ce que la TV fait à la demande du téléphone. */
    final PhoneBridge phoneHost = new PhoneBridge(this);
    final AppLauncher launcher = new AppLauncher(this);
    final HomeBuilder builder = new HomeBuilder(this);
    final DownloadPill downloads = new DownloadPill(this);
    final GlassUi ui = new GlassUi(this);
    final UpdateFlow updates = new UpdateFlow(this);
    final Veille veille = new Veille(this);
    boolean resumeOpen, recoOpen;
    AmbiancePanel ambiance;
    TopShelf shelf;
    Perf.Overlay perf;
    private boolean firstResume = true;
    final AppsPage appsPage = new AppsPage(this);
    Updater updater;

    // ------------------------------------------------------------------ cycle de vie

    /** L'accueil Lumen vivant (pour le service « Lumen télécommande » : touches captées hors de l'activité). */
    static volatile MainActivity live;
    /** Fonction d'une touche de la télécommande demandée par le service, à lancer quand l'accueil est à l'écran. */
    static final String EXTRA_REMOTE_ACTION = "fr.lumen.remote_action";
    private String pendingRemoteAction;

    /** Une touche de la télécommande est attendue (assistant des boutons, « Relier un bouton… ») : elle lui est donnée. */
    interface KeyCapture { void onKey(String id); }
    KeyCapture keyCapture;
    /** Temps d'écran des profils enfant et minuterie de sommeil ; alertes de la maison. */
    Timers timers;
    private HouseAlerts alerts;
    private boolean pendingTimeUp;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        live = this;
        pendingRemoteAction = remoteActionOf(getIntent());
        Perf.onCreate();
        CrashLog.install(this);
        Fonts.init(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        // l'accueil a son propre fond noir plein écran : celui de la fenêtre, dessiné dessous à chaque
        // image, ne servait à rien (un écran entier de pixels en moins par image)
        getWindow().setBackgroundDrawable(null);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getMetrics(dm);
        int sw = Math.max(dm.widthPixels, dm.heightPixels), sh = Math.min(dm.widthPixels, dm.heightPixels);
        unit = sw / 1920f;
        Glass.setScreen(sw, sh);

        prefs = new Prefs(this);
        Lang.init(this, prefs.lang());
        textScale = Prefs.TEXT_SCALES[prefs.textScale()];
        highContrast = prefs.highContrast();
        Palette.apply(highContrast);
        repo = new AppRepo(this);
        repo.reload();
        online = new Online(this, prefs);
        online.setListener(this);
        weather = new Weather(this);
        phone = new PhoneServer(this, phoneHost);
        pair = new PairLink(this, new PairLink.Listener() {
            @Override public void applied(int visible, String peerName) { syncedFromPeer(visible, peerName); }
            @Override public void unpaired(String peerName) { showNotice(L.t("« ") + peerName + L.t(" » a délié les deux TV · chaque TV garde ses réglages"), 4000); }
        });
        double[] c = weather.coords();
        if (c != null) Sky.setLocation(c[0], c[1]);
        Sounds.get(this).apply(prefs);
        ensureDefaultFavorites();
        addInputsOnce();
        builder.buildUi();
        buildRow(null);
        // icônes et couleurs : en arrière-plan, une fois l'accueil affiché
        h.postDelayed(new Runnable() { @Override public void run() { repo.warmUp(); } }, 400);
        updater = new Updater(this, prefs);
        updater.setListener(new Updater.Listener() {
            @Override public void onUpdateState() { updates.updateStateChanged(); }
        });
        h.postDelayed(prebuildApps, 2500);   // page Applications construite d'avance, à l'abri des regards

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packageReceiver, f);
        registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        registerReceiver(screenOn, new IntentFilter(Intent.ACTION_SCREEN_ON));
        timers = new Timers(this);
        timers.start();
        alerts = new HouseAlerts(this);
        alerts.start();
        pendingTimeUp = getIntent() != null && getIntent().getBooleanExtra(Timers.EXTRA_TIME_UP, false);
        if (SettingsPanel.reopenPage >= 0) h.post(new Runnable() { @Override public void run() { SettingsPanel.reopen(MainActivity.this); } });
        if (Onboarding.reopenAfterRebuild) {
            Onboarding.reopenAfterRebuild = false; // langue ou taille du texte changée dans l'assistant : il revient à la même étape
            h.postDelayed(new Runnable() { @Override public void run() { Onboarding.resume(MainActivity.this); } }, 300);
        }
    }

    /** Taille du texte ou contraste changés : on reconstruit l'interface, puis on revient dans les réglages. */
    void restyle() {
        SettingsPanel.reopenPage = SettingsPanel.LISIBILITE;
        recreate();
    }

    /** Lumen est à l'écran (au premier plan). */
    boolean resumedNow;
    /** Écran « lumen » du démarrage en cours. */
    boolean splashing;

    @Override protected void onResume() {
        super.onResume();
        resumedNow = true;
        live = this;
        WatchList.maybeCheck(this); // Ma liste : un titre arrivé sur une de tes applis (toutes les 6 h au plus)
        WatchFeedback.onResume(this); // « Alors, Dune ? », ce que tu as regardé dans les applis, nouvelles saisons
        // temps d'écran fini (profil enfant) : on le redit à chaque retour sur l'accueil
        if (timers != null && (pendingTimeUp || timers.activeOver())) {
            pendingTimeUp = false;
            h.postDelayed(new Runnable() { @Override public void run() { if (resumedNow && timers.activeOver() && overlay == null) timers.showTimeUp(); } }, 300);
        }
        if (pendingRemoteAction != null) {
            final String act = pendingRemoteAction;
            pendingRemoteAction = null;
            h.postDelayed(new Runnable() { @Override public void run() { if (resumedNow) RemoteKeyPanel.run(MainActivity.this, act); } }, 120);
        }
        wall.start();
        updates.forgetPendingUpdate();
        downloads.start();
        if (cinema == null) cinema = new Cinema(this, prefs);
        cinema.onHome(); // retour sur l'accueil : fin de la séance (lumières qui reviennent)
        if (appsOpen) LivingScene.paused = true;
        // tout ce qui n'est pas visible tout de suite attend la première image (démarrage plus rapide)
        h.removeCallbacks(afterShown);
        h.postDelayed(afterShown, firstResume ? 900 : 150);
        h.postDelayed(new Runnable() { @Override public void run() { WhoPage.tryShow(MainActivity.this); } }, 400);
        firstResume = false;
        perf.setOn(prefs.showPerf());
        updateInputsButton(); // une source HDMI a pu apparaître
        NotifyService.setListener(notify);
        notify.updateBell();
        fx.setRunning(true);
        updateWeatherFx();
        h.postDelayed(weatherTick, 30 * 60_000L);
        if (zoomView != null) {
            final View z = zoomView;
            zoomView = null;
            z.animate().alpha(0f).setDuration(350).withEndAction(new Runnable() {
                @Override public void run() { root.removeView(z); }
            }).start();
        }
        clockBox.setVisibility(prefs.showClock() ? View.VISIBLE : View.GONE);
        wake();
        if (overlay == null && getCurrentFocus() == null) {
            if (appsOpen) focusFirstApp(); else focusFirst();
        }
        line.settle(); // l'ouverture d'une appli avait allumé toute la ligne
    }

    /**
     * Android manque de mémoire (TV à 1 Go avec une appli lourde ouverte) : on rend les affiches
     * gardées en cache, pour que le système n'ait pas à fermer Lumen (l'accueil reviendrait alors
     * lentement, reconstruit de zéro). Rien de visible : elles se rechargent quand on en a besoin.
     */
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        // pas au simple passage en arrière-plan (UI_HIDDEN) : seulement quand la mémoire manque vraiment
        if (level == TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_BACKGROUND) {
            Tmdb.trimMemory();
            WatchNext.trimMemory();
        }
    }

    @Override protected void onPause() {
        super.onPause();
        if (status != null) status.stop();
        resumedNow = false;
        NotifyService.setListener(null); // les notifications reçues ailleurs attendent sous la cloche
        notify.hideCard();
        h.removeCallbacks(houseTick);
        h.removeCallbacks(askRemoteKey); // la TV a ouvert quelque chose : pas de « Relier ce bouton ? »
        immersive.clear(false);
        h.removeCallbacks(afterShown);
        perf.setOn(false);
        wall.stop();
        fx.setRunning(false);
        h.removeCallbacks(weatherTick);
        h.removeCallbacks(idleRun);
        h.removeCallbacks(ambientRun);
        if (ambientOn) exitAmbient(false);
    }

    /**
     * Lumen n'est plus affiché : le serveur téléphone s'arrête, sauf si un téléphone est connecté
     * (on peut alors revenir à l'accueil sans rescanner). Il s'arrête de toute façon quand l'écran
     * s'éteint, après 15 min sans activité, ou sur demande.
     */
    @Override protected void onStop() {
        super.onStop();
        phone.onBackground();
        if (SyncLink.receiving()) closeOverlay(false); // l'écran « Recevoir » ne reste pas avec un code mort
        SyncLink.stopAll(this); // copie entre TV : rien n'écoute ni ne cherche hors de l'écran
        pair.stop();            // TV reliée : idem ; l'autre TV sera mise à jour au retour de Lumen
        online.setActive(false);
        closeAmbiance();
    }

    @Override protected void onStart() {
        super.onStart();
        online.setActive(true);
        if (prefs.cosyWanted()) online.refreshCosy();
        pair.start(); // TV reliée : on échange les changements faits pendant l'absence
    }

    /**
     * Réglages arrivés de l'autre TV reliée. S'ils se voient, l'écran est relu : tout de suite sur
     * l'accueil, sinon à la fermeture du panneau ouvert (on ne coupe personne au milieu d'un réglage).
     */
    void syncedFromPeer(int visible, String peerName) {
        if (visible <= 0) return;
        if (overlay == null && resumedNow) {
            showNotice(L.t("Réglages synchronisés avec « ") + peerName + L.t(" »"));
            h.postDelayed(new Runnable() { @Override public void run() { if (!isFinishing() && overlay == null) recreate(); else reloadAfterOverlay = true; } }, 900);
        } else {
            reloadAfterOverlay = true;
        }
    }

    private static String remoteActionOf(Intent i) {
        String act = i == null ? null : i.getStringExtra(EXTRA_REMOTE_ACTION);
        return act != null && RemoteKeys.validAction(act) && !RemoteKeys.NONE.equals(act) ? act : null;
    }

    @Override protected void onDestroy() {
        if (live == this) live = null;
        if (timers != null) timers.stop();
        if (alerts != null) alerts.stop();
        try { unregisterReceiver(packageReceiver); } catch (Exception ignored) { }
        try { unregisterReceiver(screenOff); } catch (Exception ignored) { }
        try { unregisterReceiver(screenOn); } catch (Exception ignored) { }
        phone.stop();
        SyncLink.stopAll(this);
        pair.close();
        super.onDestroy();
    }

    /** Touche Accueil alors que Lumen est affiché : retour à l'état initial. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String act = remoteActionOf(intent);
        if (act != null) { pendingRemoteAction = act; return; } // bouton de la télécommande : sa fonction, dès que Lumen est à l'écran
        if (intent != null && intent.getBooleanExtra(Timers.EXTRA_TIME_UP, false)) pendingTimeUp = true;
        stopMoving();
        // « Qui regarde ? » reste affichée : au démarrage, Android rouvre souvent Lumen plusieurs fois
        // l'assistant du premier démarrage aussi : la touche Accueil ne le fait pas perdre
        if (WhoPage.isShowing(this) || Onboarding.isShowing(this)) return;
        closeOverlay(false);
        if (appsOpen) closeApps(false);
        focusFirst();
    }

    @Override public void onBackPressed() {
        if (overlay != null || appsOpen) Sounds.get(this).back();
        if (recoOpen && RecoPanel.back()) return; // fiche ou « similaires » → retour d'un niveau
        if (overlay != null && SwipePanel.back()) return; // Ciné-Match : Mes goûts, choix du partenaire → écran précédent
        if (movingTile != null) { stopMoving(); return; }
        if (overlay != null && Onboarding.back(this)) return; // assistant du premier démarrage : étape précédente
        if (overlay != null && SettingsPanel.back(this)) return; // sous-page des réglages : on remonte d'un niveau
        if (overlay != null) { closeOverlay(true); return; }
        if (appsOpen && appsPage.clearSearch()) return; // Retour efface d'abord la recherche
        if (appsOpen) { closeApps(true); return; }
        focusFirst(); // depuis une autre rangée : retour aux applis
    }

    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            repo.reload();
            repo.warmUp();
            if (Intent.ACTION_PACKAGE_ADDED.equals(i.getAction())
                    && !i.getBooleanExtra(Intent.EXTRA_REPLACING, false) && i.getData() != null) {
                AppRepo.App a = repo.findByPackage(i.getData().getSchemeSpecificPart());
                if (a != null) showNotice(a.label + L.t(" installée"));
            }
            if (overlay != null) { dirtyRow = true; markAppsDirty(); return; }
            String key = focusedKey();
            buildRow(appsOpen ? null : key);
            if (appsOpen) buildApps(key); else markAppsDirty();
        }
    };

    // ------------------------------------------------------------------ fonds d'écran

    @Override public void onWallShown(WallItem item, Bitmap backdrop) {
        Glass.setSource(backdrop);
        if (ambientOn) ambient.setCaption(item);
        if (immersive.keepOver()) return; // l'image d'un épisode couvre le fond : il s'appliquera à son départ
        backdropChanged();
        setCaption(item.title, item.credit);
    }

    /** Le fond visible a changé (diaporama, fond immersif) : couleurs accordées, verre, voile du bas. */
    void backdropChanged() {
        Bitmap b = Glass.backdrop();
        int[] px = null;
        if (b != null && !b.isRecycled() && prefs.tintUi() && !highContrast) {
            px = new int[b.getWidth() * b.getHeight()];
            b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        }
        Palette.tint(px);
        line.tint();
        refreshGlass(root);
        if (appsBg != null && b != null) appsBg.setImageBitmap(b);
        adaptScrim();
    }

    /** Voile plus dense quand le bas de l'image est clair, pour garder les vignettes lisibles. */
    private void adaptScrim() {
        Bitmap b = Glass.backdrop();
        if (b == null || scrim == null) return;
        long sum = 0;
        int n = 0;
        for (int y = b.getHeight() / 2; y < b.getHeight(); y += 4) {
            for (int x = 0; x < b.getWidth(); x += 4) {
                int c = b.getPixel(x, y);
                sum += (((c >> 16) & 255) * 3 + ((c >> 8) & 255) * 6 + (c & 255)) / 10;
                n++;
            }
        }
        float lum = n == 0 ? 0.3f : sum / (n * 255f);
        scrim.animate().alpha(Math.min(1f, 0.8f + lum * 0.4f)).setDuration(1200).start();
    }

    @Override public void onThemeUpdated(String theme) {
        if (Online.COSY.equals(theme)) { if (ambiance != null) ambiance.onVideosUpdated(); return; }
        boolean wasFallback = wall.usingFallback();
        wall.refreshList();
        if (wasFallback && !wall.usingFallback()) showNotice(L.t("Nouvelles photos prêtes"));
    }

    /** Légende en bas à droite : le nom de la photo et son auteur (vide : pas de légende). */
    void setCaption(final String title, final String credit) {
        captionBox.animate().alpha(0f).setDuration(Motion.MEDIUM).withEndAction(new Runnable() {
            @Override public void run() {
                captionTitle.setText(title);
                captionCredit.setText(credit);
                captionCredit.setVisibility(TextUtils.isEmpty(credit) ? View.GONE : View.VISIBLE);
                captionBox.animate().alpha(appsOpen || ambientOn ? 0f : 1f).setDuration(Motion.SLOW).start();
            }
        }).start();
    }

    void refreshGlass(View v) {
        if (v instanceof Tile) ((Tile) v).refreshGlass();
        v.invalidate();
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) refreshGlass(g.getChildAt(i));
        }
    }

    // ------------------------------------------------------------------ météo dans le paysage

    private final Runnable weatherTick = new Runnable() {
        @Override public void run() { updateWeatherFx(); refreshGreeting(); h.postDelayed(this, 30 * 60_000L); }
    };

    void updateWeatherFx() {
        int src = prefs.source();
        boolean landscape = src == Prefs.SRC_LUMEN || src == Prefs.SRC_ANIM || wall.usingFallback();
        // décor de saison : neige douce sur les paysages pendant les fêtes
        final int seasonal = landscape && prefs.seasonal() && Sky.festive(java.util.Calendar.getInstance())
                ? WeatherFx.SNOW : WeatherFx.NONE;
        if (!prefs.weatherFx() || !weather.hasCity() || !landscape) { fx.setKind(seasonal); return; }
        weather.current(new Weather.Callback() {
            @Override public void onWeather(String line) {
                int k = WeatherFx.kindFor(weather.lastCode());
                fx.setKind(k != WeatherFx.NONE ? k : seasonal);
            }
        });
    }

    // ------------------------------------------------------------------ construction (voir HomeBuilder)

    int u(float px) { return Math.round(px * unit); }

    /** Facteur de taille du texte choisi dans Réglages › Accueil › Lisibilité. */
    float textScale = 1f;
    boolean highContrast;

    TextView text(float px, String family, int color) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px * unit * textScale);
        // contraste renforcé : les textes secondaires (gris translucides) deviennent presque opaques
        if (highContrast && (color >>> 24) < 0xE0 && (color & 0xFFFFFF) == 0xFFFFFF) color = Palette.TEXT;
        t.setTypeface(Fonts.get(family, Typeface.NORMAL));
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        return t;
    }

    static FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    static FrameLayout.LayoutParams wrap(int gravity) {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, gravity);
    }

    // ------------------------------------------------------------------ favoris (accueil)

    void ensureDefaultFavorites() {
        if (prefs.hasFavorites()) return;
        List<String> keys = new ArrayList<>();
        for (String p : DEFAULT_FAVORITES) {
            AppRepo.App a = repo.findByPackage(p);
            if (a != null && keys.size() < 7) keys.add(a.key);
        }
        for (AppRepo.App a : repo.all()) {
            if (keys.size() >= 5) break;
            if (a.leanback && !a.isInput() && !keys.contains(a.key)) keys.add(a.key);
        }
        prefs.setFavorites(keys);
    }

    /** Une seule fois : les entrées HDMI de la TV rejoignent l'accueil (on peut les retirer ensuite). */
    void addInputsOnce() {
        if (prefs.flag("inputs_home_v1")) return;
        prefs.setFlag("inputs_home_v1");
        List<String> f = prefs.favorites();
        boolean changed = false;
        for (AppRepo.App a : repo.all())
            if (a.isInput() && !f.contains(a.key)) { f.add(a.key); changed = true; }
        if (changed) prefs.setFavorites(f);
    }

    private List<String> visibleFavorites() {
        Set<String> hidden = prefs.hiddenApps();
        List<String> keys = prefs.favorites(), ok = new ArrayList<>();
        for (String k : keys) if (repo.get(k) != null && !hidden.contains(k)) ok.add(k);
        return ok;
    }

    boolean banner() { return prefs.tileStyle() == Prefs.TILE_BANNER; }
    boolean wordTiles() { return prefs.tileStyle() == Prefs.TILE_WORD; }

    /** Les favoris sur la ligne ; la sélection va sur focusKey, ou reste où elle est. */
    void buildRow(String focusKey) {
        dirtyRow = false;
        lineRows.apps(visibleFavorites(), focusKey);
    }

    /** Retour aux applis : celle qu'on ouvre d'habitude à cette heure-ci, sinon la première. */
    private void focusFirst() { line.home(usualNow()); }

    /** Le favori le plus ouvert à cette heure-ci (habitudes locales), pour le sélectionner d'emblée. */
    private String usualNow() {
        if (!prefs.habitsOn()) return null;
        List<String> top = prefs.habits().top(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY), 1, 3);
        return top.isEmpty() ? null : top.get(0);
    }

    /**
     * Effet de profondeur : le fond glisse de quelques pixels à l'opposé de la sélection, comme un
     * paysage vu à travers une vitre. x : place du mot dans sa rangée, de -0,5 à 0,5.
     */
    void parallax(float x) {
        if (ambientOn) return;
        wallLayer.animate().translationX(-x * u(34)).setDuration(1100)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f)).start();
    }

    String focusedKey() {
        View f = getCurrentFocus();
        if (f instanceof Tile && ((Tile) f).tag instanceof AppRepo.App) return ((AppRepo.App) ((Tile) f).tag).key;
        return null;
    }

    // ouverture et fermeture des applis : voir AppLauncher
    void launchAnimated(final AppRepo.App app, final Tile from) { launcher.launchAnimated(app, from); }
    void whenUnlocked(AppRepo.App app, Runnable r) { launcher.whenUnlocked(app, r); }
    boolean closeApp(AppRepo.App app) { return launcher.closeApp(app); }
    void restartLumen() { launcher.restartLumen(); }
    void launch(AppRepo.App app) { launcher.launch(app); }

    /** Dernière appli ouverte depuis Lumen (pour « Fermer l'appli » depuis le téléphone). */
    AppRepo.App lastLaunched;

    private boolean lowSpaceSaid;

    /** Travaux lancés juste après l'affichage : autorisations, mise à jour, « Reprendre », téléchargements. */
    private final Runnable afterShown = new Runnable() {
        @Override public void run() {
            if (isFinishing()) return;
            askWatchNextOnce();
            updater.check(false);                // toutes les 6 heures au plus
            shelf.reload();                      // on revient peut-être d'un épisode
            for (String t : Library.themesFor(prefs.source())) online.refreshIfNeeded(t, false);
            // fond qui ne peut pas se télécharger faute de place : on le dit (une fois par démarrage)
            if (!lowSpaceSaid && wall.usingFallback()) {
                String low = SettingsPanel.lowSpaceNotice(MainActivity.this);
                if (low != null) { lowSpaceSaid = true; showNotice(low); }
            }
            refreshGreeting();
            refreshHouse();
            lineRows.screen();
            if (status != null) status.start();
            if (prefs.veilleSource() >= 0) for (String t : Library.themesFor(Library.veilleSource(prefs))) online.refreshIfNeeded(t, false);
            if (CrashLog.safeModeJustStarted) {
                CrashLog.safeModeJustStarted = false;
                showNotice(L.t("Lumen a redémarré en mode sans échec après des erreurs"));
            }
            // trois conseils, un par démarrage, puis plus rien
            h.postDelayed(new Runnable() { @Override public void run() { if (!isFinishing() && overlay == null) Tips.showNext(MainActivity.this); } }, 4000);
            // installation neuve : l'assistant du premier démarrage (jusqu'au bout ou « Plus tard ») ;
            // puis, si Lumen n'est pas l'écran d'accueil, l'assistant d'installation (une fois)
            h.postDelayed(new Runnable() { @Override public void run() {
                if (isFinishing()) return;
                Onboarding.maybeShowAtStart(MainActivity.this);
                Install.maybeShowAtStart(MainActivity.this);
            } }, 1500);
        }
    };

    // ------------------------------------------------------------------ mise à jour et redémarrage (voir UpdateFlow)

    void restartLumenNicely() { updates.restartLumenNicely(); }
    void installUpdate() { updates.installUpdate(); }

    /** Écran noir « lumen » (mise à jour, redémarrage) : voir LumenScreen. */
    FrameLayout lumenScreen(String line) { return LumenScreen.show(this, line); }

    // ------------------------------------------------------------------ « Reprendre » : autorisation

    private static final int REQ_WATCH_NEXT = 41;

    /** Demande une seule fois l'accès aux « en cours » des applis (autorisation Android « programmes TV »). */
    private void askWatchNextOnce() {
        if (Build.VERSION.SDK_INT < 26 || !prefs.topShelf() || WatchNext.granted(this) || prefs.watchNextAsked()) return;
        prefs.setWatchNextAsked(true);
        try { requestPermissions(new String[]{WatchNext.PERMISSION}, REQ_WATCH_NEXT); } catch (Exception ignored) { }
    }

    /** Depuis les réglages : redemande, ou ouvre la page d'autorisations de Lumen si Android ne redemande plus. */
    void requestWatchNext() {
        if (Build.VERSION.SDK_INT < 26) { showNotice(L.t("Les épisodes en cours demandent Android 8 ou plus récent")); return; }
        if (WatchNext.granted(this)) { shelf.reload(); return; }
        if (Build.VERSION.SDK_INT >= 23 && shouldShowRequestPermissionRationale(WatchNext.PERMISSION) || !prefs.watchNextAsked()) {
            prefs.setWatchNextAsked(true);
            try { requestPermissions(new String[]{WatchNext.PERMISSION}, REQ_WATCH_NEXT); return; } catch (Exception ignored) { }
        }
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) { showNotice(L.t("Autorisation impossible à demander sur cette TV")); }
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_WATCH_NEXT) shelf.reload();
    }

    void showNotice(String s) { showNotice(s, 2200); }

    /** Message bref : sur la ligne quand on est sur l'accueil, en bas de l'écran ailleurs ; holdMs = temps de lecture avant qu'il s'efface. */
    void showNotice(String s, final long holdMs) {
        if (overlay == null && !appsOpen && !ambientOn && !idle && ambiance == null) { line.say(s, holdMs); return; }
        notice.setText(s);
        notice.animate().cancel();
        notice.setTranslationY(u(20));
        notice.animate().alpha(1f).translationY(0).setStartDelay(0).setDuration(Motion.FAST).setInterpolator(Motion.EASE).withEndAction(new Runnable() {
            @Override public void run() { notice.animate().alpha(0f).setStartDelay(holdMs).setDuration(Motion.MEDIUM).start(); }
        }).start();
    }

    // ------------------------------------------------------------------ déplacement d'un favori

    void startMoving(Tile t) {
        movingTile = t;
        t.setMoving(true);
        line.setMoving(true);
        t.requestFocus();
    }

    void stopMoving() {
        if (movingTile == null) return;
        movingTile.setMoving(false);
        movingTile = null;
        line.setMoving(false);
    }

    /** Déplace le favori dans l'ordre global (il peut changer de ligne). */
    private void moveBy(int delta) {
        if (movingTile == null || !(movingTile.tag instanceof AppRepo.App)) return;
        String key = ((AppRepo.App) movingTile.tag).key;
        List<String> visible = visibleFavorites();
        int idx = visible.indexOf(key), target = idx + delta;
        if (idx < 0 || target < 0 || target >= visible.size()) return;
        String other = visible.get(target);
        List<String> all = prefs.favorites();
        int a = all.indexOf(key), b = all.indexOf(other);
        if (a < 0 || b < 0) return;
        all.set(a, other);
        all.set(b, key);
        prefs.setFavorites(all);
        buildRow(key);
        Tile t = line.appTile(key);
        if (t != null) { movingTile = t; t.setMoving(true); }
    }

    // ------------------------------------------------------------------ télécommande : gestes, veille

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (code == KeyEvent.KEYCODE_BACK && notify.visible()) {
            if (!down) notify.hideCard();
            return true; // Retour efface d'abord la notification affichée
        }
        if (ambiance != null) {
            if (ambiance.onKey(e)) return true;
            return super.dispatchKeyEvent(e); // navigation dans le menu des ambiances
        }
        if (ambientOn) {
            if (!down) exitAmbient(true);
            return true; // le premier appui quitte seulement le mode veille
        }
        if (idle) {
            // l'interface vient seulement de commencer à s'estomper (encore bien visible) : l'appui
            // réveille ET agit, sinon il paraît perdu. Une fois effacée, le premier appui ne fait que réveiller
            // (on ne déplace pas une sélection qu'on ne voit pas).
            if (homeLayer.getAlpha() > 0.5f) wake();
            else {
                if (!down) wake();
                return true;
            }
        }
        if (down) wake();
        if (movingTile != null && down) {
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT: moveBy(-1); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT: moveBy(1); return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_DPAD_DOWN: return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER: stopMoving(); return true;
            }
        }
        // l'accueil : ◀ ▶ passe d'un mot à l'autre, ▲ ▼ d'une rangée à l'autre (voir LineHome)
        if (overlay == null && down && !appsOpen && line.key(code, e.getRepeatCount() > 0)) return true;
        if (overlay == null && down && e.getRepeatCount() == 0) {
            View f = getCurrentFocus();
            // Geste haut depuis la première ligne des applis → accueil
            if (appsOpen && code == KeyEvent.KEYCODE_DPAD_UP && f != null) {
                View next = f.focusSearch(View.FOCUS_UP);
                if (next == null || !isInside(next, appsLayer)) { closeApps(true); return true; }
            }
        }
        if (resumeOpen && down && code == KeyEvent.KEYCODE_DPAD_RIGHT) { closeOverlay(true); return true; }
        // ▼ dans le volet des notifications : il remonte (rien n'est plus bas dans le volet)
        if (notify.shadeOpen() && down && code == KeyEvent.KEYCODE_DPAD_DOWN) {
            View f = getCurrentFocus();
            View next = f == null ? null : f.focusSearch(View.FOCUS_DOWN);
            if (next == null || !isInside(next, overlay)) { closeOverlay(true); return true; }
        }
        // ◀ dans « À l'affiche » (plein écran) : au bord gauche d'un volet (fiche, filtres), il se referme ;
        // au bord de l'écran, rien (Retour ferme) : revenir en arrière dans les affiches ne doit pas tout fermer
        if (recoOpen && down && code == KeyEvent.KEYCODE_DPAD_LEFT) {
            View f = getCurrentFocus();
            View next = f == null ? null : f.focusSearch(View.FOCUS_LEFT);
            if (next == null || !isInside(next, overlay)) { if (e.getRepeatCount() == 0) RecoPanel.back(); return true; }
        }
        // ◀ dans une sous-page des réglages : retour à la page précédente
        if (down && code == KeyEvent.KEYCODE_DPAD_LEFT && overlay != null && e.getRepeatCount() == 0
                && SettingsPanel.inSubPage() && !(getCurrentFocus() instanceof android.widget.EditText)
                && !(getCurrentFocus() != null && "choice".equals(getCurrentFocus().getTag()))) { SettingsPanel.back(this); return true; }
        // touche sans rôle dans Lumen (Guide, couleurs, chiffres…) : sa fonction reliée, ou la proposition d'en relier une
        String remoteKey = getCurrentFocus() instanceof android.widget.EditText ? null : RemoteKeys.id(code, e.getScanCode());
        if (remoteKey != null && keyCapture != null) {
            if (!down && e.getRepeatCount() == 0) keyCapture.onKey(remoteKey);
            return true;
        }
        if (remoteKey != null) return onRemoteKey(remoteKey, e, down);
        if (!down && code == KeyEvent.KEYCODE_MENU && overlay == null) { SettingsPanel.openSettings(MainActivity.this); return true; }
        // micro de la télécommande : recherche vocale (si Android laisse la touche arriver jusqu'à Lumen)
        if (!down && (code == KeyEvent.KEYCODE_SEARCH || code == KeyEvent.KEYCODE_VOICE_ASSIST || code == KeyEvent.KEYCODE_ASSIST)
                && !(getCurrentFocus() instanceof android.widget.EditText)) { startVoiceSearch(); return true; }
        return super.dispatchKeyEvent(e);
    }

    /** Touche enfoncée dans Lumen dont on attend le relâchement (un relâchement seul, venu d'une autre appli, ne compte pas). */
    private String pendingRemoteKey;

    private boolean onRemoteKey(String id, KeyEvent e, boolean down) {
        String action = RemoteKeys.find(prefs.remoteKeys(), id);
        // ⚙ quand l'accueil Google est désactivé : la TV n'en fait plus rien, même « laissée à la TV »
        String d = action == null ? RemoteService.defaultAction(this, id, true) : RemoteKeys.NONE.equals(action) ? RemoteService.defaultAction(this, id) : null;
        if (d != null) action = d;
        boolean linked = action != null && !RemoteKeys.NONE.equals(action);
        // touche non reliée, ou panneau ouvert (le code PIN se tape aux touches chiffrées) : l'écran en cours passe d'abord
        if ((!linked || overlay != null) && super.dispatchKeyEvent(e)) {
            if (down) pendingRemoteKey = null;
            return true;
        }
        if (down) {
            if (e.getRepeatCount() == 0) pendingRemoteKey = id;
            return linked;
        }
        if (!id.equals(pendingRemoteKey)) return false;
        pendingRemoteKey = null;
        if (linked) {
            // par-dessus un panneau, seule « Retour » a un sens
            if (overlay == null || RemoteKeys.BACK.equals(action)) RemoteKeyPanel.run(this, action);
            return true;
        }
        // Touche non reliée : elle va TOUJOURS à la TV (Paramètres, Netflix, Guide… souvent traités au
        // relâchement). Lumen ne propose de la relier qu'ensuite, si la TV n'en a rien fait : Lumen est
        // encore à l'écran, au premier plan. Relier une touche est un réglage : jamais dans un profil enfant.
        if (action == null) scheduleRemoteAsk(id);
        return false;
    }

    /**
     * Touche non reliée relâchée sur l'accueil (vue par l'activité, ou par le service « Lumen
     * télécommande » quand la TV la garde pour elle) : « Relier ce bouton ? » un instant plus tard,
     * si rien ne s'est ouvert entre-temps.
     */
    void scheduleRemoteAsk(String id) {
        if (overlay != null || movingTile != null || !prefs.remoteAsk() || prefs.isKidProfile()) return;
        h.removeCallbacks(askRemoteKey);
        askRemoteKeyId = id;
        h.postDelayed(askRemoteKey, REMOTE_ASK_DELAY_MS);
    }

    /** Temps laissé à la TV pour ouvrir ce qu'elle associe à la touche avant de proposer de la relier. */
    private static final long REMOTE_ASK_DELAY_MS = 900;
    private String askRemoteKeyId;
    private final Runnable askRemoteKey = new Runnable() {
        @Override public void run() {
            String id = askRemoteKeyId;
            askRemoteKeyId = null;
            // la TV a ouvert quelque chose (Paramètres, une appli…) ou l'écran a changé : on ne demande rien
            if (id == null || !resumedNow || !hasWindowFocus() || overlay != null || movingTile != null
                    || ambientOn || idle || ambiance != null || RemoteKeys.find(prefs.remoteKeys(), id) != null) return;
            RemoteKeyPanel.ask(MainActivity.this, id);
        }
    };

    static boolean isInside(View v, View parent) {
        while (v != null) {
            if (v == parent) return true;
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return false;
    }

    final Runnable idleRun = new Runnable() {
        @Override public void run() {
            if (!resumedNow || overlay != null || movingTile != null || appsOpen || ambiance != null || !prefs.idleFade()) return;
            idle = true;
            immersive.clear(true); // l'interface s'efface : le paysage revient
            homeLayer.animate().alpha(0f).setDuration(1800).start();
            clockBox.animate().alpha(0.6f).setDuration(1800).start();
        }
    };

    /** Une scène vient d'être lancée depuis un autre écran : la rangée Maison le dit. */
    void markScenes() { lineRows.house(HaStates.cached()); }

    /** Lance une scène de la rangée Maison ; ses effets se voient sur la ligne peu après. */
    void runScene(String id) {
        if (cinema == null) cinema = new Cinema(this, prefs);
        cinema.run(id);
        if (id.startsWith("scene.")) prefs.setHaLastScene(id);
        markScenes();
        h.removeCallbacks(houseTick);
        h.postDelayed(houseTick, 1500);
    }

    /**
     * Bascule un appareil de la maison. La ligne répond tout de suite (allumée ou éteinte), puis suit
     * l'état relu ; si Home Assistant ne répond pas, on le dit et la ligne revient à l'état vrai.
     */
    void toggleHouse(final HomeAssistant.Entity e, LineHome.Word w) {
        if (w.level >= 0) { w.level = w.level > 0 ? 0f : 1f; line.settle(); }
        prefs.setHaLastScene(""); // un appareil a changé : la scène n'est plus tout à fait en place
        final String url = prefs.haUrl(), token = prefs.haToken();
        h.removeCallbacks(houseTick);
        houseIo.execute(new Runnable() {
            @Override public void run() {
                String err = null;
                try { HomeAssistant.call(url, token, e); }
                catch (Exception ex) { err = HomeAssistant.human(ex); CrashLog.note(MainActivity.this, "Home Assistant : " + ex); }
                final String error = err;
                h.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (error != null) { showNotice(error); markScenes(); }
                        refreshHouse();
                    }
                }, error == null ? 700 : 0);
            }
        });
    }

    private final java.util.concurrent.ExecutorService houseIo = java.util.concurrent.Executors.newSingleThreadExecutor();

    /**
     * La maison en un coup d'œil : rangée Maison (état et intensité des appareils choisis), et sous la
     * date la température et le nombre de lumières allumées. Relue à l'arrivée sur l'accueil puis
     * chaque minute, seulement si Home Assistant est relié.
     */
    void refreshHouse() {
        h.removeCallbacks(houseTick);
        if (!prefs.haConfigured() || prefs.isKidProfile()) {
            houseSummaryText.setVisibility(View.GONE);
            lineRows.house(null);
            return;
        }
        if (!resumedNow) return;
        HaStates.refresh(prefs.haUrl(), prefs.haToken(), new Runnable() {
            @Override public void run() {
                final List<HomeAssistant.Entity> all = HaStates.cached();
                final int on = all == null ? 0 : HomeAssistant.lightsOn(all);
                final double temp = all == null ? Double.NaN : HomeAssistant.roomTemp(all);
                h.post(new Runnable() {
                    @Override public void run() {
                        lineRows.house(all);
                        if (all == null) return;
                        StringBuilder b = new StringBuilder();
                        if (!Double.isNaN(temp)) b.append(HomeAssistant.number(temp, "°", L.french()).replace(" °", "°")).append("  ·  ");
                        b.append(on == 0 ? L.t("Lumières éteintes") : on == 1 ? L.t("1 lumière") : on + L.t(" lumières"));
                        houseSummaryText.setText(b);
                        houseSummaryText.setVisibility(View.VISIBLE);
                    }
                });
            }
        });
        h.postDelayed(houseTick, 60_000L);
    }

    private final Runnable houseTick = new Runnable() { @Override public void run() { refreshHouse(); } };

    /** Bandeau d'accueil (salutation, météo si une ville est réglée) : sur la ligne, quand le mot choisi n'a rien à dire. */
    void refreshGreeting() {
        if (!prefs.greeting()) { line.setGreeting(""); return; }
        weather.current(new Weather.Callback() {
            @Override public void onWeather(String w) {
                java.util.Calendar now = java.util.Calendar.getInstance();
                String time = prefs.showClock() ? "" : android.text.format.DateFormat.format("H:mm", now).toString();
                line.setGreeting(Greeting.line(now.get(java.util.Calendar.HOUR_OF_DAY), time, w, null));
            }
        });
    }

    // ------------------------------------------------------------------ désinstallation

    private static final int REQ_UNINSTALL = 43;
    private AppRepo.App uninstalling;

    /**
     * Android impose sa confirmation (« Voulez-vous désinstaller cette application ? ») : aucune appli
     * ordinaire ne peut s'en passer. En demandant le résultat, la suite se fait en arrière-plan :
     * plus de fenêtre « Désinstallation… » ni de message système, Lumen affiche le sien.
     */
    void uninstall(AppRepo.App app) {
        try {
            Intent i = new Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.parse("package:" + app.pkg));
            i.putExtra(Intent.EXTRA_RETURN_RESULT, true);
            uninstalling = app;
            showSystemVeil(app);
            startActivityForResult(i, REQ_UNINSTALL);
        } catch (Exception e) {
            uninstalling = null;
            hideSystemVeil(false);
            showNotice(L.t("Cette appli ne peut pas être désinstallée"));
        }
    }

    // ------------------------------------------------------------------ recherche vocale

    private static final int REQ_VOICE = 45;

    /** La TV sait-elle reconnaître la voix ? (Google TV : oui ; certaines box : non) */
    boolean voiceAvailable() {
        try {
            return !getPackageManager().queryIntentActivities(new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0).isEmpty();
        } catch (Exception e) { return false; }
    }

    /**
     * Micro de la télécommande (touche Recherche ou Assistant) ou bouton micro de la recherche :
     * la fenêtre de reconnaissance d'Android s'ouvre, le texte reconnu arrive dans la recherche de Lumen.
     * Rien n'est envoyé par Lumen : c'est le service vocal de la TV qui écoute, comme pour toute appli.
     */
    void startVoiceSearch() {
        if (!voiceAvailable()) { showNotice(L.t("Pas de reconnaissance vocale sur cette TV")); return; }
        Intent i = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Une appli, un film, un réglage…");
        i.putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        try { startActivityForResult(i, REQ_VOICE); } catch (Exception e) { showNotice(L.t("Reconnaissance vocale indisponible")); }
    }

    private void onVoiceResult(Intent data) {
        java.util.ArrayList<String> r = data == null ? null : data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
        final String q = r == null || r.isEmpty() || r.get(0) == null ? "" : r.get(0).trim();
        if (q.isEmpty()) { showNotice(L.t("Je n'ai pas compris")); return; }
        if (overlay != null) closeOverlay(false);
        openApps();
        h.postDelayed(new Runnable() { @Override public void run() { if (appsOpen) appsPage.typeFromPhone(q); } }, 350);
    }

    @Override protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == REQ_VOICE) { if (result == RESULT_OK) onVoiceResult(data); return; }
        if (req != REQ_UNINSTALL) return;
        AppRepo.App app = uninstalling;
        uninstalling = null;
        veilApp = null; // le message vient d'ici, pas du voile
        hideSystemVeil(true);
        if (app == null) return;
        if (result == RESULT_OK) showNotice(app.label + L.t(" désinstallée"));
        else if (result != RESULT_CANCELED) showNotice(app.label + L.t(" n'a pas pu être désinstallée"));
    }

    // ------------------------------------------------------------------ fenêtres du système par-dessus Lumen

    View systemVeil;
    AppRepo.App veilApp;

    /**
     * Les fenêtres d'Android (désinstallation…) sont transparentes : sans voile, elles se mêlent
     * aux vignettes. On assombrit tout l'écran, avec la bannière de l'appli en filigrane, le temps
     * qu'elles s'affichent ; le voile part quand Lumen reprend la main pour de bon.
     */
    void showSystemVeil(AppRepo.App app) {
        hideSystemVeil(false);
        veilApp = app;
        FrameLayout v = new FrameLayout(this);
        v.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xF505060A, 0xFA0A0B12}));
        v.setClickable(true);
        v.setElevation(u(70));
        v.setAlpha(0f);
        root.addView(v, match());
        v.animate().alpha(1f).setStartDelay(0).setDuration(250).start();
        systemVeil = v;
        // filet de sécurité : si aucune fenêtre du système ne s'est ouverte, le voile repart
        h.postDelayed(new Runnable() {
            @Override public void run() { if (systemVeil == v && hasWindowFocus()) hideSystemVeil(true); }
        }, 3000);
    }

    void hideSystemVeil(boolean animate) {
        if (systemVeil == null) return;
        final View v = systemVeil;
        systemVeil = null;
        final AppRepo.App app = veilApp;
        veilApp = null;
        if (app != null && !app.isInput()) {
            boolean gone;
            try { getPackageManager().getPackageInfo(app.pkg, 0); gone = false; } catch (Exception e) { gone = true; }
            if (gone) showNotice(app.label + L.t(" désinstallée"));
        }
        if (!animate) { root.removeView(v); return; }
        v.animate().alpha(0f).setDuration(Motion.MEDIUM).withEndAction(new Runnable() {
            @Override public void run() { root.removeView(v); }
        }).start();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && systemVeil != null) {
            // Android enchaîne parfois deux fenêtres (confirmation, puis progression) : on attend un peu
            h.postDelayed(new Runnable() {
                @Override public void run() { if (hasWindowFocus()) hideSystemVeil(true); }
            }, 700);
        }
    }

    /** Démarrage en cascade, en moins d'une seconde : l'heure, puis le fond, puis la légende et les applis. */
    void intro() {
        final android.view.animation.DecelerateInterpolator di = new android.view.animation.DecelerateInterpolator(1.6f);
        clockBox.setAlpha(0f);
        wallLayer.setAlpha(0f);
        captionBox.setAlpha(0f);
        homeLayer.setAlpha(0f);
        homeLayer.setTranslationY(u(28));
        clockBox.animate().alpha(1f).setStartDelay(60).setDuration(Motion.MEDIUM).setInterpolator(di).withEndAction(noDelay(clockBox)).start();
        wallLayer.animate().alpha(1f).setStartDelay(180).setDuration(Motion.MEDIUM).setInterpolator(di).withEndAction(noDelay(wallLayer)).start();
        captionBox.animate().alpha(1f).setStartDelay(380).setDuration(Motion.MEDIUM).setInterpolator(di).withEndAction(noDelay(captionBox)).start();
        homeLayer.animate().alpha(1f).translationY(0).setStartDelay(420).setDuration(Motion.MEDIUM).setInterpolator(di).withEndAction(noDelay(homeLayer)).start();
    }

    /** Le délai d'une animation reste attaché à la vue : on le remet à zéro (sinon tout s'ouvrirait en retard). */
    static Runnable noDelay(final View v) {
        return new Runnable() { @Override public void run() { v.animate().setStartDelay(0); } };
    }

    void wake() {
        h.removeCallbacks(idleRun);
        if (idle) {
            idle = false;
            homeLayer.animate().alpha(1f).setDuration(350).start();
            clockBox.animate().alpha(appsOpen ? 0f : 1f).setDuration(350).start();
        }
        h.removeCallbacks(ambientRun);
        // Lumen caché (TV en veille, autre appli) : rien à estomper ni de mode veille à lancer ;
        // onResume relancera les délais. Sinon une ambiance fermée en quittant l'écran (onStop) ou un
        // réglage reçu du téléphone réarmait le mode veille, qui démarrait dans le noir et
        // accueillait au retour à la place de l'accueil.
        if (!resumedNow) return;
        h.postDelayed(idleRun, IDLE_MS);
        int m = prefs.ambientMinutes();
        if (m > 0) h.postDelayed(ambientRun, m * 60_000L);
    }

    // ------------------------------------------------------------------ ambiances

    void openAmbiance() {
        if (ambiance != null) return;
        closeOverlay(false);
        h.removeCallbacks(idleRun);
        h.removeCallbacks(ambientRun);
        homeLayer.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        appsLayer.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        ambiance = AmbiancePanel.open(this);
    }

    /** Ferme les ambiances, ouvre le choix des vidéos, puis revient aux ambiances. */
    void pickCosyVideos() {
        closeAmbiance();
        VideoPicker.open(this, Online.SCOPE_COSY, new Runnable() {
            @Override public void run() { h.post(new Runnable() { @Override public void run() { openAmbiance(); } }); }
        });
    }

    void closeAmbiance() {
        if (ambiance == null) return;
        ambiance.close();
        ambiance = null;
        if (appsOpen) appsLayer.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (!appsOpen) homeLayer.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (appsOpen) focusFirstApp(); else line.refocus();
        wake();
    }

    // ------------------------------------------------------------------ mode veille (voir Veille)

    void enterAmbient() { immersive.clear(false); veille.enterAmbient(); }
    void exitAmbient(boolean animate) { veille.exitAmbient(animate); }

    private final Runnable ambientRun = new Runnable() {
        @Override public void run() {
            if (!resumedNow || overlay != null || movingTile != null || ambientOn || ambiance != null) return;
            enterAmbient();
        }
    };

    /** Fond propre au mode veille (images, sans vidéo) ; sinon le fond de l'accueil continue derrière. */
    Wall veilleWall;
    boolean veilleOwn;

    // ------------------------------------------------------------------ page « Toutes les applications »

    /** Signale que la page Applications doit être refaite ; elle l'est en arrière-plan, pas à l'ouverture. */
    void markAppsDirty() {
        dirtyApps = true;
        if (!appsOpen) { h.removeCallbacks(prebuildApps); h.postDelayed(prebuildApps, 700); }
    }

    /** Construit la page Applications pendant qu'elle est cachée : l'ouverture est alors immédiate. */
    private final Runnable prebuildApps = new Runnable() {
        @Override public void run() {
            if (appsOpen || (appsPage.built() && !dirtyApps)) return;
            if (overlay != null || ambientOn) { h.postDelayed(this, 1500); return; }
            buildApps(null);
            appsLayer.setVisibility(View.INVISIBLE); // mesurée et dessinée une fois, sans être vue
            appsLayer.setAlpha(0f);
            h.postDelayed(new Runnable() {
                @Override public void run() { if (!appsOpen) appsLayer.setVisibility(View.GONE); }
            }, 400);
        }
    };

    /** Bouton loupe de l'accueil : la page des applis s'ouvre, recherche prête à taper. */
    void openSearch() {
        openApps();
        // la sélection va tout de suite au champ (plus de saut depuis la première appli) ; le clavier,
        // lui, attend que la page soit posée
        if (appsOpen) appsPage.focusSearch();
        h.postDelayed(new Runnable() { @Override public void run() { if (appsOpen) appsPage.showKeyboard(); } }, 350);
    }

    void openApps() {
        if (appsOpen) return;
        appsOpen = true;
        immersive.clear(true);
        focusBeforeApps = getCurrentFocus();
        h.removeCallbacks(prebuildApps);
        if (Glass.backdrop() != null) appsBg.setImageBitmap(Glass.backdrop());
        LivingScene.paused = true;  // le fond est caché par la page : on n'anime plus rien derrière
        fx.setRunning(false);
        if (overlay == null && ambiance == null) appsLayer.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (!appsPage.built() || dirtyApps || appsPage.stale()) buildApps(null);  // sinon : déjà prête
        else appsPage.rewind();
        homeLayer.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        // l'accueil s'éloigne vers le haut ; le fond se floute et s'assombrit sur place (profondeur) ;
        // puis les rangées des applis montent l'une après l'autre
        DecelerateInterpolator soft = new DecelerateInterpolator(2f);
        homeLayer.animate().translationY(-u(36)).scaleX(0.97f).scaleY(0.97f).alpha(0f).setStartDelay(0).setDuration(260).setInterpolator(soft).start();
        captionBox.animate().alpha(0f).setStartDelay(0).setDuration(Motion.FAST).start();
        clockBox.animate().alpha(0f).setStartDelay(0).setDuration(Motion.FAST).start(); // l'horloge de l'accueil ne doit pas chevaucher la recherche
        wallLayer.animate().scaleX(1.08f).scaleY(1.08f).setStartDelay(0).setDuration(Motion.SLOW).setInterpolator(soft).start();
        appsLayer.animate().cancel();
        appsLayer.setVisibility(View.VISIBLE);
        appsLayer.setAlpha(1f);
        appsLayer.setTranslationY(0);
        appsBg.setAlpha(0f);
        appsTint.setAlpha(0f);
        appsBg.animate().alpha(1f).setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(soft).start();
        appsTint.animate().alpha(1f).setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(soft).start();
        appsPage.animateIn();
        focusFirstApp();
    }

    private void closeApps(boolean animate) {
        if (!appsOpen) return;
        appsOpen = false;
        appsPage.reset();
        LivingScene.paused = false;
        wall.resumeLiving();
        fx.setRunning(true);
        homeLayer.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        // l'inverse de l'ouverture : la page s'efface en descendant un peu, le fond redevient net,
        // l'accueil revient de derrière
        DecelerateInterpolator soft = new DecelerateInterpolator(2f);
        homeLayer.animate().translationY(0).scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(animate ? 90 : 0)
                .setDuration(animate ? 380 : 0).setInterpolator(soft).start();
        captionBox.animate().alpha(1f).setStartDelay(0).setDuration(Motion.MEDIUM).start();
        clockBox.animate().alpha(1f).setStartDelay(0).setDuration(Motion.MEDIUM).start();
        wallLayer.animate().scaleX(1.04f).scaleY(1.04f).setStartDelay(0).setDuration(animate ? 600 : 0).setInterpolator(soft).start();
        appsLayer.animate().alpha(0f).translationY(u(40)).setStartDelay(0).setDuration(animate ? 280 : 0).setInterpolator(soft)
                .withEndAction(new Runnable() {
                    @Override public void run() { if (!appsOpen) { appsLayer.setVisibility(View.GONE); appsLayer.setTranslationY(0); } }
                }).start();
        if (dirtyRow) buildRow(null);
        if (focusBeforeApps != null && focusBeforeApps.isAttachedToWindow()) focusBeforeApps.requestFocus();
        else line.refocus();
        // la page qui s'efface ne peut plus prendre la sélection (un ▼ rapide y retombait, puis plus rien
        // n'était sélectionné quand elle disparaissait)
        appsLayer.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        wake();
    }

    void focusFirstApp() {
        View v = appsLayer.findViewWithTag("first");
        if (v != null) v.requestFocus();
    }

    /** Page Applications (rangées par catégorie, recherche) : voir AppsPage. */
    void buildApps(String focusKey) { appsPage.build(focusKey); }

    // ------------------------------------------------------------------ panneaux (verre)

    // briques des panneaux : voir GlassUi
    LinearLayout glassCard(float radiusPx) { return ui.glassCard(radiusPx); }
    LinearLayout menuCard(float top) { return ui.menuCard(top); }
    LinearLayout formCard(float top, boolean lastIsRow) { return ui.formCard(top, lastIsRow); }
    GradientDrawable fieldBackground() { return ui.fieldBackground(); }
    LinearLayout listRow(String label, final Value value, final View.OnClickListener click) { return ui.listRow(label, value, click); }
    LinearLayout iconRow(int glyphType, String label, Value value, View.OnClickListener click, final boolean danger) { return ui.iconRow(glyphType, label, value, click, danger); }
    LinearLayout menuHeader(android.graphics.drawable.Drawable art, boolean wide, String title, String sub) { return ui.menuHeader(art, wide, title, sub); }
    View menuDivider() { return ui.menuDivider(); }
    TextView section(String s) { return ui.section(s); }
    LinearLayout.LayoutParams rowLp() { return ui.rowLp(); }

    FrameLayout openOverlay(Runnable onClosed) {
        closeOverlay(false);
        focusBeforeOverlay = getCurrentFocus();
        onOverlayClosed = onClosed;
        h.removeCallbacks(idleRun);
        FrameLayout o = new FrameLayout(this);
        o.setClipChildren(false);
        View dim = new View(this);
        dim.setBackgroundColor(Palette.DIM);
        o.addView(dim, match());
        o.setAlpha(0f);
        root.addView(o, root.indexOfChild(notice), match());
        o.animate().alpha(1f).setDuration(Motion.FAST).start();
        growFrom(o, focusBeforeOverlay);
        homeLayer.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        appsLayer.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        // et tout le reste derrière (heure et pastille de la maison, légende…) : on n'agit que sur le panneau ouvert
        blockedBehind.clear();
        for (int i = 0; i < root.getChildCount(); i++) {
            View c = root.getChildAt(i);
            if (c == o || c == homeLayer || c == appsLayer || !(c instanceof ViewGroup)) continue;
            ViewGroup g = (ViewGroup) c;
            blockedBehind.put(g, g.getDescendantFocusability());
            g.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }
        overlay = o;
        return o;
    }

    /** Une nouvelle pour le fil du volet (nouvelle saison, Ma liste, maison, mise à jour) ; la cloche la compte. */
    void feed(String kind, String title, String text, String action) {
        long now = System.currentTimeMillis();
        prefs.setFeed(Feed.add(prefs.feed(), new Feed.Item(now, kind, title, text, action), now));
        if (notify != null) notify.updateBell();
    }

    /** Groupes de l'écran bloqués pendant qu'un panneau est ouvert, avec leur réglage d'avant. */
    private final java.util.Map<ViewGroup, Integer> blockedBehind = new java.util.HashMap<>();

    /** Centre (à l'écran) du bouton qui a ouvert le panneau ; le panneau y retourne en se fermant. */
    private float[] overlayOrigin;

    /**
     * Le panneau en verre (ajouté par l'appelant juste après) grandit depuis le bouton choisi :
     * il part petit, centré sur ce bouton, et s'installe à sa place en douceur.
     */
    private void growFrom(final FrameLayout o, View from) {
        overlayOrigin = null;
        if (from != null && from.isAttachedToWindow()) {
            int[] l = new int[2];
            from.getLocationOnScreen(l);
            overlayOrigin = new float[]{l[0] + from.getWidth() * from.getScaleX() / 2f, l[1] + from.getHeight() * from.getScaleY() / 2f};
        }
        final float[] origin = overlayOrigin;
        o.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                o.getViewTreeObserver().removeOnPreDrawListener(this);
                if (o.getChildCount() < 2) return true;
                View card = o.getChildAt(o.getChildCount() - 1);
                if (card.getWidth() == 0) return true;
                int[] c = new int[2];
                card.getLocationOnScreen(c);
                float px = card.getWidth() / 2f, py = card.getHeight() / 2f;
                if (origin != null) {
                    // pivot ramené dans le panneau, du côté du bouton
                    px = Math.max(0, Math.min(card.getWidth(), origin[0] - c[0]));
                    py = Math.max(0, Math.min(card.getHeight(), origin[1] - c[1]));
                }
                card.setPivotX(px);
                card.setPivotY(py);
                card.setScaleX(0.72f);
                card.setScaleY(0.72f);
                card.setAlpha(0f);
                card.animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(0).setDuration(340)
                        .setInterpolator(new DecelerateInterpolator(2.4f)).start();
                return true;
            }
        });
    }

    void closeOverlay(boolean animate) {
        if (overlay == null) return;
        final FrameLayout o = overlay;
        overlay = null;
        for (java.util.Map.Entry<ViewGroup, Integer> b : blockedBehind.entrySet()) b.getKey().setDescendantFocusability(b.getValue());
        blockedBehind.clear();
        // le panneau qui s'efface ne peut plus prendre la sélection pendant son fondu
        o.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (appsOpen) appsLayer.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (!appsOpen) homeLayer.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        Runnable cb = onOverlayClosed;
        onOverlayClosed = null;
        if (cb != null) cb.run();
        String key = focusBeforeOverlay instanceof Tile && ((Tile) focusBeforeOverlay).tag instanceof AppRepo.App
                ? ((AppRepo.App) ((Tile) focusBeforeOverlay).tag).key : null;
        boolean rebuilt = false;
        if (dirtyRow) { buildRow(appsOpen ? null : key); rebuilt = !appsOpen; }
        if (dirtyApps && appsOpen) { buildApps(key); rebuilt = true; }
        // la sélection revient sur ce qui a ouvert le panneau (un bouton rond, une vignette) : après une
        // reconstruction des rangées aussi, tant qu'il est encore à l'écran (Réglages, Maison…)
        if (focusBeforeOverlay != null && focusBeforeOverlay.isAttachedToWindow() && !isInside(focusBeforeOverlay, o))
            focusBeforeOverlay.requestFocus();
        else if (!rebuilt) { if (appsOpen) focusFirstApp(); else line.refocus(); }
        if (animate) {
            // le panneau rapetisse vers son bouton en s'effaçant
            if (o.getChildCount() >= 2) {
                View card = o.getChildAt(o.getChildCount() - 1);
                card.animate().scaleX(0.86f).scaleY(0.86f).setStartDelay(0).setDuration(Motion.FAST)
                        .setInterpolator(new android.view.animation.AccelerateInterpolator(1.4f)).start();
            }
            o.animate().alpha(0f).setDuration(Motion.FAST).withEndAction(new Runnable() {
                @Override public void run() { root.removeView(o); }
            }).start();
        } else {
            root.removeView(o);
        }
        wake();
        if (reloadAfterOverlay && overlay == null) {
            reloadAfterOverlay = false;
            h.postDelayed(new Runnable() { @Override public void run() { if (!isFinishing() && overlay == null) recreate(); else reloadAfterOverlay = true; } }, 400);
        }
    }

    interface Value { String get(); }

    /** Rafraîchit toutes les valeurs affichées d'un panneau (un réglage peut en influencer un autre). */
    final List<Runnable> rowRefreshers = new ArrayList<>();

    // ------------------------------------------------------------------ appui long sur une appli

    void openAppMenu(Tile t, boolean fromHome) { AppMenu.open(this, t, fromHome); }

    // ------------------------------------------------------------------ téléphone (voir PhoneBridge)

    /** Écran éteint (veille de la TV) : le téléphone est déconnecté. */
    /** TV rallumée : « Qui regarde ? » au retour de Lumen à l'écran (s'il y a plusieurs profils). */
    private final BroadcastReceiver screenOn = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            WhoPage.tvWoke(MainActivity.this);
            WhoPage.tryShow(MainActivity.this);
        }
    };

    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { phone.disconnect(); SyncLink.stopAll(c); WhoPage.tvSlept(prefs); }
    };

}
