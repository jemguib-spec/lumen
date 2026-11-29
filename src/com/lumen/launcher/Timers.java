// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Temps d'écran des profils enfant et minuterie de sommeil. Compté minute par minute tant que la TV
 * est allumée, même pendant Netflix : prévenu 5 minutes avant (bandeau par-dessus l'appli), puis
 * retour sur Lumen et « C'est fini pour aujourd'hui ». La minuterie met la TV en veille à l'heure dite.
 */
final class Timers {
    static final String EXTRA_TIME_UP = "fr.lumen.time_up";
    /** Durées proposées pour la minuterie, en minutes (0 : désactivée). */
    static final int[] SLEEP = {0, 15, 30, 45, 60, 90, 120};

    private final MainActivity a;
    private long sleepAt;
    private boolean sleepWarned, warned;

    Timers(MainActivity a) { this.a = a; }

    void start() { a.h.postDelayed(minute, 60_000); }

    void stop() { a.h.removeCallbacks(minute); a.h.removeCallbacks(sleepRun); }

    private boolean screenOn() {
        try { return ((android.os.PowerManager) a.getSystemService(android.content.Context.POWER_SERVICE)).isInteractive(); }
        catch (Exception e) { return true; }
    }

    private static String today() { return ScreenTime.day(java.util.Calendar.getInstance()); }

    // ------------------------------------------------------------------ temps d'écran

    int usedToday(int profile) { return ScreenTime.used(a.prefs.screenUsedRaw(profile), today()); }

    /** Le profil (enfant, avec une limite) a-t-il fini son temps d'aujourd'hui ? */
    boolean over(int profile) {
        return a.prefs.isKidProfile(profile) && ScreenTime.over(a.prefs.screenLimitOf(profile), usedToday(profile));
    }

    boolean activeOver() { return over(a.prefs.activeProfile()); }

    private final Runnable minute = new Runnable() {
        @Override public void run() {
            a.h.postDelayed(this, 60_000);
            int p = a.prefs.activeProfile();
            int limit = a.prefs.screenLimitOf(p);
            if (!a.prefs.isKidProfile(p) || limit <= 0 || !screenOn()) return;
            a.prefs.setScreenUsedRaw(p, ScreenTime.add(a.prefs.screenUsedRaw(p), today(), 1));
            int left = ScreenTime.left(limit, usedToday(p));
            if (left == ScreenTime.WARN && !warned) {
                warned = true;
                say(L.t("Plus que 5 minutes"), L.t("Le temps d'écran se termine bientôt"), 0xFFFFC77A);
            }
            if (left > ScreenTime.WARN) warned = false;
            if (left <= 0) timeUp();
        }
    };

    /** Temps fini : Lumen revient à l'écran et le dit ; les applis ne s'ouvrent plus sur ce profil. */
    void timeUp() {
        if (a.resumedNow) { showTimeUp(); return; }
        try {
            a.startActivity(new Intent(a, MainActivity.class).putExtra(EXTRA_TIME_UP, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        } catch (Exception ignored) { }
    }

    void showTimeUp() {
        if (!activeOver()) return;
        FrameLayout o = a.openOverlay(null);
        LinearLayout card = a.menuCard(48);
        TextView t = a.text(44, "sans-serif-light", Palette.TEXT);
        t.setText(L.t("C'est fini pour aujourd'hui"));
        t.setGravity(Gravity.CENTER);
        card.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView b = a.text(24, "sans-serif", Palette.TEXT_2);
        b.setText(L.t("Le temps d'écran de ") + a.prefs.activeProfileName() + L.t(" est terminé. À demain !"));
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, a.u(16), 0, a.u(30));
        card.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout who = a.listRow(L.t("Changer de profil"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { a.closeOverlay(false); WhoPage.show(a, false); }
        });
        card.addView(who, a.rowLp());
        o.addView(card, new FrameLayout.LayoutParams(a.u(780), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        who.requestFocus();
    }

    // ------------------------------------------------------------------ minuterie de sommeil

    /** Minutes avant la veille, 0 si la minuterie est arrêtée. */
    int sleepLeft() {
        if (sleepAt <= 0) return 0;
        return (int) Math.max(1, Math.ceil((sleepAt - System.currentTimeMillis()) / 60_000.0));
    }

    void setSleep(int minutes) {
        a.h.removeCallbacks(sleepRun);
        sleepWarned = false;
        if (minutes <= 0) { sleepAt = 0; a.showNotice(L.t("Minuterie arrêtée")); return; }
        sleepAt = System.currentTimeMillis() + minutes * 60_000L;
        a.h.postDelayed(sleepRun, 30_000);
        a.showNotice(L.t("La TV se mettra en veille dans ") + ScreenTime.label(minutes));
    }

    private final Runnable sleepRun = new Runnable() {
        @Override public void run() {
            if (sleepAt <= 0) return;
            long left = sleepAt - System.currentTimeMillis();
            if (left <= 60_000 && !sleepWarned && left > 0) {
                sleepWarned = true;
                say(L.t("Veille dans 1 minute"), L.t("Minuterie de sommeil"), 0xFF8CC8FF);
            }
            if (left > 0) { a.h.postDelayed(this, Math.min(30_000, Math.max(1000, left))); return; }
            sleepAt = 0;
            // la TV en veille (service « Lumen télécommande ») ; sinon, au moins Lumen en mode veille
            if (!RemoteService.perform(RemoteService.LOCK_SCREEN)) {
                try {
                    a.startActivity(new Intent(a, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                } catch (Exception ignored) { }
                a.h.postDelayed(new Runnable() { @Override public void run() { a.enterAmbient(); } }, 800);
            }
        }
    };

    /** Choix de la minuterie (depuis le volet). */
    void openSleepPanel() {
        FrameLayout o = a.openOverlay(null);
        LinearLayout card = a.menuCard(40);
        TextView t = a.text(40, "sans-serif-light", Palette.TEXT);
        t.setText(L.t("Minuterie de sommeil"));
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, a.u(20));
        card.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View first = null;
        int left = sleepLeft();
        for (final int m : SLEEP) {
            String label = m == 0 ? L.t("Arrêter la minuterie") : L.t("Dans ") + ScreenTime.label(m);
            if (m == 0 && left == 0) continue;
            LinearLayout r = a.iconRow(m == 0 ? Glyph.CLOSE : Glyph.MOON, label, null, new View.OnClickListener() {
                @Override public void onClick(View v) { a.closeOverlay(true); setSleep(m); }
            }, false);
            card.addView(r, a.rowLp());
            if (first == null) first = r;
        }
        if (left > 0) {
            TextView now = a.text(21, "sans-serif", Palette.TEXT_3);
            now.setText(L.t("Veille prévue dans ") + ScreenTime.label(left));
            now.setGravity(Gravity.CENTER);
            now.setPadding(0, a.u(18), 0, 0);
            card.addView(now);
        }
        o.addView(card, new FrameLayout.LayoutParams(a.u(640), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        if (first != null) first.requestFocus();
    }

    /** Message sur l'accueil, ou bandeau par-dessus l'appli à l'écran. */
    private void say(String title, String sub, int color) {
        if (a.resumedNow) a.showNotice(title, 5000);
        else RemoteService.showBanner(title, sub, color, 8000);
    }
}
