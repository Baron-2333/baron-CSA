package b23.csa.client;

import b23.csa.storage.ChestKey;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class InventoryTallyTest {
    private static final String OAK = "minecraft:oak_log";
    private static final String DIRT = "minecraft:dirt";
    private static final String BOX = "minecraft:blue_shulker_box";

    private record Stack(String id, int count, List<Stack> payload) {
        Stack(String id, int count) { this(id, count, List.of()); }
    }

    public static void main(String[] args) {
        var key = new ChestKey("minecraft:overworld", 1, 64, 2);
        var full = new Stack(BOX, 1, java.util.Collections.nCopies(27, new Stack(OAK, 64)));
        var partial = new Stack(BOX, 1, List.of(new Stack(OAK, 64), new Stack(OAK, 17)));
        var clean = count(new Stack(OAK, 22), full, partial);
        check(clean.equals(Map.of(OAK, 1831)), "Loose + full + partial shulker contents without wrapper");
        var issues = new AuditIssues();
        check(issues.update(key, "chest", clean, Set.of(OAK)).isEmpty(), "Legitimate filled box is quiet");
        var mixed = count(new Stack(OAK, 12), new Stack(BOX, 1, List.of(new Stack(OAK, 11), new Stack(DIRT, 4))),
                new Stack(DIRT, 1));
        check(mixed.equals(Map.of(OAK, 23, DIRT, 5)), "Mixed box counts all contents");
        check(issues.update(key, "chest", mixed, Set.of(OAK)).equals(Map.of(DIRT, 5)), "Warn about actual misplaced contents only");
        check(count(new Stack(BOX, 1)).equals(Map.of(BOX, 1)), "Empty box is counted as an item");
        check(count(new Stack(BOX, 2, List.of(new Stack(OAK, 31)))).equals(Map.of(OAK, 62)), "Stack with repeated filled boxes multiplies contents");
        check(count(new Stack("minecraft:air", 0)).isEmpty(), "Empty slots ignored");
        check(count(new Stack(BOX, 1, List.of(new Stack(BOX, 1, List.of(new Stack(OAK, 8)))))).equals(Map.of(BOX, 1)),
                "Only one level of vanilla shulker contents is expanded");
        System.out.println("PASS: container inventory expansion and clean/mixed audit outcomes");
    }

    private static Map<String, Integer> count(Stack... stacks) {
        var counts = new LinkedHashMap<String, Integer>();
        for (Stack stack : stacks) InventoryTally.add(counts, stack, Stack::id, Stack::count, s -> s.payload().stream());
        return counts;
    }

    private static void check(boolean pass, String reason) { if (!pass) throw new AssertionError(reason); }
}
