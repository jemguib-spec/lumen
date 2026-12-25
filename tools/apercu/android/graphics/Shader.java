// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/apercu.sh : le strict nécessaire pour dessiner les paysages sur un ordinateur.
package android.graphics;
public class Shader {
    public enum TileMode { CLAMP }
    int[] c; float[] p;
    java.awt.Paint at(float alpha) { return null; }
    java.awt.Color[] colors(float alpha) {
        java.awt.Color[] o = new java.awt.Color[c.length];
        for (int i = 0; i < o.length; i++) o[i] = new java.awt.Color(c[i] >> 16 & 255, c[i] >> 8 & 255, c[i] & 255, Math.round((c[i] >>> 24) * alpha));
        return o;
    }
}
