package b23.csa.client;

import b23.csa.storage.CatalogStore;
import b23.csa.storage.ChestKey;
import b23.csa.storage.WarehouseRegion;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;

/** Reads only already-loaded block inventories on the integrated server thread. */
final class WarehouseStockReader {
    private WarehouseStockReader() {}

    static void request(Minecraft client, List<CatalogStore.BoundChest> chests, java.util.Set<ChestKey> inputs,
                        Consumer<WarehouseStock> result) {
        var server = client.getSingleplayerServer();
        if (server == null || server.isPublished()) { result.accept(null); return; }
        if (chests.isEmpty()) {
            result.accept(new WarehouseStock.Builder().finish());
            return;
        }
        String dimension = client.level == null ? "" : client.level.dimension().identifier().toString();
        server.submit(() -> read(server, chests, null, inputs, dimension)).whenComplete((stock, error) -> client.execute(() -> {
            if (client.getSingleplayerServer() != server || server.isPublished()) return;
            if (error != null) {
                System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read warehouse inventory", error);
                result.accept(null);
            } else result.accept(stock);
        }));
    }

    record AreaScan(Map<String, Long> visibleTotals, WarehouseStock.Coverage coverage, int mixedSources) {}
    record Snapshot(WarehouseStock stock, AreaScan area) {}

    /** Read display totals and the exact same source candidates used by the mover. */
    static void requestWarehouse(Minecraft client, List<CatalogStore.BoundChest> bindings, WarehouseRegion region,
                                 CatalogStore.BoundChest output, java.util.Set<ChestKey> inputs, Consumer<Snapshot> result) {
        requestWarehouse(client, bindings, List.of(), region, output, new CatalogStore.PortScope(inputs,
                java.util.Set.of(), java.util.Set.of(), java.util.Set.of()), result);
    }

    static void requestWarehouse(Minecraft client, List<CatalogStore.BoundChest> bindings,
                                 List<CatalogStore.BoundChest> explicitMixed, WarehouseRegion region,
                                 CatalogStore.BoundChest output, CatalogStore.PortScope ports, Consumer<Snapshot> result) {
        var server = client.getSingleplayerServer();
        if (server == null || server.isPublished()) { result.accept(null); return; }
        String dimension = client.level == null ? "" : client.level.dimension().identifier().toString();
        server.submit(() -> readWarehouse(server, bindings, explicitMixed, region, output, ports, dimension)).whenComplete((snapshot, error) -> client.execute(() -> {
            if (client.getSingleplayerServer() != server || server.isPublished()) return;
            if (error != null) {
                System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not scan warehouse region", error);
                result.accept(null);
            } else result.accept(snapshot);
        }));
    }

    private static Snapshot readWarehouse(IntegratedServer server, List<CatalogStore.BoundChest> bindings,
                                          List<CatalogStore.BoundChest> explicitMixed, WarehouseRegion region,
                                          CatalogStore.BoundChest output, CatalogStore.PortScope ports, String dimension) {
        var inputs = ports.inputs();
        var stored = new java.util.ArrayList<>(bindings);
        stored.addAll(eligibleExplicitMixed(server, explicitMixed, ports.mixedStorageReserved()));
        var bounds = WarehouseScanBounds.of(region);
        var dim = Identifier.tryParse(region.dimension());
        var level = dim == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, dim));
        var builder = new WarehouseStock.Builder();
        var display = new WarehouseStock.Display();
        var scanned = new java.util.HashSet<ChestKey>();
        var areaCandidates = new java.util.LinkedHashMap<ChestKey, ContainerLookup.Found>();
        int missing = level == null || !bounds.supported() ? -1 : visitArea(level, region, bounds, (pos, state) -> {
            var half = ContainerLookup.key(level, pos);
            if (inputs.contains(half) || (!inputs.isEmpty() && state.getBlock() instanceof ChestBlock
                    && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                    && inputs.contains(ContainerLookup.key(level, ChestBlock.getConnectedBlockPos(pos, state))))) return;
            // A partner outside the selection cannot affect readability of the selected half.
            if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                    && !inside(region, ChestBlock.getConnectedBlockPos(pos, state))) {
                var container = loadedContainer(level, pos);
                if (container == null) builder.unavailable(half);
                else {
                    var counts = new HashMap<String, Integer>();
                    count(container, counts, null);
                    builder.available(half, half, counts);
                    display.area(half, null, counts);
                }
                return;
            }
            var found = ContainerLookup.at(level, pos);
            if (found == null) { builder.unavailable(half); return; }
            if (!scanned.add(found.key())) return;
            var contents = contents(level, found, false);
            if (contents == null) builder.unavailable(found.key());
            else {
                builder.available(found.key(), found.key(), contents.total());
                var second = found.other() == null ? null : ContainerLookup.key(level, found.other());
                display.area(found.key(), second, contents.total());
                if (transferAccessible(level, found)) areaCandidates.put(found.key(), found);
            }
        });
        var mixed = mixedBindings(stored, region, dimension, output, areaCandidates, ports.mixedStorageReserved());
        var sources = combinedBindings(stored, mixed);
        var stock = read(server, sources, output, inputs, dimension);
        if (missing < 0) return new Snapshot(stock, null);
        addBoundDisplay(server, stored, inputs, display);
        var areaStock = builder.finish();
        var coverage = new WarehouseStock.Coverage(areaStock.loaded(), areaStock.unavailable(), missing, stock.unavailable());
        return new Snapshot(stock, new AreaScan(display.finish(), coverage, mixed.size()));
    }

    private static void addBoundDisplay(IntegratedServer server, List<CatalogStore.BoundChest> bindings, java.util.Set<ChestKey> inputs, WarehouseStock.Display display) {
        var seen = new java.util.HashSet<ChestKey>();
        for (var binding : bindings) {
            var level = level(server, binding.key());
            var found = level == null ? null : ContainerLookup.at(level, position(binding.key()));
            if (found == null || ContainerLookup.matchesAny(found, inputs)
                    || !compatible(binding.kind(), found.kind()) || !seen.add(found.key())) continue;
            var first = loadedContainer(level, position(found.key()));
            var second = found.other() == null ? null : loadedContainer(level, found.other());
            if (first == null || (found.other() != null && second == null)) continue;
            addDisplayHalf(display, found.key(), first);
            if (second != null) addDisplayHalf(display, ContainerLookup.key(level, found.other()), second);
        }
    }

    private static void addDisplayHalf(WarehouseStock.Display display, ChestKey key, RandomizableContainerBlockEntity container) {
        if (!display.needs(key)) return;
        var counts = new HashMap<String, Integer>();
        count(container, counts, null);
        display.bound(key, counts);
    }

    /** Refresh discovered sources on the server for each trip; no dynamic binding is persisted. */
    static List<CatalogStore.BoundChest> sourceBindings(IntegratedServer server, List<CatalogStore.BoundChest> bindings,
                                                         List<CatalogStore.BoundChest> explicitMixed, WarehouseRegion region,
                                                         String dimension, CatalogStore.BoundChest output, java.util.Set<ChestKey> reserved) {
        var stored = new java.util.ArrayList<>(bindings);
        stored.addAll(eligibleExplicitMixed(server, explicitMixed, reserved));
        return combinedBindings(stored, mixedBindings(stored, region, dimension, output,
                sourceArea(server, region, dimension), reserved));
    }

    private static List<CatalogStore.BoundChest> eligibleExplicitMixed(IntegratedServer server,
            List<CatalogStore.BoundChest> bindings, java.util.Set<ChestKey> reserved) {
        return bindings.stream().filter(binding -> {
            if (reserved.contains(binding.key())) return false;
            var level = level(server, binding.key());
            var found = level == null ? null : ContainerLookup.at(level, position(binding.key()));
            // Retain an unavailable registration so the read reports it as unavailable, not empty.
            return found == null || found.kind().transferSource() && !ContainerLookup.matchesAny(found, reserved);
        }).toList();
    }

    static List<CatalogStore.BoundChest> mixedBindings(IntegratedServer server, List<CatalogStore.BoundChest> bindings,
                                                       WarehouseRegion region, CatalogStore.BoundChest output) {
        var dimension = region.dimension();
        return mixedBindings(bindings, region, dimension, output, sourceArea(server, region, dimension), java.util.Set.of());
    }

    private static Map<ChestKey, ContainerLookup.Found> sourceArea(IntegratedServer server, WarehouseRegion region,
                                                                  String dimension) {
        if (!region.dimension().equals(dimension)) return Map.of();
        var bounds = WarehouseScanBounds.of(region);
        if (!bounds.supported()) return Map.of();
        var dim = Identifier.tryParse(dimension);
        var level = dim == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, dim));
        if (level == null) return Map.of();
        var candidates = new java.util.LinkedHashMap<ChestKey, ContainerLookup.Found>();
        visitArea(level, region, bounds, (pos, state) -> {
            if (state.getBlock() instanceof ShulkerBoxBlock) return;
            var found = ContainerLookup.at(level, pos);
            if (found != null && (found.other() == null || inside(region, found.other()) && inside(region, position(found.key())))
                    && transferAccessible(level, found)) candidates.putIfAbsent(found.key(), found);
        });
        return candidates;
    }

    static boolean transferAccessible(ServerLevel level, ContainerLookup.Found found) {
        return found.kind().transferSource() && (found.kind() == ContainerLookup.Kind.BARREL
                || (!ChestBlock.isChestBlockedAt(level, position(found.key()))
                && (found.other() == null || !ChestBlock.isChestBlockedAt(level, found.other()))));
    }

    private static List<CatalogStore.BoundChest> combinedBindings(List<CatalogStore.BoundChest> bindings, List<CatalogStore.BoundChest> mixed) {
        if (mixed.isEmpty()) return bindings;
        var merged = new java.util.ArrayList<>(bindings);
        merged.addAll(mixed);
        return List.copyOf(merged);
    }

    private static List<CatalogStore.BoundChest> mixedBindings(List<CatalogStore.BoundChest> bindings,
            WarehouseRegion region, String dimension, CatalogStore.BoundChest output, Map<ChestKey, ContainerLookup.Found> area,
            java.util.Set<ChestKey> reserved) {
        if (area.isEmpty() || !region.dimension().equals(dimension)) return List.of();
        var known = new java.util.HashSet<ChestKey>();
        for (var binding : bindings) {
            if (binding.key().dimension().equals(dimension)) {
                // Treat old bindings to either half as classified, even if the stored container type is stale.
                known.add(binding.key());
            }
        }
        var mixed = new java.util.ArrayList<CatalogStore.BoundChest>();
        for (var found : area.values()) {
            var second = found.other() == null ? null : new ChestKey(dimension, found.other().getX(), found.other().getY(), found.other().getZ());
            if (known.contains(found.key()) || known.contains(second) || ContainerLookup.matchesAny(found, reserved)
                    || !WarehouseScanBounds.mixedSource(region, found.key(), second, output == null ? null : output.key())) continue;
            mixed.add(new CatalogStore.BoundChest(found.key(), found.kind().id()));
        }
        return List.copyOf(mixed);
    }

    private static int visitArea(ServerLevel level, WarehouseRegion region, WarehouseScanBounds bounds,
                                 java.util.function.BiConsumer<BlockPos, net.minecraft.world.level.block.state.BlockState> visit) {
        int missing = 0;
        for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) { missing++; continue; }
                for (var pos : chunk.getBlockEntitiesPos()) {
                    if (!inside(region, pos)) continue;
                    var state = chunk.getBlockState(pos);
                    var block = state.getBlock();
                    if (block instanceof ChestBlock || block instanceof BarrelBlock || block instanceof ShulkerBoxBlock) visit.accept(pos, state);
                }
            }
        }
        return missing;
    }

    private static boolean inside(WarehouseRegion region, BlockPos pos) {
        return WarehouseScanBounds.includes(region, pos.getX(), pos.getY(), pos.getZ());
    }

    private record StockCounts(Map<String, Integer> total, Map<String, Integer> movable) {}

    private static WarehouseStock read(IntegratedServer server, List<CatalogStore.BoundChest> bindings,
                                       CatalogStore.BoundChest output, java.util.Set<ChestKey> inputs, String dimension) {
        var builder = new WarehouseStock.Builder();
        var snapshots = new HashMap<ChestKey, StockCounts>();
        ChestKey outputKey = null;
        WarehouseOrder.OutputRoom outputRoom = null;
        if (output != null && output.key().dimension().equals(dimension)) {
            var level = level(server, output.key());
            var found = level == null ? null : ContainerLookup.at(level, position(output.key()));
            if (found != null && !ContainerLookup.matchesAny(found, inputs) && compatible(output.kind(), found.kind())) {
                outputRoom = outputRoom(level, found);
                if (outputRoom != null) outputKey = found.key();
            }
        }
        for (var binding : bindings) {
            var key = binding.key();
            if (inputs.contains(key)) continue;
            var level = level(server, key);
            var found = level == null ? null : ContainerLookup.at(level, position(key));
            if (found != null && ContainerLookup.matchesAny(found, inputs)) continue;
            if (found == null || !compatible(binding.kind(), found.kind())) {
                builder.unavailable(key);
                continue;
            }
            boolean movable = outputKey != null && dimension.equals(key.dimension()) && !found.key().equals(outputKey)
                    && transferAccessible(level, found);
            var snapshot = snapshots.computeIfAbsent(found.key(), ignored -> contents(level, found, movable));
            if (snapshot == null) builder.unavailable(key);
            else builder.available(key, found.key(), snapshot.total(), snapshot.movable());
        }
        return builder.finish(outputRoom);
    }

    static WarehouseOrder.OutputRoom outputRoom(ServerLevel level, ContainerLookup.Found found) {
        return outputRoom(level, found, null);
    }

    static WarehouseOrder.OutputRoom outputRoom(ServerLevel level, ContainerLookup.Found found, TransferStackKeys keys) {
        if (!transferAccessible(level, found)) return null;
        var first = loadedContainer(level, position(found.key()));
        var second = found.other() == null ? null : loadedContainer(level, found.other());
        if (first == null || (found.other() != null && second == null)) return null;
        int empty = 0;
        var partial = new HashMap<String, Long>();
        for (var container : second == null ? List.of(first) : List.of(first, second)) {
            for (int i = 0; i < container.getContainerSize(); i++) {
                var stack = container.getItem(i);
                if (stack.isEmpty()) empty++;
                else {
                    String id = keys == null ? (TransferSupplyReader.plain(stack) ? TransferSupplyReader.itemId(stack) : null)
                            : keys.sortKey(stack);
                    int room = stack.getMaxStackSize() - stack.getCount();
                    if (id != null && room > 0) partial.merge(id, (long) room, Long::sum);
                }
            }
        }
        return new WarehouseOrder.OutputRoom(empty, partial);
    }

    private static ServerLevel level(IntegratedServer server, ChestKey key) {
        var dim = Identifier.tryParse(key.dimension());
        return dim == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, dim));
    }

    private static boolean compatible(String registered, ContainerLookup.Kind actual) {
        return registered.equals("container") || registered.equals(actual.id())
                || (registered.equals("chest") && actual == ContainerLookup.Kind.DOUBLE_CHEST);
    }

    private static BlockPos position(ChestKey key) { return new BlockPos(key.x(), key.y(), key.z()); }

    private static StockCounts contents(ServerLevel level, ContainerLookup.Found found, boolean movable) {
        var first = loadedContainer(level, position(found.key()));
        var second = found.other() == null ? null : loadedContainer(level, found.other());
        if (first == null || (found.other() != null && second == null)) return null;
        var counts = new HashMap<String, Integer>();
        var available = new HashMap<String, Integer>();
        count(first, counts, movable ? available : null);
        if (second != null) count(second, counts, movable ? available : null);
        return new StockCounts(counts, available);
    }

    private static RandomizableContainerBlockEntity loadedContainer(ServerLevel level, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return null;
        var blockEntity = chunk.getBlockEntities().get(pos);
        // getItem may generate a pending loot table. Leave that container untouched.
        return blockEntity instanceof RandomizableContainerBlockEntity container && !container.isRemoved() && container.getLootTable() == null
                ? container : null;
    }

    private static void count(RandomizableContainerBlockEntity container, Map<String, Integer> counts,
                              Map<String, Integer> available) {
        for (int i = 0; i < container.getContainerSize(); i++) {
            var stack = container.getItem(i);
            ContainerItemCounts.add(counts, stack);
            if (available != null) TransferSupplyReader.addSupply(available, stack, null, null);
        }
    }

}
