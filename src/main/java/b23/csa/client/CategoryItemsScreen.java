package b23.csa.client;

import b23.csa.storage.CatalogStore;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

final class CategoryItemsScreen extends AppearanceScreenBase {
    private static final int CELL_HEIGHT = 22;
    private final CatalogStore catalog;
    private final String region;
    private String category;
    private final BooleanSupplier valid;
    private final Runnable back;
    private final WarehouseItemView.Removal removal = new WarehouseItemView.Removal();
    private List<String> items = List.of();
    private List<CatalogStore.BoundChest> chests = List.of();
    private Component status;
    private int statusColor;
    private int page, cols, pageSize, cellW, left, top, inner, footer, gridTop;
    private boolean readFailed;
    private boolean renaming;
    private EditBox renameInput;
    private Button renameSave;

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

    @Override protected void initMenu() {
        if (!valid.getAsBoolean()) return;
        var frame = Layout.frame(width, height);
        left = frame.left() + 12;
        inner = Math.max(160, frame.width() - 24);
        top = frame.top();
        footer = top + frame.height() - 26;
        var layout = Layout.categoryRules(left, top, inner, footer);
        gridTop = layout.gridTop();
        cols = Layout.columns(inner, 132);
        cellW = inner / cols;
        pageSize = cols * layout.rows();
        var visiblePage = WarehouseItemView.rulePage(items, page, pageSize);
        page = visiblePage.number();
        if (renaming) {
            var input = MenuTheme.editBox(font, left, top + 4, Math.max(80, inner - 112), 18, Ui.tr("categories.name"));
            input.setMaxLength(64); input.setHint(Ui.tr("categories.name")); input.setValue(renameInput == null ? category : renameInput.getValue());
            renameInput = addRenderableWidget(input);
            int right = left + inner - 108;
            renameSave = button(Ui.tr("items.rename_confirm"), new Layout.Rect(right, top + 4, 52, 18), this::renameCategory);
            button(Ui.tr("items.rename_cancel"), new Layout.Rect(right + 56, top + 4, 52, 18), () -> { renaming = false; renameInput = null; renameSave = null; rebuildWidgets(); });
            input.setResponder(value -> { if (renameSave != null) renameSave.active = BindingPanel.validCategory(value); });
            renameSave.active = BindingPanel.validCategory(input.getValue()); setInitialFocus(input);
        } else {
            button(Ui.tr("items.rename"), new Layout.Rect(left + inner - 90, top + 4, 90, 18), () -> { renaming = true; status = Component.empty(); statusColor = MenuTheme.MUTED; rebuildWidgets(); });
        }
        button(Ui.tr("items.add"), layout.actions().get(0), this::pickItems).active = !readFailed;
        button(Ui.tr("items.add_chests"), layout.actions().get(1), this::pickChests).active = !readFailed;
        button(Ui.tr("items.view_chests", chests.size()), layout.actions().get(2), this::viewChests);
        button(Ui.tr("items.delete_chests"), layout.actions().get(3), this::viewChests).active = !chests.isEmpty();
        int selected = removal.targets(items).size();
        boolean armed = removal.armed();
        var remove = button(Ui.tr("items.remove_selected", selected), layout.remove(), this::removeItems);
        remove.active = selected > 0 && !readFailed && !armed;
        remove.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Ui.tr("items.remove_rules_only")));
        // Use a different hit target so a double-click cannot authorize deletion.
        var confirm = button(Ui.tr("items.remove_confirm", selected), layout.confirm(), this::removeItems);
        confirm.active = armed && selected > 0 && !readFailed;
        confirm.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Ui.tr("items.remove_rules_only")));
        button(Ui.tr("items.remove_cancel"), layout.cancel(), () -> {
            removal.clear(); status = Component.empty(); statusColor = MenuTheme.MUTED; rebuildWidgets();
        }).active = selected > 0;
        int nav = Math.min(60, (inner - 100) / 2);
        button(Ui.tr("region.previous"), new Layout.Rect(left, footer, nav, 20), () -> {
            page--; disarm(); rebuildWidgets();
        }).active = page > 0;
        button(Ui.tr("region.next"), new Layout.Rect(left + nav + 4, footer, nav, 20), () -> {
            page++; disarm(); rebuildWidgets();
        }).active = page + 1 < pages();
        button(Ui.tr("region.back"), new Layout.Rect(left + inner - 76, footer, 76, 20), this::onClose);
        for (int i = 0; i < visiblePage.items().size(); i++) {
            String id = visiblePage.items().get(i);
            int bx = left + (i % cols) * cellW + cellW - 21;
            int by = gridTop + (i / cols) * CELL_HEIGHT;
            var select = button(Component.literal(removal.contains(id) ? "✓" : "+"),
                    new Layout.Rect(bx, by + 1, 18, 18), () -> {
                        disarm(); removal.toggle(id, items); rebuildWidgets();
                    });
            select.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Ui.tr("items.remove_select", ItemCatalog.displayName(id))));
        }
    }

    private Button button(Component label, Layout.Rect bounds, Runnable click) {
        return addRenderableWidget(MenuTheme.button(label, source -> {
            if (minecraft.gui.screen() != this || !children().contains(source)) return;
            if (valid.getAsBoolean()) click.run();
            else minecraft.gui.setScreen(null);
        }).bounds(bounds.x(), bounds.y(), bounds.width(), bounds.height()).build());
    }

    private void disarm() {
        if (removal.armed()) {
            removal.disarm();
            status = Component.empty();
            statusColor = MenuTheme.MUTED;
        }
    }

    private void removeItems() {
        if (!valid.getAsBoolean() || readFailed) return;
        var targets = removal.request(items);
        if (targets.isEmpty()) {
            if (removal.armed()) {
                status = Ui.tr("items.remove_rules_only");
                statusColor = MenuTheme.ERROR;
                rebuildWidgets();
            }
            return;
        }
        try {
            int count = catalog.removeItems(region, category, targets);
            removal.clear();
            reload();
            if (!readFailed) { status = Ui.tr("items.removed", count); statusColor = MenuTheme.SUCCESS; }
        } catch (IOException | IllegalArgumentException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not remove category item rules", failure);
            status = Ui.tr("items.write_error");
            statusColor = MenuTheme.ERROR;
        }
        rebuildWidgets(); // Clamp last-page deletion and bind every row to its current id.
    }

    private void reload() {
        if (!valid.getAsBoolean()) return;
        readFailed = false;
        try {
            items = catalog.items(region, category);
            chests = catalog.chests(region, category);
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not access category entries", failure);
            status = Ui.tr("items.read_error");
            statusColor = MenuTheme.ERROR;
            readFailed = true;
            items = List.of(); chests = List.of();
        }
    }

    private void renameCategory() {
        if (!valid.getAsBoolean() || readFailed || renameInput == null) return;
        String value = renameInput.getValue().strip();
        if (!BindingPanel.validCategory(value)) return;
        try {
            if (!catalog.renameCategory(region, category, value)) {
                status = Ui.tr("categories.duplicate"); statusColor = MenuTheme.ERROR; return;
            }
            category = value;
            renaming = false; renameInput = null; renameSave = null;
            removal.clear(); page = 0; status = Ui.tr("categories.created", value); statusColor = MenuTheme.SUCCESS;
            reload(); rebuildWidgets();
        } catch (IOException | IllegalArgumentException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not rename category", failure);
            status = Ui.tr("categories.write_error"); statusColor = MenuTheme.ERROR;
        }
    }

    private void pickItems() {
        minecraft.gui.setScreen(new ItemPickerScreen(catalog, region, category, new HashSet<>(items), valid, back));
    }
    private void pickChests() { ChestFlow.begin(minecraft, catalog, region, category, back); }
    private void viewChests() {
        minecraft.gui.setScreen(new CategoryChestsScreen(catalog, region, category, valid,
                () -> minecraft.gui.setScreen(new CategoryItemsScreen(catalog, region, category, valid, back,
                        Component.empty(), MenuTheme.MUTED)), Component.empty(), MenuTheme.MUTED));
    }
    private int pages() { return items.isEmpty() || pageSize == 0 ? 1 : 1 + (items.size() - 1) / pageSize; }
    @Override public void tick() { if (!valid.getAsBoolean()) minecraft.gui.setScreen(null); }
    @Override public void onClose() {
        if (!valid.getAsBoolean()) minecraft.gui.setScreen(null);
        else if (removal.armed()) { disarm(); rebuildWidgets(); }
        else back.run();
    }

    @Override protected void drawMenu(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        MenuTheme.panel(graphics, left - 12, top, left + inner + 12, footer + 26);
        SmoothLabels.draw(graphics, Ui.text("items.title", category), left, top + 5,
                Math.max(1, inner - 100), 16, MenuTheme.ink(MenuTheme.TEXT), false, 1.25f * MenuTheme.textScale());
        SmoothLabels.draw(graphics, Ui.text("categories.region", region), left, top + 21,
                inner, 15, MenuTheme.ink(MenuTheme.MUTED), false, 1.15f * MenuTheme.textScale());
        String summary = status.getString();
        line(graphics, summary.isEmpty() ? (items.isEmpty() ? Ui.text("items.empty") : Ui.text("items.count", items.size()))
                : summary, gridTop - 11, statusColor);
        if (!summary.isEmpty() && mouseX >= left && mouseX < left + inner && mouseY >= gridTop - 11 && mouseY < gridTop)
            MenuTheme.tooltip(graphics, status, mouseX, mouseY);
        int first = page * pageSize;
        for (int i = 0; i < pageSize && first + i < items.size(); i++) {
            int bx = left + (i % cols) * cellW;
            int by = gridTop + (i / cols) * CELL_HEIGHT;
            String id = items.get(first + i);
            String name = ItemCatalog.displayName(id);
            boolean selected = removal.contains(id);
            MenuTheme.slot(graphics, bx + 1, by, bx + cellW - 2, by + CELL_HEIGHT - 2,
                    selected ? MenuTheme.SELECTED : MenuTheme.SLOT, selected);
            var stack = ItemCatalog.stack(id);
            if (stack != null && !stack.isEmpty()) MenuTheme.item(graphics, stack, bx + 4, by + 2);
            MenuTheme.text(graphics, font, MenuTheme.fit(font, name, cellW - MenuTheme.itemLabelOffset() - 25), bx + MenuTheme.itemLabelOffset(), by + 6, MenuTheme.TEXT);
            if (mouseX >= bx && mouseX < bx + cellW - 22 && mouseY >= by && mouseY < by + CELL_HEIGHT - 2)
                MenuTheme.tooltip(graphics, Component.literal(name + " — " + id), mouseX, mouseY);
        }
        super.drawMenu(graphics, mouseX, mouseY, partialTick);
    }
    private void line(GuiGraphicsExtractor graphics, String value, int y, int color) {
        MenuTheme.text(graphics, font, MenuTheme.fit(font, value, inner), left, y, color);
    }
}
