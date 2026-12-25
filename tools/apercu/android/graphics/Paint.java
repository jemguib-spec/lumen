// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/apercu.sh : le strict nécessaire pour dessiner les paysages sur un ordinateur.
package android.graphics;
public class Paint {
    public static final int ANTI_ALIAS_FLAG = 1, FILTER_BITMAP_FLAG = 2, DITHER_FLAG = 4;
    public enum Style { FILL, STROKE }
    public enum Cap { ROUND, BUTT }
    int color = 0xFF000000; float width = 1; Style style = Style.FILL; Shader shader; ColorFilter filter; PorterDuffXfermode mode;
    public Paint() { }
    public Paint(int flags) { }
    public void setColor(int c) { color = c; }
    public void setAlpha(int a) { color = color & 0xFFFFFF | a << 24; }
    public void setStrokeWidth(float w) { width = w; }
    public void setStrokeCap(Cap c) { }
    public void setStyle(Style s) { style = s; }
    public void setShader(Shader s) { shader = s; }
    public void setColorFilter(ColorFilter f) { filter = f; }
    public void setXfermode(PorterDuffXfermode m) { mode = m; }
}
