package b23.csa.client;

public final class SmoothTextTest {
    public static void main(String[] args) {
        vanillaFallbackGeometry();
        vanillaFallbackRouting();
        String text = "草方块 1个 64组 ABC";
        // Headless/non-CJK systems are valid: SmoothLabels must use Minecraft's font there.
        check(!SmoothText.supported("\uDBFF\uDFFF"), "Unassigned code point selects vanilla fallback");
        check(SmoothText.hasCjkFont() == SmoothText.supported("草方块 个组 0123456789 ABC"),
                "Fallback decision reflects actual installed glyph coverage");
        var raster = SmoothText.raster(text, 0xFF242932);
        boolean ink = false, antialiased = false;
        for (int y = 0; y < raster.image().getHeight(); y++) for (int x = 0; x < raster.image().getWidth(); x++) {
            int alpha = raster.image().getRGB(x, y) >>> 24;
            ink |= alpha == 255;
            antialiased |= alpha > 0 && alpha < 255;
        }
        check(ink && antialiased, "Chinese glyphs need smooth intermediate-alpha edges");
        check(raster.width() >= SmoothText.width(text), "Raster holds the measured mixed-language text");
        for (float scale : new float[]{.8f, 1f, 1.2f}) {
            var placement = SmoothText.place(raster.width(), raster.height(), 12, 20, 54, 8, true, scale);
            check(placement.x() >= 12 && placement.x() + placement.width() <= 66.01f
                    && placement.y() >= 20 && placement.y() + placement.height() <= 28.01f,
                    "Inventory label stays inside its row at all text scales");
            check(Math.abs(raster.image().getWidth() * placement.scale() - placement.width()) < .01f
                    && Math.abs(raster.image().getHeight() * placement.scale() - placement.height()) < .01f,
                    "Texture texels are converted to logical pixels exactly once");
        }
        for (int width : new int[]{0, 5, 12, 24, 40, 80, 200}) {
            String fitted = SmoothText.fit(text, width);
            check(SmoothText.width(fitted) <= width + .01f, "Fit uses the same metrics as rendering");
        }
        String repeated = "warm-cache-label";
        String first = SmoothText.fit(repeated, 42);
        int metricMisses = SmoothText.metricMisses(), fitMisses = SmoothText.fitMisses();
        for (int i = 0; i < 100; i++) {
            check(SmoothText.fit(repeated, 42).equals(first), "Fit cache preserves output");
            SmoothText.width(repeated);
        }
        check(SmoothText.metricMisses() == metricMisses && SmoothText.fitMisses() == fitMisses,
                "Repeated fit and width allocate no new TextLayout");
        for (int i = 0; i < 6000; i++) { SmoothText.width("metric-" + i); SmoothText.fit("fit-" + i, i % 90 + 1); }
        check(SmoothText.metricCacheSize() <= 4096 && SmoothText.fitCacheSize() <= 2048,
                "Measurement and fit LRU caches remain bounded");
        String pair = "草😀方块";
        String fitted = SmoothText.fit(pair, 25);
        check(fitted.isEmpty() || !Character.isHighSurrogate(fitted.charAt(fitted.length() - 1)), "Fit never splits a Unicode pair");
        System.out.println("PASS: system font " + SmoothText.family() + ", Chinese/Latin coverage, antialiasing and fit");
    }

    // Routing guard only; geometry assertions below exercise the production implementation.
    private static void vanillaFallbackRouting() {
        final String source;
        try {
            source = java.nio.file.Files.readString(java.nio.file.Path.of(
                    "src/main/java/b23/csa/client/SmoothLabels.java"));
        } catch (java.io.IOException e) {
            throw new AssertionError("Cannot inspect fallback routing", e);
        }
        String call = "drawVanilla(g, original, x, y, width, height, color, centered, preferredScale);";
        for (String reason : new String[]{"!SmoothText.hasCjkFont()", "!SmoothText.supported(text)",
                "!CACHE.canAdmit(estimate)", "!CACHE.put(key, entry, entry.pixels())"}) {
            int condition = source.indexOf(reason);
            int end = source.indexOf("return;", condition);
            check(condition >= 0 && end > condition && source.substring(condition, end).contains(call),
                    "Fallback reason uses the same complete-text, aligned entry point: " + reason);
        }
        check(!source.contains("plainSubstrByWidth"), "Vanilla fallback never truncates quantity digits");
        check(source.contains("SmoothText.vanillaPlacement(font.width(text), font.lineHeight,"),
                "Fallback uses tested production geometry and actual vanilla metrics");
        check(source.contains("g.text(font, text, 0, 0, color, false);"),
                "Fallback draws complete text at transformed origin without shadow");
    }

    private static void vanillaFallbackGeometry() {
        for (boolean centered : new boolean[]{false, true}) {
            var p = SmoothText.vanillaPlacement(30, 9, 12, 20, 54, 8, centered, .72f);
            close(p.scale(), .72f, "Vanilla pose keeps preferred .72 scale, not texture density scale");
            close(p.width(), 21.6f, "Vanilla width uses actual font metrics");
            close(p.height(), 6.48f, "Nine-pixel font fits eight-pixel inventory row");
            close(p.x(), centered ? 28.2f : 12, "Centered and left-aligned fallback origins");
            close(p.y(), 20.76f, "Fallback is vertically centered");
            var tall = SmoothText.vanillaPlacement(30, 9, 12, 20, 54, 8, centered, 1);
            close(tall.scale(), 8f / 9, "Height clamps actual nine-pixel font");
            close(tall.y(), 20, "Height-constrained fallback fills row exactly");
            // All digits must fit by scaling, not by clipping or adding an ellipsis.
            String quantity = "12345678901234567890";
            float realWidth = quantity.length() * 6;
            var longCount = SmoothText.vanillaPlacement(realWidth, 9, 12, 20, 24, 8, centered, .72f);
            close(longCount.scale(), .2f, "Long quantities shrink as a whole");
            close(realWidth * longCount.scale(), 24, "Entire quantity fits available width");
            close(longCount.x(), 12, "Width-constrained quantity starts at left bound");
            close(longCount.y(), 23.1f, "Width-constrained quantity remains vertically centered");
        }
    }

    private static void close(float actual, float expected, String message) {
        check(Math.abs(actual - expected) < .001f, message + ": " + actual + " != " + expected);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
