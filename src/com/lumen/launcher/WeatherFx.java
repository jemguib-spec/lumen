// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/**
 * Ce qui tombe devant le paysage : pluie, bruine, neige, flocons des fêtes. Trois profondeurs, le vent
 * réel pour l'inclinaison, un seul tracé par profondeur. Le ciel, la brume et l'orage, eux, sont dans
 * le paysage lui-même (LivingScene).
 */
final class WeatherFx extends View {
    private static final int MAX = 240, DEPTHS = 3;
    private final float[] px = new float[MAX], py = new float[MAX], ph = new float[MAX];
    private final float[][] lines = new float[DEPTHS][MAX / DEPTHS * 4];
    private final Random rnd = new Random(5);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int kind, count;
    private int rainTint, snowTint;
    private final float wind;
    private int w, h;
    private float unit = 1, t;
    private long last;

    WeatherFx(Context c, Mood mood, Light light) {
        super(c);
        kind = mood.falling;
        wind = mood.wind;
        light(light);
        count = kind == Mood.RAIN || kind == Mood.STORM ? MAX : kind == Mood.DRIZZLE ? 120 : kind == Mood.SNOW ? 180 : kind == Mood.FLURRY ? 66 : 0;
        last = SystemClock.uptimeMillis();
    }

    /** La pluie et la neige prennent la lumière du moment. */
    void light(Light l) {
        rainTint = l.tint(0xFF8FA3C8, 0xFFB0BEDC, 0xFFDCE4F0, 0xFFDCE4F0, 0xFFDCE4F0) & 0xFFFFFF;
        snowTint = l.tint(0xFFC6D3EE, 0xFFDCE2F4, 0xFFFFFFFF, 0xFFFFE6DE, 0xFFFFFFFF) & 0xFFFFFF;
    }

    /** Une seule relance en attente, même après plusieurs reprises. */
    private final Runnable again = new Runnable() { @Override public void run() { invalidate(); } };

    /** Reprend après une pause (LivingScene.paused). */
    void resume() { invalidate(); }

    /** Avance d'un pas ; chaque goutte sortie en bas repart d'en haut. */
    void step() {
        if (kind == Mood.DRY) return;
        if (w != getWidth() || h != getHeight()) {
            w = getWidth(); h = getHeight();
            unit = w / 1920f;
            for (int i = 0; i < count; i++) { px[i] = rnd.nextFloat() * w; py[i] = rnd.nextFloat() * h; ph[i] = rnd.nextFloat() * 6.28f; }
        }
        long now = SystemClock.uptimeMillis();
        float dt = Math.min(.05f, (now - last) / 1000f);
        last = now;
        t += dt;
        boolean snow = kind == Mood.SNOW || kind == Mood.FLURRY;
        for (int i = 0; i < count; i++) {
            float z = depth(i), v = (snow ? 34 + 62 * z : (kind == Mood.DRIZZLE ? 420 : 1000) * (.6f + z)) * unit;
            py[i] += v * dt;
            px[i] += snow ? ((float) Math.sin(t * .7f + ph[i]) * 16 + 150 * wind) * z * unit * dt : v * dt * slant();
            if (py[i] > h + 40 * unit) { py[i] = -rnd.nextFloat() * 60 * unit; px[i] = rnd.nextFloat() * w; }
            if (px[i] > w + 20 * unit) px[i] -= w + 40 * unit;
        }
    }

    /** 0,33 au loin, 1 tout près. */
    private static float depth(int i) { return (i % DEPTHS + 1f) / DEPTHS; }
    private float slant() { return .04f + .45f * wind; }

    @Override protected void onDraw(Canvas c) {
        if (kind == Mood.DRY || getWidth() == 0) return;
        step();
        if (kind == Mood.SNOW || kind == Mood.FLURRY) {
            for (int i = 0; i < count; i++) {
                float z = depth(i), size = .75f + .5f * (float) Math.abs(Math.sin(ph[i] * 7)); // pas deux flocons pareils
                p.setColor((z < .5f ? 0x78 : z < .9f ? 0x9C : 0x8A) << 24 | snowTint);
                c.drawCircle(px[i], py[i], (.6f + 2.5f * z * z) * size * unit, p);
            }
        } else {
            float len = (kind == Mood.DRIZZLE ? 11 : 30) * unit, sl = slant();
            for (int d = 0; d < DEPTHS; d++) {
                float z = depth(d);
                int n = 0;
                float[] l = lines[d];
                for (int i = d; i < count; i += DEPTHS) {
                    l[n++] = px[i]; l[n++] = py[i];
                    l[n++] = px[i] - len * z * sl; l[n++] = py[i] - len * z;
                }
                p.setStrokeWidth(Math.max(1f, 1.5f * unit * z));
                p.setColor((int) ((kind == Mood.DRIZZLE ? 60 : 78) * (.45f + .55f * z)) << 24 | rainTint);
                c.drawLines(l, 0, n, p);
            }
        }
        if (LivingScene.paused || !isShown()) return;
        if (kind == Mood.SNOW || kind == Mood.FLURRY) { removeCallbacks(again); postDelayed(again, 28); }
        else postInvalidateOnAnimation();
    }
}
