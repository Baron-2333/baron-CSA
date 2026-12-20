package b23.csa.client;

import b23.csa.storage.CatalogStore;
import b23.csa.storage.ChestKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;

/**
 * Reads, on the integrated server thread, how much of one item the bound containers of a warehouse can
 * supply (loose items plus items stored inside shulker boxes) and how much room the output chest has.
 */
final class TransferSupplyReader {
    record SourceSupply(ChestKey key, int normalCount, int boxItems) {}

    record Supply(List<SourceSupply> sources, boolean outputValid, int outputRoom) {}

    private TransferSupplyReader() {}

    static void request(Minecraft client, List<CatalogStore.BoundChest> bindings, String itemId, int maxStack,
                        String dimension, CatalogStore.BoundChest output, Consumer<Supply> result) {
        var server = client.getSingleplayerServer();
        if (server == null || server.isPublished()) {
            result.accept(null);
            return;
        }
        server.submit(() -> read(server, bindings, itemId, maxStack, dimension, output))
                .whenComplete((supply, error) -> client.execute(() -> {
                    if (client.getSingleplayerServer() != server || server.isPublished()) return;
                    if (error != null) {
                        System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read transfer supply", error);
                        result.accept(null);
                    } else {
                        result.accept(supply);
                    }
                }));
    }

    private static Supply read(IntegratedServer server, List<CatalogStore.BoundChest> bindings, String itemId,
                               int maxStack, String dimension, CatalogStore.BoundChest output) {
        boolean outputValid = false;
        int outputRoom = 0;
        ChestKey outputKey = null;
        if (output != null && output.key().dimension().equals(dimension)) {
            var found = resolve(server, output.key(), output.kind());
            if (found != null) {
                var containers = containers(found.level(), found.container());
                if (containers != null) {
                    outputValid = true;
                    outputKey = found.container().key();
                    for (var container : containers) {
                        for (int i = 0; i < container.getContainerSize(); i++) {
                            ItemStack stack = container.getItem(i);
                            String id = stack.isEmpty() ? null : itemId(stack);
                            if (stack.isEmpty()) outputRoom += maxStack;
                            else if (itemId.equals(id)) outputRoom += Math.max(0, maxStack - stack.getCount());
                        }
                    }
                }
            }
        }
        var sources = new ArrayList<SourceSupply>();
        var seen = new java.util.HashSet<ChestKey>();
        for (var binding : bindings) {
            if (!binding.key().dimension().equals(dimension)) continue;
            var found = resolve(server, binding.key(), binding.kind());
            if (found == null) continue;
            var container = found.container();
            if (outputKey != null && outputKey.equals(container.key())) continue;
            if (!seen.add(container.key())) continue;
            var containers = containers(found.level(), container);
            if (containers == null) continue;
            int normal = 0;
            int boxes = 0;
            for (var blockEntity : containers) {
                for (int i = 0; i < blockEntity.getContainerSize(); i++) {
                    ItemStack stack = blockEntity.getItem(i);
                    if (stack.isEmpty()) continue;
                    String id = itemId(stack);
                    if (itemId.equals(id) && plain(stack)) {
                        normal += stack.getCount();
                    } else if (isShulker(stack)) {
                        boxes += contentCount(stack, itemId);
                    }
                }
            }
            if (normal > 0 || boxes > 0) sources.add(new SourceSupply(container.key(), normal, boxes));
        }
        return new Supply(List.copyOf(sources), outputValid, outputRoom);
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

    static boolean isShulker(ItemStack stack) {
        return stack.getItem() instanceof BlockItem block && block.getBlock() instanceof ShulkerBoxBlock;
    }

    /** True when the stack carries no extra components (renamed, enchanted, modified stack size, ...). */
    static boolean plain(ItemStack stack) {
        return stack.getComponentsPatch().isEmpty();
    }

    /** How many of the item are stored inside a shulker box stack; 0 for other stacks. */
    static int contentCount(ItemStack stack, String item) {
        if (!isShulker(stack)) return 0;
        var contents = stack.get(DataComponents.CONTAINER);
        if (contents == null) return 0;
        int total = 0;
        var stream = contents.nonEmptyItemCopyStream();
        try {
            var iterator = stream.iterator();
            while (iterator.hasNext()) {
                ItemStack inner = iterator.next();
                if (item.equals(itemId(inner)) && plain(inner)) total += inner.getCount();
            }
        } finally {
            stream.close();
        }
        return total;
    }

    /** Map of item id to count stored inside a shulker box stack; empty for other stacks. */
    static Map<String, Integer> contents(ItemStack stack) {
        var map = new TreeMap<String, Integer>();
        if (!isShulker(stack)) return map;
        var contents = stack.get(DataComponents.CONTAINER);
        if (contents == null) return map;
        var stream = contents.nonEmptyItemCopyStream();
        try {
            var iterator = stream.iterator();
            while (iterator.hasNext()) {
                ItemStack inner = iterator.next();
                String id = itemId(inner);
                if (id != null && inner.getCount() > 0) map.merge(id, inner.getCount(), Integer::sum);
            }
        } finally {
            stream.close();
        }
        return map;
    }

    /** Stable identity of a stack including shulker box contents; empty for an empty stack. */
    static String signature(ItemStack stack) {
        String id = itemId(stack);
        if (id == null) return "";
        if (!isShulker(stack)) return id + "|";
        var map = contents(stack);
        if (map.isEmpty()) return id + "|";
        var text = new StringBuilder(id).append('|');
        for (var entry : map.entrySet()) text.append(entry.getKey()).append('=').append(entry.getValue()).append(';');
        return text.toString();
    }

    static String signature(Map<String, Integer> contents) {
        return signatureOf(contents);
    }

    private static String signatureOf(Map<String, Integer> contents) {
        if (contents.isEmpty()) return "";
        var map = new TreeMap<>(contents);
        var text = new StringBuilder();
        for (var entry : map.entrySet()) {
            if (entry.getValue() <= 0) continue;
            text.append(entry.getKey()).append('=').append(entry.getValue()).append(';');
        }
        return text.toString();
    }

    /** Expected signature of a shulker box of the given item after removing some of one item from it. */
    static String shulkerSignature(String boxItemId, Map<String, Integer> remaining) {
        var map = new TreeMap<String, Integer>();
        for (var entry : remaining.entrySet()) {
            if (entry.getValue() > 0) map.put(entry.getKey(), entry.getValue());
        }
        if (map.isEmpty()) return boxItemId + "|";
        var text = new StringBuilder(boxItemId).append('|');
        for (var entry : map.entrySet()) text.append(entry.getKey()).append('=').append(entry.getValue()).append(';');
        return text.toString();
    }

    static Map<String, Integer> copyContents(Map<String, Integer> contents) {
        return new HashMap<>(contents);
    }
}
