package b23.csa.client;

import b23.csa.storage.ChestKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.function.BiPredicate;

/** Plans wrong-category transfers against shared destination capacity, without touching any slots. */
final class WarehouseSort {
    record Box(ChestKey key, String category, Map<String, Integer> stock, WarehouseOrder.OutputRoom room) {}
    record Move(ChestKey from, ChestKey to, List<WarehouseOrder.Line> items) {}
    record Plan(List<Move> moves, long left) {}
    private record Pair(ChestKey from, ChestKey to) {}

    static Plan plan(List<Box> boxes, Map<String, Set<String>> rules, ToIntFunction<String> limit) {
        return plan(boxes, rules, limit, (from, to) -> true);
    }

    static Plan plan(List<Box> boxes, Map<String, Set<String>> rules, ToIntFunction<String> limit,
                     BiPredicate<ChestKey, ChestKey> eligible) {
        var owner = new HashMap<String, String>();
        var ambiguous = new java.util.HashSet<String>();
        rules.forEach((category, items) -> items.forEach(item -> {
            var previous = owner.putIfAbsent(item, category);
            if (previous != null && !previous.equals(category)) ambiguous.add(item);
        }));
        var available = new LinkedHashMap<ChestKey, Capacity>();
        for (var box : boxes) if (box.room() != null) available.put(box.key(), new Capacity(box.room()));
        var moves = new LinkedHashMap<Pair, List<WarehouseOrder.Line>>();
        long left = 0;
        for (var source : boxes) {
            if (!available.containsKey(source.key())) continue;
            for (var stack : new java.util.TreeMap<>(source.stock()).entrySet()) {
                var item = stack.getKey();
                if (rules.getOrDefault(source.category(), Set.of()).contains(item)) continue;
                var target = owner.get(item);
                int remaining = stack.getValue();
                if (target != null && !ambiguous.contains(item)) {
                    for (var dest : boxes) {
                        var capacity = available.get(dest.key());
                        if (capacity == null || !target.equals(dest.category()) || !eligible.test(source.key(), dest.key())) continue;
                        int amount = capacity.reserve(item, remaining, limit.applyAsInt(item));
                        if (amount > 0) {
                            moves.computeIfAbsent(new Pair(source.key(), dest.key()), ignored -> new ArrayList<>())
                                    .add(new WarehouseOrder.Line(item, amount));
                            remaining -= amount;
                        }
                        if (remaining == 0) break;
                    }
                }
                left += remaining;
            }
        }
        return new Plan(moves.entrySet().stream().map(e -> new Move(e.getKey().from(), e.getKey().to(), List.copyOf(e.getValue())))
                .toList(), left);
    }

    private static final class Capacity {
        int slots;
        final Map<String, Long> partial;
        Capacity(WarehouseOrder.OutputRoom room) { slots = room.freeSlots(); partial = new HashMap<>(room.partialRoom()); }

        int reserve(String item, int requested, int limit) {
            if (limit < 1) return 0;
            long existing = partial.getOrDefault(item, 0L);
            int picked = (int) Math.min(requested, existing + (long) slots * limit);
            long fromNew = Math.max(0, picked - existing);
            int used = (int) ((fromNew + limit - 1) / limit);
            slots -= used;
            partial.put(item, existing + (long) used * limit - picked);
            return picked;
        }
    }

    private WarehouseSort() {}
}
