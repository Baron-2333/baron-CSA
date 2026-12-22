package b23.csa.client;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

/** Item picker preferences belong to the game instance, not to a world. */
final class PickerSettings {
    private static final String SHOW_CREATIVE = "showCreative";

    private PickerSettings() {}

    private static Path path(Path gameDirectory) {
        return gameDirectory.resolve("config/b23-csa-picker.properties");
    }

    static boolean showCreative(Path gameDirectory) {
        var properties = new Properties();
        try (var reader = Files.newBufferedReader(path(gameDirectory))) {
            properties.load(reader);
            return Boolean.parseBoolean(properties.getProperty(SHOW_CREATIVE));
        } catch (NoSuchFileException ignored) {
            return false;
        } catch (IOException | IllegalArgumentException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read item picker settings", failure);
            return false;
        }
    }

    static void save(Path gameDirectory, boolean showCreative) throws IOException {
        Path file = path(gameDirectory);
        Path directory = file.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "b23-csa-picker-", ".tmp");
        try {
            var properties = new Properties();
            properties.setProperty(SHOW_CREATIVE, Boolean.toString(showCreative));
            try (var writer = Files.newBufferedWriter(temporary)) {
                properties.store(writer, "B23-CSA item picker");
            }
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
