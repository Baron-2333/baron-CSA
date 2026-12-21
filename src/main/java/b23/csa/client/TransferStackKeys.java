package b23.csa.client;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** One task's exact, count-independent identities, shared by the integrated server and client. */
final class TransferStackKeys {
    private record Identity(ItemStack stack) {
        @Override public int hashCode() { return ItemStack.hashItemAndComponents(stack); }
        @Override public boolean equals(Object other) {
            return other instanceof Identity identity && ItemStack.isSameItemSameComponents(stack, identity.stack());
        }
    }
    private final Map<Identity, String> variants = new HashMap<>();
    private final Map<String, Integer> limits = new HashMap<>();
    private final Map<String, Set<String>> contents = new HashMap<>();

    synchronized String key(ItemStack stack) {
        String base = TransferSupplyReader.itemId(stack);
        if (base == null || TransferSupplyReader.plain(stack)) return base;
        var variant = variants.get(new Identity(stack));
        if (variant != null) return variant;
        String key = base + "#" + variants.size();
        variants.put(new Identity(stack.copyWithCount(1)), key);
        limits.put(key, stack.getMaxStackSize());
        return key;
    }

    synchronized int variantLimit(String key) { return limits.getOrDefault(key, 0); }
    synchronized WarehouseSort.RuleItems ruleItems(String key) {
        var ids = contents.get(key);
        return ids == null || ids.isEmpty() ? new WarehouseSort.RuleItems(Set.of(base(key)), false)
                : new WarehouseSort.RuleItems(ids, true);
    }

    /** Null excludes a stack from sorting. Ordinary retrieval continues to require a plain stack. */
    synchronized String sortKey(ItemStack stack) {
        if (stack.isEmpty()) return null;
        if (TransferSupplyReader.plain(stack)) return key(stack);
        var patch = stack.getComponentsPatch();
        if ((stack.is(Items.POTION) || stack.is(Items.SPLASH_POTION) || stack.is(Items.LINGERING_POTION))
                && stack.has(DataComponents.POTION_CONTENTS)
                && patch.forget(type -> type == DataComponents.POTION_CONTENTS || type == DataComponents.POTION_DURATION_SCALE).isEmpty()) {
            return key(stack);
        }
        if (!ContainerItemCounts.isShulker(stack) || !patch.forget(type -> type == DataComponents.CONTAINER).isEmpty()) return null;
        String key = key(stack);
        if (!contents.containsKey(key)) {
            try (var items = ContainerItemCounts.contents(stack)) {
                // Vanilla forbids nested shulkers; do not classify a command-created nested box.
                var ids = items.map(child -> ContainerItemCounts.isShulker(child) ? ""
                                : java.util.Objects.toString(TransferSupplyReader.itemId(child), ""))
                        .collect(Collectors.toUnmodifiableSet());
                contents.put(key, ids);
            }
        }
        return contents.get(key).contains("") ? null : key;
    }

    static String base(String key) {
        int split = key.indexOf('#');
        return split < 0 ? key : key.substring(0, split);
    }

    static boolean variant(String key) { return key.indexOf('#') >= 0; }
}
