package b23.csa.mixin;

import b23.csa.client.ChestAudit;
import b23.csa.client.TransferAutomation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ServerGamePacketListenerImpl.class, remap = false)
abstract class ServerGamePacketListenerMixin {
    @Shadow public ServerPlayer player;
    @Unique private AbstractContainerMenu b23csa$openedMenu;
    @Unique private ChestAudit.Opened b23csa$openedTarget;

    @Inject(method = "handleUseItemOn(Lnet/minecraft/network/protocol/game/ServerboundUseItemOnPacket;)V",
            at = @At("RETURN"), remap = false)
    private void b23csa$useFinished(ServerboundUseItemOnPacket packet, CallbackInfo callback) {
        var menu = b23csa$openedMenu;
        var target = b23csa$openedTarget;
        b23csa$openedMenu = null;
        b23csa$openedTarget = null;
        // A normal return includes vanilla's early rejection paths. A rejected request creates no menu.
        TransferAutomation.containerUseFinished(player, packet.sequence(), menu, target);
    }

    @Redirect(method = "handleContainerClick(Lnet/minecraft/network/protocol/game/ServerboundContainerClickPacket;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/inventory/AbstractContainerMenu;clicked("
                    + "IILnet/minecraft/world/inventory/ContainerInput;Lnet/minecraft/world/entity/player/Player;)V"), remap = false)
    private void b23csa$observeClick(AbstractContainerMenu menu, int slot, int button, ContainerInput input, Player who) {
        if (who instanceof ServerPlayer serverPlayer) TransferAutomation.observeVanillaClick(serverPlayer, menu, slot, button, input);
        else menu.clicked(slot, button, input, who);
    }

    @Redirect(method = "handleUseItemOn(Lnet/minecraft/network/protocol/game/ServerboundUseItemOnPacket;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayerGameMode;useItemOn("
                    + "Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;"
                    + "Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;"), remap = false)
    private InteractionResult b23csa$actualUse(ServerPlayerGameMode mode, ServerPlayer player, Level level,
                                                ItemStack stack, InteractionHand hand, BlockHitResult hit,
                                                ServerboundUseItemOnPacket packet) {
        if (!TransferAutomation.allowIntakeUse(player, packet.sequence(), hit.getBlockPos())) return InteractionResult.FAIL;
        var before = player.containerMenu;
        var result = mode.useItemOn(player, level, stack, hand, hit);
        if (before != player.containerMenu && level instanceof ServerLevel serverLevel) {
            var after = player.containerMenu;
            b23csa$openedMenu = after;
            b23csa$openedTarget = ChestAudit.capture(serverLevel, after, hit);
            ((ChestAudit.TrackedMenus) player).b23csa$opened(before, hit, serverLevel);
        }
        return result;
    }
}
