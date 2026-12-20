package b23.csa.client;

import java.util.ArrayList;
import java.util.List;

public final class TransferPlannerTest {
    private static final String LOG = "minecraft:oak_log";
    private static final String STONE = "minecraft:stone";
    private static final int MAX = 64;

    public static void main(String[] args) {
        // --- taking from a container into the player inventory ---
        var t1 = new Bench(27);
        t1.container(0, stack(LOG, 64));
        t1.move(Mode.TAKE, LOG, 64);
        checkCounts(t1, LOG, 64, 0);
        check(t1.clicks == 1, "A whole stack is taken with one shift-click");

        var t2 = new Bench(27);
        t2.container(0, stack(LOG, 64));
        t2.move(Mode.TAKE, LOG, 32);
        checkCounts(t2, LOG, 32, 32);
        check(t2.clicks == 2, "32 of 64 takes a half-pick and a placement, got " + t2.clicks);

        var nearWhole = new Bench(27);
        nearWhole.container(0, stack(LOG, 64));
        nearWhole.move(Mode.TAKE, LOG, 63);
        checkCounts(nearWhole, LOG, 63, 1);
        check(nearWhole.clicks == 3, "Return one excess item then place 63");

        var exactLater = new Bench(27);
        exactLater.container(0, stack(LOG, 64));
        exactLater.container(1, stack(LOG, 7));
        exactLater.move(Mode.TAKE, LOG, 7);
        checkCounts(exactLater, LOG, 7, 64);
        check(exactLater.clicks == 1 && exactLater.count(0, LOG) == 64, "Choose the exact later stack");

        var t3 = new Bench(54);
        t3.container(0, stack(LOG, 64));
        t3.container(1, stack(LOG, 10));
        t3.container(2, stack(STONE, 64));
        t3.move(Mode.TAKE, LOG, 70);
        checkCounts(t3, LOG, 70, 4);
        check(t3.countContainer(STONE) == 64, "Other items in the container are untouched");

        var t4 = new Bench(27);
        t4.container(0, stack(LOG, 3));
        t4.container(1, stack(LOG, 3));
        t4.move(Mode.TAKE, LOG, 5);
        checkCounts(t4, LOG, 5, 1);

        // inventory already holds some of the item: merging must count towards the amount
        var t5 = new Bench(27);
        t5.container(0, stack(LOG, 64));
        t5.inventory(0, stack(LOG, 50));
        t5.move(Mode.TAKE, LOG, 64);
        checkCounts(t5, LOG, 114, 0);

        // only one free slot: a partial split must fill that slot and return the remainder
        var t6 = new Bench(27);
        t6.container(0, stack(LOG, 64));
        for (int i = 0; i < 35; i++) t6.inventory(i, stack(STONE, 64));
        t6.move(Mode.TAKE, LOG, 32);
        checkCounts(t6, LOG, 32, 32);
        check(t6.countInventory(STONE) == 35 * 64 && t6.cursor.empty(), "Partial split leaves everything else intact");

        // not enough in the container: rejected before any click
        var t7 = new Bench(27);
        t7.container(0, stack(LOG, 10));
        check(!t7.view().map(v -> TransferPlanner.canTake(v, LOG, 20, MAX)).orElseThrow(),
                "Missing supply is rejected before clicking");
        check(t7.countInventory(LOG) == 0 && t7.countContainer(LOG) == 10 && t7.cursor.empty(),
                "No item is moved when supply is missing");
        check(t7.view().map(v -> TransferPlanner.canTake(v, LOG, 10, MAX)).orElseThrow(),
                "Exactly available supply is accepted");

        // no room in the inventory: rejected before any click
        var t8 = new Bench(27);
        t8.container(0, stack(LOG, 64));
        for (int i = 0; i < 36; i++) t8.inventory(i, stack(STONE, 64));
        check(!t8.view().map(v -> TransferPlanner.canTake(v, LOG, 10, MAX)).orElseThrow(), "Full inventory is rejected");
        check(t8.countContainer(LOG) == 64 && t8.cursor.empty(), "Full inventory leaves the container untouched");

        // --- putting from the player inventory into a container ---
        var p1 = new Bench(27);
        p1.inventory(0, stack(LOG, 64));
        p1.move(Mode.PUT, LOG, 32);
        checkCounts(p1, LOG, 32, 32);
        check(p1.clicks == 2, "Putting 32 of 64 takes two clicks, got " + p1.clicks);

        var p2 = new Bench(27);
        p2.inventory(0, stack(LOG, 64));
        p2.inventory(1, stack(LOG, 10));
        p2.move(Mode.PUT, LOG, 70);
        checkCounts(p2, LOG, 4, 70);

        var p3 = new Bench(27);
        p3.container(0, stack(LOG, 60));
        p3.inventory(0, stack(LOG, 64));
        p3.move(Mode.PUT, LOG, 10);
        checkCounts(p3, LOG, 54, 70);
        check(p3.count(0, LOG) == 64 && p3.count(1, LOG) == 6, "Slot 0 is topped up before slot 1");

        var p4 = new Bench(27);
        p4.container(0, stack(LOG, 64));
        for (int i = 1; i < 27; i++) p4.container(i, stack(STONE, 64));
        p4.inventory(0, stack(LOG, 10));
        check(!p4.view().map(v -> TransferPlanner.canPut(v, LOG, 10, MAX)).orElseThrow(),
                "A full container is rejected before clicking");
        check(p4.countInventory(LOG) == 10 && p4.countContainer(LOG) == 64 && p4.cursor.empty(),
                "A full container leaves the player inventory untouched");

        var p5 = new Bench(27);
        check(!p5.view().map(v -> TransferPlanner.canPut(v, LOG, 5, MAX)).orElseThrow(),
                "Missing items in the inventory are rejected before clicking");

        // unstackable items move one per slot
        var u1 = new Bench(27, 1);
        u1.container(0, stack(STONE, 1));
        u1.container(1, stack(STONE, 1));
        u1.container(2, stack(STONE, 1));
        u1.move(Mode.TAKE, STONE, 2);
        checkCounts(u1, STONE, 2, 1);

        // Exact splits in both directions, with an existing partial destination, for 16 and 64 limits.
        for (int limit : new int[] {16, 64}) {
            for (int size = 1; size <= limit; size++) {
                for (int amount = 1; amount <= size; amount++) {
                    for (Mode mode : Mode.values()) {
                        var trial = new Bench(27, limit);
                        if (mode == Mode.TAKE) {
                            trial.container(0, stack(LOG, size));
                            trial.inventory(0, stack(LOG, limit - 3));
                        } else {
                            trial.inventory(0, stack(LOG, size));
                            trial.container(0, stack(LOG, limit - 3));
                        }
                        trial.move(mode, LOG, amount);
                        checkCounts(trial, LOG, mode == Mode.TAKE ? limit - 3 + amount : size - amount,
                                mode == Mode.TAKE ? size - amount : limit - 3 + amount);
                    }
                }
            }
        }

        var limited = new Bench(27);
        limited.container(0, stack(LOG, 64));
        limited.inventory(0, stack(LOG, 47));
        for (int i = 1; i < 36; i++) limited.inventory(i, stack(STONE, 64));
        limited.move(Mode.TAKE, LOG, 17);
        checkCounts(limited, LOG, 64, 47);
        check(limited.clicks == 1, "A stack can shift-click exactly into 17 units of remaining room; clicks=" + limited.clicks);

        var freesSlot = new Bench(27);
        freesSlot.container(0, stack(LOG, 63));
        for (int i = 1; i < 27; i++) freesSlot.container(i, stack(STONE, 64));
        freesSlot.inventory(0, stack(LOG, 64));
        freesSlot.inventory(1, stack(LOG, 1));
        for (int i = 2; i < 36; i++) freesSlot.inventory(i, stack(STONE, 64));
        freesSlot.move(Mode.PUT, LOG, 1);
        check(freesSlot.count(27, LOG) == 64 && freesSlot.slots.get(28).empty(),
                "A tied Shift-click must empty the smaller stack to free a slot for the next trip");

        var cancelSplit = new Bench(27);
        cancelSplit.container(0, stack(LOG, 64));
        var pick = TransferPlanner.nextTake(cancelSplit.view().orElseThrow(), LOG, 17, MAX, -1).click();
        cancelSplit.apply(pick);
        var putBack = TransferPlanner.nextTake(cancelSplit.view().orElseThrow(), LOG, 0, MAX, pick.slot());
        cancelSplit.apply(putBack.click());
        check(cancelSplit.cursor.empty() && cancelSplit.countContainer(LOG) == 64 && cancelSplit.countInventory(LOG) == 0,
                "Cancelling a split can return the cursor without taking another item");

        // --- capacity helpers ---
        var inv = List.of(stack(LOG, 50), stack(STONE, 64), stack(null, 0), stack(LOG, 30));
        check(TransferPlanner.room(inv, 0, 4, LOG, MAX) == 14 + 64 + 34, "Room counts partial stacks and empty slots");
        check(TransferPlanner.roomLeavingEmptySlot(inv, 0, 4, LOG, MAX) == 14 + 34,
                "Reserving the only empty slot drops its capacity");
        check(TransferPlanner.roomLeavingEmptySlot(List.of(stack(LOG, 50), stack(LOG, 30)), 0, 2, LOG, MAX) == 0,
                "No empty slot means no room for a shulker box");
        var menuInv = new ArrayList<TransferPlanner.Stack>();
        for (int i = 0; i < 27; i++) menuInv.add(i == 0 ? stack(LOG, 30) : stack(STONE, 64));
        for (int i = 0; i < 9; i++) menuInv.add(i == 0 ? stack(null, 0) : stack(STONE, 64));
        check(TransferPlanner.roomLeavingHotbarSlot(menuInv, 0, LOG, MAX) == 34,
                "Keeping the only empty hotbar slot caps taking to the main-inventory room");
        check(TransferPlanner.roomLeavingHotbarSlot(List.of(stack(STONE, 64), stack(STONE, 64)), 0, LOG, MAX) == 0,
                "No empty hotbar slot blocks shulker box handling");

        System.out.println("PASS: exact-count container click planning, conservation and capacity checks");
    }

    enum Mode { TAKE, PUT }

    private static TransferPlanner.Stack stack(String id, int count) {
        return new TransferPlanner.Stack(id, count);
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    private static void checkCounts(Bench bench, String item, int inventory, int container) {
        check(bench.countInventory(item) == inventory, "Inventory count expected " + inventory
                + " got " + bench.countInventory(item));
        check(bench.countContainer(item) == container, "Container count expected " + container
                + " got " + bench.countContainer(item));
    }

    /** Minimal vanilla-like menu model for running the click planner to completion. */
    static final class Bench {
        final int cs;
        final int maxStack;
        final List<TransferPlanner.Stack> slots = new ArrayList<>();
        TransferPlanner.Stack cursor = TransferPlanner.Stack.EMPTY;
        int clicks;

        Bench(int containerSize) { this(containerSize, MAX); }

        Bench(int containerSize, int maxStack) {
            cs = containerSize;
            this.maxStack = maxStack;
            for (int i = 0; i < cs + 36; i++) slots.add(TransferPlanner.Stack.EMPTY);
        }

        void container(int slot, TransferPlanner.Stack stack) { slots.set(slot, stack); }
        void inventory(int index, TransferPlanner.Stack stack) { slots.set(cs + index, stack); }

        int count(int slot, String item) {
            var s = slots.get(slot);
            return item.equals(s.id()) ? s.count() : 0;
        }

        int countContainer(String item) { return TransferPlanner.count(slots, 0, cs, item); }
        int countInventory(String item) { return TransferPlanner.count(slots, cs, cs + 36, item); }

        java.util.Optional<TransferPlanner.View> view() {
            return java.util.Optional.of(new TransferPlanner.View(List.copyOf(slots), cursor, cs));
        }

        void move(Mode mode, String item, int amount) {
            int before = countContainer(item) + countInventory(item);
            int pickSlot = planInternal(mode, item, amount);
            check(pickSlot >= -1, "Plan failed");
            check(cursor.empty(), "Cursor must be empty after the plan");
            check(countContainer(item) + countInventory(item) == before, "Total item count must be preserved");
            check(clicks > 0, "At least one click is needed");
        }

        /** Returns the planner error, or null when the plan finished. */
        String plan(Mode mode, String item, int amount) {
            String error = planError(mode, item, amount);
            return error;
        }

        private String planError(Mode mode, String item, int amount) {
            int baseline = mode == Mode.TAKE ? countInventory(item) : countContainer(item);
            int pickSlot = -1;
            clicks = 0;
            for (int guard = 0; guard < 600; guard++) {
                var view = new TransferPlanner.View(List.copyOf(slots), cursor, cs);
                int delta = (mode == Mode.TAKE ? countInventory(item) : countContainer(item)) - baseline;
                int remaining = amount - delta;
                var step = mode == Mode.TAKE
                        ? TransferPlanner.nextTake(view, item, remaining, maxStack, pickSlot)
                        : TransferPlanner.nextPut(view, item, remaining, maxStack, pickSlot);
                if (step.error() != null) return step.error();
                if (step.done()) return null;
                var click = step.click();
                if (cursor.empty() && click.action() == TransferPlanner.Action.PICKUP) {
                    if (mode == Mode.TAKE && click.slot() < cs) pickSlot = click.slot();
                    if (mode == Mode.PUT && click.slot() >= cs) pickSlot = click.slot();
                }
                apply(click);
                clicks++;
            }
            throw new AssertionError("Planner did not finish within 600 clicks");
        }

        private int planInternal(Mode mode, String item, int amount) {
            String error = planError(mode, item, amount);
            if (error != null) throw new AssertionError("Plan failed: " + error);
            return 0;
        }

        void apply(TransferPlanner.Click click) {
            if (click.action() == TransferPlanner.Action.QUICK_MOVE) quickMove(click.slot());
            else if (click.button() == 0) leftClick(click.slot());
            else rightClick(click.slot());
        }

        void leftClick(int slot) {
            var s = slots.get(slot);
            if (cursor.empty()) {
                if (s.empty()) return;
                cursor = s;
                slots.set(slot, TransferPlanner.Stack.EMPTY);
                return;
            }
            if (!s.empty() && !s.id().equals(cursor.id())) {
                slots.set(slot, cursor);
                cursor = s;
                return;
            }
            int room = s.empty() ? maxStack : maxStack - s.count();
            if (room <= 0) return;
            int moved = Math.min(cursor.count(), room);
            slots.set(slot, new TransferPlanner.Stack(s.empty() ? cursor.id() : s.id(),
                    (s.empty() ? 0 : s.count()) + moved));
            cursor = cursor.count() == moved ? TransferPlanner.Stack.EMPTY
                    : new TransferPlanner.Stack(cursor.id(), cursor.count() - moved);
        }

        void rightClick(int slot) {
            var s = slots.get(slot);
            if (cursor.empty()) {
                if (s.empty()) return;
                int taken = (s.count() + 1) / 2;
                cursor = new TransferPlanner.Stack(s.id(), taken);
                slots.set(slot, s.count() == taken ? TransferPlanner.Stack.EMPTY
                        : new TransferPlanner.Stack(s.id(), s.count() - taken));
                return;
            }
            if (s.empty()) {
                slots.set(slot, new TransferPlanner.Stack(cursor.id(), 1));
            } else if (s.id().equals(cursor.id()) && s.count() < maxStack) {
                slots.set(slot, new TransferPlanner.Stack(s.id(), s.count() + 1));
            } else {
                return;
            }
            cursor = cursor.count() == 1 ? TransferPlanner.Stack.EMPTY
                    : new TransferPlanner.Stack(cursor.id(), cursor.count() - 1);
        }

        void quickMove(int slot) {
            var s = slots.get(slot);
            if (s.empty()) return;
            int from = slot < cs ? cs : 0;
            int to = slot < cs ? cs + 36 : cs;
            int step = slot < cs ? -1 : 1;   // chest shift-click fills the hotbar (end) first
            int start = slot < cs ? to - 1 : from;
            int left = s.count();
            String id = s.id();
            for (int i = start; left > 0 && (step < 0 ? i >= from : i < to); i += step) {
                var t = slots.get(i);
                if (t.empty() || !t.id().equals(id) || t.count() >= maxStack) continue;
                int moved = Math.min(left, maxStack - t.count());
                slots.set(i, new TransferPlanner.Stack(id, t.count() + moved));
                left -= moved;
            }
            for (int i = start; left > 0 && (step < 0 ? i >= from : i < to); i += step) {
                var t = slots.get(i);
                if (!t.empty()) continue;
                int moved = Math.min(left, maxStack);
                slots.set(i, new TransferPlanner.Stack(id, moved));
                left -= moved;
            }
            slots.set(slot, left == 0 ? TransferPlanner.Stack.EMPTY : stack(id, left));
        }
    }
}
