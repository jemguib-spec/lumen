// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/film.sh : une image, point par point.
package android.graphics;
public class Bitmap {
    final int[] px; final int w, h;
    Bitmap(int[] p, int w, int h) { px = p; this.w = w; this.h = h; }
    public int getWidth() { return w; }
    public int getHeight() { return h; }
    public void recycle() { }
    public void getPixels(int[] o, int at, int stride, int x, int y, int w, int h) { System.arraycopy(px, 0, o, at, px.length); }
}
