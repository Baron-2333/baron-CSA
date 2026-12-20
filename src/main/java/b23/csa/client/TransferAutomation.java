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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Walks the player to warehouse containers, opens them through the normal block interaction, moves an exact
 * number of loose items into the warehouse output chest and reports progress. Shulker contents are never moved.
 */
public final class TransferAutomation {
    private enum State {
        PREPARE, SELECT, WALK_TO_SOURCE, OPEN_SOURCE, TAKE_SOURCE, CLOSE,
        WALK_TO_OUTPUT, OPEN_OUTPUT, PUT_OUTPUT, DONE
    }

    private enum AfterClose { SELECT, TRIP_END }

    private static final int PATH_BUDGET = 32_000;
    private static final int PATH_SLICE = 64;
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

    private List<WarehouseOrder.Line> order = List.of();
    private int orderIndex;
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
    private ChestKey sourceKey;
    private final Map<ChestKey, Integer> account = new HashMap<>();
    private final Map<ChestKey, ContainerLookup.Found> sourceTargets = new HashMap<>();
    private ContainerLookup.Found outputTarget;

    private final java.util.Set<ChestKey> unavailableSources = new java.util.HashSet<>();
    private final java.util.Set<WalkEdge> blockedEdges = new java.util.HashSet<>();
    private record WalkEdge(PathPlanner.Node from, PathPlanner.Node to) {}
    private PathPlanner.Search pathSearch;
    private ContainerRoute route;
    private List<PathPlanner.Node> path;
    private int pathIndex;
    private int stuckTicks;
    private int repaths;
    private double bestWalkDistance;

    private BlockPos openPos;
    private int openTries;
    private int openRepaths;
    private final java.util.Set<BlockPos> failedOpenStands = new java.util.HashSet<>();
    private int menuWait;

    private ClickRun run;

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

    /** Starts an ordered batch; each line completes before the next uses the existing mover. */
    static String startOrder(Minecraft client, CatalogStore catalog, String region, CatalogStore.BoundChest expectedOutput,
                             List<WarehouseOrder.Line> order) {
        if (current != null) return Ui.text("transfer.busy");
        var server = client.getSingleplayerServer();
        var level = client.level;
        var player = client.player;
        if (server == null || server.isPublished() || level == null || player == null || client.gui.overlay() != null
                || player.isSpectator()) return Ui.text("transfer.unavailable");
        if (order.isEmpty() || order.stream().anyMatch(line -> line.count() <= 0 || line.item().isBlank())) {
            return Ui.text("transfer.invalid");
        }
        CatalogStore.BoundChest output;
        try {
            output = catalog.outputChest(region).orElse(null);
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read output chest", failure);
            return Ui.text("transfer.unavailable");
        }
        if (output == null || !output.equals(expectedOutput)) return Ui.text("order.set_output");
        startLine(client, server, level, catalog, region, output, List.copyOf(order), 0);
        return null;
    }

    private static void startLine(Minecraft client, IntegratedServer server, ClientLevel level, CatalogStore catalog,
                                  String region, CatalogStore.BoundChest output, List<WarehouseOrder.Line> order, int index) {
        var line = order.get(index);
        String itemId = line.item();
        ItemStack icon = ItemCatalog.stack(itemId);
        int maxStack = icon == null || !icon.isStackable() ? 1 : icon.getMaxStackSize();
        var automation = new TransferAutomation(server, level, catalog, region, itemId,
                ItemCatalog.displayName(itemId), maxStack, line.count(), output);
        automation.order = order;
        automation.orderIndex = index;
        current = automation;
        automation.message(client, Ui.text("transfer.progress_start", automation.itemName,
                position(output.key()), automation.requested), false);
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
        input.drive(false, false);
        switch (state) {
            case PREPARE -> tickPrepare(client);
            case SELECT -> tickSelect(client);
            case WALK_TO_SOURCE -> tickWalk(client, input, State.OPEN_SOURCE);
            case OPEN_SOURCE -> tickOpen(client, State.TAKE_SOURCE);
            case TAKE_SOURCE -> tickClick(client, MenuPurpose.SOURCE_TAKE);
            case CLOSE -> tickClose(client);
            case WALK_TO_OUTPUT -> tickWalk(client, input, State.OPEN_OUTPUT);
            case OPEN_OUTPUT -> tickOpen(client, State.PUT_OUTPUT);
            case PUT_OUTPUT -> tickClick(client, MenuPurpose.OUTPUT_PUT);
            case DONE -> { }
        }
    }

    private enum MenuPurpose { SOURCE_TAKE, OUTPUT_PUT }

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
        if (supply.outputTarget() == null) { fail(client, Ui.text("transfer.reason.output_missing")); return; }
        int left = requested - delivered;
        if (left <= 0) { enter(State.SELECT); return; }
        long looseTotal = supply.sources().stream().mapToLong(TransferSupplyReader.SourceSupply::looseCount).sum();
        if (looseTotal < left) {
            fail(client, Ui.text("transfer.reason.supply", left, looseTotal));
            return;
        }
        if (supply.outputRoom() < left) {
            fail(client, Ui.text("transfer.reason.output_room", left, supply.outputRoom()));
            return;
        }
        var slots = inventorySlots(client.player);
        int room = TransferPlanner.room(slots, 0, slots.size(), itemId, maxStack);
        int target = Math.min(left, room);
        if (target <= 0) { fail(client, Ui.text("transfer.reason.inventory")); return; }
        tripCap = target;
        outputTarget = supply.outputTarget();
        account.clear();
        sourceTargets.clear();
        unavailableSources.clear();
        for (var source : supply.sources()) {
            sourceTargets.put(source.target().key(), source.target());
            account.put(source.target().key(), source.looseCount());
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
        if (!availableSources().isEmpty()) {
            beginSourceWalk();
            return;
        }
        if (tripTaken > 0) { walkToOutput(client); return; }
        fail(client, unavailableSources.isEmpty() ? Ui.text("transfer.reason.supply", requested - delivered, 0)
                : Ui.text("transfer.reason.no_source_path"));
    }

    private void beginSourceWalk() {
        sourceKey = null;
        highlight = null;
        resetApproach();
        enter(State.WALK_TO_SOURCE);
    }

    private List<CatalogStore.BoundChest> warehouseChests() {
        try {
            return catalog.warehouseChests(region);
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read warehouse chests", failure);
            return List.of();
        }
    }

    private List<ChestKey> availableSources() {
        return account.entrySet().stream().filter(e -> e.getValue() > 0 && !unavailableSources.contains(e.getKey()))
                .map(Map.Entry::getKey).sorted(java.util.Comparator.comparingInt(ChestKey::x)
                        .thenComparingInt(ChestKey::y).thenComparingInt(ChestKey::z)).toList();
    }

    // ------------------------------------------------------------------ walking

    private void resetApproach() {
        resetPath();
        openRepaths = 0;
        failedOpenStands.clear();
    }

    private void resetPath() {
        route = null;
        pathSearch = null;
        path = null;
        pathIndex = 0;
        resetWalkProgress();
        repaths = 0;
        blockedEdges.clear();
    }

    private void resetWalkProgress() {
        stuckTicks = 0;
        bestWalkDistance = Double.POSITIVE_INFINITY;
    }

    private void walkToOutput(Minecraft client) {
        highlight = new BlockPos(output.key().x(), output.key().y(), output.key().z());
        message(client, Ui.text("transfer.progress_output", itemName, position(output.key()), tripTaken), true);
        resetApproach();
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
        if (route == null && !initRoute(player)) {
            walkFailed(client);
            return;
        }
        if (!failedOpenStands.contains(player.blockPosition())) {
            var access = route.access(player.getEyePosition());
            if (access != null) {
                input.drive(false, false);
                arrive(client, arrival, access.target().key(), access.hit().getBlockPos());
                return;
            }
        }
        if (path == null) {
            if (pathSearch == null) {
                if (!player.onGround() && stateTicks < 30) return;
                pathSearch = buildSearch(player);
                if (pathSearch == null) { walkFailed(client); return; }
            }
            if (!pathSearch.advance(PATH_SLICE)) return;
            path = pathSearch.result();
            boolean limit = pathSearch.limitReached();
            pathSearch = null;
            if (limit) {
                // An individual retry is not evidence that the other candidates cannot be used.
                if (state == State.WALK_TO_SOURCE && sourceKey != null) walkFailed(client);
                else fail(client, Ui.text("transfer.reason.path_limit"));
                return;
            }
            if (path == null) { walkFailed(client); return; }
            pathIndex = 0;
            resetWalkProgress();
            if (route != null && state == State.WALK_TO_SOURCE) {
                var goal = path.getLast();
                var access = route.access(nodeEye(player, goal, new WorldView(level, blockedEdges)));
                if (access != null) {
                    highlight = access.hit().getBlockPos();
                    message(client, Ui.text("transfer.walk", itemName, position(access.target().key())), true);
                }
            }
        }
        while (pathIndex < path.size() && reached(player, path.get(pathIndex),
                route != null && pathIndex == path.size() - 1 ? 0.12 : 0.33)) {
            pathIndex++;
            resetWalkProgress();
        }
        if (pathIndex >= path.size()) {
            input.drive(false, false);
            // The server or world changed after planning; do not click through an obstruction.
            retryPath(client);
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
        double distance = horizontal + Math.abs(p.y - target.feet());
        if (distance < bestWalkDistance - 0.06) {
            bestWalkDistance = distance;
            stuckTicks = 0;
        } else if (++stuckTicks > WALK_STUCK) {
            input.drive(false, false);
            retryPath(client);
        }
    }

    private void retryPath(Minecraft client) {
        if (++repaths > 2) { walkFailed(client); return; }
        if (path != null && pathIndex > 0 && pathIndex < path.size()) {
            blockedEdges.add(new WalkEdge(path.get(pathIndex - 1), path.get(pathIndex)));
        }
        route = null;
        pathSearch = null;
        path = null;
        pathIndex = 0;
        resetWalkProgress();
    }

    private void walkFailed(Minecraft client) {
        if (state == State.WALK_TO_SOURCE) {
            if (sourceKey != null) unavailableSources.add(sourceKey);
            else unavailableSources.addAll(availableSources());
            enter(State.SELECT);
        } else {
            fail(client, Ui.text("transfer.reason.path", position(highlight)));
        }
    }

    private boolean initRoute(LocalPlayer player) {
        var targets = switch (state) {
            case WALK_TO_SOURCE -> sourceKey == null ? availableSources()
                    .stream().map(sourceTargets::get).toList() : List.of(sourceTargets.get(sourceKey));
            case WALK_TO_OUTPUT -> List.of(outputTarget);
            default -> List.<ContainerLookup.Found>of();
        };
        route = new ContainerRoute(level, player, targets);
        return !route.empty();
    }

    private void arrive(Minecraft client, State arrival, ChestKey key, BlockPos hitBlock) {
        if (arrival == State.OPEN_SOURCE) {
            sourceKey = key;
            pendingAmount = Math.min(Math.min(tripCap - tripTaken, requested - delivered - tripTaken), account.get(key));
            message(client, Ui.text("transfer.progress_source", itemName, position(key), delivered, requested), true);
        }
        highlight = hitBlock;
        openPos = hitBlock;
        openTries = 0;
        resetPath();
        enter(arrival);
    }

    private PathPlanner.Search buildSearch(LocalPlayer player) {
        var world = new WorldView(level, blockedEdges);
        var start = startNode(player, world);
        if (start == null) return null;
        var goals = route;
        return new PathPlanner.Search(world, start,
                n -> !failedOpenStands.contains(BlockPos.containing(n.x() + 0.5, world.surface(n.x(), n.y2(), n.z()) + 1.0e-4,
                        n.z() + 0.5)) && goals.access(nodeEye(player, n, world)) != null,
                goals::estimate, PATH_BUDGET);
    }

    private static Vec3 nodeEye(LocalPlayer player, PathPlanner.Node node, WorldView world) {
        return new Vec3(node.x() + 0.5, world.surface(node.x(), node.y2(), node.z()) + player.getEyeHeight(), node.z() + 0.5);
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

    private static boolean reached(LocalPlayer player, PathPlanner.Node node, double radius) {
        double dx = node.x() + 0.5 - player.getX();
        double dz = node.z() + 0.5 - player.getZ();
        return dx * dx + dz * dz < radius * radius && Math.abs(player.getY() - node.feet()) < 0.5 && player.onGround();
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
                if (ContainerRoute.target(level, expectedOpenTarget()) == null) {
                    fail(client, Ui.text("transfer.reason.open", position(openPos)));
                    return;
                }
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
            if (openPos == null) { openFailed(client); return; }
            var target = ContainerRoute.target(level, expectedOpenTarget());
            var hit = target == null ? null : ContainerRoute.hit(level, player, player.getEyePosition(),
                    player.blockInteractionRange(), target);
            if (hit == null) { openFailed(client); return; }
            openPos = hit.getBlockPos();
            openTries++;
            face(player, hit.getLocation());
            client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        }
        if (stateTicks > OPEN_TIMEOUT && openTries > 0) openFailed(client);
    }

    private ContainerLookup.Found expectedOpenTarget() {
        return state == State.OPEN_OUTPUT ? outputTarget : sourceTargets.get(sourceKey);
    }

    private void openFailed(Minecraft client) {
        if (client.player.containerMenu == client.player.inventoryMenu && client.gui.screen() == null) {
            State retry = switch (state) {
                case OPEN_SOURCE -> State.WALK_TO_SOURCE;
                case OPEN_OUTPUT -> State.WALK_TO_OUTPUT;
                default -> null;
            };
            if (retry != null && openRepaths < 2 && ContainerRoute.target(level, expectedOpenTarget()) != null) {
                openRepaths++;
                failedOpenStands.add(client.player.blockPosition());
                resetPath();
                enter(retry);
                return;
            }
            if (state == State.OPEN_SOURCE) {
                unavailableSources.add(sourceKey);
                enter(State.SELECT);
                return;
            }
        }
        fail(client, Ui.text("transfer.reason.open", position(openPos)));
    }

    private void onMenuOpened(Minecraft client, AbstractContainerMenu menu, int containerSize, State afterOpen) {
        if (afterOpen == State.TAKE_SOURCE) {
            int now = countItem(menu, containerSize, itemId);
            account.put(sourceKey, now);
            pendingAmount = Math.min(pendingAmount, now);
            if (pendingAmount == 0) { closeMenu(client, AfterClose.SELECT); return; }
            run = beginRun(client, menu, containerSize, true, pendingAmount);
            if (run != null) enter(State.TAKE_SOURCE);
        } else if (afterOpen == State.PUT_OUTPUT) {
            run = beginRun(client, menu, containerSize, false, tripTaken);
            if (run != null) enter(State.PUT_OUTPUT);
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
        switch (closeNext) {
            case SELECT -> enter(State.SELECT);
            case TRIP_END -> {
                if (delivered >= requested && !cancelRequested && orderIndex + 1 < order.size()) {
                    finish(client, Ui.text("transfer.done", delivered, itemName, position(output.key())), false);
                    startLine(client, server, level, catalog, region, output, order, orderIndex + 1);
                } else if (delivered >= requested && !cancelRequested) {
                    String done = order.size() > 1 ? Ui.text("order.done", order.size(), position(output.key()))
                            : Ui.text("transfer.done", delivered, itemName, position(output.key()));
                    finish(client, done, false);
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
            onRunDone(client, purpose);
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
        if (view.cursor().empty() && click.action() == TransferPlanner.Action.PICKUP) {
            if (run.take && click.slot() < containerSize) run.pickSlot = click.slot();
            if (!run.take && click.slot() >= containerSize) run.pickSlot = click.slot();
        }
        applyClick(client, menu, click);
    }

    private void onRunDone(Minecraft client, MenuPurpose purpose) {
        if (purpose == MenuPurpose.SOURCE_TAKE) {
            account.computeIfPresent(sourceKey, (key, count) -> Math.max(0, count - pendingAmount));
            tripTaken += pendingAmount;
            closeMenu(client, AfterClose.SELECT);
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

    // ------------------------------------------------------------------ menu helpers

    private static int containerSize(AbstractContainerMenu menu) {
        if (menu instanceof ChestMenu chest) return chest.getRowCount() * 9;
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

    private static void face(LocalPlayer player, Vec3 point) {
        var eye = player.getEyePosition();
        double dx = point.x - eye.x;
        double dy = point.y - eye.y;
        double dz = point.z - eye.z;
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
        if (order.size() > 1) text = Ui.text("order.progress", orderIndex + 1, order.size(), text);
        if (record) progress = text;
        client.gui.hud.setOverlayMessage(Component.literal(text), false);
    }

    private void fail(Minecraft client, String reason) {
        String text = tripTaken > 0 ? Ui.text("transfer.failed_carry", reason, delivered, tripTaken)
                : Ui.text("transfer.failed", reason, delivered);
        finish(client, text, true);
    }

    private void finish(Minecraft client, String text, boolean error) {
        var player = client.player;
        if (player != null) {
            if (player.input instanceof ScriptedInput scripted) scripted.release();
            if (player.containerMenu != null && player.containerMenu != player.inventoryMenu) {
                player.closeContainer();
            }
        }
        if (order.size() > 1 && (error || cancelRequested)) {
            text = Ui.text("order.stopped", itemName, orderIndex, order.size(), text);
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
        private final Map<Long, Double> surfaces = new HashMap<>();
        private final java.util.Set<WalkEdge> blockedEdges;

        WorldView(ClientLevel level, java.util.Set<WalkEdge> blockedEdges) {
            this.level = level;
            this.blockedEdges = blockedEdges;
        }

        @Override public boolean canMove(PathPlanner.Node from, PathPlanner.Node to) {
            if (blockedEdges.contains(new WalkEdge(from, to))) return false;
            if (from.x() == to.x() || from.z() == to.z()) return true;
            double start = surface(from.x(), from.y2(), from.z());
            double end = surface(to.x(), to.y2(), to.z());
            double middle = (start + end) * 0.5;
            // Cover the diagonal with two swept AABBs rather than testing only four cell centers.
            return clearSweep(from.x() + 0.5, start, from.z() + 0.5, (from.x() + to.x() + 1.0) * 0.5, middle,
                    (from.z() + to.z() + 1.0) * 0.5)
                    && clearSweep((from.x() + to.x() + 1.0) * 0.5, middle, (from.z() + to.z() + 1.0) * 0.5,
                    to.x() + 0.5, end, to.z() + 0.5);
        }

        private boolean clearSweep(double x0, double y0, double z0, double x1, double y1, double z1) {
            return level.noCollision(new AABB(Math.min(x0, x1) - 0.3, Math.max(y0, y1), Math.min(z0, z1) - 0.3,
                    Math.max(x0, x1) + 0.3, Math.max(y0, y1) + 1.8, Math.max(z0, z1) + 0.3));
        }

        double surface(int x, int y2, int z) {
            standable(x, y2, z);
            return surfaces.getOrDefault(key(x, y2, z), y2 / 2.0);
        }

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
            surfaces.put(key(x, y2, z), surface);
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
