package b23.csa.client;

import java.util.Map;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;

/** Counts a filled container as its contents, not as an additional item. */
final class InventoryTally {
    private InventoryTally() {}

    static <T> void add(Map<String, Integer> counts, T stack, Function<T, String> id,
                        ToIntFunction<T> size, Function<T, Stream<T>> contents) {
        int outerCount = size.applyAsInt(stack);
        if (outerCount <= 0) return;
        boolean filled = false;
        try (Stream<T> inner = contents.apply(stack)) {
            var items = inner.iterator();
            while (items.hasNext()) {
                T child = items.next();
                int childCount = size.applyAsInt(child);
                if (childCount <= 0) continue;
                filled = true;
                merge(counts, id.apply(child), outerCount * childCount);
            }
        }
        if (!filled) merge(counts, id.apply(stack), outerCount);
    }

    private static void merge(Map<String, Integer> counts, String id, int count) {
        if (id != null) counts.merge(id, count, Integer::sum);
    }
}
