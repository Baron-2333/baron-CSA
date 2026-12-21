package b23.csa.client;

import java.util.List;
import static b23.csa.client.TransferPlanner.*;

public final class TransferClickBatchTest {
    public static void main(String[] args) {
        var before = new View(List.of(new Stack("oak", 4), Stack.EMPTY), Stack.EMPTY, 1);
        var halfway = new View(List.of(Stack.EMPTY, Stack.EMPTY), new Stack("oak", 4), 1);
        var after = new View(List.of(Stack.EMPTY, new Stack("oak", 4)), Stack.EMPTY, 1);
        var pick = new Click(0, 0, Action.PICKUP);
        var place = new Click(1, 0, Action.PICKUP);
        var batch = new TransferClickBatch();
        batch.sent(pick, before, halfway);
        batch.sent(place, halfway, after);
        check(batch.pending(), "Prediction alone leaves clicks pending");
        batch.confirm(pick, before, halfway);
        check(batch.pending() && !batch.failed(), "First receipt cannot confirm the whole burst");
        batch.confirm(place, halfway, after);
        check(!batch.pending() && !batch.failed(), "Matching snapshots confirm the burst");
        check(batch.matchesConfirmed(after) && !batch.matchesConfirmed(halfway),
                "Cannot book a live view that changed after the last confirmation");
        var stale = new TransferClickBatch();
        stale.sent(place, halfway, after);
        stale.confirm(place, halfway, halfway);
        check(stale.failed(), "Server no-op must not confirm a predicted delivery");
        var changed = new TransferClickBatch();
        changed.sent(place, halfway, after);
        changed.confirm(place, before, after);
        check(changed.failed(), "Matching final state cannot hide a changed initial snapshot");
        var missing = new TransferClickBatch();
        missing.sent(place, halfway, after);
        missing.confirm(pick, halfway, after);
        check(missing.failed(), "Out-of-order receipt cannot confirm another click");
        ordinaryOrderReceipts(before, after);
        System.out.println("PASS: click bursts require ordered authoritative slot and cursor snapshots");
    }

    private static void ordinaryOrderReceipts(View before, View after) {
        var click = new Click(0, 0, Action.QUICK_MOVE);
        var delayed = new TransferClickBatch();
        delayed.sent(click, before, after);
        for (int tick = 0; tick < 8; tick++) {
            check(delayed.check(after, 10) == TransferClickBatch.Status.WAITING,
                    "Ordinary order cannot book prediction after the former five-tick settle");
        }
        delayed.confirm(click, before, after);
        check(delayed.check(after, 10) == TransferClickBatch.Status.READY,
                "Delayed authoritative receipt permits accounting");
        var noOp = new TransferClickBatch();
        noOp.sent(click, before, after);
        noOp.confirm(click, before, before);
        check(noOp.check(after, 10) == TransferClickBatch.Status.FAILED,
                "Full server output/no-op refuses predicted delivery");
        var missing = new TransferClickBatch();
        missing.sent(click, before, after);
        for (int tick = 0; tick < 10; tick++) missing.check(after, 10);
        check(missing.check(after, 10) == TransferClickBatch.Status.FAILED,
                "Missing ordinary-order receipt times out without another click");
        missing.confirm(click, before, after);
        check(missing.check(after, 10) == TransferClickBatch.Status.FAILED,
                "Late receipt cannot revive a timed-out order");
        var stopped = new TransferClickBatch();
        stopped.sent(click, before, after);
        stopped.abandon();
        stopped.confirm(click, before, after);
        check(stopped.check(after, 10) == TransferClickBatch.Status.FAILED,
                "Stopped run cannot be revived by a late receipt");
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
