package b23.csa.storage;

import java.util.Objects;
import java.util.regex.Pattern;

/** A chest position scoped to a dimension within one world. */
public record ChestKey(String dimension, int x, int y, int z) {
    private static final Pattern DIMENSION = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");

    public ChestKey {
        Objects.requireNonNull(dimension, "dimension");
        if (!DIMENSION.matcher(dimension).matches()) {
            throw new IllegalArgumentException("Invalid dimension ID: " + dimension);
        }
    }

    /** The caller must confirm both blocks are connected halves of the same chest. */
    public static ChestKey doubleChest(ChestKey first, ChestKey second) {
        long dx = (long) first.x - second.x;
        long dz = (long) first.z - second.z;
        if (!first.dimension.equals(second.dimension) || first.y != second.y
                || Math.abs(dx) + Math.abs(dz) != 1) {
            throw new IllegalArgumentException("Double-chest halves must be horizontal neighbors in the same dimension");
        }
        return dx < 0 || (dx == 0 && dz < 0) ? first : second;
    }

    String encode() {
        return dimension + "," + x + "," + y + "," + z;
    }

    static ChestKey decode(String value) {
        String[] fields = value.split(",", -1);
        if (fields.length != 4) throw new IllegalArgumentException("Invalid chest position");
        return new ChestKey(fields[0], Integer.parseInt(fields[1]), Integer.parseInt(fields[2]),
                Integer.parseInt(fields[3]));
    }
}
