package b23.csa.client;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** UI text tables selected from Minecraft's current language code. */
final class L10n {
    private static final Map<String, String> EN = Map.ofEntries(
            Map.entry("warehouse.title", "B23-CSA Warehouse"),
            Map.entry("warehouse.category", "Category"),
            Map.entry("warehouse.hint", "Category, e.g. Wood"),
            Map.entry("warehouse.bind", "Bind selected chest"),
            Map.entry("warehouse.list", "Show bound chests"),
            Map.entry("warehouse.previous", "Previous"),
            Map.entry("warehouse.next", "Next"),
            Map.entry("warehouse.close", "Close"),
            Map.entry("warehouse.welcome", "Enter a category to bind or browse chests."),
            Map.entry("warehouse.no_target", "No chest selected. Close, aim at a chest, then press F8."),
            Map.entry("warehouse.target", "Selected chest: %s"),
            Map.entry("warehouse.changed", "The selected chest changed. Close, aim and reopen."),
            Map.entry("warehouse.saved", "Saved: %s (%s bound)"),
            Map.entry("warehouse.count", "%s: %s bound"),
            Map.entry("warehouse.page", "%s / %s"),
            Map.entry("warehouse.write_error", "Could not save the binding. See latest.log."),
            Map.entry("warehouse.read_error", "Could not read the bindings. See latest.log."),
            Map.entry("warehouse.read_after_save_error", "Saved, but the list could not be read. See latest.log."),
            Map.entry("warehouse.regions", "Regions"),
            Map.entry("region.title", "Warehouse regions"),
            Map.entry("region.name", "Warehouse name"),
            Map.entry("region.create", "New warehouse"),
            Map.entry("region.next_step", "Next: select area"),
            Map.entry("region.cancel", "Cancel"),
            Map.entry("region.previous", "Previous"),
            Map.entry("region.next", "Next"),
            Map.entry("region.back", "Back"),
            Map.entry("region.duplicate", "A region with this name already exists."),
            Map.entry("region.write_error", "Could not save the region. See latest.log."),
            Map.entry("region.read_error", "Could not read the regions. See latest.log."),
            Map.entry("region.saved", "Warehouse created: %s"),
            Map.entry("region.count", "Saved regions: %s"),
            Map.entry("region.hint_first", "Left- or right-click corner 1 · Esc cancel"),
            Map.entry("region.hint_second", "Left- or right-click corner 2 · creates the warehouse · Esc cancel"),
            Map.entry("region.no_block", "Aim at a loaded block to select it."),
            Map.entry("region.cancelled", "Region selection cancelled."),
            Map.entry("keybind.open_panel", "Open B23-CSA panel"));

    private static final Map<String, String> ZH = Map.ofEntries(
            Map.entry("warehouse.title", "B23-CSA 仓库"),
            Map.entry("warehouse.category", "分类"),
            Map.entry("warehouse.hint", "输入分类，例如：木材"),
            Map.entry("warehouse.bind", "绑定选中的箱子"),
            Map.entry("warehouse.list", "查看绑定"),
            Map.entry("warehouse.previous", "上一页"),
            Map.entry("warehouse.next", "下一页"),
            Map.entry("warehouse.close", "关闭"),
            Map.entry("warehouse.welcome", "输入分类名后，可绑定箱子或查看已有绑定。"),
            Map.entry("warehouse.no_target", "未选中箱子。关闭面板，对准箱子后再按 F8。"),
            Map.entry("warehouse.target", "当前选中：%s"),
            Map.entry("warehouse.changed", "选中的箱子已变化。关闭面板，重新对准后打开。"),
            Map.entry("warehouse.saved", "已保存：「%s」共绑定 %s 个箱子"),
            Map.entry("warehouse.count", "「%s」共绑定 %s 个箱子"),
            Map.entry("warehouse.page", "%s / %s"),
            Map.entry("warehouse.write_error", "保存失败，请查看 latest.log。"),
            Map.entry("warehouse.read_error", "读取失败，请查看 latest.log。"),
            Map.entry("warehouse.read_after_save_error", "已保存，但读取列表失败，请查看 latest.log。"),
            Map.entry("warehouse.regions", "仓库区域"),
            Map.entry("region.title", "仓库区域"),
            Map.entry("region.name", "输入仓库名称"),
            Map.entry("region.create", "新建仓库"),
            Map.entry("region.next_step", "下一步：选择范围"),
            Map.entry("region.cancel", "取消"),
            Map.entry("region.previous", "上一页"),
            Map.entry("region.next", "下一页"),
            Map.entry("region.back", "返回"),
            Map.entry("region.duplicate", "已有同名仓库区域。"),
            Map.entry("region.write_error", "保存区域失败，请查看 latest.log。"),
            Map.entry("region.read_error", "读取仓库区域失败，请查看 latest.log。"),
            Map.entry("region.saved", "已创建仓库：%s"),
            Map.entry("region.count", "已保存区域：%s"),
            Map.entry("region.hint_first", "左键或右键选择第一个角点 · Esc 取消"),
            Map.entry("region.hint_second", "左键或右键选择第二个角点 · 自动创建 · Esc 取消"),
            Map.entry("region.no_block", "请对准已加载的方块再选点。"),
            Map.entry("region.cancelled", "已取消选区。"),
            Map.entry("keybind.open_panel", "打开 B23-CSA 面板"));

    private L10n() {}

    static boolean chinese(String language) {
        return language != null && language.toLowerCase(Locale.ROOT).startsWith("zh");
    }

    static String get(String language, String key, Object... args) {
        Map<String, String> table = chinese(language) ? ZH : EN;
        String pattern = table.get(key);
        if (pattern == null) throw new IllegalArgumentException("Unknown translation key: " + key);
        return args.length == 0 ? pattern : String.format(pattern, args);
    }

    static Set<String> keys() { return ZH.keySet(); }
}
