package b23.csa.client;

import java.util.List;
import java.util.Map;

public final class WarehouseOrderTest {
    public static void main(String[] args) {
        var order = new WarehouseOrder();
        var available = Map.of("stone", 64L, "dirt", 16L, "wood", 1L);
        check(order.lines(available).isEmpty());
        order.select("stone"); order.edit("stone", "32");
        order.select("dirt"); order.edit("dirt", "16"); order.select("stone");
        check(order.items().equals(List.of("stone", "dirt")));
        var submitted = order.lines(available);
        check(submitted.equals(List.of(new WarehouseOrder.Line("stone", 32), new WarehouseOrder.Line("dirt", 16))));
        check(!new WarehouseOrder.OutputRoom(1, Map.of()).fits(submitted, id -> 64));
        check(new WarehouseOrder.OutputRoom(1, Map.of("stone", 32L)).fits(submitted, id -> 64));
        check(!new WarehouseOrder.OutputRoom(2, Map.of()).fits(submitted, id -> 16));
        check(new WarehouseOrder.OutputRoom(3, Map.of()).fits(submitted, id -> 16));
        check(new WarehouseOrder.OutputRoom(0, Map.of("stone", 32L, "dirt", 16L)).fits(submitted, id -> 64));
        order.edit("dirt", "17"); check(order.lines(available).isEmpty());
        order.edit("dirt", "2147483648"); check(order.lines(available).isEmpty());
        order.edit("dirt", ""); check(order.lines(available).isEmpty());
        order.remove("dirt"); order.select("wood");
        check(order.lines(available).getLast().equals(new WarehouseOrder.Line("wood", 1)));
        check(submitted.getLast().equals(new WarehouseOrder.Line("dirt", 16)));
        order.clear(); check(order.items().isEmpty());
        // Packed contents are still visible in the gross stock and must not make an order valid.
        var snapshot = new WarehouseStock.Builder();
        var chest = new b23.csa.storage.ChestKey("minecraft:overworld", 1, 2, 3);
        snapshot.available(chest, chest, Map.of("stone", 96, "dirt", 64), Map.of("stone", 32));
        var stock = snapshot.finish();
        check(stock.totals().get("stone") == 96L && stock.totals().get("dirt") == 64L);
        order.select("stone"); order.edit("stone", "33");
        check(order.lines(stock.transferable()).isEmpty());
        order.edit("stone", "32"); check(order.lines(stock.transferable()).size() == 1);
        order.select("dirt"); check(order.lines(stock.transferable()).isEmpty());
        check(ContainerLookup.Kind.CHEST.transferSource() && ContainerLookup.Kind.DOUBLE_CHEST.transferSource()
                && ContainerLookup.Kind.BARREL.transferSource() && !ContainerLookup.Kind.SHULKER_BOX.transferSource());
        System.out.println("PASS: ordered multi-item cart, invalid quantities, removal and snapshot isolation");
    }
    private static void check(boolean value) { if (!value) throw new AssertionError("Warehouse order"); }
}
