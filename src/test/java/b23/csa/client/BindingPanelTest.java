package b23.csa.client;

import b23.csa.storage.BindingStore;
import b23.csa.storage.ChestKey;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class BindingPanelTest {
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        ChestKey left = new ChestKey("minecraft:overworld", 0, 64, 0);
        ChestKey right = new ChestKey("minecraft:overworld", 1, 64, 0);
        var noTarget = new BindingPanel(root, null);
        check(!noTarget.canBind("wood") && noTarget.list("wood").isEmpty() && !Files.exists(root), "Browsing must not create data");
        var single = new BindingPanel(root, new BindingPanel.Target(right, null));
        check(!single.canBind("   ") && !single.canBind("a\nb") && single.canBind(" \u6728\u6750 "), "Invalid categories must be disabled");
        single.bind(" \u6728\u6750 ");
        var pair = new BindingPanel(root, new BindingPanel.Target(right, left));
        check(pair.target().position().equals(left), "Either half identifies the canonical position");
        pair.bind("stone");
        check(noTarget.list("\u6728\u6750").isEmpty() && noTarget.list("stone").equals(List.of(left)), "Button action must migrate the old half and persist the result");
        check(BindingStore.open(root.resolve("b23-csa/bindings.properties")).chests("stone").equals(List.of(left)), "Read back from disk");
        System.out.println("PASS: binding panel actions, validation and double-chest migration");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
