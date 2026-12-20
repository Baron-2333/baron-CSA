package b23.csa.client;

/** Responsive screen frame shared by the mod's menus. */
final class Layout {
    record Frame(int left, int top, int width, int height) {}

    private Layout() {}

    static Frame frame(int screenWidth, int screenHeight) {
        int margin = Math.max(4, Math.min(14, Math.min(screenWidth, screenHeight) / 18));
        return new Frame(margin, margin, Math.max(160, screenWidth - margin * 2),
                Math.max(100, screenHeight - margin * 2));
    }

    static int columns(int innerWidth, int cellWidth) {
        return Math.max(1, innerWidth / Math.max(1, cellWidth));
    }
}
