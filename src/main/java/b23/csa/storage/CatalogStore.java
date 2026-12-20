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
    private final Path chestFile;

    public CatalogStore(Path worldDirectory) {
        file = worldDirectory.resolve("b23-csa/catalog.properties");
        chestFile = worldDirectory.resolve("b23-csa/category-chests.properties");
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

    public List<ChestKey> chests(String region, String category) throws IOException {
        return readChests().getOrDefault(key(region, category), List.of());
    }

    /**
     * Binds chests to the category. Chests already bound to another category of the same region are moved here.
     * Returns how many chests were newly added to this category.
     */
    public int addChests(String region, String category, Collection<ChestKey> chests) throws IOException {
        Key target = key(region, category);
        if (!read().containsKey(target)) throw new IllegalArgumentException("Unknown category");
        var requested = new java.util.LinkedHashSet<ChestKey>();
        for (ChestKey chest : chests) requested.add(Objects.requireNonNull(chest, "chest"));
        var entries = readChests();
        var current = new ArrayList<>(entries.getOrDefault(target, List.of()));
        int added = 0;
        for (ChestKey chest : requested) {
            if (!current.contains(chest)) {
                current.add(chest);
                added++;
            }
        }
        boolean moved = false;
        for (var entry : new ArrayList<>(entries.entrySet())) {
            if (entry.getKey().equals(target) || !entry.getKey().region().equals(target.region())) continue;
            var remaining = new ArrayList<>(entry.getValue());
            if (remaining.removeIf(requested::contains)) {
                entries.put(entry.getKey(), List.copyOf(remaining));
                moved = true;
            }
        }
        if (added > 0) {
            entries.put(target, List.copyOf(current));
            writeChests(entries);
        } else if (moved) {
            writeChests(entries);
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
                Key key = decodeKey(rawKey);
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
            values.setProperty(encodedKey(entry.getKey()), String.join(",", entry.getValue()));
        }
        store(values, "B23-CSA warehouse category catalog", file, "catalog-");
    }

    private Map<Key, List<ChestKey>> readChests() throws IOException {
        var values = new Properties();
        var entries = new LinkedHashMap<Key, List<ChestKey>>();
        try (var reader = Files.newBufferedReader(chestFile, StandardCharsets.UTF_8)) {
            values.load(reader);
            for (String rawKey : values.stringPropertyNames()) {
                Key key = decodeKey(rawKey);
                var chests = new ArrayList<ChestKey>();
                String value = values.getProperty(rawKey).strip();
                if (!value.isEmpty()) {
                    for (String raw : value.split(";", -1)) {
                        ChestKey chest = ChestKey.decode(raw.strip());
                        if (chests.contains(chest)) throw new IllegalArgumentException("Duplicate chest position");
                        chests.add(chest);
                    }
                }
                entries.put(key, List.copyOf(chests));
            }
        } catch (NoSuchFileException missing) {
            return entries;
        } catch (IllegalArgumentException broken) {
            throw new IOException("Invalid category chests file", broken);
        }
        return entries;
    }

    private void writeChests(Map<Key, List<ChestKey>> entries) throws IOException {
        var values = new Properties();
        for (var entry : entries.entrySet()) {
            if (entry.getValue().isEmpty()) continue;
            var encoded = new ArrayList<String>();
            for (ChestKey chest : entry.getValue()) encoded.add(chest.encode());
            values.setProperty(encodedKey(entry.getKey()), String.join(";", encoded));
        }
        store(values, "B23-CSA warehouse category chests", chestFile, "category-chests-");
    }

    private static String encodedKey(Key key) {
        return URLEncoder.encode(key.region(), StandardCharsets.UTF_8) + "|"
                + URLEncoder.encode(key.category(), StandardCharsets.UTF_8);
    }

    private static Key decodeKey(String rawKey) {
        String[] parts = rawKey.split("\\|", -1);
        if (parts.length != 2) throw new IllegalArgumentException("Invalid catalog key");
        return new Key(checkedName(URLDecoder.decode(parts[0], StandardCharsets.UTF_8), "Region"),
                checkedName(URLDecoder.decode(parts[1], StandardCharsets.UTF_8), "Category"));
    }

    private static void store(Properties values, String comment, Path target, String prefix) throws IOException {
        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), prefix, ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                values.store(writer, comment);
            }
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) {
            try { Files.deleteIfExists(temp); }
            catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }
}
