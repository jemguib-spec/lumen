// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/apercu.sh : le strict nécessaire pour dessiner les paysages sur un ordinateur.
package android.graphics;
public class ColorMatrix {
    float[] a = {1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0};
    public ColorMatrix() { }
    public ColorMatrix(float[] f) { a = f.clone(); }
    public void setSaturation(float s) {
        float i = 1 - s, r = .213f * i, g = .715f * i, b = .072f * i;
        a = new float[]{r + s, g, b, 0, 0, r, g + s, b, 0, 0, r, g, b + s, 0, 0, 0, 0, 0, 1, 0};
    }
    /** this = m x this */
    public void postConcat(ColorMatrix o) {
        float[] m = o.a, r = new float[20];
        for (int j = 0; j < 4; j++) for (int i = 0; i < 5; i++) {
            float v = i == 4 ? m[j * 5 + 4] : 0;
            for (int k = 0; k < 4; k++) v += m[j * 5 + k] * a[k * 5 + i];
            r[j * 5 + i] = v;
        }
        a = r;
    }
}
