package b23.csa.client;

import b23.csa.storage.WarehouseRegion;
import b23.csa.storage.WarehouseRegions;
import net.minecraft.client.Minecraft;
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
    private record Session(IntegratedServer server, ClientLevel level, WarehouseRegions store, RegionSelection draft) {
        boolean valid(Minecraft client) {
            return client.getSingleplayerServer() == server && !server.isPublished()
                    && client.level == level && client.player != null;
        }
    }

    private static Session active;
    private static String lastHint;
    private static int refresh;
    private RegionFlow() {}

    static void open(Minecraft client, WarehouseScreen parent) {
        var server = client.getSingleplayerServer();
        var level = client.level;
        if (server == null || server.isPublished() || level == null || client.player == null) return;
        var session = new Session(server, level, new WarehouseRegions(server.getWorldPath(LevelResource.ROOT)),
                new RegionSelection(level.dimension().identifier().toString()));
        client.gui.setScreen(new RegionScreen(session.store(), null, () -> session.valid(client),
                () -> begin(client, fresh(session)), () -> client.gui.setScreen(parent)));
    }

    private static void begin(Minecraft client, Session session) {
        if (!session.valid(client)) return;
        client.gui.setScreen(null);
        active = session;
        hint(client, "first");
    }

    public static boolean plainModifiers(int modifiers) { return RegionSelection.plainModifiers(modifiers); }

    public static boolean handle(Minecraft client, boolean escape) {
        Session session = active;
        if (session == null) return false;
        if (!session.valid(client) || client.gui.screen() != null || client.gui.overlay() != null) {
            active = null;
            return false;
        }
        if (escape) {
            active = null;
            hint(client, "cancelled");
        } else if (session.draft().completed() != null) {
            active = null;
            client.gui.hud.setOverlayMessage(Component.empty(), false);
            client.gui.setScreen(new RegionScreen(session.store(), session.draft().completed(),
                    () -> session.valid(client), () -> begin(client, fresh(session)), () -> client.gui.setScreen(null)));
        } else if (!session.draft().pick(target(client, session.level()))) {
            hint(client, "no_block");
        } else {
            hint(client, session.draft().completed() == null ? "second" : "preview_ready");
        }
        return true;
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
            int color = session.draft().completed() == null ? 0xFFFFC45C : 0xFF66E2AA;
            Gizmos.cuboid(bounds.inflate(0.002), GizmoStyle.stroke(color, 2.0f), true).setAlwaysOnTop();
        } finally {
            collection.close();
        }
    }

    private static Session fresh(Session session) {
        return new Session(session.server(), session.level(), session.store(),
                new RegionSelection(session.level().dimension().identifier().toString()));
    }

    private static WarehouseRegion.Point target(Minecraft client, ClientLevel level) {
        if (!(client.hitResult instanceof BlockHitResult result) || result.getType() != HitResult.Type.BLOCK
                || !level.isLoaded(result.getBlockPos())) return null;
        var pos = result.getBlockPos();
        return new WarehouseRegion.Point(level.dimension().identifier().toString(), pos.getX(), pos.getY(), pos.getZ());
    }

    private static void hint(Minecraft client, String key) {
        lastHint = key.equals("no_block") ? (active.draft().hasFirst() ? "second" : "first") : key;
        refresh = key.equals("no_block") ? 35 : 40;
        client.gui.hud.setOverlayMessage(Component.translatable("b23_csa.region." + key), false);
    }
}
