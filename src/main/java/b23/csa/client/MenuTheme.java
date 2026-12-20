package b23.csa.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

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

    /** Paint inside the given bounds; right and bottom are exclusive. */
    public static void panel(GuiGraphicsExtractor g, int left, int top, int right, int bottom) {
        if (right - left < 8 || bottom - top < 8) return;
        g.fill(left, top, right, bottom, BACKGROUND);
        g.fill(left + 1, top + 1, right - 1, bottom - 1, BRASS_DARK);
        g.fill(left + 2, top + 2, right - 2, bottom - 2, PANEL);
        g.fill(left + 2, top + 2, right - 2, top + 4, BRASS);
        g.fill(left + 2, top + 4, left + 3, bottom - 2, IRON_EDGE);
        g.fill(right - 3, top + 4, right - 2, bottom - 2, SHADOW);
        if (right - left >= 20 && bottom - top >= 20) {
            rivet(g, left + 5, top + 6);
            rivet(g, right - 8, top + 6);
            rivet(g, left + 5, bottom - 9);
            rivet(g, right - 8, bottom - 9);
        }
    }

    private static void rivet(GuiGraphicsExtractor g, int x, int y) {
        g.fill(x, y, x + 3, y + 3, BRASS_DARK);
        g.fill(x, y, x + 2, y + 1, BRASS);
        g.fill(x + 1, y + 1, x + 2, y + 3, SHADOW);
    }

    static void caption(GuiGraphicsExtractor g, int left, int top, int right, int bottom) {
        g.fill(left, top, right, bottom, ORDER_SLOT);
        g.fill(left, top, left + 2, bottom, BRASS);
        g.fill(left + 2, bottom - 1, right, bottom, BRASS_DARK);
    }

    static void slot(GuiGraphicsExtractor g, int left, int top, int right, int bottom, int face, boolean highlighted) {
        if (right - left < 3 || bottom - top < 3) return;
        g.fill(left, top, right, bottom, highlighted ? BRASS : SHADOW);
        g.fill(left + 1, top + 1, right - 1, bottom - 1, face);
        if (!highlighted) g.fill(left + 1, bottom - 1, right - 1, bottom, IRON_EDGE);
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
                        isFocused() ? BRASS_LIGHT : BRASS_DARK);
                super.extractWidgetRenderState(g, mouseX, mouseY, partialTick);
            }
        };
    }

    static void buttonPlate(GuiGraphicsExtractor g, int left, int top, int right, int bottom,
                            boolean active, boolean hovered, boolean focused, float opacity) {
        if (right - left < 4 || bottom - top < 4) return;
        int face = !active ? SIDEBAR : hovered ? 0xFF8E5A3F : 0xFF71442F;
        int edge = focused ? BRASS_LIGHT : hovered && active ? BRASS : active ? BRASS_DARK : IRON_EDGE;
        int bevel = !active ? IRON_EDGE : hovered ? 0xFFE9A97E : 0xFFC78255;
        int alpha = Math.round(Math.clamp(opacity, 0.0f, 1.0f) * 255.0f) << 24;
        g.fill(left, top, right, bottom, alpha | (edge & 0xFFFFFF));
        g.fill(left + 1, top + 1, right - 1, bottom - 1, alpha | (face & 0xFFFFFF));
        g.fill(left + 1, top + 1, right - 1, top + 2, alpha | (bevel & 0xFFFFFF));
        g.fill(left + 1, bottom - 2, right - 1, bottom - 1, alpha | (SHADOW & 0xFFFFFF));
    }
}
