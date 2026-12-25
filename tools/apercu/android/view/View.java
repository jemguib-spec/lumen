// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/apercu.sh : le strict nécessaire pour dessiner les paysages sur un ordinateur.
package android.view;
public class View {
    public static final int LAYER_TYPE_HARDWARE = 2;
    public static int w = 1920, h = 1080;
    public View(android.content.Context c) { }
    public int getWidth() { return w; }
    public int getHeight() { return h; }
    public boolean isShown() { return true; }
    public void setLayerType(int t, android.graphics.Paint p) { }
    public void setWillNotDraw(boolean b) { }
    public void postInvalidateDelayed(long ms) { }
    public void postInvalidateOnAnimation() { }
    public void invalidate() { }
    public boolean postDelayed(Runnable r, long ms) { return true; }
    public boolean post(Runnable r) { r.run(); return true; }
    public boolean removeCallbacks(Runnable r) { return true; }
    protected void onDraw(android.graphics.Canvas c) { }
    public Anim animate() { return new Anim(); }
    public static class Anim { public Anim alpha(float a) { return this; } public Anim setDuration(long d) { return this; } public void start() { } }
}
