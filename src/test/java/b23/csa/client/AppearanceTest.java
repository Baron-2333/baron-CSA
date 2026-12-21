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
        var saved = new AppearanceConfig(0x192837, 0xAABBCC, AppearanceConfig.Finish.GLASS, 135, 85, 125, 17, picture.name());
        saved.save(config);
        check(saved.equals(AppearanceConfig.load(config)), "appearance settings round trip");
        Files.writeString(config, "theme=#196AB0\nfinish=GLASS\nui=135\n");
        var old = AppearanceConfig.load(config);
        check(old.radius() == 0 && old.theme() == 0x196AB0 && old.ui() == 135
                && old.finish() == AppearanceConfig.Finish.GLASS, "old settings retain values and default to square corners");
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
        System.out.println("PASS: appearance configuration, bounded PNG import and viewport transform");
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
