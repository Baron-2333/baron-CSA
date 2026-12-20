package b23.csa.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class TransferTripTest {
    public static void main(String[] args) {
        var trip = new TransferTrip(List.of(new WarehouseOrder.Line("oak", 64), new WarehouseOrder.Line("stone", 16),
                new WarehouseOrder.Line("pearl", 20)), id -> id.equals("pearl") ? 16 : 64);
        var inv = new ArrayList<>(java.util.Collections.nCopies(36, new TransferPlanner.Stack("other", 64)));
        inv.set(0, TransferPlanner.Stack.EMPTY);
        inv.set(1, new TransferPlanner.Stack("stone", 48));
        var load = trip.nextLoad(inv, Map.of("oak", 64, "stone", 16, "pearl", 20));
        check(load.equals(new WarehouseOrder.Line("oak", 64)), "Exactly one free slot shared by item types");
        trip.loaded(load);
        inv.set(0, new TransferPlanner.Stack("oak", 64));
        load = trip.nextLoad(inv, Map.of("stone", 16, "pearl", 20));
        check(load.equals(new WarehouseOrder.Line("stone", 16)), "A full-looking inventory still accepts compatible items");
        trip.loaded(load);
        inv.set(1, new TransferPlanner.Stack("stone", 64));
        check(trip.nextLoad(inv, Map.of("pearl", 20)) == null && trip.carried() == 80, "Unload only when no remaining item fits");
        check(trip.nextUnload().equals(new WarehouseOrder.Line("oak", 64)), "Unload only the quantities taken for this order");
        trip.unloaded(trip.nextUnload()); trip.unloaded(trip.nextUnload());
        check(trip.delivered() == 80 && !trip.done(), "Remaining quantities survive the output visit");
        inv.set(0, TransferPlanner.Stack.EMPTY);
        check(trip.nextLoad(inv, Map.of("pearl", 20)).equals(new WarehouseOrder.Line("pearl", 16)), "Use the item's real stack limit");
        trip.loaded(new WarehouseOrder.Line("pearl", 16));
        trip.unloaded(trip.nextUnload());
        trip.loaded(new WarehouseOrder.Line("pearl", 4));
        trip.unloaded(trip.nextUnload());
        check(trip.done() && trip.delivered() == 100 && trip.carried() == 0, "All order lines are exact");
        var cancelled = new TransferTrip(List.of(new WarehouseOrder.Line("oak", 384)), id -> 64);
        cancelled.loaded(new WarehouseOrder.Line("oak", 256));
        cancelled.unloaded(cancelled.nextUnload());
        check(cancelled.delivered() == 256 && cancelled.outstanding().getFirst().count() == 128,
                "Cancellation can settle only the completed clicks without committing the full line");
        System.out.println("PASS: multi-item trip reuse, compatible stack space and exact delivery");
    }

    private static void check(boolean ok, String reason) { if (!ok) throw new AssertionError(reason); }
}
