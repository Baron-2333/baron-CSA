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

    /**
     * Next click to move exactly {@code remaining} more items from the container into the player inventory.
     * {@code remaining} is the number still missing in the inventory compared with the start of this take.
     * {@code returnSlot} is the container slot a partially moved stack was picked up from, or -1.
     */
    static Step nextTake(View view, String item, int remaining, int maxStack, int returnSlot) {
        Stack cursor = view.cursor();
        if (!cursor.empty()) {
            if (!item.equals(cursor.id())) return Step.failed("cursor");
            if (remaining > 0) {
                int place = inventoryRoomSlot(view, item, maxStack);
                if (place >= 0) return Step.of(new Click(place, 1, Action.PICKUP));
            }
            if (returnSlot < 0 || returnSlot >= view.containerSize()) return Step.failed("cursor");
            if (!view.slots().get(returnSlot).empty()) return Step.failed("cursor");
            return Step.of(new Click(returnSlot, 0, Action.PICKUP));
        }
        if (remaining <= 0) return Step.finished();
        int source = firstContainerStack(view, item);
        if (source < 0) return Step.failed("source");
        int available = view.slots().get(source).count();
        int room = room(view.slots(), view.inventoryStart(), view.inventoryEnd(), item, maxStack);
        if (room <= 0) return Step.failed("room");
        if (available <= remaining && available <= room) {
            return Step.of(new Click(source, 0, Action.QUICK_MOVE));
        }
        return Step.of(new Click(source, 0, Action.PICKUP));
    }

    /**
     * Next click to move exactly {@code remaining} more items from the player inventory into the container.
     * {@code remaining} is the number still missing in the container compared with the start of this put.
     * {@code pickSlot} is the inventory slot a partially moved stack was picked up from, or -1.
     */
    static Step nextPut(View view, String item, int remaining, int maxStack, int pickSlot) {
        Stack cursor = view.cursor();
        if (!cursor.empty()) {
            if (!item.equals(cursor.id())) return Step.failed("cursor");
            if (remaining > 0) {
                int target = containerRoomSlot(view, item, maxStack);
                if (target >= 0) return Step.of(new Click(target, 1, Action.PICKUP));
            }
            if (pickSlot < view.inventoryStart() || pickSlot >= view.inventoryEnd()) return Step.failed("cursor");
            return Step.of(new Click(pickSlot, 0, Action.PICKUP));
        }
        if (remaining <= 0) return Step.finished();
        int target = containerRoomSlot(view, item, maxStack);
        if (target < 0) return Step.failed("container_room");
        int source = firstInventoryStack(view, item);
        if (source < 0) return Step.failed("source");
        int available = view.slots().get(source).count();
        if (available <= remaining) return Step.of(new Click(source, 0, Action.QUICK_MOVE));
        return Step.of(new Click(source, 0, Action.PICKUP));
    }

    private static int firstContainerStack(View view, String item) {
        for (int i = 0; i < view.containerSize(); i++) {
            Stack stack = view.slots().get(i);
            if (!stack.empty() && item.equals(stack.id())) return i;
        }
        return -1;
    }

    private static int firstInventoryStack(View view, String item) {
        for (int i = view.inventoryStart(); i < view.inventoryEnd() && i < view.slots().size(); i++) {
            Stack stack = view.slots().get(i);
            if (!stack.empty() && item.equals(stack.id())) return i;
        }
        return -1;
    }

    /** Inventory slot that accepts one more item: a partial stack first, then an empty slot. */
    private static int inventoryRoomSlot(View view, String item, int maxStack) {
        int empty = -1;
        for (int i = view.inventoryStart(); i < view.inventoryEnd() && i < view.slots().size(); i++) {
            Stack stack = view.slots().get(i);
            if (stack.empty()) {
                if (empty < 0) empty = i;
            } else if (item.equals(stack.id()) && stack.count() < maxStack) {
                return i;
            }
        }
        return empty;
    }

    /** Container slot that accepts one more item: a partial stack first, then an empty slot. */
    private static int containerRoomSlot(View view, String item, int maxStack) {
        int empty = -1;
        for (int i = 0; i < view.containerSize(); i++) {
            Stack stack = view.slots().get(i);
            if (stack.empty()) {
                if (empty < 0) empty = i;
            } else if (item.equals(stack.id()) && stack.count() < maxStack) {
                return i;
            }
        }
        return empty;
    }
}
