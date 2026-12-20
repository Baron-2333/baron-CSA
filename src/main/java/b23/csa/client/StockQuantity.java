package b23.csa.client;

/** Formats one inventory tile using the display item's stack limit. */
final class StockQuantity {
    private StockQuantity() {}

    record Lines(String grouped, String total) {}

    static float fitScale(int textWidth, int availableWidth) {
        return Math.min(1.0f, Math.max(1, availableWidth - 1) / (float) Math.max(1, textWidth));
    }

    static Lines lines(String language, long total, int stackLimit) {
        String raw = L10n.get(language, "dashboard.stock_count", total);
        if (stackLimit <= 1 || total <= stackLimit) return new Lines("", raw);
        long stacks = total / stackLimit;
        long remainder = total % stackLimit;
        String grouped = remainder == 0 ? L10n.get(language, "dashboard.stock_stacks", stacks)
                : L10n.get(language, "dashboard.stock_with_remainder", stacks, remainder);
        return new Lines(grouped, raw);
    }
}
