package b23.csa.storage;

import java.util.Objects;
import java.util.regex.Pattern;

/** A closed region of whole blocks in one dimension. */
public record WarehouseRegion(String dimension, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
    private static final Pattern DIMENSION = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");

    public record Point(String dimension, int x, int y, int z) {
        public Point { validateDimension(dimension); }
    }

    public WarehouseRegion {
        validateDimension(dimension);
        if (minX > maxX || minY > maxY || minZ > maxZ) throw new IllegalArgumentException("Inverted warehouse region");
    }

    public static WarehouseRegion between(Point a, Point b) {
        if (!a.dimension().equals(b.dimension())) throw new IllegalArgumentException("Select both corners in the same dimension");
        return new WarehouseRegion(a.dimension(), Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.min(a.z(), b.z()),
                Math.max(a.x(), b.x()), Math.max(a.y(), b.y()), Math.max(a.z(), b.z()));
    }

    public boolean contains(Point p) {
        return dimension.equals(p.dimension()) && minX <= p.x() && p.x() <= maxX
                && minY <= p.y() && p.y() <= maxY && minZ <= p.z() && p.z() <= maxZ;
    }

    String encode() {
        return dimension + "," + minX + "," + minY + "," + minZ + "," + maxX + "," + maxY + "," + maxZ;
    }

    static WarehouseRegion decode(String value) {
        String[] parts = value.split(",", -1);
        if (parts.length != 7) throw new IllegalArgumentException("Invalid warehouse coordinates");
        return new WarehouseRegion(parts[0], Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]),
                Integer.parseInt(parts[4]), Integer.parseInt(parts[5]), Integer.parseInt(parts[6]));
    }

    private static void validateDimension(String id) {
        if (!DIMENSION.matcher(Objects.requireNonNull(id, "dimension")).matches()) throw new IllegalArgumentException("Invalid dimension");
    }
}
