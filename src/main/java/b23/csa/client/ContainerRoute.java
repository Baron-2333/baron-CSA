package b23.csa.client;

import b23.csa.storage.ChestKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Loaded container lookup and line-of-sight goals for the warehouse walker. */
final class ContainerRoute {
    record Target(ChestKey key, List<BlockPos> blocks) {}
    record Access(Target target, BlockHitResult hit) {}

    private static final double FACE_INSET = 0.01;
    private final ClientLevel level;
    private final LocalPlayer player;
    private final double reach;
    private final int margin;
    private final Map<Long, List<Target>> byChunk = new HashMap<>();
    private final List<BlockPos> blocks = new ArrayList<>();

    ContainerRoute(ClientLevel level, LocalPlayer player, List<ContainerLookup.Found> expected) {
        this.level = level;
        this.player = player;
        this.reach = player.blockInteractionRange();
        this.margin = (int) Math.ceil(reach + 0.5);
        for (var found : expected) {
            var target = target(level, found);
            if (target == null) continue;
            blocks.addAll(target.blocks());
            // Index both halves in each potentially relevant chunk, without duplicating a target there.
            int left = target.blocks().stream().mapToInt(BlockPos::getX).min().orElseThrow();
            int right = target.blocks().stream().mapToInt(BlockPos::getX).max().orElseThrow();
            int front = target.blocks().stream().mapToInt(BlockPos::getZ).min().orElseThrow();
            int back = target.blocks().stream().mapToInt(BlockPos::getZ).max().orElseThrow();
            for (int cx = (left - margin) >> 4; cx <= (right + margin) >> 4; cx++) {
                for (int cz = (front - margin) >> 4; cz <= (back + margin) >> 4; cz++) {
                    byChunk.computeIfAbsent(chunkKey(cx, cz), ignored -> new ArrayList<>()).add(target);
                }
            }
        }
    }

    private static long chunkKey(int cx, int cz) { return ((long) cx << 32) | (cz & 0xffffffffL); }

    boolean empty() { return blocks.isEmpty(); }

    /** Lower bound for an eight-direction walk, ignoring obstacles and all vertical costs. */
    int estimate(PathPlanner.Node node) {
        int best = Integer.MAX_VALUE;
        for (var block : blocks) {
            int dx = Math.max(0, Math.abs(block.getX() - node.x()) - margin);
            int dz = Math.max(0, Math.abs(block.getZ() - node.z()) - margin);
            best = Math.min(best, 10 * Math.max(dx, dz) + 4 * Math.min(dx, dz));
            if (best == 0) break;
        }
        return best;
    }

    Access access(Vec3 eye) {
        var pos = BlockPos.containing(eye);
        var candidates = byChunk.get(chunkKey(pos.getX() >> 4, pos.getZ() >> 4));
        if (candidates == null) return null;
        Access best = null;
        double distance = Double.MAX_VALUE;
        for (var candidate : candidates) {
            var hit = hit(level, player, eye, reach, candidate);
            if (hit == null) continue;
            double d = eye.distanceToSqr(hit.getLocation());
            if (d < distance) {
                distance = d;
                best = new Access(candidate, hit);
            }
        }
        return best;
    }

    static Target target(ClientLevel level, ContainerLookup.Found expected) {
        if (expected == null) return null;
        var key = expected.key();
        var canonical = new BlockPos(key.x(), key.y(), key.z());
        var found = ContainerLookup.at(level, canonical);
        if (!expected.equals(found)) return null;
        var halves = found.other() == null ? List.of(canonical) : List.of(canonical, found.other());
        if (found.kind() == ContainerLookup.Kind.CHEST || found.kind() == ContainerLookup.Kind.DOUBLE_CHEST) {
            for (var half : halves) if (ChestBlock.isChestBlockedAt(level, half)) return null;
        }
        return new Target(key, halves);
    }

    static BlockHitResult hit(ClientLevel level, LocalPlayer player, Vec3 eye, double reach, Target target) {
        for (var pos : target.blocks()) {
            if (!level.isLoaded(pos) || eye.distanceToSqr(Vec3.atCenterOf(pos)) > (reach + 0.87) * (reach + 0.87)) continue;
            var shape = level.getBlockState(pos).getShape(level, pos);
            if (shape.isEmpty()) continue;
            var box = shape.bounds();
            // Try the center first, then the centers of the faces (just inside the outline).
            var center = box.getCenter();
            var points = new Vec3[] {center,
                    new Vec3(box.minX + FACE_INSET, center.y, center.z), new Vec3(box.maxX - FACE_INSET, center.y, center.z),
                    new Vec3(center.x, box.minY + FACE_INSET, center.z), new Vec3(center.x, box.maxY - FACE_INSET, center.z),
                    new Vec3(center.x, center.y, box.minZ + FACE_INSET), new Vec3(center.x, center.y, box.maxZ - FACE_INSET)};
            for (var p : points) {
                var aim = p.add(pos.getX(), pos.getY(), pos.getZ());
                var hit = level.clip(new ClipContext(eye, aim, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
                if (hit.getType() == HitResult.Type.BLOCK && target.blocks().contains(hit.getBlockPos())
                        && eye.distanceToSqr(hit.getLocation()) <= reach * reach) return hit;
            }
        }
        return null;
    }
}
