package b23.csa.client;

/** Horizontal pixel bands shared by solid fills, frames and rectangular texture clips. */
final class RoundedBox {
    private RoundedBox() {}

    interface Band { void draw(int left, int top, int right, int bottom); }

    static int radius(int width, int height, int requested) {
        return Math.max(0, Math.min(requested, Math.min(width, height) / 2));
    }

    static int inset(int row, int height, int radius) {
        int edge = Math.min(row, height - 1 - row);
        if (edge >= radius) return 0;
        double dy = radius - edge - 0.5;
        return Math.max(0, (int)Math.ceil(radius - Math.sqrt(radius * radius - dy * dy) - 0.5));
    }

    static void bands(int left, int top, int right, int bottom, int requested, Band draw) {
        int h = bottom - top, w = right - left;
        if (w <= 0 || h <= 0) return;
        int radius = radius(w, h, requested), first = 0;
        while (first < h) {
            int inset = inset(first, h, radius);
            int next = first + 1;
            while (next < h && inset(next, h, radius) == inset) next++;
            draw.draw(left + inset, top + first, right - inset, top + next);
            first = next;
        }
    }

    /** True hollow frame; the inner pixels remain transparent for glass. */
    static void frame(int left, int top, int right, int bottom, int requested, int border, Band draw) {
        int w = right - left, h = bottom - top;
        if (w <= border * 2 || h <= border * 2) { bands(left, top, right, bottom, requested, draw); return; }
        int r = radius(w, h, requested), inside = Math.max(0, r - border);
        caps(left, top, right, h, r, top, top + border, draw);
        for (int y = border; y < h - border;) {
            int outer = inset(y, h, r), inner = border + inset(y - border, h - border * 2, inside);
            int next = y + 1;
            while (next < h - border && inset(next, h, r) == outer
                    && border + inset(next - border, h - border * 2, inside) == inner) next++;
            if (inner > outer) {
                draw.draw(left + outer, top + y, left + inner, top + next);
                draw.draw(right - inner, top + y, right - outer, top + next);
            }
            y = next;
        }
        caps(left, top, right, h, r, bottom - border, bottom, draw);
    }

    private static void caps(int l, int t, int r, int h, int radius, int from, int to, Band draw) {
        for (int y = from; y < to; y++) {
            int x = inset(y - t, h, radius);
            draw.draw(l + x, y, r - x, y + 1);
        }
    }
}
