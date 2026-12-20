package b23.csa.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Chained preflight: each leg begins at the exact stand where the last one ended. */
final class IntakeStands {
    private final PathPlanner.Node input;
    private final List<PathPlanner.Node> stops = new ArrayList<>();

    IntakeStands(PathPlanner.Node input) { this.input = input; }

    PathPlanner.Node input() { return input; }
    PathPlanner.Node nextStart() { return stops.isEmpty() ? input : stops.getLast(); }
    WalkLeg walkLeg(int index, boolean requiresContainerAccess) {
        return new WalkLeg(stops.get(index), requiresContainerAccess);
    }

    void accept(List<PathPlanner.Node> path) {
        if (path.isEmpty() || !path.getFirst().equals(nextStart())) throw new IllegalArgumentException("Disconnected intake leg");
        stops.add(path.getLast());
    }

    record WalkLeg(PathPlanner.Node stand, boolean requiresContainerAccess) {
        Predicate<PathPlanner.Node> goal(Predicate<PathPlanner.Node> canAccess) {
            return requiresContainerAccess ? node -> stand.equals(node) && canAccess.test(node) : stand::equals;
        }
    }

    enum Landing { READY, WAIT, TIMED_OUT }

    /** Shared by preflight and opening; changing states must not refill the budget. */
    static final class LandingWait {
        private static final int AIR_TICK_LIMIT = 30;
        private int airTicks;

        Landing check(boolean onGround) {
            if (onGround) return Landing.READY;
            return ++airTicks >= AIR_TICK_LIMIT ? Landing.TIMED_OUT : Landing.WAIT;
        }
    }
}
