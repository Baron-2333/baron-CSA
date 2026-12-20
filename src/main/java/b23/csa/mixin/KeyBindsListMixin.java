package b23.csa.mixin;

import b23.csa.client.KeyBinds;
import b23.csa.client.Ui;
import net.minecraft.client.gui.screens.options.controls.KeyBindsList;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = KeyBindsList.class, remap = false)
abstract class KeyBindsListMixin {
    @Redirect(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/chat/Component;translatable(Ljava/lang/String;)Lnet/minecraft/network/chat/MutableComponent;"),
            remap = false)
    private MutableComponent b23csa$keyLabel(String name) {
        return KeyBinds.OPEN_PANEL_NAME.equals(name) ? Ui.tr("keybind.open_panel") : Component.translatable(name);
    }
}
