package b23.csa.mixin;

import b23.csa.client.ChestAudit;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = ServerGamePacketListenerImpl.class, remap = false)
abstract class ServerGamePacketListenerMixin {
    @Redirect(method = "handleUseItemOn(Lnet/minecraft/network/protocol/game/ServerboundUseItemOnPacket;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayerGameMode;useItemOn("
                    + "Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;"
                    + "Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;"), remap = false)
    private InteractionResult b23csa$actualUse(ServerPlayerGameMode mode, ServerPlayer player, Level level,
                                                ItemStack stack, InteractionHand hand, BlockHitResult hit) {
        var before = player.containerMenu;
        var result = mode.useItemOn(player, level, stack, hand, hit);
        if (before != player.containerMenu && level instanceof ServerLevel serverLevel) {
            ((ChestAudit.TrackedMenus) player).b23csa$opened(before, hit, serverLevel);
        }
        return result;
    }
}
