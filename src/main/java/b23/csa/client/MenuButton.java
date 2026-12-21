package b23.csa.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** Replaces only the plate and label color; input and narration stay with Button. */
final class MenuButton extends Button {
    private boolean selected;

    static void markSelected(Button button) {
        if (button instanceof MenuButton themed) themed.selected = true;
        button.active = false;
    }
    private MenuButton(Builder builder) {
        super(builder.x, builder.y, builder.width, builder.height, builder.label, builder.press, builder.narration);
        setTooltip(builder.tooltip);
    }

    @Override protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        MenuTheme.buttonPlate(g, getX(), getY(), getRight(), getBottom(), isActive(), isHovered(), isFocused(), selected, getAlpha());
        int color = MenuTheme.buttonText(isActive(), isHovered(), selected);
        MenuTheme.buttonLabel(g, Minecraft.getInstance().font, getMessage(), getX(), getY(),
                getWidth(), getHeight(), color, getAlpha());
    }

    // Vanilla exposes no button factory on Builder, so keep the same fluent API and override build().
    static final class Builder extends Button.Builder {
        private final Component label;
        private final Button.OnPress press;
        private int x, y, width = Button.DEFAULT_WIDTH, height = Button.DEFAULT_HEIGHT;
        private @Nullable Tooltip tooltip;
        private Button.CreateNarration narration = DEFAULT_NARRATION;

        Builder(Component label, Button.OnPress press) {
            super(label, press);
            this.label = label;
            this.press = press;
        }

        @Override public Builder pos(int x, int y) {
            this.x = x;
            this.y = y;
            return this;
        }

        @Override public Builder width(int width) {
            this.width = width;
            return this;
        }

        @Override public Builder size(int width, int height) {
            this.width = width;
            this.height = height;
            return this;
        }

        @Override public Builder bounds(int x, int y, int width, int height) {
            return pos(x, y).size(width, height);
        }

        @Override public Builder tooltip(@Nullable Tooltip tooltip) {
            this.tooltip = tooltip;
            return this;
        }

        @Override public Builder createNarration(Button.CreateNarration narration) {
            this.narration = narration;
            return this;
        }

        @Override public Button build() {
            return new MenuButton(this);
        }
    }
}
