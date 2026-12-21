package b23.csa.client;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Pure inventory projection and guarded category-rule selection; never touches world entities. */
final class WarehouseItemView {
    static final class Removal {
        private final Set<String> selected = new HashSet<>();
        private List<String> confirmation = List.of();

        void toggle(String id, List<String> current) {
            if (!current.contains(id)) return;
            if (!selected.remove(id)) selected.add(id);
            disarm();
        }

        List<String> targets(List<String> current) {
            return current.stream().filter(selected::contains).distinct().toList();
        }

        boolean contains(String id) { return selected.contains(id); }
        boolean armed() { return !confirmation.isEmpty(); }
        void disarm() { confirmation = List.of(); }
        void clear() { selected.clear(); disarm(); }

        /** Only a second explicit request for precisely the same selection may write. */
        List<String> request(List<String> current) {
            var targets = targets(current);
            if (!targets.isEmpty() && targets.equals(confirmation)) {
                disarm();
                return targets;
            }
            confirmation = targets;
            return List.of();
        }
    }

    private WarehouseItemView() {}

    record RulePage(int number, List<String> items) {}

    static RulePage rulePage(List<String> items, int requested, int size) {
        if (size <= 0 || items.isEmpty()) return new RulePage(0, List.of());
        int page = Math.clamp(requested, 0, (items.size() - 1) / size);
        int first = page * size;
        return new RulePage(page, List.copyOf(items.subList(first, Math.min(items.size(), first + size))));
    }

    static List<Map.Entry<String, Long>> inventory(Map<String, Long> stock, List<ItemIndex.Entry> names,
                                                    String query, boolean count, boolean chinese) {
        if (stock.isEmpty()) return List.of();
        String normalized = ItemIndex.normalize(query);
        var allNames = new HashMap<String, ItemIndex.Entry>();
        for (var entry : names) if (stock.containsKey(entry.id())) allNames.put(entry.id(), entry);
        var matches = new HashSet<String>();
        if (!normalized.isEmpty())
            for (var entry : ItemIndex.filter(List.copyOf(allNames.values()), query)) matches.add(entry.id());
        Comparator<Map.Entry<String, Long>> byName = Comparator.comparing(entry -> {
            var name = allNames.get(entry.getKey());
            if (name == null) return entry.getKey();
            return chinese && !name.pinyin().isEmpty() ? name.pinyin() : ItemIndex.normalize(name.en());
        });
        byName = byName.thenComparing(Map.Entry.comparingByKey());
        var ordering = count ? Comparator.<Map.Entry<String, Long>>comparingLong(Map.Entry::getValue)
                .reversed().thenComparing(byName) : byName;
        return stock.entrySet().stream()
                .filter(entry -> normalized.isEmpty() || matches.contains(entry.getKey())
                        || entry.getKey().contains(normalized))
                .map(entry -> Map.entry(entry.getKey(), entry.getValue()))
                .sorted(ordering).toList();
    }
}
