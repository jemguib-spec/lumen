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
import java.util.TimeZone;

/**
 * Dessine un paysage avec le vrai code de Lumen, hors de la TV (voir tools/apercu.sh).
 * Arguments : scène moment code-météo température vent date(AAAA-MM-JJTHH:MM) début images images/s préfixe échelle
 * Scène : plusieurs, séparées par des virgules, pour voir la caméra passer de l'une à l'autre ; -Dvisite=secondes passées dans chacune.
 * Moment : aube, jour, soir, nuit ; « soleil » pour la vraie lumière de cette date à Paris ; un nombre
 * d'heures (« 24 ») pour voir la lumière glisser à partir de cette date pendant la vidéo.
 */
public final class Apercu {
    public static void main(String[] a) throws Exception {
        String[] d = a[5].split("[-T:]");
        Calendar day = new GregorianCalendar(TimeZone.getTimeZone("Europe/Paris"));
        day.clear();
        day.set(Integer.parseInt(d[0]), Integer.parseInt(d[1]) - 1, Integer.parseInt(d[2]), Integer.parseInt(d[3]), d.length > 4 ? Integer.parseInt(d[4]) : 0);
        float k = Float.parseFloat(a[10]);
        android.view.View.w = Math.round(1920 * k);
        android.view.View.h = Math.round(1080 * k);
        int n = Integer.parseInt(a[7]), fps = Integer.parseInt(a[8]);
        long from = (long) (Float.parseFloat(a[6]) * 1000), start = day.getTimeInMillis();
        long[] when = a[1].matches("\\d+") ? lapse(day, Integer.parseInt(a[1]), n) : null;
        boolean real = when != null || a[1].equals("soleil");
        LivingScene s = null;
        WeatherFx fx = null;
        String key = "";
        String[] tour = a[0].split(",");
        int here = 0;
        float stay = Float.parseFloat(System.getProperty("visite", "10")), leave = Float.parseFloat(a[6]) + stay;
        for (int i = 0; i < n; i++) {
            if (when != null) day.setTimeInMillis(when[i]);
            Light l = real ? Light.at(day) : Light.of(a[1]);
            String now = l.from + ">" + l.to + Math.round(l.mix * 120) + "/" + day.get(Calendar.DAY_OF_YEAR);
            if (!now.equals(key)) { // en accéléré, on repeint bien plus souvent que la TV : pas de fondu à attendre
                key = now;
                Mood m = Mood.of(day, Integer.parseInt(a[2]), Integer.parseInt(a[3]), Integer.parseInt(a[4]), true);
                long t0 = System.nanoTime();
                SceneArt art = SceneArt.load(new Context(), "paysages/" + tour[here] + "/jour", l, m, k);
                if (art == null) throw new IllegalStateException("paysage introuvable");
                if (n == 1) System.err.println(a[0] + " " + l.key() + " : " + (System.nanoTime() - t0) / 1000000 + " ms");
                if (s != null) s.recycle();
                long keep = SystemClock.now;
                SystemClock.now = 0;
                s = new LivingScene(null, art, true);
                SystemClock.now = keep;
                if (fx == null) {
                    fx = new WeatherFx(null, m, l);
                    for (long t = Math.max(0, from - 6000); t < from; t += 33) { SystemClock.now = t; fx.step(); } // la pluie est déjà installée
                }
            }
            s.light(l);
            fx.light(l);
            SystemClock.now = from + i * 1000L / fps;
            if (here + 1 < tour.length && SystemClock.now >= leave * 1000) {
                leave += stay + LivingScene.TRIP_MS / 1000f;
                Mood m = Mood.of(day, Integer.parseInt(a[2]), Integer.parseInt(a[3]), Integer.parseInt(a[4]), true);
                s.travel(SceneArt.load(new Context(), "paysages/" + tour[++here] + "/jour", l, m, k), null);
            }
            Bitmap b = Bitmap.createBitmap(android.view.View.w, android.view.View.h, null);
            Canvas c = new Canvas(b);
            s.onDraw(c);
            fx.onDraw(c);
            java.awt.image.BufferedImage o = new java.awt.image.BufferedImage(b.getWidth(), b.getHeight(), java.awt.image.BufferedImage.TYPE_3BYTE_BGR);
            java.awt.Graphics2D g = o.createGraphics();
            g.drawImage(b.image(), 0, 0, null);
            if (when != null) { // l'heure, pour suivre
                g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setFont(new java.awt.Font("SansSerif", java.awt.Font.PLAIN, Math.round(44 * k)));
                g.setColor(new java.awt.Color(255, 255, 255, 215));
                int min = day.get(Calendar.MINUTE) / 5 * 5;
                g.drawString(String.format("%d:%02d", day.get(Calendar.HOUR_OF_DAY), min), 96 * k, 996 * k);
            }
            if (n == 1) javax.imageio.ImageIO.write(o, "png", new File(a[9] + ".png"));
            else System.out.write(((java.awt.image.DataBufferByte) o.getRaster().getDataBuffer()).getData());
        }
        System.out.flush();
    }

    /** Les instants à montrer : le temps court en pleine nuit et en plein jour, et s'attarde quand la lumière change. */
    private static long[] lapse(Calendar day, int hours, int n) {
        int minutes = hours * 60;
        double[] sum = new double[minutes + 1];
        long start = day.getTimeInMillis();
        Light last = Light.at(day);
        for (int m = 1; m <= minutes; m++) {
            day.setTimeInMillis(start + m * 60000L);
            Light l = Light.at(day);
            boolean moving = l.alt > Light.NIGHT && l.alt < Light.DAY;
            sum[m] = sum[m - 1] + .07 + (moving ? Math.abs(l.alt - last.alt) * 7 : 0);
            last = l;
        }
        long[] out = new long[n];
        for (int i = 0, m = 0; i < n; i++) {
            double want = sum[minutes] * i / Math.max(1, n - 1);
            while (m < minutes - 1 && sum[m + 1] < want) m++;
            out[i] = start + (long) ((m + (want - sum[m]) / (sum[m + 1] - sum[m])) * 60000);
        }
        return out;
    }
}
