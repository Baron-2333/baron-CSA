package b23.csa.client;

import java.nio.file.Files;
import java.nio.file.Path;

public final class StockSortPreferenceTest {
    private StockSortPreferenceTest() {}

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Files.createDirectories(root);
        Path file = root.resolve("config/b23-csa/stock.properties");
        check(StockSortPreference.load(file), "missing preference defaults to descending quantity");
        StockSortPreference.save(file, true);
        check(StockSortPreference.load(file), "descending sort survives reopening the menu");
        StockSortPreference.save(file, false);
        check(!StockSortPreference.load(file), "A-Z choice also survives reopening the menu");
        Files.writeString(file, "countDescending=not-a-boolean\n");
        check(!StockSortPreference.load(file), "invalid boolean safely uses A-Z");
        Files.writeString(file, "countDescending=" + "\\" + "uZZZZ\n");
        check(!StockSortPreference.load(file), "malformed Properties escape safely uses A-Z");
        System.out.println("StockSortPreferenceTest PASS: default; both persisted choices; invalid value fallback");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
