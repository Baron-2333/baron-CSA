package b23.csa.client;

import b23.csa.storage.CatalogStore;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

final class ItemPickerScreen extends AppearanceScreenBase {
    private static final int CELL_HEIGHT = 22;
    private final CatalogStore catalog;
    private final String region;
    private final String category;
    private final Set<String> existing;
    private final BooleanSupplier valid;
    private final Runnable backToCategories;
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();
    private final List<ItemIndex.Entry> all;
    private List<ItemIndex.Entry> filtered;
    private String query = "";
    private Component error = Component.empty();
    private int page, cols, pageSize, cellW, left, top, inner, addRow, footerRow, gridTop, countY;
    private boolean compact;
    private Button previous, next, addButton, selectPage;

    ItemPickerScreen(CatalogStore catalog, String region, String category, Set<String> existing,
                     BooleanSupplier valid, Runnable backToCategories) {
        super(Ui.tr("picker.title"));
        this.catalog = catalog;
        this.region = region;
        this.category = category;
        this.existing = existing;
        this.valid = valid;
        this.backToCategories = backToCategories;
        this.all = ItemIndex.pickerEntries(ItemCatalog.entries(),
                PickerSettings.showCreative(Minecraft.getInstance().gameDirectory.toPath()));
        this.filtered = all;
    }

    private CategoryItemsScreen categoryScreen(Component status, int color) {
        return new CategoryItemsScreen(catalog, region, category, valid, backToCategories, status, color);
    }

    @Override
    protected void initMenu() {
        var frame = Layout.frame(width, height);
        left = frame.left() + 12;
        inner = Math.max(160, frame.width() - 24);
        top = frame.top();
        footerRow = frame.top() + frame.height() - 26;
        addRow = footerRow - 24;
        compact = Layout.compact(frame.height());
        gridTop = top + (compact ? 62 : 76);
        countY = top + (compact ? 52 : 63);
        cols = Layout.columns(inner, 132);
        cellW = Math.max(80, inner / cols);
        int rows = Math.max(0, (addRow - gridTop - (compact ? 0 : 2)) / CELL_HEIGHT);
        pageSize = cols * rows;
        page = Math.min(page, pages() - 1);

        var search = MenuTheme.editBox(font, left, top + (compact ? 30 : 40), inner, 20, Ui.tr("picker.search"));
        search.setMaxLength(64);
        search.setHint(Ui.tr("picker.search"));
        search.setValue(query);
        addRenderableWidget(search);
        search.setResponder(value -> {
            query = value;
            filtered = ItemIndex.filter(all, value);
            page = 0;
            updateButtons();
        });
        setInitialFocus(search);

        int addWidth = Math.min(172, inner / 2);
        addButton = button(Ui.tr("picker.add", selected.size()), left, addRow, addWidth, this::addSelected);
        selectPage = button(Ui.tr("picker.select_page"), left + addWidth + 4, addRow, Math.max(70, inner - addWidth - 4), this::selectPage);
        int nav = Math.min(70, (inner - 84) / 2);
        previous = button(Ui.tr("region.previous"), left, footerRow, nav, () -> { page--; updateButtons(); });
        next = button(Ui.tr("region.next"), left + nav + 4, footerRow, nav, () -> { page++; updateButtons(); });
        button(Ui.tr("region.back"), left + inner - 76, footerRow, 76, this::onClose);
        updateButtons();
    }

    private Button button(Component label, int x, int y, int w, Runnable click) {
        return addRenderableWidget(MenuTheme.button(label, ignored -> {
            if (valid.getAsBoolean()) click.run();
            else minecraft.gui.setScreen(null);
        }).bounds(x, y, Math.max(24, w), 20).build());
    }

    private void updateButtons() {
        addButton.setMessage(Ui.tr("picker.add", selected.size()));
        addButton.active = !selected.isEmpty();
        selectPage.active = pageEntries().stream().anyMatch(entry -> !existing.contains(entry.id()));
        previous.active = page > 0;
        next.active = page + 1 < pages();
    }

    private List<ItemIndex.Entry> pageEntries() {
        int first = page * pageSize;
        int last = Math.min(filtered.size(), first + pageSize);
        if (first >= last) return List.of();
        return filtered.subList(first, last);
    }

    private void selectPage() {
        for (ItemIndex.Entry entry : pageEntries()) {
            if (!existing.contains(entry.id())) selected.add(entry.id());
        }
        updateButtons();
    }

    private void addSelected() {
        if (selected.isEmpty()) return;
        int added;
        try {
            added = catalog.addItems(region, category, new ArrayList<>(selected));
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not add items to category", failure);
            error = Ui.tr("items.write_error");
            return;
        }
        minecraft.gui.setScreen(categoryScreen(Ui.tr("items.added", added), MenuTheme.SUCCESS));
    }

    @Override public void tick() { if (!valid.getAsBoolean()) minecraft.gui.setScreen(null); }
    @Override public void onClose() {
        if (valid.getAsBoolean()) minecraft.gui.setScreen(categoryScreen(Component.empty(), MenuTheme.MUTED));
        else minecraft.gui.setScreen(null);
    }

    @Override
    protected boolean menuClick(MouseButtonEvent event, boolean doubleClick) {
        if (super.menuClick(event, doubleClick)) return true;
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        int first = page * pageSize;
        for (int i = 0; i < pageSize && first + i < filtered.size(); i++) {
            int x = left + (i % cols) * cellW;
            int y = gridTop + (i / cols) * CELL_HEIGHT;
            if (event.x() >= x && event.x() < x + cellW && event.y() >= y && event.y() < y + CELL_HEIGHT - 2) {
                String id = filtered.get(first + i).id();
                if (!existing.contains(id)) {
                    if (!selected.remove(id)) selected.add(id);
                    updateButtons();
                }
                return true;
            }
        }
        return false;
    }

    @Override
    protected void drawMenu(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        MenuTheme.panel(graphics, left - 12, top, left + inner + 12, footerRow + 26);
        MenuTheme.centeredText(graphics, font, title, width / 2, top + 9, MenuTheme.TEXT);
        line(graphics, Ui.text("categories.region", region) + " · " + category, top + (compact ? 20 : 24), MenuTheme.MUTED);
        int first = page * pageSize;
        String errorText = error.getString();
        String count = Ui.text("picker.count", filtered.size(), selected.size(), page + 1, pages());
        MenuTheme.text(graphics, font, MenuTheme.fit(font, errorText.isEmpty() ? count : errorText, inner), left, countY,
                errorText.isEmpty() ? MenuTheme.MUTED : MenuTheme.ERROR);
        if (filtered.isEmpty() && gridTop + font.lineHeight + 4 < addRow) {
            MenuTheme.centeredText(graphics, font, Ui.tr("picker.empty"), width / 2, gridTop + 4, MenuTheme.MUTED);
        }
        for (int i = 0; i < pageSize && first + i < filtered.size(); i++) {
            int col = i % cols;
            int row = i / cols;
            int x = left + col * cellW;
            int y = gridTop + row * CELL_HEIGHT;
            var entry = filtered.get(first + i);
            boolean inCategory = existing.contains(entry.id());
            boolean picked = selected.contains(entry.id());
            boolean hover = mouseX >= x && mouseX < x + cellW && mouseY >= y && mouseY < y + CELL_HEIGHT - 2;
            int face = picked ? MenuTheme.SELECTED : (row & 1) == 0 ? MenuTheme.SLOT : MenuTheme.SIDEBAR;
            MenuTheme.slot(graphics, x + 1, y, x + cellW - 2, y + CELL_HEIGHT - 2, face, picked || (hover && !inCategory));
            var stack = ItemCatalog.stack(entry.id());
            if (stack != null && !stack.isEmpty()) MenuTheme.item(graphics, stack, x + 4, y + 2);
            String name = ItemCatalog.displayName(entry.id());
            int color = inCategory ? MenuTheme.MUTED : MenuTheme.TEXT;
            MenuTheme.text(graphics, font, MenuTheme.fit(font, name, cellW - MenuTheme.itemLabelOffset() - 4), x + MenuTheme.itemLabelOffset(), y + 6, color);
            if (hover) {
                String suffix = inCategory ? " (" + Ui.text("picker.mark_added") + ")" : "";
                MenuTheme.tooltip(graphics, Component.literal(
                        entry.zh() + " / " + entry.en() + " — " + entry.id() + suffix), mouseX, mouseY);
            }
        }
        super.drawMenu(graphics, mouseX, mouseY, partialTick);
    }

    private void line(GuiGraphicsExtractor graphics, String value, int y, int color) {
        MenuTheme.text(graphics, font, MenuTheme.fit(font, value, inner), left, y, color);
    }

    private int pages() { return filtered.isEmpty() || pageSize == 0 ? 1 : 1 + (filtered.size() - 1) / pageSize; }
}
