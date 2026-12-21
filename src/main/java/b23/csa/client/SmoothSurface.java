package b23.csa.client;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/** Rasterizes all surface layers before applying a common antialiased silhouette. */
final class SmoothSurface {
    private SmoothSurface() {}

    static BufferedImage raster(int w, int h, int radius, int face, int tint, int rim,
                                boolean gloss, BufferedImage picture, int density,
                                int sidebar, int sidebarColor, int divider) {
        int r = RoundedBox.radius(w, h, radius);
        double scale = Math.min(density, 2048.0 / Math.max(w, h));
        var pixels = new BufferedImage(Math.max(1, (int)Math.round(w * scale)),
                Math.max(1, (int)Math.round(h * scale)), BufferedImage.TYPE_INT_ARGB);
        double sx = pixels.getWidth() / (double)w, sy = pixels.getHeight() / (double)h;
        var g = pixels.createGraphics();
        try {
            g.scale(sx, sy);
            quality(g);
            g.setColor(new Color(face, true));
            g.fillRect(0, 0, w, h);
            if (picture != null) {
                double zoom = Math.max(w / (double) picture.getWidth(), h / (double) picture.getHeight());
                int dw = (int) Math.ceil(picture.getWidth() * zoom), dh = (int) Math.ceil(picture.getHeight() * zoom);
                g.drawImage(picture, (w - dw) / 2, (h - dh) / 2, dw, dh, null);
                g.setColor(new Color(tint, true));
                g.fillRect(0, 0, w, h);
            }
            if (gloss) {
                g.setPaint(new GradientPaint(0, 0, new Color(0x28FFFFFF, true), 0, h, new Color(0x00FFFFFF, true)));
                g.fillRect(0, 0, w, h);
            }
            if (sidebar > 0 && sidebar < w) {
                g.setColor(new Color(sidebarColor, true));
                g.fillRect(0, 0, sidebar, h);
                g.setColor(new Color(divider, true));
                g.fillRect(sidebar, 1, 1, h - 2);
            }
            if (rim >>> 24 != 0) {
                g.setPaint(new GradientPaint(0, 0, new Color(rim, true), 0, h,
                        new Color((rim & 0xFFFFFF) | (rim >>> 24) / 3 << 24, true)));
                g.setStroke(new BasicStroke(1f));
                g.draw(new RoundRectangle2D.Double(0.5, 0.5, w - 1., h - 1., Math.max(0, 2 * r - 1), Math.max(0, 2 * r - 1)));
            }
            if (r > 0) {
                var mask = new BufferedImage(pixels.getWidth(), pixels.getHeight(), BufferedImage.TYPE_INT_ARGB);
                var m = mask.createGraphics();
                try {
                    quality(m);
                    m.setColor(Color.WHITE);
                    m.fill(new RoundRectangle2D.Double(0, 0, mask.getWidth(), mask.getHeight(), 2. * r * sx, 2. * r * sy));
                } finally { m.dispose(); }
                g.setTransform(new java.awt.geom.AffineTransform());
                g.setComposite(AlphaComposite.DstIn);
                g.drawImage(mask, 0, 0, null);
            }
        } finally { g.dispose(); }
        return pixels;
    }

    private static void quality(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    }
}
