package b23.csa.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.Locale;
import java.util.Properties;

/** Instance-local settings. Image names are content-addressed, never user supplied paths. */
record AppearanceConfig(int theme, int accent, Finish finish, int ui, int text, int icons, int radius, String image) {
    enum Finish { TRANSLUCENT, SOLID }
    static final int DEFAULT_THEME = 0x457A4C;
    static final int DEFAULT_ACCENT = 0x64B37C;
    static final int MAX_RADIUS = 20;
    static final AppearanceConfig DEFAULT = new AppearanceConfig(DEFAULT_THEME, DEFAULT_ACCENT, Finish.TRANSLUCENT, 85, 80, 125, 5, "");

    AppearanceConfig {
        if ((theme & 0xFF000000) != 0 || (accent & 0xFF000000) != 0 || finish == null
                || ui < 75 || ui > 140 || text < 80 || text > 120 || icons < 60 || icons > 125
                || radius < 0 || radius > MAX_RADIUS || image == null
                || !image.matches("(?:[0-9a-f]{64}\\.png)?")) throw new IllegalArgumentException("Invalid appearance");
    }

    static int color(String value) {
        if (!value.matches("#?[0-9a-fA-F]{6}")) throw new IllegalArgumentException("Expected #RRGGBB");
        return Integer.parseInt(value.charAt(0) == '#' ? value.substring(1) : value, 16);
    }

    static String hex(int color) { return String.format(Locale.ROOT, "#%06X", color); }

    static boolean dark(int rgb) {
        return 299 * (rgb >> 16 & 255) + 587 * (rgb >> 8 & 255) + 114 * (rgb & 255) < 150_000;
    }

    int buttonFace(boolean hovered) {
        int panelWeight = hovered ? 10 : 22;
        int result = 0xFF000000;
        for (int shift = 0; shift < 24; shift += 8) {
            result |= (((accent >> shift & 255) * (100 - panelWeight) + (theme >> shift & 255) * panelWeight) / 100) << shift;
        }
        return result;
    }

    int accentInk(int face) {
        double luminance = luminance(face);
        // Choose the foreground with the higher contrast against the actual button face.
        double dark = (luminance + .05) / (luminance(0x242932) + .05);
        double light = 1.05 / (luminance + .05);
        return dark >= light ? 0xFF242932 : 0xFFFFFFFF;
    }

    private static double luminance(int rgb) {
        return .2126 * linear(rgb >> 16 & 255) + .7152 * linear(rgb >> 8 & 255) + .0722 * linear(rgb & 255);
    }

    private static double linear(int channel) {
        double s = channel / 255.0;
        return s <= .04045 ? s / 12.92 : Math.pow((s + .055) / 1.055, 2.4);
    }

    static AppearanceConfig load(Path file) throws IOException {
        var values = new Properties();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            values.load(reader);
            String finish = values.getProperty("finish", DEFAULT.finish().name());
            boolean legacy = finish.equals("METAL") || finish.equals("MATTE") || finish.equals("GLASS");
            Finish migrated = switch (finish) {
                case "METAL", "MATTE" -> Finish.SOLID;
                case "GLASS" -> Finish.TRANSLUCENT;
                default -> Finish.valueOf(finish);
            };
            return new AppearanceConfig(color(values.getProperty("theme", hex(DEFAULT_THEME))),
                    color(values.getProperty("accent", hex(DEFAULT_ACCENT))), migrated,
                    Integer.parseInt(values.getProperty("ui", Integer.toString(DEFAULT.ui()))),
                    Integer.parseInt(values.getProperty("text", Integer.toString(DEFAULT.text()))),
                    Integer.parseInt(values.getProperty("icons", Integer.toString(DEFAULT.icons()))),
                    Integer.parseInt(values.getProperty("radius", legacy ? "0" : Integer.toString(DEFAULT.radius()))),
                    values.getProperty("image", ""));
        } catch (NoSuchFileException | IllegalArgumentException ignored) { return DEFAULT; }
    }

    void save(Path file) throws IOException {
        var values = new Properties();
        values.setProperty("theme", hex(theme)); values.setProperty("accent", hex(accent));
        values.setProperty("finish", finish.name()); values.setProperty("ui", Integer.toString(ui));
        values.setProperty("text", Integer.toString(text)); values.setProperty("icons", Integer.toString(icons));
        values.setProperty("image", image);
        values.setProperty("radius", Integer.toString(radius));
        Path directory = file.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "appearance-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) { values.store(writer, "B23-CSA appearance"); }
            replace(temporary, file);
        } finally { Files.deleteIfExists(temporary); }
    }

    static void replace(Path temporary, Path file) throws IOException {
        try { Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException ignored) { Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING); }
    }

    record Viewport(double scale, int width, int height) {
        double local(double value) { return value / scale; }
        int pixel(double value) { return (int) Math.round(value * scale); }
    }

    static Viewport viewport(int width, int height, int percent) {
        double scale = Math.min(percent / 100.0, Math.min(Math.max(1, width) / 320.0, Math.max(1, height) / 156.0));
        return new Viewport(scale, (int) Math.floor(width / scale), (int) Math.floor(height / scale));
    }
}
