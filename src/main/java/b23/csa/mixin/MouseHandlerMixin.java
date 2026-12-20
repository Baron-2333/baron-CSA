package b23.csa.mixin;

import b23.csa.client.ChestFlow;
import b23.csa.client.GameBindings;
import b23.csa.client.KeyBinds;
import b23.csa.client.OutputChestFlow;
import b23.csa.client.RegionFlow;
import b23.csa.client.TransferAutomation;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = MouseHandler.class, remap = false)
abstract class MouseHandlerMixin {
    @Inject(method = "onScroll(JDD)V", at = @At("HEAD"), cancellable = true, remap = false)
    private void b23csa$blockScroll(long window, double xOffset, double yOffset, CallbackInfo callback) {
        Minecraft client = Minecraft.getInstance();
        if (window != 0 && window != client.getWindow().handle()) return;
        if (TransferAutomation.isActive()) callback.cancel();
    }

    @Inject(method = "onButton(JLnet/minecraft/client/input/MouseButtonInfo;I)V", at = @At("HEAD"), cancellable = true, remap = false)
    private void b23csa$selectRegionCorners(long window, MouseButtonInfo button, int action, CallbackInfo callback) {
        Minecraft client = Minecraft.getInstance();
        if (window != 0 && window != client.getWindow().handle()) return;
        if (TransferAutomation.isActive()) {
            callback.cancel();
            return;
        }
        if (RegionFlow.handleClick(client, button.button(), action)
                || ChestFlow.handleClick(client, button.button(), action)
                || OutputChestFlow.handleClick(client, button.button(), action)) {
            callback.cancel();
            return;
        }
        if (action == InputConstants.PRESS
                && KeyBinds.openPanel().matches(InputConstants.Type.MOUSE.getOrCreate(button.button()))
                && RegionFlow.plainModifiers(button.modifiers())
                && !RegionFlow.isActive() && !ChestFlow.isActive() && !OutputChestFlow.isActive()
                && GameBindings.open(client)) {
            callback.cancel();
        }
    }
}
