package b23.csa.client;

/** Responsive screen frame shared by the mod's menus. */
final class Layout {
    record Frame(int left, int top, int width, int height) {}

    record StockGrid(int columns, int rows, int cellWidth, int cellHeight) {
        int pageSize() { return columns * rows; }
        boolean compact() { return cellHeight == 34; }
    }

    private Layout() {}

    static Frame frame(int screenWidth, int screenHeight) {
        int margin = Math.max(4, Math.min(14, Math.min(screenWidth, screenHeight) / 18));
        return new Frame(margin, margin, Math.max(160, screenWidth - margin * 2),
                Math.max(100, screenHeight - margin * 2));
    }

    static int rows(int footer, int firstRow, int rowHeight) {
        return Math.max(0, (footer - firstRow - 2) / rowHeight);
    }

    static boolean compact(int frameHeight) { return frameHeight < 160; }

    static int dashboardFirstRow(int frameHeight, boolean categories) {
        return compact(frameHeight) ? (categories ? 82 : 69) : (categories ? 103 : 82);
    }

    static int categoryGridTop(int frameHeight, int innerWidth) {
        if (!compact(frameHeight)) return 100;
        return innerWidth >= 240 ? 68 : 78;
    }

    static StockGrid stockGrid(int width, int height) {
        int columns = Math.min(9, columns(width, 46));
        int cellHeight = height >= 44 ? 44 : 34;
        return new StockGrid(columns, height / cellHeight, Math.min(52, width / columns), cellHeight);
    }

    static int columns(int innerWidth, int cellWidth) {
        return Math.max(1, innerWidth / Math.max(1, cellWidth));
    }
}
