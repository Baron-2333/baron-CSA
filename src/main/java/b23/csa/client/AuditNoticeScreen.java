package b23.csa.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;

final class AuditNoticeScreen extends AppearanceScreenBase {
    private final BooleanSupplier valid;
    private final Runnable back;
    private AuditNoticeSettings draft;
    private String template;
    private String errorKey;
    private int panelX, panelY, panelW;

    AuditNoticeScreen(AuditNoticeSettings settings, BooleanSupplier valid, Runnable back) {
        super(Ui.tr("audit.settings"));
        this.draft = settings;
        this.template = settings.template();
        this.valid = valid;
        this.back = back;
    }

    @Override protected void initMenu() {
        panelW = Math.min(380, width - 12);
        panelX = (width - panelW) / 2;
        panelY = Math.max(4, (height - 122) / 2);
        int left = panelX + 8, inner = panelW - 16;
        var input = MenuTheme.editBox(font, left, panelY + 27, inner, 20, Ui.tr("audit.template"));
        input.setMaxLength(AuditNoticeSettings.MAX_TEMPLATE_LENGTH);
        input.setHint(Ui.tr("audit.template"));
        input.setValue(template);
        input.setResponder(value -> {
            template = value;
            errorKey = null;
        });
        addRenderableWidget(input);
        int controls = (inner - 4) / 2;
        button("audit.place", left, panelY + 64, controls, () -> {
            if (validateTemplate()) minecraft.gui.setScreen(new PlacementScreen());
        });
        button("audit.reset", left + controls + 4, panelY + 64, inner - controls - 4, () -> {
            draft = AuditNoticeSettings.DEFAULT;
            input.setValue(draft.template());
            errorKey = null;
        });
        button("audit.save", left, panelY + 90, controls, this::save);
        button("region.back", left + controls + 4, panelY + 90, inner - controls - 4, this::onClose);
    }

    private void button(String key, int x, int y, int w, Runnable click) {
        addRenderableWidget(MenuTheme.button(Ui.tr(key), ignored -> {
            if (valid.getAsBoolean()) click.run();
            else minecraft.gui.setScreen(null);
        }).bounds(x, y, w, 20).build());
    }

    private boolean validateTemplate() {
        if (AuditNoticeSettings.validTemplate(template)) return true;
        errorKey = "audit.template_error";
        return false;
    }

    private void save() {
        if (!validateTemplate()) return;
        try {
            AuditNoticeHud.save(minecraft, new AuditNoticeSettings(draft.x(), draft.y(), template));
            onClose();
        } catch (IOException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not save audit settings", failure);
            errorKey = "audit.settings_error";
        }
    }

    @Override public void tick() { if (!valid.getAsBoolean()) minecraft.gui.setScreen(null); }

    @Override public void onClose() {
        if (valid.getAsBoolean()) back.run();
        else minecraft.gui.setScreen(null);
    }

    @Override protected void drawMenu(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0x88000000 | (MenuTheme.BACKGROUND & 0xFFFFFF));
        MenuTheme.panel(graphics, panelX, panelY, panelX + panelW, panelY + 122);
        MenuTheme.centeredText(graphics, font, title, width / 2, panelY + 10, MenuTheme.TEXT);
        String hint = Ui.text(errorKey == null ? "audit.template_hint" : errorKey);
        MenuTheme.text(graphics, font, MenuTheme.fit(font, hint, panelW - 16), panelX + 8, panelY + 51,
                errorKey == null ? MenuTheme.MUTED : MenuTheme.ERROR);
        super.drawMenu(graphics, mouseX, mouseY, partialTick);
    }

    private final class PlacementScreen extends Screen {
        PlacementScreen() { super(Ui.tr("audit.place_hint")); }

        private AuditNoticeSettings at(double x, double y) {
            return new AuditNoticeSettings(Math.clamp(x / Math.max(1, width), 0.0, 1.0),
                    Math.clamp(y / Math.max(1, height), 0.0, 1.0), template);
        }

        @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
            graphics.fill(0, 0, width, height, 0x4D000000 | (MenuTheme.BACKGROUND & 0xFFFFFF));
            int promptY = mouseY < height / 2 ? height - 19 : 6;
            String prompt = font.plainSubstrByWidth(title.getString(), Math.max(0, width - 32));
            int plaqueW = font.width(prompt) + 24;
            int plaqueX = (width - plaqueW) / 2;
            MenuTheme.panel(graphics, plaqueX, promptY - 4, plaqueX + plaqueW, promptY + 13);
            graphics.centeredText(font, prompt, width / 2, promptY, MenuTheme.TEXT);
            var preview = at(mouseX, mouseY);
            AuditNoticeHud.draw(graphics, font, preview, preview.message("(-12, 64, 300)"));
        }

        @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
            draft = at(event.x(), event.y());
            onClose();
            return true;
        }

        @Override public void tick() { if (!valid.getAsBoolean()) minecraft.gui.setScreen(null); }

        @Override public void onClose() {
            minecraft.gui.setScreen(valid.getAsBoolean() ? AuditNoticeScreen.this : null);
        }
    }
}
