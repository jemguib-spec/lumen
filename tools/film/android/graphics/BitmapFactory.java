// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/film.sh : Java ne lit pas le WebP, tools/film.sh a converti les images en PNG (mêmes noms).
package android.graphics;
import java.awt.image.BufferedImage;
public class BitmapFactory {
    public static class Options { public int inSampleSize = 1; public boolean inScaled, inPremultiplied; }
    public static Bitmap decodeByteArray(byte[] b, int off, int len, Options o) {
        try {
            BufferedImage i = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(b));
            int s = Math.max(1, o.inSampleSize), w = i.getWidth() / s, h = i.getHeight() / s;
            int[] all = new int[i.getWidth() * i.getHeight()], out = new int[w * h];
            java.awt.image.Raster r = i.getRaster(); int n = r.getNumBands(); int[] row = new int[i.getWidth() * n];
            for (int y = 0; y < i.getHeight(); y++) { // les valeurs brutes, sans conversion de couleur
                r.getPixels(0, y, i.getWidth(), 1, row);
                for (int x = 0; x < i.getWidth(); x++) { int k = x * n, v = row[k]; all[y * i.getWidth() + x] = (n > 3 ? row[k + 3] : 255) << 24 | v << 16 | (n > 1 ? row[k + 1] : v) << 8 | (n > 2 ? row[k + 2] : v); }
            }
            if (s == 1) return new Bitmap(all, w, h);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) for (int c = 0; c < 32; c += 8) {
                int sum = 0; for (int q = 0; q < s * s; q++) sum += all[(y * s + q / s) * i.getWidth() + x * s + q % s] >>> c & 255;
                out[y * w + x] |= sum / (s * s) << c;
            }
            return new Bitmap(out, w, h);
        } catch (java.io.IOException e) { return null; }
    }
}
