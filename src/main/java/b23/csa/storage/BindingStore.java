package b23.csa.storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;

/** World-local storage; use one instance on the calling game thread. */
public final class BindingStore {
    private static final Comparator<ChestKey> POSITION_ORDER = Comparator.comparing(ChestKey::dimension)
            .thenComparingInt(ChestKey::x).thenComparingInt(ChestKey::y).thenComparingInt(ChestKey::z);
    private final Path file;
    private final Map<ChestKey, String> categories;

    private BindingStore(Path file, Map<ChestKey, String> categories) {
        this.file = file;
        this.categories = categories;
    }

    public static BindingStore open(Path file) throws IOException {
        Path target = file.toAbsolutePath().normalize();
        Properties values = new Properties();
        try (var reader = Files.newBufferedReader(target, StandardCharsets.UTF_8)) {
            values.load(reader);
        } catch (NoSuchFileException missing) {
            return new BindingStore(target, new HashMap<>());
        } catch (IllegalArgumentException broken) {
            throw new IOException("Invalid chest bindings file", broken);
        }
        Map<ChestKey, String> categories = new HashMap<>();
        try {
            for (String key : values.stringPropertyNames()) {
                if (categories.putIfAbsent(ChestKey.decode(key), categoryName(values.getProperty(key))) != null) {
                    throw new IllegalArgumentException("Duplicate chest position");
                }
            }
        } catch (IllegalArgumentException broken) {
            throw new IOException("Invalid chest bindings file", broken);
        }
        return new BindingStore(target, categories);
    }

    public void bind(String category, ChestKey chest) throws IOException {
        bind(category, Objects.requireNonNull(chest, "chest"), null);
    }

    /** Update one physical double chest and retire any old binding of its other half. */
    public void bindDouble(String category, ChestKey first, ChestKey second) throws IOException {
        ChestKey canonical = ChestKey.doubleChest(first, second);
        bind(category, canonical, canonical.equals(first) ? second : first);
    }

    private void bind(String category, ChestKey chest, ChestKey redundant) throws IOException {
        String name = categoryName(category);
        if (name.equals(categories.get(chest)) && !categories.containsKey(redundant)) return;
        Map<ChestKey, String> updated = new HashMap<>(categories);
        updated.put(chest, name);
        if (redundant != null) updated.remove(redundant);
        save(updated);
        categories.put(chest, name);
        if (redundant != null) categories.remove(redundant);
    }

    public List<ChestKey> chests(String category) {
        String name = categoryName(category);
        return categories.entrySet().stream().filter(entry -> name.equals(entry.getValue()))
                .map(Map.Entry::getKey).sorted(POSITION_ORDER).toList();
    }

    private void save(Map<ChestKey, String> updated) throws IOException {
        Properties values = new Properties();
        updated.forEach((chest, name) -> values.setProperty(chest.encode(), name));
        Path parent = Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(parent, "bindings-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                values.store(writer, "B23-CSA chest bindings");
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    private static String categoryName(String category) {
        String name = Objects.requireNonNull(category, "category").strip();
        if (name.isEmpty() || name.length() > 64 || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Category must contain 1 to 64 characters and no control characters");
        }
        return name;
    }
}