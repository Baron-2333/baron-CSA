package b23.csa.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.Properties;

record AuditNoticeSettings(double x, double y, String template) {
    static final int MAX_TEMPLATE_LENGTH = 160;
    static final AuditNoticeSettings DEFAULT = new AuditNoticeSettings(0.5, 0.14, "");

    AuditNoticeSettings {
        if (!Double.isFinite(x) || !Double.isFinite(y) || x < 0 || x > 1 || y < 0 || y > 1
                || !validTemplate(template)) {
            throw new IllegalArgumentException("Invalid audit notification settings");
        }
    }

    static boolean validTemplate(String template) {
        return template.length() <= MAX_TEMPLATE_LENGTH && template.chars().noneMatch(Character::isISOControl);
    }

    static AuditNoticeSettings load(Path path) throws IOException {
        var props = new Properties();
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            props.load(reader);
            return new AuditNoticeSettings(Double.parseDouble(props.getProperty("x", "0.5")),
                    Double.parseDouble(props.getProperty("y", "0.14")), props.getProperty("message", ""));
        } catch (NoSuchFileException | IllegalArgumentException ignored) {
            return DEFAULT;
        }
    }

    void save(Path path) throws IOException {
        var props = new Properties();
        props.setProperty("x", Double.toString(x));
        props.setProperty("y", Double.toString(y));
        props.setProperty("message", template);
        Path directory = path.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "b23-csa-audit-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                props.store(writer, "B23-CSA audit notice");
            }
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    String message(String coordinates) {
        if (template.isBlank()) return coordinates;
        if (template.contains("{coords}") || template.contains("{items}")) {
            return template.replace("{coords}", coordinates).replace("{items}", coordinates);
        }
        return template.strip() + " " + coordinates;
    }

    static int anchor(double fraction, int extent, int boxSize) {
        int margin = Math.min(4, Math.max(0, (extent - boxSize) / 2));
        int max = Math.max(margin, extent - boxSize - margin);
        return Math.clamp((int) Math.round(extent * fraction - boxSize / 2.0), margin, max);
    }
}
