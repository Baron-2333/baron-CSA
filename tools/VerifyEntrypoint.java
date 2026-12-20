import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import net.fabricmc.api.ClientModInitializer;

final class VerifyEntrypoint {
    public static void main(String[] args) throws ReflectiveOperationException {
        Class<? extends ClientModInitializer> type = Class.forName(args[0])
            .asSubclass(ClientModInitializer.class);
        ClientModInitializer entrypoint = type.getConstructor().newInstance();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PrintStream original = System.out;
        try (PrintStream capture = new PrintStream(output, true, StandardCharsets.UTF_8)) {
            System.setOut(capture);
            entrypoint.onInitializeClient();
        } finally {
            System.setOut(original);
        }
        if (!output.toString(StandardCharsets.UTF_8).strip().equals("[B23-CSA] Client initialized")) {
            throw new AssertionError("Client entrypoint did not emit the expected startup marker");
        }
        System.out.println("PASS: declared Fabric client entrypoint runs");
    }
}
