package b23.csa.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class WarehouseRegionTest {
    private static final String WORLD = "minecraft:overworld";
    private static final WarehouseRegion.Point FIRST = new WarehouseRegion.Point(WORLD, 12, 72, -3);
    private static final WarehouseRegion.Point SECOND = new WarehouseRegion.Point(WORLD, -5, 64, 15);

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        var area = WarehouseRegion.between(FIRST, SECOND);
        check(area.equals(WarehouseRegion.between(SECOND, FIRST)), "Corner selection order must not matter");
        check(area.minX() == -5 && area.minY() == 64 && area.minZ() == -3 && area.maxX() == 12
                && area.maxY() == 72 && area.maxZ() == 15, "All three axes must be normalized independently");
        check(area.contains(FIRST) && area.contains(SECOND) && area.contains(new WarehouseRegion.Point(WORLD, 0, 68, 0)),
                "Both corners and the interior must be included");
        check(!area.contains(new WarehouseRegion.Point(WORLD, 0, 73, 0))
                && !area.contains(new WarehouseRegion.Point("minecraft:the_nether", 0, 68, 0)), "Exclude other floors and dimensions");
        var unit = WarehouseRegion.between(FIRST, FIRST);
        check(unit.contains(FIRST) && unit.minY() == unit.maxY(), "One block is a valid selection");
        rejects(() -> WarehouseRegion.between(FIRST, new WarehouseRegion.Point("minecraft:the_nether", 0, 68, 0)));

        var firstWorld = new WarehouseRegions(root.resolve("world-one"));
        var secondWorld = new WarehouseRegions(root.resolve("world-two"));
        check(firstWorld.list().isEmpty() && !Files.exists(root), "Listing a fresh world must not write a file");
        String name = "\u4e3b\u57fa\u5730";
        check(firstWorld.create("  " + name + "  ", area), "New region must be saved");
        firstWorld.create("annex", unit);
        check(new WarehouseRegions(root.resolve("world-one")).list().equals(List.of(
                new WarehouseRegions.Entry("annex", unit), new WarehouseRegions.Entry(name, area))), "Named regions must survive reopening");
        check(!firstWorld.create(name, unit), "Duplicate name must be reported without overwriting");
        rejects(() -> firstWorld.create("   ", unit));
        rejects(() -> firstWorld.create("a\nb", unit));
        check(firstWorld.list().contains(new WarehouseRegions.Entry(name, area)) && firstWorld.list().size() == 2,
                "An invalid name or duplicate must not replace a region");
        check(firstWorld.delete("annex") && !firstWorld.delete("annex"), "Deleting a region is idempotent");
        check(new WarehouseRegions(root.resolve("world-one")).list().equals(
                List.of(new WarehouseRegions.Entry(name, area))), "Deleted region is removed from disk");
        check(secondWorld.list().isEmpty(), "Regions must not leak into a different world");
        Path blocked = root.resolve("blocked");
        Path file = blocked.resolve("b23-csa/regions.properties");
        Files.createDirectories(file);
        Files.writeString(file.resolve("sentinel"), "keep");
        try {
            new WarehouseRegions(blocked).create("failure", unit);
            throw new AssertionError("An unreadable existing file must not be overwritten");
        } catch (IOException expected) {
            check(Files.readString(file.resolve("sentinel")).equals("keep"), "Existing data must be left intact");
        }
        System.out.println("PASS: warehouse region geometry, validation and world-local persistence");
    }

    private static void rejects(Checked task) throws Exception {
        try {
            task.run();
            throw new AssertionError("Expected invalid input to be rejected");
        } catch (IllegalArgumentException expected) { }
    }

    private interface Checked { void run() throws Exception; }
    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
