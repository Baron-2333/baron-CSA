package b23.csa.client;

import java.nio.file.Files;
import java.nio.file.Path;

public final class AuditNoticeSettingsTest {
    public static void main(String[] args) throws Exception {
        Path config = Path.of(args[0]).resolve("config/notice.properties");
        var defaults = AuditNoticeSettings.load(config);
        check(defaults.equals(AuditNoticeSettings.DEFAULT), "Missing file uses defaults");
        check(defaults.message("(-12, 64, 300)").equals("(-12, 64, 300)"), "Default is only coordinates");
        check(AuditNoticeSettings.validTemplate("Check: {items}"), "Ordinary template can be previewed");
        check(!AuditNoticeSettings.validTemplate("Check: \u0085"), "C1 controls are rejected before preview");
        var custom = new AuditNoticeSettings(0.91, 0.10, "检查箱子：{coords}（100%）");
        custom.save(config);
        check(AuditNoticeSettings.load(config).equals(custom), "Unicode and position survive reload");
        check(custom.message("(-12, 64, 300)").equals("检查箱子：(-12, 64, 300)（100%）"), "Coordinate placeholder");
        check(new AuditNoticeSettings(0, 1, "Check chest").message("(1, 2, 3)").equals("Check chest (1, 2, 3)"), "Coordinates appended if not specified");
        check(new AuditNoticeSettings(1, 0, " ").message("(1, 2, 3)").equals("(1, 2, 3)"), "Blank text uses default");
        check(new AuditNoticeSettings(1, 0, "Wrong: {items}").message("(1, 2, 3)").equals("Wrong: (1, 2, 3)"), "Legacy item placeholder now shows coordinates");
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
