package b23.csa.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.text.Normalizer;

/** Pure search index for the item picker. */
final class ItemIndex {
    record Entry(String id, String zh, String en, String pinyin, String initials) {}

    private static final String VANILLA = "minecraft:";
    // Vanilla item forms not obtainable in normal survival (without commands or glitches).
    // This is not the Creative tab membership: those tabs also contain survival items.
    private static final Set<String> CREATIVE_ONLY = Set.of(
            "barrier", "light", "command_block", "chain_command_block", "repeating_command_block",
            "command_block_minecart", "structure_block", "structure_void", "jigsaw", "test_block",
            "test_instance_block", "debug_stick", "knowledge_book", "petrified_oak_slab", "player_head",
            "bedrock", "reinforced_deepslate", "budding_amethyst", "chorus_plant", "dirt_path", "farmland",
            "end_portal_frame", "frogspawn", "spawner", "trial_spawner", "ominous_trial_spawner", "vault",
            "ominous_vault", "infested_stone", "infested_cobblestone", "infested_stone_bricks",
            "infested_mossy_stone_bricks", "infested_cracked_stone_bricks", "infested_chiseled_stone_bricks",
            "infested_deepslate", "suspicious_sand", "suspicious_gravel");

    private ItemIndex() {}

    static List<Entry> pickerEntries(List<Entry> entries, boolean showCreative) {
        if (showCreative) return List.copyOf(entries);
        return entries.stream().filter(entry -> !creativeOnly(entry.id())).toList();
    }

    private static boolean creativeOnly(String id) {
        if (!id.startsWith(VANILLA)) return false;
        String path = id.substring(VANILLA.length());
        return path.endsWith("_spawn_egg") || CREATIVE_ONLY.contains(path);
    }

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
