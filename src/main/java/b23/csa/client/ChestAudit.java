package b23.csa.client;

import b23.csa.storage.CatalogStore;
import b23.csa.storage.ChestKey;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;

/**
 * Audits bound category containers whenever the player opens them: records item counts, compares item ids
 * with the category list, and outlines the container in red for three seconds after closing if anything is foreign.
 */
public final class ChestAudit {
    private static final long HIGHLIGHT_MS = 3000L;

    public interface TrackedMenus {
        void b23csa$opened(AbstractContainerMenu before, BlockHitResult hit, ServerLevel level);
    }

    public record Opened(IntegratedServer server, ContainerLookup.Found found) {}

    private record Highlight(ClientLevel level, ChestKey key, BlockPos other, long until) {}

    private static final AuditIssues ISSUES = new AuditIssues();
    private static IntegratedServer world;
    private static final List<Highlight> HIGHLIGHTS = new ArrayList<>();

    private ChestAudit() {}

    static List<AuditIssues.Entry> issues(Minecraft client) {
        return syncWorld(client) ? ISSUES.latest() : List.of();
    }

    private static boolean syncWorld(Minecraft client) {
        var server = client.getSingleplayerServer();
        if (server != null && server.isPublished()) server = null;
        if (world != server) {
            world = server;
            ISSUES.clear();
            HIGHLIGHTS.clear();
            AuditNoticeHud.expire(null, Long.MAX_VALUE);
        }
        return world != null;
    }

    public static void tick(Minecraft client) {
        if (!syncWorld(client)) return;
        long now = System.currentTimeMillis();
        HIGHLIGHTS.removeIf(highlight -> now >= highlight.until() || highlight.level() != client.level);
        AuditNoticeHud.expire(client.level, now);
    }

    public static Opened capture(ServerLevel level, AbstractContainerMenu menu, BlockHitResult hit) {
        if (!(level.getServer() instanceof IntegratedServer server) || server.isPublished()) return null;
        if (!(menu instanceof ChestMenu) && !(menu instanceof ShulkerBoxMenu)) return null;
        var found = ContainerLookup.find(level, hit);
        return found == null ? null : new Opened(server, found);
    }

    /** Called on the integrated server thread before vanilla removes the opened menu. */
    public static void onClosed(ServerPlayer player, Opened opened, AbstractContainerMenu menu) {
        if (opened.server().isPublished() || player.level().getServer() != opened.server()
                || !player.level().dimension().identifier().toString().equals(opened.found().key().dimension())) return;
        var counts = scan(menu);
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> finish(client, opened, counts));
    }

    private static Map<String, Integer> scan(AbstractContainerMenu menu) {
        int slots = menu instanceof ChestMenu chest ? chest.getRowCount() * 9 : 27;
        int size = Math.min(slots, menu.slots.size());
        var counts = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < size; i++) {
            var stack = menu.slots.get(i).getItem();
            if (stack.isEmpty()) continue;
            var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (id != null) counts.merge(id.toString(), stack.getCount(), Integer::sum);
        }
        return counts;
    }

    private static void finish(Minecraft client, Opened opened, Map<String, Integer> counts) {
        if (!syncWorld(client) || world != opened.server()) return;
        var found = opened.found();
        var key = found.key();
        var kind = found.kind().id();
        Set<String> allowed = new HashSet<>();
        try {
            var catalog = new CatalogStore(world.getWorldPath(LevelResource.ROOT));
            var bindings = catalog.findChest(key);
            if (bindings.isEmpty() && found.other() != null) {
                var other = found.other();
                bindings = catalog.findChest(new ChestKey(key.dimension(), other.getX(), other.getY(), other.getZ()));
            }
            for (var binding : bindings) allowed.addAll(catalog.items(binding.region(), binding.category()));
            if (bindings.isEmpty()) counts = Map.of();
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not audit opened container", failure);
            return;
        }
        var unexpected = ISSUES.update(key, kind, counts, allowed);
        HIGHLIGHTS.removeIf(highlight -> highlight.key().equals(key));
        if (unexpected.isEmpty()) {
            AuditNoticeHud.clear(client.level, key);
            return;
        }
        System.getLogger("B23-CSA").log(System.Logger.Level.INFO, "Container audit " + kind + " "
                + key.dimension() + " " + AuditIssues.position(key) + " unexpected=" + unexpected);
        if (client.level == null || !key.dimension().equals(client.level.dimension().identifier().toString())) return;
        long until = System.currentTimeMillis() + HIGHLIGHT_MS;
        HIGHLIGHTS.add(new Highlight(client.level, key, found.other(), until));
        AuditNoticeHud.show(client, key, until);
    }

    /** Red outline for containers that were found with foreign items for three seconds after closing. */
    public static void render(Minecraft client, LevelExtractor extractor) {
        if (HIGHLIGHTS.isEmpty() || client.level == null) return;
        long now = System.currentTimeMillis();
        HIGHLIGHTS.removeIf(highlight -> now >= highlight.until() || highlight.level() != client.level);
        if (HIGHLIGHTS.isEmpty()) return;
        var collection = extractor.collectPerFrameMainThreadGizmos();
        try {
            for (var highlight : HIGHLIGHTS) {
                var key = highlight.key();
                var other = highlight.other();
                int x2 = other == null ? key.x() : other.getX();
                int y2 = other == null ? key.y() : other.getY();
                int z2 = other == null ? key.z() : other.getZ();
                var box = new AABB(Math.min(key.x(), x2), Math.min(key.y(), y2), Math.min(key.z(), z2),
                        Math.max(key.x(), x2) + 1.0, Math.max(key.y(), y2) + 1.0, Math.max(key.z(), z2) + 1.0);
                Gizmos.cuboid(box.inflate(0.004), GizmoStyle.stroke(0xFFFF5555, 3.0f), true).setAlwaysOnTop();
            }
        } finally {
            collection.close();
        }
    }
}