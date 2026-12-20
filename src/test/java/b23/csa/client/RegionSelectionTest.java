package b23.csa.client;

import b23.csa.storage.WarehouseRegion;

public final class RegionSelectionTest {
    public static void main(String[] args) {
        var a = new WarehouseRegion.Point("minecraft:overworld", 8, 80, -1);
        var b = new WarehouseRegion.Point("minecraft:overworld", -2, 64, 3);
        var other = new WarehouseRegion.Point("minecraft:the_nether", 3, 64, 5);
        var draft = new RegionSelection(a.dimension());
        check(draft.preview(b) == null && !draft.pick(null), "No valid first corner yet");
        check(!draft.pick(other) && draft.pick(a), "Accept first point only from the starting dimension");
        check(draft.preview(null).equals(WarehouseRegion.between(a, a)), "Show first block when aimed at air");
        check(draft.preview(b).equals(WarehouseRegion.between(a, b)) && draft.completed() == null, "Aim previews but does not commit the second corner");
        check(!draft.pick(other) && draft.pick(b), "Lock the second corner only in the same dimension");
        check(draft.completed().equals(WarehouseRegion.between(a, b)) && draft.preview(a).equals(draft.completed())
                && !draft.pick(a), "Moving the aim after confirmation must leave the range unchanged");
        check(RegionSelection.plainModifiers(0x1000) && RegionSelection.plainModifiers(0x2000)
                && RegionSelection.plainModifiers(0x3000), "Num Lock and Caps Lock must not suppress the shortcut");
        check(!RegionSelection.plainModifiers(0x3001) && !RegionSelection.plainModifiers(0x0080)
                && !RegionSelection.plainModifiers(0x0100) && !RegionSelection.plainModifiers(0x0800),
                "Shift, Ctrl, Alt and Super combos are not bare F8");
        checkEscapeHold();
        System.out.println("PASS: region selection, shortcut modifiers and Escape press/repeat/release");
    }

    private static void checkEscapeHold() {
        final int release = 0, press = 1, repeat = -1;
        var hold = new EscapeHold();
        check(hold.handle(press, () -> true), "Cancel consumes Escape press");
        check(hold.handle(repeat, () -> { throw new AssertionError("Repeat retriggered cancellation"); }),
                "A held Escape must not pause after cancelling selection");
        check(!hold.handle(release, () -> false) && !hold.handle(repeat, () -> false),
                "Release clears the captured press and is forwarded");
        check(!hold.handle(press, () -> false) && !hold.handle(repeat, () -> false),
                "Ordinary Escape presses remain untouched");
        check(hold.handle(press, () -> true) && !hold.handle(press, () -> false)
                && !hold.handle(repeat, () -> false), "A new press resets capture even after a lost release");
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}