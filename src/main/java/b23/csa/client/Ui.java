package b23.csa.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Text resolved against Minecraft's selected language. */
final class Ui {
    private Ui() {}

    static String text(String key, Object... args) {
        return L10n.get(locale(), key, args);
    }

    static Component tr(String key, Object... args) {
        return Component.literal(text(key, args));
    }

    private static String locale() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getLanguageManager() == null) return "en_us";
        return client.getLanguageManager().getSelected();
    }
}
