package b23.csa.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** The draft is private to this screen; unsaved previews are discarded on exit. */
final class AppearanceScreen extends AppearanceScreenBase {
    private final BooleanSupplier valid;
    private final Runnable back;
    private AppearanceConfig.Finish finish;
    private int theme, accent, radius;
    private String image, status = "";
    private boolean error;
    private int ui, text, icons, left, top, right, bottom;
    private AppearanceImage.Picture picture;
    private enum ColorTarget { THEME, ACCENT }
    private enum Drag { PLANE, HUE }
    private ColorTarget target;
    private Drag drag;
    private PickerColor picked;
    private EditBox hexBox;
    private String hex;
    private Layout.Rect plane, hue, firstColor, secondColor;
    private boolean syncingHex;

    AppearanceScreen(Minecraft mc, BooleanSupplier valid, Runnable back) {
        super(Ui.tr("appearance.title"));
        this.valid = valid; this.back = back;
        Appearance.load(mc);
        loadDraft(Appearance.saved());
    }

    private void loadDraft(AppearanceConfig a) {
        theme = a.theme(); accent = a.accent(); finish = a.finish(); radius = a.radius();
        ui = a.ui(); text = a.text(); icons = a.icons(); image = a.image(); picture = null;
    }

    @Override protected void initMenu() {
        int panel = Math.min(416, width - 16);
        left = (width - panel) / 2; right = left + panel;
        top = Math.max(2, (height - 150) / 2); bottom = top + 150;
        int x = left + 9, w = panel - 18;
        drag = null;
        if (target != null) { initPicker(x, w); return; }
        var columns = Layout.categoryActions(x, top + 27, w, 2);
        firstColor = columns.get(0); secondColor = columns.get(1);
        button(Ui.tr("appearance.theme"), firstColor, () -> openPicker(ColorTarget.THEME, theme));
        button(Ui.tr("appearance.accent"), secondColor, () -> openPicker(ColorTarget.ACCENT, accent));
        var row = Layout.categoryActions(x, top + 47, w, image.isEmpty() ? 2 : 3);
        button(finishLabel(), row.get(0), () -> {
            var choices = AppearanceConfig.Finish.values(); finish = choices[(finish.ordinal() + 1) % choices.length];
            rebuildWidgets();
        });
        var round = row.get(1);
        slider("appearance.radius", round.x(), round.y() + 2, round.width(), 0, AppearanceConfig.MAX_RADIUS, radius, v -> radius = v);
        if (!image.isEmpty()) button(Ui.tr("appearance.image_clear"), row.get(2), () -> {
            picture = null; image = ""; notice("appearance.image_removed", false); rebuildWidgets();
        });
        slider("appearance.ui", x, top + 70, w, 75, 140, ui, v -> ui = v);
        slider("appearance.text", x, top + 86, w, 80, 120, text, v -> text = v);
        slider("appearance.icons", x, top + 102, w, 60, 125, icons, v -> icons = v);
        var actions = Layout.categoryActions(x, top + 128, w, 4);
        button(Ui.tr("appearance.preview"), actions.get(0), () -> apply(false));
        button(Ui.tr("appearance.save"), actions.get(1), () -> apply(true));
        button(Ui.tr("appearance.reset"), actions.get(2), () -> {
            loadDraft(AppearanceConfig.DEFAULT);
            apply(false);
        });
        button(Ui.tr("region.cancel"), actions.get(3), this::onClose);
    }

    private Component finishLabel() {
        return Ui.tr("appearance.finish." + finish.name().toLowerCase(Locale.ROOT));
    }
    private void openPicker(ColorTarget choice, int color) {
        target = choice; picked = PickerColor.rgb(color); hex = AppearanceConfig.hex(color);
        rebuildWidgets();
    }

    private void initPicker(int x, int w) {
        int fields = Math.max(92, w / 3);
        plane = new Layout.Rect(x, top + 25, w - fields - 27, 91);
        hue = new Layout.Rect(plane.right() + 6, plane.y(), 13, plane.height());
        int labels = hue.right() + 8;
        hexBox = MenuTheme.editBox(font, labels, top + 66, fields, 18, Ui.tr("appearance.hex"));
        hexBox.setMaxLength(7); hexBox.setValue(hex);
        hexBox.setResponder(value -> {
            hex = value;
            if (!syncingHex) {
                try { picked = PickerColor.rgb(AppearanceConfig.color(value)); }
                catch (IllegalArgumentException ignored) { /* Keep the last valid color until typing is complete. */ }
            }
        });
        addRenderableWidget(hexBox);
        var actions = Layout.categoryActions(x, top + 128, w, 2);
        button(Ui.tr("appearance.color_use"), actions.get(0), this::acceptColor);
        button(Ui.tr("region.cancel"), actions.get(1), this::dismissPicker);
    }

    private void acceptColor() {
        try {
            int rgb = AppearanceConfig.color(hex);
            if (target == ColorTarget.THEME) theme = rgb;
            else accent = rgb;
            target = null; drag = null; hexBox = null;
            apply(false);
            if (error) rebuildWidgets();
        } catch (IllegalArgumentException ignored) { /* Invalid hex has a visible hint; wait for correction. */ }
    }

    private void dismissPicker() { target = null; drag = null; hexBox = null; rebuildWidgets(); }

    @Override protected boolean menuClick(MouseButtonEvent e, boolean twice) {
        if (target != null && valid.getAsBoolean() && e.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            drag = plane.contains(e.x(), e.y()) ? Drag.PLANE : hue.contains(e.x(), e.y()) ? Drag.HUE : null;
            if (drag != null) { setFocused(null); sample(e); return true; }
        }
        return super.menuClick(e, twice);
    }

    @Override protected boolean menuDrag(MouseButtonEvent e, double dx, double dy) {
        if (drag != null && valid.getAsBoolean() && e.button() == InputConstants.MOUSE_BUTTON_LEFT) { sample(e); return true; }
        return super.menuDrag(e, dx, dy);
    }

    @Override protected boolean menuRelease(MouseButtonEvent e) {
        if (drag != null && e.button() == InputConstants.MOUSE_BUTTON_LEFT) { drag = null; return true; }
        return super.menuRelease(e);
    }

    private void sample(MouseButtonEvent e) {
        picked = drag == Drag.HUE ? picked.atHue((e.y() - hue.y()) / (hue.height() - 1))
                : picked.atPlane((e.x() - plane.x()) / (plane.width() - 1), (e.y() - plane.y()) / (plane.height() - 1));
        syncingHex = true;
        try { hexBox.setValue(AppearanceConfig.hex(picked.rgb())); }
        finally { syncingHex = false; }
    }
    private void button(Component label, Layout.Rect rect, Runnable run) {
        addRenderableWidget(MenuTheme.button(label, source -> {
            if (minecraft.gui.screen() == this && children().contains(source) && valid.getAsBoolean()) run.run();
        }).bounds(rect.x(), rect.y(), rect.width(), rect.height()).build());
    }
    private void slider(String key, int x, int y, int w, int min, int max, int selected, IntConsumer update) {
        var row = Layout.sliderRow(x, y, w);
        var track = row.track();
        addRenderableWidget(new AbstractSliderButton(track.x(), track.y(), track.width(), track.height(),
                Ui.tr(key, selected), (selected - min) / (double)(max - min)) {
            private int percent() { return min + (int)Math.round(value * (max - min)); }
            @Override protected void updateMessage() { setMessage(Ui.tr(key, percent())); }
            @Override protected void applyValue() { update.accept(percent()); }
            @Override public void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
                String message = getMessage().getString();
                var label = row.label();
                MenuTheme.sliderLabel(g, font, message, label);
                int start = getX() + 4, end = getRight() - 4, cy = getY() + getHeight() / 2;
                int stop = start + (int)Math.round(value * (end - start));
                boolean light = MenuTheme.lightTheme();
                int accent = MenuTheme.color(MenuTheme.BRASS);
                g.fill(start, cy - 1, end, cy + 1, light ? 0xFF98A2AE : 0xFF5B5961);
                if (stop > start) g.fill(start, cy - 1, stop, cy + 1, accent);
                int rim = light ? 0xFF465261 : 0xFFE7D4B7;
                int thumb = isFocused() || isHovered() ? accent : light ? 0xFFF1F4F8 : 0xFF33343A;
                g.fill(stop - 3, cy - 4, stop + 3, cy + 4, rim);
                g.fill(stop - 2, cy - 3, stop + 2, cy + 3, thumb);
                if ((label.contains(mx, my) || isHovered()) && font.width(message) * MenuTheme.textScale() > label.width())
                    MenuTheme.tooltip(g, getMessage(), mx, my);
            }
        });
    }

    private void apply(boolean store) {
        var draft = new AppearanceConfig(theme, accent, finish, ui, text, icons, radius, image);
        try {
            Appearance.preview(minecraft, draft, picture);
            if (store) { Appearance.save(minecraft, draft, picture); onClose(); }
            else { notice("appearance.previewed", false); rebuildWidgets(); }
        } catch (IOException | RuntimeException e) {
            Appearance.warn("Could not apply appearance", e);
            notice(store ? "appearance.save_error" : "appearance.image_error", true);
        }
    }

    @Override public void onFilesDrop(List<Path> paths) {
        if (!valid.getAsBoolean() || minecraft.gui.screen() != this) return;
        if (paths.size() != 1) { notice("appearance.image_hint", true); return; }
        try {
            var imported = AppearanceImage.read(paths.getFirst());
            picture = imported; image = imported.name(); notice("appearance.image_ready", false); rebuildWidgets();
        } catch (IOException | RuntimeException e) { notice("appearance.image_error", true); }
    }
    private void notice(String key, boolean failed) { status = key; error = failed; }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() { if (!valid.getAsBoolean()) minecraft.gui.setScreen(null); }
    @Override public void removed() { Appearance.clearPreview(minecraft); super.removed(); }
    @Override public void onClose() {
        if (!valid.getAsBoolean()) minecraft.gui.setScreen(null);
        else if (target != null) dismissPicker();
        else back.run();
    }

    @Override protected void drawMenu(GuiGraphicsExtractor g, int mx, int my, float delta) {
        MenuTheme.panel(g, left, top, right, bottom);
        if (target != null) { drawPicker(g); super.drawMenu(g, mx, my, delta); return; }
        MenuTheme.centeredText(g, font, title, width / 2, top + 5, MenuTheme.TEXT);
        int x = left + 9, w = right - left - 18;
        String info = Ui.text(status.isEmpty() ? "appearance.help" : status);
        MenuTheme.text(g, font, MenuTheme.fit(font, info, w), x, top + 117, error ? MenuTheme.ERROR : MenuTheme.MUTED);
        super.drawMenu(g, mx, my, delta);
        swatch(g, firstColor.x() + 6, firstColor.y() + 5, 10, 10, theme);
        swatch(g, secondColor.x() + 6, secondColor.y() + 5, 10, 10, accent);
        if (firstColor.contains(mx, my)) MenuTheme.tooltip(g, Component.literal(AppearanceConfig.hex(theme)), mx, my);
        if (secondColor.contains(mx, my)) MenuTheme.tooltip(g, Component.literal(AppearanceConfig.hex(accent)), mx, my);
        if (mx >= left && mx < right && my >= top + 117 && my < top + 128)
            MenuTheme.tooltip(g, Component.literal(info), mx, my);
    }

    private void drawPicker(GuiGraphicsExtractor g) {
        MenuTheme.centeredText(g, font, Ui.tr(target == ColorTarget.THEME ? "appearance.theme" : "appearance.accent"),
                width / 2, top + 6, MenuTheme.TEXT);
        for (int col = 0; col < plane.width(); col++) {
            int shade = new PickerColor(picked.hue(), col / (float)(plane.width() - 1), 1).rgb();
            g.fillGradient(plane.x() + col, plane.y(), plane.x() + col + 1, plane.bottom(), 0xFF000000 | shade, 0xFF000000);
        }
        for (int row = 0; row < hue.height(); row++) {
            int shade = new PickerColor(row / (float)(hue.height() - 1), 1, 1).rgb();
            g.fill(hue.x(), hue.y() + row, hue.right(), hue.y() + row + 1, 0xFF000000 | shade);
        }
        int px = plane.x() + Math.round(picked.saturation() * (plane.width() - 1));
        int py = plane.y() + Math.round((1 - picked.brightness()) * (plane.height() - 1));
        marker(g, px - 4, py - 4, px + 5, py + 5);
        int hy = hue.y() + Math.round(picked.hue() * (hue.height() - 1));
        marker(g, hue.x() - 2, hy - 2, hue.right() + 2, hy + 3);
        int x = hexBox.getX(), w = hexBox.getWidth();
        int middle = w / 2;
        swatch(g, x, top + 28, middle, 23, picked.rgb());
        swatch(g, x + middle, top + 28, w - middle, 23, target == ColorTarget.THEME ? theme : accent);
        MenuTheme.text(g, font, Ui.tr("appearance.hex"), x, top + 54, MenuTheme.TEXT);
        String info;
        try {
            AppearanceConfig.color(hex);
            info = "H " + Math.round(picked.hue() * 360) + "°  S " + Math.round(picked.saturation() * 100)
                    + "%  B " + Math.round(picked.brightness() * 100) + "%";
        } catch (IllegalArgumentException e) { info = Ui.text("appearance.invalid_hex"); }
        MenuTheme.text(g, font, MenuTheme.fit(font, info, w), x, top + 94, MenuTheme.MUTED);
    }

    private static void marker(GuiGraphicsExtractor g, int x, int y, int r, int b) {
        RoundedBox.frame(x, y, r, b, 2, 1, (l, t, rr, bb) -> g.fill(l, t, rr, bb, 0xFF000000));
        RoundedBox.frame(x + 1, y + 1, r - 1, b - 1, 1, 1, (l, t, rr, bb) -> g.fill(l, t, rr, bb, 0xFFFFFFFF));
    }

    private static void swatch(GuiGraphicsExtractor g, int x, int y, int w, int h, int rgb) {
        g.fill(x, y, x + w, y + h, 0xFF161418);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF000000 | rgb);
    }
}
