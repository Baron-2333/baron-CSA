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
        stock.available(a, a, Map.of("minecraft:dirt", 70, "minecraft:stone", 64), Map.of("minecraft:dirt", 64));
        stock.available(b, a, Map.of("minecraft:dirt", 70, "minecraft:stone", 64), Map.of("minecraft:dirt", 64));
        stock.available(empty, empty, Map.of());
        stock.unavailable(unknown);
        var result = stock.finish();
        check(result.totals().equals(Map.of("minecraft:dirt", 70L, "minecraft:stone", 64L)), "Aggregate actual quantities; do not double-count aliases");
        check(result.transferable().equals(Map.of("minecraft:dirt", 64L)), "Transferable stock is separate and aliases do not duplicate it");
        check(result.counts().get(b) == 134 && result.counts().get(empty) == 0 && !result.counts().containsKey(unknown), "Each binding shows physical count; unknown is not zero");
        check(result.loaded() == 2 && result.unavailable() == 1, "Physical containers versus unavailable bindings");
        check(!new WarehouseStock.Coverage(2, 0, 0, result.unavailable()).complete(),
                "Unread saved bindings make an otherwise complete area scan incomplete");
        check(!new WarehouseStock.Coverage(2, 0, 1, 0).complete(), "Unloaded chunks make a scan incomplete");
        check(!new WarehouseStock.Coverage(2, 1, 0, 0).complete(), "Unread area chests make a scan incomplete");
        check(new WarehouseStock.Coverage(2, 0, 0, 0).complete(), "All known coverage is complete");
        var display = new WarehouseStock.Display();
        display.area(a, b, Map.of("minecraft:stone", 12));
        display.bound(a, Map.of("minecraft:stone", 5));
        display.bound(b, Map.of("minecraft:stone", 7));
        display.bound(unknown, Map.of("minecraft:copper_ingot", 9, "minecraft:stone", 3));
        check(display.finish().equals(Map.of("minecraft:stone", 15L, "minecraft:copper_ingot", 9L)),
                "Fully scanned double chest is counted once; unique bound out-of-area items remain selectable");
        var crossing = new WarehouseStock.Display();
        crossing.area(a, null, Map.of("minecraft:stone", 5));
        crossing.bound(a, Map.of("minecraft:stone", 5));
        crossing.bound(b, Map.of("minecraft:stone", 7));
        crossing.bound(b, Map.of("minecraft:stone", 7));
        check(crossing.finish().equals(Map.of("minecraft:stone", 12L)), "Only the uncovered half is added for a bound crossing chest");
        for (int height : new int[] {150, 170, 240, 480}) {
            int frameHeight = Layout.frame(320, height).height();
            for (boolean categories : new boolean[] {false, true}) {
                int first = Layout.dashboardFirstRow(frameHeight, categories);
                check(Layout.rows(frameHeight - 28, first, 22) > 0, "Dashboard needs one visible row at " + height);
            }
            int grid = Layout.categoryGridTop(frameHeight, 272);
            check(Layout.rows(frameHeight - 26, grid, 22) > 0, "Category detail needs one unobstructed row at " + height);
        }
        check(StockQuantity.lines("zh_cn", 130, 64).equals(new StockQuantity.Lines("2组2个", "130个")),
                "64-stack grouping above raw total");
        check(StockQuantity.lines("zh_cn", 34, 16).equals(new StockQuantity.Lines("2组2个", "34个")),
                "16-stack grouping above raw total");
        check(StockQuantity.lines("zh_cn", 96, 16).equals(new StockQuantity.Lines("6组", "96个")),
                "Exact groups do not display a zero remainder");
        check(StockQuantity.lines("zh_cn", 64, 64).equals(new StockQuantity.Lines("", "64个")),
                "A single stack stays a raw count without a duplicate line");
        check(StockQuantity.lines("zh_cn", 130, 1).equals(new StockQuantity.Lines("", "130个")),
                "Non-stackable means raw count only");
        check(StockQuantity.lines("en_us", 130, 64).equals(new StockQuantity.Lines("2 stacks + 2", "×130")),
                "English grouped quantity and raw total");
        check(StockQuantity.lines("zh_cn", 3_000_000_002L, 64)
                .equals(new StockQuantity.Lines("46875000组2个", "3000000002个")), "Count stays a long");
        for (int height : new int[] {150, 170, 240, 480}) {
            int frameHeight = Layout.frame(320, height).height();
            int available = frameHeight - 28 - Layout.dashboardFirstRow(frameHeight, false);
            var grid = Layout.stockGrid(200, available);
            check(grid.columns() >= 2 && grid.rows() > 0, "Inventory has a real grid at height " + height);
            check(grid.columns() * grid.cellWidth() <= 200 && grid.rows() * grid.cellHeight() <= available,
                    "Grid stays inside content area at height " + height);
        }
        for (int height : new int[] {150, 170, 240, 480}) {
            var frame = Layout.frame(320, height);
            int side = Math.clamp(frame.width() / 5, 70, 104);
            int x = frame.left() + side + 6;
            int width = frame.width() - side - 12;
            int footer = frame.top() + frame.height() - 28;
            var ordering = Layout.orderLayout(x, frame.top(), width, footer);
            var controls = Layout.stockControls(x, frame.top(), ordering.stockWidth());
            var create = controls.create();
            var input = controls.input();
            var output = controls.output();
            check(create.x() == input.x() && input.x() == output.x() && create.right() == output.right()
                    && create.height() == input.height() && input.height() == output.height(), "Right controls share both edges and height");
            check(controls.name().width() >= 32 && controls.name().right() < controls.next().x()
                    && controls.next().right() < create.x() && controls.previous().right() < controls.name().x(),
                    "Warehouse selector, name and create controls do not overlap");
            check(controls.scan().right() < controls.sort().x() && controls.sort().right() < output.x()
                    && controls.intake().right() < input.x() && output.bottom() < frame.top() + Layout.STOCK_ROWS_Y,
                    "Action buttons stay separated and above items");
            var cards = Layout.categoryCards(x, frame.top() + Layout.dashboardFirstRow(frame.height(), true), width, footer);
            check(cards.columns() >= 2 && cards.pageSize() >= 2, "Management shows multiple categories per row");
            check(cards.tile(0).right() < cards.tile(1).x() && cards.tile(0).y() == cards.tile(1).y()
                    && cards.tile(cards.pageSize() - 1).right() == x + width
                    && cards.tile(cards.pageSize() - 1).bottom() <= footer, "Cards fit across the row and clear the footer");
            int availableStock = footer - frame.top() - Layout.STOCK_ROWS_Y - 2;
            check(Layout.INPUT_PORT_Y + Layout.PORT_HEIGHT <= Layout.OUTPUT_PORT_Y
                    && Layout.OUTPUT_PORT_Y + Layout.PORT_HEIGHT <= Layout.STOCK_ROWS_Y,
                    "Input lies immediately above the output without touching the stock grid");
            check(Layout.stockGrid(ordering.stockWidth(), availableStock).rows() > 0,
                    "Both port rows preserve a visible stock row at height " + height);
            check(ordering.stockWidth() >= 108 && ordering.orderX() + ordering.orderWidth() == x + width,
                    "Compact grids and order column stay within the same frame at " + height);
            check(ordering.lineRows() >= 1 && ordering.firstLineY() + 14 * ordering.lineRows() <= footer - 14,
                    "Cart has a visible line without covering navigation at " + height);
        }
        var compactOrderGrid = Layout.stockGrid(114, 36);
        check(compactOrderGrid.columns() == 3 && compactOrderGrid.rows() == 1,
                "The narrow order layout keeps three inventory tiles per row");
        var nine = Layout.stockGrid(324, 130);
        check(nine.columns() == 9 && nine.cellWidth() == 36, "Nine tiles fit at the expected width");
        check(Layout.stockGrid(323, 130).columns() == 8, "Narrower width reduces the column count");
        check(Layout.stockGrid(900, 130).columns() == 9 && Layout.stockGrid(900, 130).cellWidth() == 52,
                "Wide screens do not exceed nine columns or stretch the tiles");
        check(Layout.stockGrid(200, 36).rows() == 1, "Short windows retain a compact row");
        for (int w : new int[] {46, 47, 52}) {
            for (boolean name : new boolean[] {false, true}) {
                for (boolean grouped : new boolean[] {false, true}) {
                    int h = name ? 44 : 34;
                    var tile = Layout.stockTile(51, 71, w, h, name, grouped);
                    check(tile.centerX() == (52 + (51 + w - 2)) / 2.0f, "Shared center matches the visible tile");
                    check(tile.iconY() - 72 == 71 + h - 2 - (tile.totalY() + 8), "Whole icon and text block is vertically centered");
                    check(tile.totalY() == tile.quantityY() + (grouped ? 8 : 0), "Count lines retain their order");
                }
            }
        }
        check(StockQuantity.lines("en_us", 1023, 64).grouped().equals("15 stacks + 63"),
                "The whole remainder must survive narrow cells");
        check(StockQuantity.fitScale(76, 72) < 1.0f && StockQuantity.fitScale(76, 72) * 76 <= 71.001f,
                "Narrow cells scale the full count including a shadow margin");
        check(StockQuantity.fitScale(27, 72) == 1.0f, "Counts that fit retain the original size");
        System.out.println("PASS: warehouse inventory totals, stack quantities, narrow count fitting and grid layout");
    }
    private static void check(boolean pass, String reason) { if (!pass) throw new AssertionError(reason); }
}
