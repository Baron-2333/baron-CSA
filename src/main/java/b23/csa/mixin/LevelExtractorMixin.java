package b23.csa.mixin;

import b23.csa.client.ChestAudit;
import b23.csa.client.ChestFlow;
import b23.csa.client.OutputChestFlow;
import b23.csa.client.RegionFlow;
import b23.csa.client.TransferAutomation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = LevelExtractor.class, remap = false)
abstract class LevelExtractorMixin {
    @Inject(method = "extractGizmos()V", at = @At("HEAD"), remap = false)
    private void b23csa$warehouseOutline(CallbackInfo callback) {
        RegionFlow.render(Minecraft.getInstance(), (LevelExtractor) (Object) this);
        ChestFlow.render(Minecraft.getInstance(), (LevelExtractor) (Object) this);
        OutputChestFlow.render(Minecraft.getInstance(), (LevelExtractor) (Object) this);
        TransferAutomation.render(Minecraft.getInstance(), (LevelExtractor) (Object) this);
        ChestAudit.render(Minecraft.getInstance(), (LevelExtractor) (Object) this);
    }
}
