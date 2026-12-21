package b23.csa.client;

import b23.csa.storage.ChestKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/** Plans wrong-category transfers against shared destination capacity, without touching any slots. */
final class WarehouseSort {
    /** A null category means an unbound, mixed-storage container. */
    record Box(ChestKey key, String category, Map<String, Integer> stock, WarehouseOrder.OutputRoom room) {}
    record Move(ChestKey from, ChestKey to, List<WarehouseOrder.Line> items) {}
    record Plan(List<Move> moves, long left) {}
    /** Rules use base IDs; a filled shulker requires every contained ID to have the same unique owner. */
    record RuleItems(Set<String> ids, boolean requireCategory) {}
    private record Pair(ChestKey from, ChestKey to) {}

    static Plan plan(List<Box> boxes, Map<String, Set<String>> rules, ToIntFunction<String> limit) {
        return plan(boxes, rules, limit, (from, to) -> true);
    }

    static Plan plan(List<Box> boxes, Map<String, Set<String>> rules, ToIntFunction<String> limit,
                     BiPredicate<ChestKey, ChestKey> eligible) {
        return plan(boxes, rules, limit, eligible, item -> new RuleItems(Set.of(item), false));
    }

    static Plan plan(List<Box> boxes, Map<String, Set<String>> rules, ToIntFunction<String> limit,
                     BiPredicate<ChestKey, ChestKey> eligible, Function<String, RuleItems> ruleItems) {
        return allocate(boxes, boxes, false, rules, limit, eligible, ruleItems);
    }

    static Plan intake(Box input, List<Box> destinations, Map<String, Set<String>> rules,
                       ToIntFunction<String> limit, BiPredicate<ChestKey, ChestKey> eligible) {
        return intake(input, destinations, rules, limit, eligible, item -> new RuleItems(Set.of(item), false));
    }

    static Plan intake(Box input, List<Box> destinations, Map<String, Set<String>> rules,
                       ToIntFunction<String> limit, BiPredicate<ChestKey, ChestKey> eligible,
                       Function<String, RuleItems> ruleItems) {
        return allocate(List.of(input), destinations, true, rules, limit, eligible, ruleItems);
    }

    private static Plan allocate(List<Box> sources, List<Box> destinations, boolean intake,
                                 Map<String, Set<String>> rules, ToIntFunction<String> limit,
                                 BiPredicate<ChestKey, ChestKey> eligible, Function<String, RuleItems> ruleItems) {
        var owner = new HashMap<String, String>();
        var ambiguous = new java.util.HashSet<String>();
        rules.forEach((category, items) -> items.forEach(item -> {
            var previous = owner.putIfAbsent(item, category);
            if (previous != null && !previous.equals(category)) ambiguous.add(item);
        }));
        var available = new LinkedHashMap<ChestKey, Capacity>();
        for (var box : destinations) if (box.room() != null) available.put(box.key(), new Capacity(box.room()));
        var moves = new LinkedHashMap<Pair, Map<String, Integer>>();
        long left = 0;
        for (var source : sources) {
            if (source.room() == null) continue;
            for (var stack : new java.util.TreeMap<>(source.stock()).entrySet()) {
                var item = stack.getKey();
                var match = ruleItems.apply(item);
                var ids = match.ids();
                var first = ids.iterator().next();
                var target = owner.get(first);
                if (!intake && (source.category() == null ? ids.stream().noneMatch(owner::containsKey)
                        : rules.getOrDefault(source.category(), Set.of()).containsAll(ids))) continue;
                int remaining = stack.getValue();
                if ((!match.requireCategory() || target != null) && ids.stream().noneMatch(ambiguous::contains)
                        && ids.stream().allMatch(id -> java.util.Objects.equals(target, owner.get(id)))) {
                    int stackLimit = limit.applyAsInt(item);
                    // Search every eligible destination's compatible stacks before reserving any new slot.
                    for (int pass = 0; pass < 2 && remaining > 0; pass++) {
                        for (var dest : destinations) {
                            var capacity = available.get(dest.key());
                            if (capacity == null || source.key().equals(dest.key()) || !java.util.Objects.equals(target, dest.category())
                                    || !eligible.test(source.key(), dest.key())) continue;
                            int amount = capacity.reserve(item, remaining, stackLimit, pass == 1);
                            if (amount > 0) {
                                moves.computeIfAbsent(new Pair(source.key(), dest.key()), ignored -> new LinkedHashMap<>())
                                        .merge(item, amount, Integer::sum);
                                remaining -= amount;
                            }
                            if (remaining == 0) break;
                        }
                    }
                }
                left += remaining;
            }
        }
        return new Plan(moves.entrySet().stream().map(e -> new Move(e.getKey().from(), e.getKey().to(),
                e.getValue().entrySet().stream().map(item -> new WarehouseOrder.Line(item.getKey(), item.getValue())).toList()))
                .toList(), left);
    }

    private static final class Capacity {
        int slots;
        final Map<String, Long> partial;
        Capacity(WarehouseOrder.OutputRoom room) { slots = room.freeSlots(); partial = new HashMap<>(room.partialRoom()); }

        int reserve(String item, int requested, int limit, boolean allowNewSlots) {
            if (limit < 1) return 0;
            long existing = partial.getOrDefault(item, 0L);
            int picked = (int) Math.min(requested, existing + (allowNewSlots ? (long) slots * limit : 0));
            if (picked == 0) return 0;
            long fromNew = Math.max(0, picked - existing);
            int used = (int) ((fromNew + limit - 1) / limit);
            slots -= used;
            partial.put(item, existing + (long) used * limit - picked);
            return picked;
        }
    }

    private WarehouseSort() {}
}
