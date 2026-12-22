package b23.csa.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

/** Client-local preference for the warehouse inventory view. */
final class StockSortPreference {
    private static final String KEY = "countDescending";

    private StockSortPreference() {}

    static boolean load(Path file) {
        var values = new Properties();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            values.load(reader);
            return Boolean.parseBoolean(values.getProperty(KEY, "true"));
        } catch (NoSuchFileException ignored) {
            return true;
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING,
                    "Could not read stock sort preference", failure);
            return true;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    static void save(Path file, boolean countDescending) throws IOException {
        Path directory = file.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "stock-", ".tmp");
        try {
            var values = new Properties();
            values.setProperty(KEY, Boolean.toString(countDescending));
            try (var writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                values.store(writer, "B23-CSA stock view");
            }
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
