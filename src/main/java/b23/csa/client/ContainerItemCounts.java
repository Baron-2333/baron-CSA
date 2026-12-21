package b23.csa.client;

import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ShulkerBoxBlock;

/** Read-only conversion from real game stacks to the same counts for stock and audits. */
final class ContainerItemCounts {
    private ContainerItemCounts() {}

    static void add(Map<String, Integer> counts, ItemStack stack) {
        if (!stack.isEmpty()) InventoryTally.add(counts, stack, ContainerItemCounts::id, ItemStack::getCount,
                ContainerItemCounts::contents);
    }

    private static String id(ItemStack stack) {
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key == null ? null : key.toString();
    }

    static boolean isShulker(ItemStack stack) {
        return stack.getItem() instanceof BlockItem block && block.getBlock() instanceof ShulkerBoxBlock;
    }

    static Stream<ItemStack> contents(ItemStack stack) {
        if (!isShulker(stack)) return Stream.empty();
        var contents = stack.get(DataComponents.CONTAINER);
        return contents == null ? Stream.empty() : contents.nonEmptyItemCopyStream();
    }
}
