package b23.csa.mixin;

import b23.csa.client.ChestFlow;
import b23.csa.client.EscapeHold;
import b23.csa.client.GameBindings;
import b23.csa.client.KeyBinds;
import b23.csa.client.OutputChestFlow;
import b23.csa.client.RegionFlow;
import b23.csa.client.TransferAutomation;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = KeyboardHandler.class, remap = false)
abstract class KeyboardHandlerMixin {
    @Unique private final EscapeHold b23csa$escapeHold = new EscapeHold();

    @Inject(method = "keyPress(JILnet/minecraft/client/input/KeyEvent;)V", at = @At("HEAD"), cancellable = true, remap = false)
    private void b23csa$openWarehouse(long window, int action, KeyEvent event, CallbackInfo callback) {
        Minecraft client = Minecraft.getInstance();
        if (window != client.getWindow().handle()) return;
        if (TransferAutomation.isActive()) {
            // While items are being carried, only Escape (a safe stop) is handled by the mod.
            if (event.key() == InputConstants.KEY_ESCAPE) {
                if (b23csa$escapeHold.handle(action, TransferAutomation::requestCancel)) callback.cancel();
            } else {
                callback.cancel();
            }
            return;
        }
        boolean escape = event.key() == InputConstants.KEY_ESCAPE;
        boolean open = action == InputConstants.PRESS && KeyBinds.openPanel().matches(event)
                && RegionFlow.plainModifiers(event.modifiers());
        if (!escape && !open) return;
        if (escape) {
            if (b23csa$escapeHold.handle(action, () -> RegionFlow.handle(client, true) || ChestFlow.handle(client, true)
                    || OutputChestFlow.handle(client, true))) callback.cancel();
        } else if (RegionFlow.handle(client, false) || ChestFlow.handle(client, false)
                || OutputChestFlow.handle(client, false) || GameBindings.open(client)) {
            callback.cancel();
        }
    }
}
