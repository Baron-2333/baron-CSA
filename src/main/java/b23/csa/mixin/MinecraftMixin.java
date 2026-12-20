package b23.csa.mixin;

import b23.csa.client.ChestAudit;
import b23.csa.client.ChestFlow;
import b23.csa.client.RegionFlow;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Minecraft.class, remap = false)
abstract class MinecraftMixin {
    @Inject(method = "tick()V", at = @At("TAIL"), remap = false)
    private void b23csa$warehouseTick(CallbackInfo callback) {
        RegionFlow.clearIfInterrupted((Minecraft) (Object) this);
        ChestFlow.clearIfInterrupted((Minecraft) (Object) this);
        ChestAudit.tick((Minecraft) (Object) this);
    }
}
