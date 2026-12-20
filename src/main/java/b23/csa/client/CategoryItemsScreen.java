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
    private final CatalogStore catalog;
    private final String region;
    private final String category;
    private final BooleanSupplier valid;
    private final Runnable back;
    private List<String> items = List.of();
    private Component status;
    private int statusColor;
    private int page, rows, left, top, inner, footer;
    private Button previous, next;

    CategoryItemsScreen(CatalogStore catalog, String region, String category, BooleanSupplier valid, Runnable back,
                        Component status, int statusColor) {
        super(Ui.tr("items.title", category));
        this.catalog = catalog;
        this.region = region;
        this.category = category;
        this.valid = valid;
        this.back = back;
        this.status = status;
        this.statusColor = statusColor;
        reload();
    }

    @Override
    protected void init() {
        inner = Math.min(440, width - 28);
        left = (width - inner) / 2;
        int panelHeight = Math.min(300, height - 12);
        top = (height - panelHeight) / 2;
        footer = top + panelHeight - 27;
        rows = Math.max(1, (footer - (top + 76) - 3) / 14);
        page = Math.min(page, pages() - 1);
        button("items.add", left, top + 38, Math.min(152, inner), this::pickItems);
        int nav = Math.min(70, (inner - 84) / 2);
        previous = button("region.previous", left, footer, nav, () -> { page--; updateNavigation(); });
        next = button("region.next", left + nav + 4, footer, nav, () -> { page++; updateNavigation(); });
        updateNavigation();
        button("region.back", left + inner - 76, footer, 76, this::onClose);
    }

    private Button button(String key, int x, int y, int w, Runnable click) {
        return addRenderableWidget(Button.builder(Ui.tr(key), ignored -> {
            if (valid.getAsBoolean()) click.run();
            else minecraft.gui.setScreen(null);
        }).bounds(x, y, w, 20).build());
    }

    private void reload() {
        if (!valid.getAsBoolean()) return;
        try { items = catalog.items(region, category); }
        catch (IOException failure) {
            log(failure);
            status = Ui.tr("items.read_error");
            statusColor = RegionFlow.ERROR_COLOR;
            items = List.of();
        }
    }

    private void pickItems() {
        if (!valid.getAsBoolean()) return;
        var existing = new HashSet<>(items);
        minecraft.gui.setScreen(new ItemPickerScreen(catalog, region, category, existing, valid, back));
    }

    private static void log(IOException failure) {
        System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not access category items", failure);
    }

    private int pages() { return items.isEmpty() ? 1 : 1 + (items.size() - 1) / rows; }
    private void updateNavigation() { previous.active = page > 0; next.active = page + 1 < pages(); }

    @Override public void tick() { if (!valid.getAsBoolean()) minecraft.gui.setScreen(null); }
    @Override public void onClose() { if (valid.getAsBoolean()) back.run(); else minecraft.gui.setScreen(null); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(left - 8, top, left + inner + 8, footer + 26, 0xEE18212B);
        graphics.fill(left - 8, top, left + inner + 8, top + 2, 0xFF62BF94);
        graphics.centeredText(font, title, width / 2, top + 9, 0xFFFFFFFF);
        line(graphics, Ui.text("categories.region", region), top + 24, 0xFFB9C9D8);
        String summary = status.getString();
        line(graphics, summary.isEmpty()
                ? (items.isEmpty() ? Ui.text("items.empty") : Ui.text("items.count", items.size()))
                : summary, top + 62, statusColor);
        int first = page * rows;
        for (int i = 0; i < rows && first + i < items.size(); i++) {
            int y = top + 76 + i * 14;
            String id = items.get(first + i);
            String name = ItemCatalog.displayName(id);
            graphics.fill(left, y - 1, left + inner, y + 12, (i & 1) == 0 ? 0xFF263646 : 0xFF212E3D);
            graphics.text(font, font.plainSubstrByWidth(name, inner - 10), left + 5, y + 2, 0xFFE5ECF2);
            if (mouseX >= left && mouseX < left + inner && mouseY >= y - 1 && mouseY < y + 12) {
                graphics.setTooltipForNextFrame(Component.literal(name + " — " + id), mouseX, mouseY);
            }
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private void line(GuiGraphicsExtractor graphics, String value, int y, int color) {
        graphics.text(font, font.plainSubstrByWidth(value, inner), left, y, color);
    }
}
