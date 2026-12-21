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
    enum Finish { METAL, MATTE, GLASS }
    static final int DEFAULT_THEME = 0x2B2A2B;
    static final int DEFAULT_ACCENT = 0xD4AC66;
    static final int MAX_RADIUS = 20;
    static final AppearanceConfig DEFAULT = new AppearanceConfig(DEFAULT_THEME, DEFAULT_ACCENT, Finish.METAL, 100, 100, 100, 0, "");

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

    static AppearanceConfig load(Path file) throws IOException {
        var values = new Properties();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            values.load(reader);
            return new AppearanceConfig(color(values.getProperty("theme", hex(DEFAULT_THEME))),
                    color(values.getProperty("accent", hex(DEFAULT_ACCENT))), Finish.valueOf(values.getProperty("finish", "METAL")),
                    Integer.parseInt(values.getProperty("ui", "100")), Integer.parseInt(values.getProperty("text", "100")),
                    Integer.parseInt(values.getProperty("icons", "100")), Integer.parseInt(values.getProperty("radius", "0")),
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
