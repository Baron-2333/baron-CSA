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
    private static final int ROW_HEIGHT = 22;
    private final CatalogStore catalog;
    private final String region;
    private final String category;
    private final BooleanSupplier valid;
    private final Runnable back;
    private List<CatalogStore.BoundChest> chests = List.of();
    private Component status;
    private int statusColor;
    private int page, rows, left, top, inner, footer;
    private Button previous, next;

    CategoryChestsScreen(CatalogStore catalog, String region, String category, BooleanSupplier valid, Runnable back,
                         Component status, int statusColor) {
        super(Ui.tr("chests.title"));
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
        var frame = Layout.frame(width, height);
        left = frame.left() + 12;
        inner = Math.max(160, frame.width() - 24);
        top = frame.top();
        footer = frame.top() + frame.height() - 26;
        rows = Math.max(1, (footer - (top + 72) - 2) / ROW_HEIGHT);
        page = Math.min(page, pages() - 1);
        int nav = Math.min(70, (inner - 84) / 2);
        previous = button("region.previous", left, footer, nav, () -> { page--; updateNavigation(); });
        next = button("region.next", left + nav + 4, footer, nav, () -> { page++; updateNavigation(); });
        updateNavigation();
        int firstRow = page * rows;
        for (int i = 0; i < rows && firstRow + i < chests.size(); i++) {
            var chest = chests.get(firstRow + i);
            addRenderableWidget(Button.builder(Ui.tr("chests.remove"), ignored -> remove(chest.key()))
                    .bounds(left + inner - 64, top + 72 + i * ROW_HEIGHT + 1, 56, 20).build());
        }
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
        try { chests = catalog.chests(region, category); }
        catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read category chests", failure);
            status = Ui.tr("chests.read_error");
            statusColor = RegionFlow.ERROR_COLOR;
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
            statusColor = RegionFlow.ERROR_COLOR;
            return;
        }
        status = Ui.tr("chests.removed");
        statusColor = RegionFlow.SUCCESS_COLOR;
        reload();
        rebuildWidgets();
    }

    private int pages() { return chests.isEmpty() ? 1 : 1 + (chests.size() - 1) / rows; }
    private void updateNavigation() { previous.active = page > 0; next.active = page + 1 < pages(); }

    @Override public void tick() { if (!valid.getAsBoolean()) minecraft.gui.setScreen(null); }
    @Override public void onClose() { if (valid.getAsBoolean()) back.run(); else minecraft.gui.setScreen(null); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(left - 12, top, left + inner + 12, footer + 26, 0xEE18212B);
        graphics.fill(left - 12, top, left + inner + 12, top + 2, 0xFF62BF94);
        graphics.centeredText(font, title, width / 2, top + 9, 0xFFFFFFFF);
        line(graphics, Ui.text("categories.region", region) + " · " + category, top + 24, 0xFFB9C9D8);
        String summary = status.getString();
        line(graphics, summary.isEmpty()
                ? (chests.isEmpty() ? Ui.text("chests.empty") : Ui.text("chests.count", chests.size()))
                : summary, top + 56, statusColor);
        int first = page * rows;
        for (int i = 0; i < rows && first + i < chests.size(); i++) {
            int y = top + 72 + i * ROW_HEIGHT;
            String text = position(chests.get(first + i));
            graphics.fill(left, y, left + inner, y + ROW_HEIGHT - 2, (i & 1) == 0 ? 0xFF263646 : 0xFF212E3D);
            graphics.text(font, font.plainSubstrByWidth(text, inner - 76), left + 5, y + 6, 0xFFE5ECF2);
            if (mouseX >= left && mouseX < left + inner - 68 && mouseY >= y && mouseY < y + ROW_HEIGHT - 2) {
                graphics.setTooltipForNextFrame(Component.literal(text), mouseX, mouseY);
            }
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private static String position(CatalogStore.BoundChest chest) {
        var key = chest.key();
        return ChestFlow.kindLabel(chest.kind()) + "  " + key.dimension() + "  ("
                + key.x() + ", " + key.y() + ", " + key.z() + ")";
    }

    private void line(GuiGraphicsExtractor graphics, String value, int y, int color) {
        graphics.text(font, font.plainSubstrByWidth(value, inner), left, y, color);
    }
}
