// SPDX-License-Identifier: GPL-3.0-or-later
// Le vrai moteur du vol (World, Flight, FilmLight), sans TV : écrit les appels OpenGL de chaque image demandée.
package com.lumen.launcher;

import java.io.*;
import java.util.*;

public class Film {
    private static final int PASSES = Integer.getInteger("passes", 14);

    /** Finesse de chaque passe : les deux tiers de l'image, comme sur une TV 4K rapide, ou -Dpasse=1080. */
    private static int base(int h) { return Integer.getInteger("passe", h * 2 / 3); }

    private static void shot(PrintStream out, String name, int i) {
        out.append(android.opengl.GLES20.out);
        android.opengl.GLES20.out.setLength(0);
        out.println("[\"image\",\"" + name + String.format("%05d", i) + "\"]");
        out.flush();
    }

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
                        world.frame(light, mood, Double.parseDouble(s[1]), w, h, h, base(h), a[2].equals("1"));
                        shot(out, "i", i);
                    }
                    i++;
                }
                continue;
            }
            String[] s = a[p].split(",");
            Calendar start = new GregorianCalendar();
            start.setTime(new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm").parse(s[6]));
            int images = Integer.parseInt(s[1]);
            double step = Double.parseDouble(s[3]), tick = Double.parseDouble(s[5]);
            boolean flows = images > 1 && Math.abs(step) <= .07; // un vrai plan filmé : chaque part en calcule un morceau d'un seul tenant
            int from = flows ? images * k / n : 0, to = flows ? images * (k + 1) / n : images;
            for (int i = from; i < to; i++) {
                if (!flows && count++ % n != k) continue;
                Calendar c = (Calendar) start.clone();
                c.add(Calendar.MILLISECOND, (int) (Double.parseDouble(s[7]) * 60000 * i));
                Mood mood = Mood.of(c, Integer.parseInt(s[8]), Integer.parseInt(s[9]), Integer.parseInt(s[10]), true);
                light.now(c, null, mood);
                if (Math.abs(light.shadowAz - shade) > .03f) { shade = light.shadowAz; world.shade(world.horizon(shade), world.shadeSize()); }
                world.flight.bats = mood.event == Mood.HALLOWEEN;
                // les passes d'avant, que l'image tisse avec la sienne (voir World.weave)
                for (int q = flows && i > from ? 0 : PASSES; q >= 0; q--) {
                    float tau = (float) ((Double.parseDouble(s[2]) + step * i - q / 30.0 + world.flight.lap) % world.flight.lap);
                    double t = Double.parseDouble(s[4]) + tick * i - q / 30.0;
                    world.flight.at(tau, t);
                    world.frame(light, mood, t, w, h, h, base(h), a[2].equals("1"));
                }
                shot(out, s[0], i);
            }
        }
        out.flush();
        System.exit(0);
    }
}
