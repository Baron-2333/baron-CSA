package b23.csa.client;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

public final class PathPlannerTest {
    public static void main(String[] args) {
        // flat corridor
        var flat = new MapWorld();
        flat.floor(0, 10, 0, 128);
        var path = flat.find(new PathPlanner.Node(0, 128, 0), n -> n.x() == 10);
        check(path != null && path.size() == 11, "Straight line of 10 blocks");
        check(path.get(0).equals(new PathPlanner.Node(0, 128, 0)) && path.get(10).equals(new PathPlanner.Node(10, 128, 0)),
                "Path starts at the player and ends at the goal");
        for (int i = 1; i < path.size(); i++) {
            check(Math.abs(path.get(i).x() - path.get(i - 1).x()) + Math.abs(path.get(i).z() - path.get(i - 1).z()) == 1,
                    "Each step is one horizontal block");
        }

        // one block up needs a jump and a clear ceiling above the lower side
        var up = new MapWorld();
        up.floor(0, 4, 0, 128);
        up.floor(5, 10, 0, 130);
        var climbed = up.find(new PathPlanner.Node(0, 128, 0), n -> n.x() == 10 && n.y2() == 130);
        check(climbed != null && climbed.get(climbed.size() - 1).y2() == 130, "Climbing one block");
        check(climbed.stream().anyMatch(n -> n.y2() == 130), "Path reaches the upper floor");
        up.wall(4, 66, 0);
        var blockedClimb = up.find(new PathPlanner.Node(0, 128, 0), n -> n.x() == 10 && n.y2() == 130);
        check(blockedClimb == null, "No jumping when the ceiling above the step is too low");

        // A half-block step uses vanilla auto-step, not the headroom required for a jump.
        var slab = new MapWorld();
        slab.floor(0, 0, 0, 128);
        slab.floor(1, 1, 0, 129);
        slab.wall(0, 66, 0);
        check(slab.find(new PathPlanner.Node(0, 128, 0), n -> n.x() == 1 && n.y2() == 129) != null,
                "Half-block step under a two-block ceiling does not need jump headroom");

        // drops of 2 blocks are allowed, drops of 4 are not
        var drop2 = new MapWorld();
        drop2.floor(0, 4, 0, 130);
        drop2.floor(5, 10, 0, 126);
        var down = drop2.find(new PathPlanner.Node(0, 130, 0), n -> n.x() == 10 && n.y2() == 126);
        check(down != null && down.get(down.size() - 1).y2() == 126, "Dropping two blocks");
        var drop4 = new MapWorld();
        drop4.floor(0, 4, 0, 132);
        drop4.floor(5, 10, 0, 124);
        check(drop4.find(new PathPlanner.Node(0, 132, 0), n -> n.x() == 10 && n.y2() == 124) == null,
                "Drops of more than three blocks are avoided");
        // a ledge in the drop column blocks the fall even though the landing spot itself is clear
        var blockedDrop = new MapWorld();
        blockedDrop.floor(0, 0, 0, 132);
        blockedDrop.floor(1, 1, 0, 128);
        check(blockedDrop.find(new PathPlanner.Node(0, 132, 0), n -> n.x() == 1 && n.y2() == 128) != null,
                "Unobstructed two-block drop works");
        blockedDrop.wall(1, 66, 0);
        check(blockedDrop.find(new PathPlanner.Node(0, 132, 0), n -> n.x() == 1 && n.y2() == 128) == null,
                "A block in the drop column stops the fall path");

        // walking around a wall
        var wall = new MapWorld();
        wall.floor(0, 4, 0, 128);
        wall.floor(0, 4, 1, 128);
        wall.floor(0, 4, 2, 128);
        wall.wall(2, 64, 1);
        var around = wall.find(new PathPlanner.Node(0, 128, 1), n -> n.x() == 4 && n.z() == 1);
        check(around != null, "Path around a blocking block exists");
        check(around.stream().noneMatch(n -> n.x() == 2 && n.z() == 1), "Path does not walk through the wall");
        check(around.size() == 5, "Open corners use diagonals; the blocked corner is not cut: " + around.size());
        var corner = new MapWorld();
        corner.floor(0, 1, 0, 128);
        corner.floor(0, 1, 1, 128);
        corner.wall(1, 64, 0);
        var cornerPath = corner.find(new PathPlanner.Node(0, 128, 0), n -> n.x() == 1 && n.z() == 1);
        check(cornerPath != null && cornerPath.size() == 3, "Diagonal cannot cut a blocked corner");

        var multi = new MapWorld();
        multi.floor(0, 6, 0, 128);
        multi.floor(-1, 0, 1, 128);
        multi.wall(-1, 64, 1);
        var best = new PathPlanner.Search(multi, new PathPlanner.Node(0, 128, 0),
                n -> n.x() == 4 || n.x() == -1, n -> 0, 20);
        check(!best.advance(1) && best.result() == null, "Search yields without guessing after one expansion");
        while (!best.advance(2)) { /* resume next slice */ }
        check(best.result() != null && best.result().getLast().x() == 4,
                "Reachable farther goal wins over a blocked nearer goal");

        // enclosed target and non-standable start
        var closed = new MapWorld();
        closed.floor(0, 2, 0, 128);
        check(closed.find(new PathPlanner.Node(0, 128, 0), n -> n.x() == 2 && n.y2() == 128) != null,
                "Open path exists before closing it");
        closed.wall(1, 64, 0);
        check(closed.find(new PathPlanner.Node(0, 128, 0), n -> n.x() == 2) == null, "Enclosed goal is unreachable");
        check(flat.find(new PathPlanner.Node(0, 0, 0), n -> n.x() == 10) == null, "A non-standable start is rejected");

        // Node budget is distinct from proving the route does not exist.
        var bounded = new PathPlanner.Search(flat, new PathPlanner.Node(0, 128, 0), n -> n.x() == 10, n -> 0, 2);
        check(bounded.advance(2) && bounded.result() == null && bounded.limitReached(), "Budget exhaustion is explicit");
        var exhausted = new PathPlanner.Search(closed, new PathPlanner.Node(0, 128, 0), n -> n.x() == 2, n -> 0, 50);
        check(exhausted.advance(50) && exhausted.result() == null && !exhausted.limitReached(), "Closed route really is exhausted");

        // node budget
        var longRow = new MapWorld();
        longRow.floor(0, 200, 0, 128);
        check(longRow.find(new PathPlanner.Node(0, 128, 0), n -> n.x() == 200, 50) == null,
                "Giving up after the node budget");
        check(longRow.find(new PathPlanner.Node(0, 128, 0), n -> n.x() == 200) != null, "Long paths work with enough budget");

        // Both boxes are reachable from the input, but a one-way drop makes the second leg impossible.
        var fork = new MapWorld();
        fork.floor(-3, -1, 0, 124);
        fork.floor(0, 0, 0, 128);
        fork.floor(1, 3, 0, 124);
        var input = new PathPlanner.Node(0, 128, 0);
        var left = new PathPlanner.Node(-3, 124, 0);
        var right = new PathPlanner.Node(3, 124, 0);
        var itinerary = new IntakeStands(input);
        var intoLeft = fork.find(itinerary.nextStart(), left::equals);
        check(intoLeft != null && fork.find(input, right::equals) != null, "Both drops are reachable from the input");
        itinerary.accept(intoLeft);
        check(fork.find(itinerary.nextStart(), right::equals) == null, "Reject the second leg before the first pickup");
        fork.floor(-3, 3, 0, 128);
        var both = new IntakeStands(input);
        var near = new PathPlanner.Node(-3, 128, 0);
        var far = new PathPlanner.Node(3, 128, 0);
        both.accept(fork.find(both.nextStart(), near::equals));
        both.accept(fork.find(both.nextStart(), far::equals));
        var waypoint = both.walkLeg(0, false);
        var drop = both.walkLeg(1, true);
        check(!waypoint.requiresContainerAccess() && drop.requiresContainerAccess(), "Only the unloading leg needs a box");
        var viaWaypoint = fork.find(input, waypoint.goal(ignored -> {
            throw new AssertionError("A waypoint must not check its box");
        }));
        check(viaWaypoint != null && viaWaypoint.getLast().equals(near), "Walk to the verified waypoint without its box");
        check(fork.find(near, drop.goal(ignored -> false)) == null, "An unloading stand still needs box access");
        var toDrop = fork.find(near, drop.goal(ignored -> true));
        check(toDrop != null && toDrop.getLast().equals(far), "Unload at the verified stand when its box is accessible");

        var landing = new IntakeStands.LandingWait();
        for (int tick = 0; tick < 29; tick++) {
            check(landing.check(false) == IntakeStands.Landing.WAIT, "Airborne ticks must delay pickup");
        }
        check(landing.check(true) == IntakeStands.Landing.READY, "Landing allows preflight to continue");
        check(landing.check(false) == IntakeStands.Landing.TIMED_OUT, "A later airborne tick before opening uses the same budget");

        System.out.println("PASS: A* path finding, step up/down rules, detours and limits");
    }

    private static void check(boolean pass, String reason) {
        if (!pass) throw new AssertionError(reason);
    }

    /** Full-block test world: one walkable surface height per column plus solid blocks placed above it. */
    static final class MapWorld implements PathPlanner.World {
        private final Map<Long, Integer> ground = new HashMap<>();
        private final Set<Long> solids = new HashSet<>();

        void floor(int x1, int x2, int z, int y2) {
            for (int x = x1; x <= x2; x++) ground.put(col(x, z), y2);
        }

        void wall(int x, int blockY, int z) { solids.add(pos(x, blockY, z)); }

        @Override public boolean standable(int x, int y2, int z) {
            Integer height = ground.get(col(x, z));
            if (height == null || height != y2) return false;
            double feet = y2 / 2.0;
            for (int by = (int) Math.floor(feet); by <= (int) Math.floor(feet + 1.8); by++) {
                if (solids.contains(pos(x, by, z))) return false;
            }
            return true;
        }

        @Override public boolean headroom(int x, int y2, int z) {
            double feet = y2 / 2.0;
            for (int by = (int) Math.floor(feet); by <= (int) Math.floor(feet + 3.0); by++) {
                if (solids.contains(pos(x, by, z))) return false;
            }
            return true;
        }

        @Override public boolean clearPath(int x, int y2From, int y2To, int z) {
            double low = Math.min(y2From, y2To) / 2.0;
            double high = Math.max(y2From, y2To) / 2.0;
            for (int by = (int) Math.floor(low); by <= (int) Math.floor(high + 1.8); by++) {
                if (solids.contains(pos(x, by, z))) return false;
            }
            return true;
        }

        List<PathPlanner.Node> find(PathPlanner.Node start, Predicate<PathPlanner.Node> goal) {
            return find(start, goal, 20_000);
        }

        List<PathPlanner.Node> find(PathPlanner.Node start, Predicate<PathPlanner.Node> goal, int budget) {
            return PathPlanner.find(this, start, goal, n -> 0, budget);
        }

        private static long col(int x, int z) { return ((long) x << 32) ^ (z & 0xffffffffL); }
        private static long pos(int x, int y, int z) { return ((long) x << 42) ^ ((long) y << 21) ^ (z & 0x1fffffL); }
    }
}
