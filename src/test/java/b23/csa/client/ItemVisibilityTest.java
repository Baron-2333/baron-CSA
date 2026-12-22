package b23.csa.client;

import java.util.List;
import java.util.stream.Stream;

public final class ItemVisibilityTest {
    public static void main(String[] args) {
        var obtainable = List.of("minecraft:oak_log", "minecraft:egg", "minecraft:dragon_egg",
                "minecraft:zombie_head", "minecraft:amethyst_cluster", "minecraft:abandoned_camp_map",
                "minecraft:ice_crystal", "minecraft:packed_ice_bricks", "example:spawner");
        var creative = List.of("minecraft:zombie_spawn_egg", "minecraft:frostbite_spawn_egg",
                "minecraft:sulfur_cube_spawn_egg", "minecraft:suspicious_sand", "minecraft:suspicious_gravel",
                "minecraft:command_block", "minecraft:chain_command_block", "minecraft:repeating_command_block",
                "minecraft:command_block_minecart", "minecraft:spawner", "minecraft:trial_spawner",
                "minecraft:barrier", "minecraft:bedrock", "minecraft:reinforced_deepslate", "minecraft:budding_amethyst",
                "minecraft:infested_stone", "minecraft:infested_deepslate", "minecraft:player_head");
        var entries = Stream.concat(obtainable.stream(), creative.stream())
                .map(id -> new ItemIndex.Entry(id, id, id, "", "")).toList();
        var visible = pickerEntries(entries, false);
        check(visible.stream().map(ItemIndex.Entry::id).toList().equals(obtainable),
                "Survival-only picker hides unavailable items and preserves ordinary items and order");
        check(pickerEntries(entries, true).equals(entries), "Enabled picker preserves the complete registry list");
        check(ItemIndex.filter(visible, "zombie_spawn_egg").isEmpty(), "Search cannot reveal hidden items");
        for (String id : List.of("minecraft:suspicious_sand", "minecraft:suspicious_gravel")) {
            check(ItemIndex.filter(visible, id).isEmpty(), "Search hides " + id + " by default");
            check(ItemIndex.filter(pickerEntries(entries, true), id).size() == 1, "Search finds " + id + " when enabled");
        }
        check(ItemIndex.filter(pickerEntries(entries, true), "frostbite_spawn_egg").size() == 1,
                "New spawn eggs are searchable when enabled");
        check(ItemIndex.filter(entries, "minecraft:spawner").size() == 1,
                "Unfiltered registry remains searchable for the real inventory");
        System.out.println("PASS: item picker visibility and search isolation");
    }

    private static List<ItemIndex.Entry> pickerEntries(List<ItemIndex.Entry> entries, boolean showCreative) {
        return ItemIndex.pickerEntries(entries, showCreative);
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
