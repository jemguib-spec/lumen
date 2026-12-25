// SPDX-License-Identifier: GPL-3.0-or-later
// Doublure d'Android pour tools/apercu.sh : le strict nécessaire pour dessiner les paysages sur un ordinateur.
package android.graphics;
import java.awt.image.BufferedImage;
/** Java ne lit pas le WebP : tools/apercu.sh a d'abord converti les images en PNG (mêmes noms). */
public class BitmapFactory {
    public static class Options { public int inSampleSize = 1, inDensity, inTargetDensity; public boolean inScaled, inMutable; }
    public static Bitmap decodeStream(java.io.InputStream in, Rect r, Options o) {
        try {
            BufferedImage s = javax.imageio.ImageIO.read(in);
            double k = 1.0 / Math.max(1, o.inSampleSize) * (o.inScaled ? o.inTargetDensity / (double) o.inDensity : 1);
            Bitmap b = Bitmap.createBitmap((int) Math.round(s.getWidth() * k), (int) Math.round(s.getHeight() * k), null);
            java.awt.Graphics2D g = b.im.createGraphics();
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(s, 0, 0, b.getWidth(), b.getHeight(), null);
            return b;
        } catch (java.io.IOException e) { return null; }
    }
}
