package b23.csa.client;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/** Owns order quantities across trips; the game adapter supplies a fresh inventory and confirmed moves. */
final class TransferTrip {
    private static final class Cargo {
        final int requested;
        final int max;
        int carried;
        int delivered;

        Cargo(int requested, int max) { this.requested = requested; this.max = max; }
        int needed() { return requested - carried - delivered; }
    }

    private final Map<String, Cargo> lines = new LinkedHashMap<>();

    TransferTrip(List<WarehouseOrder.Line> order, ToIntFunction<String> stackLimit) {
        for (var line : order) lines.put(line.item(), new Cargo(line.count(), stackLimit.applyAsInt(line.item())));
    }

    List<WarehouseOrder.Line> outstanding() {
        return lines.entrySet().stream().filter(e -> e.getValue().needed() > 0)
                .map(e -> new WarehouseOrder.Line(e.getKey(), e.getValue().needed())).toList();
    }

    WarehouseOrder.Line nextLoad(List<TransferPlanner.Stack> inventory, Map<String, Integer> supply) {
        for (var entry : lines.entrySet()) {
            var item = entry.getKey();
            var cargo = entry.getValue();
            int need = Math.min(cargo.needed(), supply.getOrDefault(item, 0));
            if (need <= 0) continue;
            int amount = Math.min(need, TransferPlanner.room(inventory, 0, inventory.size(), item, cargo.max));
            if (amount > 0) return new WarehouseOrder.Line(item, amount);
        }
        return null;
    }

    WarehouseOrder.Line nextUnload() {
        for (var entry : lines.entrySet()) {
            if (entry.getValue().carried > 0) return new WarehouseOrder.Line(entry.getKey(), entry.getValue().carried);
        }
        return null;
    }

    List<WarehouseOrder.Line> cargo() {
        return lines.entrySet().stream().filter(e -> e.getValue().carried > 0)
                .map(e -> new WarehouseOrder.Line(e.getKey(), e.getValue().carried)).toList();
    }

    int limit(String item) { return lines.get(item).max; }

    void loaded(WarehouseOrder.Line line) {
        var cargo = lines.get(line.item());
        if (line.count() <= 0 || line.count() > cargo.needed()) throw new IllegalStateException("Invalid pickup amount");
        cargo.carried += line.count();
    }

    void unloaded(WarehouseOrder.Line line) {
        var cargo = lines.get(line.item());
        if (line.count() <= 0 || line.count() > cargo.carried) throw new IllegalStateException("Invalid delivery amount");
        cargo.carried -= line.count();
        cargo.delivered += line.count();
    }

    long carried() { return lines.values().stream().mapToLong(cargo -> cargo.carried).sum(); }
    long delivered() { return lines.values().stream().mapToLong(cargo -> cargo.delivered).sum(); }
    boolean done() { return lines.values().stream().allMatch(cargo -> cargo.delivered == cargo.requested); }
}
