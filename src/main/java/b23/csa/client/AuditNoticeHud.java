package b23.csa.client;

import b23.csa.storage.ChestKey;
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;

/** A separate HUD layer; vanilla action-bar messages are not overwritten. */
public final class AuditNoticeHud {
    private record Notice(ClientLevel level, ChestKey key, String message, long until) {}

    private static Path loadedPath;
    private static AuditNoticeSettings settings = AuditNoticeSettings.DEFAULT;
    private static Notice notice;

    private AuditNoticeHud() {}

    private static Path config(Minecraft client) {
        return client.gameDirectory.toPath().resolve("config/b23-csa-audit.properties");
    }

    static AuditNoticeSettings settings(Minecraft client) {
        Path path = config(client);
        if (!path.equals(loadedPath)) {
            try {
                settings = AuditNoticeSettings.load(path);
            } catch (IOException failure) {
                settings = AuditNoticeSettings.DEFAULT;
                System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read audit settings", failure);
            }
            loadedPath = path;
        }
        return settings;
    }

    static void save(Minecraft client, AuditNoticeSettings value) throws IOException {
        Path path = config(client);
        value.save(path);
        loadedPath = path;
        settings = value;
    }

    static void show(Minecraft client, ChestKey key, String items, long until) {
        var placement = settings(client);
        notice = new Notice(client.level, key, text(placement, items), until);
    }

    static String text(AuditNoticeSettings placement, String items) {
        return placement.message(Ui.text("audit.mixed", "%s"), items);
    }

    static void clear(ClientLevel level, ChestKey key) {
        if (notice != null && notice.level() == level && notice.key().equals(key)) notice = null;
    }

    static void expire(ClientLevel level, long now) {
        if (notice != null && (notice.level() != level || now >= notice.until())) notice = null;
    }

    public static void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (notice != null && client.level == notice.level() && client.gui.screen() == null
                && System.currentTimeMillis() < notice.until()) {
            draw(graphics, client.font, settings, notice.message());
        }
    }

    static void draw(GuiGraphicsExtractor graphics, Font font, AuditNoticeSettings placement, String message) {
        int width = graphics.guiWidth(), height = graphics.guiHeight();
        if (width < 24 || height < font.lineHeight + 10) return;
        var lines = font.split(Component.literal(message), Math.min(280, width - 18));
        if (lines.isEmpty()) return;
        int visibleLines = Math.min(lines.size(), (height - 16) / font.lineHeight);
        if (visibleLines == 0) return;
        int boxW = 0;
        for (int i = 0; i < visibleLines; i++) boxW = Math.max(boxW, font.width(lines.get(i)));
        boxW += 10;
        int boxH = visibleLines * font.lineHeight + 8;
        int x = AuditNoticeSettings.anchor(placement.x(), width, boxW);
        int y = AuditNoticeSettings.anchor(placement.y(), height, boxH);
        graphics.fill(x, y, x + boxW, y + boxH, 0xD91F1518);
        graphics.fill(x, y, x + 2, y + boxH, 0xFFFF5555);
        for (int i = 0; i < visibleLines; i++) {
            graphics.text(font, lines.get(i), x + 5, y + 4 + i * font.lineHeight, 0xFFFFDFDF);
        }
    }
}
