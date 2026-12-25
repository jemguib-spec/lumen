// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/apercu.sh : le strict nécessaire pour dessiner les paysages sur un ordinateur.
package android.graphics;
public class PorterDuffColorFilter extends ColorFilter {
    final int c;
    public PorterDuffColorFilter(int c, PorterDuff.Mode m) { this.c = c; if (m != PorterDuff.Mode.MULTIPLY) throw new IllegalArgumentException(); }
    int apply(int p) {
        return (p >>> 24) << 24 | ((p >> 16 & 255) * (c >> 16 & 255) / 255) << 16 | ((p >> 8 & 255) * (c >> 8 & 255) / 255) << 8 | (p & 255) * (c & 255) / 255;
    }
}
