package b23.csa.client;

import java.nio.file.Files;
import java.nio.file.Path;

public final class PickerSettingsTest {
    public static void main(String[] args) throws Exception {
        Path gameDir = Path.of(args[0]);
        Path config = gameDir.resolve("config/b23-csa-picker.properties");
        check(!PickerSettings.showCreative(gameDir), "Fresh instances hide creative-only items");
        check(!Files.exists(config), "Reading defaults does not write a config");
        PickerSettings.save(gameDir, true);
        check(PickerSettings.showCreative(gameDir), "Enabled setting survives a fresh read");
        check(!PickerSettings.showCreative(gameDir.resolve("another-instance")), "Settings are instance-local");
        PickerSettings.save(gameDir, false);
        check(!PickerSettings.showCreative(gameDir), "Turning it off persists over the previous on state");
        Files.writeString(config, "showCreative=unrecognized\n");
        check(!PickerSettings.showCreative(gameDir), "Invalid values do not enable creative items");
        Files.writeString(config, "showCreative=\\uNOTA\n");
        check(!PickerSettings.showCreative(gameDir), "Malformed properties fall back to the off state");
        System.out.println("PASS: creative item preference defaults, persists and stays instance-local");
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
