package b23.csa.storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeMap;

/** Read and update on the client thread; isolated to one world's save directory. */
public final class WarehouseRegions {
    public record Entry(String name, WarehouseRegion region) {}
    private final Path file;

    public WarehouseRegions(Path worldDirectory) {
        file = worldDirectory.resolve("b23-csa/regions.properties");
    }

    public List<Entry> list() throws IOException {
        return read().entrySet().stream().map(e -> new Entry(e.getKey(), e.getValue())).toList();
    }

    public boolean create(String input, WarehouseRegion region) throws IOException {
        String name = checkedName(input);
        Objects.requireNonNull(region, "region");
        var entries = read();
        if (entries.putIfAbsent(name, region) != null) return false;
        write(entries);
        return true;
    }

    public boolean delete(String input) throws IOException {
        String name = checkedName(input);
        var entries = read();
        if (entries.remove(name) == null) return false;
        write(entries);
        return true;
    }

    private void write(TreeMap<String, WarehouseRegion> entries) throws IOException {
        var values = new Properties();
        entries.forEach((key, value) -> values.setProperty(key, value.encode()));
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "regions-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                values.store(writer, "B23-CSA warehouse regions");
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) {
            try { Files.deleteIfExists(temp); }
            catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    private TreeMap<String, WarehouseRegion> read() throws IOException {
        var values = new Properties();
        var entries = new TreeMap<String, WarehouseRegion>();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            values.load(reader);
            for (String key : values.stringPropertyNames()) {
                if (!checkedName(key).equals(key)) throw new IllegalArgumentException("Invalid saved region name");
                entries.put(key, WarehouseRegion.decode(values.getProperty(key)));
            }
        } catch (NoSuchFileException missing) {
            return entries;
        } catch (IllegalArgumentException broken) {
            throw new IOException("Invalid warehouse regions file", broken);
        }
        return entries;
    }

    private static String checkedName(String input) {
        String name = input.strip();
        if (name.isEmpty() || name.length() > 64 || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Warehouse name must contain 1 to 64 characters and no control characters");
        }
        return name;
    }
}
