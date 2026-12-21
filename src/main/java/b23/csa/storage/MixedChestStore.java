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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;

/** Explicit mixed storage and its physical aliases, isolated from legacy save formats. */
final class MixedChestStore {
    record Entry(CatalogStore.BoundChest chest, Set<ChestKey> aliases) {}
    private final Path file;
    MixedChestStore(Path world) { file = world.resolve("b23-csa/mixed-chests.properties"); }

    List<CatalogStore.BoundChest> chests(String region) throws IOException {
        return read().getOrDefault(region, List.of()).stream().map(Entry::chest).toList();
    }

    Set<ChestKey> keysExcept(String region) throws IOException {
        var result = new HashSet<ChestKey>();
        read().forEach((warehouse, boxes) -> {
            if (!warehouse.equals(region)) boxes.forEach(box -> result.addAll(box.aliases()));
        });
        return Set.copyOf(result);
    }

    int add(String region, Collection<CatalogStore.BoundChest> boxes, Collection<ChestKey> aliases) throws IOException {
        var entries = read();
        var current = new ArrayList<>(entries.getOrDefault(region, List.of()));
        int added = 0;
        boolean changed = false;
        for (var chest : boxes) {
            checkKind(chest);
            var related = aliases(chest, aliases);
            if (entries.entrySet().stream().filter(entry -> !entry.getKey().equals(region))
                    .flatMap(entry -> entry.getValue().stream()).anyMatch(old -> intersects(old.aliases(), related))) {
                throw new IllegalArgumentException("Mixed chest already belongs to another warehouse");
            }
            var next = new Entry(chest, related);
            if (current.stream().anyMatch(old -> old.chest().equals(chest)
                    && (related.size() == 1 || old.equals(next)))) continue;
            int existing = -1;
            for (int i = 0; i < current.size(); i++) {
                var old = current.get(i);
                if (!intersects(old.aliases(), related)) continue;
                // The same canonical registration may learn a missing alias, but replacing a
                // different registration (or a different known half) requires explicit unbinding.
                if (!old.chest().equals(chest) || old.aliases().size() != 1) {
                    throw new IllegalArgumentException("Mixed chest overlaps an existing binding");
                }
                existing = i;
            }
            if (existing >= 0) current.set(existing, next);
            else {
                current.add(next);
                added++;
            }
            changed = true;
        }
        if (changed) {
            entries.put(region, List.copyOf(current));
            write(entries);
        }
        return added;
    }

    boolean remove(String region, ChestKey chest) throws IOException {
        Objects.requireNonNull(chest, "chest");
        var entries = read();
        var current = entries.getOrDefault(region, List.of());
        var remaining = current.stream().filter(item -> !item.aliases().contains(chest)).toList();
        if (remaining.size() == current.size()) return false;
        entries.put(region, remaining);
        write(entries);
        return true;
    }

    boolean deleteRegion(String region) throws IOException {
        var entries = read();
        if (entries.remove(region) == null) return false;
        write(entries);
        return true;
    }

    static Set<ChestKey> aliases(CatalogStore.BoundChest chest, Collection<ChestKey> candidates) {
        Objects.requireNonNull(chest, "chest");
        Objects.requireNonNull(chest.key(), "chest key");
        var related = new HashSet<ChestKey>();
        related.add(chest.key());
        if (chest.kind().equals("double_chest")) for (var alias : candidates) {
            if (alias.equals(chest.key())) continue;
            if (neighbor(chest.key(), alias)) related.add(alias);
        }
        if (related.size() > 2) throw new IllegalArgumentException("Too many double chest halves");
        return Set.copyOf(related);
    }

    private static void checkKind(CatalogStore.BoundChest chest) {
        if (!Set.of("chest", "double_chest", "barrel").contains(chest.kind())) {
            throw new IllegalArgumentException("Invalid mixed chest kind");
        }
    }

    static boolean neighbor(ChestKey a, ChestKey b) {
        return a.dimension().equals(b.dimension()) && a.y() == b.y()
                && Math.abs((long) a.x() - b.x()) + Math.abs((long) a.z() - b.z()) == 1;
    }
    static boolean intersects(Set<ChestKey> a, Set<ChestKey> b) { return a.stream().anyMatch(b::contains); }

    private Map<String, List<Entry>> read() throws IOException {
        var result = new LinkedHashMap<String, List<Entry>>();
        var values = new Properties();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            values.load(reader);
            for (String raw : values.stringPropertyNames()) {
                String region = URLDecoder.decode(raw, StandardCharsets.UTF_8);
                if (!CatalogStore.validName(region)) throw new IllegalArgumentException("Invalid warehouse");
                var boxes = new ArrayList<Entry>();
                var used = new HashSet<ChestKey>();
                String value = values.getProperty(raw).strip();
                if (!value.isEmpty()) for (String encoded : value.split(";", -1)) {
                    var parts = encoded.split("~", -1);
                    var fields = parts[0].split(",", -1);
                    if (fields.length != 5) throw new IllegalArgumentException("Invalid mixed chest");
                    var chest = new CatalogStore.BoundChest(ChestKey.decode(String.join(",", fields[0], fields[1], fields[2], fields[3])), fields[4]);
                    checkKind(chest);
                    var rawAliases = new ArrayList<ChestKey>();
                    for (int i = 1; i < parts.length; i++) {
                        var alias = ChestKey.decode(parts[i]);
                        if (!chest.kind().equals("double_chest") || !neighbor(chest.key(), alias))
                            throw new IllegalArgumentException("Invalid mixed chest alias");
                        rawAliases.add(alias);
                    }
                    var related = aliases(chest, rawAliases);
                    if (intersects(used, related)) throw new IllegalArgumentException("Duplicate mixed chest");
                    used.addAll(related);
                    boxes.add(new Entry(chest, related));
                }
                result.put(region.strip(), List.copyOf(boxes));
            }
        } catch (NoSuchFileException missing) {
            return result;
        } catch (IllegalArgumentException broken) {
            throw new IOException("Invalid mixed chests file", broken);
        }
        return result;
    }

    private void write(Map<String, List<Entry>> entries) throws IOException {
        var values = new Properties();
        for (var entry : entries.entrySet()) {
            if (entry.getValue().isEmpty()) continue;
            var boxes = new ArrayList<String>();
            for (var mixed : entry.getValue()) {
                String encoded = mixed.chest().key().encode() + "," + mixed.chest().kind();
                for (var alias : mixed.aliases().stream().sorted(Comparator.comparing(ChestKey::encode)).toList()) {
                    if (!alias.equals(mixed.chest().key())) encoded += "~" + alias.encode();
                }
                boxes.add(encoded);
            }
            values.setProperty(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8), String.join(";", boxes));
        }
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "mixed-chests-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                values.store(writer, "B23-CSA explicit mixed chests");
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) {
            try { Files.deleteIfExists(temp); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }
}
