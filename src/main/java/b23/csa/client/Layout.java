package b23.csa.client;

/** Responsive screen frame shared by the mod's menus. */
final class Layout {
    record Frame(int left, int top, int width, int height) {}

    record StockGrid(int columns, int rows, int cellWidth, int cellHeight) {
        int pageSize() { return columns * rows; }
        boolean compact() { return cellHeight == 34; }
    }

    record OrderLayout(int stockWidth, int orderX, int orderWidth, int firstLineY, int lineRows, int buttonY) {}

    static OrderLayout orderLayout(int x, int y, int width, int footer) {
        int orderWidth = Math.min(166, Math.max(96, width * 44 / 100));
        orderWidth = Math.min(orderWidth, width - 44);
        int stockWidth = width - orderWidth - 6;
        int firstLine = y + 77;
        return new OrderLayout(stockWidth, x + stockWidth + 6, orderWidth, firstLine,
                Math.max(0, (footer - 14 - firstLine) / 14), footer);
    }

    record StockTile(float centerX, float iconY, float nameY, float quantityY, float totalY) {}

    static final int INPUT_PORT_Y = 36;
    static final int OUTPUT_PORT_Y = 52;
    static final int PORT_HEIGHT = 14;
    static final int STOCK_ROWS_Y = OUTPUT_PORT_Y + PORT_HEIGHT + 2;

    record Rect(int x, int y, int width, int height) {
        int right() { return x + width; }
        int bottom() { return y + height; }
        boolean contains(double px, double py) { return px >= x && px < right() && py >= y && py < bottom(); }
    }

    record StockControls(Rect previous, Rect name, Rect next, Rect create, Rect intake, Rect input,
                         Rect scan, Rect sort, Rect output) {}

    static StockControls stockControls(int x, int y, int width) {
        int gap = 3;
        int port = Math.min(112, Math.max(34, width / 3));
        int right = x + width - port;
        int leftWidth = right - gap - x;
        int arrow = 13;
        int head = y + 20;
        int scan = (leftWidth - gap) / 2;
        return new StockControls(new Rect(x, head, arrow, PORT_HEIGHT),
                new Rect(x + arrow + gap, head, leftWidth - (arrow + gap) * 2, PORT_HEIGHT),
                new Rect(x + leftWidth - arrow, head, arrow, PORT_HEIGHT),
                new Rect(right, head, port, PORT_HEIGHT),
                new Rect(x, y + INPUT_PORT_Y, leftWidth, PORT_HEIGHT),
                new Rect(right, y + INPUT_PORT_Y, port, PORT_HEIGHT),
                new Rect(x, y + OUTPUT_PORT_Y, scan, PORT_HEIGHT),
                new Rect(x + scan + gap, y + OUTPUT_PORT_Y, leftWidth - scan - gap, PORT_HEIGHT),
                new Rect(right, y + OUTPUT_PORT_Y, port, PORT_HEIGHT));
    }

    record CategoryCards(int x, int y, int width, int columns, int rows) {
        int pageSize() { return columns * rows; }
        Rect tile(int index) {
            int col = index % columns;
            int gap = 4;
            int usable = width - gap * (columns - 1);
            int left = x + usable * col / columns + gap * col;
            return new Rect(left, y + index / columns * 22, usable * (col + 1) / columns - usable * col / columns, 20);
        }
    }

    static CategoryCards categoryCards(int x, int y, int width, int footer) {
        return new CategoryCards(x, y, width, Math.clamp((width + 4) / 100, 1, 6), rows(footer, y, 22));
    }

    private Layout() {}

    static StockTile stockTile(int x, int y, int width, int height, boolean name, boolean grouped) {
        int contentHeight = 12 + 1 + (name ? 8 : 0) + (grouped ? 16 : 8);
        float iconY = y + 1 + (height - 3 - contentHeight) / 2.0f;
        float nameY = iconY + 13;
        float quantityY = nameY + (name ? 8 : 0);
        return new StockTile(x + (width - 1) / 2.0f, iconY, nameY, quantityY, quantityY + (grouped ? 8 : 0));
    }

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
        int columns = Math.min(9, columns(width, 36));
        int cellHeight = height >= 44 ? 44 : 34;
        return new StockGrid(columns, height / cellHeight, Math.min(52, width / columns), cellHeight);
    }

    static int columns(int innerWidth, int cellWidth) {
        return Math.max(1, innerWidth / Math.max(1, cellWidth));
    }
}
