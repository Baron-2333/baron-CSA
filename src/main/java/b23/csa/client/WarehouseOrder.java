package b23.csa.client;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Editable, ordered cart. Invalid quantities are retained for correction, never silently clamped. */
final class WarehouseOrder {
    record Line(String item, int count) {}
    record OutputRoom(int freeSlots, Map<String, Long> partialRoom) {
        OutputRoom { partialRoom = Map.copyOf(partialRoom); }

        boolean fits(List<Line> order, java.util.function.ToIntFunction<String> stackLimit) {
            long remainingSlots = freeSlots;
            for (var line : order) {
                int max = Math.max(1, stackLimit.applyAsInt(line.item()));
                long extras = Math.max(0, line.count() - partialRoom.getOrDefault(line.item(), 0L));
                remainingSlots -= (extras + max - 1) / max;
                if (remainingSlots < 0) return false;
            }
            return true;
        }
    }
    private final Map<String, String> entries = new LinkedHashMap<>();

    void select(String item) { entries.putIfAbsent(item, "1"); }
    void edit(String item, String value) { if (entries.containsKey(item)) entries.put(item, value); }
    void remove(String item) { entries.remove(item); }
    void clear() { entries.clear(); }
    String value(String item) { return entries.getOrDefault(item, ""); }
    boolean contains(String item) { return entries.containsKey(item); }
    List<String> items() { return List.copyOf(entries.keySet()); }

    List<Line> lines(Map<String, Long> available) {
        var result = new java.util.ArrayList<Line>();
        for (var entry : entries.entrySet()) {
            int count = parse(entry.getValue());
            if (count < 1 || count > available.getOrDefault(entry.getKey(), 0L)) return List.of();
            result.add(new Line(entry.getKey(), count));
        }
        return List.copyOf(result);
    }

    static int parse(String text) {
        if (text.isEmpty() || text.length() > 10 || !text.chars().allMatch(c -> c >= '0' && c <= '9')) return 0;
        try { return Integer.parseInt(text); }
        catch (NumberFormatException failure) { return 0; }
    }
}
