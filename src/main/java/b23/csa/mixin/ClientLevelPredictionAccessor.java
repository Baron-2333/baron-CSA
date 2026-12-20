package b23.csa.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ClientLevel.class, remap = false)
public interface ClientLevelPredictionAccessor {
    @Accessor(value = "blockStatePredictionHandler", remap = false)
    BlockStatePredictionHandler b23csa$prediction();
}
