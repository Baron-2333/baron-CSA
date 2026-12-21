package b23.csa.client;

import b23.csa.storage.CatalogStore;
import b23.csa.storage.ChestKey;
import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Manages only explicitly bound mixed storage; never opens or changes a container. */
public final class MixedChestsScreen extends AppearanceScreenBase {
    private static final int ROW_HEIGHT = 22;
    private final CatalogStore catalog;
    private final String region;
    private final BooleanSupplier valid;
    private final Runnable back;
    private List<CatalogStore.BoundChest> chests = List.of();
    private Component status;
    private int statusColor;
    private int page, rows, left, top, inner, firstRow, footer, hintY, summaryY;
    private boolean loaded;

    public static void open(Minecraft client, CatalogStore catalog, String region, BooleanSupplier valid, Runnable back) {
        if (valid.getAsBoolean()) {
            client.gui.setScreen(new MixedChestsScreen(catalog, region, valid, back, Component.empty(), MenuTheme.MUTED));
        }
    }

    private MixedChestsScreen(CatalogStore catalog, String region, BooleanSupplier valid, Runnable back,
                              Component status, int statusColor) {
        super(Ui.tr("mixed.title"));
        this.catalog = catalog;
        this.region = region;
        this.valid = valid;
        this.back = back;
        this.status = status;
        this.statusColor = statusColor;
        reload();
    }

    @Override
    protected void initMenu() {
        var frame = Layout.frame(width, height);
        left = frame.left() + 10;
        top = frame.top();
        inner = frame.width() - 20;
        footer = top + frame.height() - 25;
        hintY = top + 54;
        summaryY = top + 65;
        firstRow = top + 77;
        rows = Math.max(0, (footer - firstRow - 1) / ROW_HEIGHT);
        page = Math.min(page, pages() - 1);
        Button add = button("mixed.add", left, top + 32, Math.min(140, inner), this::pick);
        add.active = loaded;
        int nav = Math.min(75, (inner - 8) / 3);
        var previous = button("region.previous", left, footer, nav, () -> { page--; rebuildWidgets(); });
        var next = button("region.next", left + nav + 4, footer, nav, () -> { page++; rebuildWidgets(); });
        previous.active = page > 0;
        next.active = page + 1 < pages();
        button("region.back", left + inner - nav, footer, nav, this::onClose);
        for (int row = 0; row < rows && index(row) < chests.size(); row++) {
            var chest = chests.get(index(row));
            button("mixed.unbind", left + inner - unbindWidth(), rowY(row), unbindWidth(), () -> unbind(chest.key()));
        }
    }

    private Button button(String key, int x, int y, int w, Runnable click) {
        return addRenderableWidget(MenuTheme.button(Ui.tr(key), source -> {
            if (minecraft.gui.screen() != this || !children().contains(source)) return;
            if (valid.getAsBoolean()) click.run();
            else minecraft.gui.setScreen(null);
        }).bounds(x, y, w, 20).build());
    }

    private void pick() {
        var client = minecraft;
        ChestFlow.beginMixed(client, catalog, region, valid, count -> {
            Component result = count == 0 ? Ui.tr("chest.none") : Ui.tr("chest.added_done", count);
            var screen = new MixedChestsScreen(catalog, region, valid, back, result,
                    count > 0 ? MenuTheme.SUCCESS : MenuTheme.MUTED);
            screen.page = page;
            client.gui.setScreen(screen);
        });
    }

    private void reload() {
        if (!valid.getAsBoolean()) return;
        try {
            chests = catalog.mixedChests(region);
            loaded = true;
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read mixed storage", failure);
            chests = List.of();
            loaded = false;
            status = Ui.tr("chests.read_error");
            statusColor = MenuTheme.ERROR;
        }
    }

    private void unbind(ChestKey key) {
        try {
            boolean changed = catalog.removeMixedChest(region, key);
            status = changed ? Ui.tr("mixed.unbound") : Component.empty();
            statusColor = changed ? MenuTheme.SUCCESS : MenuTheme.MUTED;
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not unbind mixed storage", failure);
            status = Ui.tr("chests.write_error");
            statusColor = MenuTheme.ERROR;
        }
        reload();
        rebuildWidgets();
    }

    private int index(int row) { return page * rows + row; }
    private int rowY(int row) { return firstRow + row * ROW_HEIGHT; }
    private int unbindWidth() { return Math.min(78, inner / 2); }
    private int pages() { return rows == 0 || chests.isEmpty() ? 1 : 1 + (chests.size() - 1) / rows; }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() { if (!valid.getAsBoolean()) minecraft.gui.setScreen(null); }
    @Override public void onClose() { if (valid.getAsBoolean()) back.run(); else minecraft.gui.setScreen(null); }

    @Override
    protected void drawMenu(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        MenuTheme.panel(graphics, left - 10, top, left + inner + 10, footer + 25);
        MenuTheme.centeredText(graphics, font, title, width / 2, top + 8, MenuTheme.TEXT);
        line(graphics, Ui.text("categories.region", region), top + 22, MenuTheme.MUTED, mouseX, mouseY);
        line(graphics, Ui.text("chests.unbind_hint"), hintY, MenuTheme.MUTED, mouseX, mouseY);
        String summary = status.getString();
        if (summary.isEmpty()) summary = chests.isEmpty() ? Ui.text("mixed.empty") : Ui.text("chests.count", chests.size());
        line(graphics, summary, summaryY, statusColor, mouseX, mouseY);
        for (int row = 0; row < rows && index(row) < chests.size(); row++) {
            int y = rowY(row);
            var chest = chests.get(index(row));
            var key = chest.key();
            String label = AuditIssues.position(key) + " · " + ChestFlow.kindLabel(chest.kind());
            MenuTheme.slot(graphics, left, y, left + inner, y + 20,
                    (row & 1) == 0 ? MenuTheme.SLOT : MenuTheme.SIDEBAR, false);
            int textWidth = inner - unbindWidth() - 10;
            MenuTheme.text(graphics, font, MenuTheme.fit(font, label, textWidth), left + 5, y + 6, MenuTheme.TEXT);
            if (mouseX >= left && mouseX < left + inner - unbindWidth() && mouseY >= y && mouseY < y + 20) {
                MenuTheme.tooltip(graphics, Component.literal(label + " · " + key.dimension()), mouseX, mouseY);
            }
        }
        super.drawMenu(graphics, mouseX, mouseY, partialTick);
    }

    private void line(GuiGraphicsExtractor graphics, String text, int y, int color, int mouseX, int mouseY) {
        MenuTheme.text(graphics, font, MenuTheme.fit(font, text, inner), left, y, color);
        if (font.width(text) > inner && mouseX >= left && mouseX < left + inner && mouseY >= y && mouseY < y + 9) {
            MenuTheme.tooltip(graphics, Component.literal(text), mouseX, mouseY);
        }
    }
}
