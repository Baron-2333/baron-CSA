package b23.csa.client;

import b23.csa.storage.BindingStore;
import b23.csa.storage.ChestKey;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

final class BindingPanel {
    record Target(ChestKey first, ChestKey second) {
        Target { Objects.requireNonNull(first, "first"); }
        ChestKey position() { return second == null ? first : ChestKey.doubleChest(first, second); }
    }

    private final Path file;
    private final Target target;

    BindingPanel(Path world, Target target) {
        this.file = world.resolve("b23-csa/bindings.properties");
        this.target = target;
    }

    Target target() { return target; }

    static boolean validCategory(String input) {
        String name = input.strip();
        return !name.isEmpty() && name.length() <= 64 && name.codePoints().noneMatch(Character::isISOControl);
    }

    boolean canBind(String category) { return target != null && validCategory(category); }

    void bind(String category) throws IOException {
        if (!canBind(category)) throw new IllegalArgumentException("A target and a valid category are required");
        BindingStore store = BindingStore.open(file);
        if (target.second() == null) store.bind(category, target.first());
        else store.bindDouble(category, target.first(), target.second());
    }

    List<ChestKey> list(String category) throws IOException {
        if (!validCategory(category)) throw new IllegalArgumentException("A valid category is required");
        return BindingStore.open(file).chests(category);
    }
}
