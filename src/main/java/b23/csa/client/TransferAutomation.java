package b23.csa.client;

import b23.csa.storage.CatalogStore;
import b23.csa.storage.ChestKey;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.block.CartographyTableBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.GrindstoneBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.LoomBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.SmithingTableBlock;
import net.minecraft.world.level.block.StonecutterBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Walks the player to warehouse containers, opens them through the normal block interaction, moves an exact
 * number of items into the warehouse output chest and reports progress. Shulker boxes found in source
 * containers are placed nearby, opened, emptied by the requested amount and returned to their container.
 */
public final class TransferAutomation {
    private enum State {
        PREPARE, SELECT,
        WALK_TO_SOURCE, OPEN_SOURCE, TAKE_SOURCE,
        SWAP_BOX, CLOSE, PLACE_BOX, OPEN_BOX, TAKE_BOX,
        BREAK_BOX, PICKUP_BOX, WALK_TO_BOX, PICKUP_WAIT,
        WALK_TO_SOURCE_RETURN, OPEN_SOURCE_RETURN, RETURN_BOX,
        WALK_TO_OUTPUT, OPEN_OUTPUT, PUT_OUTPUT, DONE
    }

    private enum AfterClose { SELECT, PLACE_BOX, BREAK_BOX, TRIP_END }

    private enum SourceMode { NORMAL, BOX }

    private static final int PATH_BUDGET = 8_000;
    private static final int OPEN_TIMEOUT = 60;
    private static final int CLOSE_TIMEOUT = 30;
    private static final int CLICK_SETTLE = 5;
    private static final int WALK_STUCK = 80;

    private static TransferAutomation current;
    private static long nextGeneration;

    private final IntegratedServer server;
    private final ClientLevel level;
    private final CatalogStore catalog;
    private final String region;
    private final String itemId;
    private final String itemName;
    private final int maxStack;
    private final int requested;
    private final CatalogStore.BoundChest output;
    private final long generation;

    private State state = State.PREPARE;
    private int stateTicks;
    private long totalTicks;
    private boolean cancelRequested;
    private String progress = "";
    private BlockPos highlight;

    private int delivered;
    private int tripTaken;
    private int tripCap;
    private int pendingAmount;
    private SourceMode sourceMode = SourceMode.NORMAL;
    private ChestKey sourceKey;
    private final Map<ChestKey, int[]> account = new HashMap<>();

    private List<PathPlanner.Node> path;
    private int pathIndex;
    private int stuckTicks;
    private boolean repathed;

    private BlockPos openPos;
    private int openTries;
    private int menuWait;

    private ClickRun run;

    private BlockPos boxPos;
    private final java.util.Set<BlockPos> triedSpots = new java.util.HashSet<>();
    private int placeAttempts;
    private boolean boxInFlight;
    private int boxOriginSlot = -1;
    private int boxHotbar = -1;
    private int swapStage;
    private int swapTicks;
    private int freeHotbarSlot = -1;
    private int freeMainSlot = -1;
    private int expectedPreexisting;
    private String boxItemId;
    private int boxOriginalCount;
    private String expectedBoxSignature;
    private int returnInvSlot = -1;
    private int returnTargetSlot = -1;
    private int returnStage;

    private TransferAutomation(IntegratedServer server, ClientLevel level, CatalogStore catalog, String region,
                               String itemId, String itemName, int maxStack, int requested,
                               CatalogStore.BoundChest output) {
        this.server = server;
        this.level = level;
        this.catalog = catalog;
        this.region = region;
        this.itemId = itemId;
        this.itemName = itemName;
        this.maxStack = maxStack;
        this.requested = requested;
        this.output = output;
        this.generation = ++nextGeneration;
    }

    /** Starts a transfer; returns a message describing why it could not start, or null on success. */
    public static String start(Minecraft client, CatalogStore catalog, String region, String itemId, int count) {
        if (current != null) return Ui.text("transfer.busy");
        var server = client.getSingleplayerServer();
        var level = client.level;
        var player = client.player;
        if (server == null || server.isPublished() || level == null || player == null || client.gui.overlay() != null
                || player.isSpectator()) {
            return Ui.text("transfer.unavailable");
        }
        if (count <= 0) return Ui.text("transfer.invalid");
        if (itemId == null || itemId.isBlank()) return Ui.text("transfer.unavailable");
        CatalogStore.BoundChest output;
        try {
            output = catalog.outputChest(region).orElse(null);
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read output chest", failure);
            return Ui.text("transfer.unavailable");
        }
        if (output == null) return Ui.text("transfer.no_output");
        ItemStack icon = ItemCatalog.stack(itemId);
        int maxStack = icon == null || !icon.isStackable() ? 1 : icon.getMaxStackSize();
        var automation = new TransferAutomation(server, level, catalog, region, itemId,
                ItemCatalog.displayName(itemId), maxStack, count, output);
        current = automation;
        automation.message(client, Ui.text("transfer.progress_start", automation.itemName,
                position(output.key()), automation.requested), false);
        return null;
    }

    public static boolean isActive() { return current != null; }

    /** Escape while a transfer is running asks it to stop safely; true when a transfer is active. */
    public static boolean requestCancel() {
        var active = current;
        if (active == null) return false;
        active.cancelRequested = true;
        return true;
    }

    public static void tick(Minecraft client) {
        var active = current;
        if (active == null) return;
        try {
            active.step(client);
        } catch (RuntimeException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Transfer automation failed", failure);
            active.fail(client, Ui.text("transfer.reason.failed"));
        }
    }

    public static void render(Minecraft client, LevelExtractor extractor) {
        var active = current;
        if (active == null || client.level != active.level || active.highlight == null) return;
        if (!active.level.isLoaded(active.highlight)) return;
        var pos = active.highlight;
        var box = new AABB(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1.0, pos.getY() + 1.0, pos.getZ() + 1.0);
        var collection = extractor.collectPerFrameMainThreadGizmos();
        try {
            Gizmos.cuboid(box.inflate(0.004), GizmoStyle.stroke(0xFFFFC45C, 2.0f), true).setAlwaysOnTop();
        } finally {
            collection.close();
        }
    }

    // ------------------------------------------------------------------ state machine

    private void step(Minecraft client) {
        totalTicks++;
        if (!stillValid(client)) {
            fail(client, Ui.text("transfer.reason.interrupted"));
            return;
        }
        if (stateTicks > 0 && stateTicks % 50 == 0 && !progress.isEmpty() && state != State.DONE) {
            client.gui.hud.setOverlayMessage(Component.literal(progress), false);
        }
        stateTicks++;
        ScriptedInput input = scriptedInput(client);
        input.release();
        switch (state) {
            case PREPARE -> tickPrepare(client);
            case SELECT -> tickSelect(client);
            case WALK_TO_SOURCE -> tickWalk(client, input, State.OPEN_SOURCE);
            case OPEN_SOURCE -> tickOpen(client, State.TAKE_SOURCE);
            case TAKE_SOURCE -> tickClick(client, MenuPurpose.SOURCE_TAKE);
            case SWAP_BOX -> tickSwapBox(client);
            case CLOSE -> tickClose(client);
            case PLACE_BOX -> tickPlaceBox(client);
            case OPEN_BOX -> tickOpen(client, State.TAKE_BOX);
            case TAKE_BOX -> tickClick(client, MenuPurpose.BOX_TAKE);
            case BREAK_BOX -> tickBreakBox(client);
            case PICKUP_BOX -> tickPickup(client, false);
            case WALK_TO_BOX -> tickWalk(client, input, State.PICKUP_WAIT);
            case PICKUP_WAIT -> tickPickup(client, true);
            case WALK_TO_SOURCE_RETURN -> tickWalk(client, input, State.OPEN_SOURCE_RETURN);
            case OPEN_SOURCE_RETURN -> tickOpen(client, State.RETURN_BOX);
            case RETURN_BOX -> tickReturnBox(client);
            case WALK_TO_OUTPUT -> tickWalk(client, input, State.OPEN_OUTPUT);
            case OPEN_OUTPUT -> tickOpen(client, State.PUT_OUTPUT);
            case PUT_OUTPUT -> tickClick(client, MenuPurpose.OUTPUT_PUT);
            case DONE -> { }
        }
    }

    private enum MenuPurpose { SOURCE_TAKE, BOX_TAKE, OUTPUT_PUT }

    private boolean stillValid(Minecraft client) {
        return client.getSingleplayerServer() == server && !server.isPublished() && client.level == level
                && client.player != null && !client.player.isDeadOrDying() && client.gui.overlay() == null;
    }

    private void enter(State next) {
        state = next;
        stateTicks = 0;
        menuWait = 0;
    }

    private void tickPrepare(Minecraft client) {
        if (stateTicks == 1) {
            TransferSupplyReader.request(client, warehouseChests(), itemId, maxStack,
                    level.dimension().identifier().toString(), output, supply -> {
                        if (current != this || state != State.PREPARE) return;
                        onSupply(client, supply);
                    });
        }
        if (stateTicks > 120 && current == this) fail(client, Ui.text("transfer.reason.failed"));
    }

    private void onSupply(Minecraft client, TransferSupplyReader.Supply supply) {
        if (state != State.PREPARE) return;
        if (supply == null) { fail(client, Ui.text("transfer.reason.failed")); return; }
        if (!supply.outputValid()) { fail(client, Ui.text("transfer.reason.output_missing")); return; }
        int left = requested - delivered;
        if (left <= 0) { enter(State.SELECT); return; }
        long normalTotal = 0;
        long boxTotal = 0;
        for (var source : supply.sources()) {
            normalTotal += source.normalCount();
            boxTotal += source.boxItems();
        }
        if (normalTotal + boxTotal < left) {
            fail(client, Ui.text("transfer.reason.supply", left, normalTotal + boxTotal));
            return;
        }
        if (supply.outputRoom() < left) {
            fail(client, Ui.text("transfer.reason.output_room", left, supply.outputRoom()));
            return;
        }
        var player = client.player;
        var slots = inventorySlots(player);
        int room = TransferPlanner.room(slots, 0, slots.size(), itemId, maxStack);
        int roomSpare = TransferPlanner.roomLeavingEmptySlot(slots, 0, slots.size(), itemId, maxStack);
        int target = Math.min(left, room);
        if (target <= 0) { fail(client, Ui.text("transfer.reason.inventory")); return; }
        if (normalTotal < target) {
            if (player.hasInfiniteMaterials()) { fail(client, Ui.text("transfer.reason.creative_box")); return; }
            target = Math.min(target, roomSpare);
            if (target <= 0) { fail(client, Ui.text("transfer.reason.inventory")); return; }
        }
        tripCap = target;
        account.clear();
        for (var source : supply.sources()) {
            account.put(source.key(), new int[] {source.normalCount(), source.boxItems()});
        }
        enter(State.SELECT);
    }

    private void tickSelect(Minecraft client) {
        if (cancelRequested) {
            if (tripTaken > 0) { walkToOutput(client); return; }
            finish(client, Ui.text("transfer.cancelled", delivered), false);
            return;
        }
        if (tripTaken >= tripCap) { walkToOutput(client); return; }
        int need = Math.min(tripCap - tripTaken, requested - delivered - tripTaken);
        if (need <= 0) { walkToOutput(client); return; }
        var normalSource = nearestSource(client, 0);
        if (normalSource != null) {
            sourceMode = SourceMode.NORMAL;
            sourceKey = normalSource;
            pendingAmount = Math.min(need, account.get(normalSource)[0]);
            walkToContainer(client, normalSource, State.WALK_TO_SOURCE);
            return;
        }
        var boxSource = nearestSource(client, 1);
        if (boxSource != null) {
            if (client.player.hasInfiniteMaterials()) {
                fail(client, Ui.text("transfer.reason.creative_box"));
                return;
            }
            sourceMode = SourceMode.BOX;
            sourceKey = boxSource;
            walkToContainer(client, boxSource, State.WALK_TO_SOURCE);
            return;
        }
        fail(client, Ui.text("transfer.reason.supply", requested - delivered, 0));
    }

    private List<CatalogStore.BoundChest> warehouseChests() {
        try {
            return catalog.warehouseChests(region);
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read warehouse chests", failure);
            return List.of();
        }
    }

    private ChestKey nearestSource(Minecraft client, int index) {
        var p = client.player.position();
        ChestKey best = null;
        double bestDistance = Double.MAX_VALUE;
        for (var entry : account.entrySet()) {
            if (entry.getValue()[index] <= 0) continue;
            if (!entry.getKey().dimension().equals(level.dimension().identifier().toString())) continue;
            double dx = entry.getKey().x() + 0.5 - p.x;
            double dy = entry.getKey().y() + 0.5 - p.y;
            double dz = entry.getKey().z() + 0.5 - p.z;
            double distance = dx * dx + dy * dy + dz * dz;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = entry.getKey();
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ walking

    private void walkToContainer(Minecraft client, ChestKey key, State destination) {
        highlight = new BlockPos(key.x(), key.y(), key.z());
        message(client, destination == State.OPEN_SOURCE
                ? Ui.text("transfer.progress_source", itemName, position(key), delivered, requested)
                : Ui.text("transfer.walk", itemName, position(key)), true);
        path = null;
        pathIndex = 0;
        stuckTicks = 0;
        repathed = false;
        enter(destination);
    }

    private void walkToOutput(Minecraft client) {
        highlight = new BlockPos(output.key().x(), output.key().y(), output.key().z());
        message(client, Ui.text("transfer.progress_output", itemName, position(output.key()), tripTaken), true);
        path = null;
        pathIndex = 0;
        stuckTicks = 0;
        repathed = false;
        enter(State.WALK_TO_OUTPUT);
    }

    private void tickWalk(Minecraft client, ScriptedInput input, State arrival) {
        if (state == State.WALK_TO_SOURCE && cancelRequested) {
            if (tripTaken > 0) { walkToOutput(client); return; }
            finish(client, Ui.text("transfer.cancelled", delivered), false);
            return;
        }
        if (client.gui.screen() != null) { fail(client, Ui.text("transfer.reason.interrupted")); return; }
        var player = client.player;
        var world = new WorldView(level);
        if (path == null) {
            path = buildPath(client, player, world);
            if (path == null) {
                fail(client, Ui.text("transfer.reason.path", position(currentTarget())));
                return;
            }
            pathIndex = 0;
            stuckTicks = 0;
            while (pathIndex < path.size() && reached(player, path.get(pathIndex))) pathIndex++;
            if (pathIndex >= path.size()) { input.release(); arrive(client, arrival); return; }
        }
        while (pathIndex < path.size() && reached(player, path.get(pathIndex))) {
            pathIndex++;
            stuckTicks = 0;
        }
        if (pathIndex >= path.size()) {
            input.release();
            arrive(client, arrival);
            return;
        }
        var target = path.get(pathIndex);
        var p = player.position();
        double tx = target.x() + 0.5;
        double tz = target.z() + 0.5;
        double dx = tx - p.x;
        double dz = tz - p.z;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        player.setYRot(yaw);
        player.setXRot(12.0f);
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        boolean forward = true;
        boolean jump = false;
        if (target.feet() > p.y + 0.05) {
            // Step up: jump against the ledge, then stop pushing forward once above the target block.
            if (player.onGround()) {
                jump = target.feet() > p.y + 0.55;
            } else {
                forward = horizontal > 0.45;
            }
        } else if (!player.onGround() && horizontal < 0.25) {
            forward = false;
        }
        input.drive(forward, jump);
        if (++stuckTicks > WALK_STUCK) {
            if (!repathed) {
                repathed = true;
                path = null;
                stuckTicks = 0;
            } else {
                fail(client, Ui.text("transfer.reason.path", position(currentTarget())));
            }
        }
    }

    private BlockPos currentTarget() {
        if (state == State.WALK_TO_OUTPUT) return new BlockPos(output.key().x(), output.key().y(), output.key().z());
        if (state == State.WALK_TO_BOX && boxPos != null) return boxPos;
        if (sourceKey != null) return new BlockPos(sourceKey.x(), sourceKey.y(), sourceKey.z());
        return new BlockPos(output.key().x(), output.key().y(), output.key().z());
    }

    private void arrive(Minecraft client, State arrival) {
        enter(arrival);
        if (arrival == State.OPEN_SOURCE || arrival == State.OPEN_SOURCE_RETURN) {
            openPos = new BlockPos(sourceKey.x(), sourceKey.y(), sourceKey.z());
        } else if (arrival == State.OPEN_OUTPUT) {
            openPos = new BlockPos(output.key().x(), output.key().y(), output.key().z());
        }
        openTries = 0;
    }

    private List<PathPlanner.Node> buildPath(Minecraft client, LocalPlayer player, WorldView world) {
        var start = startNode(player, world);
        if (start == null) return null;
        if (state == State.WALK_TO_OUTPUT || state == State.WALK_TO_SOURCE || state == State.WALK_TO_SOURCE_RETURN) {
            var key = state == State.WALK_TO_OUTPUT ? output.key() : sourceKey;
            if (key == null) return null;
            var pos = new BlockPos(key.x(), key.y(), key.z());
            var found = ContainerLookup.at(level, pos);
            if (found == null) return null;
            var blocks = new ArrayList<BlockPos>(2);
            blocks.add(new BlockPos(found.key().x(), found.key().y(), found.key().z()));
            if (found.other() != null) blocks.add(found.other());
            int cy = key.y();
            var goal = new java.util.function.Predicate<PathPlanner.Node>() {
                @Override public boolean test(PathPlanner.Node n) { return adjacent(n, blocks) && n.feet() >= cy - 2.0 && n.feet() <= cy + 3.0; }
            };
            int cx = key.x();
            int cz = key.z();
            return PathPlanner.find(world, start, goal,
                    n -> 10 * Math.max(0, Math.abs(n.x() - cx) + Math.abs(n.z() - cz) - 1), PATH_BUDGET);
        }
        if (state == State.WALK_TO_BOX && boxPos != null) {
            var target = boxPos;
            return PathPlanner.find(world, start,
                    n -> n.x() == target.getX() && n.z() == target.getZ(),
                    n -> 10 * (Math.abs(n.x() - target.getX()) + Math.abs(n.z() - target.getZ())), PATH_BUDGET);
        }
        return null;
    }

    private static boolean adjacent(PathPlanner.Node n, List<BlockPos> blocks) {
        for (var b : blocks) {
            if (n.x() == b.getX() && n.z() == b.getZ()) return false;
        }
        for (var b : blocks) {
            if (Math.abs(n.x() - b.getX()) + Math.abs(n.z() - b.getZ()) == 1) return true;
        }
        return false;
    }

    private static PathPlanner.Node startNode(LocalPlayer player, WorldView world) {
        int base = (int) Math.floor(player.getY() * 2.0);
        int bx = Mth.floor(player.getX());
        int bz = Mth.floor(player.getZ());
        PathPlanner.Node best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    int y2 = base + dy;
                    if (!world.standable(bx + dx, y2, bz + dz)) continue;
                    double distance = Math.abs(y2 / 2.0 - player.getY()) + Math.abs(dx) + Math.abs(dz);
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = new PathPlanner.Node(bx + dx, y2, bz + dz);
                    }
                }
            }
        }
        return best;
    }

    private static boolean reached(LocalPlayer player, PathPlanner.Node node) {
        double dx = node.x() + 0.5 - player.getX();
        double dz = node.z() + 0.5 - player.getZ();
        return dx * dx + dz * dz < 0.33 * 0.33 && Math.abs(player.getY() - node.feet()) < 0.5 && player.onGround();
    }

    // ------------------------------------------------------------------ opening menus

    private void tickOpen(Minecraft client, State afterOpen) {
        if (state == State.OPEN_SOURCE && cancelRequested && client.player.containerMenu == client.player.inventoryMenu) {
            if (tripTaken > 0) { walkToOutput(client); return; }
            finish(client, Ui.text("transfer.cancelled", delivered), false);
            return;
        }
        var player = client.player;
        var menu = player.containerMenu;
        if (menu != player.inventoryMenu && containerSize(menu) > 0 && client.gui.screen() != null) {
            openTries = 0;
            if (menuWait > 0) {
                if (--menuWait > 0) return;
                onMenuOpened(client, menu, containerSize(menu), afterOpen);
                return;
            }
            // Let the server's slot contents arrive before planning any click.
            menuWait = 2;
            return;
        }
        if (client.gui.screen() != null && stateTicks > 12) {
            fail(client, Ui.text("transfer.reason.open", position(openPos)));
            return;
        }
        if (stateTicks == 1 || stateTicks == 22 || stateTicks == 44) {
            if (stateTicks == 22 || stateTicks == 44) openTries++;
            if (openPos == null) { fail(client, Ui.text("transfer.reason.open", "?")); return; }
            face(player, openPos);
            client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(openPos), Direction.UP, openPos, false));
        }
        if (stateTicks > OPEN_TIMEOUT && openTries >= 2) {
            fail(client, Ui.text("transfer.reason.open", position(openPos)));
        }
    }

    private void onMenuOpened(Minecraft client, AbstractContainerMenu menu, int containerSize, State afterOpen) {
        if (afterOpen == State.TAKE_SOURCE) {
            if (sourceMode == SourceMode.NORMAL) {
                run = beginRun(client, menu, containerSize, true, pendingAmount);
                if (run == null) return;
                enter(State.TAKE_SOURCE);
            } else {
                swapStage = 0;
                swapTicks = 0;
                enter(State.SWAP_BOX);
            }
        } else if (afterOpen == State.TAKE_BOX) {
            int boxCount = countItem(menu, containerSize, itemId);
            int k = Math.min(Math.min(tripCap - tripTaken, requested - delivered - tripTaken), boxCount);
            if (k <= 0) { fail(client, Ui.text("transfer.reason.box")); return; }
            pendingAmount = k;
            run = beginRun(client, menu, containerSize, true, k);
            if (run == null) return;
            enter(State.TAKE_BOX);
        } else if (afterOpen == State.PUT_OUTPUT) {
            run = beginRun(client, menu, containerSize, false, tripTaken);
            if (run == null) return;
            enter(State.PUT_OUTPUT);
        } else if (afterOpen == State.RETURN_BOX) {
            returnStage = 0;
            returnInvSlot = -1;
            returnTargetSlot = -1;
            enter(State.RETURN_BOX);
        }
    }

    private void tickClose(Minecraft client) {
        var player = client.player;
        if (stateTicks == 1) {
            if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        }
        if (player.containerMenu == player.inventoryMenu && client.gui.screen() == null) {
            onClosed(client);
            return;
        }
        if (stateTicks > CLOSE_TIMEOUT) { fail(client, Ui.text("transfer.reason.interrupted")); }
    }

    private void onClosed(Minecraft client) {
        var player = client.player;
        switch (closeNext) {
            case SELECT -> enter(State.SELECT);
            case PLACE_BOX -> {
                if (boxHotbar >= 0) player.getInventory().setSelectedSlot(boxHotbar);
                triedSpots.clear();
                placeAttempts = 0;
                enter(State.PLACE_BOX);
            }
            case BREAK_BOX -> enter(State.BREAK_BOX);
            case TRIP_END -> {
                if (delivered >= requested) {
                    finish(client, Ui.text("transfer.done", delivered, itemName, position(output.key())), false);
                } else if (cancelRequested) {
                    finish(client, Ui.text("transfer.cancelled", delivered), false);
                } else {
                    enter(State.PREPARE);
                }
            }
        }
    }

    private AfterClose closeNext = AfterClose.SELECT;

    private void closeMenu(Minecraft client, AfterClose next) {
        closeNext = next;
        enter(State.CLOSE);
    }

    // ------------------------------------------------------------------ exact click runs

    private static final class ClickRun {
        final boolean take;
        final int amount;
        final int containerSize;
        final int beforeInventory;
        final int beforeContainer;
        int pickSlot = -1;
        int settle = -1;
        long fingerprint = -1;
        int stallTicks;
        int ticks;

        ClickRun(boolean take, int amount, int containerSize, int beforeInventory, int beforeContainer) {
            this.take = take;
            this.amount = amount;
            this.containerSize = containerSize;
            this.beforeInventory = beforeInventory;
            this.beforeContainer = beforeContainer;
        }
    }

    private ClickRun beginRun(Minecraft client, AbstractContainerMenu menu, int containerSize, boolean take, int amount) {
        if (amount <= 0) { fail(client, Ui.text("transfer.reason.verify")); return null; }
        if (menu.getCarried() != null && !menu.getCarried().isEmpty()) {
            fail(client, Ui.text("transfer.reason.verify"));
            return null;
        }
        var view = readView(menu, containerSize);
        boolean feasible = take ? TransferPlanner.canTake(view, itemId, amount, maxStack)
                : TransferPlanner.canPut(view, itemId, amount, maxStack);
        if (!feasible) {
            fail(client, Ui.text(take ? "transfer.reason.supply_changed" : "transfer.reason.output_room_changed"));
            return null;
        }
        int beforeInventory = TransferPlanner.count(view.slots(), containerSize, containerSize + 36, itemId);
        int beforeContainer = TransferPlanner.count(view.slots(), 0, containerSize, itemId);
        return new ClickRun(take, amount, containerSize, beforeInventory, beforeContainer);
    }

    private void tickClick(Minecraft client, MenuPurpose purpose) {
        var player = client.player;
        var menu = player.containerMenu;
        int containerSize = containerSize(menu);
        if (menu == player.inventoryMenu || containerSize <= 0) {
            fail(client, Ui.text("transfer.reason.interrupted"));
            return;
        }
        if (run == null) { fail(client, Ui.text("transfer.reason.verify")); return; }
        var view = readView(menu, containerSize);
        if (run.settle >= 0) {
            if (--run.settle > 0) return;
            boolean ok = view.cursor().empty() && (run.take
                    ? TransferPlanner.count(view.slots(), containerSize, containerSize + 36, itemId) == run.beforeInventory + run.amount
                    && TransferPlanner.count(view.slots(), 0, containerSize, itemId) == run.beforeContainer - run.amount
                    : TransferPlanner.count(view.slots(), 0, containerSize, itemId) == run.beforeContainer + run.amount
                    && TransferPlanner.count(view.slots(), containerSize, containerSize + 36, itemId) == run.beforeInventory - run.amount);
            if (!ok) { fail(client, Ui.text("transfer.reason.verify")); return; }
            run = null;
            onRunDone(client, purpose, containerSize);
            return;
        }
        long fingerprint = viewFingerprint(view);
        if (fingerprint == run.fingerprint) {
            if (++run.stallTicks > 25) { fail(client, Ui.text("transfer.reason.verify")); return; }
        } else {
            run.fingerprint = fingerprint;
            run.stallTicks = 0;
        }
        if (++run.ticks > 8000) { fail(client, Ui.text("transfer.reason.verify")); return; }
        int inventoryNow = TransferPlanner.count(view.slots(), containerSize, containerSize + 36, itemId);
        int containerNow = TransferPlanner.count(view.slots(), 0, containerSize, itemId);
        int remaining = run.amount - (run.take ? inventoryNow - run.beforeInventory : containerNow - run.beforeContainer);
        var step = run.take
                ? TransferPlanner.nextTake(view, itemId, remaining, maxStack, run.pickSlot)
                : TransferPlanner.nextPut(view, itemId, remaining, maxStack, run.pickSlot);
        if (step.error() != null) {
            fail(client, Ui.text("transfer.reason." + switch (step.error()) {
                case "source" -> "supply_changed";
                case "room", "container_room" -> "room_changed";
                default -> "verify";
            }));
            return;
        }
        if (step.done()) {
            run.settle = CLICK_SETTLE;
            return;
        }
        var click = step.click();
        if (view.cursor().empty() && click.action() == TransferPlanner.Action.PICKUP && click.button() == 0) {
            if (run.take && click.slot() < containerSize) run.pickSlot = click.slot();
            if (!run.take && click.slot() >= containerSize) run.pickSlot = click.slot();
        }
        applyClick(client, menu, click);
    }

    private void onRunDone(Minecraft client, MenuPurpose purpose, int containerSize) {
        if (purpose == MenuPurpose.SOURCE_TAKE) {
            var entry = account.get(sourceKey);
            if (entry != null) entry[0] = Math.max(0, entry[0] - pendingAmount);
            tripTaken += pendingAmount;
            closeMenu(client, AfterClose.SELECT);
        } else if (purpose == MenuPurpose.BOX_TAKE) {
            var entry = account.get(sourceKey);
            if (entry != null) entry[1] = Math.max(0, entry[1] - pendingAmount);
            tripTaken += pendingAmount;
            expectedBoxSignature = boxSignatureOfMenu(boxItemId, client.player.containerMenu, containerSize);
            expectedPreexisting = countBoxInInventory(client.player, expectedBoxSignature);
            closeMenu(client, AfterClose.BREAK_BOX);
        } else {
            delivered += tripTaken;
            tripTaken = 0;
            closeMenu(client, AfterClose.TRIP_END);
        }
    }

    private void applyClick(Minecraft client, AbstractContainerMenu menu, TransferPlanner.Click click) {
        ContainerInput input = click.action() == TransferPlanner.Action.QUICK_MOVE
                ? ContainerInput.QUICK_MOVE : ContainerInput.PICKUP;
        client.gameMode.handleContainerInput(menu.containerId, click.slot(), click.button(), input, client.player);
    }

    private void applySwap(Minecraft client, AbstractContainerMenu menu, int slot, int hotbar) {
        client.gameMode.handleContainerInput(menu.containerId, slot, hotbar, ContainerInput.SWAP, client.player);
    }

    // ------------------------------------------------------------------ shulker box handling

    private ItemStack boxStackBefore;

    private void tickSwapBox(Minecraft client) {
        var player = client.player;
        var menu = player.containerMenu;
        int containerSize = containerSize(menu);
        if (menu == player.inventoryMenu || containerSize <= 0) {
            fail(client, Ui.text("transfer.reason.interrupted"));
            return;
        }
        swapTicks++;
        if (swapStage == 0) {
            int boxSlot = -1;
            for (int i = 0; i < containerSize; i++) {
                var stack = menu.slots.get(i).getItem();
                if (TransferSupplyReader.isShulker(stack) && TransferSupplyReader.contentCount(stack, itemId) > 0) {
                    boxSlot = i;
                    break;
                }
            }
            if (boxSlot < 0) { fail(client, Ui.text("transfer.reason.supply_changed")); return; }
            boxStackBefore = menu.slots.get(boxSlot).getItem().copy();
            boxItemId = TransferSupplyReader.itemId(boxStackBefore);
            boxOriginalCount = TransferSupplyReader.contentCount(boxStackBefore, itemId);
            boxOriginSlot = boxSlot;
            int hotbar = -1;
            for (int h = 0; h < 9; h++) {
                if (menu.slots.get(containerSize + 27 + h).getItem().isEmpty()) { hotbar = h; break; }
            }
            if (hotbar >= 0) { startSwap(client, menu, hotbar); return; }
            // No empty hotbar slot: shift-click fills the hotbar first, so move one hotbar stack into an
            // empty main inventory slot (the trip capacity reserved one empty slot for the box).
            int mainEmpty = -1;
            for (int i = 0; i < 27; i++) {
                if (menu.slots.get(containerSize + i).getItem().isEmpty()) { mainEmpty = i; break; }
            }
            int selected = player.getInventory().getSelectedSlot();
            int toFree = -1;
            for (int h = 8; h >= 0; h--) {
                if (h != selected && !menu.slots.get(containerSize + 27 + h).getItem().isEmpty()) { toFree = h; break; }
            }
            if (toFree < 0) {
                for (int h = 0; h < 9; h++) {
                    if (!menu.slots.get(containerSize + 27 + h).getItem().isEmpty()) { toFree = h; break; }
                }
            }
            if (mainEmpty < 0 || toFree < 0) { fail(client, Ui.text("transfer.reason.hotbar")); return; }
            freeHotbarSlot = toFree;
            freeMainSlot = mainEmpty;
            client.gameMode.handleContainerInput(menu.containerId, containerSize + 27 + toFree, 0,
                    ContainerInput.PICKUP, player);
            swapStage = 1;
            swapTicks = 0;
            return;
        }
        if (swapStage == 1) {
            if (swapTicks < 2) return;
            if (menu.getCarried().isEmpty()) { fail(client, Ui.text("transfer.reason.box")); return; }
            client.gameMode.handleContainerInput(menu.containerId, containerSize + freeMainSlot, 0,
                    ContainerInput.PICKUP, player);
            swapStage = 2;
            swapTicks = 0;
            return;
        }
        if (swapStage == 2) {
            if (swapTicks < 3) return;
            if (!menu.getCarried().isEmpty()
                    || !menu.slots.get(containerSize + 27 + freeHotbarSlot).getItem().isEmpty()) {
                if (swapTicks > 15) fail(client, Ui.text("transfer.reason.hotbar"));
                return;
            }
            startSwap(client, menu, freeHotbarSlot);
            return;
        }
        if (swapStage == 3) {
            if (swapTicks < 4) return;
            var moved = menu.slots.get(containerSize + 27 + boxHotbar).getItem();
            if (!TransferSupplyReader.signature(moved).equals(TransferSupplyReader.signature(boxStackBefore))) {
                if (swapTicks > 12) fail(client, Ui.text("transfer.reason.box"));
                return;
            }
            message(client, Ui.text("transfer.progress_box", position(sourceKey), itemName), true);
            closeMenu(client, AfterClose.PLACE_BOX);
        }
    }

    private void startSwap(Minecraft client, AbstractContainerMenu menu, int hotbar) {
        boxHotbar = hotbar;
        boxInFlight = true;
        applySwap(client, menu, boxOriginSlot, hotbar);
        swapStage = 3;
        swapTicks = 0;
    }

    private void tickPlaceBox(Minecraft client) {
        var player = client.player;
        var inventory = player.getInventory();
        if (client.gui.screen() != null) {
            // The support block opened a screen (workstation etc.) instead of letting the box be placed.
            client.gui.setScreen(null);
            placeFailed(client);
            return;
        }
        if (boxPos == null) {
            var selected = inventory.getSelectedItem();
            if (!TransferSupplyReader.isShulker(selected)
                    || TransferSupplyReader.contentCount(selected, itemId) != boxOriginalCount) {
                fail(client, Ui.text("transfer.reason.place"));
                return;
            }
            var spot = findPlaceSpot(player);
            if (spot == null) { fail(client, Ui.text("transfer.reason.place")); return; }
            boxPos = spot;
            face(player, spot);
            var support = spot.below();
            client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, new BlockHitResult(
                    new Vec3(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5), Direction.UP, support, false));
            return;
        }
        if (stateTicks < 3) return;
        if (level.getBlockState(boxPos).getBlock() instanceof ShulkerBoxBlock) {
            enter(State.OPEN_BOX);
            openPos = boxPos;
            openTries = 0;
            return;
        }
        if (stateTicks > 12) placeFailed(client);
    }

    private void placeFailed(Minecraft client) {
        if (boxPos != null) triedSpots.add(boxPos);
        boxPos = null;
        placeAttempts++;
        if (placeAttempts >= 4) { fail(client, Ui.text("transfer.reason.place")); return; }
        stateTicks = 0;
    }

    private BlockPos findPlaceSpot(LocalPlayer player) {
        var eye = player.getEyePosition();
        var origin = player.blockPosition();
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dy = -1; dy <= 2; dy++) {
                    var pos = origin.offset(dx, dy, dz);
                    if (!level.isLoaded(pos)) continue;
                    if (pos.equals(origin) || pos.equals(origin.above())) continue;
                    if (triedSpots.contains(pos)) continue;
                    if (!level.getBlockState(pos).isAir() || !level.getBlockState(pos.above()).isAir()) continue;
                    if (!level.getFluidState(pos).isEmpty()) continue;
                    var support = pos.below();
                    var supportState = level.getBlockState(support);
                    if (!supportState.isFaceSturdy(level, support, Direction.UP)) continue;
                    if (supportState.hasBlockEntity()) continue;
                    var supportBlock = supportState.getBlock();
                    if (supportBlock instanceof ChestBlock || supportBlock instanceof BarrelBlock
                            || supportBlock instanceof ShulkerBoxBlock || supportBlock instanceof CraftingTableBlock
                            || supportBlock instanceof AnvilBlock || supportBlock instanceof GrindstoneBlock
                            || supportBlock instanceof StonecutterBlock || supportBlock instanceof LoomBlock
                            || supportBlock instanceof CartographyTableBlock
                            || supportBlock instanceof SmithingTableBlock || supportBlock instanceof NoteBlock
                            || supportBlock instanceof LeverBlock || supportBlock instanceof ButtonBlock
                            || supportBlock instanceof DoorBlock || supportBlock instanceof TrapDoorBlock
                            || supportBlock instanceof FenceGateBlock || supportBlock instanceof CakeBlock
                            || supportBlock instanceof FlowerPotBlock || supportBlock instanceof ComposterBlock
                            || supportBlock instanceof BellBlock || supportBlock instanceof RespawnAnchorBlock
                            || supportBlock instanceof BedBlock || supportBlock instanceof SignBlock) continue;
                    double distance = eye.distanceTo(Vec3.atCenterOf(pos));
                    if (distance > 3.6 || distance >= bestDistance) continue;
                    bestDistance = distance;
                    best = pos;
                }
            }
        }
        return best;
    }

    private void tickBreakBox(Minecraft client) {
        var player = client.player;
        if (boxPos == null) { fail(client, Ui.text("transfer.reason.break")); return; }
        if (!(level.getBlockState(boxPos).getBlock() instanceof ShulkerBoxBlock)) {
            stopDestroy(client);
            enter(State.PICKUP_BOX);
            return;
        }
        if (stateTicks == 1) {
            face(player, boxPos);
            client.gameMode.startDestroyBlock(boxPos, Direction.UP);
            return;
        }
        // continueDestroyBlock also returns true while the break delay is counting down, so the block state
        // decides when the shulker box is really gone.
        client.gameMode.continueDestroyBlock(boxPos, Direction.UP);
        if (!(level.getBlockState(boxPos).getBlock() instanceof ShulkerBoxBlock)) {
            stopDestroy(client);
            enter(State.PICKUP_BOX);
            return;
        }
        if (stateTicks > 240) { fail(client, Ui.text("transfer.reason.break")); }
    }

    private void tickPickup(Minecraft client, boolean afterWalk) {
        if (countBoxInInventory(client.player, expectedBoxSignature) > expectedPreexisting) {
            boxPos = null;
            var key = sourceKey;
            highlight = new BlockPos(key.x(), key.y(), key.z());
            message(client, Ui.text("transfer.progress_return", itemName, position(key)), true);
            path = null;
            pathIndex = 0;
            stuckTicks = 0;
            repathed = false;
            enter(State.WALK_TO_SOURCE_RETURN);
            return;
        }
        if (!afterWalk) {
            if (stateTicks >= 12) {
                path = null;
                pathIndex = 0;
                stuckTicks = 0;
                repathed = false;
                enter(State.WALK_TO_BOX);
            }
            return;
        }
        if (stateTicks > 80) fail(client, Ui.text("transfer.reason.pickup"));
    }

    private static int countBoxInInventory(LocalPlayer player, String signature) {
        var inventory = player.getInventory();
        int count = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (signature.equals(TransferSupplyReader.signature(inventory.getItem(i)))) count++;
        }
        return count;
    }

    private void tickReturnBox(Minecraft client) {
        var player = client.player;
        var menu = player.containerMenu;
        int containerSize = containerSize(menu);
        if (menu == player.inventoryMenu || containerSize <= 0) {
            fail(client, Ui.text("transfer.reason.interrupted"));
            return;
        }
        var carried = menu.getCarried();
        if (returnStage == 0) {
            if (carried != null && !carried.isEmpty()) { fail(client, Ui.text("transfer.reason.verify")); return; }
            int slot = -1;
            for (int i = containerSize; i < containerSize + 36 && i < menu.slots.size(); i++) {
                if (expectedBoxSignature.equals(TransferSupplyReader.signature(menu.slots.get(i).getItem()))) {
                    slot = i;
                    break;
                }
            }
            if (slot < 0) { fail(client, Ui.text("transfer.reason.box")); return; }
            returnInvSlot = slot;
            client.gameMode.handleContainerInput(menu.containerId, slot, 0, ContainerInput.PICKUP, player);
            returnStage = 1;
            return;
        }
        if (returnStage == 1) {
            if (stateTicks < 2) return;
            if (!expectedBoxSignature.equals(TransferSupplyReader.signature(carried))) {
                fail(client, Ui.text("transfer.reason.verify"));
                return;
            }
            int target = -1;
            if (boxOriginSlot >= 0 && boxOriginSlot < containerSize
                    && menu.slots.get(boxOriginSlot).getItem().isEmpty()) {
                target = boxOriginSlot;
            } else {
                for (int i = 0; i < containerSize; i++) {
                    if (menu.slots.get(i).getItem().isEmpty()) { target = i; break; }
                }
            }
            if (target < 0) {
                client.gameMode.handleContainerInput(menu.containerId, returnInvSlot, 0, ContainerInput.PICKUP, player);
                fail(client, Ui.text("transfer.reason.room_changed"));
                return;
            }
            returnTargetSlot = target;
            client.gameMode.handleContainerInput(menu.containerId, target, 0, ContainerInput.PICKUP, player);
            returnStage = 2;
            return;
        }
        if (stateTicks < 4) return;
        if (!carried.isEmpty()) {
            if (stateTicks > 20) fail(client, Ui.text("transfer.reason.verify"));
            return;
        }
        var placed = menu.slots.get(returnTargetSlot).getItem();
        if (!expectedBoxSignature.equals(TransferSupplyReader.signature(placed))) {
            fail(client, Ui.text("transfer.reason.verify"));
            return;
        }
        boxInFlight = false;
        closeMenu(client, AfterClose.SELECT);
    }

    // ------------------------------------------------------------------ menu helpers

    private static int containerSize(AbstractContainerMenu menu) {
        if (menu instanceof ChestMenu chest) return chest.getRowCount() * 9;
        if (menu instanceof ShulkerBoxMenu) return 27;
        return 0;
    }

    private static TransferPlanner.View readView(AbstractContainerMenu menu, int containerSize) {
        var slots = new ArrayList<TransferPlanner.Stack>(containerSize + 36);
        for (int i = 0; i < containerSize + 36; i++) {
            if (i >= menu.slots.size()) { slots.add(TransferPlanner.Stack.EMPTY); continue; }
            slots.add(plannerStack(menu.slots.get(i).getItem()));
        }
        var carried = menu.getCarried();
        var cursor = carried == null || carried.isEmpty() ? TransferPlanner.Stack.EMPTY : plannerStack(carried);
        return new TransferPlanner.View(List.copyOf(slots), cursor, containerSize);
    }

    /**
     * Planner identity of a stack: the plain item id, or the item id with a marker suffix when the stack carries
     * extra components, so modified stacks (renamed, enchanted, custom stack size) are never treated as the item.
     */
    private static TransferPlanner.Stack plannerStack(ItemStack stack) {
        String id = TransferSupplyReader.itemId(stack);
        if (id == null) return TransferPlanner.Stack.EMPTY;
        return new TransferPlanner.Stack(TransferSupplyReader.plain(stack) ? id : id + "#component", stack.getCount());
    }

    private static long viewFingerprint(TransferPlanner.View view) {
        long hash = 1125899906842597L;
        for (var stack : view.slots()) {
            hash = hash * 31 + (stack.id() == null ? 0 : stack.id().hashCode());
            hash = hash * 31 + stack.count();
        }
        hash = hash * 31 + (view.cursor().id() == null ? 0 : view.cursor().id().hashCode());
        hash = hash * 31 + view.cursor().count();
        return hash;
    }

    private static String boxSignatureOfMenu(String boxItemId, AbstractContainerMenu menu, int containerSize) {
        var map = new java.util.TreeMap<String, Integer>();
        for (int i = 0; i < containerSize && i < menu.slots.size(); i++) {
            ItemStack stack = menu.slots.get(i).getItem();
            if (stack.isEmpty()) continue;
            String id = TransferSupplyReader.itemId(stack);
            if (id != null) map.merge(id, stack.getCount(), Integer::sum);
        }
        return TransferSupplyReader.shulkerSignature(boxItemId, map);
    }

    private static int countItem(AbstractContainerMenu menu, int containerSize, String item) {
        int total = 0;
        for (int i = 0; i < containerSize && i < menu.slots.size(); i++) {
            ItemStack stack = menu.slots.get(i).getItem();
            if (!stack.isEmpty() && item.equals(TransferSupplyReader.itemId(stack))
                    && TransferSupplyReader.plain(stack)) total += stack.getCount();
        }
        return total;
    }

    /** Inventory in vanilla menu order: 27 main inventory slots first, then the 9 hotbar slots. */
    private static List<TransferPlanner.Stack> inventorySlots(LocalPlayer player) {
        var inventory = player.getInventory();
        var list = new ArrayList<TransferPlanner.Stack>(36);
        for (int i = 9; i < 36; i++) list.add(inventoryStack(inventory.getItem(i)));
        for (int i = 0; i < 9; i++) list.add(inventoryStack(inventory.getItem(i)));
        return list;
    }

    private static TransferPlanner.Stack inventoryStack(ItemStack stack) {
        return plannerStack(stack);
    }

    private static void stopDestroy(Minecraft client) {
        if (client.gameMode != null && client.gameMode.isDestroying()) client.gameMode.stopDestroyBlock();
    }

    private static void face(LocalPlayer player, BlockPos pos) {
        var eye = player.getEyePosition();
        double dx = pos.getX() + 0.5 - eye.x;
        double dy = pos.getY() + 0.5 - eye.y;
        double dz = pos.getZ() + 0.5 - eye.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        player.setXRot((float) Math.toDegrees(-Math.atan2(dy, horizontal)));
    }

    private static ScriptedInput scriptedInput(Minecraft client) {
        var player = client.player;
        if (!(player.input instanceof ScriptedInput)) player.input = new ScriptedInput(player.input);
        return (ScriptedInput) player.input;
    }

    private void message(Minecraft client, String text, boolean record) {
        if (record) progress = text;
        client.gui.hud.setOverlayMessage(Component.literal(text), false);
    }

    private void fail(Minecraft client, String reason) {
        String text = tripTaken > 0 ? Ui.text("transfer.failed_carry", reason, delivered, tripTaken)
                : Ui.text("transfer.failed", reason, delivered);
        if (boxInFlight) text = text + Ui.text("transfer.box_note");
        finish(client, text, true);
    }

    private void finish(Minecraft client, String text, boolean error) {
        var player = client.player;
        if (player != null) {
            if (player.input instanceof ScriptedInput scripted) scripted.release();
            if (player.containerMenu != null && player.containerMenu != player.inventoryMenu) {
                player.closeContainer();
            }
            stopDestroy(client);
        }
        client.gui.hud.setOverlayMessage(Component.literal(text), false);
        System.getLogger("B23-CSA").log(error ? System.Logger.Level.WARNING : System.Logger.Level.INFO,
                "Transfer " + (error ? "stopped" : "complete") + ": " + text);
        highlight = null;
        if (current == this) current = null;
        state = State.DONE;
    }

    private static String position(ChestKey key) {
        return "(" + key.x() + ", " + key.y() + ", " + key.z() + ")";
    }

    private static String position(BlockPos pos) {
        return pos == null ? "?" : "(" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")";
    }

    /** Client-side navigation view over the loaded world. */
    static final class WorldView implements PathPlanner.World {
        private final ClientLevel level;
        private final Map<Long, Boolean> standable = new HashMap<>();
        private final Map<Long, Boolean> headroom = new HashMap<>();

        WorldView(ClientLevel level) { this.level = level; }

        @Override public boolean standable(int x, int y2, int z) {
            long key = key(x, y2, z);
            Boolean cached = standable.get(key);
            if (cached != null) return cached;
            boolean result = computeStandable(x, y2, z);
            standable.put(key, result);
            return result;
        }

        @Override public boolean headroom(int x, int y2, int z) {
            long key = key(x, y2, z);
            Boolean cached = headroom.get(key);
            if (cached != null) return cached;
            boolean result = computeHeadroom(x, y2, z);
            headroom.put(key, result);
            return result;
        }

        private boolean computeStandable(int x, int y2, int z) {
            double feet = y2 / 2.0;
            int base = (int) Math.floor(feet + 1.0e-4);
            if (!level.isLoaded(new BlockPos(x, base, z))) return false;
            // Find a collision surface close to the node height, so carpets, snow layers and other
            // non half-block floors can still be walked on.
            double surface = Double.NaN;
            double bestDiff = 0.26;
            for (int by = base - 1; by <= base; by++) {
                var cell = new BlockPos(x, by, z);
                if (!level.isLoaded(cell)) continue;
                var shape = level.getBlockState(cell).getCollisionShape(level, cell);
                if (shape.isEmpty()) continue;
                double top = by + shape.max(Direction.Axis.Y);
                double diff = Math.abs(top - feet);
                if (diff <= bestDiff) {
                    bestDiff = diff;
                    surface = top;
                }
            }
            if (Double.isNaN(surface)) return false;
            if (!level.noCollision(new AABB(x + 0.2, surface, z + 0.2, x + 0.8, surface + 1.8, z + 0.8))) return false;
            int cellBase = (int) Math.floor(surface + 1.0e-4);
            for (int dy = 0; dy <= 1; dy++) {
                var cell = new BlockPos(x, cellBase + dy, z);
                if (!level.getFluidState(cell).isEmpty()) return false;
                BlockState state = level.getBlockState(cell);
                if (state.getBlock() instanceof FireBlock || state.getBlock() instanceof CactusBlock
                        || state.getBlock() instanceof SweetBerryBushBlock
                        || state.getBlock() instanceof PowderSnowBlock) return false;
            }
            return true;
        }

        private boolean computeHeadroom(int x, int y2, int z) {
            double feet = y2 / 2.0;
            return level.noCollision(new AABB(x + 0.2, feet + 1.8, z + 0.2, x + 0.8, feet + 3.2, z + 0.8));
        }

        @Override public boolean clearPath(int x, int y2From, int y2To, int z) {
            double low = Math.min(y2From, y2To) / 2.0;
            double high = Math.max(y2From, y2To) / 2.0;
            return level.noCollision(new AABB(x + 0.2, low, z + 0.2, x + 0.8, high + 1.8, z + 0.8));
        }

        private static long key(int x, int y2, int z) {
            return ((long) x << 42) ^ ((long) y2 << 21) ^ (z & 0x1fffffL);
        }
    }
}
