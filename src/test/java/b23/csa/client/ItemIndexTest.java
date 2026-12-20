package b23.csa.client;

import java.util.List;

public final class ItemIndexTest {
    public static void main(String[] args) {
        var log = new ItemIndex.Entry("minecraft:oak_log", "橡木原木", "Oak Log",
                Pinyin.syllables("橡木原木"), Pinyin.initials("橡木原木"));
        var planks = new ItemIndex.Entry("minecraft:oak_planks", "橡木木板", "Oak Planks",
                Pinyin.syllables("橡木木板"), Pinyin.initials("橡木木板"));
        var sword = new ItemIndex.Entry("minecraft:diamond_sword", "钻石剑", "Diamond Sword",
                Pinyin.syllables("钻石剑"), Pinyin.initials("钻石剑"));
        var items = List.of(log, planks, sword);
        check(log.pinyin().equals("xiangmuyuanmu"), "Full pinyin: " + log.pinyin());
        check(log.initials().equals("xmym") && sword.initials().equals("zsj"), "Initials: " + sword.initials());
        check(filter(items, "原木").equals(List.of(log)), "Chinese substring search");
        check(filter(items, "oak").equals(List.of(log, planks)), "English search is case-insensitive");
        check(filter(items, "OAK LOG").equals(List.of(log)), "English search ignores spaces and case");
        check(filter(items, "xiangmu").equals(List.of(log, planks)), "Pinyin substring search");
        check(filter(items, "xiangmuyuanmu").equals(List.of(log)), "Full pinyin search");
        check(filter(items, "xmym").equals(List.of(log)), "Initials search");
        check(filter(items, "zsj").equals(List.of(sword)) && filter(items, "diamond").equals(List.of(sword)),
                "Multiple search styles find the sword");
        check(filter(items, "  ").size() == 3, "Blank query returns everything");
        check(filter(items, "zzzz").isEmpty(), "Unknown query returns nothing");
        System.out.println("PASS: item search by Chinese, English and pinyin");
    }

    private static List<ItemIndex.Entry> filter(List<ItemIndex.Entry> entries, String query) {
        return ItemIndex.filter(entries, query);
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
