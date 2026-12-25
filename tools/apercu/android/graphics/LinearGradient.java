// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/apercu.sh : le strict nécessaire pour dessiner les paysages sur un ordinateur.
package android.graphics;
public class LinearGradient extends Shader {
    final float x0, y0, x1, y1;
    public LinearGradient(float x0, float y0, float x1, float y1, int a, int b, TileMode t) { this(x0, y0, x1, y1, new int[]{a, b}, new float[]{0, 1}, t); }
    public LinearGradient(float x0, float y0, float x1, float y1, int[] c, float[] p, TileMode t) { this.x0 = x0; this.y0 = y0; this.x1 = x1; this.y1 = y1; this.c = c; this.p = p; }
    java.awt.Paint at(float a) { return new java.awt.LinearGradientPaint(x0, y0, x1, y1, p, colors(a)); }
}
