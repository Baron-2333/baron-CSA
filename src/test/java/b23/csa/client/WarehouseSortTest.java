package b23.csa.client;

import b23.csa.storage.ChestKey;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class WarehouseSortTest {
    public static void main(String[] args) {
        var dim = "minecraft:overworld";
        var a = new ChestKey(dim, 0, 0, 0);
        var b = new ChestKey(dim, 1, 0, 0);
        var c = new ChestKey(dim, 2, 0, 0);
        var noRoom = new WarehouseOrder.OutputRoom(0, Map.of());
        var rules = Map.of("wood", Set.of("oak", "other"), "blocks", Set.of("stone", "dirt", "other"));
        var result = WarehouseSort.plan(List.of(new WarehouseSort.Box(a, "wood", Map.of("stone", 40, "oak", 3, "unknown", 2), noRoom),
                new WarehouseSort.Box(b, "blocks", Map.of(), new WarehouseOrder.OutputRoom(1, Map.of("stone", 3L))),
                new WarehouseSort.Box(c, "wood", Map.of("stone", 40, "dirt", 1), noRoom)), rules, id -> 64);
        check(result.moves().equals(List.of(new WarehouseSort.Move(a, b, List.of(new WarehouseOrder.Line("stone", 40))),
                new WarehouseSort.Move(c, b, List.of(new WarehouseOrder.Line("stone", 27))))), "Unique ownership and reserved shared slots");
        check(result.left() == 16, "Unavailable target and unclassified items stay put");
        var twoTargets = List.of(new WarehouseSort.Box(a, "wood", Map.of("stone", 35), noRoom),
                new WarehouseSort.Box(b, "blocks", Map.of(), new WarehouseOrder.OutputRoom(1, Map.of())),
                new WarehouseSort.Box(c, "blocks", Map.of(), new WarehouseOrder.OutputRoom(1, Map.of())));
        var fallback = WarehouseSort.plan(twoTargets, rules, id -> 64, (from, to) -> !to.equals(b));
        check(fallback.moves().equals(List.of(new WarehouseSort.Move(a, c, List.of(new WarehouseOrder.Line("stone", 35))))),
                "An unreachable first destination is skipped in favor of another classified box");
        var blocked = WarehouseSort.plan(twoTargets, rules, id -> 64, (from, to) -> false);
        check(blocked.moves().isEmpty() && blocked.left() == 35, "No route leaves all cargo in its source");
        var locked = new WarehouseSort.Box(b, "blocks", Map.of(), null);
        var sortingWithLock = WarehouseSort.plan(List.of(twoTargets.getFirst(), locked, twoTargets.getLast()), rules, id -> 64);
        check(sortingWithLock.moves().equals(List.of(new WarehouseSort.Move(a, c, List.of(new WarehouseOrder.Line("stone", 35))))),
                "An unavailable destination with unread slots must not prevent a valid same-category move");
        var lockedOnly = WarehouseSort.plan(List.of(twoTargets.getFirst(), locked), rules, id -> 64);
        check(lockedOnly.moves().isEmpty() && lockedOnly.left() == 35,
                "When the only destination is locked nothing is removed from the source");
        var ambiguous = WarehouseSort.plan(List.of(new WarehouseSort.Box(a, "misc", Map.of("other", 8), noRoom),
                new WarehouseSort.Box(b, "wood", Map.of(), new WarehouseOrder.OutputRoom(1, Map.of()))), rules, id -> 64);
        check(ambiguous.moves().isEmpty() && ambiguous.left() == 8, "Ambiguous items are not moved");
        System.out.println("PASS: wrong-category routing and reserved destination slots");
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
