package b23.csa.client;

import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Map;

/** Exercises the production view without loading Minecraft classes. */
public final class WarehouseItemViewTest {
    private WarehouseItemViewTest() {}

    public static void main(String[] args) throws Exception {
        var names = List.of(new ItemIndex.Entry("minecraft:stone", "石头", "Stone", "shitou", "st"),
                new ItemIndex.Entry("minecraft:iron_ingot", "铁锭", "Iron Ingot", "tieding", "td"),
                new ItemIndex.Entry("minecraft:diamond", "钻石", "Diamond", "zuanshi", "zs"));
        var stock = Map.of("minecraft:stone", 30L, "minecraft:iron_ingot", 80L, "minecraft:diamond", 5L);
        for (String query : List.of("铁", "IRON ingot", "tieding", "TD", "minecraft:iron_ingot")) {
            var result = inventory(stock, names, query, false, false);
            check(result.equals(List.of(Map.entry("minecraft:iron_ingot", 80L))), "search existing stock: " + query);
        }
        check(inventory(stock, names, "dirt", false, false).isEmpty(), "never search items absent from stock");
        check(stock.size() == 3, "search must not mutate source stock");
        var byName = inventory(stock, names, "", false, false).stream().map(Map.Entry::getKey).toList();
        check(byName.equals(List.of("minecraft:diamond", "minecraft:iron_ingot", "minecraft:stone")), "A-Z uses English display names");
        var byCount = inventory(stock, names, "", true, false).stream().map(Map.Entry::getKey).toList();
        check(byCount.equals(List.of("minecraft:iron_ingot", "minecraft:stone", "minecraft:diamond")), "quantity sorts descending");
        var renamed = List.of(new ItemIndex.Entry("x:z", "阿", "Apple", "a", "a"),
                new ItemIndex.Entry("x:a", "波", "Zebra", "bo", "b"),
                new ItemIndex.Entry("x:q", "阿", "Apple", "a", "a"));
        check(inventory(Map.of("x:a", 4L, "x:z", 4L, "x:q", 4L), renamed, "", false, false)
                .stream().map(Map.Entry::getKey).toList().equals(List.of("x:q", "x:z", "x:a")),
                "name order is not id order, ties use id");
        check(inventory(Map.of("x:a", Long.MAX_VALUE, "x:z", 1L), renamed, "", true, false)
                .getFirst().getKey().equals("x:a"), "count comparison cannot overflow");
        check(inventory(Map.of("x:a", 4L, "x:z", 4L), renamed, "", false, true)
                .getFirst().getKey().equals("x:z"), "Chinese A-Z uses pinyin");
        check(inventory(Map.of("mod:unknown", 2L), names, "unknown", false, false)
                .equals(List.of(Map.entry("mod:unknown", 2L))), "unknown ids remain searchable");
        var tools = List.of(new ItemIndex.Entry("minecraft:iron_pickaxe", "铁镐", "Iron Pickaxe",
                        Pinyin.syllables("铁镐"), Pinyin.initials("铁镐")),
                new ItemIndex.Entry("minecraft:rail", "铁轨", "Rail",
                        Pinyin.syllables("铁轨"), Pinyin.initials("铁轨")));
        check(inventory(Map.of("minecraft:iron_pickaxe", 1L, "minecraft:rail", 1L), tools, "", false, true)
                .getFirst().getKey().equals("minecraft:rail"), "Chinese order puts tiegui before tiehao");
        removalSelection();
        System.out.println("WarehouseItemViewTest PASS: search; A-Z names/pinyin; descending long counts; deterministic ties; guarded rule selection/cancel/stale targets");
    }

    @SuppressWarnings("unchecked")
    private static List<Map.Entry<String, Long>> inventory(Map<String, Long> stock, List<ItemIndex.Entry> names,
                                                           String query, boolean count, boolean chinese) throws Exception {
        try {
            var type = Class.forName("b23.csa.client.WarehouseItemView");
            return (List<Map.Entry<String, Long>>)type.getDeclaredMethod("inventory", Map.class, List.class,
                    String.class, boolean.class, boolean.class).invoke(null, stock, names, query, count, chinese);
        } catch (ClassNotFoundException | NoSuchMethodException missing) {
            throw new AssertionError("existing inventory needs bilingual searchable view", missing);
        } catch (InvocationTargetException failure) {
            throw new AssertionError("production view failed", failure.getCause());
        }
    }

    private static void removalSelection() throws Exception {
        Class<?> type;
        try {
            type = Class.forName("b23.csa.client.WarehouseItemView$Removal");
        } catch (ClassNotFoundException missing) {
            throw new AssertionError("category rules need explicit selectable/cancellable removal", missing);
        }
        var selection = type.getDeclaredConstructor().newInstance();
        var toggle = type.getDeclaredMethod("toggle", String.class, List.class);
        var targets = type.getDeclaredMethod("targets", List.class);
        var clear = type.getDeclaredMethod("clear");
        var contains = type.getDeclaredMethod("contains", String.class);
        var current = List.of("a", "b", "c", "d", "e");
        check(targets.invoke(selection, current).equals(List.of()), "no implicit delete target");
        toggle.invoke(selection, "a", current);
        toggle.invoke(selection, "e", current);
        check(targets.invoke(selection, current).equals(List.of("a", "e")), "selection survives page navigation");
        check(contains.invoke(selection, "e").equals(true), "selected row reports highlight");
        toggle.invoke(selection, "a", current);
        check(targets.invoke(selection, current).equals(List.of("e")), "row may be deselected");
        toggle.invoke(selection, "stale", current);
        check(targets.invoke(selection, current).equals(List.of("e")), "stale widget cannot select absent rule");
        check(targets.invoke(selection, List.of("a", "b")).equals(List.of()), "removed last-page target is not reused");
        clear.invoke(selection);
        check(targets.invoke(selection, current).equals(List.of()), "cancel clears explicit removal targets");
        var armed = type.getDeclaredMethod("armed");
        var request = type.getDeclaredMethod("request", List.class);
        toggle.invoke(selection, "e", current);
        check(request.invoke(selection, current).equals(List.of()), "first press cannot authorize a write");
        check(armed.invoke(selection).equals(true), "first press presents confirmation");
        clear.invoke(selection);
        check(request.invoke(selection, current).equals(List.of()) && armed.invoke(selection).equals(false),
                "cancel also disarms confirmation");
        toggle.invoke(selection, "e", current);
        request.invoke(selection, current);
        check(request.invoke(selection, current).equals(List.of("e")) && armed.invoke(selection).equals(false),
                "only explicit confirmation exposes deletion targets and confirmation is one-shot");
        request.invoke(selection, current);
        toggle.invoke(selection, "a", current);
        check(request.invoke(selection, current).equals(List.of()), "changing the selection requires fresh confirmation");
        var page = WarehouseItemView.class.getDeclaredMethod("rulePage", List.class, int.class, int.class);
        var before = page.invoke(null, current, 2, 2);
        check(before.getClass().getDeclaredMethod("items").invoke(before).equals(List.of("e")), "last page binds its own id");
        var after = page.invoke(null, List.of("a", "b", "c", "d"), 2, 2);
        check(after.getClass().getDeclaredMethod("number").invoke(after).equals(1)
                        && after.getClass().getDeclaredMethod("items").invoke(after).equals(List.of("c", "d")),
                "deleting the final row clamps the page and rebinds visible ids");
        var noRows = page.invoke(null, current, 2, 0);
        check(noRows.getClass().getDeclaredMethod("items").invoke(noRows).equals(List.of()), "no index access when no row fits");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
