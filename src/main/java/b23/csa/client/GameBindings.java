package b23.csa.client;

import b23.csa.storage.ChestKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

public final class GameBindings {
    private GameBindings() {}

    public static boolean open(Minecraft client) {
        var server = client.getSingleplayerServer();
        ClientLevel level = client.level;
        if (server == null || server.isPublished() || level == null || client.player == null
                || client.gui.screen() != null || client.gui.overlay() != null) return false;
        HitResult hit = client.hitResult;
        BindingPanel.Target target = targetedChest(level, hit);
        BindingPanel panel = new BindingPanel(server.getWorldPath(LevelResource.ROOT), target);
        client.gui.setScreen(new WarehouseScreen(panel,
                () -> client.getSingleplayerServer() == server && !server.isPublished()
                        && client.level == level && client.player != null,
                () -> target != null && target.equals(targetedChest(level, hit))));
        return true;
    }

    private static BindingPanel.Target targetedChest(ClientLevel level, HitResult hit) {
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) return null;
        BlockPos pos = blockHit.getBlockPos();
        if (!level.isLoaded(pos)) return null;
        BlockState first = level.getBlockState(pos);
        if (!(first.getBlock() instanceof ChestBlock)) return null;
        String dimension = level.dimension().identifier().toString();
        ChestKey key = key(dimension, pos);
        ChestType type = first.getValue(ChestBlock.TYPE);
        if (type == ChestType.SINGLE) return new BindingPanel.Target(key, null);
        BlockPos neighbor = ChestBlock.getConnectedBlockPos(pos, first);
        if (!level.isLoaded(neighbor)) return null;
        BlockState other = level.getBlockState(neighbor);
        if (!other.is(first.getBlock()) || other.getValue(ChestBlock.TYPE) == ChestType.SINGLE
                || other.getValue(ChestBlock.TYPE) == type
                || other.getValue(ChestBlock.FACING) != first.getValue(ChestBlock.FACING)
                || !ChestBlock.getConnectedBlockPos(neighbor, other).equals(pos)) return null;
        return new BindingPanel.Target(key, key(dimension, neighbor));
    }

    private static ChestKey key(String dimension, BlockPos pos) {
        return new ChestKey(dimension, pos.getX(), pos.getY(), pos.getZ());
    }
}
