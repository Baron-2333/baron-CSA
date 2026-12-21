package b23.csa.client;

import java.util.Set;

public final class L10nTest {
    public static void main(String[] args) {
        check(L10n.chinese("zh_cn") && L10n.chinese("zh_tw") && !L10n.chinese("en_us") && !L10n.chinese(null),
                "Chinese locale detection");
        Set<String> keys = L10n.keys();
        check(!keys.isEmpty(), "Keys present");
        for (String key : keys) {
            String zh = L10n.get("zh_cn", key, "x", 1, "y", 2);
            String en = L10n.get("en_us", key, "x", 1, "y", 2);
            check(!zh.isBlank() && !en.isBlank(), "Non-empty: " + key);
            if (!key.equals("warehouse.page")) check(!zh.equals(en), "Distinct translation: " + key);
        }
        check(L10n.get("zh_cn", "region.saved", "木材").equals("已创建仓库：木材"), "Chinese formatting");
        check(L10n.get("en_us", "warehouse.saved", "wood", 2).equals("Saved: wood (2 bound)"), "English formatting");
        check(L10n.get("en_gb", "region.create").equals("New warehouse"), "Non-Chinese falls back to English");
        check(L10n.get("zh_cn", "stock.search").contains("搜索"), "Home inventory search has a Chinese hint");
        check(L10n.get("zh_cn", "stock.sort_name").contains("A–Z"), "Name sorting advertises A-Z");
        check(L10n.get("en_us", "items.remove_confirm", 3).contains("3"), "Removal confirmation formats selected count");
        check(L10n.get("zh_cn", "categories.label", "木头", 16).equals("木头 - 16种"), "Category label is name - count kinds");
        check(L10n.get("en_us", "categories.label", "Wood", 16).equals("Wood - 16 types"), "English category label");
        System.out.println("PASS: language selection and UI text tables");
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
