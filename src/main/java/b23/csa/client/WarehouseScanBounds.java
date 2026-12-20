package b23.csa.client;

import b23.csa.storage.ChestKey;
import b23.csa.storage.WarehouseRegion;

/** Horizontal chunk coverage of an inclusive warehouse selection. */
record WarehouseScanBounds(int minX, int minZ, int maxX, int maxZ) {
    // Controls the maximum single-server-task scan, even if a selection spans an entire dimension.
    static final long MAX_CHUNKS = 4_096;

    static WarehouseScanBounds of(WarehouseRegion region) {
        return new WarehouseScanBounds(region.minX() >> 4, region.minZ() >> 4, region.maxX() >> 4, region.maxZ() >> 4);
    }

    long chunks() { return ((long) maxX - minX + 1) * ((long) maxZ - minZ + 1); }
    boolean supported() { return chunks() <= MAX_CHUNKS; }

    static boolean mixedSource(WarehouseRegion region, ChestKey first, ChestKey second, ChestKey output) {
        return includes(region, first) && !first.equals(output) && (second == null || includes(region, second) && !second.equals(output));
    }

    private static boolean includes(WarehouseRegion region, ChestKey key) {
        return region.dimension().equals(key.dimension()) && includes(region, key.x(), key.y(), key.z());
    }

    static boolean includes(WarehouseRegion region, int x, int y, int z) {
        return region.minX() <= x && x <= region.maxX() && region.minY() <= y && y <= region.maxY()
                && region.minZ() <= z && z <= region.maxZ();
    }
}
