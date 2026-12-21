package b23.csa.client;

import b23.csa.storage.ChestKey;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.ItemContainerContents;

/** Real cached-Minecraft regression; deliberately separate from the no-MC unit-test classpath. */
public final class ComponentTransferHarness {
    private static final ChestKey A = new ChestKey("minecraft:overworld", 0, 64, 0);
    private static final ChestKey B = new ChestKey("minecraft:overworld", 1, 64, 0);
    private static final WarehouseOrder.OutputRoom ONE_SLOT = new WarehouseOrder.OutputRoom(1, Map.of());

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        for (var item : List.of(Items.POTION, Items.SPLASH_POTION, Items.LINGERING_POTION, Items.SHULKER_BOX, redShulker(),
                Items.STONE, Items.DIRT)) {
            BuiltInRegistries.ITEM.get(BuiltInRegistries.ITEM.getKey(item)).orElseThrow().bindComponents(DataComponentMap.builder()
                    .set(DataComponents.MAX_STACK_SIZE, item == Items.STONE || item == Items.DIRT ? 64 : 1).build());
        }
        potions();
        boxes();
        System.out.println("PASS: real MC potion/shulker supply, routing, exact capacity, conservation and receipt comparison");
    }

    private static void potions() {
        var keys = new TransferStackKeys();
        var potion = PotionContents.createItemStack(Items.POTION, Potions.HEALING);
        var strong = PotionContents.createItemStack(Items.POTION, Potions.STRONG_HEALING);
        var normalSpeed = PotionContents.createItemStack(Items.POTION, Potions.SWIFTNESS);
        var longSpeed = PotionContents.createItemStack(Items.POTION, Potions.LONG_SWIFTNESS);
        var splash = PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING);
        var lingering = PotionContents.createItemStack(Items.LINGERING_POTION, Potions.HEALING);
        var scaled = lingering.copy();
        scaled.set(DataComponents.POTION_DURATION_SCALE, 0.5f);
        var modified = potion.copy();
        modified.set(DataComponents.CUSTOM_NAME, Component.literal("not eligible"));
        var stock = supply(keys, potion, strong, normalSpeed, longSpeed, splash, lingering, scaled, modified);
        check(stock.size() == 7, "each real potion effect/duration/form must have a separate transferable identity");
        check(supply(null, potion, strong, normalSpeed, longSpeed, splash, lingering, scaled, modified).isEmpty(),
                "component potions must not inflate ordinary base-ID retrieval supply");
        var rules = Map.of("drink", Set.of("minecraft:potion"), "throw", Set.of("minecraft:splash_potion"),
                "cloud", Set.of("minecraft:lingering_potion"));
        var manySlots = new WarehouseOrder.OutputRoom(7, Map.of());
        check(sort(keys, stock, rules, "drink", manySlots).moves().getFirst().items().size() == 4
                        && sort(keys, stock, rules, "throw", manySlots).moves().getFirst().items().size() == 1
                        && sort(keys, stock, rules, "cloud", manySlots).moves().getFirst().items().size() == 2,
                "each potion form follows its own base ID, not the other forms' rules");
        var category = Set.of("minecraft:potion", "minecraft:splash_potion", "minecraft:lingering_potion");
        var one = sort(keys, stock, Map.of("medicine", category), "medicine", ONE_SLOT);
        check(one.moves().getFirst().items().size() == 1 && one.left() == 6, "potion variants share actual empty slots");
        check(TransferPlanner.room(List.of(TransferAutomation.plannerStack(strong, keys)), 0, 1,
                keys.key(potion), 1) == 0, "an existing different variant is not compatible capacity");
        transferAndConfirm(keys, strong, potion);
        transferAndConfirm(keys, scaled, lingering);
    }

    private static void boxes() {
        var keys = new TransferStackKeys();
        var box = new ItemStack(redShulker());
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(java.util.Collections.nCopies(27, new ItemStack(Items.STONE, 64))));
        var changedBox = new ItemStack(redShulker());
        changedBox.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.STONE, 63))));
        var mixed = box(new ItemStack(Items.STONE, 64), new ItemStack(Items.DIRT));
        var nested = box(new ItemStack(Items.SHULKER_BOX));
        var empty = new ItemStack(Items.SHULKER_BOX);
        var stock = supply(keys, box, mixed, nested, empty);
        var rules = Map.of("blocks", Set.of("minecraft:stone"), "soil", Set.of("minecraft:dirt"),
                "boxes", Set.of("minecraft:shulker_box"));
        var plan = sort(keys, stock, rules, "blocks", ONE_SLOT);
        var exact = new WarehouseOrder.Line(keys.key(box), 1);
        check(plan.moves().equals(List.of(new WarehouseSort.Move(A, B, List.of(exact)))),
                "move an intact single-category shulker once; never route mixed/nested contents as the box base");
        check(sort(keys, stock, rules, "boxes", ONE_SLOT).moves().getFirst().items()
                .equals(List.of(new WarehouseOrder.Line(keys.key(empty), 1))), "empty shulker follows its own base rule");
        check(supply(null, box, mixed, nested, empty).equals(Map.of("minecraft:shulker_box", 1)),
                "filled boxes do not inflate base-ID retrieval supply");
        var intake = WarehouseSort.intake(new WarehouseSort.Box(A, null, stock, ONE_SLOT),
                List.of(new WarehouseSort.Box(B, "blocks", Map.of(), ONE_SLOT)), rules, keys::variantLimit,
                (from, to) -> true, keys::ruleItems);
        check(intake.moves().equals(plan.moves()), "intake uses the same whole-box rule as sorting");
        var totals = new HashMap<String, Integer>();
        ContainerItemCounts.add(totals, box);
        check(totals.equals(Map.of("minecraft:stone", 27 * 64)), "read-only stock counts full box contents, not the outer item");
        transferAndConfirm(keys, box, changedBox);
        check(TransferAutomation.containerSize(new ShulkerBoxMenu(1, new Inventory(null, null))) == 0,
                "automation never treats a placed shulker as a destination menu");
    }

    private static Map<String, Integer> supply(TransferStackKeys keys, ItemStack... stacks) {
        var stock = new HashMap<String, Integer>();
        for (var stack : stacks) TransferSupplyReader.addSupply(stock, stack, null, keys);
        return stock;
    }

    private static WarehouseSort.Plan sort(TransferStackKeys keys, Map<String, Integer> stock,
            Map<String, Set<String>> rules, String target, WarehouseOrder.OutputRoom room) {
        return WarehouseSort.plan(List.of(new WarehouseSort.Box(A, null, stock, ONE_SLOT),
                new WarehouseSort.Box(B, target, Map.of(), room)), rules, key -> Math.max(1, keys.variantLimit(key)),
                (from, to) -> true, keys::ruleItems);
    }

    private static void transferAndConfirm(TransferStackKeys keys, ItemStack stack, ItemStack wrongVariant) {
        var item = keys.key(stack);
        var line = new WarehouseOrder.Line(item, 1);
        var trip = new TransferTrip(List.of(line), keys::variantLimit);
        var inventory = new Inventory(null, null);
        inventory.setItem(9, wrongVariant.copy());
        var box = ChestMenu.oneRow(1, inventory);
        box.getSlot(0).set(stack.copy());
        int size = TransferAutomation.containerSize(box);
        var before = TransferAutomation.readView(box, size, keys);
        check(trip.nextLoad(before.slots().subList(size, size + 36), supply(keys, stack)).equals(line), "ledger selects exact source variant");
        var click = TransferPlanner.nextTake(before, item, 1, trip.limit(item), -1).click();
        check(click.equals(new TransferPlanner.Click(0, 0, TransferPlanner.Action.QUICK_MOVE)), "whole item picked up once");
        box.quickMoveStack(null, click.slot());
        var carried = TransferAutomation.readView(box, size, keys);
        check(box.getSlot(0).getItem().isEmpty() && ItemStack.matches(box.getSlot(size + 35).getItem(), stack),
                "vanilla shift-click actually takes the original stack intact");
        var receipts = new TransferClickBatch();
        receipts.sent(click, before, carried);
        box.getSlot(size + 35).set(wrongVariant.copy());
        receipts.confirm(click, before, TransferAutomation.readView(box, size, keys));
        check(receipts.failed(), "server receipt cannot substitute same base ID with other components");
        receipts = new TransferClickBatch();
        receipts.sent(click, before, carried);
        box.getSlot(size + 35).set(stack.copy());
        receipts.confirm(click, before, TransferAutomation.readView(box, size, keys));
        check(receipts.matchesConfirmed(carried), "copied server snapshot agrees by value, not object reference");
        trip.loaded(line);
        var put = TransferPlanner.nextPut(carried, item, 1, trip.limit(item), -1).click();
        check(put.slot() == size + 35, "do not unload the player's original different variant");
        box.quickMoveStack(null, put.slot());
        trip.unloaded(line);
        check(trip.done() && trip.carried() == 0 && trip.delivered() == 1, "one exact pickup and delivery are conserved");
        check(ItemStack.matches(box.getSlot(0).getItem(), stack) && ItemStack.matches(inventory.getItem(9), wrongVariant)
                        && box.getSlot(size + 35).getItem().isEmpty(),
                "original effect/contents and unrelated player items remain intact");
    }

    private static ItemStack box(ItemStack... items) {
        var stack = new ItemStack(Items.SHULKER_BOX);
        stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(items)));
        return stack;
    }

    private static net.minecraft.world.item.Item redShulker() {
        return BuiltInRegistries.ITEM.get(Identifier.fromNamespaceAndPath("minecraft", "red_shulker_box")).orElseThrow().value();
    }

    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
