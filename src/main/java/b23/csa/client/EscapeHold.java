package b23.csa.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.function.BooleanSupplier;

/** Retains ownership of Escape repeats only for a press used to cancel a selection. */
public final class EscapeHold {
    private boolean captured;

    public boolean handle(int action, BooleanSupplier cancelSelection) {
        if (action == InputConstants.PRESS) {
            captured = cancelSelection.getAsBoolean();
            return captured;
        }
        if (action == InputConstants.RELEASE) captured = false;
        return action == InputConstants.REPEAT && captured;
    }
}
