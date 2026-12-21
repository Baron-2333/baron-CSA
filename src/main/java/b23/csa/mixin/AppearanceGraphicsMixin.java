package b23.csa.mixin;

import b23.csa.client.AppearanceScreenBase;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Renderable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(value = GuiGraphicsExtractor.class, remap = false)
abstract class AppearanceGraphicsMixin {
    private static final String TOOLTIP = "setTooltipForNextFrameInternal(Lnet/minecraft/client/gui/Font;Ljava/util/List;IILnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;Lnet/minecraft/resources/Identifier;ZZ)V";

    @ModifyVariable(method = TOOLTIP, at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int b23csa$tooltipX(int x) { return AppearanceScreenBase.pixel(x); }

    @ModifyVariable(method = TOOLTIP, at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private int b23csa$tooltipY(int y) { return AppearanceScreenBase.pixel(y); }

    @ModifyVariable(method = "setPreeditOverlay(Lnet/minecraft/client/gui/components/Renderable;)V",
            at = @At("HEAD"), argsOnly = true)
    private Renderable b23csa$scalePreedit(Renderable overlay) {
        return AppearanceScreenBase.scalePreedit(overlay);
    }
}
