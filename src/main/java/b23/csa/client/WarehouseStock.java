package b23.csa.client;

import b23.csa.storage.ChestKey;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** One read-only inventory snapshot. Missing counts are not zero. */
record WarehouseStock(Map<String, Long> totals, Map<ChestKey, Integer> counts, int loaded, int unavailable, Map<String, Long> transferable, WarehouseOrder.OutputRoom outputRoom) {
    /** Region discovery and saved bindings can fail independently; don't present them as one count. */
    record Coverage(int areaRead, int areaUnread, int missingChunks, int unreadBindings) {
        boolean complete() { return areaUnread == 0 && missingChunks == 0 && unreadBindings == 0; }
    }

    /** Display union: area coverage marks the exact block halves already counted. */
    static final class Display {
        private final Set<ChestKey> seen = new HashSet<>();
        private final Map<String, Long> totals = new LinkedHashMap<>();

        void area(ChestKey first, ChestKey second, Map<String, Integer> items) {
            seen.add(first);
            if (second != null) seen.add(second);
            add(items);
        }

        boolean needs(ChestKey half) { return !seen.contains(half); }

        void bound(ChestKey half, Map<String, Integer> items) {
            if (seen.add(half)) add(items);
        }

        private void add(Map<String, Integer> items) {
            items.forEach((id, count) -> totals.merge(id, count.longValue(), Long::sum));
        }

        Map<String, Long> finish() { return Map.copyOf(totals); }
    }

    static final class Builder {
        private final Map<String, Long> totals = new LinkedHashMap<>();
        private final Map<String, Long> transferable = new LinkedHashMap<>();
        private final Map<ChestKey, Integer> counts = new LinkedHashMap<>();
        private final Set<ChestKey> seen = new HashSet<>();
        private final Set<ChestKey> unavailable = new HashSet<>();

        void available(ChestKey binding, ChestKey physical, Map<String, Integer> items) {
            available(binding, physical, items, Map.of());
        }

        void available(ChestKey binding, ChestKey physical, Map<String, Integer> items, Map<String, Integer> movable) {
            unavailable.remove(binding);
            counts.put(binding, items.values().stream().mapToInt(Integer::intValue).sum());
            if (seen.add(physical)) {
                items.forEach((id, count) -> totals.merge(id, count.longValue(), Long::sum));
                movable.forEach((id, count) -> transferable.merge(id, count.longValue(), Long::sum));
            }
        }

        void unavailable(ChestKey binding) { if (!counts.containsKey(binding)) unavailable.add(binding); }

        WarehouseStock finish() { return finish(null); }
        WarehouseStock finish(WarehouseOrder.OutputRoom outputRoom) {
            return new WarehouseStock(Map.copyOf(totals), Map.copyOf(counts), seen.size(), unavailable.size(),
                    Map.copyOf(transferable), outputRoom);
        }
    }
}
