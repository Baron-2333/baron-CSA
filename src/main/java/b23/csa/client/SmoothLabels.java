package b23.csa.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.awt.image.DataBufferInt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** Bounded render-thread cache for static labels; editable text remains with vanilla. */
final class SmoothLabels {
    private static final FrameLabelCache<Key, Entry> CACHE =
            new FrameLabelCache<>(384, 4_000_000L, 4096, 32_000_000L);
    private static long serial;
    private record Key(String text, int color) {}
    private record Entry(Identifier id, float width, float height, int pixels) {}
    private SmoothLabels() {}

    static void beginFrame(Minecraft mc) {
        CACHE.beginFrame(entry -> mc.getTextureManager().release(entry.id()));
    }

    static void draw(GuiGraphicsExtractor g, String text, float x, float y, float width, float height,
                     int color, boolean centered, float preferredScale) {
        if (text == null || text.isEmpty() || width <= 0 || height <= 0 || preferredScale <= 0 || color >>> 24 == 0) return;
        // Preserve the complete label for every vanilla path, including budget rejection.
        String original = text;
        if (!SmoothText.hasCjkFont() || !SmoothText.supported(text)) {
            drawVanilla(g, original, x, y, width, height, color, centered, preferredScale);
            return;
        }
        // Protect against enormous third-party display names before allocating textures.
        if (text.codePointCount(0, text.length()) > 512) text = text.substring(0, text.offsetByCodePoints(0, 512));
        text = SmoothText.fit(text, 1024);
        if (text.isEmpty()) return;
        var key = new Key(text, color);
        var entry = CACHE.get(key);
        var manager = Minecraft.getInstance().getTextureManager();
        if (entry == null) {
            // A single frame with pathological labels must not evict currently referenced entries.
            // Rejected labels use the vanilla font path instead of allocating a texture.
            long estimate = Math.max(1L, (long)text.codePointCount(0, text.length()) * 256L);
            if (!CACHE.canAdmit(estimate)) {
                drawVanilla(g, original, x, y, width, height, color, centered, preferredScale);
                return;
            }
            var raster = SmoothText.raster(text, color);
            int tw = raster.image().getWidth(), th = raster.image().getHeight();
            var argb = ((DataBufferInt)raster.image().getRaster().getDataBuffer()).getData();
            var nativeImage = new NativeImage(tw, th, false);
            DynamicTexture texture = null;
            var id = Identifier.fromNamespaceAndPath("b23_csa", "menu_label/" + (++serial));
            try {
                for (int row = 0, i = 0; row < th; row++) for (int col = 0; col < tw; col++)
                    nativeImage.setPixel(col, row, argb[i++]);
                texture = new DynamicTexture(() -> "B23-CSA smooth label", nativeImage);
                manager.register(id, texture);
            } catch (RuntimeException e) {
                if (texture == null) nativeImage.close(); else texture.close();
                throw e;
            }
            entry = new Entry(id, raster.width(), raster.height(), tw * th);
            if (!CACHE.put(key, entry, entry.pixels())) {
                manager.release(id);
                drawVanilla(g, original, x, y, width, height, color, centered, preferredScale);
                return;
            }
        }
        var placement = SmoothText.place(entry.width(), entry.height(), x, y, width, height, centered, preferredScale);
        var pose = g.pose(); pose.pushMatrix();
        try {
            pose.translate(placement.x(), placement.y()); pose.scale(placement.scale(), placement.scale());
            g.blit(manager.getTexture(entry.id()).getTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
                    0, 0, Math.round(entry.width() * 4), Math.round(entry.height() * 4), 0, 1, 0, 1);
            // The texture coordinates above are texels; the pose converts them to logical pixels.
        } finally { pose.popMatrix(); }
    }

    private static void drawVanilla(GuiGraphicsExtractor g, String text, float x, float y,
                                    float width, float height, int color, boolean centered, float preferredScale) {
        var font = Minecraft.getInstance().font;
        var placement = SmoothText.vanillaPlacement(font.width(text), font.lineHeight,
                x, y, width, height, centered, preferredScale);
        var pose = g.pose();
        pose.pushMatrix();
        try {
            pose.translate(placement.x(), placement.y());
            pose.scale(placement.scale(), placement.scale());
            g.text(font, text, 0, 0, color, false);
        } finally { pose.popMatrix(); }
    }
}
