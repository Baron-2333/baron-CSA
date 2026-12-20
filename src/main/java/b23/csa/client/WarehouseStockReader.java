package b23.csa.client;

import b23.csa.storage.CatalogStore;
import b23.csa.storage.ChestKey;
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
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;

/** Reads only already-loaded block inventories on the integrated server thread. */
final class WarehouseStockReader {
    private WarehouseStockReader() {}

    static void request(Minecraft client, List<CatalogStore.BoundChest> chests, Consumer<WarehouseStock> result) {
        request(client, chests, null, result);
    }

    static void request(Minecraft client, List<CatalogStore.BoundChest> chests, CatalogStore.BoundChest output,
                        Consumer<WarehouseStock> result) {
        var server = client.getSingleplayerServer();
        if (server == null || server.isPublished()) { result.accept(null); return; }
        if (chests.isEmpty()) {
            result.accept(new WarehouseStock.Builder().finish());
            return;
        }
        String dimension = client.level == null ? "" : client.level.dimension().identifier().toString();
        server.submit(() -> read(server, chests, output, dimension)).whenComplete((stock, error) -> client.execute(() -> {
            if (client.getSingleplayerServer() != server || server.isPublished()) return;
            if (error != null) {
                System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read warehouse inventory", error);
                result.accept(null);
            } else result.accept(stock);
        }));
    }

    private record StockCounts(Map<String, Integer> total, Map<String, Integer> movable) {}

    private static WarehouseStock read(IntegratedServer server, List<CatalogStore.BoundChest> bindings,
                                       CatalogStore.BoundChest output, String dimension) {
        var builder = new WarehouseStock.Builder();
        var snapshots = new HashMap<ChestKey, StockCounts>();
        ChestKey outputKey = null;
        WarehouseOrder.OutputRoom outputRoom = null;
        if (output != null && output.key().dimension().equals(dimension)) {
            var level = level(server, output.key());
            var found = level == null ? null : ContainerLookup.at(level, position(output.key()));
            if (found != null && compatible(output.kind(), found.kind())) {
                outputRoom = outputRoom(level, found);
                if (outputRoom != null) outputKey = found.key();
            }
        }
        for (var binding : bindings) {
            var key = binding.key();
            var level = level(server, key);
            var found = level == null ? null : ContainerLookup.at(level, position(key));
            if (found == null || !compatible(binding.kind(), found.kind())) {
                builder.unavailable(key);
                continue;
            }
            boolean movable = outputKey != null && dimension.equals(key.dimension()) && !found.key().equals(outputKey)
                    && found.kind().transferSource();
            var snapshot = snapshots.computeIfAbsent(found.key(), ignored -> contents(level, found, movable));
            if (snapshot == null) builder.unavailable(key);
            else builder.available(key, found.key(), snapshot.total(), snapshot.movable());
        }
        return builder.finish(outputRoom);
    }

    private static WarehouseOrder.OutputRoom outputRoom(ServerLevel level, ContainerLookup.Found found) {
        var first = loadedContainer(level, position(found.key()));
        var second = found.other() == null ? null : loadedContainer(level, found.other());
        if (first == null || (found.other() != null && second == null)) return null;
        if (found.kind() != ContainerLookup.Kind.BARREL
                && net.minecraft.world.level.block.ChestBlock.isChestBlockedAt(level, position(found.key()))) return null;
        if (found.other() != null && net.minecraft.world.level.block.ChestBlock.isChestBlockedAt(level, found.other())) return null;
        int empty = 0;
        var partial = new HashMap<String, Long>();
        for (var container : second == null ? List.of(first) : List.of(first, second)) {
            for (int i = 0; i < container.getContainerSize(); i++) {
                var stack = container.getItem(i);
                if (stack.isEmpty()) empty++;
                else if (TransferSupplyReader.plain(stack)) {
                    String id = TransferSupplyReader.itemId(stack);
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
        count(first, counts, available, movable);
        if (second != null) count(second, counts, available, movable);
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
                              Map<String, Integer> available, boolean movable) {
        for (int i = 0; i < container.getContainerSize(); i++) {
            var stack = container.getItem(i);
            ContainerItemCounts.add(counts, stack);
            if (!movable || stack.isEmpty()) continue;
            if (TransferSupplyReader.plain(stack)) addPlain(available, stack);
        }
    }

    private static void addPlain(Map<String, Integer> available, net.minecraft.world.item.ItemStack stack) {
        var id = TransferSupplyReader.itemId(stack);
        if (id != null) available.merge(id, stack.getCount(), Integer::sum);
    }
}
