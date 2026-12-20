package b23.csa.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Pure search index for the item picker. */
final class ItemIndex {
    record Entry(String id, String zh, String en, String pinyin, String initials) {}

    private ItemIndex() {}

    static List<Entry> filter(List<Entry> entries, String rawQuery) {
        String query = normalize(rawQuery);
        if (query.isEmpty()) return List.copyOf(entries);
        var result = new ArrayList<Entry>();
        for (Entry entry : entries) {
            if (matches(entry, query)) result.add(entry);
        }
        return result;
    }

    private static boolean matches(Entry entry, String query) {
        return entry.id().toLowerCase(Locale.ROOT).contains(query)
                || entry.en().toLowerCase(Locale.ROOT).replace(" ", "").contains(query)
                || entry.zh().toLowerCase(Locale.ROOT).contains(query)
                || entry.pinyin().contains(query)
                || entry.initials().contains(query);
    }

    static String normalize(String value) {
        if (value == null) return "";
        return value.strip().toLowerCase(Locale.ROOT).replace(" ", "");
    }
}
