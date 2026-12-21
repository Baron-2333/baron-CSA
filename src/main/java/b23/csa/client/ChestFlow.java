package b23.csa.client;

import b23.csa.storage.CatalogStore;
import b23.csa.storage.ChestKey;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;

/** Shared, non-interacting world picker for category and explicit mixed storage. */
public final class ChestFlow {
    private record Session(IntegratedServer server, ClientLevel level, CatalogStore catalog, String region,
                           String category, BooleanSupplier stillValid, IntConsumer done, Set<ChestKey> bound) {
        boolean mixed() { return category == null; }
        boolean valid(Minecraft client) {
            return client.getSingleplayerServer() == server && !server.isPublished()
                    && client.level == level && client.player != null && stillValid.getAsBoolean();
        }
    }

    private static Session active;
    private static int refresh, addedCount;
    private ChestFlow() {}

    static void begin(Minecraft client, CatalogStore catalog, String region, String category, Runnable backToCategories) {
        var server = client.getSingleplayerServer();
        var level = client.level;
        BooleanSupplier valid = () -> server != null && client.getSingleplayerServer() == server && !server.isPublished()
                && level != null && client.level == level && client.player != null;
        begin(client, catalog, region, category, valid, count -> {
            Component status = count > 0 ? Ui.tr("chest.added_done", count) : Ui.tr("chest.none");
            int color = count > 0 ? RegionFlow.SUCCESS_COLOR : RegionFlow.STATUS_COLOR;
            client.gui.setScreen(new CategoryItemsScreen(catalog, region, category, valid, backToCategories, status, color));
        });
    }

    static void beginMixed(Minecraft client, CatalogStore catalog, String region, BooleanSupplier valid, IntConsumer done) {
        begin(client, catalog, region, null, valid, done);
    }

    private static void begin(Minecraft client, CatalogStore catalog, String region, String category,
                              BooleanSupplier valid, IntConsumer done) {
        var server = client.getSingleplayerServer();
        var level = client.level;
        if (server == null || server.isPublished() || level == null || client.player == null || !valid.getAsBoolean()) return;
        var bound = new HashSet<ChestKey>();
        try {
            for (var chest : category == null ? catalog.mixedChests(region) : catalog.chests(region, category)) bound.add(chest.key());
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read bound chests", failure);
        }
        client.gui.setScreen(null);
        active = new Session(server, level, catalog, region, category, valid, done, bound);
        addedCount = 0;
        refresh = 0;
        showAim(client, active);
    }

    public static boolean isActive() { return active != null; }

    /** Handles the panel key (pick aimed container) and Escape (finish) while picking. */
    public static boolean handle(Minecraft client, boolean escape) {
        Session session = current(client);
        if (session == null) return false;
        if (escape) {
            clear(client);
            session.done().accept(addedCount);
        } else pick(client, session);
        return true;
    }

    /** Consumes left/right clicks while picking so no block is used or broken. */
    public static boolean handleClick(Minecraft client, int button, int action) {
        Session session = current(client);
        if (session == null) return false;
        if (button != InputConstants.MOUSE_BUTTON_LEFT && button != InputConstants.MOUSE_BUTTON_RIGHT) return false;
        if (action == InputConstants.PRESS) pick(client, session);
        return true;
    }

    private static Session current(Minecraft client) {
        var session = active;
        if (session == null) return null;
        if (available(client, session)) return session;
        clear(client);
        return null;
    }

    private static boolean available(Minecraft client, Session session) {
        return session.valid(client) && client.gui.screen() == null && client.gui.overlay() == null;
    }

    private static void clear(Minecraft client) {
        active = null;
        client.gui.hud.setOverlayMessage(Component.empty(), false);
    }

    private static void pick(Minecraft client, Session session) {
        var found = target(client, session);
        if (found == null) {
            show(client, Ui.tr(session.mixed() ? "mixed.no_chest" : "chest.no_chest"), 35);
            return;
        }
        var chest = new CatalogStore.BoundChest(found.key(), found.kind().id());
        var aliases = found.other() == null ? List.<ChestKey>of()
                : List.of(ContainerLookup.key(session.level(), found.other()));
        int added;
        try {
            added = session.mixed() ? session.catalog().addMixedChests(session.region(), List.of(chest), aliases)
                    : session.catalog().addChests(session.region(), session.category(), List.of(chest), aliases);
        } catch (IllegalArgumentException conflict) {
            show(client, Ui.tr("mixed.conflict"), 35);
            return;
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not save storage chest", failure);
            show(client, Ui.tr("chest.write_error"), 35);
            return;
        }
        String kind = kindLabel(found.kind());
        String pos = position(found.key());
        session.bound().add(found.key());
        session.bound().addAll(aliases);
        if (added == 0) show(client, Ui.tr(session.mixed() ? "mixed.exists" : "chest.exists", kind, pos), 35);
        else {
            addedCount += added;
            show(client, Ui.tr("chest.added", kind, pos, addedCount), 30);
        }
    }

    public static void clearIfInterrupted(Minecraft client) {
        Session session = current(client);
        if (session != null && --refresh <= 0) {
            refresh = 15;
            showAim(client, session);
        }
    }

    /** Draws a bright outline around the aimed container; green when it is already bound here. */
    public static void render(Minecraft client, LevelExtractor extractor) {
        Session session = active;
        if (session == null || !available(client, session)) return;
        var found = target(client, session);
        if (found == null) return;
        int x1 = found.key().x();
        int y1 = found.key().y();
        int z1 = found.key().z();
        int x2 = found.other() == null ? x1 : found.other().getX();
        int y2 = found.other() == null ? y1 : found.other().getY();
        int z2 = found.other() == null ? z1 : found.other().getZ();
        var box = new AABB(Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                Math.max(x1, x2) + 1.0, Math.max(y1, y2) + 1.0, Math.max(z1, z2) + 1.0);
        int color = ContainerLookup.matchesAny(found, session.bound()) ? 0xFF66E2AA : 0xFFFFC45C;
        var collection = extractor.collectPerFrameMainThreadGizmos();
        try {
            Gizmos.cuboid(box.inflate(0.004), GizmoStyle.stroke(color, 2.0f), true).setAlwaysOnTop();
        } finally {
            collection.close();
        }
    }

    private static ContainerLookup.Found target(Minecraft client, Session session) {
        var found = ContainerLookup.find(session.level(), client.hitResult);
        return found == null || session.mixed() && !found.kind().transferSource() ? null : found;
    }

    private static void showAim(Minecraft client, Session session) {
        var found = target(client, session);
        if (found == null) {
            client.gui.hud.setOverlayMessage(Ui.tr(session.mixed() ? "mixed.hint" : "chest.hint"), false);
            return;
        }
        String key = ContainerLookup.matchesAny(found, session.bound())
                ? (session.mixed() ? "mixed.aim_bound" : "chest.aim_bound") : "chest.aim";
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
