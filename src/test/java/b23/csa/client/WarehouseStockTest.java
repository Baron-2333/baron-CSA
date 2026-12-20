package b23.csa.client;

import b23.csa.storage.ChestKey;
import java.util.Map;

public final class WarehouseStockTest {
    public static void main(String[] args) {
        var a = new ChestKey("minecraft:overworld", 15, 64, 8);
        var b = new ChestKey("minecraft:overworld", 16, 64, 8);
        var empty = new ChestKey("minecraft:overworld", 30, 64, 8);
        var unknown = new ChestKey("minecraft:overworld", 60, 64, 8);
        var stock = new WarehouseStock.Builder();
        stock.available(a, a, Map.of("minecraft:dirt", 70, "minecraft:stone", 64));
        stock.available(b, a, Map.of("minecraft:dirt", 70, "minecraft:stone", 64));
        stock.available(empty, empty, Map.of());
        stock.unavailable(unknown);
        var result = stock.finish();
        check(result.totals().equals(Map.of("minecraft:dirt", 70L, "minecraft:stone", 64L)), "Aggregate actual quantities; do not double-count aliases");
        check(result.counts().get(b) == 134 && result.counts().get(empty) == 0 && !result.counts().containsKey(unknown), "Each binding shows physical count; unknown is not zero");
        check(result.loaded() == 2 && result.unavailable() == 1, "Physical containers versus unavailable bindings");
        for (int height : new int[] {150, 170, 240, 480}) {
            int frameHeight = Layout.frame(320, height).height();
            for (boolean categories : new boolean[] {false, true}) {
                int first = Layout.dashboardFirstRow(frameHeight, categories);
                check(Layout.rows(frameHeight - 28, first, 22) > 0, "Dashboard needs one visible row at " + height);
            }
            int grid = Layout.categoryGridTop(frameHeight, 272);
            check(Layout.rows(frameHeight - 26, grid, 22) > 0, "Category detail needs one unobstructed row at " + height);
        }
        System.out.println("PASS: warehouse inventory counts, alias deduplication, unknowns and compact layout");
    }
    private static void check(boolean pass, String reason) { if (!pass) throw new AssertionError(reason); }
}
