// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/apercu.sh : le strict nécessaire pour dessiner les paysages sur un ordinateur.
package android.graphics;
public class ColorMatrixColorFilter extends ColorFilter {
    final float[] a;
    public ColorMatrixColorFilter(ColorMatrix m) { a = m.a.clone(); }
    int apply(int p) {
        int r = p >> 16 & 255, g = p >> 8 & 255, b = p & 255, out = p >>> 24;
        for (int j = 0; j < 3; j++) out = out << 8 | Math.max(0, Math.min(255, Math.round(a[j * 5] * r + a[j * 5 + 1] * g + a[j * 5 + 2] * b + a[j * 5 + 4])));
        return out;
    }
}
