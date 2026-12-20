package b23.csa.client;

import b23.csa.storage.CatalogStore;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

final class ItemPickerScreen extends Screen {
    private final CatalogStore catalog;
    private final String region;
    private final String category;
    private final Set<String> existing;
    private final BooleanSupplier valid;
    private final Runnable back;
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();
    private final List<ItemIndex.Entry> all;
    private List<ItemIndex.Entry> filtered;
    private String query = "";
    private Component error = Component.empty();
    private int page, rows, left, top, inner, footer, addRow, footerRow;
    private Button previous, next, addButton, selectPage;

    ItemPickerScreen(CatalogStore catalog, String region, String category, Set<String> existing,
                     BooleanSupplier valid, Runnable back) {
        super(Ui.tr("picker.title"));
        this.catalog = catalog;
        this.region = region;
        this.category = category;
        this.existing = existing;
        this.valid = valid;
        this.back = back;
        this.all = ItemCatalog.entries();
        this.filtered = all;
    }

    @Override
    protected void init() {
        inner = Math.min(440, width - 28);
        left = (width - inner) / 2;
        int panelHeight = Math.min(320, height - 12);
        top = (height - panelHeight) / 2;
        footerRow = top + panelHeight - 26;
        addRow = footerRow - 24;
        rows = Math.max(1, (addRow - (top + 76) - 2) / 14);
        page = Math.min(page, pages() - 1);

        var search = new EditBox(font, left, top + 40, inner, 20, Ui.tr("picker.search"));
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
        addButton = button(left, addRow, addWidth, this::addSelected);
        selectPage = button(left + addWidth + 4, addRow, Math.max(70, inner - addWidth - 4), this::selectPage);
        int nav = Math.min(70, (inner - 84) / 2);
        previous = button(left, footerRow, nav, () -> { page--; updateButtons(); });
        next = button(left + nav + 4, footerRow, nav, () -> { page++; updateButtons(); });
        button(left + inner - 76, footerRow, 76, this::onClose);
        updateButtons();
    }

    private Button button(int x, int y, int w, Runnable click) {
        return addRenderableWidget(Button.builder(Component.empty(), ignored -> {
            if (valid.getAsBoolean()) click.run();
            else minecraft.gui.setScreen(null);
        }).bounds(x, y, w, 20).build());
    }

    private void updateButtons() {
        addButton.setMessage(Ui.tr("picker.add", selected.size()));
        addButton.active = !selected.isEmpty();
        selectPage.setMessage(Ui.tr("picker.select_page"));
        selectPage.active = pageEntries().stream().anyMatch(entry -> !existing.contains(entry.id()));
        previous.setMessage(Ui.tr("region.previous"));
        previous.active = page > 0;
        next.setMessage(Ui.tr("region.next"));
        next.active = page + 1 < pages();
    }

    private List<ItemIndex.Entry> pageEntries() {
        int first = page * rows;
        int last = Math.min(filtered.size(), first + rows);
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
        minecraft.gui.setScreen(new CategoryItemsScreen(catalog, region, category, valid, back,
                Ui.tr("items.added", added), RegionFlow.SUCCESS_COLOR));
    }

    @Override public void tick() { if (!valid.getAsBoolean()) minecraft.gui.setScreen(null); }
    @Override public void onClose() { if (valid.getAsBoolean()) back.run(); else minecraft.gui.setScreen(null); }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        int first = page * rows;
        for (int i = 0; i < rows && first + i < filtered.size(); i++) {
            int y = top + 76 + i * 14;
            if (event.x() >= left && event.x() < left + inner && event.y() >= y - 1 && event.y() < y + 12) {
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
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(left - 8, top, left + inner + 8, footerRow + 26, 0xEE18212B);
        graphics.fill(left - 8, top, left + inner + 8, top + 2, 0xFF62BF94);
        graphics.centeredText(font, title, width / 2, top + 9, 0xFFFFFFFF);
        line(graphics, Ui.text("categories.region", region), top + 24, 0xFFB9C9D8);
        int first = page * rows;
        String errorText = error.getString();
        String count = Ui.text("picker.count", filtered.size(), selected.size(), page + 1, pages());
        graphics.text(font, font.plainSubstrByWidth(errorText.isEmpty() ? count : errorText, inner), left, top + 63,
                errorText.isEmpty() ? 0xFFB9C9D8 : RegionFlow.ERROR_COLOR);
        if (filtered.isEmpty()) {
            graphics.centeredText(font, Ui.tr("picker.empty"), width / 2, top + 90, 0xFF7F93A6);
        }
        for (int i = 0; i < rows && first + i < filtered.size(); i++) {
            int y = top + 76 + i * 14;
            var entry = filtered.get(first + i);
            boolean inCategory = existing.contains(entry.id());
            boolean picked = selected.contains(entry.id());
            int background = picked ? 0xFF2E5B45 : (i & 1) == 0 ? 0xFF263646 : 0xFF212E3D;
            graphics.fill(left, y - 1, left + inner, y + 12, background);
            String mark = inCategory ? Ui.text("picker.mark_added") + " "
                    : picked ? Ui.text("picker.mark_selected") + " " : Ui.text("picker.mark_empty") + " ";
            String name = mark + ItemCatalog.displayName(entry.id());
            int color = inCategory ? 0xFF7F93A6 : 0xFFE5ECF2;
            graphics.text(font, font.plainSubstrByWidth(name, inner - 10), left + 5, y + 2, color);
            if (mouseX >= left && mouseX < left + inner && mouseY >= y - 1 && mouseY < y + 12) {
                graphics.setTooltipForNextFrame(Component.literal(
                        entry.zh() + " / " + entry.en() + " — " + entry.id()), mouseX, mouseY);
            }
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private void line(GuiGraphicsExtractor graphics, String value, int y, int color) {
        graphics.text(font, font.plainSubstrByWidth(value, inner), left, y, color);
    }

    private int pages() { return filtered.isEmpty() ? 1 : 1 + (filtered.size() - 1) / rows; }
}
