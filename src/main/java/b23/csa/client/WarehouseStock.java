package b23.csa.client;

import b23.csa.storage.ChestKey;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** One read-only inventory snapshot. Missing counts are not zero. */
record WarehouseStock(Map<String, Long> totals, Map<ChestKey, Integer> counts, int loaded, int unavailable) {
    static final class Builder {
        private final Map<String, Long> totals = new LinkedHashMap<>();
        private final Map<ChestKey, Integer> counts = new LinkedHashMap<>();
        private final Set<ChestKey> seen = new HashSet<>();
        private final Set<ChestKey> unavailable = new HashSet<>();

        void available(ChestKey binding, ChestKey physical, Map<String, Integer> items) {
            unavailable.remove(binding);
            counts.put(binding, items.values().stream().mapToInt(Integer::intValue).sum());
            if (seen.add(physical)) items.forEach((id, count) -> totals.merge(id, count.longValue(), Long::sum));
        }

        void unavailable(ChestKey binding) { if (!counts.containsKey(binding)) unavailable.add(binding); }

        WarehouseStock finish() { return new WarehouseStock(Map.copyOf(totals), Map.copyOf(counts), seen.size(), unavailable.size()); }
    }
}
