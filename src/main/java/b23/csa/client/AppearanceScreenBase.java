package b23.csa.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** One viewport for drawing, hit-testing, dragging and widget layout. */
public abstract class AppearanceScreenBase extends Screen {
    private static AppearanceConfig.Viewport drawing;
    private AppearanceConfig.Viewport viewport;
    AppearanceScreenBase(Component title) { super(title); }

    @Override protected final void init() {
        Appearance.load(minecraft);
        viewport = AppearanceConfig.viewport(minecraft.getWindow().getGuiScaledWidth(),
                minecraft.getWindow().getGuiScaledHeight(), Appearance.current().ui());
        width = viewport.width(); height = viewport.height();
        initMenu();
    }

    protected abstract void initMenu();

    // Background extraction happens outside the menu pose, so vanilla's virtual width
    // would leave a partial-screen grey rectangle at non-default menu sizes.
    @Override public final void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) { }
    @Override public final void extractTransparentBackground(GuiGraphicsExtractor g) { }

    @Override public final void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        var view = viewport;
        if (view == null) return;
        SurfaceTextures.beginFrame(minecraft);
        SmoothLabels.beginFrame(minecraft);
        float scale = (float)view.scale();
        var pose = g.pose();
        pose.pushMatrix();
        var previous = drawing;
        drawing = view;
        try {
            pose.scale(scale, scale);
            drawMenu(g, (int)Math.floor(view.local(mx)), (int)Math.floor(view.local(my)), delta);
        } finally { drawing = previous; pose.popMatrix(); }
    }

    protected void drawMenu(GuiGraphicsExtractor g, int mx, int my, float delta) {
        super.extractRenderState(g, mx, my, delta);
    }

    public static int pixel(int coordinate) { return drawing == null ? coordinate : drawing.pixel(coordinate); }

    public static Renderable scalePreedit(Renderable overlay) {
        var view = drawing;
        if (view == null || view.scale() == 1 || overlay == null) return overlay;
        return (g, mx, my, delta) -> {
            var pose = g.pose();
            pose.pushMatrix();
            try {
                pose.scale((float)view.scale());
                overlay.extractRenderState(g, (int)view.local(mx), (int)view.local(my), delta);
            } finally { pose.popMatrix(); }
        };
    }

    private MouseButtonEvent local(MouseButtonEvent event) {
        return new MouseButtonEvent(viewport.local(event.x()), viewport.local(event.y()), event.buttonInfo());
    }

    @Override public final boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        return viewport != null && menuClick(local(event), twice);
    }

    protected boolean menuClick(MouseButtonEvent event, boolean twice) { return super.mouseClicked(event, twice); }
    @Override public boolean mouseReleased(MouseButtonEvent event) { return viewport != null && menuRelease(local(event)); }
    protected boolean menuRelease(MouseButtonEvent event) { return super.mouseReleased(event); }
    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        return viewport != null && menuDrag(local(event), viewport.local(dx), viewport.local(dy));
    }
    protected boolean menuDrag(MouseButtonEvent event, double dx, double dy) { return super.mouseDragged(event, dx, dy); }
    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        return viewport != null && super.mouseScrolled(viewport.local(x), viewport.local(y), dx, dy);
    }
    @Override public void mouseMoved(double x, double y) { if (viewport != null) super.mouseMoved(viewport.local(x), viewport.local(y)); }
}
