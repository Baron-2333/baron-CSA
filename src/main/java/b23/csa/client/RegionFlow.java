package b23.csa.client;

import b23.csa.storage.CatalogStore;
import b23.csa.storage.WarehouseRegion;
import b23.csa.storage.WarehouseRegions;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

public final class RegionFlow {
    public static final int STATUS_COLOR = 0xFFB9C9D8;
    public static final int SUCCESS_COLOR = 0xFFA5E5BE;
    public static final int ERROR_COLOR = 0xFFFFA5A5;

    private record Session(IntegratedServer server, ClientLevel level, WarehouseRegions store, CatalogStore catalog,
                           RegionSelection draft, String name) {
        boolean valid(Minecraft client) {
            return client.getSingleplayerServer() == server && !server.isPublished()
                    && client.level == level && client.player != null;
        }
    }

    private static Session active;
    private static String lastHint;
    private static int refresh;
    private RegionFlow() {}

    static void open(Minecraft client, Screen parent, boolean startNaming) {
        var server = client.getSingleplayerServer();
        var level = client.level;
        if (server == null || server.isPublished() || level == null || client.player == null) return;
        var session = new Session(server, level, new WarehouseRegions(server.getWorldPath(LevelResource.ROOT)),
                new CatalogStore(server.getWorldPath(LevelResource.ROOT)), null, "");
        client.gui.setScreen(new RegionScreen(session.store(), session.catalog(), () -> session.valid(client),
                name -> begin(client, fresh(session, name)), () -> client.gui.setScreen(parent),
                Component.empty(), STATUS_COLOR, startNaming));
    }

    private static void begin(Minecraft client, Session session) {
        if (!session.valid(client)) return;
        client.gui.setScreen(null);
        active = session;
        hint(client, "region.hint_first");
    }

    public static boolean plainModifiers(int modifiers) { return RegionSelection.plainModifiers(modifiers); }

    public static boolean isActive() { return active != null; }

    /** Handles F8 while a region selection is active. */
    public static boolean handle(Minecraft client, boolean escape) {
        Session session = active;
        if (session == null) return false;
        if (!session.valid(client) || client.gui.screen() != null || client.gui.overlay() != null) {
            active = null;
            return false;
        }
        if (escape) {
            active = null;
            client.gui.hud.setOverlayMessage(Ui.tr("region.cancelled"), false);
        } else {
            pick(client, session);
        }
        return true;
    }

    /** Handles left/right mouse presses during a region selection; true means the click is consumed. */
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
        var point = target(client, session.level());
        if (point == null || !session.draft().pick(point)) {
            hint(client, "region.no_block");
        } else if (session.draft().completed() != null) {
            complete(client, session);
        } else {
            hint(client, "region.hint_second");
        }
    }

    private static void complete(Minecraft client, Session session) {
        active = null;
        client.gui.hud.setOverlayMessage(Component.empty(), false);
        String name = session.name().strip();
        Component status;
        int color;
        try {
            if (session.store().create(name, session.draft().completed())) {
                client.gui.setScreen(new WarehouseScreen(session.store(), session.catalog(), () -> session.valid(client), name));
                client.gui.hud.setOverlayMessage(Ui.tr("region.saved", name), false);
                return;
            }
            status = Ui.tr("region.duplicate");
            color = ERROR_COLOR;
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not save warehouse region", failure);
            status = Ui.tr("region.write_error");
            color = ERROR_COLOR;
        }
        client.gui.setScreen(new RegionScreen(session.store(), session.catalog(), () -> session.valid(client),
                next -> begin(client, fresh(session, next)), () -> client.gui.setScreen(null), status, color, false));
    }

    public static void clearIfInterrupted(Minecraft client) {
        if (active != null && (!active.valid(client) || client.gui.screen() != null || client.gui.overlay() != null)) {
            active = null;
        } else if (active != null && --refresh <= 0) {
            hint(client, lastHint);
        }
    }

    public static void render(Minecraft client, LevelExtractor extractor) {
        var session = active;
        if (session == null || !session.valid(client) || client.gui.screen() != null || client.gui.overlay() != null) return;
        var preview = session.draft().preview(target(client, session.level()));
        if (preview == null) return;
        var bounds = new AABB(preview.minX(), preview.minY(), preview.minZ(),
                preview.maxX() + 1.0, preview.maxY() + 1.0, preview.maxZ() + 1.0);
        var collection = extractor.collectPerFrameMainThreadGizmos();
        try {
            Gizmos.cuboid(bounds.inflate(0.002), GizmoStyle.stroke(0xFFFFC45C, 2.0f), true).setAlwaysOnTop();
        } finally {
            collection.close();
        }
    }

    private static Session fresh(Session session, String name) {
        return new Session(session.server(), session.level(), session.store(), session.catalog(),
                new RegionSelection(session.level().dimension().identifier().toString()), name);
    }

    private static WarehouseRegion.Point target(Minecraft client, ClientLevel level) {
        if (!(client.hitResult instanceof BlockHitResult result) || result.getType() != HitResult.Type.BLOCK
                || !level.isLoaded(result.getBlockPos())) return null;
        var pos = result.getBlockPos();
        return new WarehouseRegion.Point(level.dimension().identifier().toString(), pos.getX(), pos.getY(), pos.getZ());
    }

    private static void hint(Minecraft client, String key) {
        lastHint = key.equals("region.no_block")
                ? (active.draft().hasFirst() ? "region.hint_second" : "region.hint_first") : key;
        refresh = key.equals("region.no_block") ? 35 : 40;
        client.gui.hud.setOverlayMessage(Ui.tr(key), false);
    }
}
