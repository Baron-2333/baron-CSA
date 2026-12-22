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
    private record ChestEntry(BoundChest chest, Set<ChestKey> keys) {
        static ChestEntry of(BoundChest chest, Collection<ChestKey> aliases) {
            return new ChestEntry(chest, MixedChestStore.aliases(chest, aliases));
        }
        String encode() {
            String result = chest.key().encode() + "," + chest.kind();
            for (var alias : keys) if (!alias.equals(chest.key())) result += "~" + alias.encode();
            return result;
        }
    }

    private static final Pattern ITEM_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");
    private static final java.util.Set<String> OUTPUT_KINDS = java.util.Set.of("chest", "double_chest", "barrel");
    private final Path file;
    private final Path chestFile;
    private final Path outputFile;
    private final Path inputFile;
    private final MixedChestStore mixed;

    public CatalogStore(Path worldDirectory) {
        file = worldDirectory.resolve("b23-csa/catalog.properties");
        chestFile = worldDirectory.resolve("b23-csa/category-chests.properties");
        outputFile = worldDirectory.resolve("b23-csa/output-chest.properties");
        inputFile = worldDirectory.resolve("b23-csa/input-chest.properties");
        mixed = new MixedChestStore(worldDirectory);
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

    /** Deletes rules and bindings only; never opens containers or changes world blocks/items. */
    public boolean deleteCategory(String region, String category) throws IOException {
        Key target = key(region, category);
        var entries = read();
        var bindings = readChests();
        boolean existed = entries.containsKey(target);
        if (bindings.remove(target) != null) writeChests(bindings);
        if (entries.remove(target) != null) write(entries);
        return existed;
    }

    /** Renames a category while preserving its ordered item rules and bound containers. */
    public boolean renameCategory(String region, String oldName, String newName) throws IOException {
        Key source = key(region, oldName);
        Key target = key(region, newName);
        if (source.equals(target)) return false;
        var entries = read();
        if (!entries.containsKey(source) || entries.containsKey(target)) return false;
        var bindings = readChests();
        List<String> current = entries.remove(source);
        entries.put(target, current);
        List<ChestEntry> currentChests = bindings.remove(source);
        if (currentChests != null) bindings.put(target, currentChests);
        write(entries);
        if (currentChests != null) writeChests(bindings);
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

    /** Removes matching item rules only; leaves category and container bindings intact. */
    public int removeItems(String region, String category, Collection<String> ids) throws IOException {
        Key key = key(region, category);
        var entries = read();
        List<String> current = entries.get(key);
        if (current == null) throw new IllegalArgumentException("Unknown category");
        var removal = new HashSet<String>();
        for (String id : ids) removal.add(checkedItem(id));
        var remaining = current.stream().filter(id -> !removal.contains(id)).toList();
        int removed = current.size() - remaining.size();
        if (removed > 0) {
            entries.put(key, remaining);
            write(entries);
        }
        return removed;
    }

    public List<BoundChest> chests(String region, String category) throws IOException {
        return readChests().getOrDefault(key(region, category), List.of()).stream().map(ChestEntry::chest).toList();
    }

    /** All recorded bindings in a warehouse, read from a single file snapshot. */
    public List<BoundChest> warehouseChests(String region) throws IOException {
        String name = checkedName(region, "Region");
        return readChests().entrySet().stream().filter(entry -> entry.getKey().region().equals(name))
                .flatMap(entry -> entry.getValue().stream()).map(ChestEntry::chest).distinct().toList();
    }

    /** Explicit roles only; unclassified in-region containers remain implicitly mixed. */
    public List<BoundChest> mixedChests(String region) throws IOException {
        return mixed.chests(checkedName(region, "Region"));
    }

    /** Shared scope for stock reads, sorting, intake and retrieval, including out-of-region mixed storage. */
    public List<BoundChest> warehouseStorageChests(String region) throws IOException {
        var result = new LinkedHashMap<ChestKey, BoundChest>();
        for (var chest : warehouseChests(region)) result.put(chest.key(), chest);
        for (var chest : mixedChests(region)) result.putIfAbsent(chest.key(), chest);
        return List.copyOf(result.values());
    }

    public int addMixedChests(String region, Collection<BoundChest> chests) throws IOException {
        return addMixedChests(region, chests, List.of());
    }

    /** Aliases are verified connected double-chest halves supplied by the game-side lookup. */
    public int addMixedChests(String region, Collection<BoundChest> chests, Collection<ChestKey> aliases) throws IOException {
        String name = checkedName(region, "Region");
        var reserved = portScope(name).mixedStorageReserved();
        for (var chest : chests) {
            if (intersects(MixedChestStore.aliases(chest, aliases), reserved)) {
                throw new IllegalArgumentException("Mixed chest already in use");
            }
        }
        return mixed.add(name, chests, aliases);
    }

    public boolean removeMixedChest(String region, ChestKey chest) throws IOException {
        return mixed.remove(checkedName(region, "Region"), chest);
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
        var requestedByKey = new LinkedHashMap<ChestKey, ChestEntry>();
        for (BoundChest chest : chests) {
            Objects.requireNonNull(chest, "chest");
            Objects.requireNonNull(chest.key(), "chest key");
            if (!KINDS.contains(chest.kind())) throw new IllegalArgumentException("Invalid chest kind: " + chest.kind());
            requestedByKey.put(chest.key(), ChestEntry.of(chest, aliases));
        }
        var requested = List.copyOf(requestedByKey.values());
        var removal = new java.util.HashSet<ChestKey>(requestedByKey.keySet());
        removal.addAll(aliases);
        if (intersects(removal, keys(readPorts(inputFile)))) throw new IllegalArgumentException("Input chest already in use");
        if (intersects(removal, mixed.keysExcept(null))) throw new IllegalArgumentException("Mixed chest already in use");
        var entries = readChests();
        List<ChestEntry> currentTarget = entries.getOrDefault(target, List.of());
        int added = 0;
        for (ChestEntry chest : requested) {
            boolean present = currentTarget.stream().anyMatch(item -> item.chest().equals(chest.chest()));
            if (!present) added++;
        }
        boolean changed = false;
        for (var entry : new ArrayList<>(entries.entrySet())) {
            if (entry.getKey().equals(target) || !entry.getKey().region().equals(target.region())) continue;
            var remaining = entry.getValue().stream().filter(item -> !intersects(removal, item.keys())).toList();
            if (remaining.size() != entry.getValue().size()) {
                entries.put(entry.getKey(), remaining);
                changed = true;
            }
        }
        if (!requested.isEmpty()) {
            var merged = new ArrayList<ChestEntry>();
            for (ChestEntry item : currentTarget) {
                var replacement = requestedByKey.get(item.chest().key());
                if (replacement != null) {
                    // A caller without alias information must not erase a known half on a repeat bind.
                    merged.add(replacement.chest().equals(item.chest()) && replacement.keys().size() == 1 ? item : replacement);
                } else if (!intersects(removal, item.keys())) merged.add(item);
            }
            for (ChestEntry item : requested) {
                if (merged.stream().noneMatch(old -> old.chest().key().equals(item.chest().key()))) merged.add(item);
            }
            entries.put(target, List.copyOf(merged));
            changed |= !merged.equals(currentTarget);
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
            for (ChestEntry bound : entry.getValue()) {
                if (bound.chest().key().equals(chest)) {
                    result.add(new ChestBinding(entry.getKey().region(), entry.getKey().category(), bound.chest().kind()));
                }
            }
        }
        return result;
    }

    public boolean removeChest(String region, String category, ChestKey chest) throws IOException {
        Key key = key(region, category);
        var entries = readChests();
        List<ChestEntry> current = entries.get(key);
        if (current == null) return false;
        var remaining = current.stream().filter(item -> !item.chest().key().equals(Objects.requireNonNull(chest, "chest"))).toList();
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

    public record PortScope(Set<ChestKey> inputs, Set<ChestKey> foreignInputs, Set<ChestKey> outputs,
                            Set<ChestKey> classified, Set<ChestKey> foreignMixed) {
        public PortScope(Set<ChestKey> inputs, Set<ChestKey> foreignInputs, Set<ChestKey> outputs, Set<ChestKey> classified) {
            this(inputs, foreignInputs, outputs, classified, Set.of());
        }

        public Set<ChestKey> mixedStorageReserved() {
            var reserved = new HashSet<>(inputs);
            reserved.addAll(outputs);
            reserved.addAll(classified);
            reserved.addAll(foreignMixed);
            return Set.copyOf(reserved);
        }
    }

    public PortScope portScope(String region) throws IOException {
        String name = checkedName(region, "Region");
        var inputs = readPorts(inputFile);
        var foreign = new HashSet<ChestKey>();
        inputs.forEach((warehouse, chest) -> { if (!warehouse.equals(name)) foreign.addAll(chest.keys()); });
        var classified = new HashSet<ChestKey>();
        readChests().values().forEach(boxes -> boxes.forEach(box -> classified.addAll(box.keys())));
        return new PortScope(keys(inputs), Set.copyOf(foreign), keys(readPorts(outputFile)), Set.copyOf(classified), mixed.keysExcept(name));
    }

    private static Set<ChestKey> keys(Map<String, ChestEntry> ports) {
        var keys = new HashSet<ChestKey>();
        ports.values().forEach(box -> keys.addAll(box.keys()));
        return Set.copyOf(keys);
    }

    private Optional<BoundChest> port(String region, Path file) throws IOException {
        return Optional.ofNullable(readPorts(file).get(checkedName(region, "Region"))).map(ChestEntry::chest);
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
        if (intersects(candidate, mixed.keysExcept(null))) throw new IllegalArgumentException("Mixed chest already in use");
        var entries = readPorts(file);
        var replacement = ChestEntry.of(chest, aliases);
        var old = entries.get(name);
        if (old != null && old.chest().equals(chest) && replacement.keys().size() == 1) replacement = old;
        entries.put(name, replacement);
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
        return mixed.deleteRegion(name) || changed;
    }

    private Map<String, ChestEntry> readPorts(Path file) throws IOException {
        var values = new Properties();
        var entries = new LinkedHashMap<String, ChestEntry>();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            values.load(reader);
            for (String rawKey : values.stringPropertyNames()) {
                String region = checkedName(URLDecoder.decode(rawKey, StandardCharsets.UTF_8), "Region");
                String raw = values.getProperty(rawKey).strip();
                if (raw.isEmpty()) continue;
                var chest = decodeChestEntry(raw);
                if (!OUTPUT_KINDS.contains(chest.chest().kind())) {
                    throw new IllegalArgumentException("Invalid warehouse port entry");
                }
                entries.put(region, chest);
            }
        } catch (NoSuchFileException missing) {
            return entries;
        } catch (IllegalArgumentException broken) {
            throw new IOException("Invalid warehouse port file", broken);
        }
        return entries;
    }

    private void writePorts(Map<String, ChestEntry> entries, Path file) throws IOException {
        var values = new Properties();
        for (var entry : entries.entrySet()) {
            values.setProperty(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8),
                    entry.getValue().encode());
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

    private Map<Key, List<ChestEntry>> readChests() throws IOException {
        var values = new Properties();
        var entries = new LinkedHashMap<Key, List<ChestEntry>>();
        try (var reader = Files.newBufferedReader(chestFile, StandardCharsets.UTF_8)) {
            values.load(reader);
            for (String rawKey : values.stringPropertyNames()) {
                Key key = decodeKey(rawKey);
                var chests = new ArrayList<ChestEntry>();
                String value = values.getProperty(rawKey).strip();
                if (!value.isEmpty()) {
                    for (String raw : value.split(";", -1)) {
                        var chest = decodeChestEntry(raw.strip());
                        boolean duplicate = chests.stream().anyMatch(item -> item.chest().key().equals(chest.chest().key()));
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

    private static ChestEntry decodeChestEntry(String raw) {
        String[] parts = raw.split("~", -1);
        var chest = decodeChest(parts[0]);
        if (parts.length == 1) return ChestEntry.of(chest, List.of());
        if (parts.length != 2 || !chest.kind().equals("double_chest")) throw new IllegalArgumentException("Invalid chest alias");
        var half = ChestKey.decode(parts[1]);
        if (!MixedChestStore.neighbor(chest.key(), half)) throw new IllegalArgumentException("Invalid chest alias");
        return ChestEntry.of(chest, List.of(half));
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

    private void writeChests(Map<Key, List<ChestEntry>> entries) throws IOException {
        var values = new Properties();
        for (var entry : entries.entrySet()) {
            if (entry.getValue().isEmpty()) continue;
            var encoded = new ArrayList<String>();
            for (ChestEntry chest : entry.getValue()) {
                encoded.add(chest.encode());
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
