package b23.csa.client;

import b23.csa.storage.CatalogStore;
import b23.csa.storage.WarehouseRegions;
import b23.csa.storage.WarehouseRegion;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Root warehouse panel: the three pages share a sidebar and selected warehouse. */
final class WarehouseScreen extends AppearanceScreenBase {
    private enum Tab {
        STOCK("dashboard.stock"), CATEGORIES("dashboard.categories"), SETTINGS("dashboard.settings");
        final String key;
        Tab(String key) { this.key = key; }
    }

    private final WarehouseRegions store;
    private final CatalogStore catalog;
    private final BooleanSupplier valid;
    private List<WarehouseRegions.Entry> regions = List.of();
    private List<CatalogStore.Category> categories = List.of();
    private List<CatalogStore.BoundChest> bindings = List.of();
    private List<CatalogStore.BoundChest> explicitMixed = List.of();
    private CatalogStore.PortScope warehousePorts = new CatalogStore.PortScope(java.util.Set.of(), java.util.Set.of(), java.util.Set.of(), java.util.Set.of());
    private CatalogStore.BoundChest outputChest;
    private CatalogStore.BoundChest inputChest;
    private java.util.Set<b23.csa.storage.ChestKey> reservedInputs = java.util.Set.of();
    private List<Map.Entry<String, Long>> inventory = List.of();
    private WarehouseStock stock;
    private WarehouseStockReader.AreaScan areaScan;
    private boolean scanning;
    private String scanStatus = "";
    private String viewOnlyNotice = "";
    private Tab tab;
    private String selected;
    private WarehouseRegion selectedBounds;
    private String draft = "", status = "";
    private boolean dataLoaded, readFailed, stockFailed, stockRequested, stockDirty, naming;
    private long generation, deleteDeadline;
    private Layout.StockControls stockControls;
    private Layout.CategoryCards categoryCards;
    private int page, pageSize, rowsY, x, y, w, h, sidebar, bodyX, bodyW, footer;
    private Button deleteButton;
    private Layout.StockGrid stockGrid;
    private Layout.OrderLayout orderLayout;
    private final WarehouseOrder order = new WarehouseOrder();
    private String editingItem;
    private int orderPage;
    private Button orderConfirm;
    private EditBox quantityBox;
    private boolean checkingOrder;
    private String sortStatus = "";
    private long orderCheck;
    private Map<String, Long> orderAvailability = Map.of();
    private String stockQuery = "";
    private Boolean stockCountDescending;
    private EditBox stockSearch;

    private boolean stockCountDescending() {
        if (stockCountDescending == null) {
            stockCountDescending = StockSortPreference.load(minecraft.gameDirectory.toPath()
                    .resolve("config/b23-csa/stock.properties"));
        }
        return stockCountDescending;
    }

    private void saveStockSortPreference() {
        try {
            StockSortPreference.save(minecraft.gameDirectory.toPath().resolve("config/b23-csa/stock.properties"),
                    stockCountDescending());
        } catch (IOException failure) {
            log("Could not save stock sort preference", failure);
        }
    }
    private Button stockSort, stockPrevious, stockNext;

    WarehouseScreen(WarehouseRegions store, CatalogStore catalog, BooleanSupplier valid, String selected) {
        this(store, catalog, valid, selected, Tab.STOCK);
    }

    private WarehouseScreen(WarehouseRegions store, CatalogStore catalog, BooleanSupplier valid, String selected, Tab tab) {
        super(Ui.tr("warehouse.title"));
        this.store = store;
        this.catalog = catalog;
        this.valid = valid;
        this.selected = selected;
        this.tab = tab;
    }

    @Override protected void initMenu() {
        if (!valid.getAsBoolean()) return;
        var frame = Layout.frame(width, height);
        x = frame.left(); y = frame.top(); w = frame.width(); h = frame.height();
        sidebar = Math.clamp(w / 5, 70, 104);
        bodyX = x + sidebar + 6;
        bodyW = w - sidebar - 12;
        footer = y + h - 28;
        rowsY = y + (tab == Tab.STOCK ? Layout.STOCK_ROWS_Y : Layout.dashboardFirstRow(h, true));
        orderLayout = Layout.orderLayout(bodyX, y, bodyW, footer);
        stockGrid = Layout.stockGrid(orderLayout.stockWidth(), Math.max(0, footer - rowsY - 2));
        stockControls = Layout.stockControls(bodyX, y, orderLayout.stockWidth());
        categoryCards = Layout.categoryCards(bodyX, rowsY, bodyW, footer);
        pageSize = tab == Tab.STOCK ? stockGrid.pageSize() : categoryCards.pageSize();
        deleteButton = null;
        orderConfirm = null;
        quantityBox = null;
        stockSearch = null;
        stockSort = null;
        stockPrevious = null;
        stockNext = null;
        if (!dataLoaded && tab != Tab.SETTINGS) load();
        int tabStep = sidebarTabStep();
        for (Tab destination : Tab.values()) {
            var nav = button(Ui.tr(destination.key), x + 6, y + 12 + tabStep * destination.ordinal(), sidebar - 12,
                    tabStep == 20 ? 16 : 20, () -> switchTab(destination));
            if (destination == tab) MenuButton.markSelected(nav);
        }
        button(Ui.tr("warehouse.close"), x + 6, footer, sidebar - 12, this::onClose);
        if (tab == Tab.SETTINGS) {
            button(Ui.tr("appearance.title"), Layout.settingsAction(bodyX, y, bodyW, 0), () -> minecraft.gui.setScreen(
                    new AppearanceScreen(minecraft, valid, () -> reopen(Tab.SETTINGS))));
            button(Ui.tr("audit.issues"), Layout.settingsAction(bodyX, y, bodyW, 1), () -> minecraft.gui.setScreen(
                    new AuditIssuesScreen(ChestAudit.issues(minecraft), valid, () -> reopen(Tab.SETTINGS))));
            button(Ui.tr("audit.settings"), Layout.settingsAction(bodyX, y, bodyW, 2), () -> minecraft.gui.setScreen(
                    new AuditNoticeScreen(AuditNoticeHud.settings(minecraft), valid, () -> reopen(Tab.SETTINGS))));
            var gameDirectory = minecraft.gameDirectory.toPath();
            button(creativeLabel(PickerSettings.showCreative(gameDirectory)),
                    Layout.settingsAction(bodyX, y, bodyW, 3), source -> {
                        try {
                            boolean showCreative = !PickerSettings.showCreative(gameDirectory);
                            PickerSettings.save(gameDirectory, showCreative);
                            source.setMessage(creativeLabel(showCreative));
                            status = "";
                        } catch (IOException failure) {
                            status = Ui.text("picker.creative_save_error");
                            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not save item picker settings", failure);
                        }
                    }).setTooltip(net.minecraft.client.gui.components.Tooltip.create(Ui.tr("picker.creative_hint")));
            return;
        }
        if (tab == Tab.STOCK && (selected == null || readFailed)) addScanButton();
        if (readFailed) return;
        if (selected == null) {
            int size = Math.min(bodyW, 112);
            button(Ui.tr("region.create"), bodyX + (bodyW - size) / 2, y + h / 2, size, this::newWarehouse);
            return;
        }
        if (tab == Tab.STOCK) {
            addStockBrowser();
            button(Ui.tr("mixed.title"), Layout.mixedControl(x, y, sidebar, footer), () ->
                    MixedChestsScreen.open(minecraft, catalog, selected, valid, this::reloadPorts));
            button(Component.literal("‹"), stockControls.previous(), () -> select(-1)).active = regions.size() > 1;
            button(Component.literal("›"), stockControls.next(), () -> select(1)).active = regions.size() > 1;
            button(Ui.tr("region.create"), stockControls.create(), this::newWarehouse);
            if (!stockRequested) requestStock();
            addPortButtons();
            addScanButton();
            var sort = button(Ui.tr("sort.button"), stockControls.sort(), () -> sortWarehouse(false));
            sort.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Ui.tr("sort.tooltip")));
            addOrderControls();
        } else {
            var toolbar = Layout.categoryToolbar(bodyX, y, bodyW, h);
            button(Component.literal("‹"), toolbar.previous(), () -> select(-1)).active = regions.size() > 1;
            button(Component.literal("›"), toolbar.next(), () -> select(1)).active = regions.size() > 1;
            button(Ui.tr("region.create"), toolbar.newWarehouse(), this::newWarehouse);
            if (naming) {
                addCategoryForm();
                return;
            }
            button(Ui.tr("categories.create"), toolbar.newCategory(), () -> {
                naming = true; status = ""; cancelDelete(); rebuildWidgets();
            });
            button(Ui.tr("categories.delete"), toolbar.deleteCategory(), () -> {
                cancelDelete();
                minecraft.gui.setScreen(new CategoryDeleteScreen(catalog, selected, valid, () -> reopen(Tab.CATEGORIES)));
            }).active = !categories.isEmpty();
            deleteButton = button(Ui.tr(deleteDeadline == 0 ? "home.delete_region" : "home.delete_confirm"),
                    toolbar.deleteWarehouse(), this::deleteWarehouse);
        }
        createRows();
    }

    private Button button(Component text, int bx, int by, int bw, Runnable action) {
        return button(text, bx, by, bw, 20, action);
    }

    private static Component creativeLabel(boolean showCreative) {
        return Ui.tr(showCreative ? "picker.creative_on" : "picker.creative_off");
    }

    private Button button(Component text, int bx, int by, int bw, int bh, Runnable action) {
        return button(text, new Layout.Rect(bx, by, bw, bh), ignored -> action.run());
    }

    private Button button(Component text, Layout.Rect bounds, java.util.function.Consumer<Button> action) {
        return addRenderableWidget(MenuTheme.button(text, source -> {
            if (minecraft.gui.screen() != this || !children().contains(source)) return;
            if (valid.getAsBoolean()) action.accept(source);
            else minecraft.gui.setScreen(null);
        }).bounds(bounds.x(), bounds.y(), bounds.width(), bounds.height()).build());
    }

    private int sidebarTabStep() { return tab == Tab.STOCK && Layout.compact(h) ? 20 : 26; }

    private Button button(Component text, Layout.Rect bounds, Runnable action) {
        return button(text, bounds.x(), bounds.y(), bounds.width(), bounds.height(), action);
    }

    private void addStockBrowser() {
        var toolbar = Layout.stockBrowser(bodyX, y, orderLayout.stockWidth());
        var bounds = toolbar.search();
        var search = MenuTheme.editBox(font, bounds.x(), bounds.y(), bounds.width(), bounds.height(), Ui.tr("stock.search"));
        search.setMaxLength(128);
        search.setHint(Ui.tr("stock.search"));
        search.setValue(stockQuery);
        stockSearch = addRenderableWidget(search);
        stockSort = button(stockSortLabel(), toolbar.sort(), () -> {
            stockCountDescending = !stockCountDescending();
            saveStockSortPreference();
            stockSort.setMessage(stockSortLabel());
            updateVisibleInventory();
            resetStockPage();
        });
        stockSort.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Ui.tr("stock.sort_tooltip")));
        search.setResponder(value -> {
            if (stockSearch != search || !children().contains(search)) return;
            if (!valid.getAsBoolean()) { minecraft.gui.setScreen(null); return; }
            stockQuery = value;
            updateVisibleInventory();
            resetStockPage();
        });
    }

    private Component stockSortLabel() {
        return Ui.tr(stockCountDescending() ? "stock.sort_count" : "stock.sort_name");
    }

    private void resetStockPage() {
        page = 0;
        if (stockPrevious != null) stockPrevious.active = false;
        if (stockNext != null) stockNext.active = pages() > 1;
    }

    private void addScanButton() {
        var bounds = selected == null || readFailed
                ? new Layout.Rect(bodyX, y + 28, Math.min(112, bodyW), Layout.PORT_HEIGHT) : stockControls.scan();
        var scan = button(Ui.tr("scan.button"), bounds, this::scanWarehouse);
        scan.active = !scanning;
        scan.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Ui.tr("scan.tooltip")));
    }

    private void sortWarehouse(boolean intake) {
        if (scanning || checkingOrder || readFailed || selectedBounds == null) return;
        if (TransferAutomation.isActive()) { sortNotice(Ui.text("transfer.busy")); return; }
        var region = selected;
        var bounds = selectedBounds;
        if (!WarehouseScanBounds.of(bounds).supported()) {
            sortNotice(Ui.text("scan.too_large", WarehouseScanBounds.MAX_CHUNKS));
            return;
        }
        var clientLevel = minecraft.level;
        if (clientLevel == null || !bounds.dimension().equals(clientLevel.dimension().identifier().toString())) {
            sortNotice(Ui.text("transfer.unavailable"));
            return;
        }
        var rules = new java.util.LinkedHashMap<String, java.util.Set<String>>();
        var classified = new java.util.ArrayList<TransferSupplyReader.SortBinding>();
        CatalogStore.BoundChest output;
        CatalogStore.BoundChest input;
        CatalogStore.PortScope ports;
        List<CatalogStore.BoundChest> mixed;
        try {
            output = catalog.outputChest(region).orElse(null);
            input = catalog.inputChest(region).orElse(null);
            ports = catalog.portScope(region);
            mixed = catalog.mixedChests(region);
            for (var category : catalog.categories(region)) {
                var name = category.name();
                rules.put(name, java.util.Set.copyOf(catalog.items(region, name)));
                for (var box : catalog.chests(region, name)) classified.add(new TransferSupplyReader.SortBinding(name, box));
            }
        } catch (java.io.IOException failure) { sortNotice(Ui.text("categories.read_error")); return; }
        if (intake && input == null) { sortNotice(Ui.text("input.set")); return; }
        checkingOrder = true;
        long check = ++orderCheck;
        sortNotice(Ui.text(intake ? "input.checking" : "sort.checking"));
        refreshOrderConfirm();
        TransferSupplyReader.requestSort(minecraft, List.copyOf(classified), mixed, output, input, ports, intake, bounds, snapshot -> {
            if (check != orderCheck) return;
            checkingOrder = false;
            if (minecraft.gui.screen() != this || !valid.getAsBoolean() || tab != Tab.STOCK || minecraft.level != clientLevel
                    || !java.util.Objects.equals(region, selected)) return;
            refreshOrderConfirm();
            String failure = snapshot == null ? Ui.text(intake ? "input.unavailable" : "transfer.unavailable")
                    : TransferAutomation.startSort(minecraft, catalog, region, bounds, snapshot, rules, classified, mixed, output, input, ports, intake);
            if (failure == null) { sortStatus = ""; minecraft.gui.setScreen(null); }
            else sortNotice(failure);
        });
    }

    private void sortNotice(String message) {
        sortStatus = message;
        minecraft.gui.hud.setOverlayMessage(Component.literal(message), false);
    }

    private void scanWarehouse() {
        if (scanning || readFailed || checkingOrder) return;
        sortStatus = "";
        if (selectedBounds == null) { scanStatus = Ui.text("scan.no_warehouse"); return; }
        if (!WarehouseScanBounds.of(selectedBounds).supported()) {
            scanStatus = Ui.text("scan.too_large", WarehouseScanBounds.MAX_CHUNKS);
            return;
        }
        cancelOrderCheck();
        requestStock(true);
    }

    private String scanSummary() {
        if (scanning) return Ui.text("scan.busy");
        if (!sortStatus.isEmpty()) return sortStatus;
        if (!scanStatus.isEmpty()) return scanStatus;
        if (areaScan != null) {
            var counts = areaScan.coverage();
            String coverage = counts.complete() ? Ui.text("scan.complete", counts.areaRead())
                    : Ui.text("scan.partial", counts.areaRead(), counts.areaUnread(), counts.missingChunks(), counts.unreadBindings());
            return coverage + " · " + Ui.text("scan.mixed", areaScan.mixedSources());
        }
        return stockFailed ? Ui.text("dashboard.read_error") : stock == null ? Ui.text("dashboard.reading")
                : bindings.isEmpty() ? Ui.text("dashboard.no_boxes") : Ui.text("dashboard.coverage", stock.loaded(), stock.unavailable());
    }

    private void addPortButtons() {
        Component inputLabel = inputChest == null ? Ui.tr("input.none")
                : Ui.tr("input.coords", OutputChestFlow.position(inputChest.key()));
        Component outputLabel = outputChest == null ? Ui.tr("transfer.output_none")
                : Ui.tr("transfer.output_coords", OutputChestFlow.position(outputChest.key()));
        var input = button(inputLabel, stockControls.input(), this::chooseInput);
        input.setTooltip(net.minecraft.client.gui.components.Tooltip.create(inputLabel));
        var start = button(Ui.tr("input.start"), stockControls.intake(), () -> sortWarehouse(true));
        start.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Ui.tr("input.tooltip")));
        var output = button(outputLabel, stockControls.output(),
                () -> OutputChestFlow.begin(minecraft, catalog, selected, this::reloadPorts));
        output.setTooltip(net.minecraft.client.gui.components.Tooltip.create(outputLabel));
    }

    private void chooseInput() {
        if (selectedBounds != null) OutputChestFlow.beginInput(minecraft, catalog, selected, selectedBounds.dimension(), this::reloadPorts);
    }

    private void reloadPorts() {
        dataLoaded = false;
        invalidateStock();
        minecraft.gui.setScreen(this);
    }

    @Override protected boolean menuClick(MouseButtonEvent event, boolean doubleClick) {
        if (!valid.getAsBoolean()) { minecraft.gui.setScreen(null); return true; }
        if (super.menuClick(event, doubleClick)) return true;
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        int index = stockIndexAt(event.x(), event.y());
        if (index >= 0) {
            var item = inventory.get(index).getKey();
            if (!order.contains(item) && orderAvailability.getOrDefault(item, 0L) <= 0) {
                viewOnlyNotice = outputChest == null ? Ui.text("order.set_output")
                        : stock == null && !stockFailed ? Ui.text("dashboard.reading")
                        : Ui.text("scan.read_only");
                return true;
            }
            if (!order.contains(item)) cancelOrderCheck();
            order.select(item);
            int rows = orderLayout.lineRows();
            if (rows > 0) orderPage = order.items().indexOf(item) / rows;
            editOrderItem(item);
            return true;
        }
        if (tab == Tab.STOCK && selected != null && !readFailed && event.x() >= orderLayout.orderX()
                && event.x() < orderLayout.orderX() + orderLayout.orderWidth() && event.y() >= orderLayout.firstLineY()) {
            int row = (int)((event.y() - orderLayout.firstLineY()) / 14);
            var items = order.items();
            int absolute = orderPage * orderLayout.lineRows() + row;
            if (row < orderLayout.lineRows() && absolute < items.size()) {
                editOrderItem(items.get(absolute));
                return true;
            }
        }
        return false;
    }

    private int stockIndexAt(double mx, double my) {
        if (tab != Tab.STOCK || selected == null || readFailed || pageSize == 0) return -1;
        int cols = stockGrid.columns();
        if (cols <= 0) return -1;
        int cellW = stockGrid.cellWidth();
        int cellH = stockGrid.cellHeight();
        int gridX = bodyX + (orderLayout.stockWidth() - cols * cellW) / 2;
        if (mx < gridX || my < rowsY) return -1;
        int col = (int) ((mx - gridX) / cellW);
        int row = (int) ((my - rowsY) / cellH);
        if (col < 0 || col >= cols || row < 0 || row >= stockGrid.rows()) return -1;
        int local = row * cols + col;
        if (local >= pageSize) return -1;
        double cellX = gridX + col * cellW;
        double cellY = rowsY + row * cellH;
        if (mx < cellX + 1 || my < cellY + 1 || mx >= cellX + cellW - 1 || my >= cellY + cellH - 1) return -1;
        int index = page * pageSize + local;
        return index < inventory.size() ? index : -1;
    }

    private void editOrderItem(String item) {
        if (!valid.getAsBoolean()) { minecraft.gui.setScreen(null); return; }
        editingItem = item;
        viewOnlyNotice = "";
        status = "";
        rebuildWidgets();
        if (quantityBox != null) {
            setInitialFocus(quantityBox);
            quantityBox.moveCursorToEnd(false);
            quantityBox.setHighlightPos(0);
        }
    }

    private int orderPages() {
        int rows = orderLayout.lineRows();
        return rows <= 0 ? 1 : Math.max(1, (order.items().size() + rows - 1) / rows);
    }

    private void addOrderControls() {
        int ox = orderLayout.orderX(), ow = orderLayout.orderWidth();
        orderPage = Math.clamp(orderPage, 0, orderPages() - 1);
        if (editingItem != null) {
            long available = orderAvailability.getOrDefault(editingItem, 0L);
            var input = MenuTheme.editBox(font, ox + 2, y + 42, ow - 21, 16, Ui.tr("transfer.quantity"));
            input.setMaxLength(10);
            input.setValue(order.value(editingItem));
            quantityBox = addRenderableWidget(input);
            button(Component.literal("×"), ox + ow - 17, y + 42, 15, 16, () -> {
                cancelOrderCheck();
                order.remove(editingItem);
                var remaining = order.items();
                editingItem = remaining.isEmpty() ? null : remaining.getLast();
                status = "";
                if (orderLayout.lineRows() > 0) orderPage = Math.max(0, remaining.size() - 1) / orderLayout.lineRows();
                rebuildWidgets();
            }).setTooltip(net.minecraft.client.gui.components.Tooltip.create(Ui.tr("order.remove")));
            int[] counts = {1, 16, 32, 64, 0};
            for (int i = 0; i < counts.length; i++) {
                int count = counts[i];
                long amount = count == 0 ? available : count;
                int numeric = ow - 4 - 26;
                int left = ox + 2 + numeric * i / 4;
                int right = count == 0 ? ox + ow - 2 : ox + 2 + numeric * (i + 1) / 4;
                var quick = button(count == 0 ? Ui.tr("order.all") : Component.literal(Integer.toString(count)),
                        left, y + 61, right - left - 1, 15, () -> input.setValue(Long.toString(amount)));
                quick.active = amount > 0 && amount <= available && amount <= Integer.MAX_VALUE;
                if (count == 0) quick.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Ui.tr("order.all_tooltip")));
            }
            String item = editingItem;
            input.setResponder(text -> {
                if (quantityBox != input) return;
                cancelOrderCheck();
                order.edit(item, text);
                viewOnlyNotice = "";
                status = "";
                refreshOrderConfirm();
            });
        }
        if (orderPages() > 1) {
            int by = footer - 14;
            button(Component.literal("‹"), ox + 2, by, 16, 13, () -> { orderPage--; rebuildWidgets(); }).active = orderPage > 0;
            button(Component.literal("›"), ox + ow - 18, by, 16, 13, () -> { orderPage++; rebuildWidgets(); }).active = orderPage + 1 < orderPages();
        }
        orderConfirm = button(Ui.tr("order.confirm"), ox + 2, orderLayout.buttonY(), ow - 4, this::submitOrder);
        refreshOrderConfirm();
    }

    private void refreshOrderConfirm() {
        if (orderConfirm != null) {
            orderConfirm.active = !checkingOrder && !scanning && outputChest != null && orderLayout.lineRows() > 0
                    && !order.lines(orderAvailability).isEmpty();
        }
    }

    private void submitOrder() {
        var lines = order.lines(orderAvailability);
        var requestedOutput = outputChest;
        var region = selected;
        var bounds = selectedBounds;
        if (lines.isEmpty() || requestedOutput == null || bounds == null || orderLayout.lineRows() <= 0 || checkingOrder || scanning) return;
        checkingOrder = true;
        long check = ++orderCheck;
        generation++; // An older inventory refresh must not overwrite this preflight snapshot.
        status = Ui.text("order.checking");
        refreshOrderConfirm();
        WarehouseStockReader.requestWarehouse(minecraft, bindings, explicitMixed, bounds, requestedOutput, warehousePorts, latest -> {
            if (check != orderCheck) return;
            checkingOrder = false;
            if (minecraft.gui.screen() != this || !valid.getAsBoolean() || tab != Tab.STOCK
                    || !java.util.Objects.equals(region, selected) || !requestedOutput.equals(outputChest)) return;
            if (!lines.equals(order.lines(orderAvailability)) || orderLayout.lineRows() <= 0) {
                status = "";
                refreshOrderConfirm();
                return;
            }
            if (latest == null || latest.stock().outputRoom() == null) {
                status = Ui.text("order.set_output");
            } else if (!lines.equals(order.lines(latest.stock().transferable()))) {
                status = Ui.text("order.changed");
            } else if (!latest.stock().outputRoom().fits(lines, WarehouseScreen::stackLimit)) {
                status = Ui.text("order.room");
            } else {
                String failure = TransferAutomation.startOrder(minecraft, catalog, selected, bounds, requestedOutput, lines);
                if (failure == null) { minecraft.gui.setScreen(null); return; }
                status = failure;
            }
            if (latest != null) {
                updateStock(latest);
                stockDirty = true;
            }
            refreshOrderConfirm();
        });
    }

    private static int stackLimit(String id) {
        var item = ItemCatalog.stack(id);
        return item == null || !item.isStackable() ? 1 : item.getMaxStackSize();
    }

    private void clearOrder() {
        order.clear(); editingItem = null; orderPage = 0;
        cancelOrderCheck();
    }

    private void cancelOrderCheck() {
        orderCheck++;
        checkingOrder = false;
    }

    private void load() {
        dataLoaded = true;
        readFailed = false;
        try {
            regions = store.list();
            if (selected == null || regions.stream().noneMatch(region -> region.name().equals(selected))) {
                String replacement = regions.isEmpty() ? null : regions.getFirst().name();
                if (!java.util.Objects.equals(selected, replacement)) clearOrder();
                selected = replacement;
            }
            categories = selected == null ? List.of() : catalog.categories(selected);
            selectedBounds = regions.stream().filter(entry -> entry.name().equals(selected))
                    .map(WarehouseRegions.Entry::region).findFirst().orElse(null);
            bindings = selected == null ? List.of() : catalog.warehouseChests(selected);
            outputChest = selected == null ? null : catalog.outputChest(selected).orElse(null);
            inputChest = selected == null ? null : catalog.inputChest(selected).orElse(null);
            explicitMixed = selected == null ? List.of() : catalog.mixedChests(selected);
            warehousePorts = selected == null ? new CatalogStore.PortScope(java.util.Set.of(), java.util.Set.of(), java.util.Set.of(), java.util.Set.of())
                    : catalog.portScope(selected);
            reservedInputs = warehousePorts.inputs();
        } catch (IOException failure) {
            log("Could not load warehouse dashboard", failure);
            readFailed = true;
        }
    }

    private void requestStock() { requestStock(false); }

    private void requestStock(boolean manual) {
        if (selectedBounds == null) return;
        stockRequested = true;
        long request = ++generation;
        if (manual) {
            scanning = true;
            refreshOrderConfirm();
            scanStatus = "";
            stockDirty = true;
        }
        WarehouseStockReader.requestWarehouse(minecraft, bindings, explicitMixed, selectedBounds, outputChest, warehousePorts, result -> {
            if (request != generation || !valid.getAsBoolean()) return;
            scanning = false;
            if (manual && (result == null || result.area() == null)) {
                scanStatus = Ui.text("scan.failed");
                if (result == null) {
                    areaScan = null;
                    orderAvailability = Map.of();
                    updateVisibleInventory();
                }
            }
            if (result != null || !manual) updateStock(result);
            if (manual) page = 0;
            stockDirty = true;
        });
    }

    private void updateStock(WarehouseStockReader.Snapshot result) {
        stock = result == null ? null : result.stock();
        areaScan = result == null ? null : result.area();
        stockFailed = stock == null;
        orderAvailability = stock == null ? Map.of() : stock.transferable();
        updateVisibleInventory();
    }

    private void updateVisibleInventory() {
        var visible = areaScan != null ? areaScan.visibleTotals() : stock == null ? Map.<String, Long>of() : stock.totals();
        inventory = WarehouseItemView.inventory(visible, ItemCatalog.entries(), stockQuery, stockCountDescending(),
                L10n.chinese(Ui.locale()));
    }

    private void addCategoryForm() {
        int inputY = y + (Layout.compact(h) ? 72 : 82);
        var input = MenuTheme.editBox(font, bodyX, inputY, bodyW, 20, Ui.tr("categories.name"));
        input.setMaxLength(64);
        input.setHint(Ui.tr("categories.name"));
        input.setValue(draft);
        addRenderableWidget(input);
        int half = (bodyW - 4) / 2;
        var save = button(Ui.tr("categories.create_confirm"), bodyX, inputY + 24, half, this::createCategory);
        save.active = CatalogStore.validName(draft);
        button(Ui.tr("region.cancel"), bodyX + half + 4, inputY + 24, half, () -> {
            naming = false; draft = ""; status = ""; rebuildWidgets();
        });
        input.setResponder(value -> { draft = value; save.active = CatalogStore.validName(value); });
        setInitialFocus(input);
    }

    private void createCategory() {
        if (!CatalogStore.validName(draft)) return;
        try {
            if (!catalog.createCategory(selected, draft.strip())) {
                status = Ui.text("categories.duplicate");
                return;
            }
            status = Ui.text("categories.created", draft.strip());
            naming = false;
            draft = "";
            dataLoaded = false;
            rebuildWidgets();
        } catch (IOException failure) {
            log("Could not create category", failure);
            status = Ui.text("categories.write_error");
        }
    }

    private int entries() { return tab == Tab.STOCK ? inventory.size() : categories.size(); }
    private int pages() { return entries() == 0 || pageSize == 0 ? 1 : 1 + (entries() - 1) / pageSize; }

    private void createRows() {
        page = Math.clamp(page, 0, pages() - 1);
        int area = tab == Tab.STOCK ? orderLayout.stockWidth() : bodyW;
        int nav = tab == Tab.STOCK ? 18 : Math.min(72, (area - 50) / 2);
        var previous = button(tab == Tab.STOCK ? Component.literal("‹") : Ui.tr("region.previous"), bodyX, footer, nav,
                () -> { page--; rebuildWidgets(); });
        previous.active = page > 0;
        var next = button(tab == Tab.STOCK ? Component.literal("›") : Ui.tr("region.next"), bodyX + area - nav, footer, nav,
                () -> { page++; rebuildWidgets(); });
        next.active = page + 1 < pages();
        if (tab == Tab.STOCK) { stockPrevious = previous; stockNext = next; }
        if (tab != Tab.CATEGORIES) return;
        for (int i = 0, start = page * pageSize; i < pageSize && start + i < categories.size(); i++) {
            var entry = categories.get(start + i);
            String label = Ui.text("categories.label", entry.name(), entry.itemCount());
            button(Component.literal(label), categoryCards.tile(i),
                    () -> minecraft.gui.setScreen(new CategoryItemsScreen(catalog, selected, entry.name(), valid,
                            () -> reopen(Tab.CATEGORIES), Component.empty(), MenuTheme.MUTED)))
                    .setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(label)));
        }
    }

    private void resetSelection() {
        page = 0; naming = false; draft = ""; status = ""; cancelDelete();
    }

    private void switchTab(Tab destination) {
        cancelOrderCheck();
        cancelAreaScan();
        tab = destination;
        resetSelection();
        if (destination == Tab.STOCK) {
            var snapshot = areaScan;
            invalidateStock();
            areaScan = snapshot;
            updateVisibleInventory();
        }
        rebuildWidgets();
    }

    private void select(int direction) {
        int index = 0;
        while (index < regions.size() && !regions.get(index).name().equals(selected)) index++;
        selected = regions.get(Math.floorMod(index + direction, regions.size())).name();
        clearOrder();
        resetSelection();
        invalidateStock();
        dataLoaded = false;
        rebuildWidgets();
    }

    private void invalidateStock() {
        cancelOrderCheck();
        cancelAreaScan();
        areaScan = null;
        scanStatus = "";
        sortStatus = "";
        viewOnlyNotice = "";
        orderAvailability = Map.of();
        stock = null; stockFailed = false; stockRequested = false; stockDirty = false; inventory = List.of();
    }

    private void cancelAreaScan() {
        generation++;
        scanning = false;
        stockRequested = false;
    }

    private void newWarehouse() { RegionFlow.open(minecraft, this, true); }

    private void reopen(Tab destination) {
        dataLoaded = false;
        tab = destination;
        resetSelection();
        minecraft.gui.setScreen(this);
    }

    private void cancelDelete() {
        deleteDeadline = 0;
        if (deleteButton != null) deleteButton.setMessage(Ui.tr("home.delete_region"));
    }

    private void deleteWarehouse() {
        if (deleteButton == null || selected == null || tab != Tab.CATEGORIES || naming) return;
        if (deleteDeadline == 0 || System.nanoTime() >= deleteDeadline) {
            deleteDeadline = System.nanoTime() + 10_000_000_000L;
            deleteButton.setMessage(Ui.tr("home.delete_confirm"));
            return;
        }
        cancelDelete();
        String name = selected;
        try {
            store.delete(name);
            clearOrder();
            catalog.deleteRegion(name);
            resetSelection();
            status = Ui.text("home.deleted", name);
        } catch (IOException failure) {
            log("Could not delete warehouse", failure);
            status = Ui.text("categories.write_error");
        }
        dataLoaded = false;
        invalidateStock();
        rebuildWidgets();
    }

    private static void log(String message, IOException failure) {
        System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, message, failure);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() {
        if (!valid.getAsBoolean()) {
            minecraft.gui.setScreen(null);
            return;
        }
        if (stockDirty && tab == Tab.STOCK) {
            stockDirty = false;
            boolean restoreFocus = quantityBox != null && getFocused() == quantityBox;
            boolean restoreSearch = stockSearch != null && getFocused() == stockSearch;
            rebuildWidgets();
            if (restoreFocus && quantityBox != null) setInitialFocus(quantityBox);
            else if (restoreSearch && stockSearch != null) setInitialFocus(stockSearch);
        }
        if (deleteDeadline != 0 && System.nanoTime() >= deleteDeadline) cancelDelete();
    }
    @Override public void removed() {
        if (checkingOrder) status = "";
        cancelOrderCheck();
        cancelAreaScan();
        super.removed();
    }

    @Override public void onClose() { minecraft.gui.setScreen(null); }

    @Override protected void drawMenu(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        MenuTheme.panel(g, x, y, x + w, y + h, sidebar);
        if (tab == Tab.STOCK) {
            if (selected == null || readFailed) {
                MenuTheme.caption(g, bodyX, y + 5, bodyX + orderLayout.stockWidth(), y + 18);
                line(g, Ui.text(tab.key), bodyX + 9, y + 7, orderLayout.stockWidth() - 14, MenuTheme.BRASS);
            }
        } else line(g, Ui.text(tab.key), bodyX, tab == Tab.SETTINGS ? Layout.settingsTitleY(y) : y + 10, bodyW, MenuTheme.TEXT);
        if (tab == Tab.SETTINGS && !status.isEmpty()) {
            line(g, status, bodyX, Layout.settingsAction(bodyX, y, bodyW, 3).bottom() + 5, bodyW, MenuTheme.ERROR);
        }
        if (tab != Tab.SETTINGS) {
            if (readFailed) line(g, Ui.text("categories.read_error"), bodyX, y + (tab == Tab.STOCK ? 47 : 30), bodyW, MenuTheme.ERROR);
            else if (selected == null) {
                MenuTheme.centeredText(g, font, Ui.tr("home.empty_title"), bodyX + bodyW / 2, y + h / 2 - 16, MenuTheme.TEXT);
                line(g, scanStatus.isEmpty() ? status : scanStatus, bodyX, y + h / 2 + 26, bodyW,
                        scanStatus.isEmpty() ? MenuTheme.MUTED : MenuTheme.ERROR);
            } else {
                if (tab == Tab.STOCK) {
                    var name = stockControls.name();
                    MenuTheme.slot(g, name.x(), name.y(), name.right(), name.bottom(), MenuTheme.SLOT, false);
                    var shown = MenuTheme.fit(font, selected, name.width() - 6);
                    MenuTheme.centeredText(g, font, shown, name.x() + name.width() / 2, name.y() + 3, MenuTheme.TEXT);
                    if (!shown.equals(selected) && name.contains(mouseX, mouseY))
                        MenuTheme.tooltip(g, Component.literal(selected), mouseX, mouseY);
                    drawStock(g, mouseX, mouseY);
                    drawOrder(g, mouseX, mouseY);
                } else {
                    line(g, selected, bodyX, y + (Layout.compact(h) ? 18 : 23), bodyW, MenuTheme.MUTED);
                    String info = deleteDeadline != 0 ? Ui.text("home.delete_warning") : status;
                    if (info.isEmpty() && !naming && categories.isEmpty()) info = Ui.text("dashboard.no_categories");
                    int at = y + (Layout.compact(h) ? (naming ? 61 : 71) : (naming ? 63 : 86));
                    line(g, info, bodyX, at, bodyW, deleteDeadline != 0 ? MenuTheme.ERROR : MenuTheme.MUTED);
                }
                if (!naming && pages() > 1) MenuTheme.centeredText(g, font, Ui.text("warehouse.page", page + 1, pages()), bodyX + (tab == Tab.STOCK ? orderLayout.stockWidth() : bodyW) / 2, footer + 6, MenuTheme.MUTED);
            }
        }
        super.drawMenu(g, mouseX, mouseY, partialTick);
    }

    private void drawStock(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        String summary = scanSummary();
        int summaryWidth = sidebar - 10;
        int summaryY = Math.max(y + (sidebarTabStep() == 20 ? 69 : 84), footer - 40);
        float summaryCenter = x + sidebar / 2.0f;
        int color = scanStatus.isEmpty() ? MenuTheme.MUTED : MenuTheme.ERROR;
        if (summaryY + 18 <= footer - 22 && !scanning && scanStatus.isEmpty() && sortStatus.isEmpty() && areaScan != null) {
            var counts = areaScan.coverage();
            drawStockText(g, Ui.text("scan.counts", counts.areaRead(), counts.areaUnread()),
                    summaryCenter, summaryY, summaryWidth, color);
            drawStockText(g, counts.complete() ? Ui.text("scan.mixed", areaScan.mixedSources())
                            : Ui.text("scan.missing", counts.missingChunks(), counts.unreadBindings()),
                    summaryCenter, summaryY + 9, summaryWidth, counts.complete() ? color : MenuTheme.ERROR);
        } else if (summaryY + 8 <= footer - 22) {
            drawStockText(g, summary, summaryCenter, Math.min(summaryY + 5, footer - 30), summaryWidth, color);
        }
        if ((mouseX >= x + 5 && mouseX < x + sidebar && mouseY >= summaryY && mouseY < footer - 22)
                || stockControls.scan().contains(mouseX, mouseY)) {
            MenuTheme.tooltip(g, Component.literal(summary), mouseX, mouseY);
        }
        if (inventory.isEmpty() && (areaScan != null || (stock != null && stock.loaded() > 0))) {
            String empty = !ItemIndex.normalize(stockQuery).isEmpty() ? Ui.text("stock.no_matches")
                    : areaScan == null ? Ui.text("dashboard.empty_boxes") : summary;
            line(g, empty, bodyX, rowsY + 5,
                    orderLayout.stockWidth(), MenuTheme.MUTED);
        }
        String lang = Ui.locale();
        int cellW = stockGrid.cellWidth();
        int cellH = stockGrid.cellHeight();
        int gridX = bodyX + (orderLayout.stockWidth() - stockGrid.columns() * cellW) / 2;
        for (int i = 0, first = page * pageSize; i < pageSize && first + i < inventory.size(); i++) {
            var item = inventory.get(first + i);
            var icon = ItemCatalog.stack(item.getKey());
            int stackLimit = icon == null || !icon.isStackable() ? 1 : icon.getMaxStackSize();
            String label = ItemCatalog.displayName(item.getKey());
            var amount = StockQuantity.lines(lang, item.getValue(), stackLimit);
            int cellX = gridX + cellW * (i % stockGrid.columns());
            int cellY = rowsY + cellH * (i / stockGrid.columns());
            boolean compact = stockGrid.compact();
            boolean grouped = !amount.grouped().isEmpty();
            float iconSize = Layout.stockIconSize(cellH, !compact, grouped, Appearance.current().icons());
            var tile = Layout.stockTile(cellX, cellY, cellW, cellH, !compact, grouped, iconSize);
            int textWidth = cellW - 6;
            boolean highlighted = item.getKey().equals(editingItem);
            int face = highlighted ? MenuTheme.SELECTED : order.contains(item.getKey()) ? MenuTheme.ORDER_SLOT : MenuTheme.SLOT;
            MenuTheme.slot(g, cellX + 1, cellY + 1, cellX + cellW - 2, cellY + cellH - 2, face, highlighted);
            if (icon != null && !icon.isEmpty()) drawStockIcon(g, icon, tile.centerX(), tile.iconY(), iconSize);
            if (!compact) {
                String shortName = SmoothText.fit(label, textWidth / (0.9f * MenuTheme.textScale()));
                drawStockText(g, shortName, tile.centerX(), tile.nameY(), textWidth, MenuTheme.TEXT, face);
            }
            if (grouped) drawStockText(g, amount.grouped(), tile.centerX(), tile.quantityY(), textWidth, MenuTheme.SUCCESS, face);
            drawStockText(g, amount.total(), tile.centerX(), tile.totalY(), textWidth,
                    grouped ? MenuTheme.MUTED : MenuTheme.SUCCESS, face);
            if (mouseX >= cellX + 1 && mouseX < cellX + cellW - 2 && mouseY >= cellY + 1 && mouseY < cellY + cellH - 2) {
                String limit = Ui.text(stackLimit <= 1 ? "dashboard.stock_unstackable" : "dashboard.stock_limit", stackLimit);
                String summaryCount = grouped ? amount.grouped() + " · " + amount.total() : amount.total();
                MenuTheme.tooltip(g, Component.literal(label + " · " + summaryCount + " · " + limit), mouseX, mouseY);
            }
        }
    }

    private void drawOrder(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        int ox = orderLayout.orderX(), ow = orderLayout.orderWidth();
        MenuTheme.slot(g, ox - 1, y + 5, ox + ow + 1, footer + 22, MenuTheme.BACKGROUND, false);
        MenuTheme.caption(g, ox + 3, y + 8, ox + ow - 3, y + 21);
        var items = order.items();
        line(g, Ui.text("order.title", items.size()), ox + 12, y + 10, ow - 17, MenuTheme.BRASS);
        if (orderLayout.lineRows() == 0) {
            line(g, Ui.text("order.enlarge"), ox + 6, y + 31, ow - 12, MenuTheme.ERROR);
        } else if (!viewOnlyNotice.isEmpty()) {
            drawStockText(g, viewOnlyNotice, ox + ow / 2.0f, y + 30, ow - 6, MenuTheme.ERROR);
        } else if (editingItem == null) {
            line(g, Ui.text("order.hint"), ox + 6, y + 26, ow - 12, MenuTheme.MUTED);
        } else {
            line(g, ItemCatalog.displayName(editingItem), ox + 6, y + 22, ow - 12, MenuTheme.TEXT);
            long available = orderAvailability.getOrDefault(editingItem, 0L);
            int selectedCount = WarehouseOrder.parse(order.value(editingItem));
            String note = outputChest == null ? Ui.text("order.set_output") : !status.isEmpty() ? status
                    : Ui.text("transfer.available", available);
            if (outputChest != null && status.isEmpty() && (selectedCount <= 0 || selectedCount > available)) {
                note = selectedCount <= 0 ? Ui.text("transfer.invalid") : Ui.text("transfer.exceed", available);
            }
            int color = status.isEmpty() && outputChest != null && selectedCount > 0 && selectedCount <= available
                    ? MenuTheme.MUTED : MenuTheme.ERROR;
            line(g, note, ox + 6, y + 32, ow - 12, color);
            if (mouseX >= ox && mouseX < ox + ow && mouseY >= y + 32 && mouseY < y + 41) {
                MenuTheme.tooltip(g, Component.literal(note), mouseX, mouseY);
            }
        }
        int rows = orderLayout.lineRows();
        for (int row = 0, first = orderPage * rows; row < rows && first + row < items.size(); row++) {
            var item = items.get(first + row);
            int ly = orderLayout.firstLineY() + row * 14;
            boolean active = item.equals(editingItem);
            MenuTheme.slot(g, ox + 2, ly, ox + ow - 2, ly + 13, active ? MenuTheme.SELECTED : MenuTheme.SLOT, active);
            String amount = order.value(item);
            int quantityWidth = Math.min(ow / 2, Math.max(15, font.width(amount) + 5));
            line(g, ItemCatalog.displayName(item), ox + 4, ly + 2, ow - quantityWidth - 10, MenuTheme.TEXT);
            int count = WarehouseOrder.parse(amount);
            drawStockText(g, amount.isEmpty() ? "—" : amount, ox + ow - 4 - quantityWidth / 2.0f,
                    ly + 2, quantityWidth, count > 0 && count <= orderAvailability.getOrDefault(item, 0L)
                            ? MenuTheme.SUCCESS : MenuTheme.ERROR);
        }
        if (orderPages() > 1) {
            MenuTheme.centeredText(g, font, orderPage + 1 + "/" + orderPages(), ox + ow / 2, footer - 12, MenuTheme.MUTED);
        }
    }

    private static void drawStockIcon(GuiGraphicsExtractor g, ItemStack icon, float center, float top, float size) {
        var pose = g.pose();
        pose.pushMatrix();
        try {
            pose.translate(center, top);
            float scale = size / 16f;
            pose.scale(scale, scale);
            g.item(icon, -8, 0);
        } finally {
            pose.popMatrix();
        }
    }

    private void drawStockText(GuiGraphicsExtractor g, String text, float center, float top, int width, int color) {
        drawStockText(g, text, center, top, width, color, MenuTheme.PANEL);
    }

    private void drawStockText(GuiGraphicsExtractor g, String text, float center, float top, int width, int color, int face) {
        SmoothLabels.draw(g, text, center - width / 2f, top, width, 8,
                MenuTheme.stockInk(color, face), true, 0.9f * MenuTheme.textScale());
    }

    private void line(GuiGraphicsExtractor g, String value, int bx, int by, int width, int color) {
        if (width > 0 && !value.isEmpty()) MenuTheme.text(g, font, MenuTheme.fit(font, value, width), bx, by, color);
    }
}
