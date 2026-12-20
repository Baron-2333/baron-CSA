package b23.csa.mixin;

import b23.csa.client.KeyBinds;
import java.util.Arrays;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Options.class, remap = false)
abstract class OptionsMixin {
    @Shadow @Final @Mutable public KeyMapping[] keyMappings;

    @Inject(method = "load()V", at = @At("HEAD"), remap = false)
    private void b23csa$registerKeyMapping(CallbackInfo callback) {
        KeyMapping mapping = KeyBinds.openPanel();
        for (KeyMapping existing : keyMappings) {
            if (existing == mapping) return;
        }
        KeyMapping[] expanded = Arrays.copyOf(keyMappings, keyMappings.length + 1);
        expanded[keyMappings.length] = mapping;
        keyMappings = expanded;
    }
}
