package b23.csa.client;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** Builds the picker index from the vanilla item registry and language files. */
final class ItemCatalog {
    private static List<ItemIndex.Entry> entries;
    private static Map<String, String> zhNames = Map.of();
    private static Map<String, String> enNames = Map.of();
    private static Map<String, ItemStack> stacks = Map.of();

    private ItemCatalog() {}

    static synchronized List<ItemIndex.Entry> entries() {
        if (entries == null) load();
        return entries;
    }

    /** A reusable display stack for an item id, or null when the id is unknown. */
    static synchronized ItemStack stack(String id) {
        if (entries == null) load();
        return stacks.get(id);
    }

    /** Name of an item id in Minecraft's current language. */
    static synchronized String displayName(String id) {
        if (entries == null) load();
        boolean chinese = L10n.chinese(Minecraft.getInstance().getLanguageManager().getSelected());
        String value = chinese ? zhNames.get(id) : enNames.get(id);
        if (value == null) value = zhNames.containsKey(id) ? zhNames.get(id) : enNames.get(id);
        return value == null ? id : value;
    }

    private static void load() {
        Minecraft client = Minecraft.getInstance();
        Map<String, String> zh = lang(client, "zh_cn");
        Map<String, String> en = lang(client, "en_us");
        if (zh.isEmpty()) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Chinese item names are unavailable; Chinese search is limited");
        }
        var list = new ArrayList<ItemIndex.Entry>();
        var zhById = new HashMap<String, String>();
        var enById = new HashMap<String, String>();
        var stacksById = new HashMap<String, ItemStack>();
        BuiltInRegistries.ITEM.stream().forEach(item -> {
            Identifier id = BuiltInRegistries.ITEM.getKey(item);
            if (id == null) return;
            String key = id.toString();
            if (key.equals("minecraft:air")) return;
            String description = item.getDescriptionId();
            String zhName = zh.getOrDefault(description, "");
            String enName = en.getOrDefault(description, "");
            if (zhName.isEmpty()) zhName = enName;
            if (enName.isEmpty()) enName = zhName;
            if (zhName.isEmpty()) zhName = key;
            if (enName.isEmpty()) enName = key;
            list.add(new ItemIndex.Entry(key, zhName, enName, Pinyin.syllables(zhName), Pinyin.initials(zhName)));
            zhById.put(key, zhName);
            enById.put(key, enName);
            stacksById.put(key, new ItemStack(item));
        });
        list.sort(Comparator.comparing(ItemIndex.Entry::pinyin).thenComparing(ItemIndex.Entry::id));
        zhNames = Map.copyOf(zhById);
        enNames = Map.copyOf(enById);
        stacks = Map.copyOf(stacksById);
        entries = List.copyOf(list);
    }

    private static Map<String, String> lang(Minecraft client, String code) {
        var id = Identifier.fromNamespaceAndPath("minecraft", "lang/" + code + ".json");
        var resource = client.getResourceManager().getResource(id);
        if (resource.isEmpty()) return Map.of();
        try (var reader = resource.get().openAsReader()) {
            var json = JsonParser.parseReader(reader).getAsJsonObject();
            var map = new HashMap<String, String>();
            for (var entry : json.entrySet()) {
                if (entry.getValue().isJsonPrimitive()) map.put(entry.getKey(), entry.getValue().getAsString());
            }
            return Map.copyOf(map);
        } catch (IOException | RuntimeException failure) {
            System.getLogger("B23-CSA").log(System.Logger.Level.WARNING, "Could not read language file " + code, failure);
            return Map.of();
        }
    }
}
