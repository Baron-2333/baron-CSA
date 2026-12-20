package b23.csa.mixin;

import b23.csa.client.AuditNoticeHud;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Hud.class, remap = false)
abstract class HudMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private boolean isHidden;

    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
            at = @At("TAIL"), remap = false)
    private void b23csa$auditNotice(GuiGraphicsExtractor graphics, DeltaTracker tracker, CallbackInfo callback) {
        if (!isHidden) AuditNoticeHud.render(minecraft, graphics);
    }
}
