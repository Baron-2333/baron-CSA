package b23.csa.client;

import java.util.ArrayDeque;

/** Verifies server-thread snapshots in the same order as the vanilla clicks were sent. */
final class TransferClickBatch {
    private record Expected(TransferPlanner.Click click, TransferPlanner.View before, TransferPlanner.View after) {}
    private final ArrayDeque<Expected> pending = new ArrayDeque<>();
    private boolean failed;
    private TransferPlanner.View confirmed;

    void sent(TransferPlanner.Click click, TransferPlanner.View before, TransferPlanner.View after) {
        pending.add(new Expected(click, before, after));
    }

    void confirm(TransferPlanner.Click click, TransferPlanner.View before, TransferPlanner.View after) {
        var expected = pending.poll();
        if (expected == null || !expected.click().equals(click)
                || !expected.before().equals(before) || !expected.after().equals(after)) failed = true;
        else confirmed = after;
    }

    boolean matchesConfirmed(TransferPlanner.View view) {
        return !failed && pending.isEmpty() && (confirmed == null || confirmed.equals(view));
    }

    boolean failed() { return failed; }
    boolean pending() { return !pending.isEmpty(); }
}
