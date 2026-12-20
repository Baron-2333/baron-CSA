package b23.csa.client;

import b23.csa.storage.ChestKey;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Latest known bad contents per container for the active single-player world. */
final class AuditIssues {
    record Entry(ChestKey key, String kind, Map<String, Integer> items) {}

    private final LinkedHashMap<ChestKey, Entry> entries = new LinkedHashMap<>();

    Map<String, Integer> update(ChestKey key, String kind, Map<String, Integer> counts, Set<String> allowed) {
        var unexpected = new LinkedHashMap<String, Integer>();
        counts.forEach((id, count) -> { if (!allowed.contains(id)) unexpected.put(id, count); });
        if (unexpected.isEmpty()) {
            entries.remove(key);
            return Map.of();
        }
        var items = Collections.unmodifiableMap(unexpected);
        entries.putLast(key, new Entry(key, kind, items));
        return items;
    }

    List<Entry> latest() { return List.copyOf(entries.reversed().values()); }

    void clear() { entries.clear(); }

    static String position(ChestKey key) {
        return "(" + key.x() + ", " + key.y() + ", " + key.z() + ")";
    }
}
