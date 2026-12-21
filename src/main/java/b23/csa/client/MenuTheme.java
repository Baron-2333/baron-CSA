package b23.csa.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/** User-colored translucent or solid warehouse menus. Colors are packed ARGB. */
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
            case BACKGROUND, SIDEBAR, SLOT, SHADOW, IRON_EDGE -> mix(0xFF000000 | a.theme(), original == IRON_EDGE ? 0xFFFFFFFF : 0xFF000000,
                        original == IRON_EDGE ? 24 : original == BACKGROUND || original == SHADOW ? 38 : 18);
            case BRASS -> 0xFF000000 | a.accent();
            case BRASS_DARK, BRASS_LIGHT, SELECTED, ORDER_SLOT -> mix(0xFF000000 | a.accent(), original == BRASS_LIGHT ? 0xFFFFFFFF : 0xFF171619,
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
    static boolean lightTheme() { return !AppearanceConfig.dark(Appearance.current().theme()); }

    static int ink(int shade) {
        return lightTheme() ? lightInk(shade) : color(shade);
    }

    private static int lightInk(int shade) {
        return switch (shade) {
            case TEXT -> 0xFF242932;
            case MUTED -> 0xFF424A56;
            case SUCCESS -> 0xFF224F3D;
            case ERROR -> 0xFF7C302A;
            case BRASS -> 0xFFF6E7D3; // Captions use a dark plaque, not the panel face.
            default -> color(shade);
        };
    }

    static int stockInk(int shade, int face) {
        if (!lightTheme()) return color(shade);
        if (!AppearanceConfig.dark(color(face))) return lightInk(shade);
        return shade == TEXT || shade == MUTED ? shade : color(shade);
    }

    static void sliderLabel(GuiGraphicsExtractor g, Font f, String label, Layout.Rect area) {
        SmoothLabels.draw(g, label, area.x(), area.y(), area.width(), area.height(), ink(TEXT), false, textScale());
    }
    static float iconScale() { return Appearance.current().icons() / 100f; }
    static String fit(Font f, String label, int width) { return SmoothText.fit(label, Math.max(0, width) / textScale()); }

    private static void scaled(GuiGraphicsExtractor g, float x, float y, float factor, Runnable draw) {
        if (factor == 1 && x == 0 && y == 0) { draw.run(); return; }
        var pose = g.pose(); pose.pushMatrix();
        try { pose.translate(x, y); pose.scale(factor, factor); draw.run(); }
        finally { pose.popMatrix(); }
    }
    static void text(GuiGraphicsExtractor g, Font f, String label, int x, int y, int shade) {
        SmoothLabels.draw(g, label, x, y, Math.max(1, SmoothText.width(label) * textScale() + 3),
                11 * textScale(), ink(shade), false, textScale());
    }
    static void text(GuiGraphicsExtractor g, Font f, Component label, int x, int y, int shade) { text(g, f, label.getString(), x, y, shade); }
    static void text(GuiGraphicsExtractor g, Font f, FormattedCharSequence label, int x, int y, int shade) {
        if (textScale() == 1) g.text(f, label, x, y, ink(shade), !lightTheme());
        else scaled(g, x, y, textScale(), () -> g.text(f, label, 0, 0, ink(shade), !lightTheme()));
    }
    static void centeredText(GuiGraphicsExtractor g, Font f, String label, int x, int y, int shade) {
        SmoothLabels.draw(g, label, x - 512, y, 1024, 11 * textScale(), ink(shade), true, textScale());
    }
    static void centeredText(GuiGraphicsExtractor g, Font f, Component label, int x, int y, int shade) {
        centeredText(g, f, label.getString(), x, y, shade);
    }
    static void buttonLabel(GuiGraphicsExtractor g, Font f, Component label,
                            int x, int y, int width, int height, int shade, float opacity) {
        if (opacity <= 0) return;
        int alpha = Math.max(4, Math.round(Math.clamp(opacity, 0f, 1f) * 255));
        SmoothLabels.draw(g, label.getString(), x + 3, y + 1, width - 6, height - 2,
                alpha << 24 | (shade & 0xFFFFFF), true, textScale());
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
        panel(g, left, top, right, bottom, 0);
    }

    static void panel(GuiGraphicsExtractor g, int left, int top, int right, int bottom, int sidebar) {
        if (right - left < 8 || bottom - top < 8) return;
        var a = Appearance.current();
        boolean glass = a.finish() == AppearanceConfig.Finish.TRANSLUCENT;
        int rgb = color(PANEL) & 0xFFFFFF;
        int accent = color(BRASS) & 0xFFFFFF;
        int rim = glass ? 0xB0000000 | (mix(color(BRASS), 0xFFFFFFFF, 18) & 0xFFFFFF) : 0xFF000000 | accent;
        SurfaceTextures.draw(g, left, top, right, bottom, a.radius(), (glass ? 0xA8000000 : 0xFF000000) | rgb,
                (glass ? 0x6A000000 : 0x99000000) | rgb, rim, glass, Appearance.backgroundImage(),
                sidebar, (glass ? 0x58000000 : 0xFF000000) | (color(SIDEBAR) & 0xFFFFFF), 0x9A000000 | accent);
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
                // Keep vanilla's border, padding, caret and IME coordinates; add an accent trim outside it.
                g.fill(getX() - 1, getY() - 1, getRight() + 1, getBottom() + 1,
                        color(isFocused() ? BRASS_LIGHT : BRASS_DARK));
                super.extractWidgetRenderState(g, mouseX, mouseY, partialTick);
            }
        };
    }

    private static int buttonFace(boolean active, boolean hovered, boolean selected) {
        var a = Appearance.current();
        if (selected) return a.buttonFace(true);
        if (!active) return color(SIDEBAR);
        return a.buttonFace(hovered);
    }

    static int buttonText(boolean active, boolean hovered, boolean selected) {
        var a = Appearance.current();
        int face = buttonFace(active, hovered, selected);
        if (active || selected) return a.accentInk(face);
        return AppearanceConfig.dark(face) ? active || selected ? TEXT : MUTED : 0xFF242932;
    }

    static void buttonPlate(GuiGraphicsExtractor g, int left, int top, int right, int bottom,
                            boolean active, boolean hovered, boolean focused, boolean selected, float opacity) {
        if (right - left < 4 || bottom - top < 4) return;
        int face = buttonFace(active, hovered, selected);
        boolean custom = active || selected;
        int edge = focused ? BRASS_LIGHT : selected || (hovered && active) || custom ? BRASS : active ? BRASS_DARK : IRON_EDGE;
        edge = color(edge);
        int alpha = Math.round(Math.clamp(opacity, 0.0f, 1.0f) * 255.0f) << 24;
        int radius = Math.min(7, Appearance.current().radius() / 2);
        boolean glass = Appearance.current().finish() == AppearanceConfig.Finish.TRANSLUCENT;
        int border = (glass && !custom ? (alpha >>> 24) * 136 / 255 << 24 : alpha) | ((custom ? edge : mix(edge, 0xFFFFFFFF, glass ? 35 : 8)) & 0xFFFFFF);
        int surface = (glass ? (alpha >>> 24) * (custom ? 94 : 80) / 100 << 24 : alpha) | (face & 0xFFFFFF);
        SurfaceTextures.draw(g, left, top, right, bottom, radius, surface, 0, border, glass && opacity > 0.99f, null, 0, 0, 0);
    }
}
