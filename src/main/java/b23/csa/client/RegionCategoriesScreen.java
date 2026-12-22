package b23.csa.client;

import b23.csa.storage.CatalogStore;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

final class RegionCategoriesScreen extends AppearanceScreenBase {
    private final CatalogStore catalog;
    private final String region;
    private final BooleanSupplier valid;
    private final Runnable back;
    private List<CatalogStore.Category> entries = List.of();
    private Component status;
    private int statusColor;
    private String name = "";
    private boolean naming;
    private Layout.CategoryCards cards;
    private int page, left, top, inner, footer, nameInputY;
    private Button previous, next, confirm;

    RegionCategoriesScreen(CatalogStore catalog, String region, BooleanSupplier valid, Runnable back,
                           Component status, int statusColor) {
        super(Ui.tr("categories.title"));
        this.catalog = catalog;
        this.region = region;
        this.valid = valid;
        this.back = back;
        this.status = status;
        this.statusColor = MenuTheme.statusColor(statusColor);
        reload();
    }

    @Override
    protected void initMenu() {
        var frame = Layout.frame(width, height);
        left = frame.left() + 12;
        inner = Math.max(160, frame.width() - 24);
        top = frame.top();
        footer = frame.top() + frame.height() - 26;
        cards = Layout.categoryCards(left, top + (Layout.compact(frame.height()) ? 70 : 76), inner, footer);
        page = Math.min(page, pages() - 1);
        if (naming) {
            nameInputY = top + (Layout.compact(frame.height()) ? 44 : 64);
            var input = MenuTheme.editBox(font, left, nameInputY, inner, 20, Ui.tr("categories.name"));
            input.setMaxLength(64);
            input.setHint(Ui.tr("categories.name"));
            input.setValue(name);
            addRenderableWidget(input);
            int half = inner / 2 - 3;
            confirm = button("categories.create_confirm", left, nameInputY + 26, half, this::create);
            confirm.active = BindingPanel.validCategory(name);
            button("region.cancel", left + inner - half, nameInputY + 26, half, () -> {
                naming = false;
                status = Component.empty();
                statusColor = MenuTheme.MUTED;
                rebuildWidgets();
            });
            input.setResponder(value -> { name = value; confirm.active = BindingPanel.validCategory(value); });
            setInitialFocus(input);
        } else {
            var actions = Layout.categoryActions(left, top + 38, inner, 2);
            button("categories.create", actions.get(0).x(), top + 38, actions.get(0).width(), () -> {
                naming = true;
                status = Component.empty();
                statusColor = MenuTheme.MUTED;
                rebuildWidgets();
            });
            button("categories.delete", actions.get(1).x(), top + 38, actions.get(1).width(), () ->
                    minecraft.gui.setScreen(new CategoryDeleteScreen(catalog, region, valid, () ->
                            minecraft.gui.setScreen(new RegionCategoriesScreen(catalog, region, valid, back,
                                    Component.empty(), MenuTheme.MUTED))))).active = !entries.isEmpty();
            int nav = Math.min(70, (inner - 84) / 2);
            previous = button("region.previous", left, footer, nav, () -> { page--; updateNavigation(); });
            next = button("region.next", left + nav + 4, footer, nav, () -> { page++; updateNavigation(); });
            updateNavigation();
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

    private void create() {
        String value = name.strip();
        if (!BindingPanel.validCategory(value)) return;
        if (entries.stream().anyMatch(entry -> entry.name().equals(value))) {
            status = Ui.tr("categories.duplicate");
            statusColor = MenuTheme.ERROR;
            return;
        }
        try {
            if (!catalog.createCategory(region, value)) {
                status = Ui.tr("categories.duplicate");
                statusColor = MenuTheme.ERROR;
                return;
            }
        } catch (IOException failure) {
            log(failure);
            status = Ui.tr("categories.write_error");
            statusColor = MenuTheme.ERROR;
            return;
        }
        naming = false;
        name = "";
        status = Ui.tr("categories.created", value);
        statusColor = MenuTheme.SUCCESS;
        reload();
        rebuildWidgets();
    }

    private void reload() {
        if (!valid.getAsBoolean()) return;
        try { entries = catalog.categories(region); }
        catch (IOException failure) {
            log(failure);
            status = Ui.tr("categories.read_error");
            statusColor = MenuTheme.ERROR;
            entries = List.of();
        }
    }

    private static void log(IOException failure) {
        System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not access warehouse categories", failure);
    }

    private int pages() { return entries.isEmpty() || cards.pageSize() == 0 ? 1 : 1 + (entries.size() - 1) / cards.pageSize(); }
    private void updateNavigation() { previous.active = page > 0; next.active = page + 1 < pages(); }

    @Override public void tick() { if (!valid.getAsBoolean()) minecraft.gui.setScreen(null); }
    @Override public void onClose() { if (valid.getAsBoolean()) back.run(); else minecraft.gui.setScreen(null); }

    @Override
    protected boolean menuClick(MouseButtonEvent event, boolean doubleClick) {
        if (super.menuClick(event, doubleClick)) return true;
        if (naming || event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        int first = page * cards.pageSize();
        for (int i = 0; i < cards.pageSize() && first + i < entries.size(); i++) {
            if (cards.tile(i).contains(event.x(), event.y())) {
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
                        Component.empty(), MenuTheme.MUTED)),
                Component.empty(), MenuTheme.MUTED));
    }

    @Override
    protected void drawMenu(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        MenuTheme.panel(graphics, left - 12, top, left + inner + 12, footer + 26);
        SmoothLabels.draw(graphics, title.getString(), left, top + 6, inner, 17,
                MenuTheme.ink(MenuTheme.TEXT), false, 1.25f * MenuTheme.textScale());
        SmoothLabels.draw(graphics, Ui.text("categories.region", region), left, top + 22, inner, 15,
                MenuTheme.ink(MenuTheme.MUTED), false, 1.15f * MenuTheme.textScale());
        if (naming) {
            line(graphics, status.getString(), nameInputY + 52, statusColor);
        } else {
            String summary = status.getString();
            String text = summary.isEmpty() ? Ui.text("categories.count", entries.size()) : summary;
            line(graphics, text, top + (cards.y() - top == 70 ? 59 : 62), statusColor);
            if (entries.isEmpty() && summary.isEmpty()) {
                line(graphics, Ui.text("categories.empty"), top + 82, MenuTheme.MUTED);
            }
            int first = page * cards.pageSize();
            for (int i = 0; i < cards.pageSize() && first + i < entries.size(); i++) {
                var tile = cards.tile(i);
                var entry = entries.get(first + i);
                boolean hover = tile.contains(mouseX, mouseY);
                MenuTheme.slot(graphics, tile.x(), tile.y(), tile.right(), tile.bottom(), hover ? MenuTheme.SELECTED : MenuTheme.SLOT, hover);
                String label = Ui.text("categories.label", entry.name(), entry.itemCount());
                MenuTheme.text(graphics, font, MenuTheme.fit(font, label, tile.width() - 12), tile.x() + 6, tile.y() + 6, MenuTheme.TEXT);
                if (hover) {
                    MenuTheme.tooltip(graphics, Component.literal(label), mouseX, mouseY);
                }
            }
        }
        super.drawMenu(graphics, mouseX, mouseY, partialTick);
    }

    private void line(GuiGraphicsExtractor graphics, String value, int y, int color) {
        MenuTheme.text(graphics, font, MenuTheme.fit(font, value, inner), left, y, color);
    }
}
