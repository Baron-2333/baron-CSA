package b23.csa.client;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** Client-thread owner of the saved and preview background textures. */
final class Appearance {
    private static final Identifier SAVED = Identifier.fromNamespaceAndPath("b23_csa", "appearance_saved");
    private static final Identifier PREVIEW = Identifier.fromNamespaceAndPath("b23_csa", "appearance_preview");
    private static Path loaded;
    private static AppearanceConfig saved = AppearanceConfig.DEFAULT;
    private static AppearanceConfig view;
    private static ImageTexture savedTexture, previewTexture;
    private static AppearanceImage.Picture savedPicture;
    private static AppearanceImage.Picture previewPicture;
    private record ImageTexture(Identifier id, int width, int height) {}
    private Appearance() {}

    static AppearanceConfig current() { return view == null ? saved : view; }
    static AppearanceConfig saved() { return saved; }
    static void load(Minecraft mc) {
        var file = mc.gameDirectory.toPath().resolve("config/b23-csa/appearance.properties");
        if (file.equals(loaded)) return;
        loaded = file;
        saved = AppearanceConfig.DEFAULT;
        savedPicture = null;
        clearPreview(mc);
        release(mc, savedTexture); savedTexture = null;
        try {
            saved = AppearanceConfig.load(file);
            if (!saved.image().isEmpty()) {
                var picture = AppearanceImage.read(images().resolve(saved.image()));
                if (!saved.image().equals(picture.name())) throw new IOException("Background data changed");
                savedTexture = upload(mc, SAVED, picture);
                savedPicture = picture;
            }
        } catch (IOException | RuntimeException e) { warn("Could not load appearance", e); }
    }

    static void preview(Minecraft mc, AppearanceConfig config, AppearanceImage.Picture picture) {
        if (picture != previewPicture) {
            if (picture == null) release(mc, previewTexture);
            previewTexture = picture == null ? null : upload(mc, unusedId(), picture);
            previewPicture = picture;
        }
        view = config;
    }

    static void clearPreview(Minecraft mc) {
        view = null;
        release(mc, previewTexture);
        previewTexture = null;
        previewPicture = null;
    }

    static void save(Minecraft mc, AppearanceConfig config, AppearanceImage.Picture picture) throws IOException {
        if (picture != null) AppearanceImage.save(images(), picture);
        config.save(loaded);
        if (picture != null) {
            release(mc, savedTexture);
            savedTexture = previewTexture;
            previewTexture = null;
            savedPicture = picture;
        } else if (config.image().isEmpty()) {
            release(mc, savedTexture); savedTexture = null;
            savedPicture = null;
        }
        saved = config;
        clearPreview(mc);
    }

    private static Path images() { return loaded.resolveSibling("backgrounds"); }
    private static void release(Minecraft mc, ImageTexture texture) { if (texture != null) mc.getTextureManager().release(texture.id()); }
    private static Identifier unusedId() {
        return savedTexture != null && PREVIEW.equals(savedTexture.id()) ? SAVED : PREVIEW;
    }
    private static ImageTexture upload(Minecraft mc, Identifier id, AppearanceImage.Picture picture) {
        var image = picture.image(); int w = image.getWidth(), h = image.getHeight();
        var pixels = new NativeImage(w, h, false);
        DynamicTexture texture = null;
        try {
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) pixels.setPixel(x, y, image.getRGB(x, y));
            texture = new DynamicTexture(() -> "B23-CSA background", pixels);
            mc.getTextureManager().register(id, texture);
            return new ImageTexture(id, w, h);
        } catch (RuntimeException e) {
            if (texture == null) pixels.close(); else texture.close();
            throw e;
        }
    }
    private static ImageTexture backgroundTexture() {
        return view == null ? savedTexture : view.image().isEmpty() ? null
                : previewTexture != null ? previewTexture : savedTexture;
    }
    static java.awt.image.BufferedImage backgroundImage() {
        if (current().image().isEmpty()) return null;
        var picture = view != null && previewPicture != null ? previewPicture : savedPicture;
        return picture == null ? null : picture.image();
    }

    static boolean background(GuiGraphicsExtractor g, int x, int y, int right, int bottom) {
        var texture = backgroundTexture();
        if (texture == null) return false;
        float panelRatio = (right - x) / (float) (bottom - y);
        float imageRatio = texture.width() / (float) texture.height();
        float u = Math.min(1, panelRatio / imageRatio), v = Math.min(1, imageRatio / panelRatio);
        g.blit(texture.id(), x, y, right, bottom, (1-u)*0.5f, (1+u)*0.5f, (1-v)*0.5f, (1+v)*0.5f);
        return true;
    }
    static void warn(String message, Exception e) { System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, message, e); }
}
