package b23.csa.client;

import b23.csa.storage.ChestKey;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Resolves the aimed storage block: single/double chest (including copper/trapped), barrel or shulker box. */
final class ContainerLookup {
    enum Kind {
        CHEST("chest"), DOUBLE_CHEST("double_chest"), BARREL("barrel"), SHULKER_BOX("shulker_box");
        private final String id;
        Kind(String id) { this.id = id; }
        String id() { return id; }
        boolean transferSource() { return this != SHULKER_BOX; }
    }

    /** {@code other} is the second half of a double chest, or null for a single-block container. */
    record Found(Kind kind, ChestKey key, BlockPos other) {}

    private ContainerLookup() {}

    static boolean matchesAny(Found found, java.util.Set<ChestKey> keys) {
        return keys.contains(found.key()) || found.other() != null && keys.contains(new ChestKey(found.key().dimension(),
                found.other().getX(), found.other().getY(), found.other().getZ()));
    }

    static Found find(Level level, HitResult hit) {
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) return null;
        return at(level, blockHit.getBlockPos());
    }

    static Found at(Level level, BlockPos pos) {
        if (!loaded(level, pos)) return null;
        BlockState state = level.getBlockState(pos);
        Block block = state.getBlock();
        if (block instanceof ChestBlock) {
            ChestType type = state.getValue(ChestBlock.TYPE);
            if (type == ChestType.SINGLE) return new Found(Kind.CHEST, key(level, pos), null);
            BlockPos neighbor = ChestBlock.getConnectedBlockPos(pos, state);
            if (!loaded(level, neighbor)) return null;
            BlockState other = level.getBlockState(neighbor);
            if (!other.is(block) || other.getValue(ChestBlock.TYPE) == ChestType.SINGLE
                    || other.getValue(ChestBlock.TYPE) == type
                    || other.getValue(ChestBlock.FACING) != state.getValue(ChestBlock.FACING)
                    || !ChestBlock.getConnectedBlockPos(neighbor, other).equals(pos)) return null;
            ChestKey first = key(level, pos);
            ChestKey second = key(level, neighbor);
            ChestKey canonical = ChestKey.doubleChest(first, second);
            return new Found(Kind.DOUBLE_CHEST, canonical, canonical.equals(first) ? neighbor : pos);
        }
        if (block instanceof BarrelBlock) return new Found(Kind.BARREL, key(level, pos), null);
        if (block instanceof ShulkerBoxBlock) return new Found(Kind.SHULKER_BOX, key(level, pos), null);
        return null;
    }

    private static boolean loaded(Level level, BlockPos pos) {
        if (level instanceof ServerLevel server) {
            return server.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
        }
        return level.isLoaded(pos);
    }

    static ChestKey key(Level level, BlockPos pos) {
        return new ChestKey(level.dimension().identifier().toString(), pos.getX(), pos.getY(), pos.getZ());
    }
}
