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
        var mixed = new ChestKey(dim, 3, 0, 0);
        var secondMixed = new ChestKey(dim, 4, 0, 0);
        var emptySlot = new WarehouseOrder.OutputRoom(1, Map.of());
        var wood = new WarehouseSort.Box(a, "wood", Map.of("oak", 3, "stone", 12, "unknown", 7, "other", 2), emptySlot);
        var blocks = new WarehouseSort.Box(b, "blocks", Map.of(), emptySlot);
        var dump = new WarehouseSort.Box(mixed, null, Map.of("oak", 16, "unknown", 5, "other", 8),
                new WarehouseOrder.OutputRoom(0, Map.of("unknown", 4L)));
        var anotherDump = new WarehouseSort.Box(secondMixed, null, Map.of(), emptySlot);
        var bothWays = WarehouseSort.plan(List.of(wood, blocks, dump, anotherDump), rules, id -> 64);
        check(bothWays.moves().equals(List.of(
                new WarehouseSort.Move(a, b, List.of(new WarehouseOrder.Line("stone", 12))),
                new WarehouseSort.Move(a, mixed, List.of(new WarehouseOrder.Line("unknown", 4))),
                new WarehouseSort.Move(a, secondMixed, List.of(new WarehouseOrder.Line("unknown", 3))),
                new WarehouseSort.Move(mixed, a, List.of(new WarehouseOrder.Line("oak", 16))))),
                "Sort from mixed to classified, from classified to classified, and from classified to mixed");
        check(bothWays.left() == 8, "Ambiguous mixed items stay, but correctly stored items are not reported as misplaced");
        var noWoodRoom = WarehouseSort.plan(List.of(new WarehouseSort.Box(a, "wood", Map.of(), noRoom), dump, anotherDump), rules, id -> 64);
        check(noWoodRoom.moves().isEmpty() && noWoodRoom.left() == 24,
                "Do not put a classified item in a different mixed box when its proper destination is full");
        var noMixedRoom = WarehouseSort.plan(List.of(new WarehouseSort.Box(a, "wood", Map.of("unknown", 7), emptySlot),
                new WarehouseSort.Box(mixed, null, Map.of(), noRoom)), rules, id -> 64);
        check(noMixedRoom.moves().isEmpty() && noMixedRoom.left() == 7, "No mixed room leaves unclassified cargo in its source");
        var partialWins = WarehouseSort.plan(List.of(
                new WarehouseSort.Box(mixed, null, Map.of("cobble", 1, "stone", 1), noRoom),
                new WarehouseSort.Box(a, "blocks", Map.of(), emptySlot),
                new WarehouseSort.Box(b, "blocks", Map.of(), new WarehouseOrder.OutputRoom(0, Map.of("cobble", 1L)))),
                Map.of("blocks", Set.of("cobble", "stone")), id -> 64);
        check(Set.copyOf(partialWins.moves()).equals(Set.of(
                new WarehouseSort.Move(mixed, b, List.of(new WarehouseOrder.Line("cobble", 1))),
                new WarehouseSort.Move(mixed, a, List.of(new WarehouseOrder.Line("stone", 1))))) && partialWins.left() == 0,
                "A compatible stack in a later box must be used before the only empty slot");
        var oneLine = WarehouseSort.plan(List.of(
                new WarehouseSort.Box(mixed, null, Map.of("stone", 17), noRoom),
                new WarehouseSort.Box(a, "blocks", Map.of(), new WarehouseOrder.OutputRoom(1, Map.of("stone", 7L)))),
                rules, id -> 64);
        check(oneLine.moves().equals(List.of(new WarehouseSort.Move(mixed, a, List.of(new WarehouseOrder.Line("stone", 17)))))
                        && oneLine.left() == 0, "A merge plus a new stack is one order line per item and box pair");
        System.out.println("PASS: mixed/classified sorting, ambiguous ownership and reserved destination slots");
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
