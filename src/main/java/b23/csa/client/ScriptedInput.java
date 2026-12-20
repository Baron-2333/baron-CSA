package b23.csa.client;

import net.minecraft.client.player.ClientInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;

/**
 * Replaces the local player's input while the transfer automation walks. When automation is not driving,
 * every tick is delegated to the original keyboard input so normal play is unaffected.
 */
final class ScriptedInput extends ClientInput {
    private final ClientInput delegate;
    private boolean scripted;
    private boolean forward;
    private boolean jump;

    ScriptedInput(ClientInput delegate) {
        this.delegate = delegate;
    }

    void drive(boolean forward, boolean jump) {
        this.scripted = true;
        this.forward = forward;
        this.jump = jump;
    }

    void release() {
        scripted = false;
        forward = false;
        jump = false;
    }

    @Override public void tick() {
        if (scripted) {
            keyPresses = new Input(forward, false, false, false, jump, false, false);
            moveVector = forward ? new Vec2(0.0f, 1.0f) : Vec2.ZERO;
            return;
        }
        delegate.tick();
        keyPresses = delegate.keyPresses;
        moveVector = delegate.getMoveVector();
    }
}
