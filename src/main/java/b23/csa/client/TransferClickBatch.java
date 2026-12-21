package b23.csa.client;

import java.util.ArrayDeque;

/** Verifies server-thread snapshots in the same order as the vanilla clicks were sent. */
final class TransferClickBatch {
    private record Expected(TransferPlanner.Click click, TransferPlanner.View before, TransferPlanner.View after) {}
    private final ArrayDeque<Expected> pending = new ArrayDeque<>();
    enum Status { WAITING, READY, FAILED }
    private boolean failed;
    private int waitTicks;
    private TransferPlanner.View confirmed;

    void sent(TransferPlanner.Click click, TransferPlanner.View before, TransferPlanner.View after) {
        if (failed) throw new IllegalStateException("Stopped click batch");
        pending.add(new Expected(click, before, after));
    }

    /** Called once per client tick, before planning or accounting any further movement. */
    Status check(TransferPlanner.View view, int timeout) {
        if (failed) return Status.FAILED;
        if (pending()) {
            if (++waitTicks > timeout) { abandon(); return Status.FAILED; }
            return Status.WAITING;
        }
        waitTicks = 0;
        if (!matchesConfirmed(view)) { abandon(); return Status.FAILED; }
        return Status.READY;
    }

    /** Terminal: a late receipt must never revive an expired or finished run. */
    void abandon() { failed = true; pending.clear(); }

    void confirm(TransferPlanner.Click click, TransferPlanner.View before, TransferPlanner.View after) {
        if (failed) return;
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
