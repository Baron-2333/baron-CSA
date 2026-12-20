package b23.csa.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

final class AuditIssuesScreen extends Screen {
    private static final int ROW_HEIGHT = 22;
    private final List<AuditIssues.Entry> issues;
    private final BooleanSupplier valid;
    private final Runnable back;
    private AuditIssues.Entry selected;
    private List<Map.Entry<String, Integer>> items = List.of();
    private int listPage, page, rows, left, top, inner, firstY, footer;
    private Button previous, next;

    AuditIssuesScreen(List<AuditIssues.Entry> issues, BooleanSupplier valid, Runnable back) {
        super(Ui.tr("audit.issues"));
        this.issues = issues;
        this.valid = valid;
        this.back = back;
    }

    @Override protected void init() {
        var frame = Layout.frame(width, height);
        left = frame.left() + 12;
        top = frame.top();
        inner = Math.max(132, frame.width() - 24);
        firstY = top + 56;
        footer = top + frame.height() - 26;
        rows = Math.max(1, (footer - firstY - 2) / ROW_HEIGHT);
        page = Math.clamp(page, 0, pages() - 1);
        int nav = Math.clamp((inner - 76) / 2, 24, 70);
        previous = button("region.previous", left, footer, nav, () -> { page--; updateNavigation(); });
        next = button("region.next", left + nav + 4, footer, nav, () -> { page++; updateNavigation(); });
        button("region.back", left + inner - 68, footer, 68, this::onClose);
        if (selected == null) {
            button("audit.settings", left + inner - 108, top + 26, 108, () -> minecraft.gui.setScreen(
                    new AuditNoticeScreen(AuditNoticeHud.settings(minecraft), valid, this::openList)));
        }
        updateNavigation();
    }

    private Button button(String key, int x, int y, int w, Runnable click) {
        return addRenderableWidget(MenuTheme.button(Ui.tr(key), ignored -> {
            if (valid.getAsBoolean()) click.run();
            else minecraft.gui.setScreen(null);
        }).bounds(x, y, w, 20).build());
    }

    private void openList() { minecraft.gui.setScreen(valid.getAsBoolean() ? this : null); }

    private int entryCount() { return selected == null ? issues.size() : items.size(); }

    private int pages() { return entryCount() == 0 ? 1 : 1 + (entryCount() - 1) / rows; }

    private void updateNavigation() {
        previous.active = page > 0;
        next.active = page + 1 < pages();
    }

    @Override public void tick() { if (!valid.getAsBoolean()) minecraft.gui.setScreen(null); }

    @Override public void onClose() {
        if (!valid.getAsBoolean()) minecraft.gui.setScreen(null);
        else if (selected != null) {
            selected = null;
            items = List.of();
            page = listPage;
            rebuildWidgets();
        } else back.run();
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        if (!valid.getAsBoolean() || selected != null || event.button() != InputConstants.MOUSE_BUTTON_LEFT
                || event.x() < left || event.x() >= left + inner || event.y() < firstY) return false;
        double offset = event.y() - firstY;
        int row = (int) (offset / ROW_HEIGHT);
        int index = page * rows + row;
        if (row >= rows || offset - row * ROW_HEIGHT >= ROW_HEIGHT - 2 || index >= issues.size()) return false;
        listPage = page;
        page = 0;
        selected = issues.get(index);
        items = List.copyOf(selected.items().entrySet());
        rebuildWidgets();
        return true;
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        MenuTheme.panel(graphics, left - 12, top, left + inner + 12, footer + 26);
        graphics.centeredText(font, title, width / 2, top + 9, MenuTheme.TEXT);
        if (selected == null) {
            line(graphics, Ui.text("audit.issue_count", issues.size()), left, top + 32, inner - 114, MenuTheme.MUTED);
            if (issues.isEmpty()) line(graphics, Ui.text("audit.issues_empty"), left, firstY + 10, inner, MenuTheme.MUTED);
        } else {
            line(graphics, position(selected), left, top + 26, inner, MenuTheme.ERROR);
            line(graphics, Ui.text("audit.wrong_items"), left, top + 40, inner, MenuTheme.MUTED);
        }
        int start = page * rows;
        for (int i = 0; i < rows && start + i < entryCount(); i++) {
            int y = firstY + i * ROW_HEIGHT;
            boolean hover = mouseX >= left && mouseX < left + inner && mouseY >= y && mouseY < y + ROW_HEIGHT - 2;
            boolean highlighted = hover && selected == null;
            MenuTheme.slot(graphics, left, y, left + inner, y + ROW_HEIGHT - 2,
                    highlighted ? MenuTheme.SELECTED : (i & 1) == 0 ? MenuTheme.SLOT : MenuTheme.SIDEBAR, highlighted);
            String label;
            if (selected == null) {
                label = position(issues.get(start + i));
            } else {
                var item = items.get(start + i);
                label = "×" + item.getValue() + "  " + ItemCatalog.displayName(item.getKey());
            }
            line(graphics, label, left + 6, y + 6, inner - 12, MenuTheme.TEXT);
            if (hover) graphics.setTooltipForNextFrame(Component.literal(label), mouseX, mouseY);
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private static String position(AuditIssues.Entry entry) {
        return AuditIssues.position(entry.key()) + " · " + ChestFlow.kindLabel(entry.kind()) + " · " + entry.key().dimension();
    }

    private void line(GuiGraphicsExtractor graphics, String value, int x, int y, int maxWidth, int color) {
        graphics.text(font, font.plainSubstrByWidth(value, maxWidth), x, y, color);
    }
}
