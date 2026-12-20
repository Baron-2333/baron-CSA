package b23.csa.client;

import b23.csa.storage.CatalogStore;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Small dialog asking how many items to move from the warehouse to its output chest. */
final class TransferQuantityScreen extends Screen {
    private final CatalogStore catalog;
    private final String region;
    private final String itemId;
    private final long available;
    private final CatalogStore.BoundChest output;
    private final BooleanSupplier valid;
    private final Runnable back;
    private EditBox input;
    private Button confirm;
    private String status = "";
    private int statusColor = RegionFlow.STATUS_COLOR;
    private int x, y, w, h, panelX, panelW, itemTopY, infoY, fieldY, buttonY, buttonH, statusY;
    private boolean compact;
    private String draft = "1";

    TransferQuantityScreen(CatalogStore catalog, String region, String itemId, long available,
                           CatalogStore.BoundChest output, BooleanSupplier valid, Runnable back) {
        super(Ui.tr("transfer.title"));
        this.catalog = catalog;
        this.region = region;
        this.itemId = itemId;
        this.available = available;
        this.output = output;
        this.valid = valid;
        this.back = back;
    }

    @Override protected void init() {
        var frame = Layout.frame(width, height);
        x = frame.left();
        y = frame.top();
        w = frame.width();
        h = frame.height();
        compact = Layout.compact(h);
        panelW = Math.min(380, w - 16);
        panelX = x + (w - panelW) / 2;
        itemTopY = y + (compact ? 18 : 40);
        infoY = y + (compact ? 35 : 60);
        fieldY = y + (compact ? 58 : 96);
        buttonY = fieldY + (compact ? 23 : 26);
        buttonH = compact ? 18 : 20;
        statusY = y + (compact ? 103 : 150);
        input = new EditBox(font, panelX, fieldY, panelW, 20, Ui.tr("transfer.quantity"));
        input.setMaxLength(6);
        input.setValue(draft);
        addRenderableWidget(input);
        int bw = (panelW - 8) / 2;
        confirm = addRenderableWidget(Button.builder(Ui.tr("transfer.confirm"), b -> {
            if (minecraft.gui.screen() == this && children().contains(b) && valid.getAsBoolean()) start();
        }).bounds(panelX, buttonY, bw, buttonH).build());
        addRenderableWidget(Button.builder(Ui.tr("region.cancel"), b -> {
            if (minecraft.gui.screen() == this && children().contains(b)) onClose();
        }).bounds(panelX + bw + 8, buttonY, bw, buttonH).build());
        input.setResponder(value -> { draft = value; updateConfirm(); });
        setInitialFocus(input);
        updateConfirm();
    }

    private void updateConfirm() {
        if (confirm == null) return;
        if (output == null) {
            confirm.active = false;
            return;
        }
        confirm.active = parse(input.getValue()) > 0 && parse(input.getValue()) <= available;
    }

    private static int parse(String value) {
        String text = value == null ? "" : value.strip();
        if (text.isEmpty() || text.length() > 6 || !text.chars().allMatch(Character::isDigit)) return -1;
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException failure) {
            return -1;
        }
    }

    private void start() {
        if (!valid.getAsBoolean()) { minecraft.gui.setScreen(null); return; }
        int count = parse(input.getValue());
        if (count <= 0) { setStatus(Ui.text("transfer.invalid"), RegionFlow.ERROR_COLOR); return; }
        if (count > available) { setStatus(Ui.text("transfer.exceed", available), RegionFlow.ERROR_COLOR); return; }
        if (output == null) { setStatus(Ui.text("transfer.no_output"), RegionFlow.ERROR_COLOR); return; }
        String error = TransferAutomation.start(minecraft, catalog, region, itemId, count);
        if (error != null) { setStatus(error, RegionFlow.ERROR_COLOR); return; }
        minecraft.gui.setScreen(null);
    }

    private void setStatus(String text, int color) {
        status = text;
        statusColor = color;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void tick() {
        if (!valid.getAsBoolean()) minecraft.gui.setScreen(null);
    }

    @Override public void onClose() {
        if (valid.getAsBoolean() && back != null) back.run();
        else minecraft.gui.setScreen(null);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(x, y, x + w, y + h, 0xEE18212B);
        g.fill(x, y, x + w, y + 2, 0xFF62BF94);
        g.centeredText(font, title, width / 2, y + 10, 0xFFFFFFFF);
        String name = ItemCatalog.displayName(itemId);
        var stack = ItemCatalog.stack(itemId);
        if (stack != null && !stack.isEmpty()) g.item(stack, panelX, itemTopY);
        g.text(font, font.plainSubstrByWidth(name, panelW - 26), panelX + 22, itemTopY + 3, 0xFFE5ECF2);
        int infoStep = compact ? 11 : 12;
        g.text(font, font.plainSubstrByWidth(Ui.text("transfer.available", available), panelW), panelX, infoY, 0xFFA5E5BE);
        if (output == null) {
            g.text(font, font.plainSubstrByWidth(Ui.text("transfer.no_output"), panelW), panelX, infoY + infoStep,
                    RegionFlow.ERROR_COLOR);
        } else {
            g.text(font, font.plainSubstrByWidth(Ui.text("transfer.output_at", ChestFlow.kindLabel(output.kind()),
                    OutputChestFlow.position(output.key())), panelW), panelX, infoY + infoStep, 0xFFB9C9D8);
        }
        if (!compact) {
            g.text(font, Ui.text("transfer.quantity"), panelX, fieldY - 12, 0xFFB9C9D8);
        }
        if (!status.isEmpty() && statusY + 9 <= y + h) {
            g.text(font, font.plainSubstrByWidth(status, panelW), panelX, statusY, statusColor);
        }
        super.extractRenderState(g, mouseX, mouseY, partialTick);
    }
}
