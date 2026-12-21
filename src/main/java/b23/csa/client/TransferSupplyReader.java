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
    record SortInventory(List<WarehouseSort.Box> boxes, Map<ChestKey, ContainerLookup.Found> targets, int skipped,
                         WarehouseSort.Box intake, long retained, TransferStackKeys keys) {}
    record SortBinding(String category, CatalogStore.BoundChest binding) {}

    private TransferSupplyReader() {}

    static void request(Minecraft client, List<CatalogStore.BoundChest> bindings, List<CatalogStore.BoundChest> explicitMixed, Set<String> items,
                        String dimension, CatalogStore.BoundChest output, WarehouseRegion region,
                        ContainerLookup.Found fixedSource, ContainerLookup.Found fixedOutput,
                        CatalogStore.PortScope ports, boolean inputSource, TransferStackKeys keys, Consumer<Supply> result) {
        readAsync(client, server -> read(server, fixedSource == null
                                ? WarehouseStockReader.sourceBindings(server, bindings, explicitMixed, region, dimension,
                                        output, ports.mixedStorageReserved()) : bindings,
                        items, dimension, output, fixedSource, fixedOutput, ports.inputs(), inputSource, keys), result);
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
                               ContainerLookup.Found fixedSource, ContainerLookup.Found fixedOutput, Set<ChestKey> reservedInputs,
                               boolean inputSource, TransferStackKeys keys) {
        if (!output.key().dimension().equals(dimension)) return new Supply(List.of(), null, null);
        var resolved = resolve(server, output.key(), output.kind());
        if (resolved == null) return new Supply(List.of(), null, null);
        var outputTarget = resolved.container();
        if (ContainerLookup.matchesAny(outputTarget, reservedInputs)
                || fixedOutput != null && (!fixedOutput.equals(outputTarget) || !unlockedForSort(resolved))) {
            return new Supply(List.of(), null, null);
        }
        var outputRoom = WarehouseStockReader.outputRoom(resolved.level(), outputTarget, fixedOutput == null ? null : keys);
        if (outputRoom == null) return new Supply(List.of(), null, null);
        var sources = new ArrayList<SourceSupply>();
        var seen = new java.util.HashSet<ChestKey>();
        for (var binding : bindings) {
            if (!binding.key().dimension().equals(dimension)) continue;
            var found = resolve(server, binding.key(), binding.kind());
            if (found == null) continue;
            var target = found.container();
            if ((!inputSource && ContainerLookup.matchesAny(target, reservedInputs))
                    || fixedSource != null && (!fixedSource.equals(target) || !unlockedForSort(found))
                    || !WarehouseStockReader.transferAccessible(found.level(), target)
                    || outputTarget.key().equals(target.key()) || !seen.add(target.key())) continue;
            var loose = loose(found, items, fixedSource == null ? null : keys);
            if (!loose.isEmpty()) sources.add(new SourceSupply(target, loose));
        }
        return new Supply(List.copyOf(sources), outputTarget, outputRoom);
    }

    static void requestSort(Minecraft client, List<SortBinding> bindings, CatalogStore.BoundChest output,
                            CatalogStore.BoundChest input, CatalogStore.PortScope ports, boolean intake, WarehouseRegion region, Consumer<SortInventory> result) {
        requestSort(client, bindings, List.of(), output, input, ports, intake, region, result);
    }

    static void requestSort(Minecraft client, List<SortBinding> bindings, List<CatalogStore.BoundChest> explicitMixed,
                            CatalogStore.BoundChest output, CatalogStore.BoundChest input, CatalogStore.PortScope ports,
                            boolean intake, WarehouseRegion region, Consumer<SortInventory> result) {
        readAsync(client, server -> readSort(server, bindings, explicitMixed, output, input, ports, intake, region), result);
    }

    private static SortInventory readSort(IntegratedServer server, List<SortBinding> bindings, List<CatalogStore.BoundChest> explicitMixed, CatalogStore.BoundChest output,
                                          CatalogStore.BoundChest input, CatalogStore.PortScope ports, boolean intake, WarehouseRegion region) {
        // Never turn an unsupported mixed-storage scan into a successful empty sort snapshot.
        if (!WarehouseScanBounds.of(region).supported()) return null;
        var dimension = region.dimension();
        var inputKey = input == null ? null : input.key();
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
            if (ContainerLookup.matchesAny(target, ports.outputs()) || ContainerLookup.matchesAny(target, ports.inputs())) continue;
            var previous = classified.putIfAbsent(key, entry);
            if (previous != null && !previous.category().equals(entry.category())) conflicts.add(key);
            resolved.putIfAbsent(key, found);
        }
        // Mixed storage must be unbound in every warehouse, even if the selections overlap.
        var reserved = ports.mixedStorageReserved();
        var allBindings = new ArrayList<>(bindings.stream().map(SortBinding::binding).toList());
        allBindings.addAll(explicitMixed);
        var mixed = new ArrayList<>(explicitMixed);
        mixed.addAll(WarehouseStockReader.mixedBindings(server, allBindings, region, output));
        for (var binding : mixed) {
            if (!binding.key().dimension().equals(dimension) || reserved.contains(binding.key())) continue;
            var found = resolve(server, binding.key(), binding.kind());
            if (found == null) { skipped++; continue; }
            if (ContainerLookup.matchesAny(found.container(), reserved)) continue;
            resolved.putIfAbsent(found.container().key(), found);
        }
        var boxes = new ArrayList<WarehouseSort.Box>();
        var keys = new TransferStackKeys();
        var targets = new HashMap<ChestKey, ContainerLookup.Found>();
        for (var entry : resolved.entrySet()) {
            var found = entry.getValue();
            var target = found.container();
            if (!target.kind().transferSource()) continue;
            if (conflicts.contains(entry.getKey())) { skipped++; continue; }
            var room = unlockedForSort(found) ? WarehouseStockReader.outputRoom(found.level(), target, keys) : null;
            if (room == null) skipped++;
            var key = entry.getKey();
            var binding = classified.get(key);
            boxes.add(new WarehouseSort.Box(key, binding == null ? null : binding.category(),
                    room == null ? Map.of() : loose(found, null, keys), room));
            if (room != null) targets.put(key, target);
        }
        WarehouseSort.Box intakeBox = null;
        long retained = 0;
        if (intake) {
            if (input == null || !dimension.equals(inputKey.dimension())) return null;
            var found = resolve(server, inputKey, input.kind());
            if (found == null || !found.container().kind().transferSource() || !unlockedForSort(found)
                    || ContainerLookup.matchesAny(found.container(), ports.outputs())
                    || ContainerLookup.matchesAny(found.container(), ports.foreignInputs())
                    || ContainerLookup.matchesAny(found.container(), ports.classified())) return null;
            var room = WarehouseStockReader.outputRoom(found.level(), found.container(), keys);
            if (room == null) return null;
            var key = found.container().key();
            intakeBox = new WarehouseSort.Box(key, null, loose(found, null, keys), room);
            for (var part : containers(found.level(), found.container())) {
                for (int i = 0; i < part.getContainerSize(); i++) {
                    var stack = part.getItem(i);
                    if (!stack.isEmpty() && keys.sortKey(stack) == null) retained += stack.getCount();
                }
            }
            targets.put(key, found.container());
        }
        return new SortInventory(List.copyOf(boxes), Map.copyOf(targets), skipped, intakeBox, retained, keys);
    }

    /** Conservative: automatic sorting never opens a locked container, even if a key is held. */
    static boolean isUnlockedIntakeTarget(ServerLevel level, BlockPos hit, ContainerLookup.Found expected) {
        var actual = ContainerLookup.at(level, hit);
        return expected.equals(actual) && unlockedForSort(new Resolved(level, actual));
    }

    private static boolean unlockedForSort(Resolved found) {
        var halves = containers(found.level(), found.container());
        return halves != null && halves.stream().noneMatch(part -> part.isLocked());
    }

    private static Map<String, Integer> loose(Resolved found, Set<String> items, TransferStackKeys keys) {
        var containers = containers(found.level(), found.container());
        if (containers == null) return Map.of();
        var loose = new HashMap<String, Integer>();
        for (var container : containers) {
            for (int i = 0; i < container.getContainerSize(); i++) addSupply(loose, container.getItem(i), items, keys);
        }
        return Map.copyOf(loose);
    }

    static void addSupply(Map<String, Integer> supply, ItemStack stack, Set<String> items, TransferStackKeys keys) {
        String id = keys == null ? (plain(stack) ? itemId(stack) : null) : keys.sortKey(stack);
        if (id != null && (items == null || items.contains(id))) supply.merge(id, stack.getCount(), Integer::sum);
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

    /** Ordinary base-ID retrieval deliberately excludes component-bearing stacks. */
    static boolean plain(ItemStack stack) {
        return stack.getComponentsPatch().isEmpty();
    }
}
