// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Pictogrammes dessinés en vectoriel : boutons de l'accueil et rubriques des réglages. */
final class Glyph extends Drawable {
    static final int GRID = 0, SLIDERS = 1, INPUT = 2, MOON = 3, IMAGE = 4, HOME = 5, PHONE = 6, GEAR = 7, INFO = 8, DOC = 9, SPARK = 10,
            MOVE = 11, STAR = 12, STAR_OFF = 13, HIDE = 14, LOCK = 15, TRASH = 16, UNLOCK = 17, CLOSE = 18, RESTART = 19, SEARCH = 20, PERSON = 21, MIC = 22, WIFI_OFF = 23, BATTERY_LOW = 24, UPDATE = 25,
            BULB = 26, PLUG = 27, BLIND = 28, FAN = 29, PLAY = 30, SWITCH = 31, SOUND = 32, SOUND_OFF = 33,
            CHEVRON_DOWN = 34, BELL = 35, TV = 36, WIFI = 37, BLUETOOTH = 38, PICTURE = 39,
            SUN = 40, PARTLY = 41, CLOUD = 42, RAIN = 43, SNOW = 44, STORM = 45, FOG = 46,
            THERMO = 47, DROP = 48, PLUS = 49, MINUS = 50,
            SOFA = 51, BED = 52, POT = 53, TABLE = 54, DESK = 55, DOOR = 56, TREE = 57, GARAGE = 58, CHEVRON_RIGHT = 59, STAR_SMALL = 60, HEART = 61, CROSS = 62,
            // entrées de la TV : la prise vue de face
            HDMI = 63, AV = 64, VGA = 65, SCART = 66, DISPLAYPORT = 67, ANTENNA = 68;
    private int type;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    Glyph(int type, int color) {
        this.type = type;
        p.setColor(color);
    }

    void setColor(int c) { p.setColor(c); invalidateSelf(); }

    /** Change de pictogramme (bouton Sons de l'accueil : haut-parleur ou haut-parleur barré). */
    void setType(int t) { if (t != type) { type = t; invalidateSelf(); } }

    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        float s = Math.min(b.width(), b.height());
        float cx = b.exactCenterX(), cy = b.exactCenterY();
        if (type == GRID) {
            p.setStyle(Paint.Style.FILL);
            float cell = s * 0.17f, gap = s * 0.08f, r = cell * 0.32f;
            float start = -(cell * 1.5f + gap);
            for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) {
                float l = cx + start + j * (cell + gap), t = cy + start + i * (cell + gap);
                c.drawRoundRect(new RectF(l, t, l + cell, t + cell), r, r, p);
            }
        } else if (type == MOON) {
            // croissant de lune : « Ambiances »
            p.setStyle(Paint.Style.FILL);
            android.graphics.Path moon = new android.graphics.Path();
            moon.addCircle(cx, cy, s * 0.30f, android.graphics.Path.Direction.CW);
            android.graphics.Path cut = new android.graphics.Path();
            cut.addCircle(cx + s * 0.14f, cy - s * 0.10f, s * 0.26f, android.graphics.Path.Direction.CW);
            moon.op(cut, android.graphics.Path.Op.DIFFERENCE);
            c.drawPath(moon, p);
        } else if (type >= IMAGE) {
            drawLine(c, type, s, cx, cy);
        } else if (type == INPUT) {
            // écran + flèche entrante : « Entrées »
            float stroke = s * 0.05f;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(stroke);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            RectF scr = new RectF(cx - s * 0.30f, cy - s * 0.24f, cx + s * 0.34f, cy + s * 0.18f);
            c.drawRoundRect(scr, s * 0.05f, s * 0.05f, p);
            c.drawLine(cx - s * 0.10f, cy + s * 0.30f, cx + s * 0.14f, cy + s * 0.30f, p);
            c.drawLine(cx - s * 0.40f, cy - s * 0.03f, cx + s * 0.04f, cy - s * 0.03f, p);
            c.drawLine(cx + s * 0.04f, cy - s * 0.03f, cx - s * 0.06f, cy - s * 0.12f, p);
            c.drawLine(cx + s * 0.04f, cy - s * 0.03f, cx - s * 0.06f, cy + s * 0.06f, p);
        } else {
            float w = s * 0.56f, stroke = s * 0.045f;
            float[] knob = {0.30f, 0.70f, 0.45f};
            for (int i = 0; i < 3; i++) {
                float y = cy + (i - 1) * s * 0.19f;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(stroke);
                p.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(cx - w / 2, y, cx + w / 2, y, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx - w / 2 + w * knob[i], y, s * 0.075f, p);
            }
        }
    }

    /** Pictogrammes au trait (rubriques des réglages). */
    private void drawLine(Canvas c, int t, float s, float cx, float cy) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.075f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        android.graphics.Path q = new android.graphics.Path();
        switch (t) {
            case IMAGE: { // cadre avec montagnes et soleil : fond d'écran
                c.drawRoundRect(new RectF(cx - s * .38f, cy - s * .30f, cx + s * .38f, cy + s * .30f), s * .08f, s * .08f, p);
                q.moveTo(cx - s * .30f, cy + s * .20f); q.lineTo(cx - s * .08f, cy - s * .04f); q.lineTo(cx + s * .06f, cy + s * .10f);
                q.lineTo(cx + s * .16f, cy + s * .02f); q.lineTo(cx + s * .30f, cy + s * .20f);
                c.drawPath(q, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx + s * .17f, cy - s * .13f, s * .06f, p);
                break;
            }
            case HOME: { // maison : accueil
                q.moveTo(cx - s * .34f, cy - s * .02f); q.lineTo(cx, cy - s * .34f); q.lineTo(cx + s * .34f, cy - s * .02f);
                c.drawPath(q, p);
                c.drawRoundRect(new RectF(cx - s * .25f, cy - s * .10f, cx + s * .25f, cy + s * .32f), s * .05f, s * .05f, p);
                c.drawLine(cx, cy + s * .14f, cx, cy + s * .32f, p);
                break;
            }
            case PHONE: { // téléphone
                c.drawRoundRect(new RectF(cx - s * .20f, cy - s * .36f, cx + s * .20f, cy + s * .36f), s * .08f, s * .08f, p);
                c.drawLine(cx - s * .06f, cy + s * .25f, cx + s * .06f, cy + s * .25f, p);
                break;
            }
            case GEAR: { // roue dentée : système
                p.setStrokeWidth(s * .13f);
                p.setStrokeCap(Paint.Cap.BUTT);
                for (int i = 0; i < 8; i++) { // dents courtes et larges
                    double ang = i * Math.PI / 4;
                    c.drawLine(cx + (float) Math.cos(ang) * s * .25f, cy + (float) Math.sin(ang) * s * .25f,
                            cx + (float) Math.cos(ang) * s * .37f, cy + (float) Math.sin(ang) * s * .37f, p);
                }
                p.setStrokeWidth(s * 0.075f);
                p.setStrokeCap(Paint.Cap.ROUND);
                c.drawCircle(cx, cy, s * .24f, p);
                c.drawCircle(cx, cy, s * .08f, p);
                break;
            }
            case INFO: { // « i » dans un cercle : à propos
                c.drawCircle(cx, cy, s * .36f, p);
                c.drawLine(cx, cy - s * .02f, cx, cy + s * .18f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy - s * .16f, s * .045f, p);
                break;
            }
            case DOC: { // page avec lignes : licences
                q.moveTo(cx - s * .26f, cy - s * .36f); q.lineTo(cx + s * .12f, cy - s * .36f); q.lineTo(cx + s * .26f, cy - s * .22f);
                q.lineTo(cx + s * .26f, cy + s * .36f); q.lineTo(cx - s * .26f, cy + s * .36f); q.close();
                c.drawPath(q, p);
                for (int i = 0; i < 3; i++) c.drawLine(cx - s * .14f, cy - s * .08f + i * s * .14f, cx + s * .14f, cy - s * .08f + i * s * .14f, p);
                break;
            }
            case MOVE: { // flèches gauche-droite : déplacer
                c.drawLine(cx - s * .34f, cy, cx + s * .34f, cy, p);
                q.moveTo(cx - s * .20f, cy - s * .14f); q.lineTo(cx - s * .34f, cy); q.lineTo(cx - s * .20f, cy + s * .14f);
                q.moveTo(cx + s * .20f, cy - s * .14f); q.lineTo(cx + s * .34f, cy); q.lineTo(cx + s * .20f, cy + s * .14f);
                c.drawPath(q, p);
                break;
            }
            case STAR: case STAR_OFF: { // étoile : favori (barrée : retirer)
                for (int i = 0; i < 10; i++) {
                    double ang = -Math.PI / 2 + i * Math.PI / 5;
                    float r = i % 2 == 0 ? s * .38f : s * .16f;
                    float x = cx + (float) Math.cos(ang) * r, y = cy + s * .03f + (float) Math.sin(ang) * r;
                    if (i == 0) q.moveTo(x, y); else q.lineTo(x, y);
                }
                q.close();
                c.drawPath(q, p);
                if (t == STAR_OFF) c.drawLine(cx - s * .36f, cy - s * .32f, cx + s * .36f, cy + s * .36f, p);
                break;
            }
            case HIDE: { // œil barré : masquer
                q.moveTo(cx - s * .38f, cy); q.quadTo(cx, cy - s * .36f, cx + s * .38f, cy); q.quadTo(cx, cy + s * .36f, cx - s * .38f, cy);
                c.drawPath(q, p);
                c.drawCircle(cx, cy, s * .09f, p);
                c.drawLine(cx - s * .30f, cy - s * .30f, cx + s * .30f, cy + s * .30f, p);
                break;
            }
            case LOCK: case UNLOCK: { // cadenas (ouvert : déverrouiller)
                c.drawRoundRect(new RectF(cx - s * .26f, cy - s * .04f, cx + s * .26f, cy + s * .34f), s * .06f, s * .06f, p);
                float lift = t == UNLOCK ? s * .10f : 0;
                q.moveTo(cx - s * .16f, cy - s * .04f - lift); q.lineTo(cx - s * .16f, cy - s * .16f - lift);
                q.quadTo(cx - s * .16f, cy - s * .36f - lift, cx, cy - s * .36f - lift);
                q.quadTo(cx + s * .16f, cy - s * .36f - lift, cx + s * .16f, cy - s * .16f - lift);
                if (t == LOCK) q.lineTo(cx + s * .16f, cy - s * .04f);
                c.drawPath(q, p);
                break;
            }
            case PERSON: { // tête et épaules : profils
                c.drawCircle(cx, cy - s * .14f, s * .15f, p);
                c.drawArc(new RectF(cx - s * .30f, cy + s * .08f, cx + s * .30f, cy + s * .62f), 200, 140, false, p);
                break;
            }
            case SEARCH: { // loupe : rechercher
                c.drawCircle(cx - s * .06f, cy - s * .06f, s * .24f, p);
                c.drawLine(cx + s * .12f, cy + s * .12f, cx + s * .32f, cy + s * .32f, p);
                break;
            }
            case CHEVRON_DOWN: { // chevron vers le bas : la liste continue plus bas
                q.moveTo(cx - s * .26f, cy - s * .12f); q.lineTo(cx, cy + s * .14f); q.lineTo(cx + s * .26f, cy - s * .12f);
                c.drawPath(q, p);
                break;
            }
            case BELL: { // cloche : notifications des applis
                q.moveTo(cx - s * .30f, cy + s * .20f);
                q.quadTo(cx - s * .22f, cy + s * .10f, cx - s * .22f, cy - s * .04f);
                q.quadTo(cx - s * .22f, cy - s * .32f, cx, cy - s * .32f);
                q.quadTo(cx + s * .22f, cy - s * .32f, cx + s * .22f, cy - s * .04f);
                q.quadTo(cx + s * .22f, cy + s * .10f, cx + s * .30f, cy + s * .20f);
                q.close();
                c.drawPath(q, p);
                c.drawLine(cx - s * .08f, cy + s * .32f, cx + s * .08f, cy + s * .32f, p);
                break;
            }
            case TV: { // écran sur son pied : réglages rapides de la TV
                c.drawRoundRect(new RectF(cx - s * .38f, cy - s * .28f, cx + s * .38f, cy + s * .18f), s * .06f, s * .06f, p);
                c.drawLine(cx - s * .16f, cy + s * .34f, cx + s * .16f, cy + s * .34f, p);
                c.drawLine(cx, cy + s * .18f, cx, cy + s * .34f, p);
                break;
            }
            case WIFI: { // ondes : réseau
                c.drawArc(new RectF(cx - s * .40f, cy - s * .28f, cx + s * .40f, cy + s * .52f), 225f, 90f, false, p);
                c.drawArc(new RectF(cx - s * .24f, cy - s * .12f, cx + s * .24f, cy + s * .36f), 225f, 90f, false, p);
                c.drawCircle(cx, cy + s * .24f, s * .035f, p);
                break;
            }
            case BLUETOOTH: { // rune Bluetooth : manettes, casques, enceintes
                q.moveTo(cx - s * .18f, cy - s * .16f); q.lineTo(cx + s * .18f, cy + s * .16f); q.lineTo(cx, cy + s * .34f);
                q.lineTo(cx, cy - s * .34f); q.lineTo(cx + s * .18f, cy - s * .16f); q.lineTo(cx - s * .18f, cy + s * .16f);
                c.drawPath(q, p);
                break;
            }
            case PICTURE: { // soleil à demi plein : image (luminosité, mode d'image)
                c.drawCircle(cx, cy, s * .16f, p);
                for (int k = 0; k < 8; k++) {
                    double ang = Math.PI / 4 * k;
                    float dx = (float) Math.cos(ang), dy = (float) Math.sin(ang);
                    c.drawLine(cx + dx * s * .26f, cy + dy * s * .26f, cx + dx * s * .36f, cy + dy * s * .36f, p);
                }
                break;
            }
            case SUN: { // soleil : ciel dégagé
                c.drawCircle(cx, cy, s * .15f, p);
                for (int k = 0; k < 8; k++) {
                    double ang = Math.PI / 4 * k;
                    float dx = (float) Math.cos(ang), dy = (float) Math.sin(ang);
                    c.drawLine(cx + dx * s * .26f, cy + dy * s * .26f, cx + dx * s * .36f, cy + dy * s * .36f, p);
                }
                break;
            }
            case PARTLY: { // soleil à demi caché derrière un nuage : peu nuageux, éclaircies
                float sx = cx - s * .12f, sy = cy - s * .12f;
                c.drawArc(new RectF(sx - s * .12f, sy - s * .12f, sx + s * .12f, sy + s * .12f), 115f, 220f, false, p);
                for (int k = 3; k <= 7; k++) { // rayons du côté visible (gauche et haut)
                    double ang = Math.PI / 4 * k;
                    float dx = (float) Math.cos(ang), dy = (float) Math.sin(ang);
                    c.drawLine(sx + dx * s * .20f, sy + dy * s * .20f, sx + dx * s * .28f, sy + dy * s * .28f, p);
                }
                cloud(c, s * .82f, cx + s * .07f, cy + s * .09f);
                break;
            }
            case CLOUD: { // nuage : couvert
                cloud(c, s, cx, cy + s * .04f);
                break;
            }
            case RAIN: { // nuage et gouttes : pluie, bruine, averses
                cloud(c, s * .9f, cx, cy - s * .08f);
                for (int k = -1; k <= 1; k++) {
                    float x = cx + k * s * .14f;
                    c.drawLine(x + s * .03f, cy + s * .18f, x - s * .03f, cy + s * .32f, p);
                }
                break;
            }
            case SNOW: { // nuage et flocons : neige
                cloud(c, s * .9f, cx, cy - s * .08f);
                Paint.Style st = p.getStyle();
                p.setStyle(Paint.Style.FILL);
                for (int k = -1; k <= 1; k++) c.drawCircle(cx + k * s * .14f, cy + s * (k == 0 ? .30f : .24f), s * .035f, p);
                p.setStyle(st);
                break;
            }
            case STORM: { // nuage et éclair : orage
                cloud(c, s * .9f, cx, cy - s * .08f);
                q.moveTo(cx + s * .04f, cy + s * .12f); q.lineTo(cx - s * .06f, cy + s * .26f); q.lineTo(cx + s * .04f, cy + s * .26f);
                q.lineTo(cx - s * .05f, cy + s * .40f);
                c.drawPath(q, p);
                break;
            }
            case FOG: { // trois traits : brouillard
                c.drawLine(cx - s * .30f, cy - s * .14f, cx + s * .22f, cy - s * .14f, p);
                c.drawLine(cx - s * .22f, cy, cx + s * .30f, cy, p);
                c.drawLine(cx - s * .30f, cy + s * .14f, cx + s * .16f, cy + s * .14f, p);
                break;
            }
            case WIFI_OFF: { // ondes barrées : pas de réseau
                android.graphics.RectF w1 = new android.graphics.RectF(cx - s * .40f, cy - s * .28f, cx + s * .40f, cy + s * .52f);
                android.graphics.RectF w2 = new android.graphics.RectF(cx - s * .24f, cy - s * .12f, cx + s * .24f, cy + s * .36f);
                c.drawArc(w1, 225f, 90f, false, p);
                c.drawArc(w2, 225f, 90f, false, p);
                c.drawCircle(cx, cy + s * .24f, s * .035f, p);
                c.drawLine(cx - s * .34f, cy - s * .34f, cx + s * .34f, cy + s * .34f, p);
                break;
            }
            case BATTERY_LOW: { // pile presque vide (télécommande)
                android.graphics.RectF body = new android.graphics.RectF(cx - s * .36f, cy - s * .18f, cx + s * .28f, cy + s * .18f);
                c.drawRoundRect(body, s * .06f, s * .06f, p);
                c.drawLine(cx + s * .34f, cy - s * .07f, cx + s * .34f, cy + s * .07f, p);
                Paint.Style st = p.getStyle();
                p.setStyle(Paint.Style.FILL);
                c.drawRect(cx - s * .30f, cy - s * .11f, cx - s * .20f, cy + s * .11f, p);
                p.setStyle(st);
                break;
            }
            case UPDATE: { // flèche vers le bas dans un bac : mise à jour prête
                c.drawLine(cx, cy - s * .36f, cx, cy + s * .10f, p);
                c.drawLine(cx - s * .16f, cy - s * .06f, cx, cy + s * .10f, p);
                c.drawLine(cx + s * .16f, cy - s * .06f, cx, cy + s * .10f, p);
                c.drawLine(cx - s * .34f, cy + s * .20f, cx - s * .34f, cy + s * .34f, p);
                c.drawLine(cx - s * .34f, cy + s * .34f, cx + s * .34f, cy + s * .34f, p);
                c.drawLine(cx + s * .34f, cy + s * .34f, cx + s * .34f, cy + s * .20f, p);
                break;
            }
            case BULB: { // ampoule : lumière
                c.drawArc(new RectF(cx - s * .24f, cy - s * .36f, cx + s * .24f, cy + s * .12f), 125, 290, false, p);
                c.drawLine(cx - s * .13f, cy + s * .08f, cx - s * .10f, cy + s * .22f, p);
                c.drawLine(cx + s * .13f, cy + s * .08f, cx + s * .10f, cy + s * .22f, p);
                c.drawLine(cx - s * .10f, cy + s * .22f, cx + s * .10f, cy + s * .22f, p);
                c.drawLine(cx - s * .06f, cy + s * .34f, cx + s * .06f, cy + s * .34f, p);
                break;
            }
            case THERMO: { // thermomètre : chauffage, climatisation, température
                c.drawArc(new RectF(cx - s * .09f, cy - s * .38f, cx + s * .09f, cy - s * .20f), 180, 180, false, p);
                c.drawLine(cx - s * .09f, cy - s * .29f, cx - s * .09f, cy + s * .10f, p);
                c.drawLine(cx + s * .09f, cy - s * .29f, cx + s * .09f, cy + s * .10f, p);
                c.drawArc(new RectF(cx - s * .17f, cy + s * .04f, cx + s * .17f, cy + s * .38f), -60, 300, false, p);
                Paint.Style st = p.getStyle();
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy + s * .21f, s * .08f, p);
                p.setStyle(st);
                c.drawLine(cx, cy - s * .12f, cx, cy + s * .14f, p);
                break;
            }
            case SOFA: { // canapé : salon
                c.drawRoundRect(new RectF(cx - s * .26f, cy - s * .22f, cx + s * .26f, cy + s * .06f), s * .06f, s * .06f, p);
                c.drawRoundRect(new RectF(cx - s * .38f, cy - s * .04f, cx + s * .38f, cy + s * .20f), s * .08f, s * .08f, p);
                c.drawLine(cx - s * .30f, cy + s * .20f, cx - s * .30f, cy + s * .30f, p);
                c.drawLine(cx + s * .30f, cy + s * .20f, cx + s * .30f, cy + s * .30f, p);
                break;
            }
            case BED: { // lit : chambre
                c.drawLine(cx - s * .38f, cy - s * .26f, cx - s * .38f, cy + s * .28f, p);
                c.drawLine(cx - s * .38f, cy + s * .10f, cx + s * .38f, cy + s * .10f, p);
                c.drawLine(cx + s * .38f, cy - s * .02f, cx + s * .38f, cy + s * .28f, p);
                c.drawRoundRect(new RectF(cx - s * .30f, cy - s * .10f, cx - s * .10f, cy + s * .02f), s * .05f, s * .05f, p);
                c.drawLine(cx - s * .04f, cy - s * .02f, cx + s * .38f, cy - s * .02f, p);
                break;
            }
            case POT: { // casserole : cuisine
                c.drawRoundRect(new RectF(cx - s * .28f, cy - s * .08f, cx + s * .22f, cy + s * .26f), s * .06f, s * .06f, p);
                c.drawLine(cx + s * .22f, cy, cx + s * .38f, cy, p);
                c.drawLine(cx - s * .34f, cy - s * .08f, cx + s * .28f, cy - s * .08f, p);
                c.drawLine(cx - s * .10f, cy - s * .30f, cx - s * .10f, cy - s * .18f, p);
                c.drawLine(cx + s * .04f, cy - s * .30f, cx + s * .04f, cy - s * .18f, p);
                break;
            }
            case TABLE: { // table et assiette : salle à manger
                c.drawLine(cx - s * .38f, cy - s * .02f, cx + s * .38f, cy - s * .02f, p);
                c.drawLine(cx - s * .28f, cy - s * .02f, cx - s * .28f, cy + s * .30f, p);
                c.drawLine(cx + s * .28f, cy - s * .02f, cx + s * .28f, cy + s * .30f, p);
                c.drawArc(new RectF(cx - s * .14f, cy - s * .30f, cx + s * .14f, cy - s * .02f), 180, 180, false, p);
                break;
            }
            case DESK: { // écran sur un bureau : bureau
                c.drawRoundRect(new RectF(cx - s * .24f, cy - s * .32f, cx + s * .24f, cy), s * .04f, s * .04f, p);
                c.drawLine(cx, cy, cx, cy + s * .10f, p);
                c.drawLine(cx - s * .38f, cy + s * .10f, cx + s * .38f, cy + s * .10f, p);
                c.drawLine(cx - s * .30f, cy + s * .10f, cx - s * .30f, cy + s * .32f, p);
                c.drawLine(cx + s * .30f, cy + s * .10f, cx + s * .30f, cy + s * .32f, p);
                break;
            }
            case DOOR: { // porte : entrée
                c.drawRoundRect(new RectF(cx - s * .22f, cy - s * .36f, cx + s * .22f, cy + s * .34f), s * .04f, s * .04f, p);
                c.drawCircle(cx + s * .10f, cy, s * .03f, p);
                c.drawLine(cx - s * .34f, cy + s * .34f, cx + s * .34f, cy + s * .34f, p);
                break;
            }
            case TREE: { // arbre : jardin, terrasse
                c.drawCircle(cx, cy - s * .10f, s * .22f, p);
                c.drawLine(cx, cy + s * .12f, cx, cy + s * .36f, p);
                c.drawLine(cx, cy + s * .20f, cx - s * .10f, cy + s * .10f, p);
                break;
            }
            case GARAGE: { // maison à large porte : garage, cave
                q.moveTo(cx - s * .38f, cy - s * .06f); q.lineTo(cx, cy - s * .34f); q.lineTo(cx + s * .38f, cy - s * .06f);
                c.drawPath(q, p);
                c.drawLine(cx - s * .30f, cy - s * .10f, cx - s * .30f, cy + s * .32f, p);
                c.drawLine(cx + s * .30f, cy - s * .10f, cx + s * .30f, cy + s * .32f, p);
                for (int i = 0; i < 3; i++) c.drawLine(cx - s * .18f, cy + s * (.04f + i * .10f), cx + s * .18f, cy + s * (.04f + i * .10f), p);
                break;
            }
            case CROSS: { // croix seule : « Pas aimé »
                c.drawLine(cx - s * .22f, cy - s * .22f, cx + s * .22f, cy + s * .22f, p);
                c.drawLine(cx + s * .22f, cy - s * .22f, cx - s * .22f, cy + s * .22f, p);
                break;
            }
            case HEART: { // cœur : Ciné-Match (centré comme la loupe et l'étoile)
                q.moveTo(cx, cy + s * .31f);
                q.cubicTo(cx - s * .12f, cy + s * .21f, cx - s * .38f, cy + s * .04f, cx - s * .38f, cy - s * .11f);
                q.cubicTo(cx - s * .38f, cy - s * .26f, cx - s * .27f, cy - s * .34f, cx - s * .17f, cy - s * .34f);
                q.cubicTo(cx - s * .08f, cy - s * .34f, cx - s * .03f, cy - s * .29f, cx, cy - s * .21f);
                q.cubicTo(cx + s * .03f, cy - s * .29f, cx + s * .08f, cy - s * .34f, cx + s * .17f, cy - s * .34f);
                q.cubicTo(cx + s * .27f, cy - s * .34f, cx + s * .38f, cy - s * .26f, cx + s * .38f, cy - s * .11f);
                q.cubicTo(cx + s * .38f, cy + s * .04f, cx + s * .12f, cy + s * .21f, cx, cy + s * .31f);
                q.close();
                c.drawPath(q, p);
                break;
            }
            case STAR_SMALL: { // petite étoile : chambre d'enfant
                for (int i = 0; i < 5; i++) {
                    double o = -Math.PI / 2 + i * 2 * Math.PI / 5, in = o + Math.PI / 5;
                    if (i == 0) q.moveTo(cx + (float) Math.cos(o) * s * .34f, cy + (float) Math.sin(o) * s * .34f);
                    else q.lineTo(cx + (float) Math.cos(o) * s * .34f, cy + (float) Math.sin(o) * s * .34f);
                    q.lineTo(cx + (float) Math.cos(in) * s * .15f, cy + (float) Math.sin(in) * s * .15f);
                }
                q.close();
                c.drawPath(q, p);
                break;
            }
            case CHEVRON_RIGHT: { // › : d'autres éléments à droite
                c.drawLine(cx - s * .10f, cy - s * .24f, cx + s * .14f, cy, p);
                c.drawLine(cx + s * .14f, cy, cx - s * .10f, cy + s * .24f, p);
                break;
            }
            case PLUS:
            case MINUS: { // gros + et − : boutons du chauffage
                c.drawLine(cx - s * .30f, cy, cx + s * .30f, cy, p);
                if (t == PLUS) c.drawLine(cx, cy - s * .30f, cx, cy + s * .30f, p);
                break;
            }
            case DROP: { // goutte : humidité
                q.moveTo(cx, cy - s * .38f);
                q.cubicTo(cx + s * .10f, cy - s * .20f, cx + s * .28f, cy - s * .02f, cx + s * .28f, cy + s * .12f);
                q.cubicTo(cx + s * .28f, cy + s * .30f, cx + s * .14f, cy + s * .38f, cx, cy + s * .38f);
                q.cubicTo(cx - s * .14f, cy + s * .38f, cx - s * .28f, cy + s * .30f, cx - s * .28f, cy + s * .12f);
                q.cubicTo(cx - s * .28f, cy - s * .02f, cx - s * .10f, cy - s * .20f, cx, cy - s * .38f);
                q.close();
                c.drawPath(q, p);
                break;
            }
            case PLUG: { // fiche électrique : prise
                c.drawLine(cx - s * .10f, cy - s * .36f, cx - s * .10f, cy - s * .12f, p);
                c.drawLine(cx + s * .10f, cy - s * .36f, cx + s * .10f, cy - s * .12f, p);
                c.drawRoundRect(new RectF(cx - s * .22f, cy - s * .12f, cx + s * .22f, cy + s * .16f), s * .08f, s * .08f, p);
                c.drawLine(cx, cy + s * .16f, cx, cy + s * .38f, p);
                break;
            }
            case BLIND: { // store à lamelles : volet
                c.drawLine(cx - s * .34f, cy - s * .32f, cx + s * .34f, cy - s * .32f, p);
                for (int i = 0; i < 3; i++) c.drawLine(cx - s * .28f, cy - s * .16f + i * s * .15f, cx + s * .28f, cy - s * .16f + i * s * .15f, p);
                c.drawLine(cx, cy + s * .14f, cx, cy + s * .30f, p);
                c.drawCircle(cx, cy + s * .34f, s * .03f, p);
                break;
            }
            case FAN: { // hélice à trois pales : ventilateur
                for (int i = 0; i < 3; i++) {
                    double ang = -Math.PI / 2 + i * 2 * Math.PI / 3;
                    q.moveTo(cx + (float) Math.cos(ang) * s * .09f, cy + (float) Math.sin(ang) * s * .09f);
                    q.quadTo(cx + (float) Math.cos(ang + 0.9) * s * .30f, cy + (float) Math.sin(ang + 0.9) * s * .30f,
                            cx + (float) Math.cos(ang + 0.2) * s * .38f, cy + (float) Math.sin(ang + 0.2) * s * .38f);
                    q.quadTo(cx + (float) Math.cos(ang - 0.25) * s * .28f, cy + (float) Math.sin(ang - 0.25) * s * .28f,
                            cx + (float) Math.cos(ang) * s * .09f, cy + (float) Math.sin(ang) * s * .09f);
                }
                c.drawPath(q, p);
                break;
            }
            case PLAY: { // triangle : lecteur
                q.moveTo(cx - s * .16f, cy - s * .28f); q.lineTo(cx + s * .28f, cy); q.lineTo(cx - s * .16f, cy + s * .28f); q.close();
                c.drawPath(q, p);
                break;
            }
            case SWITCH: { // interrupteur à glissière : commutateur
                c.drawRoundRect(new RectF(cx - s * .36f, cy - s * .18f, cx + s * .36f, cy + s * .18f), s * .18f, s * .18f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx + s * .17f, cy, s * .07f, p);
                break;
            }
            case SOUND:
            case SOUND_OFF: { // haut-parleur et deux ondes : sons ; barré d'une croix : sons coupés
                q.moveTo(cx - s * .34f, cy - s * .10f); q.lineTo(cx - s * .20f, cy - s * .10f); q.lineTo(cx - s * .02f, cy - s * .28f);
                q.lineTo(cx - s * .02f, cy + s * .28f); q.lineTo(cx - s * .20f, cy + s * .10f); q.lineTo(cx - s * .34f, cy + s * .10f); q.close();
                c.drawPath(q, p);
                if (t == SOUND_OFF) {
                    c.drawLine(cx + s * .10f, cy - s * .12f, cx + s * .34f, cy + s * .12f, p);
                    c.drawLine(cx + s * .10f, cy + s * .12f, cx + s * .34f, cy - s * .12f, p);
                    break;
                }
                c.drawArc(new RectF(cx - s * .10f, cy - s * .16f, cx + s * .22f, cy + s * .16f), -50f, 100f, false, p);
                c.drawArc(new RectF(cx - s * .12f, cy - s * .32f, cx + s * .38f, cy + s * .32f), -50f, 100f, false, p);
                break;
            }
            case MIC: { // micro : recherche vocale
                android.graphics.RectF cap = new android.graphics.RectF(cx - s * .11f, cy - s * .38f, cx + s * .11f, cy + s * .02f);
                c.drawRoundRect(cap, s * .11f, s * .11f, p);
                android.graphics.RectF arc = new android.graphics.RectF(cx - s * .24f, cy - s * .3f, cx + s * .24f, cy + s * .16f);
                c.drawArc(arc, 20f, 140f, false, p);
                c.drawLine(cx, cy + s * .16f, cx, cy + s * .34f, p);
                c.drawLine(cx - s * .14f, cy + s * .34f, cx + s * .14f, cy + s * .34f, p);
                break;
            }
            case CLOSE: { // croix dans un cercle : fermer l'appli
                c.drawCircle(cx, cy, s * .36f, p);
                c.drawLine(cx - s * .13f, cy - s * .13f, cx + s * .13f, cy + s * .13f, p);
                c.drawLine(cx + s * .13f, cy - s * .13f, cx - s * .13f, cy + s * .13f, p);
                break;
            }
            case RESTART: { // flèche circulaire : redémarrer
                c.drawArc(new RectF(cx - s * .32f, cy - s * .32f, cx + s * .32f, cy + s * .32f), -60, 300, false, p);
                q.moveTo(cx + s * .06f, cy - s * .40f); q.lineTo(cx + s * .19f, cy - s * .28f); q.lineTo(cx + s * .03f, cy - s * .20f);
                c.drawPath(q, p);
                break;
            }
            case TRASH: { // corbeille : désinstaller
                c.drawLine(cx - s * .32f, cy - s * .22f, cx + s * .32f, cy - s * .22f, p);
                c.drawLine(cx - s * .10f, cy - s * .32f, cx + s * .10f, cy - s * .32f, p);
                q.moveTo(cx - s * .24f, cy - s * .22f); q.lineTo(cx - s * .19f, cy + s * .34f); q.lineTo(cx + s * .19f, cy + s * .34f); q.lineTo(cx + s * .24f, cy - s * .22f);
                c.drawPath(q, p);
                c.drawLine(cx - s * .06f, cy - s * .08f, cx - s * .06f, cy + s * .20f, p);
                c.drawLine(cx + s * .06f, cy - s * .08f, cx + s * .06f, cy + s * .20f, p);
                break;
            }
            case HDMI: { // trapèze aux coins du bas coupés, et sa languette
                q.moveTo(cx - s * .42f, cy - s * .19f); q.lineTo(cx + s * .42f, cy - s * .19f); q.lineTo(cx + s * .42f, cy + s * .04f);
                q.lineTo(cx + s * .28f, cy + s * .19f); q.lineTo(cx - s * .28f, cy + s * .19f); q.lineTo(cx - s * .42f, cy + s * .04f); q.close();
                c.drawPath(q, p);
                c.drawLine(cx - s * .23f, cy - s * .01f, cx + s * .23f, cy - s * .01f, p);
                break;
            }
            case AV: { // trois prises rondes
                p.setStrokeWidth(s * .055f);
                for (int i = -1; i <= 1; i++) {
                    p.setStyle(Paint.Style.STROKE);
                    c.drawCircle(cx + i * s * .32f, cy, s * .11f, p);
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(cx + i * s * .32f, cy, s * .035f, p);
                }
                break;
            }
            case VGA: {
                q.moveTo(cx - s * .42f, cy - s * .20f); q.lineTo(cx + s * .42f, cy - s * .20f); q.lineTo(cx + s * .32f, cy + s * .20f); q.lineTo(cx - s * .32f, cy + s * .20f); q.close();
                c.drawPath(q, p);
                p.setStyle(Paint.Style.FILL);
                for (int j = 0; j < 2; j++) for (int i = -2; i <= 2 - j; i++) c.drawCircle(cx + (i + j * .5f) * s * .12f, cy + (j - .5f) * s * .15f, s * .03f, p);
                break;
            }
            case SCART: {
                q.moveTo(cx - s * .42f, cy - s * .16f); q.lineTo(cx + s * .42f, cy - s * .16f); q.lineTo(cx + s * .42f, cy + s * .16f); q.lineTo(cx - s * .30f, cy + s * .16f); q.close();
                c.drawPath(q, p);
                for (int i = -2; i <= 2; i++) c.drawLine(cx + (i * .13f + .03f) * s, cy - s * .04f, cx + (i * .13f + .03f) * s, cy + s * .04f, p);
                break;
            }
            case DISPLAYPORT: { // rectangle, un coin coupé
                q.moveTo(cx - s * .42f, cy - s * .17f); q.lineTo(cx + s * .42f, cy - s * .17f); q.lineTo(cx + s * .42f, cy + s * .17f); q.lineTo(cx - s * .26f, cy + s * .17f); q.lineTo(cx - s * .42f, cy + s * .02f); q.close();
                c.drawPath(q, p);
                c.drawLine(cx - s * .20f, cy, cx + s * .24f, cy, p);
                break;
            }
            case ANTENNA: { // chaînes de la TV
                c.drawLine(cx, cy - s * .06f, cx, cy + s * .36f, p);
                for (int i = 1; i <= 2; i++) {
                    RectF o = new RectF(cx - s * .19f * i, cy - s * .06f - s * .19f * i, cx + s * .19f * i, cy - s * .06f + s * .19f * i);
                    c.drawArc(o, -45, 90, false, p);
                    c.drawArc(o, 135, 90, false, p);
                }
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy - s * .06f, s * .06f, p);
                break;
            }
            default: { // étincelle : ambiances
                q.moveTo(cx, cy - s * .38f); q.quadTo(cx + s * .04f, cy - s * .04f, cx + s * .38f, cy);
                q.quadTo(cx + s * .04f, cy + s * .04f, cx, cy + s * .38f);
                q.quadTo(cx - s * .04f, cy + s * .04f, cx - s * .38f, cy);
                q.quadTo(cx - s * .04f, cy - s * .04f, cx, cy - s * .38f);
                p.setStyle(Paint.Style.FILL);
                c.drawPath(q, p);
            }
        }
    }

    /** Contour d'un nuage (trois bosses et une base plate), au trait, centré en (cx, cy). */
    private void cloud(Canvas c, float s, float cx, float cy) {
        android.graphics.Path body = new android.graphics.Path();
        body.addCircle(cx - s * .17f, cy + s * .04f, s * .12f, android.graphics.Path.Direction.CW);
        body.addCircle(cx + s * .02f, cy - s * .06f, s * .17f, android.graphics.Path.Direction.CW);
        body.addCircle(cx + s * .20f, cy + s * .05f, s * .11f, android.graphics.Path.Direction.CW);
        android.graphics.Path base = new android.graphics.Path();
        base.addRoundRect(new RectF(cx - s * .29f, cy + s * .02f, cx + s * .31f, cy + s * .16f), s * .07f, s * .07f, android.graphics.Path.Direction.CW);
        body.op(base, android.graphics.Path.Op.UNION);
        // une seule forme : les cercles qui se chevauchent ne laissent pas de traits à l'intérieur
        android.graphics.Path out = new android.graphics.Path();
        out.op(body, android.graphics.Path.Op.UNION);
        c.drawPath(out, p);
    }

    @Override public void setAlpha(int a) { p.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
