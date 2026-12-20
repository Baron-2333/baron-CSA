package b23.csa.client;

import b23.csa.storage.CatalogStore;
import b23.csa.storage.ChestKey;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;

/** In-game container picking for one region category: aim/click chests, barrels or shulker boxes until Escape. */
public final class ChestFlow {
    private record Session(IntegratedServer server, ClientLevel level, CatalogStore catalog, String region,
                           String category, Runnable backToCategories, int added, Set<ChestKey> bound) {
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
        var bound = new HashSet<ChestKey>();
        try {
            for (var chest : catalog.chests(region, category)) bound.add(chest.key());
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read bound chests", failure);
        }
        client.gui.setScreen(null);
        active = new Session(server, level, catalog, region, category, backToCategories, 0, bound);
        refresh = 0;
        showAim(client, active);
    }

    public static boolean isActive() { return active != null; }

    /** Handles the panel key (pick aimed container) and Escape (finish) while picking. */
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

    /** Consumes left/right clicks while picking so no block is used or broken. */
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
            show(client, Ui.tr("chest.no_chest"), 35);
            return;
        }
        var chest = new CatalogStore.BoundChest(found.key(), found.kind().id());
        var aliases = found.other() == null ? List.<ChestKey>of()
                : List.of(ContainerLookup.key(session.level(), found.other()));
        int added;
        try {
            added = session.catalog().addChests(session.region(), session.category(), List.of(chest), aliases);
        } catch (IllegalArgumentException conflict) {
            show(client, Ui.tr("input.conflict"), 35);
            return;
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not save category chest", failure);
            show(client, Ui.tr("chest.write_error"), 35);
            return;
        }
        String kind = kindLabel(found.kind());
        String pos = position(found.key());
        if (added == 0) {
            show(client, Ui.tr("chest.exists", kind, pos), 35);
            return;
        }
        session.bound().add(found.key());
        if (found.other() != null) session.bound().add(ContainerLookup.key(session.level(), found.other()));
        active = new Session(session.server(), session.level(), session.catalog(), session.region(), session.category(),
                session.backToCategories(), session.added() + added, session.bound());
        show(client, Ui.tr("chest.added", kind, pos, active.added()), 30);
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

    /** Draws a bright outline around the aimed container; green when it is already in this category. */
    public static void render(Minecraft client, LevelExtractor extractor) {
        Session session = active;
        if (session == null || !session.valid(client) || client.gui.screen() != null || client.gui.overlay() != null) return;
        var found = ContainerLookup.find(session.level(), client.hitResult);
        if (found == null) return;
        int x1 = found.key().x();
        int y1 = found.key().y();
        int z1 = found.key().z();
        int x2 = found.other() == null ? x1 : found.other().getX();
        int y2 = found.other() == null ? y1 : found.other().getY();
        int z2 = found.other() == null ? z1 : found.other().getZ();
        var box = new AABB(Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                Math.max(x1, x2) + 1.0, Math.max(y1, y2) + 1.0, Math.max(z1, z2) + 1.0);
        int color = isBound(session, found) ? 0xFF66E2AA : 0xFFFFC45C;
        var collection = extractor.collectPerFrameMainThreadGizmos();
        try {
            Gizmos.cuboid(box.inflate(0.004), GizmoStyle.stroke(color, 2.0f), true).setAlwaysOnTop();
        } finally {
            collection.close();
        }
    }

    private static boolean isBound(Session session, ContainerLookup.Found found) {
        if (session.bound().contains(found.key())) return true;
        return found.other() != null && session.bound().contains(ContainerLookup.key(session.level(), found.other()));
    }

    private static void showAim(Minecraft client, Session session) {
        var found = ContainerLookup.find(session.level(), client.hitResult);
        if (found == null) {
            client.gui.hud.setOverlayMessage(Ui.tr("chest.hint"), false);
            return;
        }
        String key = isBound(session, found) ? "chest.aim_bound" : "chest.aim";
        client.gui.hud.setOverlayMessage(Ui.tr(key, kindLabel(found.kind()), position(found.key())), false);
    }

    private static void show(Minecraft client, Component text, int holdTicks) {
        refresh = holdTicks;
        client.gui.hud.setOverlayMessage(text, false);
    }

    static String kindLabel(ContainerLookup.Kind kind) {
        return Ui.text("chest.kind." + kind.id());
    }

    static String kindLabel(String id) {
        return switch (id) {
            case "chest", "double_chest", "barrel", "shulker_box", "container" -> Ui.text("chest.kind." + id);
            default -> id;
        };
    }

    private static String position(ChestKey chest) {
        return "(" + chest.x() + ", " + chest.y() + ", " + chest.z() + ")";
    }
}
