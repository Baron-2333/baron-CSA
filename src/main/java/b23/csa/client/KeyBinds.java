package b23.csa.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;

public final class KeyBinds {
    public static final String OPEN_PANEL_NAME = "key.b23_csa.open_panel";
    private static final KeyMapping OPEN_PANEL = new KeyMapping(OPEN_PANEL_NAME, InputConstants.Type.KEYBOARD,
            InputConstants.KEY_F8, KeyMapping.Category.MISC);

    private KeyBinds() {}

    public static KeyMapping openPanel() { return OPEN_PANEL; }
}
