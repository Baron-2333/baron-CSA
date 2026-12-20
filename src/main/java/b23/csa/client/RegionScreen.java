package b23.csa.client;

import b23.csa.storage.WarehouseRegion;
import b23.csa.storage.WarehouseRegions;
import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.screens.Screen;

final class RegionScreen extends Screen {
    private final WarehouseRegions store;
    private WarehouseRegion draft;
    private final BooleanSupplier valid;
    private final Runnable select;
    private final Runnable back;
    private List<WarehouseRegions.Entry> entries = List.of();
    private Component status = Component.empty();
    private String name = "";
    private int page, rows, left, top, inner, footer;
    private Button previous, next;

    RegionScreen(WarehouseRegions store, WarehouseRegion draft, BooleanSupplier valid, Runnable select, Runnable back) {
        super(text("title"));
        this.store = store;
        this.draft = draft;
        this.valid = valid;
        this.select = select;
        this.back = back;
        reload();
    }

    @Override
    protected void init() {
        inner = Math.min(420, width - 24);
        left = (width - inner) / 2;
        int panelHeight = Math.min(286, height - 12);
        top = (height - panelHeight) / 2;
        footer = top + panelHeight - 26;
        rows = Math.max(1, (footer - (top + 73)) / 22);
        page = Math.min(page, pages() - 1);
        if (draft != null) {
            var input = new EditBox(font, left, top + 64, inner, 20, text("name"));
            input.setMaxLength(64);
            input.setHint(text("name"));
            input.setValue(name);
            addRenderableWidget(input);
            var save = button("save", left, top + 90, Math.min(110, inner / 2 - 3), this::save);
            save.active = BindingPanel.validCategory(name);
            input.setResponder(value -> { name = value; save.active = BindingPanel.validCategory(value); });
            button("reselect", left + inner / 2 + 3, top + 90, inner - inner / 2 - 3, select);
            setInitialFocus(input);
        } else {
            button("select", left, top + 30, Math.min(152, inner), select);
            int nav = Math.min(70, (inner - 84) / 2);
            previous = button("previous", left, footer, nav, () -> { page--; updateNavigation(); });
            next = button("next", left + nav + 4, footer, nav, () -> { page++; updateNavigation(); });
            updateNavigation();
        }
        button("back", left + inner - 76, footer, 76, this::onClose);
    }

    private Button button(String key, int x, int y, int w, Runnable click) {
        return addRenderableWidget(Button.builder(text(key), ignored -> {
            if (valid.getAsBoolean()) click.run();
            else minecraft.gui.setScreen(null);
        }).bounds(x, y, w, 20).build());
    }

    private void save() {
        if (draft == null || !BindingPanel.validCategory(name)) return;
        try {
            if (!store.create(name, draft)) {
                status = text("duplicate");
                return;
            }
        } catch (IOException failure) {
            log(failure);
            status = text("write_error");
            return;
        }
        draft = null;
        status = text("saved", name.strip());
        reload();
        rebuildWidgets();
    }

    private void reload() {
        if (!valid.getAsBoolean()) return;
        try { entries = store.list(); }
        catch (IOException failure) {
            log(failure);
            status = text("read_error");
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
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(left - 8, top, left + inner + 8, footer + 26, 0xEE18212B);
        graphics.fill(left - 8, top, left + inner + 8, top + 2, 0xFF62BF94);
        graphics.centeredText(font, title, width / 2, top + 9, 0xFFFFFFFF);
        if (draft != null) {
            line(graphics, draft.dimension(), top + 27, 0xFFB9C9D8);
            line(graphics, bounds(draft), top + 42, 0xFFB9C9D8);
            line(graphics, status.getString(), top + 116, 0xFFFFBBAA);
        } else {
            String summary = status.getString();
            line(graphics, summary.isEmpty() ? text("count", entries.size()).getString() : summary, top + 56, 0xFFB9C9D8);
            int start = page * rows;
            for (int i = 0; i < rows && start + i < entries.size(); i++) {
                int y = top + 70 + i * 22;
                var entry = entries.get(start + i);
                line(graphics, entry.name(), y, 0xFFFFFFFF);
                String range = entry.region().dimension() + "  " + bounds(entry.region());
                line(graphics, range, y + 10, 0xFFB9C9D8);
                if (mouseX >= left && mouseX < left + inner && mouseY >= y && mouseY < y + 20) {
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

    private static Component text(String key, Object... args) {
        return Component.translatable("b23_csa.region." + key, args);
    }
}
