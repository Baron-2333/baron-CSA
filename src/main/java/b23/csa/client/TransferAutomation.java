package b23.csa.client;

import b23.csa.mixin.ClientLevelPredictionAccessor;
import b23.csa.storage.CatalogStore;
import b23.csa.storage.ChestKey;
import b23.csa.storage.WarehouseRegion;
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
import net.minecraft.server.level.ServerPlayer;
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
        PREPARE, SELECT, WALK_TO_SOURCE, CHECK_SORT_ROUTE, OPEN_SOURCE, TAKE_SOURCE, CLOSE, SORT_REPLAN,
        WALK_TO_OUTPUT, OPEN_OUTPUT, PUT_OUTPUT, DONE
    }

    private enum AfterClose { SELECT, TRIP_END }

    private static final int PATH_BUDGET = 32_000;
    private static final int PATH_SLICE = 64;
    private static final int OPEN_TIMEOUT = 60;
    private static final int CLOSE_TIMEOUT = 30;
    private static final int CLICK_ACK_TIMEOUT = 100;
    private static final int CLICKS_PER_TICK = 4;
    private static final int WALK_STUCK = 80;

    private static TransferAutomation current;
    private static volatile IntakeOpen intakeOpen;

    // An unresolved request stays guarded until the server handles it, even after the client times out.
    private record IntakeOpen(IntegratedServer server, java.util.UUID player, int sequence,
                              ContainerLookup.Found target) {
        boolean matches(ServerPlayer who, int request) {
            return who.level().getServer() == server && who.getUUID().equals(player) && sequence == request;
        }
    }

    private final IntegratedServer server;
    private final ClientLevel level;
    private final CatalogStore catalog;
    private final String region;
    private final WarehouseRegion bounds;
    private TransferTrip trip;
    private int orderSize;
    private CatalogStore.BoundChest output;
    private final java.util.ArrayDeque<SortJob> sortJobs = new java.util.ArrayDeque<>();
    private SortJob sortJob;
    private List<TransferSupplyReader.SortBinding> sortBindings;
    private CatalogStore.BoundChest sortOutput;
    private CatalogStore.BoundChest warehouseInput;
    private CatalogStore.PortScope ports;
    private boolean intake;
    private IntakeBatch intakeBatch;
    private IntakeBatch.Stop intakeStop;
    private List<SortJob> intakeRoutes = List.of();
    private int intakeRouteIndex;
    private int intakeDeliveryIndex;
    private IntakeStands intakeStands;
    private IntakeStands.LandingWait intakeLanding;
    private Map<String, java.util.Set<String>> sortRules;
    private final java.util.Set<SortPair> blockedSortPairs = new java.util.HashSet<>();

    private record SortPair(ChestKey from, ChestKey to) {}
    private long sortedDelivered;
    private long sortLeft;
    private long sortSkipped;

    private record SortJob(ContainerLookup.Found from, ContainerLookup.Found to, List<WarehouseOrder.Line> items) {}

    private State state = State.PREPARE;
    private int stateTicks;
    private boolean cancelRequested;
    private String progress = "";
    private BlockPos highlight;

    private ChestKey sourceKey;
    private final Map<ChestKey, Map<String, Integer>> account = new HashMap<>();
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
    private Integer openSequence;
    private int openRepaths;
    private final java.util.Set<BlockPos> failedOpenStands = new java.util.HashSet<>();
    private int menuWait;
    private OpenReceipt receipt;
    private AbstractContainerMenu authorizedMenu;
    private AbstractContainerMenu authorizedServerMenu;
    private record ObservedMenu(TransferAutomation owner, java.util.UUID player,
                                AbstractContainerMenu menu, TransferStackKeys keys, TransferClickBatch batch) {}
    private static volatile ObservedMenu observedMenu;
    private TransferStackKeys stackKeys = new TransferStackKeys();
    private List<CatalogStore.BoundChest> explicitMixed = List.of();

    private record OpenReceipt(int id, ContainerLookup.Found target, AbstractContainerMenu serverMenu) {}

    private ClickRun run;

    private TransferAutomation(IntegratedServer server, ClientLevel level, CatalogStore catalog, String region,
                               WarehouseRegion bounds) {
        this.server = server;
        this.level = level;
        this.catalog = catalog;
        this.region = region;
        this.bounds = bounds;
    }

    private void setJob(CatalogStore.BoundChest destination, List<WarehouseOrder.Line> order) {
        output = destination;
        orderSize = order.size();
        trip = new TransferTrip(order, this::stackLimit);
    }

    private int stackLimit(String id) {
        if (TransferStackKeys.variant(id)) return stackKeys.variantLimit(id);
        ItemStack icon = ItemCatalog.stack(id);
        return icon == null || !icon.isStackable() ? 1 : icon.getMaxStackSize();
    }

    /** Starts an ordered batch; all requested items share available inventory capacity. */
    static String startOrder(Minecraft client, CatalogStore catalog, String region, WarehouseRegion bounds, CatalogStore.BoundChest expectedOutput,
                             List<WarehouseOrder.Line> order) {
        if (current != null) return Ui.text("transfer.busy");
        var server = client.getSingleplayerServer();
        var level = client.level;
        var player = client.player;
        if (server == null || server.isPublished() || level == null || player == null || client.gui.overlay() != null
                || player.isSpectator()) return Ui.text("transfer.unavailable");
        if (order.isEmpty() || order.stream().anyMatch(line -> line.count() <= 0 || line.item().isBlank() || TransferStackKeys.variant(line.item()))
                || order.stream().map(WarehouseOrder.Line::item).distinct().count() != order.size()) {
            return Ui.text("transfer.invalid");
        }
        CatalogStore.BoundChest output;
        CatalogStore.PortScope ports;
        List<CatalogStore.BoundChest> mixed;
        try {
            output = catalog.outputChest(region).orElse(null);
            ports = catalog.portScope(region);
            mixed = catalog.mixedChests(region);
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read output chest", failure);
            return Ui.text("transfer.unavailable");
        }
        if (output == null || !output.equals(expectedOutput)) return Ui.text("order.set_output");
        current = new TransferAutomation(server, level, catalog, region, bounds);
        current.ports = ports;
        current.explicitMixed = mixed;
        current.setJob(output, order);
        current.message(client, Ui.text("transfer.batch_start", order.size(), position(output.key())), true);
        return null;
    }

    static String startSort(Minecraft client, CatalogStore catalog, String region, WarehouseRegion bounds,
                            TransferSupplyReader.SortInventory inventory, Map<String, java.util.Set<String>> rules,
                            List<TransferSupplyReader.SortBinding> bindings, CatalogStore.BoundChest output,
                            CatalogStore.BoundChest input, CatalogStore.PortScope ports, boolean intake) {
        return startSort(client, catalog, region, bounds, inventory, rules, bindings, List.of(), output, input, ports, intake);
    }

    static String startSort(Minecraft client, CatalogStore catalog, String region, WarehouseRegion bounds,
                            TransferSupplyReader.SortInventory inventory, Map<String, java.util.Set<String>> rules,
                            List<TransferSupplyReader.SortBinding> bindings, List<CatalogStore.BoundChest> explicitMixed,
                            CatalogStore.BoundChest output, CatalogStore.BoundChest input, CatalogStore.PortScope ports, boolean intake) {
        if (current != null) return Ui.text("transfer.busy");
        var server = client.getSingleplayerServer();
        var level = client.level;
        var player = client.player;
        if (server == null || server.isPublished() || level == null || player == null || client.gui.overlay() != null
                || player.isSpectator()) return Ui.text("transfer.unavailable");
        if (!level.dimension().identifier().toString().equals(bounds.dimension())) return Ui.text("transfer.unavailable");
        var task = new TransferAutomation(server, level, catalog, region, bounds);
        task.sortRules = Map.copyOf(rules);
        task.sortBindings = List.copyOf(bindings);
        task.explicitMixed = List.copyOf(explicitMixed);
        task.sortOutput = output;
        task.warehouseInput = input;
        task.ports = ports;
        task.intake = intake;
        task.planSort(inventory);
        if (task.sortJobs.isEmpty()) return task.sortResult(0);
        current = task;
        if (intake) task.beginIntake(inventory);
        else task.advanceSort(client);
        return null;
    }

    private void planSort(TransferSupplyReader.SortInventory inventory) {
        stackKeys = inventory.keys();
        java.util.function.BiPredicate<ChestKey, ChestKey> eligible =
                (from, to) -> !blockedSortPairs.contains(new SortPair(from, to));
        var plan = intake ? WarehouseSort.intake(inventory.intake(), inventory.boxes(), sortRules, this::stackLimit, eligible, stackKeys::ruleItems)
                : WarehouseSort.plan(inventory.boxes(), sortRules, this::stackLimit, eligible, stackKeys::ruleItems);
        sortLeft = plan.left() + inventory.retained();
        sortSkipped = inventory.skipped();
        sortJobs.clear();
        for (var move : plan.moves()) {
            sortJobs.add(new SortJob(inventory.targets().get(move.from()), inventory.targets().get(move.to()), move.items()));
        }
    }

    private void beginIntake(TransferSupplyReader.SortInventory inventory) {
        intakeLanding = new IntakeStands.LandingWait();
        intakeRoutes = List.copyOf(sortJobs);
        intakeBatch = new IntakeBatch(intakeRoutes.stream()
                .map(job -> new WarehouseSort.Move(job.from().key(), job.to().key(), job.items())).toList(),
                this::stackLimit);
        trip = intakeBatch.cargo();
        intakeStop = null;
        intakeStands = null;
        intakeDeliveryIndex = 0;
        output = null;
        outputTarget = null;
        account.clear();
        sourceTargets.clear();
        unavailableSources.clear();
        var from = intakeRoutes.getFirst().from();
        account.put(from.key(), inventory.intake().stock());
        sourceTargets.put(from.key(), from);
        resetApproach();
        enter(State.SELECT);
    }

    private void advanceIntake(Minecraft client) {
        intakeStop = intakeBatch.nextStop();
        if (intakeStop != null) {
            walkIntakeLeg(client);
        } else if (trip.carried() != 0) {
            fail(client, Ui.text("transfer.reason.verify"));
        } else if (cancelRequested) {
            finishCancelled(client);
        } else if (trip.done()) {
            finish(client, sortResult(delivered()), false);
        } else {
            replanIntake();
        }
    }

    private void walkIntakeLeg(Minecraft client) {
        // Visit the proven intermediate stands, even if a partial load has nothing for that box.
        outputTarget = intakeRoutes.get(intakeDeliveryIndex).to();
        output = binding(outputTarget);
        walkToOutput(client);
    }

    private IntakeStands.WalkLeg intakeWalkLeg() {
        return intake && state == State.WALK_TO_OUTPUT
                ? intakeStands.walkLeg(intakeDeliveryIndex, outputTarget.key().equals(intakeStop.target())) : null;
    }

    private void replanIntake() {
        sortedDelivered += trip.delivered();
        trip = new TransferTrip(List.of(), this::stackLimit);
        intakeStop = null;
        resetApproach();
        enter(State.SORT_REPLAN);
    }

    private void rejectSortRoute() {
        // Called before opening the source, when no items from this trip have been picked up.
        var rejected = intake ? intakeRoutes.get(intakeRouteIndex) : sortJob;
        blockedSortPairs.add(new SortPair(rejected.from().key(), rejected.to().key()));
        if (intake) { replanIntake(); return; }
        sortedDelivered += trip.delivered();
        trip = new TransferTrip(List.of(), this::stackLimit);
        sortJob = null;
        resetApproach();
        enter(State.SORT_REPLAN);
    }

    private void tickSortReplan(Minecraft client) {
        if (cancelRequested) { finishCancelled(client); return; }
        if (stateTicks == 1) TransferSupplyReader.requestSort(client, sortBindings, explicitMixed, sortOutput, warehouseInput, ports, intake, bounds, inventory -> {
            if (current != this || state != State.SORT_REPLAN) return;
            if (cancelRequested) { finishCancelled(client); return; }
            if (inventory == null) { fail(client, Ui.text("transfer.reason.failed")); return; }
            planSort(inventory);
            if (!intake) advanceSort(client);
            else if (sortJobs.isEmpty()) finish(client, sortResult(sortedDelivered), false);
            else beginIntake(inventory);
        });
        if (stateTicks > 120 && current == this) fail(client, Ui.text("transfer.reason.failed"));
    }

    private static CatalogStore.BoundChest binding(ContainerLookup.Found found) {
        return new CatalogStore.BoundChest(found.key(), found.kind().id());
    }

    private void advanceSort(Minecraft client) {
        if (sortJob != null) sortedDelivered += trip.delivered();
        sortJob = sortJobs.poll();
        if (sortJob == null) {
            finish(client, sortResult(sortedDelivered), false);
            return;
        }
        setJob(binding(sortJob.to()), sortJob.items());
        message(client, Ui.text(intake ? "input.progress" : "sort.progress", position(sortJob.from().key()), position(sortJob.to().key())), true);
        enter(State.PREPARE);
    }

    private String sortResult(long delivered) {
        return Ui.text(intake ? "input.done" : "sort.done", delivered, sortLeft, sortSkipped);
    }

    /** Server-thread check immediately before vanilla uses the block, independent of a player's key. */
    public static boolean allowIntakeUse(ServerPlayer player, int sequence, BlockPos pos) {
        var pending = intakeOpen;
        return pending == null || !pending.matches(player, sequence)
                || TransferSupplyReader.isUnlockedIntakeTarget(player.level(), pos, pending.target());
    }

    /** Confirms a serialized vanilla interaction, including a refusal that opened no menu. */
    public static void containerUseFinished(ServerPlayer player, int sequence, AbstractContainerMenu menu, ChestAudit.Opened opened) {
        var pending = intakeOpen;
        if (pending != null && pending.matches(player, sequence)) intakeOpen = null;
        if (!(player.level().getServer() instanceof IntegratedServer local) || local.isPublished()) return;
        var uuid = player.getUUID();
        int id = menu == null ? -1 : menu.containerId;
        var client = Minecraft.getInstance();
        client.execute(() -> {
            var active = current;
            if (active == null || active.server != local || client.player == null || !client.player.getUUID().equals(uuid)
                    || active.openSequence == null || active.openSequence != sequence) return;
            if (active.state == State.OPEN_SOURCE || active.state == State.OPEN_OUTPUT) {
                active.receipt = new OpenReceipt(id, opened == null ? null : opened.found(), menu);
            }
        });
    }

    /** Calls vanilla once; observes the authoritative mutation while on the integrated-server thread. */
    public static void observeVanillaClick(ServerPlayer player, AbstractContainerMenu menu, int slot, int button, ContainerInput input) {
        int size = containerSize(menu);
        var observed = observedMenu;
        if (observed == null || menu != observed.menu() || player.containerMenu != menu || size <= 0
                || !player.getUUID().equals(observed.player())
                || (input != ContainerInput.QUICK_MOVE && input != ContainerInput.PICKUP)
                || !(player.level().getServer() instanceof IntegratedServer local) || local.isPublished()
                || observed.owner().server != local) {
            menu.clicked(slot, button, input, player);
            return;
        }
        var click = new TransferPlanner.Click(slot, button,
                input == ContainerInput.QUICK_MOVE ? TransferPlanner.Action.QUICK_MOVE : TransferPlanner.Action.PICKUP);
        var before = readView(menu, size, observed.keys());
        menu.clicked(slot, button, input, player);
        var after = readView(menu, size, observed.keys());
        var uuid = player.getUUID();
        var client = Minecraft.getInstance();
        client.execute(() -> {
            var active = current;
            if (active != observed.owner() || active.server != local || active.authorizedServerMenu != menu
                    || active.run == null || active.run.batch != observed.batch() || observedMenu != observed
                    || client.player == null || !client.player.getUUID().equals(uuid)) return;
            observed.batch().confirm(click, before, after);
        });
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
            case CHECK_SORT_ROUTE -> tickCheckSortRoute(client);
            case SORT_REPLAN -> tickSortReplan(client);
            case OPEN_SOURCE -> tickOpen(client, State.TAKE_SOURCE);
            case TAKE_SOURCE -> tickClick(client, true);
            case CLOSE -> tickClose(client);
            case WALK_TO_OUTPUT -> tickWalk(client, input, State.OPEN_OUTPUT);
            case OPEN_OUTPUT -> tickOpen(client, State.PUT_OUTPUT);
            case PUT_OUTPUT -> tickClick(client, false);
            case DONE -> { }
        }
    }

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
        if (cancelRequested) { finishCancelled(client); return; }
        if (stateTicks == 1) {
            var items = trip.outstanding().stream().map(WarehouseOrder.Line::item).collect(java.util.stream.Collectors.toUnmodifiableSet());
            var from = sortJob == null ? null : sortJob.from();
            var to = sortJob == null ? null : sortJob.to();
            TransferSupplyReader.request(client, from == null ? warehouseChests() : List.of(binding(from)), explicitMixed, items,
                    level.dimension().identifier().toString(), output, bounds, from, to, ports, intake, stackKeys, supply -> {
                        if (current != this || state != State.PREPARE) return;
                        onSupply(client, supply);
                    });
        }
        if (stateTicks > 120 && current == this) fail(client, Ui.text("transfer.reason.failed"));
    }

    private void onSupply(Minecraft client, TransferSupplyReader.Supply supply) {
        if (cancelRequested) { finishCancelled(client); return; }
        if (supply == null) { fail(client, Ui.text("transfer.reason.failed")); return; }
        if (sortJob != null && (supply.outputTarget() == null || supply.sources().isEmpty())) {
            rejectSortRoute();
            return;
        }
        if (supply.outputTarget() == null) { fail(client, Ui.text("transfer.reason.output_missing")); return; }
        var outstanding = trip.outstanding();
        var totals = new HashMap<String, Long>();
        for (var source : supply.sources()) source.loose().forEach((item, count) -> totals.merge(item, (long) count, Long::sum));
        for (var line : outstanding) {
            long available = totals.getOrDefault(line.item(), 0L);
            if (available < line.count()) {
                if (intake) { rejectSortRoute(); return; }
                fail(client, ItemCatalog.displayName(TransferStackKeys.base(line.item())) + ": " + Ui.text("transfer.reason.supply", line.count(), available));
                return;
            }
        }
        if (!supply.outputRoom().fits(outstanding, trip::limit)) {
            if (intake) rejectSortRoute();
            else fail(client, Ui.text("order.room"));
            return;
        }
        outputTarget = supply.outputTarget();
        account.clear();
        sourceTargets.clear();
        unavailableSources.clear();
        for (var source : supply.sources()) {
            sourceTargets.put(source.target().key(), source.target());
            account.put(source.target().key(), source.loose());
        }
        enter(State.SELECT);
    }

    private void tickSelect(Minecraft client) {
        if (intake && trip.carried() > 0) { advanceIntake(client); return; }
        if (cancelRequested) {
            if (trip.carried() > 0) walkToOutput(client);
            else finishCancelled(client);
            return;
        }
        var slots = inventorySlots(client.player);
        if (!availableSources(slots).isEmpty()) { beginSourceWalk(); return; }
        if (trip.carried() > 0) { walkToOutput(client); return; }
        fail(client, Ui.text(unavailableSources.isEmpty() ? "transfer.reason.inventory" : "transfer.reason.no_source_path"));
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

    private List<ChestKey> availableSources(List<TransferPlanner.Stack> inventory) {
        return account.entrySet().stream().filter(e -> !unavailableSources.contains(e.getKey()) && trip.nextLoad(inventory, e.getValue()) != null)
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
        message(client, Ui.text("transfer.batch_output", position(output.key()), trip.carried()), true);
        resetApproach();
        enter(State.WALK_TO_OUTPUT);
    }

    private void tickWalk(Minecraft client, ScriptedInput input, State arrival) {
        if (state == State.WALK_TO_SOURCE && cancelRequested) {
            if (trip.carried() > 0) { walkToOutput(client); return; }
            finishCancelled(client);
            return;
        }
        if (client.gui.screen() != null) { fail(client, Ui.text("transfer.reason.interrupted")); return; }
        var player = client.player;
        var leg = intakeWalkLeg();
        boolean reachedStand = leg == null || reached(player, leg.stand(), 0.12);
        if (leg != null && !leg.requiresContainerAccess()) {
            if (reachedStand) {
                intakeDeliveryIndex++;
                walkIntakeLeg(client);
                return;
            }
        } else {
            if (route == null && !initRoute(player)) {
                walkFailed(client);
                return;
            }
            if (reachedStand && !failedOpenStands.contains(player.blockPosition())) {
                var access = route.access(player.getEyePosition());
                if (access != null) {
                    input.drive(false, false);
                    arrive(client, arrival, access.target().key(), access.hit().getBlockPos());
                    return;
                }
            }
        }
        if (path == null) {
            if (pathSearch == null) {
                if (!player.onGround() && stateTicks < 30) return;
                pathSearch = buildSearch(player, leg);
                if (pathSearch == null) { walkFailed(client); return; }
            }
            if (!pathSearch.advance(PATH_SLICE)) return;
            path = pathSearch.result();
            boolean limit = pathSearch.limitReached();
            pathSearch = null;
            if (limit) {
                // An individual retry is not evidence that the other candidates cannot be used.
                if (state == State.WALK_TO_SOURCE && sourceKey != null) walkFailed(client);
                else if (state == State.WALK_TO_SOURCE && trip.carried() > 0) walkToOutput(client);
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
                    message(client, Ui.text("transfer.batch_source", position(access.target().key()), trip.carried()), true);
                }
            }
        }
        while (pathIndex < path.size() && reached(player, path.get(pathIndex),
                pathIndex == path.size() - 1 ? 0.12 : 0.33)) {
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
            else unavailableSources.addAll(availableSources(inventorySlots(client.player)));
            enter(State.SELECT);
        } else {
            fail(client, Ui.text("transfer.reason.path", position(highlight)));
        }
    }

    private boolean initRoute(LocalPlayer player) {
        var targets = switch (state) {
            case WALK_TO_SOURCE -> sourceKey == null ? availableSources(inventorySlots(player))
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
            message(client, Ui.text("transfer.batch_source", position(key), trip.carried()), true);
        }
        highlight = hitBlock;
        openPos = hitBlock;
        openSequence = null;
        receipt = null;
        authorizedMenu = null;
        authorizedServerMenu = null;
        observedMenu = null;
        resetPath();
        if (arrival == State.OPEN_SOURCE && (sortJob != null || intake)) {
            intakeRouteIndex = 0;
            intakeStands = null;
            enter(State.CHECK_SORT_ROUTE);
        } else enter(arrival);
    }

    private void tickCheckSortRoute(Minecraft client) {
        if (cancelRequested) { finishCancelled(client); return; }
        var player = client.player;
        if (client.gui.screen() != null || player.containerMenu != player.inventoryMenu) {
            fail(client, Ui.text("transfer.reason.interrupted"));
            return;
        }
        if (intake && !intakeReadyToPreflightOrOpen(client)) return;
        var job = intake ? intakeRoutes.get(intakeRouteIndex) : sortJob;
        var source = ContainerRoute.target(level, job.from());
        if (source == null || ContainerRoute.hit(level, player, player.getEyePosition(), player.blockInteractionRange(), source) == null) {
            beginSourceWalk();
            return;
        }
        if (intake) { tickCheckIntakeLeg(player, job); return; }
        if (route == null) route = new ContainerRoute(level, player, List.of(job.to()));
        if (route.empty()) { rejectSortRoute(); return; }
        if (route.access(player.getEyePosition()) == null) {
            var world = new WorldView(level, blockedEdges);
            var start = startNode(player, world);
            if (start == null) { rejectSortRoute(); return; }
            if (pathSearch == null || !start.equals(sortRouteStart)) {
                sortRouteStart = start;
                pathSearch = new PathPlanner.Search(world, start, n -> route.access(nodeEye(player, n, world)) != null,
                        route::estimate, PATH_BUDGET);
            }
            if (!pathSearch.advance(PATH_SLICE)) return;
            if (pathSearch.result() == null) { rejectSortRoute(); return; }
        }
        resetPath();
        enter(State.OPEN_SOURCE);
    }

    private void tickCheckIntakeLeg(LocalPlayer player, SortJob job) {
        var world = new WorldView(level, blockedEdges);
        var sourceStand = startNode(player, world);
        if (sourceStand == null) { rejectSortRoute(); return; }
        if (intakeStands != null && !sourceStand.equals(intakeStands.input())) {
            intakeStands = null;
            intakeRouteIndex = 0;
            resetPath();
            return;
        }
        if (intakeStands == null) intakeStands = new IntakeStands(sourceStand);
        if (route == null) route = new ContainerRoute(level, player, List.of(job.to()));
        if (route.empty()) { rejectSortRoute(); return; }
        if (pathSearch == null) {
            var goals = route;
            pathSearch = new PathPlanner.Search(world, intakeStands.nextStart(),
                    n -> goals.access(nodeEye(player, n, world)) != null, goals::estimate, PATH_BUDGET);
        }
        if (!pathSearch.advance(PATH_SLICE)) return;
        var leg = pathSearch.result();
        if (leg == null) { rejectSortRoute(); return; }
        intakeStands.accept(leg);
        resetPath();
        if (++intakeRouteIndex >= intakeRoutes.size()) enter(State.OPEN_SOURCE);
    }

    private PathPlanner.Node sortRouteStart;

    private PathPlanner.Search buildSearch(LocalPlayer player, IntakeStands.WalkLeg leg) {
        var world = new WorldView(level, blockedEdges);
        var start = startNode(player, world);
        if (start == null) return null;
        var goals = route;
        if (leg != null) {
            var stand = leg.stand();
            return new PathPlanner.Search(world, start,
                    leg.goal(n -> goals.access(nodeEye(player, n, world)) != null),
                    n -> 10 * Math.max(Math.abs(stand.x() - n.x()), Math.abs(stand.z() - n.z())), PATH_BUDGET);
        }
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

    private boolean intakeReadyToPreflightOrOpen(Minecraft client) {
        var landing = intakeLanding.check(client.player.onGround());
        if (landing == IntakeStands.Landing.TIMED_OUT) fail(client, Ui.text("transfer.reason.intake_land"));
        return landing == IntakeStands.Landing.READY;
    }

    private void tickOpen(Minecraft client, State afterOpen) {
        var player = client.player;
        var menu = player.containerMenu;
        boolean stopTaking = state == State.OPEN_SOURCE && cancelRequested;
        if (openSequence == null) {
            if (menu != player.inventoryMenu || client.gui.screen() != null) {
                fail(client, Ui.text("transfer.reason.open", position(openPos)));
                return;
            }
            if (stopTaking) { enter(State.SELECT); return; }
            if (intake && state == State.OPEN_SOURCE) {
                if (!intakeReadyToPreflightOrOpen(client)) return;
                if (intakeStands == null || !intakeStands.input().equals(startNode(player, new WorldView(level, blockedEdges)))) {
                    beginSourceWalk();
                    return;
                }
            }
            var expected = expectedOpenTarget();
            var target = ContainerRoute.target(level, expected);
            var hit = target == null ? null : ContainerRoute.hit(level, player, player.getEyePosition(),
                    player.blockInteractionRange(), target);
            if (hit == null) { openFailed(client); return; }
            openPos = hit.getBlockPos();
            face(player, hit.getLocation());
            var prediction = ((ClientLevelPredictionAccessor) (Object) level).b23csa$prediction();
            int before = prediction.currentSequence();
            IntakeOpen pending = null;
            if (intake) {
                var previous = intakeOpen;
                if (previous != null && previous.server() == server) {
                    fail(client, Ui.text("transfer.reason.open", position(openPos)));
                    return;
                }
                pending = new IntakeOpen(server, player.getUUID(), before + 1, expected);
                intakeOpen = pending;
            }
            try {
                client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
            } finally {
                if (pending != null && prediction.currentSequence() == before && intakeOpen == pending) intakeOpen = null;
            }
            int sent = prediction.currentSequence();
            if (sent == before) { openFailed(client); return; }
            openSequence = sent;
            // Landing and other pre-send checks must not consume the receipt timeout.
            stateTicks = 0;
            return;
        }
        if (receipt != null) {
            if (receipt.id() == -1 && menu == player.inventoryMenu && client.gui.screen() == null) {
                if (stopTaking) enter(State.SELECT);
                else openFailed(client);
                return;
            }
            if (receipt.id() >= 0 && menu != player.inventoryMenu && menu.containerId == receipt.id()) {
                var expected = expectedOpenTarget();
                if (expected == null || !expected.equals(receipt.target()) || ContainerRoute.target(level, expected) == null
                        || containerSize(menu) <= 0) {
                    fail(client, Ui.text("transfer.reason.open", position(openPos)));
                    return;
                }
                if (stopTaking) { closeMenu(AfterClose.SELECT); return; }
                if (client.gui.screen() != null) {
                    if (menuWait == 0) { menuWait = 2; return; }
                    if (--menuWait > 0) return;
                    authorizedMenu = menu;
                    authorizedServerMenu = receipt.serverMenu();
                    onMenuOpened(client, menu, containerSize(menu), afterOpen);
                    return;
                }
            }
        }
        // Never retry or switch targets with an unresolved request; a late menu could still arrive.
        if (stateTicks > OPEN_TIMEOUT) fail(client, Ui.text("transfer.reason.open", position(openPos)));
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
            if (retry != null && !(intake && state == State.OPEN_OUTPUT) && openRepaths < 2 && ContainerRoute.target(level, expectedOpenTarget()) != null) {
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
        boolean take = afterOpen == State.TAKE_SOURCE;
        if (!take && !fitsOutput(readView(menu, containerSize))) { fail(client, Ui.text("order.room")); return; }
        enter(afterOpen);
        tickClick(client, take);
    }

    private boolean fitsOutput(TransferPlanner.View view) {
        int empty = 0;
        var partial = new HashMap<String, Long>();
        var cargo = intake ? intakeStop.remaining() : trip.cargo();
        var items = cargo.stream().map(WarehouseOrder.Line::item).collect(java.util.stream.Collectors.toUnmodifiableSet());
        for (var stack : view.slots().subList(0, view.containerSize())) {
            if (stack.empty()) empty++;
            else if (items.contains(stack.id())) partial.merge(stack.id(), (long) Math.max(0, trip.limit(stack.id()) - stack.count()), Long::sum);
        }
        return view.cursor().empty() && new WarehouseOrder.OutputRoom(empty, partial).fits(cargo, trip::limit);
    }

    private void tickClose(Minecraft client) {
        var player = client.player;
        if (stateTicks == 1 && player.containerMenu != player.inventoryMenu) player.closeContainer();
        if (player.containerMenu == player.inventoryMenu && client.gui.screen() == null) {
            if (closeNext == AfterClose.SELECT) enter(State.SELECT);
            else if (intake) {
                intakeDeliveryIndex++;
                advanceIntake(client);
            }
            else if (cancelRequested) finishCancelled(client);
            else if (trip.done() && sortJob != null) advanceSort(client);
            else if (trip.done()) finish(client, Ui.text("order.done", orderSize, position(output.key())), false);
            else enter(State.PREPARE);
            return;
        }
        if (stateTicks > CLOSE_TIMEOUT) fail(client, Ui.text("transfer.reason.interrupted"));
    }

    private AfterClose closeNext = AfterClose.SELECT;

    private void closeMenu(AfterClose next) {
        observedMenu = null;
        closeNext = next;
        enter(State.CLOSE);
    }

    // ------------------------------------------------------------------ exact click runs

    static final class ClickRun {
        final AbstractContainerMenu menu;
        final WarehouseOrder.Line line;
        final boolean take;
        final int beforeInventory;
        final int beforeContainer;
        int pickSlot = -1;
        final TransferClickBatch batch;
        int clicks;

        ClickRun(AbstractContainerMenu menu, WarehouseOrder.Line line, boolean take, TransferPlanner.View view) {
            batch = new TransferClickBatch();
            this.menu = menu;
            this.line = line;
            this.take = take;
            this.beforeInventory = inventoryCount(view, line.item());
            this.beforeContainer = containerCount(view, line.item());
        }

        int moved(TransferPlanner.View view) {
            return take ? inventoryCount(view, line.item()) - beforeInventory : containerCount(view, line.item()) - beforeContainer;
        }

        boolean consistent(TransferPlanner.View view) {
            int invDelta = inventoryCount(view, line.item()) - beforeInventory;
            int boxDelta = containerCount(view, line.item()) - beforeContainer;
            int moved = take ? invDelta : boxDelta;
            var cursor = view.cursor();
            return moved >= 0 && moved <= line.count()
                    && (cursor.empty() || line.item().equals(cursor.id())) && invDelta + boxDelta + cursor.count() == 0;
        }

        boolean canCommit(TransferPlanner.View view, boolean stopTaking) {
            return batch.matchesConfirmed(view) && consistent(view) && view.cursor().empty()
                    && (take && stopTaking || moved(view) == line.count());
        }
    }

    private WarehouseOrder.Line chooseLine(TransferPlanner.View view, boolean take) {
        if (!take) {
            if (!intake) return trip.nextUnload();
            var lines = intakeStop.remaining();
            return lines.isEmpty() ? null : lines.getFirst();
        }
        if (cancelRequested) return null;
        var supply = new HashMap<String, Integer>();
        for (var stack : view.slots().subList(0, view.containerSize())) {
            if (!stack.empty()) supply.merge(stack.id(), stack.count(), Integer::sum);
        }
        account.put(sourceKey, supply);
        return trip.nextLoad(view.slots().subList(view.inventoryStart(), view.inventoryEnd()), supply);
    }

    private void tickClick(Minecraft client, boolean take) {
        var player = client.player;
        var menu = player.containerMenu;
        int size = containerSize(menu);
        if (menu == player.inventoryMenu || menu != authorizedMenu || size <= 0 || (run != null && run.menu != menu)) {
            fail(client, Ui.text("transfer.reason.interrupted"));
            return;
        }
        if (run != null) {
            var status = run.batch.check(readView(menu, size), CLICK_ACK_TIMEOUT);
            if (status == TransferClickBatch.Status.FAILED) { fail(client, Ui.text("transfer.reason.verify")); return; }
            if (status == TransferClickBatch.Status.WAITING) return;
        }
        // Wait for this tick's burst before sending another or committing its counts.
        for (int i = 0; i < CLICKS_PER_TICK; i++) {
            var view = readView(menu, size);
            if (run == null) {
                var line = chooseLine(view, take);
                if (line == null) {
                    if (!view.cursor().empty()) { fail(client, Ui.text("transfer.reason.verify")); return; }
                    closeMenu(take ? AfterClose.SELECT : AfterClose.TRIP_END);
                    return;
                }
                int limit = trip.limit(line.item());
                boolean feasible = take ? TransferPlanner.canTake(view, line.item(), line.count(), limit)
                        : TransferPlanner.canPut(view, line.item(), line.count(), limit);
                if (!view.cursor().empty() || !feasible) { fail(client, Ui.text("transfer.reason.verify")); return; }
                if (authorizedServerMenu == null) { fail(client, Ui.text("transfer.reason.verify")); return; }
                run = new ClickRun(menu, line, take, view);
                // Publish before sending: the server can execute the packet immediately. Bind receipts
                // to this task AND this exact run, not just a reusable menu/container ID.
                observedMenu = new ObservedMenu(this, player.getUUID(), authorizedServerMenu, stackKeys, run.batch);
            }
            if (!run.consistent(view)) { fail(client, Ui.text("transfer.reason.verify")); return; }
            String item = run.line.item();
            int moved = run.moved(view);
            boolean stopTaking = take && cancelRequested;
            int remaining = stopTaking ? 0 : run.line.count() - moved;
            var step = take ? TransferPlanner.nextTake(view, item, remaining, trip.limit(item), run.pickSlot)
                    : TransferPlanner.nextPut(view, item, remaining, trip.limit(item), run.pickSlot);
            if (step.error() != null || run.clicks >= 8000) { fail(client, Ui.text("transfer.reason.verify")); return; }
            if (step.done()) {
                if (run.batch.pending()) return;
                if (!run.canCommit(view, stopTaking)) {
                    fail(client, Ui.text("transfer.reason.verify"));
                    return;
                }
                confirmMove(take, item, moved);
                continue;
            }
            var click = step.click();
            if (view.cursor().empty() && click.action() == TransferPlanner.Action.PICKUP) run.pickSlot = click.slot();
            run.clicks++;
            applyClick(client, menu, click);
            var predicted = readView(menu, size);
            run.batch.sent(click, view, predicted);
            // Stop on a rejected or non-progressing operation rather than repeating it in a burst.
            if (player.containerMenu != menu || view.equals(predicted)) {
                fail(client, Ui.text("transfer.reason.verify"));
                return;
            }
        }
    }

    private void confirmMove(boolean take, String item, int moved) {
        if (moved > 0) {
            var confirmed = new WarehouseOrder.Line(item, moved);
            if (take) trip.loaded(confirmed);
            else if (intake) intakeStop.unload(confirmed);
            else trip.unloaded(confirmed);
        }
        run.batch.abandon();
        observedMenu = null;
        run = null;
    }

    private void applyClick(Minecraft client, AbstractContainerMenu menu, TransferPlanner.Click click) {
        ContainerInput input = click.action() == TransferPlanner.Action.QUICK_MOVE ? ContainerInput.QUICK_MOVE : ContainerInput.PICKUP;
        client.gameMode.handleContainerInput(menu.containerId, click.slot(), click.button(), input, client.player);
    }

    private static int inventoryCount(TransferPlanner.View view, String item) {
        return TransferPlanner.count(view.slots(), view.inventoryStart(), view.inventoryEnd(), item);
    }

    private static int containerCount(TransferPlanner.View view, String item) {
        return TransferPlanner.count(view.slots(), 0, view.containerSize(), item);
    }

    // ------------------------------------------------------------------ menu helpers

    static int containerSize(AbstractContainerMenu menu) {
        if (menu instanceof ChestMenu chest) return chest.getRowCount() * 9;
        return 0;
    }

    private TransferPlanner.View readView(AbstractContainerMenu menu, int containerSize) {
        return readView(menu, containerSize, stackKeys);
    }

    static TransferPlanner.View readView(AbstractContainerMenu menu, int containerSize, TransferStackKeys keys) {
        var slots = new ArrayList<TransferPlanner.Stack>(containerSize + 36);
        for (int i = 0; i < containerSize + 36; i++) {
            if (i >= menu.slots.size()) { slots.add(TransferPlanner.Stack.EMPTY); continue; }
            slots.add(plannerStack(menu.slots.get(i).getItem(), keys));
        }
        var carried = menu.getCarried();
        var cursor = carried == null || carried.isEmpty() ? TransferPlanner.Stack.EMPTY : plannerStack(carried, keys);
        return new TransferPlanner.View(List.copyOf(slots), cursor, containerSize);
    }

    static TransferPlanner.Stack plannerStack(ItemStack stack, TransferStackKeys keys) {
        return new TransferPlanner.Stack(keys.key(stack), stack.getCount());
    }

    /** Inventory in vanilla menu order: 27 main inventory slots first, then the 9 hotbar slots. */
    private List<TransferPlanner.Stack> inventorySlots(LocalPlayer player) {
        var inventory = player.getInventory();
        var list = new ArrayList<TransferPlanner.Stack>(36);
        for (int i = 9; i < 36; i++) list.add(plannerStack(inventory.getItem(i), stackKeys));
        for (int i = 0; i < 9; i++) list.add(plannerStack(inventory.getItem(i), stackKeys));
        return list;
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
        if (record) progress = text;
        client.gui.hud.setOverlayMessage(Component.literal(text), false);
    }

    private long delivered() { return sortedDelivered + trip.delivered(); }

    private void fail(Minecraft client, String reason) {
        String text = trip.carried() > 0 ? Ui.text("transfer.failed_carry", reason, delivered(), trip.carried())
                : Ui.text("transfer.failed", reason, delivered());
        if (run != null) text += Ui.text("transfer.pending_verify");
        finish(client, text, true);
    }

    private void finishCancelled(Minecraft client) {
        finish(client, Ui.text("transfer.cancelled", delivered()), false);
    }

    private void finish(Minecraft client, String text, boolean error) {
        if (run != null) run.batch.abandon();
        observedMenu = null;
        var player = client.player;
        if (player != null) {
            if (player.input instanceof ScriptedInput scripted) scripted.release();
            if (player.containerMenu != null && player.containerMenu != player.inventoryMenu) {
                player.closeContainer();
            }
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
