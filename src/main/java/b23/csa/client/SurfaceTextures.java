package b23.csa.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.LinkedHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import com.mojang.renderpearl.api.textures.FilterMode;

/** Render-thread cache. Never discard textures referenced by the current GUI frame. */
final class SurfaceTextures {
    private static final int PIXEL_BUDGET = 10_000_000;
    private static final int ENTRY_BUDGET = 128;
    private static final LinkedHashMap<Skin, Entry> CACHE = new LinkedHashMap<>(32, .75f, true);
    private static long serial;
    private static int pixels;
    private SurfaceTextures() {}

    private record Skin(int w, int h, int radius, int face, int tint, int rim, boolean gloss, BufferedImage image,
                        int sidebar, int sidebarColor, int divider) {}
    private record Entry(Identifier id, int pixels) {}

    static void beginFrame(Minecraft mc) {
        var picture = Appearance.backgroundImage();
        var stale = CACHE.entrySet().iterator();
        while (stale.hasNext()) {
            var item = stale.next();
            if (item.getKey().image() != null && item.getKey().image() != picture) {
                mc.getTextureManager().release(item.getValue().id());
                pixels -= item.getValue().pixels();
                stale.remove();
            }
        }
        if (pixels <= PIXEL_BUDGET && CACHE.size() <= ENTRY_BUDGET) return;
        var entries = CACHE.values().iterator();
        while (entries.hasNext() && (pixels > PIXEL_BUDGET || CACHE.size() > ENTRY_BUDGET)) {
            var entry = entries.next();
            mc.getTextureManager().release(entry.id());
            pixels -= entry.pixels();
            entries.remove();
        }
    }

    static void draw(GuiGraphicsExtractor g, int x, int y, int r, int b, int radius,
                     int face, int tint, int rim, boolean gloss, BufferedImage image, int sidebar, int sidebarColor, int divider) {
        int w = r - x, h = b - y;
        if (w <= 0 || h <= 0) return;
        var key = new Skin(w, h, RoundedBox.radius(w, h, radius), face, tint, rim, gloss, image, sidebar, sidebarColor, divider);
        var entry = CACHE.get(key);
        var manager = Minecraft.getInstance().getTextureManager();
        if (entry == null) {
            var raster = SmoothSurface.raster(w, h, key.radius(), face, tint, rim, gloss, image, 3, sidebar, sidebarColor, divider);
            int tw = raster.getWidth(), th = raster.getHeight();
            int[] argb = ((DataBufferInt)raster.getRaster().getDataBuffer()).getData();
            var data = new NativeImage(tw, th, false);
            DynamicTexture texture = null;
            var id = Identifier.fromNamespaceAndPath("b23_csa", "menu_surface/" + (++serial));
            try {
                for (int row = 0, i = 0; row < th; row++) for (int col = 0; col < tw; col++)
                    data.setPixel(col, row, argb[i++]);
                texture = new DynamicTexture(() -> "B23-CSA smooth menu", data);
                manager.register(id, texture);
            } catch (RuntimeException e) {
                if (texture == null) data.close(); else texture.close();
                throw e;
            }
            entry = new Entry(id, tw * th);
            CACHE.put(key, entry); pixels += entry.pixels();
        }
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        g.blit(manager.getTexture(entry.id()).getTextureView(), sampler, x, y, r, b, 0, 1, 0, 1);
    }
}
