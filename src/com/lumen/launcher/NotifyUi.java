// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.app.PendingIntent;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Notifications des applis sur l'accueil : une petite carte de verre à gauche de l'écran quand une
 * appli annonce quelque chose (nouvelle sortie, nouvel épisode, message), puis le bouton cloche
 * qui garde les dernières et les rouvre dans leur appli. Rien dans un profil enfant ; une appli
 * verrouillée par code ne montre que son nom.
 */
final class NotifyUi implements NotifyService.Listener {
    private final MainActivity a;
    private LinearLayout card;
    private ImageView icon;
    private TextView app, title, text;
    private NotifyService.Item current;
    private final Runnable hide = new Runnable() { @Override public void run() { hideCard(); } };

    NotifyUi(MainActivity a) { this.a = a; }

    /** Notifications activées et permises dans ce profil. */
    boolean on() { return a.prefs.notifyOn() && !a.prefs.isKidProfile(); }

    // ------------------------------------------------------------------ arrivée d'une notification

    @Override public void onNotify(NotifyService.Item item, boolean fresh) {
        updateBell();
        if (item == null) {
            // retirée par son appli : la carte en cours s'efface aussi
            if (current != null && !contains(current.key)) hideCard();
            return;
        }
        a.prefs.addNotifySeen(item.pkg);
        if (!fresh || !on() || a.prefs.notifyMuted().contains(item.pkg)) return;
        if (!a.resumedNow || a.ambiance != null || (a.ambient != null && a.ambient.nightShown())) return; // pas pendant une ambiance ni la nuit
        showCard(item);
    }

    private static boolean contains(String key) {
        for (NotifyService.Item i : NotifyService.items()) if (i.key.equals(key)) return true;
        return false;
    }

    /** Une appli verrouillée par code : on dit seulement qu'elle a une notification. */
    private boolean locked(String pkg) {
        if (!a.prefs.hasPin()) return false;
        for (AppRepo.App ap : a.repo.all()) if (pkg.equals(ap.pkg) && a.prefs.isLocked(ap.key)) return true;
        return false;
    }

    /**
     * Petite carte de verre à gauche, sous le nom du fond : discrète, alignée sur la légende. L'icône
     * est posée dans le coin haut gauche, à NOTE_PAD des bords : son arrondi suit celui de la carte.
     */
    private void build() {
        card = a.glassCard(Radius.NOTE);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.TOP);
        int pad = a.u(Radius.NOTE_PAD);
        card.setPadding(pad, pad, a.u(Radius.NOTE_PAD + 8), pad);
        card.setAlpha(0f);
        card.setVisibility(View.GONE);
        icon = new ImageView(a);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), a.u(Radius.NOTE_ICON)); }
        });
        icon.setClipToOutline(true);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(a.u(56), a.u(56));
        il.rightMargin = a.u(18);
        card.addView(icon, il);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        app = a.text(16, "sans-serif-medium", Palette.TEXT_3);
        app.setLetterSpacing(0.08f);
        app.setSingleLine(true);
        app.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(app);
        title = a.text(25, "sans-serif-medium", Palette.TEXT);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = a.u(6);
        col.addView(title, tl);
        text = a.text(20, "sans-serif", Palette.TEXT_2);
        text.setMaxLines(2);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setLineSpacing(0, 1.12f);
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        xl.topMargin = a.u(4);
        col.addView(text, xl);
        card.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        card.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); // TalkBack la lit à son arrivée
        // à gauche, alignée sur le nom du fond et le bandeau d'accueil, juste dessous
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(a.u(580), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        cl.leftMargin = a.u(112);
        cl.topMargin = a.u(214);
        a.root.addView(card, cl);
    }

    private void showCard(NotifyService.Item item) {
        if (card == null) build();
        current = item;
        boolean hidden = locked(item.pkg);
        String appName = Install.label(a, item.pkg);
        app.setText((appName + " · " + NotifyPolicy.ago(item.when, System.currentTimeMillis(), L.french())).toUpperCase(java.util.Locale.FRANCE));
        title.setText(hidden ? L.t("Nouvelle notification") : (item.title.isEmpty() ? appName : item.title));
        text.setText(hidden ? L.t("Appli verrouillée par code") : item.text);
        text.setVisibility(text.getText().length() == 0 ? View.GONE : View.VISIBLE);
        Drawable d = null;
        try { d = a.getPackageManager().getApplicationIcon(item.pkg); } catch (Exception ignored) { }
        icon.setImageDrawable(d);
        icon.setVisibility(d == null ? View.GONE : View.VISIBLE);
        card.setContentDescription(appName + ". " + title.getText() + ". " + text.getText());
        card.bringToFront(); // au-dessus des panneaux ouverts et du mode veille
        card.setVisibility(View.VISIBLE);
        card.animate().cancel();
        if (card.getAlpha() < 0.05f) card.setTranslationX(-a.u(28)); // glisse depuis la gauche
        card.animate().alpha(1f).translationX(0).setDuration(Motion.MEDIUM).setInterpolator(Motion.EASE).start();
        Sounds.get(a).tock();
        a.h.removeCallbacks(hide);
        a.h.postDelayed(hide, NotifyPolicy.displayMs(a.prefs.notifySeconds(), item.title, item.text));
    }

    /** Exemple (Réglages › Notifications › Essayer) : la carte telle qu'elle apparaîtra. */
    void sample() {
        showCard(new NotifyService.Item("lumen-essai", a.getPackageName(), L.t("Nouvelle saison disponible"),
                L.t("Exemple : c'est ainsi qu'une appli annonce une nouvelle sortie sur l'accueil."), System.currentTimeMillis(), null));
    }

    void hideCard() {
        a.h.removeCallbacks(hide);
        current = null;
        if (card == null || card.getVisibility() != View.VISIBLE) return;
        card.animate().cancel();
        card.animate().alpha(0f).translationX(-a.u(20)).setDuration(Motion.MEDIUM).setInterpolator(Motion.EASE).withEndAction(new Runnable() {
            @Override public void run() { if (current == null) card.setVisibility(View.GONE); }
        }).start();
    }

    /** La carte est à l'écran (Retour l'efface sans rien faire d'autre). */
    boolean visible() { return current != null; }

    // ------------------------------------------------------------------ bouton cloche et liste

    /** Bouton cloche de l'accueil : son nom donne le nombre ; il n'apparaît que si des notifications attendent. */
    void updateBell() {
        Tile b = a.bellButton;
        if (b == null) return;
        int n = pending();
        b.setGlyph(Glyph.BELL, n == 1 ? L.t("1 notification") : n + L.t(" notifications"));
        a.updateButtons();
    }

    /** Notifications qui attendent sous la cloche (0 si elles sont coupées ou dans un profil enfant). */
    int pending() { return (on() ? visibleCount() : 0) + Feed.unread(a.prefs.feed(), a.prefs.feedSeen(), System.currentTimeMillis()); }

    private int visibleCount() {
        int n = 0;
        java.util.Set<String> muted = a.prefs.notifyMuted();
        for (NotifyService.Item i : NotifyService.items()) if (!muted.contains(i.pkg)) n++;
        return n;
    }

    // ------------------------------------------------------------------ volet des notifications

    private boolean shadeOpen;

    /** Le volet a quelque chose à montrer : des notifications permises, la météo d'une ville, ou les raccourcis (hors profil enfant). */
    boolean shadeUseful() { return on() || a.weather.hasCity() || !a.prefs.isKidProfile(); }

    /** Le volet est ouvert (▼ le referme quand rien n'est plus bas). */
    boolean shadeOpen() { return shadeOpen && a.overlay != null; }

    /**
     * Le volet, centre de contrôle du moment (▲ depuis les boutons ronds, ou la cloche) : en tête la
     * date et la météo en une ligne ; puis « Maintenant » (Reprendre, Ce soir pour toi, le fil de
     * Lumen, les notifications des applis), la maison (scènes, température, lumières) et les
     * réglages rapides. L'ordre suit l'heure : le matin la météo d'abord, le soir « Ce soir » et la
     * maison, tard la minuterie. ◀ ▶ dans une rangée, ▲ ▼ d'une rangée à l'autre, OK ouvre.
     */
    void openShade() {
        hideCard();
        final FrameLayout o = a.openOverlay(new Runnable() { @Override public void run() { shadeOpen = false; updateBell(); } });
        shadeOpen = true;
        a.prefs.setFeedSeen(System.currentTimeMillis()); // le fil est lu : la cloche ne le compte plus
        final boolean kid = a.prefs.isKidProfile();
        java.util.Calendar cal = java.util.Calendar.getInstance();
        final String moment = Feed.moment(cal.get(java.util.Calendar.HOUR_OF_DAY));
        LinearLayout band = a.glassCard(Radius.CARD);
        band.setOrientation(LinearLayout.VERTICAL);
        int pad = a.u(Radius.PAD);
        band.setPadding(pad, a.u(Radius.PAD + 6), pad, pad);

        // en-tête : la date, la météo en une ligne (OK : le détail), et le geste pour refermer
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(a.u(16), 0, a.u(16), a.u(10));
        TextView title = a.text(32, "sans-serif-light", Palette.TEXT);
        title.setText(DateLine.format(cal, L.lang()));
        head.addView(title);
        final LinearLayout now = new LinearLayout(a); // rangée « Maintenant » (la météo détaillée s'y ajoute)
        final View[] wxCard = new View[1];
        View wxPill = null;
        if (a.weather.hasCity()) {
            final TextView wl = a.text(21, "sans-serif-medium", Palette.TEXT_2);
            wl.setText(a.weather.city());
            wxPill = headPill(head, wl, new Runnable() {
                @Override public void run() {
                    // le détail (prochains jours) en tête de « Maintenant », ou retiré
                    if (wxCard[0] != null && wxCard[0].getParent() == now) { now.removeView(wxCard[0]); wxCard[0] = null; return; }
                    View c = weatherCell();
                    if (c == null) return;
                    wxCard[0] = c;
                    now.addView(c, 0, cellLp(now));
                    if (now.getChildCount() > 1) ((LinearLayout.LayoutParams) now.getChildAt(1).getLayoutParams()).leftMargin = a.u(Radius.ROW_GAP * 2);
                    c.requestFocus();
                }
            });
            a.weather.forecast(new Weather.ForecastCallback() {
                @Override public void onForecast(Forecast f) {
                    if (f == null) return;
                    String t = Forecast.degrees(f.temp) + "  ·  " + L.t(Forecast.describe(f.code));
                    if (f.max.length > 1) t += "  ·  " + L.t("demain ") + Forecast.degrees(f.max[1]);
                    wl.setText(t);
                }
            });
        }
        head.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView how = a.text(19, "sans-serif", Palette.TEXT_3);
        how.setText(L.t("OK pour ouvrir · Retour pour fermer"));
        head.addView(how);
        band.addView(head);

        // ---- Maintenant : selon l'heure
        now.setOrientation(LinearLayout.HORIZONTAL);
        View first = null;
        if ("matin".equals(moment)) {
            View w = weatherCell();
            if (w != null) { wxCard[0] = w; now.addView(w, cellLp(now)); first = w; }
        }
        View resume = resumeCell();
        View tonight = kid || a.prefs.tmdbKey().isEmpty() ? null : tonightCell();
        if ("soir".equals(moment) || "nuit".equals(moment)) {
            if (tonight != null) { now.addView(tonight, cellLp(now)); if (first == null) first = tonight; }
            if (resume != null) { now.addView(resume, cellLp(now)); if (first == null) first = resume; }
        } else {
            if (resume != null) { now.addView(resume, cellLp(now)); if (first == null) first = resume; }
            if (tonight != null) { now.addView(tonight, cellLp(now)); if (first == null) first = tonight; }
        }
        if (tonight != null) now.addView(cell(null, L.t("Ciné-Match"), L.t("Pas d'idée ?"), L.t("Un titre à la fois : ◀ non, ▶ oui"), a.u(300),
                new View.OnClickListener() { @Override public void onClick(View v) { a.closeOverlay(false); SwipePanel.open(a); } }), cellLp(now));
        // pour un enfant : le temps d'écran qui reste aujourd'hui
        if (kid && a.timers != null) {
            int limit = a.prefs.screenLimitOf(a.prefs.activeProfile());
            if (limit > 0) {
                int left = ScreenTime.left(limit, a.timers.usedToday(a.prefs.activeProfile()));
                View c = cell(null, L.t("Temps d'écran"), left > 0 ? L.t("Il reste ") + ScreenTime.label(left) : L.t("C'est fini pour aujourd'hui"), "", a.u(360), null);
                now.addView(c, cellLp(now));
                if (first == null) first = c;
            }
        }
        // le fil de Lumen : ce qu'il a remarqué pour toi
        final List<Feed.Item> feed = Feed.parse(a.prefs.feed(), System.currentTimeMillis());
        for (final Feed.Item it : feed) {
            View c = cell(null, feedKind(it.kind) + " · " + NotifyPolicy.ago(it.when, System.currentTimeMillis(), L.french()), it.title, it.text, a.u(440),
                    new View.OnClickListener() { @Override public void onClick(View v) { a.closeOverlay(false); feedAction(it); } });
            now.addView(c, cellLp(now));
            if (first == null) first = c;
        }
        // les notifications des applis (quand il y en a : sur une TV, c'est rare)
        final List<NotifyService.Item> items = visibleItems();
        for (final NotifyService.Item it : items) {
            boolean hidden = locked(it.pkg);
            String appName = Install.label(a, it.pkg);
            Drawable d = null;
            try { d = a.getPackageManager().getApplicationIcon(it.pkg); } catch (Exception ignored) { }
            View c = cell(d, appName + " · " + NotifyPolicy.ago(it.when, System.currentTimeMillis(), L.french()),
                    hidden ? L.t("Nouvelle notification") : (it.title.isEmpty() ? appName : it.title),
                    hidden ? L.t("Appli verrouillée par code") : it.text, a.u(440), new View.OnClickListener() {
                        @Override public void onClick(View v) { a.closeOverlay(false); open(it); }
                    });
            now.addView(c, cellLp(now));
            if (first == null) first = c;
        }
        // l'accès aux notifications manque : il sert aussi à reconnaître ce que tu regardes (Ciné-Match)
        if (on() && !NotifyService.granted(a)) {
            View c = cell(null, L.t("Notifications"), L.t("Autoriser l'accès"), L.t("OK : autoriser Lumen à lire les notifications"), a.u(420),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            a.closeOverlay(false);
                            SettingsPanel.reopenPage = SettingsPanel.NOTIFS;
                            SettingsPanel.openSettings(a);
                        }
                    });
            now.addView(c, cellLp(now));
            if (first == null) first = c;
        }
        if (!items.isEmpty() || !feed.isEmpty()) {
            now.addView(cell(null, "", L.t("Tout effacer"), L.t("Nouvelles et notifications"), a.u(260), new View.OnClickListener() {
                @Override public void onClick(View v) { NotifyService.forgetAll(); a.prefs.setFeed(""); a.closeOverlay(true); }
            }), cellLp(now));
        }
        boolean house = !kid && a.prefs.haConfigured();
        if (house && ("soir".equals(moment) || "nuit".equals(moment))) houseRow(band); // le soir : la maison d'abord
        if (now.getChildCount() > 0) {
            band.addView(sectionLabel(L.t("Maintenant")));
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(a);
            hs.setHorizontalScrollBarEnabled(false);
            hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
            hs.setClipToPadding(false);
            hs.addView(now);
            band.addView(hs, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        if (house && !("soir".equals(moment) || "nuit".equals(moment))) houseRow(band);
        View firstQuick = quickSettings(band, "nuit".equals(moment));

        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        bl.leftMargin = bl.rightMargin = a.u(48);
        bl.topMargin = a.u(36);
        o.addView(band, bl);
        if ("nuit".equals(moment) && firstQuick != null) first = firstQuick; // tard : la minuterie d'abord
        if (first == null) first = firstQuick;
        if (first == null) first = wxPill;
        if (first != null) first.requestFocus();
    }

    private TextView sectionLabel(String text) {
        TextView label = a.text(15, "sans-serif-medium", Palette.TEXT_3);
        label.setLetterSpacing(0.08f);
        label.setText(text.toUpperCase(java.util.Locale.FRANCE));
        label.setPadding(a.u(16), a.u(22), 0, a.u(12));
        return label;
    }

    /** Pastille de l'en-tête (la météo) : sélectionnable, OK lance l'action sans fermer le volet. */
    private View headPill(LinearLayout head, final TextView label, final Runnable action) {
        final GlassUi.Row c = new GlassUi.Row(a);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setFocusable(true);
        c.setClickable(true);
        c.setSoundEffectsEnabled(false);
        c.setPadding(a.u(18), a.u(8), a.u(20), a.u(9));
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.PILL));
        c.setBackground(bg);
        label.setSingleLine(true);
        c.addView(label);
        c.follow(new GlassUi.Row.Tint() {
            @Override public void at(float k) {
                bg.setColor(Palette.mix(0x14FFFFFF, Palette.SELECTED, k));
                label.setTextColor(Palette.mix(Palette.TEXT_2, Palette.ON_SELECTED, k));
            }
        });
        c.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) { if (f) Sounds.get(a).tick(); c.select(f); }
        });
        c.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Sounds.get(a).tock(); action.run(); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = a.u(20);
        head.addView(c, lp);
        return c;
    }

    // ------------------------------------------------------------------ Maintenant : reprendre, ce soir, fil

    private String feedKind(String kind) {
        switch (kind) {
            case Feed.SEASON: return L.t("Nouvelle saison");
            case Feed.LIST: return L.t("Ma liste");
            case Feed.HOUSE: return L.t("Maison");
            case Feed.UPDATE: return L.t("Lumen");
            default: return L.t("Lumen");
        }
    }

    private void feedAction(Feed.Item it) {
        String act = it.action;
        if (act.startsWith("reco:")) {
            String[] p = act.substring(5).split(":");
            if (p.length == 2 && p[0].matches("movie|tv") && p[1].matches("[0-9]{1,10}")) {
                Tmdb.Title t = new Tmdb.Title();
                t.type = p[0];
                t.id = p[1];
                t.name = it.title;
                t.year = "";
                t.overview = "";
                t.backdrop = "";
                t.poster = "";
                RecoPanel.openTitle(a, t);
                return;
            }
        }
        if ("home".equals(act) && a.prefs.haConfigured()) { HomePanel.open(a); return; }
        if ("notes".equals(act)) { SettingsPanel.reopenPage = SettingsPanel.MAJ; SettingsPanel.openSettings(a); return; }
    }

    /** « Reprendre » : le dernier épisode ou film en cours (rangée Reprendre de la TV), OK le relance. */
    private View resumeCell() {
        if (a.shelf == null) return null;
        final WatchNext.Entry e = a.shelf.latest();
        if (e == null || e.title == null || e.title.isEmpty()) return null;
        final AppRepo.App app = a.repo.findByPackage(e.pkg);
        if (app == null || !a.prefs.appAllowed(app.key)) return null;
        Drawable icon = app.icon(a.getPackageManager());
        String body = e.subtitle == null || e.subtitle.isEmpty() ? (e.remaining == null ? "" : e.remaining) : e.subtitle + (e.remaining == null || e.remaining.isEmpty() ? "" : "  ·  " + e.remaining);
        return cell(icon, L.t("Reprendre") + " · " + app.label, e.title, body, a.u(480), new View.OnClickListener() {
            @Override public void onClick(View v) {
                a.closeOverlay(false);
                a.whenUnlocked(app, new Runnable() {
                    @Override public void run() {
                        a.prefs.addRecent(app.key);
                        android.content.Intent i = WatchNext.intentFor(e);
                        try {
                            if (i == null) throw new IllegalStateException();
                            a.startActivity(i);
                        } catch (Exception ex) {
                            a.launch(app);
                        }
                    }
                });
            }
        });
    }

    /** Le conseil du soir, gardé 45 min (pas de recherche à chaque ouverture du volet). */
    private static Tmdb.Title tonight;
    private static String tonightWhy = "";
    private static long tonightAt;
    private static int tonightProfile = -1;

    /** « Ce soir pour toi » : le titre que Lumen te conseille le plus en ce moment, sur tes applis. */
    private View tonightCell() {
        final GlassUi.Row c = new GlassUi.Row(a);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setFocusable(true);
        c.setClickable(true);
        c.setSoundEffectsEnabled(false);
        int pad = a.u(Radius.NOTE_PAD);
        c.setPadding(pad, pad, pad, pad);
        c.setMinimumWidth(a.u(560));
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.ROW));
        c.setBackground(bg);
        final ImageView poster = new ImageView(a);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setBackgroundColor(0x22FFFFFF);
        final float r = a.u(Radius.inner(Radius.ROW, Radius.NOTE_PAD));
        poster.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline ol) { ol.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); }
        });
        poster.setClipToOutline(true);
        c.addView(poster, new LinearLayout.LayoutParams(a.u(76), a.u(114)));
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        final TextView m = a.text(15, "sans-serif-medium", 0xFFFFB3C6);
        m.setLetterSpacing(0.08f);
        m.setText(L.t("Ce soir pour toi").toUpperCase(java.util.Locale.FRANCE));
        col.addView(m);
        final TextView t = a.text(23, "sans-serif-medium", Palette.TEXT);
        t.setText(L.t("Je cherche…"));
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setMaxWidth(a.u(400));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = a.u(6);
        col.addView(t, tl);
        final TextView b = a.text(19, "sans-serif", Palette.TEXT_2);
        b.setMaxLines(2);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setMaxWidth(a.u(400));
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        xl.topMargin = a.u(4);
        col.addView(b, xl);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.leftMargin = a.u(18);
        c.addView(col, cl);
        c.follow(new GlassUi.Row.Tint() {
            @Override public void at(float k) {
                bg.setColor(Palette.mix(0x14FFFFFF, Palette.SELECTED, k));
                t.setTextColor(Palette.mix(Palette.TEXT, Palette.ON_SELECTED, k));
                b.setTextColor(Palette.mix(Palette.TEXT_2, Palette.ON_SELECTED_2, k));
                m.setTextColor(Palette.mix(0xFFFFB3C6, Palette.ON_SELECTED_2, k));
            }
        });
        c.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) { if (f) Sounds.get(a).tick(); c.select(f); }
        });
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Sounds.get(a).tock();
                if (tonight == null) return;
                a.closeOverlay(false);
                RecoPanel.openTitle(a, tonight);
            }
        });
        final Runnable fill = new Runnable() {
            @Override public void run() {
                if (tonight == null) { t.setText(L.t("Rien de neuf pour l'instant")); b.setText(L.t("Ciné-Match t'aide à trouver")); return; }
                t.setText(tonight.name);
                b.setText(!tonightWhy.isEmpty() ? L.t("Parce que tu aimes : ") + tonightWhy : RecoPanel.metaShort(tonight) + (tonight.provider != null ? "  ·  " + tonight.provider[2] : ""));
                final Tmdb.Title tt = tonight;
                new Thread(new Runnable() {
                    @Override public void run() {
                        final android.graphics.Bitmap bm = Tmdb.poster(tt.poster, 185);
                        if (bm != null) a.h.post(new Runnable() { @Override public void run() { poster.setImageBitmap(bm); } });
                    }
                }, "lumen-tonight-img").start();
            }
        };
        int profile = a.prefs.activeProfile();
        if (tonight != null && profile == tonightProfile && System.currentTimeMillis() - tonightAt < 45 * 60_000L) fill.run();
        else findTonight(profile, fill);
        return c;
    }

    private void findTonight(final int profile, final Runnable done) {
        final String key = a.prefs.tmdbKey();
        final TasteModel model = a.prefs.taste();
        final java.util.Set<String> away = new java.util.HashSet<>(a.prefs.recoSet("seen"));
        away.addAll(a.prefs.recoSet("nope"));
        away.addAll(a.prefs.recoSet("swiped"));
        final List<String> seeds = new java.util.ArrayList<>(a.prefs.recoSet("likes"));
        java.util.Collections.reverse(seeds);
        final java.util.Set<String> have = RecoPanel.visiblePackages(a);
        final List<String[]> mine = TmdbPolicy.installed(have);
        final String ctx = RecoPanel.now();
        new Thread(new Runnable() {
            @Override public void run() {
                Tmdb.Title best = null;
                String why = "";
                try {
                    List<Tmdb.Title> got = new java.util.ArrayList<>();
                    if (!seeds.isEmpty()) got.addAll(Tmdb.forYou(key, seeds, "", away));
                    if (!mine.isEmpty()) got.addAll(Tmdb.discoverMine(key, "", Tmdb.POPULAR, mine));
                    double top = -1e9;
                    for (Tmdb.Title t : got) {
                        if (away.contains(t.type + ":" + t.id) || t.poster.isEmpty()) continue;
                        double sc = model.score(TasteModel.withContext(Tmdb.traits(null, t, false, t.provider != null), ctx));
                        if (sc > top) { top = sc; best = t; }
                    }
                    if (best != null) {
                        if (best.provider == null) for (String[] p : Tmdb.providersOf(key, best)) if (have.contains(p[0])) { best.provider = p; break; }
                        TasteModel.Traits tr = Tmdb.traits(key, best, true, best.provider != null);
                        why = Tmdb.labels(model.reasons(tr, 2), tr.names);
                    }
                } catch (Exception ignored) { }
                final Tmdb.Title pick = best;
                final String w = why;
                a.h.post(new Runnable() {
                    @Override public void run() {
                        tonight = pick;
                        tonightWhy = w;
                        tonightAt = System.currentTimeMillis();
                        tonightProfile = profile;
                        done.run();
                    }
                });
            }
        }, "lumen-tonight").start();
    }

    // ------------------------------------------------------------------ maison du volet

    /** La maison en un coup d'œil : température et lumières (OK : la page Maison), puis les scènes. */
    private void houseRow(final LinearLayout band) {
        band.addView(sectionLabel(L.t("Maison")));
        final LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        CharSequence sum = a.houseSummaryText != null ? a.houseSummaryText.getText() : "";
        chip(row, Glyph.HOME, sum == null || sum.length() == 0 ? L.t("Maison") : sum.toString(), new Runnable() {
            @Override public void run() { HomePanel.open(a); }
        });
        final String url = a.prefs.haUrl(), token = a.prefs.haToken();
        List<HomeAssistant.Entity> all = HaStates.cached();
        if (all != null) addScenes(row, all, url, token);
        else HaStates.refresh(url, token, new Runnable() {
            @Override public void run() {
                a.h.post(new Runnable() { // la maison répond hors du fil de l'écran
                    @Override public void run() {
                        List<HomeAssistant.Entity> l = HaStates.cached();
                        if (l != null && row.isAttachedToWindow()) addScenes(row, l, url, token);
                    }
                });
            }
        });
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hs.addView(row);
        band.addView(hs, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** 4 scènes au plus (épinglées d'abord), et « Tout éteindre » s'il y a des lumières. Elles s'appliquent sans fermer le volet. */
    private void addScenes(LinearLayout row, List<HomeAssistant.Entity> all, final String url, final String token) {
        List<HomeAssistant.Entity> shown = HomeAssistant.shown(all, a.prefs.haPinned(), 40);
        int n = 0;
        boolean lights = false;
        for (HomeAssistant.Entity e : all) if ("light".equals(e.domain)) lights = true;
        for (final HomeAssistant.Entity e : shown) {
            if (!e.trigger() || n >= 4) continue;
            n++;
            stay(row, Glyph.SPARK, e.name, new Runnable() {
                @Override public void run() { haCall(url, token, java.util.Collections.singletonList(e), e.name, "scene".equals(e.domain) ? e.id : null); }
            });
        }
        if (lights) {
            final List<HomeAssistant.Entity> on = new java.util.ArrayList<>();
            for (HomeAssistant.Entity e : all) if ("light".equals(e.domain)) on.add(e);
            stay(row, Glyph.BULB, L.t("Tout éteindre"), new Runnable() {
                @Override public void run() { haOff(url, token, on); }
            });
        }
    }

    private void haCall(final String url, final String token, final List<HomeAssistant.Entity> es, final String label, final String sceneId) {
        if (sceneId != null) a.prefs.setHaLastScene(sceneId);
        new Thread(new Runnable() {
            @Override public void run() {
                String err = null;
                try { for (HomeAssistant.Entity e : es) HomeAssistant.call(url, token, e); } catch (Exception ex) { err = HomeAssistant.human(ex); }
                final String m = err == null ? label : err;
                a.h.post(new Runnable() { @Override public void run() { a.showNotice(m); HaStates.invalidate(); } });
            }
        }, "lumen-ha-shade").start();
    }

    private void haOff(final String url, final String token, final List<HomeAssistant.Entity> lights) {
        new Thread(new Runnable() {
            @Override public void run() {
                String err = null;
                try { HomeAssistant.post(url, token, HomeAssistant.lightsOffRequest(null)); } catch (Exception ex) { err = HomeAssistant.human(ex); }
                final String m = err == null ? L.t("Toutes les lumières s'éteignent") : err;
                a.h.post(new Runnable() { @Override public void run() { a.showNotice(m); HaStates.invalidate(); } });
            }
        }, "lumen-ha-off").start();
    }

    // ------------------------------------------------------------------ réglages rapides

    /**
     * Réglages rapides, avec leur état : minuterie de veille, ambiances, qui regarde, sons, Paramètres
     * de la TV, entrées. Tard le soir, la minuterie vient en premier. Profil enfant : minuterie et ambiances.
     */
    private View quickSettings(LinearLayout band, boolean night) {
        final boolean kid = a.prefs.isKidProfile();
        band.addView(sectionLabel(L.t("Réglages rapides")));
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        int sl = a.timers == null ? 0 : a.timers.sleepLeft();
        View timer = chip(row, Glyph.MOON, sl > 0 ? L.t("Veille dans ") + ScreenTime.label(sl) : night ? L.t("Minuterie de veille") : L.t("Minuterie"), new Runnable() {
            @Override public void run() { a.timers.openSleepPanel(); }
        });
        chip(row, Glyph.IMAGE, L.t("Ambiances"), new Runnable() { @Override public void run() { a.openAmbiance(); } });
        if (!kid && a.prefs.hasProfiles()) chip(row, Glyph.PERSON, a.prefs.activeProfileName().isEmpty() ? L.t("Qui regarde ?") : a.prefs.activeProfileName() + " · " + L.t("changer"), new Runnable() {
            @Override public void run() { WhoPage.show(a, true); }
        });
        if (!kid) {
            chip(row, a.prefs.sounds() ? Glyph.SOUND : Glyph.SOUND_OFF, a.prefs.sounds() ? L.t("Sons activés") : L.t("Sons coupés"), new Runnable() {
                @Override public void run() { a.toggleSounds(); }
            });
            chip(row, Glyph.GEAR, L.t("Paramètres de la TV"), new Runnable() { @Override public void run() { TvQuickPanel.openAndroidSettings(a); } });
            if (!InputsPanel.inputs(a).isEmpty()) chip(row, Glyph.INPUT, L.t("Entrées"), new Runnable() { @Override public void run() { InputsPanel.openInputs(a); } });
        }
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hs.addView(row);
        band.addView(hs, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return timer;
    }

    /** Comme chip, mais le volet reste ouvert (scènes de la maison : on voit le résultat, on enchaîne). */
    private View stay(LinearLayout row, int glyph, String name, final Runnable action) {
        View c = chip(row, glyph, name, null);
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Sounds.get(a).tock(); Ripple.play(a, v); action.run(); }
        });
        return c;
    }

    /** Pastille de raccourci : pictogramme et nom ; OK ferme le volet puis lance l'action. */
    private View chip(LinearLayout row, int glyph, String name, final Runnable action) {
        final GlassUi.Row c = new GlassUi.Row(a);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setFocusable(true);
        c.setClickable(true);
        c.setSoundEffectsEnabled(false);
        c.setPadding(a.u(22), a.u(14), a.u(26), a.u(14));
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.ROW));
        c.setBackground(bg);
        final Glyph g = new Glyph(glyph, Palette.TEXT);
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(a.u(30), a.u(30));
        gl.rightMargin = a.u(12);
        c.addView(glyphView(g), gl);
        final TextView t = a.text(20, "sans-serif-medium", Palette.TEXT);
        t.setText(name);
        t.setSingleLine(true);
        c.addView(t);
        c.setContentDescription(name);
        c.follow(new GlassUi.Row.Tint() {
            @Override public void at(float k) {
                bg.setColor(Palette.mix(0x14FFFFFF, Palette.SELECTED, k));
                t.setTextColor(Palette.mix(Palette.TEXT, Palette.ON_SELECTED, k));
                g.setColor(Palette.mix(Palette.TEXT, Palette.ON_SELECTED, k));
            }
        });
        c.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) { if (f) Sounds.get(a).tick(); c.select(f); }
        });
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Sounds.get(a).tock();
                a.closeOverlay(false);
                if (action != null) action.run();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (row.getChildCount() > 0) lp.leftMargin = a.u(Radius.ROW_GAP * 2);
        row.addView(c, lp);
        return c;
    }

    // ------------------------------------------------------------------ météo du volet

    /** Texte qui passe du blanc au sombre quand sa carte est sélectionnée. */
    private static void tint(GlassUi.Row c, final TextView t, final int rest, final int selected) {
        c.follow(new GlassUi.Row.Tint() { @Override public void at(float k) { t.setTextColor(Palette.mix(rest, selected, k)); } });
    }

    private static void tint(GlassUi.Row c, final Glyph g) {
        c.follow(new GlassUi.Row.Tint() { @Override public void at(float k) { g.setColor(Palette.mix(Palette.TEXT, Palette.ON_SELECTED, k)); } });
    }

    static int glyphFor(int code) {
        switch (Forecast.kind(code)) {
            case Forecast.CLEAR: return Glyph.SUN;
            case Forecast.PARTLY: return Glyph.PARTLY;
            case Forecast.FOG: return Glyph.FOG;
            case Forecast.RAIN: return Glyph.RAIN;
            case Forecast.SNOW: return Glyph.SNOW;
            case Forecast.STORM: return Glyph.STORM;
            default: return Glyph.CLOUD;
        }
    }

    private ImageView glyphView(Glyph g) {
        ImageView iv = new ImageView(a);
        iv.setImageDrawable(g);
        return iv;
    }

    /**
     * Météo du volet, dans le style des cartes de notification : grand pictogramme au trait et
     * température, le ciel et les extrêmes du jour, puis les trois jours suivants et le soleil
     * (lever, coucher, calculés sur la TV). Sans ville : OK pour en choisir une. Remplie depuis le
     * cache tout de suite, puis mise à jour si une prévision plus fraîche arrive.
     */
    private View weatherCell() {
        if (!a.weather.hasCity()) {
            if (a.prefs.isKidProfile()) return null;
            return cell(null, L.t("Météo"), L.t("Choisir une ville"), L.t("OK : la météo et les prochains jours s'afficheront ici"), a.u(440),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { a.closeOverlay(false); CityPanel.openCityInput(a); }
                    });
        }
        final GlassUi.Row c = new GlassUi.Row(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setFocusable(true);
        c.setClickable(true);
        c.setSoundEffectsEnabled(false);
        final int pad = a.u(Radius.NOTE_PAD);
        c.setPadding(pad, pad, pad, pad);
        c.setMinimumWidth(a.u(600));
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.ROW)); // posée à PAD des bords de la bande : rayon externe = interne + marge
        c.setBackground(bg);
        c.follow(new GlassUi.Row.Tint() { @Override public void at(float k) { bg.setColor(Palette.mix(0x14FFFFFF, Palette.SELECTED, k)); } });
        c.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) { if (f) Sounds.get(a).tick(); c.select(f); }
        });
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Sounds.get(a).tock(); a.showNotice(L.t("Ville de la météo : Réglages › Mode veille › Météo")); }
        });

        final TextView meta = a.text(15, "sans-serif-medium", Palette.TEXT_3);
        meta.setLetterSpacing(0.08f);
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        meta.setText((L.t("Météo") + " · " + a.weather.city()).toUpperCase(java.util.Locale.FRANCE));
        tint(c, meta, Palette.TEXT_3, Palette.ON_SELECTED_2);
        c.addView(meta);

        // maintenant : pictogramme, température en grand, ciel et extrêmes du jour
        LinearLayout now = new LinearLayout(a);
        now.setOrientation(LinearLayout.HORIZONTAL);
        now.setGravity(Gravity.CENTER_VERTICAL);
        final Glyph big = new Glyph(Glyph.CLOUD, Palette.TEXT);
        tint(c, big);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(a.u(64), a.u(64));
        bl.rightMargin = a.u(16);
        now.addView(glyphView(big), bl);
        final TextView temp = a.text(58, "sans-serif-light", Palette.TEXT);
        temp.setText("—");
        tint(c, temp, Palette.TEXT, Palette.ON_SELECTED);
        now.addView(temp);
        LinearLayout sky = new LinearLayout(a);
        sky.setOrientation(LinearLayout.VERTICAL);
        final TextView cond = a.text(21, "sans-serif-medium", Palette.TEXT);
        cond.setSingleLine(true);
        cond.setEllipsize(TextUtils.TruncateAt.END);
        tint(c, cond, Palette.TEXT, Palette.ON_SELECTED);
        sky.addView(cond);
        final TextView range = a.text(18, "sans-serif", Palette.TEXT_2);
        tint(c, range, Palette.TEXT_2, Palette.ON_SELECTED_2);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = a.u(4);
        sky.addView(range, rl);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sl.leftMargin = a.u(20);
        now.addView(sky, sl);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.topMargin = a.u(6);
        c.addView(now, nl);

        // les trois jours suivants, côte à côte ; le soleil dessous
        final LinearLayout days = new LinearLayout(a);
        days.setOrientation(LinearLayout.HORIZONTAL);
        days.setVisibility(View.GONE);
        final TextView[] dayName = new TextView[3], dayTemp = new TextView[3];
        final Glyph[] dayGlyph = new Glyph[3];
        for (int i = 0; i < 3; i++) {
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.HORIZONTAL);
            col.setGravity(Gravity.CENTER_VERTICAL);
            dayName[i] = a.text(16, "sans-serif-medium", Palette.TEXT_3);
            tint(c, dayName[i], Palette.TEXT_3, Palette.ON_SELECTED_2);
            col.addView(dayName[i]);
            dayGlyph[i] = new Glyph(Glyph.CLOUD, Palette.TEXT);
            tint(c, dayGlyph[i]);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(a.u(30), a.u(30));
            il.leftMargin = il.rightMargin = a.u(8);
            col.addView(glyphView(dayGlyph[i]), il);
            dayTemp[i] = a.text(17, "sans-serif", Palette.TEXT_2);
            tint(c, dayTemp[i], Palette.TEXT_2, Palette.ON_SELECTED_2);
            col.addView(dayTemp[i]);
            days.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dl.topMargin = a.u(16);
        c.addView(days, dl);
        final TextView sun = a.text(17, "sans-serif", Palette.TEXT_3);
        java.util.Calendar today = java.util.Calendar.getInstance();
        int rise = Sky.sunrise(today), set = Sky.sunset(today);
        sun.setText(rise >= 0 && set >= 0 ? L.t("Soleil") + "   ↑ " + Sky.hhmm(rise) + "   ↓ " + Sky.hhmm(set) : "");
        sun.setVisibility(sun.getText().length() == 0 ? View.GONE : View.VISIBLE);
        tint(c, sun, Palette.TEXT_3, Palette.ON_SELECTED_2);
        LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ul.topMargin = a.u(12);
        c.addView(sun, ul);

        c.setContentDescription(L.t("Météo") + " " + a.weather.city());
        a.weather.forecast(new Weather.ForecastCallback() {
            @Override public void onForecast(Forecast f) {
                big.setType(glyphFor(f.code));
                temp.setText(Forecast.degrees(f.temp));
                cond.setText(L.t(Forecast.describe(f.code)));
                if (f.max.length > 0) range.setText("↑ " + Forecast.degrees(f.max[0]) + "    ↓ " + Forecast.degrees(f.min[0]));
                java.util.Calendar day = java.util.Calendar.getInstance();
                int shown = 0;
                for (int i = 0; i < 3 && i + 1 < f.codes.length; i++) {
                    day.add(java.util.Calendar.DAY_OF_MONTH, 1);
                    dayName[i].setText(DateLine.shortDay(day, L.lang()).toUpperCase(java.util.Locale.FRANCE));
                    dayGlyph[i].setType(glyphFor(f.codes[i + 1]));
                    dayTemp[i].setText(Forecast.degrees(f.max[i + 1]) + "  " + Forecast.degrees(f.min[i + 1]));
                    shown++;
                }
                days.setVisibility(shown > 0 ? View.VISIBLE : View.GONE);
                c.setContentDescription(L.t("Météo") + " " + a.weather.city() + ". " + temp.getText() + ", " + cond.getText() + ". " + range.getText());
            }
        });
        return c;
    }

    private List<NotifyService.Item> visibleItems() {
        List<NotifyService.Item> out = new java.util.ArrayList<>();
        if (!on()) return out;
        java.util.Set<String> muted = a.prefs.notifyMuted();
        for (NotifyService.Item i : NotifyService.items()) if (!muted.contains(i.pkg)) out.add(i);
        return out;
    }

    private LinearLayout.LayoutParams cellLp(LinearLayout row) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        if (row.getChildCount() > 0) lp.leftMargin = a.u(Radius.ROW_GAP * 2);
        return lp;
    }

    /**
     * Une notification dans le volet : icône, appli et heure, titre, deux lignes de texte. Posée à
     * PAD des bords de la bande, elle en prend l'arrondi (ROW) ; sélectionnée, elle devient claire
     * en fondu, comme les lignes des réglages.
     */
    private View cell(Drawable art, String meta, String head, String body, int width, View.OnClickListener click) {
        final GlassUi.Row c = new GlassUi.Row(a);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.TOP);
        c.setFocusable(true);
        c.setClickable(true);
        c.setSoundEffectsEnabled(false);
        int pad = a.u(Radius.NOTE_PAD);
        c.setPadding(pad, pad, pad, pad);
        c.setMinimumWidth(width);
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(a.u(Radius.ROW));
        c.setBackground(bg);
        if (art != null) {
            ImageView iv = new ImageView(a);
            iv.setImageDrawable(art);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            final float r = a.u(Radius.inner(Radius.ROW, Radius.NOTE_PAD));
            iv.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); }
            });
            iv.setClipToOutline(true);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(a.u(48), a.u(48));
            il.rightMargin = a.u(16);
            c.addView(iv, il);
        }
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        final TextView m = a.text(15, "sans-serif-medium", Palette.TEXT_3);
        m.setText(meta.toUpperCase(java.util.Locale.FRANCE));
        m.setLetterSpacing(0.08f);
        m.setSingleLine(true);
        m.setEllipsize(TextUtils.TruncateAt.END);
        m.setVisibility(meta.isEmpty() ? View.GONE : View.VISIBLE);
        col.addView(m);
        final TextView t = a.text(23, "sans-serif-medium", Palette.TEXT);
        t.setText(head);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = meta.isEmpty() ? 0 : a.u(6);
        col.addView(t, tl);
        final TextView b = a.text(19, "sans-serif", Palette.TEXT_2);
        b.setText(body);
        b.setMaxLines(2);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setVisibility(body == null || body.isEmpty() ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        xl.topMargin = a.u(4);
        col.addView(b, xl);
        int inner = width - 2 * pad - (art != null ? a.u(64) : 0);
        t.setMaxWidth(inner);
        b.setMaxWidth(inner);
        m.setMaxWidth(inner);
        c.addView(col, new LinearLayout.LayoutParams(inner, ViewGroup.LayoutParams.WRAP_CONTENT));
        c.setContentDescription(meta + ". " + head + ". " + (body == null ? "" : body));
        c.follow(new GlassUi.Row.Tint() {
            @Override public void at(float k) {
                int sel = Palette.SELECTED;
                bg.setColor(Palette.mix(0x14FFFFFF, sel, k));
                t.setTextColor(Palette.mix(Palette.TEXT, Palette.ON_SELECTED, k));
                b.setTextColor(Palette.mix(Palette.TEXT_2, Palette.ON_SELECTED_2, k));
                m.setTextColor(Palette.mix(Palette.TEXT_3, Palette.ON_SELECTED_2, k));
            }
        });
        c.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                if (f) Sounds.get(a).tick();
                c.select(f);
            }
        });
        final View.OnClickListener k = click;
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Sounds.get(a).tock(); k.onClick(v); }
        });
        return c;
    }

    /** Ouvre la notification dans son appli (code demandé si l'appli est verrouillée). */
    private void open(final NotifyService.Item it) {
        Runnable go = new Runnable() {
            @Override public void run() {
                NotifyService.forget(it.key);
                boolean ok = false;
                if (it.open != null) {
                    try { it.open.send(); ok = true; } catch (PendingIntent.CanceledException ignored) { } catch (Exception ignored) { }
                }
                if (!ok) {
                    android.content.Intent i = a.getPackageManager().getLeanbackLaunchIntentForPackage(it.pkg);
                    if (i == null) i = a.getPackageManager().getLaunchIntentForPackage(it.pkg);
                    if (i != null) {
                        try { i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK); a.startActivity(i); ok = true; } catch (Exception ignored) { }
                    }
                }
                if (!ok) a.showNotice(L.t("Cette notification ne s'ouvre pas"));
            }
        };
        if (locked(it.pkg)) PinDialog.ask(a, L.t("Code pour ") + Install.label(a, it.pkg), go);
        else go.run();
    }
}
