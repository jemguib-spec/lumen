// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/apercu.sh : le strict nécessaire pour dessiner les paysages sur un ordinateur.
package android.graphics;
public class RadialGradient extends Shader {
    final float x, y, r;
    public RadialGradient(float x, float y, float r, int[] c, float[] p, TileMode t) { this.x = x; this.y = y; this.r = r; this.c = c; this.p = p; }
    java.awt.Paint at(float a) { return new java.awt.RadialGradientPaint(x, y, r, p, colors(a)); }
}
