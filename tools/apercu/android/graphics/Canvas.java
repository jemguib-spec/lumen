// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/apercu.sh : le strict nécessaire pour dessiner les paysages sur un ordinateur.
package android.graphics;
import java.awt.*;
import java.awt.geom.*;
public class Canvas {
    final Graphics2D g; final java.util.ArrayDeque<AffineTransform> stack = new java.util.ArrayDeque<>(); final Bitmap b;
    public Canvas(Bitmap b) {
        this.b = b; g = b.im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    }
    private final java.util.ArrayDeque<java.util.Optional<Shape>> clips = new java.util.ArrayDeque<>();
    public void save() { clips.push(java.util.Optional.ofNullable(g.getClip())); stack.push(g.getTransform()); }
    public void restore() { g.setTransform(stack.pop()); g.setClip(clips.pop().orElse(null)); }
    public boolean clipRect(float l, float t, float r, float bo) { g.clip(new Rectangle2D.Float(l, t, r - l, bo - t)); return true; }
    public void translate(float x, float y) { g.translate(x, y); }
    public void rotate(float d) { g.rotate(Math.toRadians(d)); }
    public void scale(float x, float y) { g.scale(x, y); }
    public void drawColor(int c) { g.setColor(new Color(c, true)); g.fillRect(0, 0, b.getWidth(), b.getHeight()); }
    /** Seul mode utile ici, DST_IN : garde la part a de ce qui est déjà peint. */
    public void drawColor(int c, PorterDuff.Mode m) {
        int a = c >>> 24; int[] p = b.raw();
        for (int i = 0; i < p.length; i++) { int v = 0; for (int s = 24; s >= 0; s -= 8) v = v << 8 | ((p[i] >>> s & 255) * a + 127) / 255; p[i] = v; }
    }
    public void drawBitmap(Bitmap i, float x, float y, Paint p) {
        if (p.mode == null || p.mode.m != PorterDuff.Mode.ADD) { drawBitmap(i, null, new RectF(x, y, x + i.getWidth(), y + i.getHeight()), p); return; }
        int a = p.color >>> 24, w = Math.min(b.getWidth(), i.getWidth()), h = Math.min(b.getHeight(), i.getHeight()); int[] d = b.raw(), s = i.raw();
        for (int r = 0; r < h; r++) for (int c = 0; c < w; c++) {
            int o = r * b.getWidth() + c, u = s[r * i.getWidth() + c], v = 0;
            for (int k = 24; k >= 0; k -= 8) v = v << 8 | Math.min(255, (d[o] >>> k & 255) + ((u >>> k & 255) * a + 127) / 255);
            d[o] = v;
        }
    }
    private void shape(Shape s, Paint p) {
        g.setComposite(AlphaComposite.SrcOver);
        if (p.shader != null) g.setPaint(p.shader.at((p.color >>> 24) / 255f)); else g.setColor(new Color(p.color, true));
        if (p.style == Paint.Style.STROKE) { g.setStroke(new BasicStroke(p.width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(s); } else g.fill(s);
    }
    public void drawCircle(float x, float y, float r, Paint p) { shape(new Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r), p); }
    public void drawOval(RectF r, Paint p) { shape(new Ellipse2D.Float(r.left, r.top, r.right - r.left, r.bottom - r.top), p); }
    public void drawRect(float l, float t, float r, float bo, Paint p) { shape(new Rectangle2D.Float(l, t, r - l, bo - t), p); }
    public void drawPath(Path q, Paint p) { shape(q.p, p); }
    public void drawLine(float a, float c, float d, float e, Paint p) {
        g.setComposite(AlphaComposite.SrcOver); g.setColor(new Color(p.color, true));
        g.setStroke(new BasicStroke(p.width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(new Line2D.Float(a, c, d, e));
    }
    public void drawLines(float[] l, int o, int n, Paint p) { for (int i = o; i < o + n; i += 4) drawLine(l[i], l[i + 1], l[i + 2], l[i + 3], p); }
    public void drawBitmap(Bitmap i, Rect s, Rect d, Paint p) { drawBitmap(i, s, new RectF(d.left, d.top, d.right, d.bottom), p); }
    public void drawBitmap(Bitmap i, Rect s, RectF d, Paint p) {
        g.setComposite(AlphaComposite.getInstance(p.mode != null && p.mode.m == PorterDuff.Mode.SRC_ATOP ? AlphaComposite.SRC_ATOP : AlphaComposite.SRC_OVER, (p.color >>> 24) / 255f));
        java.awt.image.BufferedImage im = i.with(p.filter);
        if (s != null) im = im.getSubimage(s.left, s.top, s.right - s.left, s.bottom - s.top);
        AffineTransform t = new AffineTransform(); t.translate(d.left, d.top); t.scale((d.right - d.left) / im.getWidth(), (d.bottom - d.top) / im.getHeight());
        g.drawImage(im, t, null);
    }
}
