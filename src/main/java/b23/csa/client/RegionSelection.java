package b23.csa.client;

import b23.csa.storage.WarehouseRegion;
import b23.csa.storage.WarehouseRegion.Point;
import com.mojang.blaze3d.platform.InputConstants;

final class RegionSelection {
    private final String dimension;
    private Point first;
    private WarehouseRegion completed;

    RegionSelection(String dimension) { this.dimension = dimension; }
    boolean hasFirst() { return first != null; }
    WarehouseRegion completed() { return completed; }

    boolean pick(Point point) {
        if (completed != null || !matches(point)) return false;
        if (first == null) first = point;
        else completed = WarehouseRegion.between(first, point);
        return true;
    }

    WarehouseRegion preview(Point aim) {
        if (completed != null) return completed;
        if (first == null) return null;
        return WarehouseRegion.between(first, matches(aim) ? aim : first);
    }

    private boolean matches(Point point) { return point != null && dimension.equals(point.dimension()); }

    static boolean plainModifiers(int modifiers) {
        return (modifiers & (InputConstants.MOD_SHIFT | InputConstants.MOD_CONTROL
                | InputConstants.MOD_ALT | InputConstants.MOD_SUPER)) == 0;
    }
}
