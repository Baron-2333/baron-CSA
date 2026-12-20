package b23.csa.client;

import b23.csa.storage.CatalogStore;
import b23.csa.storage.ChestKey;
import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class CategoryChestsScreen extends Screen {
    private static final int ROW_HEIGHT = 24;
    private final CatalogStore catalog;
    private final String region;
    private final String category;
    private final BooleanSupplier valid;
    private final Runnable back;
    private List<CatalogStore.BoundChest> chests = List.of();
    private java.util.Set<ChestKey> reservedInputs = java.util.Set.of();
    private Component status;
    private int statusColor;
    private int page, rows, left, top, inner, footer;
    private Button previous, next;
    private WarehouseStock stock;
    private boolean stockFailed;
    private boolean requested;
    private long generation;

    CategoryChestsScreen(CatalogStore catalog, String region, String category, BooleanSupplier valid, Runnable back,
                         Component status, int statusColor) {
        super(Ui.tr("chests.title"));
        this.catalog = catalog;
        this.region = region;
        this.category = category;
        this.valid = valid;
        this.back = back;
        this.status = status;
        this.statusColor = MenuTheme.statusColor(statusColor);
        reload();
    }

    @Override
    protected void init() {
        var frame = Layout.frame(width, height);
        left = frame.left() + 12;
        inner = Math.max(160, frame.width() - 24);
        top = frame.top();
        footer = frame.top() + frame.height() - 26;
        rows = Math.max(1, (footer - (top + 72) - 2) / ROW_HEIGHT);
        page = Math.min(page, pages() - 1);
        if (!requested && !chests.isEmpty()) requestStock();
        int nav = Math.min(70, (inner - 84) / 2);
        previous = button("region.previous", left, footer, nav, () -> { page--; rebuildWidgets(); });
        next = button("region.next", left + nav + 4, footer, nav, () -> { page++; rebuildWidgets(); });
        updateNavigation();
        int firstRow = page * rows;
        for (int i = 0; i < rows && firstRow + i < chests.size(); i++) {
            var chest = chests.get(firstRow + i);
            button("chests.remove", left + inner - 70, top + 72 + i * ROW_HEIGHT + 1, 64, () -> remove(chest.key()));
        }
        button("region.back", left + inner - 76, footer, 76, this::onClose);
    }

    private Button button(String key, int x, int y, int w, Runnable click) {
        return addRenderableWidget(MenuTheme.button(Ui.tr(key), source -> {
            if (minecraft.gui.screen() != this || !children().contains(source)) return;
            if (valid.getAsBoolean()) click.run();
            else minecraft.gui.setScreen(null);
        }).bounds(x, y, w, 20).build());
    }

    private void requestStock() {
        requested = true;
        long request = ++generation;
        WarehouseStockReader.request(minecraft, chests, reservedInputs, value -> {
            if (!valid.getAsBoolean() || request != generation) return;
            stock = value;
            stockFailed = value == null;
        });
    }

    private void reload() {
        if (!valid.getAsBoolean()) return;
        try {
            chests = catalog.chests(region, category);
            reservedInputs = catalog.portScope(region).inputs();
        }
        catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read category chests", failure);
            status = Ui.tr("chests.read_error");
            statusColor = MenuTheme.ERROR;
            chests = List.of();
        }
    }

    private void remove(ChestKey key) {
        if (!valid.getAsBoolean()) {
            minecraft.gui.setScreen(null);
            return;
        }
        try {
            if (!catalog.removeChest(region, category, key)) return;
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not remove category chest", failure);
            status = Ui.tr("chests.write_error");
            statusColor = MenuTheme.ERROR;
            return;
        }
        generation++;
        requested = false;
        stock = null;
        stockFailed = false;
        status = Ui.tr("chests.removed");
        statusColor = MenuTheme.SUCCESS;
        reload();
        rebuildWidgets();
    }

    private int pages() { return chests.isEmpty() ? 1 : 1 + (chests.size() - 1) / rows; }
    private void updateNavigation() { previous.active = page > 0; next.active = page + 1 < pages(); }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() { if (!valid.getAsBoolean()) minecraft.gui.setScreen(null); }
    @Override public void onClose() { if (valid.getAsBoolean()) back.run(); else minecraft.gui.setScreen(null); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        MenuTheme.panel(graphics, left - 12, top, left + inner + 12, footer + 26);
        graphics.centeredText(font, title, width / 2, top + 9, MenuTheme.TEXT);
        line(graphics, Ui.text("categories.region", region) + " · " + category, top + 24, MenuTheme.MUTED);
        line(graphics, Ui.text("chests.unbind_hint"), top + 42, MenuTheme.MUTED);
        String summary = status.getString();
        line(graphics, summary.isEmpty()
                ? (chests.isEmpty() ? Ui.text("chests.empty") : Ui.text("chests.count", chests.size()))
                : summary, top + 56, statusColor);
        int first = page * rows;
        for (int i = 0; i < rows && first + i < chests.size(); i++) {
            int y = top + 72 + i * ROW_HEIGHT;
            var chest = chests.get(first + i);
            String position = position(chest);
            Integer amount = stock == null ? null : stock.counts().get(chest.key());
            String count = amount == null ? Ui.text(stock == null && !stockFailed ? "dashboard.reading" : "dashboard.unknown")
                    : Ui.text("dashboard.box_total", amount);
            MenuTheme.slot(graphics, left, y, left + inner, y + ROW_HEIGHT - 2,
                    (i & 1) == 0 ? MenuTheme.SLOT : MenuTheme.SIDEBAR, false);
            graphics.text(font, font.plainSubstrByWidth(position, inner - 79), left + 5, y + 2, MenuTheme.TEXT);
            graphics.text(font, font.plainSubstrByWidth(count, inner - 79), left + 5, y + 12, MenuTheme.SUCCESS);
            if (mouseX >= left && mouseX < left + inner - 73 && mouseY >= y && mouseY < y + ROW_HEIGHT - 2) {
                graphics.setTooltipForNextFrame(Component.literal(position + " · " + count), mouseX, mouseY);
            }
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private static String position(CatalogStore.BoundChest chest) {
        var key = chest.key();
        return AuditIssues.position(key) + " · " + ChestFlow.kindLabel(chest.kind()) + " · " + key.dimension();
    }

    private void line(GuiGraphicsExtractor graphics, String value, int y, int color) {
        graphics.text(font, font.plainSubstrByWidth(value, inner), left, y, color);
    }
}
