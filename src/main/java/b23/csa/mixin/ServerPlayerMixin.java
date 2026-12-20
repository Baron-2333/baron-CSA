package b23.csa.mixin;

import b23.csa.client.AuditMenuTarget;
import b23.csa.client.ChestAudit;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ServerPlayer.class, remap = false)
abstract class ServerPlayerMixin implements ChestAudit.TrackedMenus {
    @Unique private final AuditMenuTarget<AbstractContainerMenu, ChestAudit.Opened> b23csa$audits = new AuditMenuTarget<>();

    @Override public void b23csa$opened(AbstractContainerMenu before, BlockHitResult hit, ServerLevel level) {
        var player = (ServerPlayer) (Object) this;
        var after = player.containerMenu;
        var opened = ChestAudit.capture(level, after, hit);
        b23csa$audits.opened(before, after, opened);
    }

    @Inject(method = "doCloseContainer()V", at = @At("HEAD"), remap = false)
    private void b23csa$actualClose(CallbackInfo callback) {
        var player = (ServerPlayer) (Object) this;
        var menu = player.containerMenu;
        var opened = b23csa$audits.closed(menu);
        if (opened != null) ChestAudit.onClosed(player, opened, menu);
    }
}
