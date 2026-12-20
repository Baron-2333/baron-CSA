package b23.csa.client;

import b23.csa.storage.CatalogStore;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

final class RegionCategoriesScreen extends Screen {
    private final CatalogStore catalog;
    private final String region;
    private final BooleanSupplier valid;
    private final Runnable back;
    private List<CatalogStore.Category> entries = List.of();
    private Component status;
    private int statusColor;
    private String name = "";
    private boolean naming;
    private int page, rows, left, top, inner, footer;
    private Button previous, next, confirm;

    RegionCategoriesScreen(CatalogStore catalog, String region, BooleanSupplier valid, Runnable back,
                           Component status, int statusColor) {
        super(Ui.tr("categories.title"));
        this.catalog = catalog;
        this.region = region;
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
        rows = Math.max(1, (footer - (top + 76) - 2) / 22);
        page = Math.min(page, pages() - 1);
        if (naming) {
            var input = new EditBox(font, left, top + 64, inner, 20, Ui.tr("categories.name"));
            input.setMaxLength(64);
            input.setHint(Ui.tr("categories.name"));
            input.setValue(name);
            addRenderableWidget(input);
            int half = inner / 2 - 3;
            confirm = button("categories.create_confirm", left, top + 90, half, this::create);
            confirm.active = BindingPanel.validCategory(name);
            button("region.cancel", left + inner - half, top + 90, half, () -> {
                naming = false;
                status = Component.empty();
                statusColor = RegionFlow.STATUS_COLOR;
                rebuildWidgets();
            });
            input.setResponder(value -> { name = value; confirm.active = BindingPanel.validCategory(value); });
            setInitialFocus(input);
        } else {
            button("categories.create", left, top + 38, Math.min(152, inner), () -> {
                naming = true;
                status = Component.empty();
                statusColor = RegionFlow.STATUS_COLOR;
                rebuildWidgets();
            });
            int nav = Math.min(70, (inner - 84) / 2);
            previous = button("region.previous", left, footer, nav, () -> { page--; updateNavigation(); });
            next = button("region.next", left + nav + 4, footer, nav, () -> { page++; updateNavigation(); });
            updateNavigation();
        }
        button("region.back", left + inner - 76, footer, 76, this::onClose);
    }

    private Button button(String key, int x, int y, int w, Runnable click) {
        return addRenderableWidget(Button.builder(Ui.tr(key), ignored -> {
            if (valid.getAsBoolean()) click.run();
            else minecraft.gui.setScreen(null);
        }).bounds(x, y, w, 20).build());
    }

    private void create() {
        String value = name.strip();
        if (!BindingPanel.validCategory(value)) return;
        if (entries.stream().anyMatch(entry -> entry.name().equals(value))) {
            status = Ui.tr("categories.duplicate");
            statusColor = RegionFlow.ERROR_COLOR;
            return;
        }
        try {
            if (!catalog.createCategory(region, value)) {
                status = Ui.tr("categories.duplicate");
                statusColor = RegionFlow.ERROR_COLOR;
                return;
            }
        } catch (IOException failure) {
            log(failure);
            status = Ui.tr("categories.write_error");
            statusColor = RegionFlow.ERROR_COLOR;
            return;
        }
        naming = false;
        name = "";
        status = Ui.tr("categories.created", value);
        statusColor = RegionFlow.SUCCESS_COLOR;
        reload();
        rebuildWidgets();
    }

    private void reload() {
        if (!valid.getAsBoolean()) return;
        try { entries = catalog.categories(region); }
        catch (IOException failure) {
            log(failure);
            status = Ui.tr("categories.read_error");
            statusColor = RegionFlow.ERROR_COLOR;
            entries = List.of();
        }
    }

    private static void log(IOException failure) {
        System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not access warehouse categories", failure);
    }

    private int pages() { return entries.isEmpty() ? 1 : 1 + (entries.size() - 1) / rows; }
    private void updateNavigation() { previous.active = page > 0; next.active = page + 1 < pages(); }

    @Override public void tick() { if (!valid.getAsBoolean()) minecraft.gui.setScreen(null); }
    @Override public void onClose() { if (valid.getAsBoolean()) back.run(); else minecraft.gui.setScreen(null); }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        if (naming || event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        int first = page * rows;
        for (int i = 0; i < rows && first + i < entries.size(); i++) {
            int y = top + 76 + i * 22;
            if (event.x() >= left && event.x() < left + inner && event.y() >= y && event.y() < y + 20) {
                openCategory(entries.get(first + i).name());
                return true;
            }
        }
        return false;
    }

    private void openCategory(String category) {
        if (!valid.getAsBoolean()) return;
        minecraft.gui.setScreen(new CategoryItemsScreen(catalog, region, category, valid,
                () -> minecraft.gui.setScreen(new RegionCategoriesScreen(catalog, region, valid, back,
                        Component.empty(), RegionFlow.STATUS_COLOR)),
                Component.empty(), RegionFlow.STATUS_COLOR));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(left - 12, top, left + inner + 12, footer + 26, 0xEE18212B);
        graphics.fill(left - 12, top, left + inner + 12, top + 2, 0xFF62BF94);
        graphics.centeredText(font, title, width / 2, top + 9, 0xFFFFFFFF);
        line(graphics, Ui.text("categories.region", region), top + 24, 0xFFB9C9D8);
        if (naming) {
            line(graphics, status.getString(), top + 116, statusColor);
        } else {
            String summary = status.getString();
            String text = summary.isEmpty() ? Ui.text("categories.count", entries.size()) : summary;
            line(graphics, text, top + 62, statusColor);
            if (entries.isEmpty() && summary.isEmpty()) {
                line(graphics, Ui.text("categories.empty"), top + 82, 0xFF7F93A6);
            }
            int first = page * rows;
            for (int i = 0; i < rows && first + i < entries.size(); i++) {
                int y = top + 76 + i * 22;
                var entry = entries.get(first + i);
                line(graphics, entry.name(), y, 0xFFFFFFFF);
                line(graphics, Ui.text("categories.items_count", entry.itemCount()), y + 10, 0xFFB9C9D8);
                if (mouseX >= left && mouseX < left + inner && mouseY >= y && mouseY < y + 20) {
                    graphics.setTooltipForNextFrame(Component.literal(entry.name() + " — " + entry.itemCount()), mouseX, mouseY);
                }
            }
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private void line(GuiGraphicsExtractor graphics, String value, int y, int color) {
        graphics.text(font, font.plainSubstrByWidth(value, inner), left, y, color);
    }
}
