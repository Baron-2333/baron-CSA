package b23.csa.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.text.Normalizer;

/** Pure search index for the item picker. */
final class ItemIndex {
    record Entry(String id, String zh, String en, String pinyin, String initials) {}

    private ItemIndex() {}

    static List<Entry> filter(List<Entry> entries, String rawQuery) {
        String query = normalize(rawQuery);
        if (query.isEmpty()) return List.copyOf(entries);
        String[] terms = tokens(rawQuery);
        var result = new ArrayList<Entry>();
        for (Entry entry : entries) {
            // A continuous phrase ignores spaces; separate Chinese/English words may also combine.
            if (matches(entry, query) || java.util.Arrays.stream(terms).allMatch(term -> matches(entry, term))) {
                result.add(entry);
            }
        }
        return result;
    }

    private static boolean matches(Entry entry, String query) {
        return normalize(entry.id()).contains(query)
                || normalize(entry.en()).contains(query)
                || normalize(entry.zh()).contains(query)
                || normalize(entry.pinyin()).contains(query)
                || normalize(entry.pinyin()).replace('v', 'u').contains(query.replace('v', 'u'))
                || normalize(entry.initials()).contains(query);
    }

    private static String canonical(String value) {
        return Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT).replace('ü', 'v').replace("u:", "v");
    }

    private static String[] tokens(String value) {
        return canonical(value).strip().split("[\\p{javaWhitespace}\\p{Z}]+");
    }

    static String normalize(String value) {
        return canonical(value).replaceAll("[\\p{javaWhitespace}\\p{Z}]", "");
    }
}
