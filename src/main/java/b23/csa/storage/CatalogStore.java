package b23.csa.storage;

import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.regex.Pattern;

/** Per-region item categories and their item lists, stored in one world's save directory. */
public final class CatalogStore {
    public record Category(String name, int itemCount) {}

    private record Key(String region, String category) {}

    private static final Pattern ITEM_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");
    private final Path file;

    public CatalogStore(Path worldDirectory) {
        file = worldDirectory.resolve("b23-csa/catalog.properties");
    }

    public static boolean validName(String input) {
        String name = input == null ? "" : input.strip();
        return !name.isEmpty() && name.length() <= 64 && name.codePoints().noneMatch(Character::isISOControl);
    }

    public List<Category> categories(String region) throws IOException {
        String wanted = checkedName(region, "Region");
        var result = new ArrayList<Category>();
        for (var entry : read().entrySet()) {
            if (entry.getKey().region().equals(wanted)) {
                result.add(new Category(entry.getKey().category(), entry.getValue().size()));
            }
        }
        result.sort(Comparator.comparing(Category::name));
        return result;
    }

    public List<String> items(String region, String category) throws IOException {
        return read().getOrDefault(key(region, category), List.of());
    }

    public boolean createCategory(String region, String category) throws IOException {
        Key key = key(region, category);
        var entries = read();
        if (entries.containsKey(key)) return false;
        entries.put(key, List.of());
        write(entries);
        return true;
    }

    /** Adds item ids in order, skipping duplicates. Returns how many were newly added. */
    public int addItems(String region, String category, Collection<String> itemIds) throws IOException {
        Key key = key(region, category);
        var entries = read();
        List<String> current = entries.get(key);
        if (current == null) throw new IllegalArgumentException("Unknown category");
        var merged = new ArrayList<>(current);
        int added = 0;
        for (String raw : itemIds) {
            String id = checkedItem(raw);
            if (!merged.contains(id)) {
                merged.add(id);
                added++;
            }
        }
        if (added > 0) {
            entries.put(key, List.copyOf(merged));
            write(entries);
        }
        return added;
    }

    private Key key(String region, String category) {
        return new Key(checkedName(region, "Region"), checkedName(category, "Category"));
    }

    private static String checkedName(String input, String what) {
        if (!validName(input)) {
            throw new IllegalArgumentException(what + " must contain 1 to 64 characters and no control characters");
        }
        return input.strip();
    }

    private static String checkedItem(String raw) {
        String id = Objects.requireNonNull(raw, "item").strip();
        if (!ITEM_ID.matcher(id).matches()) throw new IllegalArgumentException("Invalid item id: " + id);
        return id;
    }

    private Map<Key, List<String>> read() throws IOException {
        var values = new Properties();
        var entries = new LinkedHashMap<Key, List<String>>();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            values.load(reader);
            for (String rawKey : values.stringPropertyNames()) {
                String[] parts = rawKey.split("\\|", -1);
                if (parts.length != 2) throw new IllegalArgumentException("Invalid catalog key");
                Key key = new Key(checkedName(URLDecoder.decode(parts[0], StandardCharsets.UTF_8), "Region"),
                        checkedName(URLDecoder.decode(parts[1], StandardCharsets.UTF_8), "Category"));
                var items = new ArrayList<String>();
                String value = values.getProperty(rawKey).strip();
                if (!value.isEmpty()) {
                    for (String item : value.split(",", -1)) items.add(checkedItem(item));
                }
                entries.put(key, List.copyOf(items));
            }
        } catch (NoSuchFileException missing) {
            return entries;
        } catch (IllegalArgumentException broken) {
            throw new IOException("Invalid catalog file", broken);
        }
        return entries;
    }

    private void write(Map<Key, List<String>> entries) throws IOException {
        var values = new Properties();
        for (var entry : entries.entrySet()) {
            String encoded = URLEncoder.encode(entry.getKey().region(), StandardCharsets.UTF_8) + "|"
                    + URLEncoder.encode(entry.getKey().category(), StandardCharsets.UTF_8);
            values.setProperty(encoded, String.join(",", entry.getValue()));
        }
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "catalog-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                values.store(writer, "B23-CSA warehouse category catalog");
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) {
            try { Files.deleteIfExists(temp); }
            catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }
}
