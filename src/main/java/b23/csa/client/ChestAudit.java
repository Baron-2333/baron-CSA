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
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.GizmoStyle;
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

    private static final class Session {
        final ClientLevel level;
        final AbstractContainerScreen<?> screen;
        final ContainerLookup.Found found;
        final Set<String> allowed = new HashSet<>();
        final Map<String, Integer> counts = new LinkedHashMap<>();

        Session(ClientLevel level, AbstractContainerScreen<?> screen, ContainerLookup.Found found) {
            this.level = level;
            this.screen = screen;
            this.found = found;
        }
    }

    private record Highlight(ClientLevel level, ChestKey key, BlockPos other, long until) {}

    private static Session session;
    private static ContainerLookup.Found lastAimed;
    private static ClientLevel lastAimedLevel;
    private static final List<Highlight> HIGHLIGHTS = new ArrayList<>();

    private ChestAudit() {}

    public static void tick(Minecraft client) {
        long now = System.currentTimeMillis();
        HIGHLIGHTS.removeIf(highlight -> now >= highlight.until());
        Screen screen = client.gui.screen();
        AbstractContainerScreen<?> containerScreen = auditedScreen(screen);
        if (session == null && screen == null && client.level != null) {
            lastAimedLevel = client.level;
            lastAimed = ContainerLookup.find(client.level, client.hitResult);
        }
        if (session != null) {
            if (client.level != session.level) {
                session = null;
            } else if (containerScreen != session.screen) {
                finish(client, session);
                session = null;
            } else {
                scan(session);
            }
        }
        if (session == null && containerScreen != null && client.level != null) {
            start(client, containerScreen);
        }
    }

    private static AbstractContainerScreen<?> auditedScreen(Screen screen) {
        if (!(screen instanceof AbstractContainerScreen<?> containerScreen)) return null;
        AbstractContainerMenu menu = containerScreen.getMenu();
        return menu instanceof ChestMenu || menu instanceof ShulkerBoxMenu ? containerScreen : null;
    }

    private static void start(Minecraft client, AbstractContainerScreen<?> screen) {
        var server = client.getSingleplayerServer();
        if (server == null || server.isPublished()) return;
        var found = client.level == lastAimedLevel ? lastAimed : null;
        if (found == null) found = ContainerLookup.find(client.level, client.hitResult);
        if (found == null) return;
        try {
            var catalog = new CatalogStore(server.getWorldPath(LevelResource.ROOT));
            var bindings = new ArrayList<CatalogStore.ChestBinding>();
            bindings.addAll(catalog.findChest(found.key()));
            if (bindings.isEmpty() && found.other() != null) {
                bindings.addAll(catalog.findChest(ContainerLookup.key(client.level, found.other())));
            }
            if (bindings.isEmpty()) return;
            var next = new Session(client.level, screen, found);
            for (var binding : bindings) next.allowed.addAll(catalog.items(binding.region(), binding.category()));
            scan(next);
            session = next;
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not audit opened container", failure);
        }
    }

    private static void scan(Session current) {
        var menu = current.screen.getMenu();
        int size = Math.min(containerSlots(menu), menu.slots.size());
        var counts = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < size; i++) {
            var stack = menu.slots.get(i).getItem();
            if (stack.isEmpty()) continue;
            var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (id == null) continue;
            counts.merge(id.toString(), stack.getCount(), Integer::sum);
        }
        current.counts.clear();
        current.counts.putAll(counts);
    }

    private static int containerSlots(AbstractContainerMenu menu) {
        if (menu instanceof ChestMenu chest) return chest.getRowCount() * 9;
        if (menu instanceof ShulkerBoxMenu) return 27;
        return Math.max(0, menu.slots.size() - 36);
    }

    private static void finish(Minecraft client, Session completed) {
        scan(completed);
        var unexpected = new ArrayList<String>();
        int unexpectedTotal = 0;
        for (var entry : completed.counts.entrySet()) {
            if (!completed.allowed.contains(entry.getKey())) {
                unexpected.add(entry.getKey());
                unexpectedTotal += entry.getValue();
            }
        }
        int total = completed.counts.values().stream().mapToInt(Integer::intValue).sum();
        System.getLogger("B23-CSA").log(System.Logger.Level.INFO, "Container audit " + completed.found.kind().id()
                + " (" + completed.found.key().x() + ", " + completed.found.key().y() + ", "
                + completed.found.key().z() + ") counts=" + completed.counts + " unexpected=" + unexpected);
        if (unexpected.isEmpty()) {
            client.gui.hud.setOverlayMessage(Ui.tr("audit.ok", total), false);
            return;
        }
        HIGHLIGHTS.removeIf(highlight -> highlight.key().equals(completed.found.key()));
        HIGHLIGHTS.add(new Highlight(completed.level, completed.found.key(), completed.found.other(),
                System.currentTimeMillis() + HIGHLIGHT_MS));
        client.gui.hud.setOverlayMessage(Ui.tr("audit.mixed", describe(unexpected, completed.counts)), false);
    }

    private static String describe(List<String> ids, Map<String, Integer> counts) {
        var text = new StringBuilder();
        for (int i = 0; i < ids.size() && i < 5; i++) {
            if (i > 0) text.append(", ");
            text.append(ItemCatalog.displayName(ids.get(i))).append(" ×").append(counts.getOrDefault(ids.get(i), 0));
        }
        if (ids.size() > 5) text.append(" …");
        return text.toString();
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
