package b23.csa.client;

import b23.csa.storage.ChestKey;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/** One input visit can collect cargo for multiple destinations. Only confirmed pickups are assigned to stops. */
final class IntakeBatch {
    private final TransferTrip cargo;
    private final List<Stop> stops = new ArrayList<>();
    private int next;

    IntakeBatch(List<WarehouseSort.Move> moves, ToIntFunction<String> limit) {
        var totals = new LinkedHashMap<String, Integer>();
        for (var move : moves) {
            var quotas = new LinkedHashMap<String, Integer>();
            for (var line : move.items()) {
                quotas.merge(line.item(), line.count(), Math::addExact);
                totals.merge(line.item(), line.count(), Math::addExact);
            }
            stops.add(new Stop(move.to(), quotas));
        }
        cargo = new TransferTrip(totals.entrySet().stream()
                .map(e -> new WarehouseOrder.Line(e.getKey(), e.getValue())).toList(), limit);
    }

    TransferTrip cargo() { return cargo; }

    Stop nextStop() {
        while (next < stops.size()) {
            var stop = stops.get(next);
            if (!stop.remaining().isEmpty()) return stop;
            next++;
        }
        return null;
    }

    final class Stop {
        private final ChestKey target;
        private final Map<String, Integer> quotas;

        private Stop(ChestKey target, Map<String, Integer> quotas) {
            this.target = target;
            this.quotas = quotas;
        }

        ChestKey target() { return target; }

        List<WarehouseOrder.Line> remaining() {
            var remaining = new ArrayList<WarehouseOrder.Line>();
            for (var line : cargo.cargo()) {
                int count = Math.min(line.count(), quotas.getOrDefault(line.item(), 0));
                if (count > 0) remaining.add(new WarehouseOrder.Line(line.item(), count));
            }
            return List.copyOf(remaining);
        }

        void unload(WarehouseOrder.Line line) {
            int quota = quotas.getOrDefault(line.item(), 0);
            if (line.count() <= 0 || quota < line.count()) throw new IllegalStateException("Invalid intake delivery amount");
            cargo.unloaded(line);
            quotas.put(line.item(), quota - line.count());
        }
    }
}
