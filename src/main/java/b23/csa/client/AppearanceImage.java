package b23.csa.client;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Bounded local PNG import; decode before upload, never use the supplied path as a texture ID. */
final class AppearanceImage {
    static final int MAX_BYTES = 8 * 1024 * 1024;
    static final int MAX_SIDE = 2048;
    record Picture(String name, byte[] bytes, BufferedImage image) {}

    private AppearanceImage() {}

    static Picture read(Path file) throws IOException {
        if (!Files.isRegularFile(file)) throw new IOException("Not a regular file");
        byte[] bytes;
        try (var input = Files.newInputStream(file)) { bytes = input.readNBytes(MAX_BYTES + 1); }
        if (bytes.length > MAX_BYTES) throw new IOException("Image is too large");
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReadersByFormatName("png");
            if (!readers.hasNext()) throw new IOException("Missing PNG decoder");
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w < 1 || h < 1 || w > MAX_SIDE || h > MAX_SIDE) throw new IOException("Unsupported PNG dimensions");
                return new Picture(name(bytes), bytes, reader.read(0));
            } finally { reader.dispose(); }
        }
    }

    private static String name(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)) + ".png"; }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    static void save(Path directory, Picture picture) throws IOException {
        Files.createDirectories(directory);
        var target = directory.resolve(picture.name());
        var temp = Files.createTempFile(directory, "background-", ".tmp");
        try {
            Files.write(temp, picture.bytes());
            AppearanceConfig.replace(temp, target);
        } finally { Files.deleteIfExists(temp); }
    }
}
