package b23.csa.client;

import b23.csa.storage.ChestKey;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class AuditIssuesTest {
    public static void main(String[] args) {
        var issues = new AuditIssues();
        var first = new ChestKey("minecraft:overworld", -12, 64, 300);
        var second = new ChestKey("minecraft:overworld", -11, 64, 300);
        var canonical = ChestKey.doubleChest(first, second);
        var target = new AuditMenuTarget<Object, ChestKey>();
        Object inventory = new Object(), opened = new Object(), unrelated = new Object();
        target.opened(inventory, opened, first);
        target.opened(opened, opened, second);
        check(target.closed(opened).equals(first), "A failed use cannot overwrite the actual opened chest");
        check(target.closed(opened) == null, "A close consumes its target once");
        target.opened(inventory, opened, first);
        check(target.closed(unrelated) == null && target.closed(opened) == null, "Unmatched menu does not create a report");
        target.opened(inventory, opened, first);
        target.opened(opened, unrelated, null);
        check(target.closed(unrelated) == null, "Non-container open cannot reuse the previous target");
        var elsewhere = new ChestKey("minecraft:the_nether", -12, 64, 300);
        var counts = new LinkedHashMap<>(Map.of("minecraft:dirt", 12, "minecraft:stone", 64, "minecraft:gravel", 2));
        var allowed = Set.of("minecraft:stone");
        check(issues.update(canonical, "double_chest", counts, allowed).equals(Map.of("minecraft:dirt", 12, "minecraft:gravel", 2)), "Only misplaced item types and counts");
        counts.clear();
        check(issues.latest().getFirst().items().get("minecraft:dirt") == 12, "Records snapshot counts");
        issues.update(elsewhere, "chest", Map.of("minecraft:sand", 8), allowed);
        issues.update(ChestKey.doubleChest(second, first), "double_chest", Map.of("minecraft:dirt", 1), allowed);
        check(issues.latest().stream().map(AuditIssues.Entry::key).toList().equals(List.of(first, elsewhere)), "Deduplicate double chest, preserve dimension and sort newest first");
        check(issues.latest().getFirst().items().equals(Map.of("minecraft:dirt", 1)), "Recheck replaces, not accumulates");
        check(issues.update(canonical, "double_chest", Map.of("minecraft:stone", 1), allowed).isEmpty(), "Clean check has no errors");
        check(issues.latest().size() == 1 && issues.latest().getFirst().key().equals(elsewhere), "Clean recheck only clears its own record");
        issues.clear();
        check(issues.latest().isEmpty(), "World change clears records");
        check(AuditIssues.position(first).equals("(-12, 64, 300)"), "Exact signed block coordinates");
        System.out.println("PASS: audit coordinates, snapshot counts, update and clear");
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
