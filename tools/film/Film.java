// SPDX-License-Identifier: GPL-3.0-or-later
// Le vrai moteur du vol (World, Flight, FilmLight), sans TV : écrit les appels OpenGL de chaque image demandée.
package com.lumen.launcher;

import java.io.*;
import java.util.*;

public class Film {
    /**
     * Arguments : largeur, hauteur, qualité (1 grande, 0 réduite), petite TV (1 ou 0), part à calculer (k/n), puis un plan par argument :
     * nom,images,tour,parImage,horloge,parImage,date,minutesParImage,meteo,degres,vent
     * Un argument « @fichier » décrit un film image par image : tour horloge date(ms) meteo degres vent, la météo glisse d'une ligne à l'autre.
     * tour : secondes depuis le début du tour ; date : 2026-12-24T17:30, heure de Paris.
     */
    public static void main(String[] a) throws Exception {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Paris"));
        PrintStream out = new PrintStream(new BufferedOutputStream(new FileOutputStream(FileDescriptor.out), 1 << 20), false, "UTF-8");
        int w = Integer.parseInt(a[0]), h = Integer.parseInt(a[1]), k = Integer.parseInt(a[4].split("/")[0]), n = Integer.parseInt(a[4].split("/")[1]), count = 0;
        World world = new World(new android.content.Context(), a[3].equals("1"));
        System.err.printf(Locale.ROOT, "tour : %.0f s%n", world.flight.lap);
        FilmLight light = new FilmLight();
        float shade = 99;
        for (int p = 5; p < a.length; p++) {
            if (a[p].startsWith("@")) {
                int i = 0;
                float az = 99;
                for (String line : java.nio.file.Files.readAllLines(java.nio.file.Paths.get(a[p].substring(1)))) {
                    String[] s = line.split(" ");
                    Calendar c = Calendar.getInstance();
                    c.setTimeInMillis(Long.parseLong(s[2]));
                    Mood mood = Mood.of(c, Integer.parseInt(s[3]), Integer.parseInt(s[4]), Integer.parseInt(s[5]), true);
                    light.now(c, null, mood, i == 0 ? -1 : 1 / 8f); // le film est accéléré : la météo aussi
                    if (Math.abs(light.shadowAz - az) > .02f) az = light.shadowAz; // même carte d'ombres pour toutes les parts
                    if (i % n == k && i >= Integer.getInteger("de", 0) && i < Integer.getInteger("a", Integer.MAX_VALUE)) {
                        if (az != shade) { shade = az; world.shade(world.horizon(shade), world.shadeSize()); }
                        world.flight.at(Float.parseFloat(s[0]), Double.parseDouble(s[1]));
                        world.frame(light, mood, Double.parseDouble(s[1]), w, h, a[2].equals("1"));
                        out.append(android.opengl.GLES20.out);
                        android.opengl.GLES20.out.setLength(0);
                        out.println("[\"image\",\"i" + String.format("%05d", i) + "\"]");
                        out.flush();
                    }
                    i++;
                }
                continue;
            }
            String[] s = a[p].split(",");
            Calendar start = new GregorianCalendar();
            start.setTime(new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm").parse(s[6]));
            for (int i = 0; i < Integer.parseInt(s[1]); i++) {
                if (count++ % n != k) continue;
                Calendar c = (Calendar) start.clone();
                c.add(Calendar.MILLISECOND, (int) (Double.parseDouble(s[7]) * 60000 * i));
                Mood mood = Mood.of(c, Integer.parseInt(s[8]), Integer.parseInt(s[9]), Integer.parseInt(s[10]), true);
                light.now(c, null, mood);
                if (Math.abs(light.shadowAz - shade) > .03f) { shade = light.shadowAz; world.shade(world.horizon(shade), world.shadeSize()); }
                float tau = (float) ((Double.parseDouble(s[2]) + Double.parseDouble(s[3]) * i) % world.flight.lap);
                double t = Double.parseDouble(s[4]) + Double.parseDouble(s[5]) * i;
                world.flight.bats = mood.event == Mood.HALLOWEEN;
                world.flight.at(tau, t);
                world.frame(light, mood, t, w, h, a[2].equals("1"));
                out.append(android.opengl.GLES20.out);
                android.opengl.GLES20.out.setLength(0);
                out.println("[\"image\",\"" + s[0] + String.format("%05d", i) + "\"]");
                out.flush();
            }
        }
        out.flush();
        System.exit(0);
    }
}
