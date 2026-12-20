package b23.csa.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/** Standalone tests. The runner supplies a fresh directory under build/. */
public final class BindingStoreTest {
    private static final String WOOD = "\u6728\u6750";
    private static final ChestKey WEST = new ChestKey("minecraft:overworld", -12, 64, 7);
    private static final ChestKey EAST = new ChestKey("minecraft:overworld", 80, 70, -5);

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected the test scratch directory");
        Path root = Path.of(args[0]);
        twoLocationsSurviveReload(root.resolve("reload"));
        worldsStaySeparate(root.resolve("isolation"));
        sameCoordinatesInDifferentDimensionsAreSeparate(root.resolve("dimensions"));
        doubleChestIsOneBinding(root.resolve("double"));
        rebindingReplacesCategory(root.resolve("rebind"));
        failedSaveDoesNotChangeBinding(root.resolve("failed-save"));
        mergedDoubleRemovesSecondaryBinding(root.resolve("merge-same"), WOOD, WOOD);
        mergedDoubleRemovesSecondaryBinding(root.resolve("merge-rebind"), WOOD, "stone");
        System.out.println("PASS: 8 binding storage checks");
    }

    private static void twoLocationsSurviveReload(Path root) throws Exception {
        Path bindings = root.resolve("b23-csa/bindings.properties");
        var store = BindingStore.open(bindings);
        store.bind(WOOD, WEST);
        store.bind(WOOD, EAST);
        var reopened = BindingStore.open(bindings);
        check(Set.copyOf(reopened.chests(WOOD)).equals(Set.of(WEST, EAST))
                && reopened.chests(WOOD).size() == 2, "Both warehouses must survive reloading");
    }

    private static void worldsStaySeparate(Path root) throws Exception {
        Path first = root.resolve("one/b23-csa/bindings.properties");
        Path second = root.resolve("two/b23-csa/bindings.properties");
        BindingStore.open(first).bind(WOOD, WEST);
        check(BindingStore.open(second).chests(WOOD).isEmpty(), "A new world must have no bindings");
        check(!Files.exists(second), "Reading an empty world must not create a bindings file");
    }

    private static void sameCoordinatesInDifferentDimensionsAreSeparate(Path root) throws Exception {
        Path bindings = root.resolve("b23-csa/bindings.properties");
        var nether = new ChestKey("minecraft:the_nether", WEST.x(), WEST.y(), WEST.z());
        var store = BindingStore.open(bindings);
        store.bind(WOOD, WEST);
        store.bind(WOOD, nether);
        var reopened = BindingStore.open(bindings);
        check(Set.copyOf(reopened.chests(WOOD)).equals(Set.of(WEST, nether)), "Dimensions must stay distinct");
    }

    private static void doubleChestIsOneBinding(Path root) throws Exception {
        Path bindings = root.resolve("b23-csa/bindings.properties");
        var neighbor = new ChestKey(WEST.dimension(), WEST.x() + 1, WEST.y(), WEST.z());
        var store = BindingStore.open(bindings);
        var fromWest = ChestKey.doubleChest(WEST, neighbor);
        var fromEast = ChestKey.doubleChest(neighbor, WEST);
        store.bind(WOOD, fromWest);
        store.bind(WOOD, fromEast);
        var reopened = BindingStore.open(bindings);
        check(fromWest.equals(fromEast) && reopened.chests(WOOD).size() == 1,
                "Binding from either half must not duplicate the double chest");
    }

    private static void rebindingReplacesCategory(Path root) throws Exception {
        Path bindings = root.resolve("b23-csa/bindings.properties");
        var store = BindingStore.open(bindings);
        store.bind(WOOD, WEST);
        store.bind("stone", WEST);
        var reopened = BindingStore.open(bindings);
        check(reopened.chests(WOOD).isEmpty(), "Rebinding must remove the previous category");
        check(Set.copyOf(reopened.chests("stone")).equals(Set.of(WEST)), "The new category must survive reload");
    }

    private static void failedSaveDoesNotChangeBinding(Path root) throws Exception {
        Path bindings = root.resolve("b23-csa/bindings.properties");
        var store = BindingStore.open(bindings);
        Files.createDirectories(bindings);
        Files.writeString(bindings.resolve("keep"), "do not overwrite");
        try {
            store.bind(WOOD, WEST);
            throw new AssertionError("Writing over a directory must fail");
        } catch (IOException expected) {
            check(store.chests(WOOD).isEmpty(), "A failed save must not publish the new binding");
            check(Files.readString(bindings.resolve("keep")).equals("do not overwrite"), "Existing data must be left intact");
            try (var children = Files.list(bindings.getParent())) {
                check(children.count() == 1, "A failed save must not leave a temporary file");
            }
        }
    }

    private static void mergedDoubleRemovesSecondaryBinding(Path root, String oldCategory, String newCategory)
            throws Exception {
        Path bindings = root.resolve("b23-csa/bindings.properties");
        var partner = new ChestKey(WEST.dimension(), WEST.x() + 1, WEST.y(), WEST.z());
        var store = BindingStore.open(bindings);
        store.bind(oldCategory, partner);
        store.bind(oldCategory, EAST);
        if (oldCategory.equals(newCategory)) {
            // Even if the canonical half already has this category, the old partner record must be removed.
            store.bind(oldCategory, WEST);
        }
        store.bindDouble(newCategory, partner, WEST);
        var reopened = BindingStore.open(bindings);
        if (oldCategory.equals(newCategory)) {
            check(reopened.chests(newCategory).equals(List.of(WEST, EAST)),
                    "A merged double chest must not duplicate a previously bound half");
        } else {
            check(reopened.chests(newCategory).equals(List.of(WEST)), "Only the canonical half must have the new category");
            check(reopened.chests(oldCategory).equals(List.of(EAST)), "Rebinding must remove the old half but keep unrelated bindings");
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}