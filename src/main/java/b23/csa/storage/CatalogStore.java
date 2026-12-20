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
import java.util.Optional;
import java.util.Properties;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** Per-region item categories and their item lists, stored in one world's save directory. */
public final class CatalogStore {
    public record Category(String name, int itemCount) {}
    /** A stored chest with its container type id (chest, double_chest, barrel, shulker_box, container). */
    public record BoundChest(ChestKey key, String kind) {}
    /** The region/category a chest is bound to. */
    public record ChestBinding(String region, String category, String kind) {}

    private record Key(String region, String category) {}

    private static final Pattern ITEM_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");
    private static final java.util.Set<String> OUTPUT_KINDS = java.util.Set.of("chest", "double_chest", "barrel");
    private final Path file;
    private final Path chestFile;
    private final Path outputFile;
    private final Path inputFile;

    public CatalogStore(Path worldDirectory) {
        file = worldDirectory.resolve("b23-csa/catalog.properties");
        chestFile = worldDirectory.resolve("b23-csa/category-chests.properties");
        outputFile = worldDirectory.resolve("b23-csa/output-chest.properties");
        inputFile = worldDirectory.resolve("b23-csa/input-chest.properties");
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

    public List<BoundChest> chests(String region, String category) throws IOException {
        return readChests().getOrDefault(key(region, category), List.of());
    }

    /** All recorded bindings in a warehouse, read from a single file snapshot. */
    public List<BoundChest> warehouseChests(String region) throws IOException {
        String name = checkedName(region, "Region");
        return readChests().entrySet().stream().filter(entry -> entry.getKey().region().equals(name))
                .flatMap(entry -> entry.getValue().stream()).distinct().toList();
    }

    /**
     * Binds chests to the category. Chests already bound to another category of the same region are moved here.
     * Returns how many chests were newly added to this category.
     */
    public int addChests(String region, String category, Collection<BoundChest> chests) throws IOException {
        return addChests(region, category, chests, List.of());
    }

    /**
     * Same as {@link #addChests(String, String, Collection)}, additionally retiring the given alias keys
     * (for example the other half of a double chest).
     */
    public int addChests(String region, String category, Collection<BoundChest> chests,
                         Collection<ChestKey> aliases) throws IOException {
        Key target = key(region, category);
        if (!read().containsKey(target)) throw new IllegalArgumentException("Unknown category");
        var requestedByKey = new LinkedHashMap<ChestKey, BoundChest>();
        for (BoundChest chest : chests) {
            Objects.requireNonNull(chest, "chest");
            Objects.requireNonNull(chest.key(), "chest key");
            if (!KINDS.contains(chest.kind())) throw new IllegalArgumentException("Invalid chest kind: " + chest.kind());
            requestedByKey.put(chest.key(), chest);
        }
        var requested = List.copyOf(requestedByKey.values());
        var removal = new java.util.HashSet<ChestKey>(requestedByKey.keySet());
        removal.addAll(aliases);
        if (intersects(removal, keys(readPorts(inputFile)))) throw new IllegalArgumentException("Input chest already in use");
        var entries = readChests();
        List<BoundChest> currentTarget = entries.getOrDefault(target, List.of());
        int added = 0;
        for (BoundChest chest : requested) {
            boolean present = currentTarget.stream().anyMatch(item ->
                    item.key().equals(chest.key()) && item.kind().equals(chest.kind()));
            if (!present) added++;
        }
        boolean changed = false;
        for (var entry : new ArrayList<>(entries.entrySet())) {
            if (entry.getKey().equals(target) || !entry.getKey().region().equals(target.region())) continue;
            var remaining = entry.getValue().stream().filter(item -> !removal.contains(item.key())).toList();
            if (remaining.size() != entry.getValue().size()) {
                entries.put(entry.getKey(), remaining);
                changed = true;
            }
        }
        if (added > 0) {
            var merged = new ArrayList<BoundChest>();
            for (BoundChest item : entries.getOrDefault(target, List.of())) {
                if (!removal.contains(item.key())) merged.add(item);
            }
            merged.addAll(requested);
            entries.put(target, List.copyOf(merged));
            changed = true;
        }
        if (changed) writeChests(entries);
        return added;
    }

    private static final java.util.Set<String> KINDS =
            java.util.Set.of("chest", "double_chest", "barrel", "shulker_box", "container");

    public List<ChestBinding> findChest(ChestKey chest) throws IOException {
        Objects.requireNonNull(chest, "chest");
        var result = new ArrayList<ChestBinding>();
        for (var entry : readChests().entrySet()) {
            for (BoundChest bound : entry.getValue()) {
                if (bound.key().equals(chest)) {
                    result.add(new ChestBinding(entry.getKey().region(), entry.getKey().category(), bound.kind()));
                }
            }
        }
        return result;
    }

    public boolean removeChest(String region, String category, ChestKey chest) throws IOException {
        Key key = key(region, category);
        var entries = readChests();
        List<BoundChest> current = entries.get(key);
        if (current == null) return false;
        var remaining = current.stream().filter(item -> !item.key().equals(Objects.requireNonNull(chest, "chest"))).toList();
        if (remaining.size() == current.size()) return false;
        entries.put(key, remaining);
        writeChests(entries);
        return true;
    }

    public Optional<BoundChest> outputChest(String region) throws IOException {
        return port(region, outputFile);
    }

    public Optional<BoundChest> inputChest(String region) throws IOException {
        return port(region, inputFile);
    }

    public record PortScope(Set<ChestKey> inputs, Set<ChestKey> foreignInputs, Set<ChestKey> outputs, Set<ChestKey> classified) {
        public Set<ChestKey> mixedStorageReserved() {
            var reserved = new HashSet<>(inputs);
            reserved.addAll(outputs);
            reserved.addAll(classified);
            return Set.copyOf(reserved);
        }
    }

    public PortScope portScope(String region) throws IOException {
        String name = checkedName(region, "Region");
        var inputs = readPorts(inputFile);
        var foreign = new HashSet<ChestKey>();
        inputs.forEach((warehouse, chest) -> { if (!warehouse.equals(name)) foreign.add(chest.key()); });
        var classified = new HashSet<ChestKey>();
        readChests().values().forEach(boxes -> boxes.forEach(box -> classified.add(box.key())));
        return new PortScope(keys(inputs), Set.copyOf(foreign), keys(readPorts(outputFile)), Set.copyOf(classified));
    }

    private static Set<ChestKey> keys(Map<String, BoundChest> ports) {
        var keys = new HashSet<ChestKey>();
        ports.values().forEach(box -> keys.add(box.key()));
        return Set.copyOf(keys);
    }

    private Optional<BoundChest> port(String region, Path file) throws IOException {
        return Optional.ofNullable(readPorts(file).get(checkedName(region, "Region")));
    }

    public void setOutputChest(String region, BoundChest chest) throws IOException {
        setOutputChest(region, chest, List.of());
    }

    public void setOutputChest(String region, BoundChest chest, Collection<ChestKey> aliases) throws IOException {
        setPort(region, chest, aliases, outputFile, false);
    }

    public void setInputChest(String region, BoundChest chest) throws IOException {
        setInputChest(region, chest, List.of());
    }

    public void setInputChest(String region, BoundChest chest, Collection<ChestKey> aliases) throws IOException {
        setPort(region, chest, aliases, inputFile, true);
    }

    private void setPort(String region, BoundChest chest, Collection<ChestKey> aliases, Path file, boolean input) throws IOException {
        String name = checkedName(region, "Region");
        Objects.requireNonNull(chest, "chest");
        Objects.requireNonNull(chest.key(), "chest key");
        if (!OUTPUT_KINDS.contains(chest.kind())) throw new IllegalArgumentException("Invalid port chest kind: " + chest.kind());
        var candidate = new HashSet<>(aliases);
        candidate.add(chest.key());
        var scope = portScope(name);
        if (input ? intersects(candidate, scope.foreignInputs()) || intersects(candidate, scope.outputs())
                || intersects(candidate, scope.classified()) : intersects(candidate, scope.inputs())) {
            throw new IllegalArgumentException("Port chest already in use");
        }
        var entries = readPorts(file);
        entries.put(name, chest);
        writePorts(entries, file);
    }

    private static boolean intersects(Set<ChestKey> a, Set<ChestKey> b) {
        return a.stream().anyMatch(b::contains);
    }

    /** Removes every category item list and chest binding that belongs to the region. */
    public boolean deleteRegion(String region) throws IOException {
        String name = checkedName(region, "Region");
        boolean changed = false;
        var items = read();
        if (items.keySet().removeIf(key -> key.region().equals(name))) {
            write(items);
            changed = true;
        }
        var chests = readChests();
        if (chests.keySet().removeIf(key -> key.region().equals(name))) {
            writeChests(chests);
            changed = true;
        }
        for (var port : List.of(outputFile, inputFile)) {
            var entries = readPorts(port);
            if (entries.remove(name) != null) {
                writePorts(entries, port);
                changed = true;
            }
        }
        return changed;
    }

    private Map<String, BoundChest> readPorts(Path file) throws IOException {
        var values = new Properties();
        var entries = new LinkedHashMap<String, BoundChest>();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            values.load(reader);
            for (String rawKey : values.stringPropertyNames()) {
                String region = checkedName(URLDecoder.decode(rawKey, StandardCharsets.UTF_8), "Region");
                String raw = values.getProperty(rawKey).strip();
                if (raw.isEmpty()) continue;
                String[] fields = raw.split(",", -1);
                if (fields.length != 5 || !OUTPUT_KINDS.contains(fields[4])) {
                    throw new IllegalArgumentException("Invalid warehouse port entry");
                }
                String key = String.join(",", fields[0], fields[1], fields[2], fields[3]);
                entries.put(region, new BoundChest(ChestKey.decode(key), fields[4]));
            }
        } catch (NoSuchFileException missing) {
            return entries;
        } catch (IllegalArgumentException broken) {
            throw new IOException("Invalid warehouse port file", broken);
        }
        return entries;
    }

    private void writePorts(Map<String, BoundChest> entries, Path file) throws IOException {
        var values = new Properties();
        for (var entry : entries.entrySet()) {
            values.setProperty(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8),
                    entry.getValue().key().encode() + "," + entry.getValue().kind());
        }
        store(values, "B23-CSA warehouse ports", file, "warehouse-port-");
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

    private Map<Key, List<BoundChest>> readChests() throws IOException {
        var values = new Properties();
        var entries = new LinkedHashMap<Key, List<BoundChest>>();
        try (var reader = Files.newBufferedReader(chestFile, StandardCharsets.UTF_8)) {
            values.load(reader);
            for (String rawKey : values.stringPropertyNames()) {
                Key key = decodeKey(rawKey);
                var chests = new ArrayList<BoundChest>();
                String value = values.getProperty(rawKey).strip();
                if (!value.isEmpty()) {
                    for (String raw : value.split(";", -1)) {
                        BoundChest chest = decodeChest(raw.strip());
                        boolean duplicate = chests.stream().anyMatch(item -> item.key().equals(chest.key()));
                        if (duplicate) throw new IllegalArgumentException("Duplicate chest position");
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

    private static BoundChest decodeChest(String raw) {
        String[] fields = raw.split(",", -1);
        if (fields.length == 4) return new BoundChest(ChestKey.decode(raw), "container");
        if (fields.length != 5) throw new IllegalArgumentException("Invalid chest entry");
        String kind = fields[4];
        if (!KINDS.contains(kind)) throw new IllegalArgumentException("Invalid chest kind");
        String key = String.join(",", fields[0], fields[1], fields[2], fields[3]);
        return new BoundChest(ChestKey.decode(key), kind);
    }

    private void writeChests(Map<Key, List<BoundChest>> entries) throws IOException {
        var values = new Properties();
        for (var entry : entries.entrySet()) {
            if (entry.getValue().isEmpty()) continue;
            var encoded = new ArrayList<String>();
            for (BoundChest chest : entry.getValue()) {
                encoded.add(chest.key().encode() + "," + chest.kind());
            }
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
