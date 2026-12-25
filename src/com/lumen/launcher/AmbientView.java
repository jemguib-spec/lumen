// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.Random;

/**
 * Mode veille : plus d'applis, le fond en plein écran, l'heure en très grand posée sur la ligne.
 * La ligne est l'horizon : elle avance du lever au coucher du soleil, puis du coucher au lever.
 * Dessous, la date et la météo ; à son bout, l'heure du prochain lever ou coucher.
 * L'ensemble se déplace de quelques pixels chaque minute pour protéger l'écran.
 */
final class AmbientView extends FrameLayout {
    private static final int TXT = 0xE6FFFFFF, DIM = 0x8CFFFFFF;
    private final float unit;
    /** L'heure, la ligne et ce qui est écrit dessous : se déplacent et s'effacent ensemble. */
    private final LinearLayout group;
    /** Part éclairée de la ligne : le jour ou la nuit écoulés. */
    private final View light;
    private final TextView weather, sky, moon, caption;
    private final FrameLayout captionHolder;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();
    private final Weather weatherSrc;
    private final TextClock clock;
    private boolean active;
    /** Images propres au mode veille (réglage « Images du mode veille »), sous le voile et la ligne. */
    private final FrameLayout wallLayer;
    /** Lumière selon l'heure (plus chaude le soir, plus sombre la nuit). */
    private final View tint;
    /** Écran de nuit : presque noir, une grande horloge très douce. */
    private final FrameLayout night;
    private final TextClock nightClock;
    private final Prefs prefs;
    private boolean nightOn;

    AmbientView(Context c, float unit, Weather w) {
        super(c);
        this.unit = unit;
        this.weatherSrc = w;
        setClipChildren(false);

        prefs = new Prefs(c);
        wallLayer = new FrameLayout(c);
        addView(wallLayer, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        tint = new View(c);
        addView(tint, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // voile léger du côté de l'heure : elle reste lisible sur un ciel clair, l'image garde sa lumière
        View scrim = new View(c);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x8004040A, 0x4004040A, 0x1A04040A}));
        addView(scrim, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        group = new LinearLayout(c);
        group.setOrientation(LinearLayout.VERTICAL);

        clock = new TextClock(c);
        clock.setFormat24Hour("H:mm");
        clock.setFormat12Hour("h:mm");
        style(clock, 340, "sans-serif-thin", 0xF5FFFFFF);
        LinearLayout.LayoutParams kl = gap(-14); // le blanc à gauche du premier chiffre : il s'aligne sur la ligne
        kl.bottomMargin = u(-34);
        group.addView(clock, kl);

        FrameLayout line = new FrameLayout(c);
        View track = new View(c);
        track.setBackgroundColor(0x40FFFFFF);
        line.addView(track, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, u(2)), Gravity.CENTER_VERTICAL));
        light = new View(c);
        light.setBackgroundColor(0xF5FFFFFF);
        light.setPivotX(0f);
        light.setScaleX(0f);
        line.addView(light, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        group.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(2, u(3))));

        LinearLayout first = under(c, 26);
        DateClock date = new DateClock(c); // dans la langue de Lumen, pas celle d'Android
        style(date, 40, "sans-serif-light", 0xF5FFFFFF);
        first.addView(date, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sky = new TextView(c);
        style(sky, 30, "sans-serif", TXT);
        first.addView(sky);

        LinearLayout second = under(c, 14);
        weather = new TextView(c);
        style(weather, 30, "sans-serif", TXT);
        second.addView(weather, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        moon = new TextView(c);
        style(moon, 24, "sans-serif", DIM);
        second.addView(moon);

        LayoutParams gl = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        gl.leftMargin = gl.rightMargin = u(112);
        gl.topMargin = u(250);
        addView(group, gl);

        caption = new TextView(c);
        style(caption, 21, "sans-serif", DIM);
        captionHolder = new FrameLayout(c); // s'efface la nuit sans gêner le fondu du texte d'une image à l'autre
        captionHolder.addView(caption);
        LayoutParams cl = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        cl.leftMargin = cl.rightMargin = u(112);
        cl.bottomMargin = u(56);
        addView(captionHolder, cl);

        night = new FrameLayout(c);
        night.setBackgroundColor(0xF5000000);
        night.setVisibility(GONE);
        nightClock = new TextClock(c);
        nightClock.setFormat24Hour("H:mm");
        nightClock.setFormat12Hour("h:mm");
        nightClock.setTextSize(TypedValue.COMPLEX_UNIT_PX, 260 * unit);
        nightClock.setTypeface(Fonts.get("sans-serif-thin", Typeface.NORMAL));
        nightClock.setTextColor(0x38FFFFFF); // juste lisible dans le noir, sans éclairer la pièce
        nightClock.setIncludeFontPadding(false);
        night.addView(nightClock, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        addView(night, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    FrameLayout wallLayer() { return wallLayer; }

    /** Écran de nuit affiché (presque noir) : rien ne doit l'éclairer, pas même une notification. */
    boolean nightShown() { return nightOn && getVisibility() == VISIBLE; }

    /** Voile de couleur selon l'heure : doré le matin, neutre le jour, chaud le soir, sombre la nuit. */
    static int tintFor(int hour) {
        if (hour >= 6 && hour < 9) return 0x14FFC880;
        if (hour >= 9 && hour < 17) return 0x00000000;
        if (hour >= 17 && hour < 21) return 0x22FF9440;
        return 0x3A0A0500;
    }

    /** Écran de nuit actif à cette heure ? (de nightHour jusqu'à 7 h ; -1 = jamais) */
    static boolean isNight(int hour, int nightHour) { return Greeting.night(hour, nightHour); }

    /** Lumière et écran de nuit selon l'heure (appelé au départ puis chaque minute). */
    private void updateMood(boolean animate) {
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        final int want = tintFor(hour);
        Object cur = tint.getTag();
        if (!(cur instanceof Integer) || (Integer) cur != want) {
            tint.setTag(want);
            if (animate) {
                android.animation.ValueAnimator va = android.animation.ValueAnimator.ofArgb(
                        cur instanceof Integer ? (Integer) cur : 0, want);
                va.setDuration(20_000);
                va.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                    @Override public void onAnimationUpdate(android.animation.ValueAnimator a) { tint.setBackgroundColor((Integer) a.getAnimatedValue()); }
                });
                va.start();
            } else tint.setBackgroundColor(want);
        }
        boolean n = isNight(hour, prefs.nightHour());
        if (n != nightOn) {
            nightOn = n;
            if (n) {
                night.setVisibility(VISIBLE);
                night.setAlpha(0f);
                night.animate().alpha(1f).setDuration(animate ? 6000 : 0).start();
                fadeTexts(0f, animate);
            } else {
                night.animate().alpha(0f).setDuration(animate ? 6000 : 0).withEndAction(new Runnable() {
                    @Override public void run() { if (!nightOn) night.setVisibility(GONE); }
                }).start();
                fadeTexts(1f, animate);
            }
        }
    }

    private void fadeTexts(float alpha, boolean animate) {
        for (View v : new View[]{group, captionHolder}) v.animate().alpha(alpha).setDuration(animate ? 3000 : 0).start();
    }

    private int u(float px) { return Math.round(px * unit); }

    private void style(TextView t, float px, String family, int color) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px * unit);
        t.setTypeface(Fonts.get(family, Typeface.NORMAL));
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setShadowLayer(u(10), 0, 0, 0x66000000);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
    }

    private LinearLayout.LayoutParams gap(int left) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = u(left);
        return lp;
    }

    /** Une rangée sous la ligne : un texte à gauche, un autre au bout. */
    private LinearLayout under(Context c, int top) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = u(top);
        group.addView(l, lp);
        return l;
    }

    void setCaption(final WallItem item) {
        if (item == null) return;
        caption.animate().alpha(0f).setDuration(400).withEndAction(new Runnable() {
            @Override public void run() {
                caption.setText(TextUtils.isEmpty(item.credit) ? item.title : item.title + "  ·  " + item.credit);
                caption.animate().alpha(1f).setDuration(900).start();
            }
        }).start();
    }

    void start() {
        active = true;
        nightOn = !isNight(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY), prefs.nightHour()); // force la mise en place
        updateMood(false);
        clock.requestLayout();
        refreshSky();
        refreshWeather();
        h.postDelayed(drift, 60_000);
    }

    void stop() {
        active = false;
        h.removeCallbacksAndMessages(null);
    }

    /** La ligne avance avec le soleil, calculé sur la TV ; la nuit, la phase de la Lune s'ajoute. */
    private void refreshSky() {
        java.util.Calendar now = java.util.Calendar.getInstance();
        int rise = Sky.sunrise(now), set = Sky.sunset(now), m = now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE);
        float part = Sky.course(m, rise, set);
        boolean day = Sky.isDay(m, rise, set);
        light.animate().scaleX(Math.max(0f, part)).setDuration(1200).setInterpolator(Motion.EASE).start();
        sky.setText(part < 0 ? "" : day ? "↓ " + Sky.hhmm(set) : "↑ " + Sky.hhmm(rise));
        moon.setText(day ? "" : Sky.moonPhase(System.currentTimeMillis()));
    }

    private void refreshWeather() {
        weatherSrc.current(new Weather.Callback() {
            @Override public void onWeather(String line) {
                boolean has = !TextUtils.isEmpty(line);
                weather.setText(has ? line : "");
                if (has && java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) >= 18) {
                    final String today = line;
                    weatherSrc.tomorrow(new Weather.Callback() {
                        @Override public void onWeather(String t) { if (!TextUtils.isEmpty(t)) weather.setText(today + "   ·   " + t); }
                    });
                }
            }
        });
        if (active) h.postDelayed(new Runnable() { @Override public void run() { if (active) refreshWeather(); } }, 15 * 60_000);
    }

    /** Déplace doucement la ligne de quelques pixels chaque minute (anti-marquage). */
    private final Runnable drift = new Runnable() {
        @Override public void run() {
            float dx = (rnd.nextFloat() - 0.5f) * u(40), dy = (rnd.nextFloat() - 0.5f) * u(24);
            group.animate().translationX(dx).translationY(dy).setDuration(8000).start();
            captionHolder.animate().translationX(dx).translationY(dy).setDuration(8000).start();
            refreshSky();
            // l'horloge de nuit se déplace bien plus largement (protection de l'écran)
            nightClock.animate().translationX((rnd.nextFloat() - 0.5f) * u(520)).translationY((rnd.nextFloat() - 0.5f) * u(300)).setDuration(20_000).start();
            updateMood(true);
            if (active) h.postDelayed(this, 60_000);
        }
    };
}
