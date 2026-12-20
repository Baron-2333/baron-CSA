package b23.csa.client;

import b23.csa.storage.CatalogStore;
import b23.csa.storage.ChestKey;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;

/** In-game chest picking for one region category: click chests until Escape. */
public final class ChestFlow {
    private record Session(IntegratedServer server, ClientLevel level, CatalogStore catalog, String region,
                           String category, Runnable backToCategories, int added) {
        boolean valid(Minecraft client) {
            return client.getSingleplayerServer() == server && !server.isPublished()
                    && client.level == level && client.player != null;
        }
    }

    private static Session active;
    private static int refresh;
    private ChestFlow() {}

    static void begin(Minecraft client, CatalogStore catalog, String region, String category, Runnable backToCategories) {
        var server = client.getSingleplayerServer();
        var level = client.level;
        if (server == null || server.isPublished() || level == null || client.player == null) return;
        client.gui.setScreen(null);
        active = new Session(server, level, catalog, region, category, backToCategories, 0);
        hint(client, "chest.hint");
    }

    public static boolean isActive() { return active != null; }

    /** Handles the panel key (pick aimed chest) and Escape (finish) while picking chests. */
    public static boolean handle(Minecraft client, boolean escape) {
        Session session = active;
        if (session == null) return false;
        if (!session.valid(client) || client.gui.screen() != null || client.gui.overlay() != null) {
            active = null;
            return false;
        }
        if (escape) finish(client, session);
        else pick(client, session);
        return true;
    }

    /** Consumes left/right clicks while picking chests so no block is used or broken. */
    public static boolean handleClick(Minecraft client, int button, int action) {
        Session session = active;
        if (session == null) return false;
        if (!session.valid(client) || client.gui.screen() != null || client.gui.overlay() != null) {
            active = null;
            return false;
        }
        if (button != InputConstants.MOUSE_BUTTON_LEFT && button != InputConstants.MOUSE_BUTTON_RIGHT) return false;
        if (action == InputConstants.PRESS) pick(client, session);
        return true;
    }

    private static void pick(Minecraft client, Session session) {
        var target = GameBindings.targetedChest(session.level(), client.hitResult);
        if (target == null) {
            hint(client, "chest.no_chest");
            return;
        }
        int added;
        try {
            added = session.catalog().addChests(session.region(), session.category(), List.of(target.position()));
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not save category chest", failure);
            hint(client, "chest.write_error");
            return;
        }
        if (added == 0) {
            hint(client, "chest.exists");
            return;
        }
        active = new Session(session.server(), session.level(), session.catalog(), session.region(), session.category(),
                session.backToCategories(), session.added() + added);
        refresh = 40;
        client.gui.hud.setOverlayMessage(Ui.tr("chest.added", position(target.position()), active.added()), false);
    }

    private static void finish(Minecraft client, Session session) {
        active = null;
        client.gui.hud.setOverlayMessage(Component.empty(), false);
        int count = session.added();
        Component status = count > 0 ? Ui.tr("chest.added_done", count) : Ui.tr("chest.none");
        int color = count > 0 ? RegionFlow.SUCCESS_COLOR : RegionFlow.STATUS_COLOR;
        client.gui.setScreen(new CategoryItemsScreen(session.catalog(), session.region(), session.category(),
                () -> session.valid(client), session.backToCategories(), status, color));
    }

    public static void clearIfInterrupted(Minecraft client) {
        if (active != null && (!active.valid(client) || client.gui.screen() != null || client.gui.overlay() != null)) {
            active = null;
        } else if (active != null && --refresh <= 0) {
            hint(client, "chest.hint");
        }
    }

    private static void hint(Minecraft client, String key) {
        refresh = 40;
        client.gui.hud.setOverlayMessage(Ui.tr(key), false);
    }

    private static String position(ChestKey chest) {
        return "(" + chest.x() + ", " + chest.y() + ", " + chest.z() + ")";
    }
}
