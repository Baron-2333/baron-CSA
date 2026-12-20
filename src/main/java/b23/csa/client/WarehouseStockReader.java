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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;

/** Reads only already-loaded block inventories on the integrated server thread. */
final class WarehouseStockReader {
    private WarehouseStockReader() {}

    static void request(Minecraft client, List<CatalogStore.BoundChest> chests, Consumer<WarehouseStock> result) {
        var server = client.getSingleplayerServer();
        if (server == null || server.isPublished()) return;
        if (chests.isEmpty()) {
            result.accept(new WarehouseStock.Builder().finish());
            return;
        }
        server.submit(() -> read(server, chests)).whenComplete((stock, error) -> client.execute(() -> {
            if (client.getSingleplayerServer() != server || server.isPublished()) return;
            if (error != null) {
                System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read warehouse inventory", error);
                result.accept(null);
            } else result.accept(stock);
        }));
    }

    private static WarehouseStock read(IntegratedServer server, List<CatalogStore.BoundChest> bindings) {
        var builder = new WarehouseStock.Builder();
        var snapshots = new HashMap<ChestKey, Map<String, Integer>>();
        for (var binding : bindings) {
            var key = binding.key();
            var dimension = Identifier.tryParse(key.dimension());
            var level = dimension == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
            var found = level == null ? null : ContainerLookup.at(level, position(key));
            if (found == null || !compatible(binding.kind(), found.kind())) {
                builder.unavailable(key);
                continue;
            }
            var snapshot = snapshots.computeIfAbsent(found.key(), ignored -> contents(level, found));
            if (snapshot == null) builder.unavailable(key);
            else builder.available(key, found.key(), snapshot);
        }
        return builder.finish();
    }

    private static boolean compatible(String registered, ContainerLookup.Kind actual) {
        return registered.equals("container") || registered.equals(actual.id())
                || (registered.equals("chest") && actual == ContainerLookup.Kind.DOUBLE_CHEST);
    }

    private static BlockPos position(ChestKey key) { return new BlockPos(key.x(), key.y(), key.z()); }

    private static Map<String, Integer> contents(ServerLevel level, ContainerLookup.Found found) {
        var first = loadedContainer(level, position(found.key()));
        var second = found.other() == null ? null : loadedContainer(level, found.other());
        if (first == null || (found.other() != null && second == null)) return null;
        var counts = new HashMap<String, Integer>();
        count(first, counts);
        if (second != null) count(second, counts);
        return counts;
    }

    private static RandomizableContainerBlockEntity loadedContainer(ServerLevel level, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return null;
        var blockEntity = chunk.getBlockEntities().get(pos);
        // getItem may generate a pending loot table. Leave that container untouched.
        return blockEntity instanceof RandomizableContainerBlockEntity container && !container.isRemoved() && container.getLootTable() == null
                ? container : null;
    }

    private static void count(RandomizableContainerBlockEntity container, Map<String, Integer> counts) {
        for (int i = 0; i < container.getContainerSize(); i++) {
            var stack = container.getItem(i);
            if (stack.isEmpty()) continue;
            var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (id != null) counts.merge(id.toString(), stack.getCount(), Integer::sum);
        }
    }
}
