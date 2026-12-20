package b23.csa.client;

import java.nio.file.Files;
import java.nio.file.Path;

public final class AuditNoticeSettingsTest {
    public static void main(String[] args) throws Exception {
        Path config = Path.of(args[0]).resolve("config/notice.properties");
        var defaults = AuditNoticeSettings.load(config);
        check(defaults.equals(AuditNoticeSettings.DEFAULT), "Missing file uses defaults");
        check(defaults.message("发现杂物：%s", "泥土 ×2").equals("发现杂物：泥土 ×2"), "Localized fallback");
        check(AuditNoticeSettings.validTemplate("Check: {items}"), "Ordinary template can be previewed");
        check(!AuditNoticeSettings.validTemplate("Check: \u0085"), "C1 controls are rejected before preview");
        var custom = new AuditNoticeSettings(0.91, 0.10, "检查箱子：{items}（100%）");
        custom.save(config);
        check(AuditNoticeSettings.load(config).equals(custom), "Unicode and position survive reload");
        check(custom.message("发现杂物：%s", "泥土 ×2").equals("检查箱子：泥土 ×2（100%）"), "Literal template with item placeholder");
        check(new AuditNoticeSettings(0, 1, "Check chest").message("Unexpected: %s", "Dirt").equals("Check chest"), "Item placeholder optional");
        check(new AuditNoticeSettings(1, 0, " ").message("Unexpected: %s", "Dirt").equals("Unexpected: Dirt"), "Blank text uses default");
        check(AuditNoticeSettings.anchor(1, 400, 100) == 296 && AuditNoticeSettings.anchor(0, 400, 100) == 4,
                "Box stays visible near both screen edges");
        check(AuditNoticeSettings.anchor(0.5, 400, 100) == 150 && AuditNoticeSettings.anchor(0.5, 200, 80) == 60,
                "Relative center survives resizing");
        Files.writeString(config, "x=NaN\ny=5\nmessage=broken\n");
        check(AuditNoticeSettings.load(config).equals(defaults), "Malformed settings recover as defaults");
        System.out.println("PASS: audit notice defaults, text, placement and persistence");
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
