package b23.csa.client;

import b23.csa.storage.CatalogStore;
import b23.csa.storage.ChestKey;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;

/** Aim-and-click selection of the one container a warehouse delivers collected items to. */
public final class OutputChestFlow {
    private record Session(IntegratedServer server, ClientLevel level, CatalogStore catalog, String region,
                           Runnable backTo, ChestKey current, boolean input, String dimension) {
        boolean valid(Minecraft client) {
            return client.getSingleplayerServer() == server && !server.isPublished()
                    && client.level == level && client.player != null;
        }
    }

    private static Session active;
    private static int refresh;
    private OutputChestFlow() {}

    static void begin(Minecraft client, CatalogStore catalog, String region, Runnable backTo) {
        begin(client, catalog, region, backTo, false, null);
    }

    static void beginInput(Minecraft client, CatalogStore catalog, String region, String dimension, Runnable backTo) {
        begin(client, catalog, region, backTo, true, dimension);
    }

    private static void begin(Minecraft client, CatalogStore catalog, String region, Runnable backTo, boolean input, String dimension) {
        var server = client.getSingleplayerServer();
        var level = client.level;
        if (server == null || server.isPublished() || level == null || client.player == null) return;
        ChestKey current = null;
        try {
            current = (input ? catalog.inputChest(region) : catalog.outputChest(region)).map(CatalogStore.BoundChest::key).orElse(null);
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read output chest", failure);
        }
        client.gui.setScreen(null);
        active = new Session(server, level, catalog, region, backTo, current, input, dimension);
        refresh = 0;
        showAim(client, active);
    }

    public static boolean isActive() { return active != null; }

    /** Handles the panel key (pick) and Escape (cancel) while selecting the output chest. */
    public static boolean handle(Minecraft client, boolean escape) {
        Session session = active;
        if (session == null) return false;
        if (!session.valid(client) || client.gui.screen() != null || client.gui.overlay() != null) {
            active = null;
            return false;
        }
        if (escape) {
            active = null;
            client.gui.hud.setOverlayMessage(Ui.tr(key(session, "cancelled")), false);
            if (session.backTo() != null) session.backTo().run();
        } else {
            pick(client, session);
        }
        return true;
    }

    /** Consumes left/right clicks while choosing so no block is used or broken. */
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
        var found = ContainerLookup.find(session.level(), client.hitResult);
        if (found == null) {
            show(client, Ui.tr(key(session, "no_chest")), 35);
            return;
        }
        if (found.kind() == ContainerLookup.Kind.SHULKER_BOX) {
            show(client, Ui.tr(key(session, "shulker")), 35);
            return;
        }
        try {
            var second = found.other() == null ? null : ContainerLookup.key(session.level(), found.other());
            var aliases = second == null ? java.util.List.<ChestKey>of() : java.util.List.of(second);
            if (session.input() && !found.key().dimension().equals(session.dimension())) {
                show(client, Ui.tr("input.dimension"), 35);
                return;
            }
            var binding = new CatalogStore.BoundChest(found.key(), found.kind().id());
            if (session.input()) session.catalog().setInputChest(session.region(), binding, aliases);
            else session.catalog().setOutputChest(session.region(), binding, aliases);
        } catch (IllegalArgumentException conflict) {
            show(client, Ui.tr("input.conflict"), 35);
            return;
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not save warehouse port", failure);
            show(client, Ui.tr(key(session, "write_error")), 35);
            return;
        }
        active = null;
        client.gui.hud.setOverlayMessage(Ui.tr(key(session, "saved"), ChestFlow.kindLabel(found.kind()),
                position(found.key())), false);
        if (session.backTo() != null) session.backTo().run();
    }

    public static void clearIfInterrupted(Minecraft client) {
        Session session = active;
        if (session == null) return;
        if (!session.valid(client) || client.gui.screen() != null || client.gui.overlay() != null) {
            active = null;
            return;
        }
        if (--refresh <= 0) {
            refresh = 15;
            showAim(client, session);
        }
    }

    public static void render(Minecraft client, LevelExtractor extractor) {
        Session session = active;
        if (session == null || !session.valid(client) || client.gui.screen() != null || client.gui.overlay() != null) return;
        var found = ContainerLookup.find(session.level(), client.hitResult);
        if (found == null || found.kind() == ContainerLookup.Kind.SHULKER_BOX) return;
        int x1 = found.key().x();
        int y1 = found.key().y();
        int z1 = found.key().z();
        int x2 = found.other() == null ? x1 : found.other().getX();
        int y2 = found.other() == null ? y1 : found.other().getY();
        int z2 = found.other() == null ? z1 : found.other().getZ();
        var box = new AABB(Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                Math.max(x1, x2) + 1.0, Math.max(y1, y2) + 1.0, Math.max(z1, z2) + 1.0);
        boolean current = found.key().equals(session.current());
        int color = current ? 0xFF66E2AA : 0xFFFFC45C;
        var collection = extractor.collectPerFrameMainThreadGizmos();
        try {
            Gizmos.cuboid(box.inflate(0.004), GizmoStyle.stroke(color, 2.0f), true).setAlwaysOnTop();
        } finally {
            collection.close();
        }
    }

    private static void showAim(Minecraft client, Session session) {
        var found = ContainerLookup.find(session.level(), client.hitResult);
        if (found == null) {
            client.gui.hud.setOverlayMessage(Ui.tr(key(session, "hint")), false);
            return;
        }
        if (found.kind() == ContainerLookup.Kind.SHULKER_BOX) {
            client.gui.hud.setOverlayMessage(Ui.tr(key(session, "shulker")), false);
            return;
        }
        String key = key(session, found.key().equals(session.current()) ? "same" : "aim");
        client.gui.hud.setOverlayMessage(Ui.tr(key, ChestFlow.kindLabel(found.kind()), position(found.key())), false);
    }

    private static void show(Minecraft client, Component text, int holdTicks) {
        refresh = holdTicks;
        client.gui.hud.setOverlayMessage(text, false);
    }

    private static String key(Session session, String suffix) {
        return (session.input() ? "input." : "output.") + suffix;
    }

    static String position(ChestKey chest) {
        return "(" + chest.x() + ", " + chest.y() + ", " + chest.z() + ")";
    }
}
