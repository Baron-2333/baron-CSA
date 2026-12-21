package b23.csa.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/** Iron, brass and copper finishes for the warehouse menus. Colors are packed ARGB. */
public final class MenuTheme {
    public static final int BACKGROUND = 0xFF171619;
    public static final int PANEL = 0xFF2B2A2B;
    public static final int SIDEBAR = 0xFF222124;
    public static final int BRASS = 0xFFD4AC66;
    public static final int TEXT = 0xFFF6E7D3;
    public static final int MUTED = 0xFFCBBFAB;
    public static final int SLOT = 0xFF242325;
    public static final int SELECTED = 0xFF684632;
    public static final int ORDER_SLOT = 0xFF382C29;
    public static final int SUCCESS = 0xFF9BCD9A;
    public static final int ERROR = 0xFFFFA795;

    private static final int SHADOW = 0xFF181518;
    private static final int IRON_EDGE = 0xFF454144;
    private static final int BRASS_DARK = 0xFF7D5E3A;
    private static final int BRASS_LIGHT = 0xFFF2D49A;

    private MenuTheme() {}

    static int color(int original) {
        var a = Appearance.current();
        return switch (original) {
            case PANEL -> 0xFF000000 | a.theme();
            case BACKGROUND, SIDEBAR, SLOT, SHADOW, IRON_EDGE -> a.theme() == AppearanceConfig.DEFAULT_THEME ? original
                    : mix(0xFF000000 | a.theme(), original == IRON_EDGE ? 0xFFFFFFFF : 0xFF000000,
                        original == IRON_EDGE ? 24 : original == BACKGROUND || original == SHADOW ? 38 : 18);
            case BRASS -> 0xFF000000 | a.accent();
            case BRASS_DARK, BRASS_LIGHT, SELECTED, ORDER_SLOT -> a.accent() == AppearanceConfig.DEFAULT_ACCENT ? original
                    : mix(0xFF000000 | a.accent(), original == BRASS_LIGHT ? 0xFFFFFFFF : 0xFF171619,
                        original == BRASS_LIGHT ? 34 : original == ORDER_SLOT ? 82 : 53);
            case TEXT, MUTED -> AppearanceConfig.dark(a.theme()) ? original
                    : original == TEXT ? 0xFF151317 : 0xFF333036;
            default -> original;
        };
    }

    private static int mix(int first, int second, int percent) {
        int result = 0xFF000000;
        for (int shift = 0; shift < 24; shift += 8) {
            result |= (((first >> shift & 255) * (100 - percent) + (second >> shift & 255) * percent) / 100) << shift;
        }
        return result;
    }

    static float textScale() { return Appearance.current().text() / 100f; }
    static float iconScale() { return Appearance.current().icons() / 100f; }
    static String fit(Font f, String label, int width) { return f.plainSubstrByWidth(label, (int)(Math.max(0, width) / textScale())); }

    private static void scaled(GuiGraphicsExtractor g, float x, float y, float factor, Runnable draw) {
        if (factor == 1 && x == 0 && y == 0) { draw.run(); return; }
        var pose = g.pose(); pose.pushMatrix();
        try { pose.translate(x, y); pose.scale(factor, factor); draw.run(); }
        finally { pose.popMatrix(); }
    }
    static void text(GuiGraphicsExtractor g, Font f, String label, int x, int y, int shade) {
        if (textScale() == 1) g.text(f, label, x, y, color(shade));
        else scaled(g, x, y, textScale(), () -> g.text(f, label, 0, 0, color(shade)));
    }
    static void text(GuiGraphicsExtractor g, Font f, Component label, int x, int y, int shade) { text(g, f, label.getVisualOrderText(), x, y, shade); }
    static void text(GuiGraphicsExtractor g, Font f, FormattedCharSequence label, int x, int y, int shade) {
        if (textScale() == 1) g.text(f, label, x, y, color(shade));
        else scaled(g, x, y, textScale(), () -> g.text(f, label, 0, 0, color(shade)));
    }
    static void centeredText(GuiGraphicsExtractor g, Font f, String label, int x, int y, int shade) {
        text(g, f, label, x - (int)(f.width(label) * textScale() / 2), y, shade);
    }
    static void centeredText(GuiGraphicsExtractor g, Font f, Component label, int x, int y, int shade) {
        text(g, f, label, x - (int)(f.width(label) * textScale() / 2), y, shade);
    }
    static void buttonLabel(GuiGraphicsExtractor g, Font f, Component label,
                            int x, int y, int width, int height, int shade, float opacity) {
        int measured = f.width(label);
        if (measured == 0) return;
        float scale = Math.min(textScale(), (width - 6f) / measured);
        scale = Math.min(scale, (height - 4f) / f.lineHeight);
        if (scale <= 0) return;
        int alpha = Math.max(4, Math.round(Math.clamp(opacity, 0f, 1f) * 255));
        if (opacity <= 0) return;
        scaled(g, x + (width - measured * scale) / 2, y + (height - f.lineHeight * scale) / 2, scale,
                () -> g.text(f, label, 0, 0, alpha << 24 | (shade & 0xFFFFFF)));
    }
    static void item(GuiGraphicsExtractor g, ItemStack stack, int x, int y) {
        float s = iconScale(); int inset = s > 1 ? 0 : Math.round((16 - 16 * s) / 2);
        scaled(g, x + inset, y + (s > 1 ? Math.min(0, 18 - Math.round(16 * s)) : inset), s,
                () -> g.item(stack, 0, 0));
    }
    static int itemLabelOffset() { return Math.max(24, 7 + Math.round(16 * iconScale())); }
    static void tooltip(GuiGraphicsExtractor g, Component label, int x, int y) {
        g.setTooltipForNextFrame(label, x, y);
    }

    /** Paint inside the given bounds; right and bottom are exclusive. */
    public static void panel(GuiGraphicsExtractor g, int left, int top, int right, int bottom) {
        if (right - left < 8 || bottom - top < 8) return;
        var a = Appearance.current();
        if (a.radius() > 0) {
            roundedPanel(g, left, top, right, bottom, a);
            return;
        }
        if (a.finish() == AppearanceConfig.Finish.GLASS) {
            g.fill(left, top, right, top + 2, color(BRASS_DARK));
            g.fill(left, bottom - 2, right, bottom, color(BRASS_DARK));
            g.fill(left, top + 2, left + 2, bottom - 2, color(BRASS_DARK));
            g.fill(right - 2, top + 2, right, bottom - 2, color(BRASS_DARK));
        } else {
            g.fill(left, top, right, bottom, color(BACKGROUND));
            g.fill(left + 1, top + 1, right - 1, bottom - 1, color(BRASS_DARK));
        }
        int base = color(PANEL);
        g.fill(left + 2, top + 2, right - 2, bottom - 2, a.finish() == AppearanceConfig.Finish.GLASS ? (base & 0xFFFFFF) | 0xBB000000 : base);
        if (Appearance.background(g, left + 3, top + 4, right - 3, bottom - 3)) {
            int alpha = a.finish() == AppearanceConfig.Finish.GLASS ? 0x77000000 : 0x99000000;
            g.fill(left + 3, top + 4, right - 3, bottom - 3, alpha | (base & 0xFFFFFF));
        }
        if (a.finish() == AppearanceConfig.Finish.GLASS) {
            g.fill(left + 3, top + 4, right - 3, Math.min(bottom - 3, top + 14), 0x24FFFFFF);
        }
        g.fill(left + 2, top + 2, right - 2, top + 4, color(BRASS));
        g.fill(left + 2, top + 4, left + 3, bottom - 2, color(IRON_EDGE));
        g.fill(right - 3, top + 4, right - 2, bottom - 2, color(SHADOW));
        if (a.finish() == AppearanceConfig.Finish.METAL && right - left >= 20 && bottom - top >= 20) {
            rivet(g, left + 5, top + 6);
            rivet(g, right - 8, top + 6);
            rivet(g, left + 5, bottom - 9);
            rivet(g, right - 8, bottom - 9);
        }
    }

    private static void roundedPanel(GuiGraphicsExtractor g, int l, int t, int r, int b, AppearanceConfig a) {
        int radius = RoundedBox.radius(r - l, b - t, a.radius());
        boolean glass = a.finish() == AppearanceConfig.Finish.GLASS;
        int base = color(PANEL) & 0xFFFFFF;
        RoundedBox.frame(l, t, r, b, radius, 2, (x, y, xx, yy) -> {
            g.fill(x, y, xx, yy, color(BRASS_DARK));
            if (y < t + 4) g.fill(x, y, xx, Math.min(yy, t + 4), color(BRASS));
        });
        int il = l + 2, it = t + 2, ir = r - 2, ib = b - 2;
        RoundedBox.bands(il, it, ir, ib, radius - 2, (x, y, xx, yy) -> {
            g.fill(x, y, xx, yy, base | (glass ? 0xBB000000 : 0xFF000000));
            if (Appearance.hasBackground()) {
                g.enableScissor(x, y, xx, yy);
                try { Appearance.background(g, il, it, ir, ib); }
                finally { g.disableScissor(); }
                g.fill(x, y, xx, yy, base | (glass ? 0x77000000 : 0x99000000));
            }
            if (glass && y < it + 10) g.fill(x, y, xx, Math.min(yy, it + 10), 0x24FFFFFF);
        });
        int inset = Math.max(5, radius / 2);
        if (a.finish() == AppearanceConfig.Finish.METAL && r - l > 2 * inset + 6 && b - t > 2 * inset + 6) {
            rivet(g, l + inset, t + inset);
            rivet(g, r - inset - 3, t + inset);
            rivet(g, l + inset, b - inset - 3);
            rivet(g, r - inset - 3, b - inset - 3);
        }
    }

    private static void rivet(GuiGraphicsExtractor g, int x, int y) {
        g.fill(x, y, x + 3, y + 3, color(BRASS_DARK));
        g.fill(x, y, x + 2, y + 1, color(BRASS));
        g.fill(x + 1, y + 1, x + 2, y + 3, color(SHADOW));
    }

    static void caption(GuiGraphicsExtractor g, int left, int top, int right, int bottom) {
        g.fill(left, top, right, bottom, color(ORDER_SLOT));
        g.fill(left, top, left + 2, bottom, color(BRASS));
        g.fill(left + 2, bottom - 1, right, bottom, color(BRASS_DARK));
    }

    static void slot(GuiGraphicsExtractor g, int left, int top, int right, int bottom, int face, boolean highlighted) {
        if (right - left < 3 || bottom - top < 3) return;
        g.fill(left, top, right, bottom, color(highlighted ? BRASS : SHADOW));
        g.fill(left + 1, top + 1, right - 1, bottom - 1, color(face));
        if (!highlighted) g.fill(left + 1, bottom - 1, right - 1, bottom, color(IRON_EDGE));
    }

    // Translate status colors from callers outside the menu theme (notably the in-world flows).
    static int statusColor(int color) {
        return switch (color) {
            case RegionFlow.STATUS_COLOR -> MUTED;
            case RegionFlow.SUCCESS_COLOR -> SUCCESS;
            case RegionFlow.ERROR_COLOR -> ERROR;
            default -> color;
        };
    }

    public static Button.Builder button(Component label, Button.OnPress press) {
        return new MenuButton.Builder(label, press);
    }

    public static EditBox editBox(Font font, int x, int y, int width, int height, Component narration) {
        return new EditBox(font, x, y, width, height, narration) {
            {
                setTextColor(TEXT);
                setTextColorUneditable(MUTED);
            }

            @Override public void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
                // Keep vanilla's border, padding, caret and IME coordinates; add a metal trim outside it.
                g.fill(getX() - 1, getY() - 1, getRight() + 1, getBottom() + 1,
                        color(isFocused() ? BRASS_LIGHT : BRASS_DARK));
                super.extractWidgetRenderState(g, mouseX, mouseY, partialTick);
            }
        };
    }

    private static int buttonFace(boolean active, boolean hovered) {
        if (!active) return color(SIDEBAR);
        return Appearance.current().accent() == AppearanceConfig.DEFAULT_ACCENT
                && Appearance.current().theme() == AppearanceConfig.DEFAULT_THEME
                ? hovered ? 0xFF8E5A3F : 0xFF71442F : mix(color(BRASS), color(PANEL), hovered ? 53 : 70);
    }

    static int buttonText(boolean active, boolean hovered) {
        return AppearanceConfig.dark(buttonFace(active, hovered)) ? active ? TEXT : MUTED : 0xFF151317;
    }

    static void buttonPlate(GuiGraphicsExtractor g, int left, int top, int right, int bottom,
                            boolean active, boolean hovered, boolean focused, float opacity) {
        if (right - left < 4 || bottom - top < 4) return;
        int face = buttonFace(active, hovered);
        int edge = focused ? BRASS_LIGHT : hovered && active ? BRASS : active ? BRASS_DARK : IRON_EDGE;
        int bevel = !active ? IRON_EDGE : hovered ? 0xFFE9A97E : 0xFFC78255;
        if (active && Appearance.current().accent() != AppearanceConfig.DEFAULT_ACCENT) {
            bevel = mix(color(BRASS), 0xFFFFFFFF, hovered ? 32 : 12);
        }
        edge = color(edge);
        if (!active) bevel = color(bevel);
        int alpha = Math.round(Math.clamp(opacity, 0.0f, 1.0f) * 255.0f) << 24;
        int radius = Math.min(4, Appearance.current().radius() / 2);
        if (radius > 0) {
            int border = alpha | (edge & 0xFFFFFF), surface = alpha | (face & 0xFFFFFF);
            RoundedBox.frame(left, top, right, bottom, radius, 1, (x, y, r, b) -> g.fill(x, y, r, b, border));
            RoundedBox.bands(left + 1, top + 1, right - 1, bottom - 1, radius - 1,
                    (x, y, r, b) -> g.fill(x, y, r, b, surface));
            return;
        }
        g.fill(left, top, right, bottom, alpha | (edge & 0xFFFFFF));
        g.fill(left + 1, top + 1, right - 1, bottom - 1, alpha | (face & 0xFFFFFF));
        g.fill(left + 1, top + 1, right - 1, top + 2, alpha | (bevel & 0xFFFFFF));
        g.fill(left + 1, bottom - 2, right - 1, bottom - 1, alpha | (color(SHADOW) & 0xFFFFFF));
    }
}
