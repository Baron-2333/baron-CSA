import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeMap;
import com.google.gson.Gson;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.core.registries.BuiltInRegistries;

/** Offline registry probe. Does not open a world or connect a client. */
public class InspectItemNames {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var names = new TreeMap<String, String>();
        BuiltInRegistries.ITEM.forEach(item -> names.put(BuiltInRegistries.ITEM.getKey(item).toString(), item.getDescriptionId()));
        Files.writeString(Path.of(args[0]), new Gson().toJson(names));
        System.out.println("REGISTRY_NAMES=" + names.size());
    }
}
