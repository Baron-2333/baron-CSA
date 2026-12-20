package b23.csa.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Text resolved against Minecraft's selected language. */
public final class Ui {
    private Ui() {}

    public static String text(String key, Object... args) {
        return L10n.get(locale(), key, args);
    }

    public static MutableComponent tr(String key, Object... args) {
        return Component.literal(text(key, args));
    }

    private static String locale() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getLanguageManager() == null) return "en_us";
        return client.getLanguageManager().getSelected();
    }
}
