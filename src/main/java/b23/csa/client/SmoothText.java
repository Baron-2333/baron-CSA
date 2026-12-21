package b23.csa.client;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;

/** System-font layout for the mod's static labels. Does not replace Minecraft's editable text. */
final class SmoothText {
    private static final int DENSITY = 4;
    private static final FontRenderContext CONTEXT = new FontRenderContext(new AffineTransform(), true, true);
    private static final Font FONT = selectFont();
    private static final int MAX_METRICS = 4096, MAX_FIT = 2048;
    private static final LinkedHashMap<String, Float> WIDTHS = new LinkedHashMap<>(64, .75f, true);
    private static final LinkedHashMap<FitKey, String> FITS = new LinkedHashMap<>(64, .75f, true);
    private static int metricMisses, fitMisses;
    private record FitKey(String text, int availableBits) {}
    private SmoothText() {}

    record Raster(BufferedImage image, float width, float height) {}

    record Placement(float x, float y, float scale, float width, float height) {}

    static Placement place(float sourceWidth, float sourceHeight, float x, float y,
                           float width, float height, boolean centered, float preferredScale) {
        var logical = vanillaPlacement(sourceWidth, sourceHeight, x, y, width, height, centered, preferredScale);
        return new Placement(logical.x(), logical.y(), logical.scale() / DENSITY, logical.width(), logical.height());
    }

    /** Vanilla glyphs are already in logical pixels, unlike the supersampled label textures. */
    static Placement vanillaPlacement(float sourceWidth, float sourceHeight, float x, float y,
                                      float width, float height, boolean centered, float preferredScale) {
        float scale = Math.min(preferredScale, Math.min(width / Math.max(1, sourceWidth), height / Math.max(1, sourceHeight)));
        float dw = sourceWidth * scale, dh = sourceHeight * scale;
        return new Placement(centered ? x + (width - dw) / 2 : x, y + (height - dh) / 2,
                scale, dw, dh);
    }

    private static Font selectFont() {
        var installed = new HashSet<>(Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames(java.util.Locale.ROOT)));
        for (String family : new String[]{"Microsoft YaHei UI", "Microsoft YaHei", "Noto Sans CJK SC", "PingFang SC", "WenQuanYi Micro Hei", Font.DIALOG}) {
            var candidate = new Font(family, Font.PLAIN, 10 * DENSITY);
            if ((installed.contains(family) || family.equals(Font.DIALOG)) && candidate.canDisplayUpTo("草方块 个组 0123456789 ABC") == -1) return candidate;
        }
        return new Font(Font.DIALOG, Font.PLAIN, 10 * DENSITY);
    }

    static String family() { return FONT.getFamily(java.util.Locale.ROOT); }
    static boolean hasCjkFont() { return FONT.canDisplayUpTo("草方块 个组 0123456789 ABC") == -1; }
    static boolean supported(String text) { return FONT.canDisplayUpTo(text) == -1; }
    static int metricMisses() { return metricMisses; }
    static int fitMisses() { return fitMisses; }
    static int metricCacheSize() { return WIDTHS.size(); }
    static int fitCacheSize() { return FITS.size(); }

    static float width(String text) {
        if (text == null || text.isEmpty()) return 0;
        var cached = WIDTHS.get(text);
        if (cached != null) return cached;
        float result = new TextLayout(text, FONT, CONTEXT).getAdvance() / DENSITY;
        metricMisses++;
        WIDTHS.put(text, result);
        while (WIDTHS.size() > MAX_METRICS) WIDTHS.remove(WIDTHS.keySet().iterator().next());
        return result;
    }

    static String fit(String text, float available) {
        if (text == null || available <= 0) return "";
        var key = new FitKey(text, Float.floatToIntBits(available));
        var cached = FITS.get(key);
        if (cached != null) return cached;
        fitMisses++;
        String result = fitUncached(text, available);
        FITS.put(key, result);
        while (FITS.size() > MAX_FIT) FITS.remove(FITS.keySet().iterator().next());
        return result;
    }

    private static String fitUncached(String text, float available) {
        if (width(text) <= available) return text;
        String dots = "…";
        float dotWidth = width(dots);
        if (dotWidth > available) return "";
        int count = text.codePointCount(0, text.length());
        int low = 0, high = count;
        while (low < high) {
            int mid = low + (high - low + 1) / 2;
            int end = text.offsetByCodePoints(0, mid);
            if (width(text.substring(0, end)) + dotWidth <= available) low = mid;
            else high = mid - 1;
        }
        return text.substring(0, text.offsetByCodePoints(0, low)) + dots;
    }

    static Raster raster(String text, int argb) {
        var layout = new TextLayout(text.isEmpty() ? " " : text, FONT, CONTEXT);
        var line = FONT.getLineMetrics("草方块 Ag", CONTEXT);
        int pad = 4;
        int width = Math.max(1, (int)Math.ceil(layout.getAdvance()) + pad * 2);
        int height = Math.max(1, (int)Math.ceil(line.getAscent() + line.getDescent()) + pad * 2);
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setFont(FONT);
            g.setColor(new Color(argb, true));
            g.drawString(text, pad, pad + line.getAscent());
        } finally { g.dispose(); }
        return new Raster(image, width / (float)DENSITY, height / (float)DENSITY);
    }
}
