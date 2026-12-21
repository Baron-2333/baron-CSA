package b23.csa.client;

import b23.csa.storage.CatalogStore;
import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Explicit picker followed by a separate confirmation screen. Never touches world inventories. */
final class CategoryDeleteScreen extends AppearanceScreenBase {
    private final CatalogStore catalog;
    private final String region;
    private final BooleanSupplier valid;
    private final Runnable back;
    private List<CatalogStore.Category> entries = List.of();
    private String target;
    private String status = "";
    private int page, left, top, inner, footer;
    private Layout.CategoryCards cards;

    CategoryDeleteScreen(CatalogStore catalog, String region, BooleanSupplier valid, Runnable back) {
        super(Ui.tr("categories.delete"));
        this.catalog = catalog;
        this.region = region;
        this.valid = valid;
        this.back = back;
        reload();
    }

    private void reload() {
        try { entries = catalog.categories(region); }
        catch (IOException failure) { entries = List.of(); status = Ui.text("categories.read_error"); }
    }

    @Override protected void initMenu() {
        var frame = Layout.frame(width, height);
        left = frame.left() + 12; top = frame.top(); inner = frame.width() - 24;
        footer = top + frame.height() - 26;
        cards = Layout.categoryCards(left, top + 58, inner, footer);
        page = Math.clamp(page, 0, pages() - 1);
        if (target == null) {
            int first = page * cards.pageSize();
            for (int i = 0; i < cards.pageSize() && first + i < entries.size(); i++) {
                var entry = entries.get(first + i);
                var tile = cards.tile(i);
                var label = Ui.tr("categories.label", entry.name(), entry.itemCount());
                action(label, tile, () -> { target = entry.name(); status = ""; rebuildWidgets(); })
                        .setTooltip(net.minecraft.client.gui.components.Tooltip.create(label));
            }
            var nav = Layout.categoryActions(left, footer, inner, 3);
            action(Ui.tr("region.previous"), nav.get(0), () -> { page--; rebuildWidgets(); }).active = page > 0;
            action(Ui.tr("region.next"), nav.get(1), () -> { page++; rebuildWidgets(); }).active = page + 1 < pages();
            action(Ui.tr("region.back"), nav.get(2), this::onClose);
        } else {
            var buttons = Layout.categoryActions(left, footer, inner, 2);
            action(Ui.tr("region.cancel"), buttons.get(0), () -> { target = null; status = ""; rebuildWidgets(); });
            action(Ui.tr("categories.delete_confirm"), buttons.get(1), this::delete);
        }
    }

    private net.minecraft.client.gui.components.Button action(Component label, Layout.Rect rect, Runnable callback) {
        return addRenderableWidget(MenuTheme.button(label, source -> {
            if (minecraft.gui.screen() != this || !children().contains(source)) return;
            if (valid.getAsBoolean()) callback.run(); else minecraft.gui.setScreen(null);
        }).bounds(rect.x(), rect.y(), rect.width(), rect.height()).build());
    }

    private void delete() {
        String name = target;
        target = null;
        try {
            status = catalog.deleteCategory(region, name) ? Ui.text("categories.deleted", name) : "";
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not delete category", failure);
            status = Ui.text("categories.write_error");
        }
        reload();
        rebuildWidgets();
    }

    private int pages() { return entries.isEmpty() || cards.pageSize() == 0 ? 1 : 1 + (entries.size() - 1) / cards.pageSize(); }
    @Override public void tick() { if (!valid.getAsBoolean()) minecraft.gui.setScreen(null); }
    @Override public void onClose() {
        if (!valid.getAsBoolean()) minecraft.gui.setScreen(null);
        else if (target != null) { target = null; status = ""; rebuildWidgets(); }
        else back.run();
    }
    @Override protected void drawMenu(GuiGraphicsExtractor g, int mx, int my, float delta) {
        MenuTheme.panel(g, left - 12, top, left + inner + 12, footer + 26);
        MenuTheme.centeredText(g, font, title, width / 2, top + 9, MenuTheme.TEXT);
        if (target == null) {
            line(g, Ui.text("categories.delete_pick"), top + 25, MenuTheme.TEXT);
            line(g, status.isEmpty() ? Ui.text("categories.count", entries.size()) : status, top + 42, MenuTheme.MUTED);
        } else {
            line(g, Ui.text("categories.delete_target", target), top + 30, MenuTheme.ERROR);
            if (mx >= left && mx < left + inner && my >= top + 30 && my < top + 40)
                MenuTheme.tooltip(g, Ui.tr("categories.delete_target", target), mx, my);
            var lines = font.split(Ui.tr("categories.delete_warning"), inner);
            int y = top + 48;
            for (var line : lines) {
                if (y + 9 > footer - 3) break;
                MenuTheme.text(g, font, line, left, y, MenuTheme.MUTED); y += 10;
            }
        }
        super.drawMenu(g, mx, my, delta);
    }
    private void line(GuiGraphicsExtractor g, String text, int y, int color) {
        MenuTheme.text(g, font, MenuTheme.fit(font, text, inner), left, y, color);
    }
}
