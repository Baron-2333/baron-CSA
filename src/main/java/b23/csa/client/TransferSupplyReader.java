package b23.csa.client;

import b23.csa.storage.CatalogStore;
import b23.csa.storage.ChestKey;
import b23.csa.storage.WarehouseRegion;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;

/** Reads loose supplies for all outstanding order lines in one integrated-server pass. */
final class TransferSupplyReader {
    record SourceSupply(ContainerLookup.Found target, Map<String, Integer> loose) {}
    record Supply(List<SourceSupply> sources, ContainerLookup.Found outputTarget, WarehouseOrder.OutputRoom outputRoom) {}
    record SortInventory(List<WarehouseSort.Box> boxes, Map<ChestKey, ContainerLookup.Found> targets, int skipped) {}
    record SortBinding(String category, CatalogStore.BoundChest binding) {}

    private TransferSupplyReader() {}

    static void request(Minecraft client, List<CatalogStore.BoundChest> bindings, Set<String> items,
                        String dimension, CatalogStore.BoundChest output, WarehouseRegion region,
                        ContainerLookup.Found fixedSource, ContainerLookup.Found fixedOutput, Consumer<Supply> result) {
        readAsync(client, server -> read(server, fixedSource == null
                                ? WarehouseStockReader.sourceBindings(server, bindings, region, dimension, output) : bindings,
                        items, dimension, output, fixedSource, fixedOutput), result);
    }

    private static <T> void readAsync(Minecraft client, java.util.function.Function<IntegratedServer, T> read, Consumer<T> result) {
        var server = client.getSingleplayerServer();
        if (server == null || server.isPublished()) { result.accept(null); return; }
        server.submit(() -> read.apply(server)).whenComplete((snapshot, error) -> client.execute(() -> {
            if (client.getSingleplayerServer() != server || server.isPublished()) return;
            if (error != null) {
                System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read transfer supply", error);
                result.accept(null);
            } else result.accept(snapshot);
        }));
    }

    private static Supply read(IntegratedServer server, List<CatalogStore.BoundChest> bindings, Set<String> items,
                               String dimension, CatalogStore.BoundChest output,
                               ContainerLookup.Found fixedSource, ContainerLookup.Found fixedOutput) {
        if (!output.key().dimension().equals(dimension)) return new Supply(List.of(), null, null);
        var resolved = resolve(server, output.key(), output.kind());
        if (resolved == null) return new Supply(List.of(), null, null);
        var outputTarget = resolved.container();
        if (fixedOutput != null && (!fixedOutput.equals(outputTarget) || !unlockedForSort(resolved))) {
            return new Supply(List.of(), null, null);
        }
        var outputRoom = WarehouseStockReader.outputRoom(resolved.level(), outputTarget);
        if (outputRoom == null) return new Supply(List.of(), null, null);
        var sources = new ArrayList<SourceSupply>();
        var seen = new java.util.HashSet<ChestKey>();
        for (var binding : bindings) {
            if (!binding.key().dimension().equals(dimension)) continue;
            var found = resolve(server, binding.key(), binding.kind());
            if (found == null) continue;
            var target = found.container();
            if ((fixedSource != null && (!fixedSource.equals(target) || !unlockedForSort(found))) || !target.kind().transferSource()
                    || outputTarget.key().equals(target.key()) || !seen.add(target.key())) continue;
            var loose = loose(found, items);
            if (!loose.isEmpty()) sources.add(new SourceSupply(target, loose));
        }
        return new Supply(List.copyOf(sources), outputTarget, outputRoom);
    }

    static void requestSort(Minecraft client, List<SortBinding> bindings, CatalogStore.BoundChest output,
                            WarehouseRegion region, Consumer<SortInventory> result) {
        readAsync(client, server -> readSort(server, bindings, output, region), result);
    }

    private static SortInventory readSort(IntegratedServer server, List<SortBinding> bindings, CatalogStore.BoundChest output,
                                          WarehouseRegion region) {
        // Never turn an unsupported mixed-storage scan into a successful empty sort snapshot.
        if (!WarehouseScanBounds.of(region).supported()) return null;
        var dimension = region.dimension();
        var outputFound = output == null ? null : resolve(server, output.key(), "container");
        var classified = new java.util.LinkedHashMap<ChestKey, SortBinding>();
        var resolved = new java.util.LinkedHashMap<ChestKey, Resolved>();
        var conflicts = new java.util.HashSet<ChestKey>();
        int skipped = 0;
        for (var entry : bindings) {
            var binding = entry.binding();
            if (!binding.key().dimension().equals(dimension) || (output != null && output.key().equals(binding.key()))) continue;
            var found = resolve(server, binding.key(), binding.kind());
            if (found == null) { skipped++; continue; }
            var target = found.container();
            var key = target.key();
            if (outputFound != null && outputFound.container().key().equals(key)) continue;
            var previous = classified.putIfAbsent(key, entry);
            if (previous != null && !previous.category().equals(entry.category())) conflicts.add(key);
            resolved.putIfAbsent(key, found);
        }
        // All binding coordinates are reserved, including stale bindings and either half of a double chest.
        var allBindings = bindings.stream().map(SortBinding::binding).toList();
        for (var binding : WarehouseStockReader.mixedBindings(server, allBindings, region, output)) {
            var found = resolve(server, binding.key(), binding.kind());
            if (found == null) { skipped++; continue; }
            resolved.putIfAbsent(found.container().key(), found);
        }
        var boxes = new ArrayList<WarehouseSort.Box>();
        var targets = new HashMap<ChestKey, ContainerLookup.Found>();
        for (var entry : resolved.entrySet()) {
            var found = entry.getValue();
            var target = found.container();
            if (!target.kind().transferSource()) continue;
            if (conflicts.contains(entry.getKey())) { skipped++; continue; }
            var room = unlockedForSort(found) ? WarehouseStockReader.outputRoom(found.level(), target) : null;
            if (room == null) skipped++;
            var key = entry.getKey();
            var binding = classified.get(key);
            boxes.add(new WarehouseSort.Box(key, binding == null ? null : binding.category(),
                    room == null ? Map.of() : loose(found, null), room));
            if (room != null) targets.put(key, target);
        }
        return new SortInventory(List.copyOf(boxes), Map.copyOf(targets), skipped);
    }

    /** Conservative: automatic sorting never opens a locked container, even if a key is held. */
    private static boolean unlockedForSort(Resolved found) {
        var halves = containers(found.level(), found.container());
        return halves != null && halves.stream().noneMatch(part -> part.isLocked());
    }

    private static Map<String, Integer> loose(Resolved found, Set<String> items) {
        var containers = containers(found.level(), found.container());
        if (containers == null) return Map.of();
        var loose = new HashMap<String, Integer>();
        for (var container : containers) {
            for (int i = 0; i < container.getContainerSize(); i++) {
                var stack = container.getItem(i);
                String id = itemId(stack);
                if (id != null && (items == null || items.contains(id)) && plain(stack)) loose.merge(id, stack.getCount(), Integer::sum);
            }
        }
        return Map.copyOf(loose);
    }

    private record Resolved(ServerLevel level, ContainerLookup.Found container) {}

    private static Resolved resolve(IntegratedServer server, ChestKey key, String registeredKind) {
        var level = level(server, key);
        if (level == null) return null;
        var found = ContainerLookup.at(level, new BlockPos(key.x(), key.y(), key.z()));
        if (found == null || !compatible(registeredKind, found.kind())) return null;
        return new Resolved(level, found);
    }

    private static ServerLevel level(IntegratedServer server, ChestKey key) {
        var dimension = Identifier.tryParse(key.dimension());
        return dimension == null ? null
                : server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
    }

    private static boolean compatible(String registered, ContainerLookup.Kind actual) {
        return registered.equals("container") || registered.equals(actual.id())
                || (registered.equals("chest") && actual == ContainerLookup.Kind.DOUBLE_CHEST);
    }

    private static List<RandomizableContainerBlockEntity> containers(ServerLevel level, ContainerLookup.Found found) {
        var first = loadedContainer(level, new BlockPos(found.key().x(), found.key().y(), found.key().z()));
        var second = found.other() == null ? null : loadedContainer(level, found.other());
        if (first == null || (found.other() != null && second == null)) return null;
        var list = new ArrayList<RandomizableContainerBlockEntity>(2);
        list.add(first);
        if (second != null) list.add(second);
        return list;
    }

    private static RandomizableContainerBlockEntity loadedContainer(ServerLevel level, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return null;
        var blockEntity = chunk.getBlockEntities().get(pos);
        return blockEntity instanceof RandomizableContainerBlockEntity container && !container.isRemoved()
                && container.getLootTable() == null ? container : null;
    }

    // --- helpers shared with the automation ---

    static String itemId(ItemStack stack) {
        if (stack.isEmpty()) return null;
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key == null ? null : key.toString();
    }

    /** True when the stack carries no extra components (including stored shulker contents). */
    static boolean plain(ItemStack stack) {
        return stack.getComponentsPatch().isEmpty();
    }
}
