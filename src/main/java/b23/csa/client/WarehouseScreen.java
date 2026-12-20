package b23.csa.client;

import b23.csa.storage.CatalogStore;
import b23.csa.storage.WarehouseRegions;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Main warehouse dashboard: new-warehouse entry, existing warehouses and their categories/items. */
final class WarehouseScreen extends Screen {
    private record Card(String name, List<String> items, int chests) {}

    private final WarehouseRegions store;
    private final CatalogStore catalog;
    private final BooleanSupplier valid;
    private String selected;
    private List<WarehouseRegions.Entry> regions = List.of();
    private Map<String, Integer> regionCategories = Map.of();
    private List<Card> cards = List.of();
    private Component status = Component.empty();
    private int statusColor = RegionFlow.STATUS_COLOR;
    private int leftPage, categoryPage;
    private int left, top, inner, contentTop, bottom;
    private int leftW, listTop, leftRows, leftPages;
    private int rightX, rightW, gridTop, cardCols, cardRows, cardW, pageSize, pages;
    private final int cardH = 46;
    private Button leftPrev, leftNext, catPrev, catNext, deleteButton;
    private boolean confirmDelete;
    private int confirmDeleteTicks;

    WarehouseScreen(WarehouseRegions store, CatalogStore catalog, BooleanSupplier valid, String selected) {
        super(Ui.tr("warehouse.title"));
        this.store = store;
        this.catalog = catalog;
        this.valid = valid;
        this.selected = selected;
    }

    @Override
    protected void init() {
        var frame = Layout.frame(width, height);
        int pad = 12;
        left = frame.left() + pad;
        top = frame.top();
        inner = Math.max(200, frame.width() - pad * 2);
        contentTop = top + 44;
        bottom = top + frame.height() - 10;

        leftW = Math.max(150, Math.min(250, inner / 3));
        listTop = contentTop + 64;
        leftRows = Math.max(1, (bottom - 28 - listTop) / 34);
        rightX = left + leftW + 12;
        rightW = Math.max(120, inner - leftW - 12);
        gridTop = top + 78;
        cardCols = Layout.columns(rightW, 230);
        cardW = Math.max(120, rightW / cardCols);
        cardRows = Math.max(1, (bottom - 28 - gridTop) / cardH);
        pageSize = cardCols * cardRows;

        reload();
        leftPages = regions.isEmpty() ? 1 : 1 + (regions.size() - 1) / leftRows;
        leftPage = Math.min(leftPage, leftPages - 1);
        pages = cards.isEmpty() ? 1 : 1 + (cards.size() - 1) / pageSize;
        categoryPage = Math.min(categoryPage, pages - 1);

        int topButtonY = top + 8;
        button("warehouse.close", left + inner - 60, topButtonY, 60, this::onClose);
        button("region.create", left + inner - 60 - 4 - 96, topButtonY, 96, this::newWarehouse);
        button("audit.settings", left, contentTop + 20, leftW, () -> minecraft.gui.setScreen(
                new AuditNoticeScreen(AuditNoticeHud.settings(minecraft), valid,
                        () -> minecraft.gui.setScreen(new WarehouseScreen(store, catalog, valid, selected)))));
        if (!regions.isEmpty()) {
            button("home.manage", rightX + rightW - 96, top + 40, 96, this::manageCategories);
            deleteButton = button("home.delete_region", rightX + rightW - 96 - 4 - 104, top + 40, 104, this::deleteWarehouse);
            deleteButton.setMessage(Ui.tr(confirmDelete ? "home.delete_confirm" : "home.delete_region"));
            int leftNav = Math.min(70, (leftW - 4) / 2);
            leftPrev = button("region.previous", left, bottom - 20, leftNav, () -> { leftPage--; rebuildWidgets(); });
            leftNext = button("region.next", left + leftNav + 4, bottom - 20, leftW - leftNav - 4, () -> { leftPage++; rebuildWidgets(); });
            int catNav = Math.min(70, (rightW - 100) / 2);
            catPrev = button("region.previous", rightX, bottom - 20, catNav, () -> { categoryPage--; rebuildWidgets(); });
            catNext = button("region.next", rightX + catNav + 4, bottom - 20, catNav, () -> { categoryPage++; rebuildWidgets(); });
        }
        updateNavigation();
    }

    private Button button(String key, int x, int y, int w, Runnable click) {
        return addRenderableWidget(Button.builder(Ui.tr(key), ignored -> {
            if (valid.getAsBoolean()) click.run();
            else minecraft.gui.setScreen(null);
        }).bounds(x, y, Math.max(24, w), 20).build());
    }

    private void reload() {
        if (!valid.getAsBoolean()) return;
        try {
            regions = store.list();
            var counts = new HashMap<String, Integer>();
            for (var entry : regions) counts.put(entry.name(), catalog.categories(entry.name()).size());
            regionCategories = Map.copyOf(counts);
            if (selected == null || regions.stream().noneMatch(entry -> entry.name().equals(selected))) {
                selected = regions.isEmpty() ? null : regions.get(0).name();
            }
            var loaded = new ArrayList<Card>();
            if (selected != null) {
                for (var category : catalog.categories(selected)) {
                    loaded.add(new Card(category.name(), catalog.items(selected, category.name()),
                            catalog.chests(selected, category.name()).size()));
                }
            }
            cards = List.copyOf(loaded);
            status = Component.empty();
            statusColor = RegionFlow.STATUS_COLOR;
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not load warehouse overview", failure);
            regions = List.of();
            cards = List.of();
            status = Ui.tr("categories.read_error");
            statusColor = RegionFlow.ERROR_COLOR;
        }
    }

    private void newWarehouse() {
        if (!valid.getAsBoolean()) return;
        RegionFlow.open(minecraft, this, true);
    }

    private void manageCategories() {
        if (!valid.getAsBoolean() || selected == null) return;
        minecraft.gui.setScreen(new RegionCategoriesScreen(catalog, selected, valid,
                () -> reopen(selected), Component.empty(), RegionFlow.STATUS_COLOR));
    }

    private void openCategory(Card card) {
        if (!valid.getAsBoolean() || selected == null) return;
        minecraft.gui.setScreen(new CategoryItemsScreen(catalog, selected, card.name(), valid,
                () -> reopen(selected), Component.empty(), RegionFlow.STATUS_COLOR));
    }

    private void reopen(String select) {
        minecraft.gui.setScreen(new WarehouseScreen(store, catalog, valid, select));
    }

    private void deleteWarehouse() {
        if (!valid.getAsBoolean() || selected == null) return;
        if (!confirmDelete) {
            confirmDelete = true;
            confirmDeleteTicks = 100;
            if (deleteButton != null) deleteButton.setMessage(Ui.tr("home.delete_confirm"));
            status = Ui.tr("home.delete_warning");
            statusColor = RegionFlow.ERROR_COLOR;
            return;
        }
        String deleted = selected;
        try {
            store.delete(deleted);
            catalog.deleteRegion(deleted);
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not delete warehouse", failure);
            confirmDelete = false;
            if (deleteButton != null) deleteButton.setMessage(Ui.tr("home.delete_region"));
            status = Ui.tr("categories.write_error");
            statusColor = RegionFlow.ERROR_COLOR;
            return;
        }
        confirmDelete = false;
        selected = null;
        categoryPage = 0;
        leftPage = 0;
        rebuildWidgets();
        status = Ui.tr("home.deleted", deleted);
        statusColor = RegionFlow.SUCCESS_COLOR;
    }

    private void updateNavigation() {
        if (leftPrev == null) return;
        leftPrev.active = leftPage > 0;
        leftNext.active = leftPage + 1 < leftPages;
        catPrev.active = categoryPage > 0;
        catNext.active = categoryPage + 1 < pages;
    }

    @Override
    public void tick() {
        if (!valid.getAsBoolean()) {
            minecraft.gui.setScreen(null);
            return;
        }
        if (confirmDelete && --confirmDeleteTicks <= 0) {
            confirmDelete = false;
            if (deleteButton != null) deleteButton.setMessage(Ui.tr("home.delete_region"));
        }
    }
    @Override public void onClose() { minecraft.gui.setScreen(null); }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || regions.isEmpty()) return false;
        int leftFirst = leftPage * leftRows;
        for (int i = 0; i < leftRows && leftFirst + i < regions.size(); i++) {
            int y = listTop + i * 34;
            if (event.x() >= left && event.x() < left + leftW && event.y() >= y && event.y() < y + 32) {
                selectRegion(regions.get(leftFirst + i).name());
                return true;
            }
        }
        int first = categoryPage * pageSize;
        for (int i = 0; i < pageSize && first + i < cards.size(); i++) {
            int x = rightX + (i % cardCols) * cardW;
            int y = gridTop + (i / cardCols) * cardH;
            if (event.x() >= x && event.x() < x + cardW && event.y() >= y && event.y() < y + cardH - 2) {
                openCategory(cards.get(first + i));
                return true;
            }
        }
        return false;
    }

    private void selectRegion(String name) {
        if (!valid.getAsBoolean()) return;
        selected = name;
        categoryPage = 0;
        confirmDelete = false;
        confirmDeleteTicks = 0;
        rebuildWidgets();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(left - 12, top, left + inner + 12, bottom + 10, 0xEE18212B);
        graphics.fill(left - 12, top, left + inner + 12, top + 2, 0xFF62BF94);
        graphics.fill(left - 12, top + 36, left + inner + 12, top + 37, 0xFF2E3A47);
        graphics.text(font, title, left, top + 14, 0xFFFFFFFF);

        if (regions.isEmpty()) {
            int center = width / 2;
            graphics.centeredText(font, Ui.tr("home.empty_title"), center, contentTop + 60, 0xFFFFFFFF);
            graphics.centeredText(font, Ui.tr("home.empty_line"), center, contentTop + 78, 0xFFB9C9D8);
            super.extractRenderState(graphics, mouseX, mouseY, partialTick);
            return;
        }

        graphics.text(font, Ui.text("home.warehouses"), left, contentTop + 46, 0xFF8FA6BA);
        int leftFirst = leftPage * leftRows;
        for (int i = 0; i < leftRows && leftFirst + i < regions.size(); i++) {
            var entry = regions.get(leftFirst + i);
            int y = listTop + i * 34;
            boolean chosen = entry.name().equals(selected);
            int background = chosen ? 0xFF2E5B45 : (i & 1) == 0 ? 0xFF263646 : 0xFF212E3D;
            graphics.fill(left, y, left + leftW, y + 32, background);
            if (chosen) graphics.fill(left, y, left + 3, y + 32, 0xFF62BF94);
            graphics.text(font, font.plainSubstrByWidth(entry.name(), leftW - 14), left + 8, y + 5, 0xFFFFFFFF);
            String meta = Ui.text("home.region_meta", shortDimension(entry.region().dimension()),
                    regionCategories.getOrDefault(entry.name(), 0));
            graphics.text(font, font.plainSubstrByWidth(meta, leftW - 14), left + 8, y + 17, 0xFFB9C9D8);
        }
        if (leftPages > 1) {
            graphics.centeredText(font, Ui.text("warehouse.page", leftPage + 1, leftPages),
                    left + leftW / 2, bottom - 14, 0xFF8FA6BA);
        }

        boolean hasRegion = selected != null;
        if (hasRegion) {
            graphics.text(font, font.plainSubstrByWidth(selected, rightW), rightX, top + 44, 0xFFFFFFFF);
            var region = regions.stream().filter(entry -> entry.name().equals(selected)).findFirst().orElse(null);
            if (region != null) {
                graphics.text(font, font.plainSubstrByWidth(regionMeta(region), Math.max(20, rightW - 216)), rightX, top + 58, 0xFFB9C9D8);
            }
        }
        if (!status.getString().isEmpty()) {
            graphics.text(font, font.plainSubstrByWidth(status.getString(), rightW), rightX, top + 64, statusColor);
        }
        if (cards.isEmpty()) {
            graphics.centeredText(font, Ui.tr("home.no_categories"), rightX + rightW / 2, gridTop + 20, 0xFF7F93A6);
        }
        int first = categoryPage * pageSize;
        for (int i = 0; i < pageSize && first + i < cards.size(); i++) {
            renderCard(graphics, cards.get(first + i), rightX + (i % cardCols) * cardW,
                    gridTop + (i / cardCols) * cardH, mouseX, mouseY);
        }
        if (pages > 1) {
            graphics.centeredText(font, Ui.text("warehouse.page", categoryPage + 1, pages),
                    rightX + rightW / 2, bottom - 14, 0xFF8FA6BA);
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private void renderCard(GuiGraphicsExtractor graphics, Card card, int x, int y, int mouseX, int mouseY) {
        graphics.fill(x + 2, y + 2, x + cardW - 2, y + cardH - 2, 0xFF212E3D);
        graphics.fill(x + 2, y + 2, x + cardW - 2, y + 3, 0xFF33475C);
        String counts = Ui.text("home.card_counts", card.items().size(), card.chests());
        int countsWidth = font.width(counts);
        graphics.text(font, font.plainSubstrByWidth(card.name(), cardW - countsWidth - 22), x + 8, y + 8, 0xFFFFFFFF);
        graphics.text(font, counts, x + cardW - 8 - countsWidth, y + 8, 0xFF8FA6BA);
        int capacity = Math.max(1, (cardW - 16) / 18);
        if (card.items().isEmpty()) {
            graphics.text(font, Ui.text("home.no_items"), x + 8, y + 24, 0xFF7F93A6);
        } else {
            for (int i = 0; i < capacity && i < card.items().size(); i++) {
                var stack = ItemCatalog.stack(card.items().get(i));
                if (stack != null && !stack.isEmpty()) graphics.item(stack, x + 8 + i * 18, y + 22);
            }
        }
        if (mouseX >= x && mouseX < x + cardW && mouseY >= y && mouseY < y + cardH - 2) {
            var names = new StringBuilder();
            for (int i = 0; i < card.items().size() && i < 12; i++) {
                if (i > 0) names.append(", ");
                names.append(ItemCatalog.displayName(card.items().get(i)));
            }
            if (card.items().size() > 12) names.append(" …");
            String tip = card.name() + " · " + Ui.text("home.card_counts", card.items().size(), card.chests());
            if (!card.items().isEmpty()) tip += "\n" + names;
            graphics.setTooltipForNextFrame(Component.literal(tip), mouseX, mouseY);
        }
    }

    private static String shortDimension(String dimension) {
        int colon = dimension.indexOf(':');
        return colon >= 0 && colon + 1 < dimension.length() ? dimension.substring(colon + 1) : dimension;
    }

    private static String regionMeta(WarehouseRegions.Entry entry) {
        var r = entry.region();
        return shortDimension(r.dimension()) + "  (" + r.minX() + ", " + r.minY() + ", " + r.minZ() + ") — ("
                + r.maxX() + ", " + r.maxY() + ", " + r.maxZ() + ")";
    }
}
