package b23.csa.client;

import b23.csa.storage.CatalogStore;
import b23.csa.storage.WarehouseRegion;
import b23.csa.storage.WarehouseRegions;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

final class RegionScreen extends Screen {
    private final WarehouseRegions store;
    private final CatalogStore catalog;
    private final BooleanSupplier valid;
    private final Consumer<String> start;
    private final Runnable back;
    private List<WarehouseRegions.Entry> entries = List.of();
    private Component status;
    private int statusColor;
    private String name = "";
    private boolean naming;
    private int page, rows, left, top, inner, footer, nameInputY;
    private Button previous, next, nextStep;

    RegionScreen(WarehouseRegions store, CatalogStore catalog, BooleanSupplier valid, Consumer<String> start,
                 Runnable back, Component status, int statusColor, boolean startNaming) {
        super(Ui.tr("region.title"));
        this.store = store;
        this.catalog = catalog;
        this.valid = valid;
        this.start = start;
        this.back = back;
        this.status = status;
        this.statusColor = MenuTheme.statusColor(statusColor);
        this.naming = startNaming;
        reload();
    }

    @Override
    protected void init() {
        var frame = Layout.frame(width, height);
        left = frame.left() + 12;
        inner = Math.max(160, frame.width() - 24);
        top = frame.top();
        footer = frame.top() + frame.height() - 26;
        rows = Math.max(1, (footer - (top + 73)) / 22);
        page = Math.min(page, pages() - 1);
        if (naming) {
            nameInputY = top + (Layout.compact(frame.height()) ? 44 : 64);
            var input = MenuTheme.editBox(font, left, nameInputY, inner, 20, Ui.tr("region.name"));
            input.setMaxLength(64);
            input.setHint(Ui.tr("region.name"));
            input.setValue(name);
            addRenderableWidget(input);
            int half = inner / 2 - 3;
            nextStep = button("region.next_step", left, nameInputY + 26, half, this::beginSelection);
            nextStep.active = BindingPanel.validCategory(name);
            button("region.cancel", left + inner - half, nameInputY + 26, half, () -> {
                naming = false;
                status = Component.empty();
                statusColor = MenuTheme.MUTED;
                rebuildWidgets();
            });
            input.setResponder(value -> { name = value; nextStep.active = BindingPanel.validCategory(value); });
            setInitialFocus(input);
        } else {
            button("region.create", left, top + 30, Math.min(152, inner), () -> {
                naming = true;
                status = Component.empty();
                statusColor = MenuTheme.MUTED;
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
        return addRenderableWidget(MenuTheme.button(Ui.tr(key), ignored -> {
            if (valid.getAsBoolean()) click.run();
            else minecraft.gui.setScreen(null);
        }).bounds(x, y, w, 20).build());
    }

    private void beginSelection() {
        String value = name.strip();
        if (!BindingPanel.validCategory(value)) return;
        if (entries.stream().anyMatch(entry -> entry.name().equals(value))) {
            status = Ui.tr("region.duplicate");
            statusColor = MenuTheme.ERROR;
            return;
        }
        status = Component.empty();
        statusColor = MenuTheme.MUTED;
        start.accept(value);
    }

    private void reload() {
        if (!valid.getAsBoolean()) return;
        try { entries = store.list(); }
        catch (IOException failure) {
            log(failure);
            status = Ui.tr("region.read_error");
            statusColor = MenuTheme.ERROR;
            entries = List.of();
        }
    }

    private static void log(IOException failure) {
        System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not access warehouse regions", failure);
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
            int y = top + 70 + i * 22;
            if (event.x() >= left && event.x() < left + inner && event.y() >= y && event.y() < y + 20) {
                openCategories(entries.get(first + i));
                return true;
            }
        }
        return false;
    }

    private void openCategories(WarehouseRegions.Entry entry) {
        if (!valid.getAsBoolean()) return;
        minecraft.gui.setScreen(new RegionCategoriesScreen(catalog, entry.name(), valid,
                () -> minecraft.gui.setScreen(new RegionScreen(store, catalog, valid, start, back,
                        Component.empty(), MenuTheme.MUTED, false)),
                Component.empty(), MenuTheme.MUTED));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        MenuTheme.panel(graphics, left - 12, top, left + inner + 12, footer + 26);
        graphics.centeredText(font, title, width / 2, top + 9, MenuTheme.TEXT);
        if (naming) {
            line(graphics, status.getString(), nameInputY + 52, statusColor);
        } else {
            int createWidth = Math.min(152, inner);
            if (inner >= 330) {
                graphics.text(font, font.plainSubstrByWidth(Ui.text("region.list_hint"), inner - createWidth - 8),
                        left + createWidth + 8, top + 44, MenuTheme.MUTED);
            }
            String summary = status.getString();
            line(graphics, summary.isEmpty() ? Ui.text("region.count", entries.size()) : summary, top + 56, statusColor);
            int start = page * rows;
            for (int i = 0; i < rows && start + i < entries.size(); i++) {
                int y = top + 70 + i * 22;
                var entry = entries.get(start + i);
                String range = entry.region().dimension() + "  " + bounds(entry.region());
                boolean hover = mouseX >= left && mouseX < left + inner && mouseY >= y && mouseY < y + 20;
                MenuTheme.slot(graphics, left, y, left + inner, y + 20, hover ? MenuTheme.SELECTED : MenuTheme.SLOT, hover);
                graphics.text(font, font.plainSubstrByWidth(entry.name(), inner - 12), left + 6, y + 1, MenuTheme.TEXT);
                graphics.text(font, font.plainSubstrByWidth(range, inner - 12), left + 6, y + 10, MenuTheme.MUTED);
                if (hover) {
                    graphics.setTooltipForNextFrame(Component.literal(entry.name() + " — " + range), mouseX, mouseY);
                }
            }
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private void line(GuiGraphicsExtractor graphics, String value, int y, int color) {
        graphics.text(font, font.plainSubstrByWidth(value, inner), left, y, color);
    }

    private static String bounds(WarehouseRegion region) {
        return "(" + region.minX() + ", " + region.minY() + ", " + region.minZ() + ") — ("
                + region.maxX() + ", " + region.maxY() + ", " + region.maxZ() + ")";
    }
}
