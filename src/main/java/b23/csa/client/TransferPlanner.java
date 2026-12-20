package b23.csa.client;

import java.util.List;

/**
 * One-click-at-a-time planning for moving an exact number of items between a container menu and the player
 * inventory. Pure Java: the caller reads the live menu into a {@link View}, applies the returned click through
 * the game and asks again on the next tick, so the plan always follows the real slots.
 *
 * <p>Slot indices follow vanilla container menus: container slots are {@code 0 .. containerSize-1}, then the
 * 27 main inventory slots and the 9 hotbar slots ({@code containerSize .. containerSize+35}).
 */
final class TransferPlanner {
    record Stack(String id, int count) {
        static final Stack EMPTY = new Stack(null, 0);

        Stack {
            if (count <= 0 || id == null) {
                id = null;
                count = 0;
            }
        }

        boolean empty() { return id == null; }
    }

    enum Action { PICKUP, QUICK_MOVE }

    /** button 0 is left click, 1 is right click (only meaningful for PICKUP). */
    record Click(int slot, int button, Action action) {}

    /** The menu as the player sees it right now. */
    record View(List<Stack> slots, Stack cursor, int containerSize) {
        int inventoryStart() { return containerSize; }
        int inventoryEnd() { return containerSize + 36; }
    }

    record Step(Click click, boolean done, String error) {
        static Step of(Click click) { return new Step(click, false, null); }
        static Step finished() { return new Step(null, true, null); }
        static Step failed(String error) { return new Step(null, false, error); }
    }

    private TransferPlanner() {}

    static int count(List<Stack> slots, int from, int to, String item) {
        int total = 0;
        for (int i = from; i < Math.min(to, slots.size()); i++) {
            Stack stack = slots.get(i);
            if (item.equals(stack.id())) total += stack.count();
        }
        return total;
    }

    /** Free capacity for the item in the given slot range: partial stacks first, then empty slots. */
    static int room(List<Stack> slots, int from, int to, String item, int maxStack) {
        int room = 0;
        for (int i = from; i < Math.min(to, slots.size()); i++) {
            Stack stack = slots.get(i);
            if (stack.empty()) room += maxStack;
            else if (item.equals(stack.id())) room += Math.max(0, maxStack - stack.count());
        }
        return room;
    }

    /** Capacity that can be used while keeping at least one inventory slot completely empty. */
    static int roomLeavingEmptySlot(List<Stack> slots, int from, int to, String item, int maxStack) {
        int empty = 0;
        int partial = 0;
        for (int i = from; i < Math.min(to, slots.size()); i++) {
            Stack stack = slots.get(i);
            if (stack.empty()) empty++;
            else if (item.equals(stack.id())) partial += Math.max(0, maxStack - stack.count());
        }
        return empty == 0 ? 0 : partial + (empty - 1) * maxStack;
    }

    /**
     * Capacity that can be used while keeping at least one hotbar slot empty (needed to hold a shulker box).
     * Hotbar slots are the last nine slots of the inventory range, matching vanilla container menus.
     */
    static int roomLeavingHotbarSlot(List<Stack> slots, int containerSize, String item, int maxStack) {
        int mainRoom = room(slots, containerSize, containerSize + 27, item, maxStack);
        int emptyHotbar = 0;
        for (int i = containerSize + 27; i < Math.min(containerSize + 36, slots.size()); i++) {
            if (slots.get(i).empty()) emptyHotbar++;
        }
        return emptyHotbar == 0 ? 0 : mainRoom + (emptyHotbar - 1) * maxStack;
    }

    /**
     * Pre-check for {@link #nextTake}: the container must hold the whole amount and the inventory must have
     * room for it, so a shortage is reported before the first click.
     */
    static boolean canTake(View view, String item, int amount, int maxStack) {
        return count(view.slots(), 0, view.containerSize(), item) >= amount
                && room(view.slots(), view.inventoryStart(), view.inventoryEnd(), item, maxStack) >= amount;
    }

    /** Pre-check for {@link #nextPut}. */
    static boolean canPut(View view, String item, int amount, int maxStack) {
        return count(view.slots(), view.inventoryStart(), view.inventoryEnd(), item) >= amount
                && room(view.slots(), 0, view.containerSize(), item, maxStack) >= amount;
    }

    /** Move exactly the remaining quantity; return any held remainder to its original slot. */
    static Step nextTake(View view, String item, int remaining, int maxStack, int returnSlot) {
        return next(view, item, remaining, maxStack, returnSlot, true);
    }

    static Step nextPut(View view, String item, int remaining, int maxStack, int returnSlot) {
        return next(view, item, remaining, maxStack, returnSlot, false);
    }

    private static Step next(View view, String item, int remaining, int maxStack, int origin, boolean take) {
        int from = take ? 0 : view.inventoryStart();
        int until = Math.min(view.slots().size(), take ? view.containerSize() : view.inventoryEnd());
        int dest = take ? view.inventoryStart() : 0;
        int end = Math.min(view.slots().size(), take ? view.inventoryEnd() : view.containerSize());
        var slots = view.slots();
        var cursor = view.cursor();
        if (!cursor.empty()) {
            if (!item.equals(cursor.id()) || origin < from || origin >= until) return Step.failed("cursor");
            int originRoom = capacity(slots.get(origin), item, maxStack);
            if (remaining <= 0) {
                return originRoom >= cursor.count() ? pickup(origin, 0) : Step.failed("cursor");
            }
            // Top up compatible partial stacks before opening an empty slot. If a left click will
            // not exceed the request, it can place several items at once even into a nearly full slot.
            int place = roomSlot(slots, dest, end, item, maxStack);
            if (place < 0) return Step.failed(take ? "room" : "container_room");
            int moves = Math.min(cursor.count(), capacity(slots.get(place), item, maxStack));
            if (moves <= remaining) return pickup(place, 0);
            int excess = cursor.count() - remaining;
            if (excess < remaining && originRoom >= excess) return pickup(origin, 1);
            return pickup(place, 1);
        }
        if (remaining <= 0) return Step.finished();
        int free = room(slots, dest, end, item, maxStack);
        if (free < remaining) return Step.failed(take ? "room" : "container_room");
        // Prefer the biggest whole stack that fits, even if an earlier source slot would need splitting.
        int whole = -1;
        int split = -1;
        int splitCost = Integer.MAX_VALUE;
        for (int i = from; i < until; i++) {
            var stack = slots.get(i);
            if (!item.equals(stack.id())) continue;
            int size = stack.count();
            int shifted = Math.min(size, free);
            if (shifted <= remaining) {
                int best = whole < 0 ? 0 : slots.get(whole).count();
                int bestShifted = Math.min(best, free);
                if (shifted > bestShifted || (shifted == bestShifted && size == shifted && best > bestShifted)) whole = i;
            } else {
                int half = (size + 1) / 2;
                int cost = Math.min(size - remaining, remaining);
                if (half >= remaining) cost = Math.min(cost, half - remaining);
                if (cost < splitCost) { split = i; splitCost = cost; }
            }
        }
        if (whole >= 0) return Step.of(new Click(whole, 0, Action.QUICK_MOVE));
        if (split < 0) return Step.failed("source");
        int size = slots.get(split).count();
        int half = (size + 1) / 2;
        return pickup(split, half >= remaining && half - remaining <= size - remaining ? 1 : 0);
    }

    private static Step pickup(int slot, int button) {
        return Step.of(new Click(slot, button, Action.PICKUP));
    }

    private static int capacity(Stack stack, String item, int maxStack) {
        if (stack.empty()) return maxStack;
        return item.equals(stack.id()) ? Math.max(0, maxStack - stack.count()) : 0;
    }

    private static int roomSlot(List<Stack> slots, int from, int end, String item, int maxStack) {
        int empty = -1;
        for (int i = from; i < end; i++) {
            var stack = slots.get(i);
            if (stack.empty()) {
                if (empty < 0) empty = i;
            } else if (capacity(stack, item, maxStack) > 0) {
                return i;
            }
        }
        return empty;
    }
}
