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
        check(filter(items, "ＯＡＫ　ＬＯＧ").equals(List.of(log)), "Full-width input is normalized");
        check(filter(items, "橡木\tlog").equals(List.of(log)), "Mixed-language terms match the same entry");
        check(filter(items, "橡 木").equals(List.of(log, planks)), "Chinese terms may contain whitespace");
        var specialNames = List.of("白色地毯", "重生锚", "闪长岩", "音乐唱片", "绿色羊毛");
        var expectedPinyin = List.of("baiseditan", "chongshengmao", "shanchangyan", "yinyuechangpian", "lvseyangmao");
        for (int i = 0; i < specialNames.size(); i++) {
            check(Pinyin.syllables(specialNames.get(i)).equals(expectedPinyin.get(i)),
                    "Contextual pronunciation for " + specialNames.get(i) + ": " + Pinyin.syllables(specialNames.get(i)));
        }
        var green = new ItemIndex.Entry("minecraft:green_wool", "绿色羊毛", "Green Wool",
                Pinyin.syllables("绿色羊毛"), Pinyin.initials("绿色羊毛"));
        check(filter(List.of(green), "lüse").equals(List.of(green)), "Umlaut input matches v spelling");
        check(filter(List.of(green), "luse").equals(List.of(green)), "Plain-u input stays compatible");
        check(Pinyin.initials("重生锚").equals("csm"), "Contextual initials follow full pinyin");
        check(filter(items, "橡木 sword").isEmpty(), "All mixed-language terms must match one item");
        check(filter(items, null).equals(items), "Null query returns all entries");
        check(filter(items, "[]").isEmpty(), "Search text is literal, not a regular expression");
        check(filter(List.of(green), "lu:se").equals(List.of(green)), "Keyboard u-colon spelling is accepted");
        var pickaxe = new ItemIndex.Entry("minecraft:iron_pickaxe", "铁镐", "Iron Pickaxe",
                Pinyin.syllables("铁镐"), Pinyin.initials("铁镐"));
        check(filter(List.of(pickaxe), "tiehao").equals(List.of(pickaxe)), "Pickaxe uses hao pronunciation");
        check(filter(List.of(pickaxe), "th").equals(List.of(pickaxe)), "Pickaxe initials use hao");
        System.out.println("PASS: item search by Chinese, English and pinyin");
    }

    private static List<ItemIndex.Entry> filter(List<ItemIndex.Entry> entries, String query) {
        return ItemIndex.filter(entries, query);
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
