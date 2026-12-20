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
        System.out.println("PASS: warehouse category catalog storage");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
