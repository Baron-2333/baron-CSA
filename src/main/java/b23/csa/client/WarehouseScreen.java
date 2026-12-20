package b23.csa.client;

import b23.csa.storage.ChestKey;
import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class WarehouseScreen extends Screen {
    private static final int ROW_HEIGHT = 14;
    private final BindingPanel panel;
    private final BooleanSupplier currentWorld;
    private final BooleanSupplier currentTarget;
    private List<ChestKey> locations = List.of();
    private String categoryValue = "";
    private Component status = label("welcome");
    private int statusColor = 0xFFB9C9D8;
    private int page;
    private int rows;
    private int left;
    private int top;
    private int inner;
    private int footer;
    private EditBox category;
    private Button bind;
    private Button list;
    private Button previous;
    private Button next;

    WarehouseScreen(BindingPanel panel, BooleanSupplier currentWorld, BooleanSupplier currentTarget) {
        super(label("title"));
        this.panel = panel;
        this.currentWorld = currentWorld;
        this.currentTarget = currentTarget;
    }

    @Override
    protected void init() {
        inner = Math.min(392, width - 28);
        left = (width - inner) / 2;
        int panelHeight = Math.min(290, height - 12);
        top = (height - panelHeight) / 2;
        footer = top + panelHeight - 27;
        rows = Math.max(1, (footer - (top + 106) - 3) / ROW_HEIGHT);
        page = Math.min(page, pages() - 1);

        button("regions", left + inner - 95, top + 5, 95, () -> RegionFlow.open(minecraft, this));
        category = new EditBox(font, left, top + 42, inner, 20, label("category"));
        category.setHint(label("hint"));
        category.setMaxLength(64);
        category.setValue(categoryValue);
        addRenderableWidget(category);
        int half = (inner - 6) / 2;
        bind = button("bind", left, top + 67, half, () -> apply(true));
        list = button("list", left + half + 6, top + 67, inner - half - 6, () -> apply(false));
        int nav = Math.min(72, (inner - 88) / 2);
        previous = button("previous", left, footer, nav, () -> { page--; updateButtons(); });
        next = button("next", left + nav + 6, footer, nav, () -> { page++; updateButtons(); });
        button("close", left + inner - 76, footer, 76, this::onClose);
        category.setResponder(value -> {
            categoryValue = value;
            locations = List.of();
            page = 0;
            status = label("welcome");
            statusColor = 0xFFB9C9D8;
            updateButtons();
        });
        setInitialFocus(category);
        updateButtons();
    }

    private Button button(String key, int x, int y, int w, Runnable click) {
        return addRenderableWidget(Button.builder(label(key), ignored -> click.run()).bounds(x, y, w, 20).build());
    }

    private void apply(boolean save) {
        if (!currentWorld.getAsBoolean()) { onClose(); return; }
        if (save && !currentTarget.getAsBoolean()) {
            status = label("changed");
            statusColor = 0xFFFFA5A5;
            return;
        }
        String value = category.getValue().strip();
        if (!BindingPanel.validCategory(value) || (save && !panel.canBind(value))) return;
        if (save) {
            try {
                panel.bind(value);
            } catch (IOException failure) {
                fail("write_error", failure);
                return;
            }
        }
        try {
            locations = panel.list(value);
            page = 0;
            status = label(save ? "saved" : "count", value, locations.size());
            statusColor = 0xFFA5E5BE;
        } catch (IOException failure) {
            fail(save ? "read_after_save_error" : "read_error", failure);
        }
        updateButtons();
    }

    private void fail(String error, IOException failure) {
        locations = List.of();
        page = 0;
        status = label(error);
        statusColor = 0xFFFFA5A5;
        System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not access chest bindings", failure);
        updateButtons();
    }

    private int pages() { return locations.isEmpty() ? 1 : 1 + (locations.size() - 1) / rows; }

    private void updateButtons() {
        bind.active = panel.canBind(categoryValue);
        list.active = BindingPanel.validCategory(categoryValue);
        previous.active = page > 0;
        next.active = page + 1 < pages();
    }

    @Override
    public void tick() {
        if (!currentWorld.getAsBoolean()) onClose();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(left - 10, top, left + inner + 10, footer + 27, 0xEE18212B);
        graphics.fill(left - 10, top, left + inner + 10, top + 2, 0xFF62BF94);
        graphics.text(font, title, left, top + 11, 0xFFFFFFFF);
        BindingPanel.Target target = panel.target();
        line(graphics, target == null ? label("no_target") : label("target", position(target.position())), top + 26, 0xFFB9C9D8);
        line(graphics, status, top + 92, statusColor);
        int first = page * rows;
        for (int i = 0; i < rows && first + i < locations.size(); i++) {
            int y = top + 106 + i * ROW_HEIGHT;
            graphics.fill(left, y - 1, left + inner, y + ROW_HEIGHT - 2, (i & 1) == 0 ? 0xFF263646 : 0xFF212E3D);
            Component text = Component.literal(position(locations.get(first + i)));
            graphics.text(font, font.plainSubstrByWidth(text.getString(), inner - 10), left + 5, y + 2, 0xFFE5ECF2);
            if (mouseX >= left && mouseX < left + inner && mouseY >= y - 1 && mouseY < y + ROW_HEIGHT - 2) {
                graphics.setTooltipForNextFrame(text, mouseX, mouseY);
            }
        }
        if (inner >= 310) graphics.centeredText(font, label("page", page + 1, pages()), left + inner - 114, footer + 6, 0xFFB9C9D8);
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private void line(GuiGraphicsExtractor graphics, Component text, int y, int color) {
        graphics.text(font, font.plainSubstrByWidth(text.getString(), inner), left, y, color);
    }

    private static String position(ChestKey chest) {
        return chest.dimension() + "  (" + chest.x() + ", " + chest.y() + ", " + chest.z() + ")";
    }

    private static Component label(String key, Object... values) {
        return Component.translatable("b23_csa.warehouse." + key, values);
    }
}
