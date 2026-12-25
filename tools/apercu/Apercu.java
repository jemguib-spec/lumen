// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/apercu.sh : le strict nécessaire pour dessiner les paysages sur un ordinateur.
package com.lumen.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;

import java.io.File;
import java.util.Calendar;
import java.util.GregorianCalendar;

/**
 * Dessine un paysage avec le vrai code de Lumen, hors de la TV (voir tools/apercu.sh).
 * Arguments : scène moment code-météo température vent date(AAAA-MM-JJTHH) début images images/s préfixe échelle
 */
public final class Apercu {
    public static void main(String[] a) throws Exception {
        String[] d = a[5].split("[-T]");
        Calendar day = new GregorianCalendar(Integer.parseInt(d[0]), Integer.parseInt(d[1]) - 1, Integer.parseInt(d[2]), Integer.parseInt(d[3]), 0);
        Mood m = Mood.of(day, Integer.parseInt(a[2]), Integer.parseInt(a[3]), Integer.parseInt(a[4]), true);
        float k = Float.parseFloat(a[10]);
        SceneArt art = SceneArt.load(new Context(), "paysages/" + a[0] + "/" + a[1], m, k);
        if (art == null) throw new IllegalStateException("paysage introuvable");
        android.view.View.w = Math.round(1920 * k);
        android.view.View.h = Math.round(1080 * k);
        LivingScene s = new LivingScene(null, art, true);
        WeatherFx fx = new WeatherFx(null, m, art.period);
        int n = Integer.parseInt(a[7]), fps = Integer.parseInt(a[8]);
        long from = (long) (Float.parseFloat(a[6]) * 1000);
        for (long t = Math.max(0, from - 6000); t < from; t += 33) { SystemClock.now = t; fx.step(); } // la pluie est déjà installée
        for (int i = 0; i < n; i++) {
            SystemClock.now = from + i * 1000L / fps;
            Bitmap b = Bitmap.createBitmap(android.view.View.w, android.view.View.h, null);
            Canvas c = new Canvas(b);
            s.onDraw(c);
            fx.onDraw(c);
            java.awt.image.BufferedImage o = new java.awt.image.BufferedImage(b.getWidth(), b.getHeight(), java.awt.image.BufferedImage.TYPE_3BYTE_BGR);
            o.createGraphics().drawImage(b.image(), 0, 0, null);
            if (n == 1) javax.imageio.ImageIO.write(o, "png", new File(a[9] + ".png"));
            else System.out.write(((java.awt.image.DataBufferByte) o.getRaster().getDataBuffer()).getData());
        }
        System.out.flush();
    }
}
