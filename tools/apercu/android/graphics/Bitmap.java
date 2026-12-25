// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/apercu.sh : le strict nécessaire pour dessiner les paysages sur un ordinateur.
package android.graphics;
import java.awt.image.BufferedImage;
public class Bitmap {
    public static final int DENSITY_NONE = 0;
    public enum Config { ARGB_8888 }
    final BufferedImage im; ColorFilter last; BufferedImage tinted;
    Bitmap(BufferedImage i) { im = i; }
    public static Bitmap createBitmap(int w, int h, Config c) { return new Bitmap(new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE)); }
    public static Bitmap createBitmap(int[] px, int w, int h, Config c) { Bitmap b = createBitmap(w, h, c); b.im.setRGB(0, 0, w, h, px, 0, w); return b; }
    public Bitmap copy(Config c, boolean m) { return this; }
    public int getWidth() { return im.getWidth(); }
    public int getHeight() { return im.getHeight(); }
    public boolean isMutable() { return true; }
    public boolean isRecycled() { return false; }
    public void recycle() { }
    public void setHasAlpha(boolean a) { }
    public void prepareToDraw() { }
    public void setPixels(int[] px, int o, int stride, int x, int y, int w, int h) { im.setRGB(x, y, w, h, px, o, stride); }
    int[] raw() { return ((java.awt.image.DataBufferInt) im.getRaster().getDataBuffer()).getData(); }
    public void setDensity(int d) { }
    public BufferedImage image() { return im; }
    /** L'image passée au filtre de couleur, gardée pour les images suivantes. */
    BufferedImage with(ColorFilter f) {
        if (f == null) return im;
        if (f != last) {
            int[] q = raw(); // Java2D laisse parfois une couleur dépasser sa transparence : des points criards, qu'Android n'a pas
            for (int i = 0; i < q.length; i++) { int v = q[i], al = v >>> 24; if (al < 255) q[i] = al << 24 | Math.min(al, v >> 16 & 255) << 16 | Math.min(al, v >> 8 & 255) << 8 | Math.min(al, v & 255); }
            int w = im.getWidth(), h = im.getHeight(); int[] p = im.getRGB(0, 0, w, h, null, 0, w);
            for (int i = 0; i < p.length; i++) if (p[i] >>> 24 != 0) p[i] = f.apply(p[i]);
            tinted = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE); tinted.setRGB(0, 0, w, h, p, 0, w); last = f;
        }
        return tinted;
    }
}
