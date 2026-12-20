package b23.csa.mixin;

import b23.csa.client.RegionFlow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = MouseHandler.class, remap = false)
abstract class MouseHandlerMixin {
    @Inject(method = "onButton(JLnet/minecraft/client/input/MouseButtonInfo;I)V", at = @At("HEAD"), cancellable = true, remap = false)
    private void b23csa$selectRegionCorners(long window, MouseButtonInfo button, int action, CallbackInfo callback) {
        Minecraft client = Minecraft.getInstance();
        if (window != 0 && window != client.getWindow().handle()) return;
        if (RegionFlow.handleClick(client, button.button(), action)) callback.cancel();
    }
}
