package b23.csa.client;

import net.fabricmc.api.ClientModInitializer;

public final class CsaClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        System.out.println("[B23-CSA] Client initialized");
    }
}
