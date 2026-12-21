package b23.csa.client;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;

public final class AppearanceTest {
    public static void main(String[] args) throws Exception {
        var yellow = new AppearanceConfig(0xFFFFFF, 0xFFE000, AppearanceConfig.Finish.TRANSLUCENT, 100, 100, 100, 5, "");
        check((yellow.buttonFace(false) & 255) <= 65, "Yellow accent stays visible on white instead of turning beige");
        var cyan = new AppearanceConfig(0x15191F, 0x00D5FF, AppearanceConfig.Finish.SOLID, 100, 100, 100, 0, "");
        check((cyan.buttonFace(false) & 255) >= 185, "Cyan accent stays visible on a dark panel");
        check(yellow.accentInk(yellow.buttonFace(false)) == 0xFF242932 && cyan.accentInk(0xFF192133) == 0xFFFFFFFF,
                "Customized buttons choose readable ink on light and dark fills");
        check(AppearanceConfig.DEFAULT.theme() == 0x457A4C && AppearanceConfig.DEFAULT.accent() == 0x64B37C
                && AppearanceConfig.DEFAULT.ui() == 85 && AppearanceConfig.DEFAULT.text() == 80
                && AppearanceConfig.DEFAULT.icons() == 125 && AppearanceConfig.DEFAULT.radius() == 5,
                "Requested green default preset is exact");
        check(AppearanceConfig.DEFAULT.finish() == AppearanceConfig.Finish.TRANSLUCENT, "Default keeps the glass appearance");
        check(AppearanceConfig.Finish.values().length == 2, "Only translucent and solid finishes are offered");
        Path dir = Path.of(args[0]);
        Path config = dir.resolve("appearance.properties");
        check(AppearanceConfig.load(config).equals(AppearanceConfig.DEFAULT), "fresh instance uses defaults");
        check(AppearanceConfig.color("#1A2b3C") == 0x1A2B3C, "hex RGB");
        try { AppearanceConfig.color("#xyz123"); throw new AssertionError("invalid color accepted"); }
        catch (IllegalArgumentException expected) { }
        var image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 0xFF2468AC);
        var output = new ByteArrayOutputStream();
        check(ImageIO.write(image, "png", output), "write fixture PNG");
        Files.createDirectories(dir);
        var png = Files.write(dir.resolve("测试背景.png"), output.toByteArray());
        var picture = AppearanceImage.read(png);
        check(picture.image().getRGB(0, 0) == 0xFF2468AC, "read color from local PNG");
        AppearanceImage.save(dir.resolve("backgrounds"), picture);
        check(Arrays.equals(picture.bytes(), Files.readAllBytes(dir.resolve("backgrounds").resolve(picture.name()))), "persist copy, not original path");
        byte[] oversized = output.toByteArray();
        oversized[18] = 8; oversized[19] = 1;
        rejectImage(Files.write(dir.resolve("oversized.png"), oversized));
        rejectImage(Files.writeString(dir.resolve("invalid.png"), "not a PNG"));
        var saved = new AppearanceConfig(0x192837, 0xAABBCC, AppearanceConfig.Finish.TRANSLUCENT, 135, 85, 125, 17, picture.name());
        saved.save(config);
        check(saved.equals(AppearanceConfig.load(config)), "appearance settings round trip");
        Files.writeString(config, "theme=#196AB0\nfinish=GLASS\nui=135\n");
        var old = AppearanceConfig.load(config);
        check(old.radius() == 0 && old.theme() == 0x196AB0 && old.ui() == 135
                && old.finish() == AppearanceConfig.Finish.TRANSLUCENT, "old settings retain values and default to square corners");
        for (String legacy : new String[]{"METAL", "MATTE", "GLASS"}) {
            Files.writeString(config, "theme=#193A58\naccent=#D3C847\nfinish=" + legacy
                    + "\nui=110\ntext=90\nicons=75\nradius=11\nimage=" + picture.name() + "\n");
            var migrated = AppearanceConfig.load(config);
            check(migrated.theme() == 0x193A58 && migrated.accent() == 0xD3C847 && migrated.ui() == 110
                    && migrated.text() == 90 && migrated.icons() == 75 && migrated.radius() == 11
                    && migrated.image().equals(picture.name()), "Finish migration preserves all customized fields");
            check(migrated.finish() == (legacy.equals("GLASS") ? AppearanceConfig.Finish.TRANSLUCENT : AppearanceConfig.Finish.SOLID),
                    "Old finishes migrate to one of the two new options");
            migrated.save(config);
            check(migrated.equals(AppearanceConfig.load(config)) && !Files.readString(config).contains("finish=" + legacy),
                    "Migrated finish saves under the new name and round trips");
        }
        Files.writeString(config, "");
        check(AppearanceConfig.load(config).equals(AppearanceConfig.DEFAULT), "Empty config uses the complete new preset");
        var solid = SmoothSurface.raster(80, 40, 5, 0xFF457A4C, 0, 0xFF64B37C, false, null, 3, 0, 0, 0);
        var glass = SmoothSurface.raster(80, 40, 5, 0xA8457A4C, 0, 0xB064B37C, true, null, 3, 0, 0, 0);
        check(solid.getRGB(120, 60) == 0xFF457A4C && (glass.getRGB(120, 60) >>> 24) < 255,
                "Solid is flat and opaque while translucent retains glass transparency");
        Files.writeString(config, "image=../background.png\n");
        check(AppearanceConfig.load(config).equals(AppearanceConfig.DEFAULT), "reject arbitrary config image paths");
        for (int width : new int[]{160, 240, 320, 640, 1280}) for (int height : new int[]{100, 150, 240, 720})
            for (int percent : new int[]{75, 100, 140}) {
                var v = AppearanceConfig.viewport(width, height, percent);
                check(v.width() >= 319 && v.height() >= 155 && v.pixel(v.width()) <= width && v.pixel(v.height()) <= height, "viewport fits screen");
                check(Math.abs(v.local(31 * v.scale()) - 31) < 1e-8, "render and mouse coordinates are inverse");
            }
        for (int h : new int[]{34, 44}) for (int percent : new int[]{60, 100, 125}) {
            float icon = Layout.stockIconSize(h, h == 44, true, percent);
            var tile = Layout.stockTile(0, 0, 36, h, h == 44, true, icon);
            check(tile.iconY() >= 1 && tile.iconY() + icon < tile.nameY()
                    && tile.totalY() + 8 <= h - 2, "scaled icon does not obscure stock counts");
        }
        cornersAndPicker();
        smoothSurface();
        System.out.println("PASS: appearance configuration, bounded PNG import and viewport transform");
    }
    private static void smoothSurface() {
        var png = new BufferedImage(6, 3, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 3; y++) for (int x = 0; x < 6; x++) png.setRGB(x, y, 0xFF185987);
        var skin = SmoothSurface.raster(320, 156, 20, 0xA8293044, 0x60293044, 0x8CC5EDFF,
                true, png, 3, 70, 0x580F1520, 0x5050CFEF);
        int w = skin.getWidth(), h = skin.getHeight();
        check(skin.getRGB(0, 0) >>> 24 == 0 && skin.getRGB(w - 1, 0) >>> 24 == 0
                && skin.getRGB(0, h - 1) >>> 24 == 0 && skin.getRGB(w - 1, h - 1) >>> 24 == 0,
                "sidebar and PNG are clipped at all four corners");
        boolean partialAlpha = false;
        for (int y = 0; y < 60; y++) for (int x = 0; x < 60; x++) {
            int alpha = skin.getRGB(x, y) >>> 24;
            partialAlpha |= alpha > 0 && alpha < 128;
        }
        check(partialAlpha && skin.getRGB(w / 2, h / 2) >>> 24 == 255, "rounded edges have antialiasing");
        for (int y = 12; y < h - 12; y++) {
            var prev = skin.getRGB(w / 2, y - 1);
            var next = skin.getRGB(w / 2, y);
            for (int channel = 0; channel < 24; channel += 8)
                check(Math.abs((prev >> channel & 255) - (next >> channel & 255)) <= 2, "glass highlight has no hard horizontal break");
        }
        var square = SmoothSurface.raster(120, 80, 0, 0xA8293044, 0, 0, true, null, 3, 0, 0, 0);
        check(square.getRGB(0, 0) >>> 24 > 0 && square.getRGB(150, 120) >>> 24 < 255,
                "square glass keeps square edges and stays translucent");
        System.out.println("PASS: antialiased glass, PNG/sidebar clipping and continuous highlight");
    }

    private static void cornersAndPicker() {
        for (int w : new int[]{4, 8, 21, 128}) for (int h : new int[]{4, 9, 22, 150})
            for (int radius = 0; radius <= AppearanceConfig.MAX_RADIUS; radius++) {
                int[][] whole = new int[h][w], layered = new int[h][w];
                paint(whole, w, h, radius, 0, false);
                int border = w == 4 || h == 4 ? 1 : 2;
                paint(layered, w, h, radius, border, true);
                check(Arrays.deepEquals(whole, layered), "frame and clipped image have no gaps or double coverage");
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                    check(whole[y][x] == whole[h - 1 - y][w - 1 - x], "all corners use the same mask");
                    if (radius == 0) check(whole[y][x] == 1, "radius zero covers square corners");
                }
            }
        for (int rgb : new int[]{0, 0xFFFFFF, 0x123456, 0xD4AC66, 0xFF0000, 0x00FF00, 0x0000FF})
            check(PickerColor.rgb(rgb).rgb() == rgb, "HEX and picker round trip");
        var hue = PickerColor.rgb(0).atHue(1.0 / 3);
        check(hue.atPlane(1, 0).rgb() == 0x00FF00 && hue.atPlane(-4, -1).rgb() == 0xFFFFFF
                && hue.atPlane(2, 3).rgb() == 0, "picker corners and drag clamping");
        System.out.println("PASS: rounded frame, PNG mask, old config migration and HSV picker");
    }

    private static void paint(int[][] pixels, int w, int h, int radius, int border, boolean frame) {
        RoundedBox.Band draw = (l, t, r, b) -> {
            check(l < r && t < b && l >= 0 && t >= 0 && r <= w && b <= h, "mask bands stay inside the panel");
            for (int y = t; y < b; y++) for (int x = l; x < r; x++) pixels[y][x]++;
        };
        int capped = RoundedBox.radius(w, h, radius);
        if (frame) RoundedBox.frame(0, 0, w, h, capped, border, draw);
        RoundedBox.bands(border, border, w - border, h - border, capped - border, draw);
    }
    private static void rejectImage(Path path) throws Exception {
        try { AppearanceImage.read(path); throw new AssertionError("Invalid PNG accepted"); }
        catch (IOException expected) { }
    }
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
