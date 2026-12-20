package b23.csa.client;

import b23.csa.storage.CatalogStore;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class CategoryItemsScreen extends Screen {
    private static final int CELL_HEIGHT = 22;
    private final CatalogStore catalog;
    private final String region;
    private final String category;
    private final BooleanSupplier valid;
    private final Runnable back;
    private List<String> items = List.of();
    private List<CatalogStore.BoundChest> chests = List.of();
    private Component status;
    private int statusColor;
    private int page, cols, rows, pageSize, cellW, left, top, inner, footer, gridTop;
    private boolean compact;
    private Button previous, next, chestsButton;

    CategoryItemsScreen(CatalogStore catalog, String region, String category, BooleanSupplier valid, Runnable back,
                        Component status, int statusColor) {
        super(Ui.tr("items.title", category));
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
        compact = Layout.compact(frame.height());
        gridTop = top + Layout.categoryGridTop(frame.height(), inner);
        cols = Layout.columns(inner, 132);
        cellW = Math.max(80, inner / cols);
        rows = Layout.rows(footer, gridTop, CELL_HEIGHT);
        pageSize = cols * rows;
        page = Math.min(page, pages() - 1);

        int gap = 4;
        boolean singleRow = compact && inner >= 240;
        int firstAction = top + (compact ? 23 : 34);
        int buttonW = (inner - gap * (singleRow ? 3 : 1)) / (singleRow ? 4 : 2);
        int secondRow = singleRow ? firstAction : firstAction + 23;
        int secondX = singleRow ? left + 2 * (buttonW + gap) : left;
        button("items.add", left, firstAction, buttonW, this::pickItems);
        button("items.add_chests", left + buttonW + gap, firstAction, buttonW, this::pickChests);
        chestsButton = button("items.view_chests", secondX, secondRow, buttonW, this::viewChests);
        button("items.delete_chests", secondX + buttonW + gap, secondRow, buttonW, this::viewChests)
                .active = !chests.isEmpty();
        int nav = Math.min(70, (inner - 84) / 2);
        previous = button("region.previous", left, footer, nav, () -> { page--; updateNavigation(); });
        next = button("region.next", left + nav + 4, footer, nav, () -> { page++; updateNavigation(); });
        button("region.back", left + inner - 76, footer, 76, this::onClose);
        updateNavigation();
        updateButtons();
    }

    private Button button(String key, int x, int y, int w, Runnable click) {
        return addRenderableWidget(MenuTheme.button(Ui.tr(key), ignored -> {
            if (valid.getAsBoolean()) click.run();
            else minecraft.gui.setScreen(null);
        }).bounds(x, y, Math.max(24, w), 20).build());
    }

    private void reload() {
        if (!valid.getAsBoolean()) return;
        try {
            items = catalog.items(region, category);
            chests = catalog.chests(region, category);
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not access category entries", failure);
            status = Ui.tr("items.read_error");
            statusColor = MenuTheme.ERROR;
            items = List.of();
            chests = List.of();
        }
    }

    private void pickItems() {
        if (!valid.getAsBoolean()) return;
        var existing = new HashSet<>(items);
        minecraft.gui.setScreen(new ItemPickerScreen(catalog, region, category, existing, valid, back));
    }

    private void pickChests() {
        if (!valid.getAsBoolean()) return;
        ChestFlow.begin(minecraft, catalog, region, category, back);
    }

    private void viewChests() {
        if (!valid.getAsBoolean()) return;
        minecraft.gui.setScreen(new CategoryChestsScreen(catalog, region, category, valid,
                () -> minecraft.gui.setScreen(new CategoryItemsScreen(catalog, region, category, valid, back,
                        Component.empty(), MenuTheme.MUTED)),
                Component.empty(), MenuTheme.MUTED));
    }

    private int pages() { return items.isEmpty() || pageSize == 0 ? 1 : 1 + (items.size() - 1) / pageSize; }

    private void updateNavigation() {
        previous.active = page > 0;
        next.active = page + 1 < pages();
    }

    private void updateButtons() {
        chestsButton.setMessage(Ui.tr("items.view_chests", chests.size()));
    }

    @Override public void tick() { if (!valid.getAsBoolean()) minecraft.gui.setScreen(null); }
    @Override public void onClose() { if (valid.getAsBoolean()) back.run(); else minecraft.gui.setScreen(null); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        MenuTheme.panel(graphics, left - 12, top, left + inner + 12, footer + 26);
        graphics.centeredText(font, title, width / 2, top + 9, MenuTheme.TEXT);
        if (!compact) line(graphics, Ui.text("categories.region", region), top + 24, MenuTheme.MUTED);
        String summary = status.getString();
        int statusY = gridTop - (compact && inner < 240 ? 11 : 13);
        line(graphics, summary.isEmpty()
                ? (items.isEmpty() ? Ui.text("items.empty") : Ui.text("items.count", items.size()))
                : summary, statusY, statusColor);
        int first = page * pageSize;
        for (int i = 0; i < pageSize && first + i < items.size(); i++) {
            int col = i % cols;
            int row = i / cols;
            int x = left + col * cellW;
            int y = gridTop + row * CELL_HEIGHT;
            String id = items.get(first + i);
            String name = ItemCatalog.displayName(id);
            MenuTheme.slot(graphics, x + 1, y, x + cellW - 2, y + CELL_HEIGHT - 2,
                    (row & 1) == 0 ? MenuTheme.SLOT : MenuTheme.SIDEBAR, false);
            var stack = ItemCatalog.stack(id);
            if (stack != null && !stack.isEmpty()) graphics.item(stack, x + 4, y + 2);
            graphics.text(font, font.plainSubstrByWidth(name, cellW - 28), x + 24, y + 6, MenuTheme.TEXT);
            if (mouseX >= x && mouseX < x + cellW && mouseY >= y && mouseY < y + CELL_HEIGHT - 2) {
                graphics.setTooltipForNextFrame(Component.literal(name + " — " + id), mouseX, mouseY);
            }
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private void line(GuiGraphicsExtractor graphics, String value, int y, int color) {
        graphics.text(font, font.plainSubstrByWidth(value, inner), left, y, color);
    }
}
