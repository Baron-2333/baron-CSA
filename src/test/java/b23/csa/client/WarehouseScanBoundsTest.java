package b23.csa.client;

import b23.csa.storage.WarehouseRegion;

public final class WarehouseScanBoundsTest {
    public static void main(String[] args) {
        String dim = "minecraft:overworld";
        var region = new WarehouseRegion(dim, -17, 20, -1, 16, 24, 0);
        var bounds = WarehouseScanBounds.of(region);
        check(bounds.equals(new WarehouseScanBounds(-2, -1, 1, 0)) && bounds.chunks() == 8, "Inclusive chunk coordinates");
        check(WarehouseScanBounds.includes(region, -17, 20, -1) && WarehouseScanBounds.includes(region, 16, 24, 0), "Both selected corners");
        check(!WarehouseScanBounds.includes(region, -18, 20, -1) && !WarehouseScanBounds.includes(region, 15, 25, 0), "Outside and above are excluded");
        var halfChest = new WarehouseRegion(dim, 15, 64, 0, 15, 64, 0);
        check(WarehouseScanBounds.of(halfChest).chunks() == 1
                && WarehouseScanBounds.includes(halfChest, 15, 64, 0)
                && !WarehouseScanBounds.includes(halfChest, 16, 64, 0), "A chest partner outside the scan is excluded across a chunk seam");
        var scope = new WarehouseRegion(dim, 15, 64, 0, 16, 64, 0);
        var first = new b23.csa.storage.ChestKey(dim, 15, 64, 0);
        var second = new b23.csa.storage.ChestKey(dim, 16, 64, 0);
        var otherWorld = new b23.csa.storage.ChestKey("minecraft:the_nether", 15, 64, 0);
        check(WarehouseScanBounds.mixedSource(scope, first, second, null), "The complete double chest may supply mixed stock");
        check(!WarehouseScanBounds.mixedSource(halfChest, first, second, null), "No mixed pickup from a chest extending outside the region");
        check(!WarehouseScanBounds.mixedSource(scope, first, second, first), "Output chest canonical key is excluded");
        check(!WarehouseScanBounds.mixedSource(scope, otherWorld, null, null), "Other dimensions are excluded");
        check(WarehouseScanBounds.mixedSource(scope, first, null, null), "A single chest inside the region qualifies");
        var limit = new WarehouseRegion(dim, 0, 0, 0, 1023, 0, 1023);
        check(WarehouseScanBounds.of(limit).supported(), "Maximum supported area");
        var tooLarge = new WarehouseRegion(dim, 0, 0, 0, 1024, 0, 1023);
        check(!WarehouseScanBounds.of(tooLarge).supported(), "Oversized area rejected");
        var extremes = new WarehouseRegion(dim, Integer.MIN_VALUE, 0, Integer.MIN_VALUE, Integer.MAX_VALUE, 0, Integer.MAX_VALUE);
        check(WarehouseScanBounds.of(extremes).chunks() == 72_057_594_037_927_936L && !WarehouseScanBounds.of(extremes).supported(), "No coordinate overflow");
        System.out.println("PASS: inclusive area bounds, negative chunks and bounded scan size");
    }

    private static void check(boolean ok, String reason) { if (!ok) throw new AssertionError(reason); }
}
