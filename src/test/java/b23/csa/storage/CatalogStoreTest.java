package b23.csa.storage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class CatalogStoreTest {
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        var store = new CatalogStore(root);
        check(store.categories("仓库一").isEmpty() && !Files.exists(root), "Reading must not create data");
        check(!CatalogStore.validName("   ") && !CatalogStore.validName("a\nb") && CatalogStore.validName(" 原木 "),
                "Name validation");
        check(store.createCategory("仓库一", "原木") && !store.createCategory("仓库一", "原木"),
                "Duplicate category names are rejected per region");
        check(store.createCategory("仓库一", "木板") && store.createCategory("仓库二", "原木"),
                "Same category name in another region is independent");
        var categories = store.categories("仓库一");
        check(categories.size() == 2 && categories.get(0).name().equals("原木")
                && categories.get(0).itemCount() == 0 && categories.get(1).name().equals("木板")
                && store.categories("仓库二").get(0).itemCount() == 0, "Categories are listed per region");
        check(store.addItems("仓库一", "原木", List.of("minecraft:oak_log", "minecraft:spruce_log", "minecraft:oak_log")) == 2,
                "Duplicate item ids are skipped");
        check(store.addItems("仓库一", "原木", List.of("minecraft:spruce_log")) == 0, "Re-adding existing items adds nothing");
        check(store.items("仓库一", "原木").equals(List.of("minecraft:oak_log", "minecraft:spruce_log")),
                "Item order preserved");
        check(store.items("仓库二", "原木").isEmpty() && store.items("仓库一", "木板").isEmpty(),
                "Other categories stay empty");
        var reopened = new CatalogStore(root);
        check(reopened.items("仓库一", "原木").equals(List.of("minecraft:oak_log", "minecraft:spruce_log"))
                && reopened.categories("仓库一").get(0).itemCount() == 2, "Reload from disk");
        check(reopened.addItems("仓库一", "木板", List.of("minecraft:stone")) == 1, "Add to a second category");
        boolean rejected = false;
        try { reopened.addItems("仓库一", "不存在", List.of("minecraft:stone")); }
        catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "Unknown category rejected");
        boolean badItem = false;
        try { reopened.addItems("仓库一", "木板", List.of("Not An Id")); }
        catch (IllegalArgumentException expected) { badItem = true; }
        check(badItem, "Invalid item ids rejected");
        check(Files.isRegularFile(root.resolve("b23-csa/catalog.properties")), "Stored in world save directory");
        var chestA = new b23.csa.storage.ChestKey("minecraft:overworld", 10, 64, -3);
        var chestB = new b23.csa.storage.ChestKey("minecraft:overworld", 11, 64, -3);
        var chestC = new b23.csa.storage.ChestKey("minecraft:overworld", 12, 64, -3);
        var boundA = new CatalogStore.BoundChest(chestA, "chest");
        var boundB = new CatalogStore.BoundChest(chestB, "double_chest");
        var boundC = new CatalogStore.BoundChest(chestC, "barrel");
        check(reopened.chests("仓库一", "原木").isEmpty(), "No chests initially");
        check(reopened.addChests("仓库一", "原木", List.of(boundA, boundB, boundA)) == 2, "Duplicate chests skipped");
        check(reopened.chests("仓库一", "原木").equals(List.of(boundA, boundB)), "Chest kinds and order persist");
        check(reopened.addChests("仓库一", "原木", List.of(boundB)) == 0, "Adding an existing chest adds nothing");
        check(reopened.addChests("仓库一", "木板", List.of(boundB, boundC)) == 2, "Binding to another category moves the shared chest");
        check(reopened.chests("仓库一", "原木").equals(List.of(boundA))
                && reopened.chests("仓库一", "木板").equals(List.of(boundB, boundC)),
                "A chest belongs to one category per region");
        check(reopened.chests("仓库一", "木板").get(0).kind().equals("double_chest"), "Chest kind remembered");
        check(new CatalogStore(root).chests("仓库一", "木板").equals(List.of(boundB, boundC))
                && Files.isRegularFile(root.resolve("b23-csa/category-chests.properties")), "Chests reload from disk");
        var shulker = new b23.csa.storage.ChestKey("minecraft:overworld", 5, 70, 5);
        check(reopened.addChests("仓库一", "木板", List.of(new CatalogStore.BoundChest(shulker, "shulker_box"))) == 1,
                "Shulker boxes can be stored");
        check(reopened.chests("仓库一", "木板").get(2).kind().equals("shulker_box"), "Shulker kind persisted");
        boolean unknown = false;
        try { reopened.addChests("仓库一", "不存在", List.of(boundA)); }
        catch (IllegalArgumentException expected) { unknown = true; }
        check(unknown, "Unknown category rejects chests");
        boolean badKind = false;
        try { reopened.addChests("仓库一", "木板", List.of(new CatalogStore.BoundChest(shulker, "furnace"))); }
        catch (IllegalArgumentException expected) { badKind = true; }
        check(badKind, "Unknown container kinds rejected");
        check(reopened.findChest(chestB).size() == 1
                && reopened.findChest(chestB).get(0).category().equals("木板"), "Chest lookup finds its category");
        check(reopened.warehouseChests("仓库一").containsAll(List.of(boundA, boundB, boundC)),
                "Warehouse stock query includes every category in the selected warehouse");
        check(reopened.warehouseChests("仓库二").isEmpty(), "Other warehouses are not counted");
        check(reopened.removeChest("仓库一", "木板", chestB) && !reopened.removeChest("仓库一", "木板", chestB),
                "Chest removal is idempotent");
        check(reopened.chests("仓库一", "木板").equals(List.of(boundC, new CatalogStore.BoundChest(shulker, "shulker_box"))),
                "Removed chest disappears from disk");
        check(!new CatalogStore(root).warehouseChests("仓库一").contains(boundB)
                && reopened.warehouseChests("仓库一").containsAll(List.of(boundA, boundC)),
                "Deleting one binding updates warehouse inventory scope without removing others");
        var outputKey = new b23.csa.storage.ChestKey("minecraft:overworld", 99, 64, 5);
        check(reopened.outputChest("仓库一").isEmpty(), "No output chest initially");
        reopened.setOutputChest("仓库一", new CatalogStore.BoundChest(outputKey, "double_chest"));
        check(new CatalogStore(root).outputChest("仓库一")
                        .map(chest -> chest.key().equals(outputKey) && chest.kind().equals("double_chest")).orElse(false),
                "Output chest persists per warehouse");
        check(reopened.outputChest("仓库二").isEmpty(), "Other warehouses have no output chest");
        reopened.setOutputChest("仓库一", new CatalogStore.BoundChest(chestC, "barrel"));
        check(reopened.outputChest("仓库一").orElseThrow().key().equals(chestC), "Output chest can be replaced");
        boolean badOutput = false;
        try { reopened.setOutputChest("仓库一", new CatalogStore.BoundChest(shulker, "shulker_box")); }
        catch (IllegalArgumentException expected) { badOutput = true; }
        check(badOutput, "Shulker boxes cannot be output chests");
        check(Files.isRegularFile(root.resolve("b23-csa/output-chest.properties")), "Output chest lives in its own file");
        check(reopened.inputChest("仓库一").isEmpty(), "Existing saves have no input by default");
        var intake = new CatalogStore.BoundChest(new ChestKey("minecraft:overworld", 99, 65, 5), "barrel");
        reopened.setInputChest("仓库一", intake);
        check(new CatalogStore(root).inputChest("仓库一").orElseThrow().equals(intake)
                && reopened.inputChest("仓库二").isEmpty(), "Input chest persists separately per warehouse");
        boolean duplicatePort = false;
        try { reopened.setInputChest("仓库一", reopened.outputChest("仓库一").orElseThrow()); }
        catch (IllegalArgumentException expected) { duplicatePort = true; }
        check(duplicatePort && reopened.inputChest("仓库一").orElseThrow().equals(intake), "Input and output cannot share a block");
        boolean crossOutput = false;
        try { reopened.setOutputChest("仓库二", intake); }
        catch (IllegalArgumentException expected) { crossOutput = true; }
        check(crossOutput && reopened.outputChest("仓库二").isEmpty(), "Another warehouse cannot use the input as output");
        var half = new ChestKey("minecraft:overworld", 100, 65, 5);
        var doublePort = new CatalogStore.BoundChest(half, "double_chest");
        boolean aliasConflict = false;
        try { reopened.setInputChest("仓库二", doublePort, List.of(intake.key())); }
        catch (IllegalArgumentException expected) { aliasConflict = true; }
        check(aliasConflict && reopened.inputChest("仓库二").isEmpty(), "The other half cannot acquire a second input role");
        boolean crossClassification = false;
        try { reopened.setInputChest("仓库二", boundA); }
        catch (IllegalArgumentException expected) { crossClassification = true; }
        check(crossClassification, "Inputs cannot use another warehouse's classified chest");
        boolean classifyInput = false;
        try { reopened.addChests("仓库一", "木板", List.of(doublePort), List.of(intake.key())); }
        catch (IllegalArgumentException expected) { classifyInput = true; }
        check(classifyInput && !reopened.warehouseChests("仓库一").contains(doublePort), "An input alias cannot be classified");
        var scope = reopened.portScope("仓库二");
        check(scope.inputs().contains(intake.key()) && scope.foreignInputs().contains(intake.key())
                && scope.outputs().contains(chestC) && scope.classified().contains(chestA), "Snapshot reserves other warehouses' ports and bindings");
        var reserved = scope.mixedStorageReserved();
        check(reserved.containsAll(List.of(intake.key(), chestC, chestA)),
                "A foreign classified chest must also be reserved from mixed storage");
        check(!reserved.contains(half), "An unbound container can still be mixed storage");
        check(reopened.deleteRegion("仓库一") && !reopened.deleteRegion("仓库一"), "Deleting a region clears its categories");
        check(reopened.outputChest("仓库一").isEmpty() && reopened.inputChest("仓库一").isEmpty(),
                "Deleting a warehouse clears both ports");
        check(reopened.categories("仓库一").isEmpty() && reopened.chests("仓库一", "木板").isEmpty()
                && reopened.categories("仓库二").size() == 1, "Other regions stay intact");
        deleteCategoryRegression(root.resolve("delete-category"));
        renameCategoryRegression(root.resolve("rename-category"));
        removeItemsRegression(root.resolve("remove-items"));
        mixedStorageRegression(root.resolve("mixed"));
        mixedConflictRegression(root.resolve("mixed-conflicts"));
        System.out.println("PASS: warehouse category catalog storage");
    }

    private static void deleteCategoryRegression(Path root) throws Exception {
        var store = new CatalogStore(root);
        for (String region : List.of("A", "B")) {
            store.createCategory(region, "wood");
            store.addItems(region, "wood", List.of("minecraft:oak_log"));
        }
        store.createCategory("A", "stone");
        var chest = new CatalogStore.BoundChest(new ChestKey("minecraft:overworld", 2, 64, 2), "double_chest");
        var alias = new ChestKey("minecraft:overworld", 3, 64, 2);
        store.addChests("A", "wood", List.of(chest), List.of(alias));
        var output = new CatalogStore.BoundChest(new ChestKey("minecraft:overworld", 5, 64, 2), "barrel");
        store.setOutputChest("A", output);
        boolean removed = store.deleteCategory("A", "wood");
        var reopened = new CatalogStore(root);
        check(removed && reopened.categories("A").equals(List.of(new CatalogStore.Category("stone", 0))), "Delete category and its rules persist");
        check(reopened.chests("A", "wood").isEmpty() && !reopened.portScope("A").classified().contains(alias), "Delete releases category bindings and double aliases");
        check(reopened.items("B", "wood").equals(List.of("minecraft:oak_log"))
                && reopened.outputChest("A").orElseThrow().equals(output), "Delete preserves other warehouses and ports");
        check(!reopened.deleteCategory("A", "wood"), "Repeat deletion is a no-op");
        check(reopened.createCategory("A", "wood") && reopened.items("A", "wood").isEmpty(), "Deleted name can be recreated empty");
    }

    private static void renameCategoryRegression(Path root) throws Exception {
        var store = new CatalogStore(root);
        store.createCategory("A", "old");
        store.createCategory("A", "taken");
        store.addItems("A", "old", List.of("minecraft:oak_log", "minecraft:birch_log"));
        var chest = new CatalogStore.BoundChest(new ChestKey("minecraft:overworld", 8, 64, 8), "double_chest");
        store.addChests("A", "old", List.of(chest));
        check(!store.renameCategory("A", "old", "taken"), "Rename rejects a duplicate category");
        check(store.renameCategory("A", "old", "new"), "Rename accepts a new category name");
        var reopened = new CatalogStore(root);
        check(reopened.items("A", "new").equals(List.of("minecraft:oak_log", "minecraft:birch_log"))
                && reopened.items("A", "old").isEmpty(), "Rename preserves item rules and removes old key");
        check(reopened.chests("A", "new").equals(List.of(chest)) && reopened.chests("A", "old").isEmpty(),
                "Rename preserves category chest bindings");
        check(reopened.categories("A").stream().anyMatch(c -> c.name().equals("taken")),
                "Rename preserves unrelated categories");
    }

    private static void removeItemsRegression(Path root) throws Exception {
        var store = new CatalogStore(root);
        store.createCategory("A", "wood");
        store.createCategory("A", "stone");
        store.addItems("A", "wood", List.of("minecraft:oak_log", "minecraft:birch_log", "minecraft:spruce_log"));
        store.addItems("A", "stone", List.of("minecraft:oak_log"));
        var chest = new CatalogStore.BoundChest(new ChestKey("minecraft:overworld", 1, 64, 1), "chest");
        store.addChests("A", "wood", List.of(chest));
        var method = CatalogStore.class.getMethod("removeItems", String.class, String.class, java.util.Collection.class);
        check((int) method.invoke(store, "A", "wood", List.of("minecraft:birch_log", "minecraft:birch_log", "minecraft:air")) == 1,
                "Removing duplicate selections counts actual entries only");
        check(new CatalogStore(root).items("A", "wood").equals(List.of("minecraft:oak_log", "minecraft:spruce_log")),
                "Removal persists and preserves remaining order");
        check(store.items("A", "stone").equals(List.of("minecraft:oak_log")) && store.chests("A", "wood").equals(List.of(chest)),
                "Removing category rules must preserve other categories and chest bindings");
        Path file = root.resolve("b23-csa/catalog.properties");
        var oldTime = java.nio.file.attribute.FileTime.fromMillis(123456000L);
        Files.setLastModifiedTime(file, oldTime);
        check((int) method.invoke(store, "A", "wood", List.of("minecraft:air")) == 0
                && Files.getLastModifiedTime(file).equals(oldTime), "No-op removal must not write");
        check((int) method.invoke(store, "A", "wood", List.of("minecraft:oak_log", "minecraft:spruce_log")) == 2
                && store.categories("A").size() == 2 && store.items("A", "wood").isEmpty(), "Removing all rules retains category");
    }

    private static void mixedStorageRegression(Path root) throws Exception {
        var store = new CatalogStore(root);
        var read = CatalogStore.class.getMethod("mixedChests", String.class);
        var add = CatalogStore.class.getMethod("addMixedChests", String.class, java.util.Collection.class, java.util.Collection.class);
        var merge = CatalogStore.class.getMethod("warehouseStorageChests", String.class);
        var remove = CatalogStore.class.getMethod("removeMixedChest", String.class, ChestKey.class);
        check(read.invoke(store, "A").equals(List.of()) && !Files.exists(root), "Legacy saves have no explicit mixed bindings or read side effects");
        var box = new CatalogStore.BoundChest(new ChestKey("minecraft:overworld", 1000, 64, 1), "double_chest");
        var other = new ChestKey("minecraft:overworld", 1001, 64, 1);
        check((int) add.invoke(store, "A", List.of(box), List.of(other)) == 1, "Explicit mixed chest can be outside warehouse bounds");
        store = new CatalogStore(root);
        check(read.invoke(store, "A").equals(List.of(box)) && read.invoke(store, "B").equals(List.of()), "Mixed roles persist per warehouse");
        check(merge.invoke(store, "A").equals(List.of(box)) && store.warehouseChests("A").isEmpty(), "Storage snapshot includes mixed without classifying it");
        Path mixed = root.resolve("b23-csa/mixed-chests.properties");
        var time = java.nio.file.attribute.FileTime.fromMillis(123456000L);
        Files.setLastModifiedTime(mixed, time);
        check((int) add.invoke(store, "A", List.of(box), List.of(other)) == 0 && Files.getLastModifiedTime(mixed).equals(time), "Duplicate mixed addition is no-op");
        check(store.addMixedChests("A", List.of(box)) == 0 && Files.getLastModifiedTime(mixed).equals(time),
                "Re-adding the same mixed chest without alias information preserves stored aliases");
        var split = new CatalogStore.BoundChest(other, "chest");
        var persisted = new CatalogStore(root);
        rejects(() -> persisted.addMixedChests("A", List.of(split)), "A newly separate half cannot silently replace a stored double binding");
        check(persisted.mixedChests("A").equals(List.of(box)), "Conflicting same-role rebind keeps original binding");
        check((boolean) remove.invoke(store, "A", other) && read.invoke(store, "A").equals(List.of())
                && !(boolean) remove.invoke(store, "A", box.key()), "Removing either persisted double chest half removes only role");
        check((int) add.invoke(store, "A", List.of(box), List.of(other)) == 1 && store.deleteRegion("A")
                && read.invoke(new CatalogStore(root), "A").equals(List.of()), "Warehouse deletion cleans mixed storage");
    }

    private static void mixedConflictRegression(Path root) throws Exception {
        var store = new CatalogStore(root);
        var box = new CatalogStore.BoundChest(new ChestKey("minecraft:overworld", 40, 64, 0), "double_chest");
        var half = new ChestKey("minecraft:overworld", 41, 64, 0);
        var single = new CatalogStore.BoundChest(half, "chest");
        store.createCategory("A", "wood");
        store.createCategory("B", "wood");
        store.addMixedChests("A", List.of(box), List.of(half));
        var reopened = new CatalogStore(root);
        rejects(() -> reopened.setInputChest("B", single), "Persisted mixed half cannot become input");
        rejects(() -> reopened.setOutputChest("A", single), "Persisted mixed half cannot become output");
        rejects(() -> reopened.addChests("B", "wood", List.of(single)), "Persisted mixed half cannot be classified");
        rejects(() -> reopened.addMixedChests("B", List.of(single)), "Mixed ownership cannot cross warehouses");
        check(reopened.mixedChests("A").equals(List.of(box)) && reopened.mixedChests("B").isEmpty()
                && reopened.inputChest("B").isEmpty() && reopened.outputChest("A").isEmpty()
                && reopened.chests("B", "wood").isEmpty(), "Conflicts never silently unbind existing roles");
        check(reopened.portScope("B").mixedStorageReserved().containsAll(List.of(box.key(), half))
                && !reopened.portScope("A").mixedStorageReserved().contains(box.key()), "Foreign explicit mixed aliases are reserved, own mixed is available");
        reopened.removeMixedChest("A", half);
        for (String role : List.of("input", "output", "category")) {
            var roleRoot = root.resolve(role);
            var owner = new CatalogStore(roleRoot);
            owner.createCategory("B", "wood");
            if (role.equals("input")) owner.setInputChest("B", box, List.of(half));
            else if (role.equals("output")) owner.setOutputChest("B", box, List.of(half));
            else owner.addChests("B", "wood", List.of(box), List.of(half));
            var persisted = new CatalogStore(roleRoot);
            rejects(() -> persisted.addMixedChests("A", List.of(single)), "Persisted " + role + " half cannot become mixed");
            check(persisted.mixedChests("A").isEmpty(), "Rejected mixed addition is not persisted");
            persisted.deleteRegion("B");
            check(persisted.addMixedChests("A", List.of(single)) == 1, "Deleting warehouse retires " + role + " aliases");
        }
        var port = new CatalogStore.BoundChest(new ChestKey("minecraft:overworld", 50, 64, 0), "barrel");
        reopened.setOutputChest("B", port);
        rejects(() -> reopened.addMixedChests("A", List.of(single, port)), "Mixed batch rejects atomically");
        check(reopened.mixedChests("A").isEmpty(), "No partial mixed writes on batch conflict");
    }

    @FunctionalInterface private interface IoAction { void run() throws Exception; }
    private static void rejects(IoAction action, String message) throws Exception {
        boolean rejected = false;
        try { action.run(); } catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, message);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
