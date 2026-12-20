package b23.csa.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Small grid A* over standing positions. Heights are half-block units (y2 = feet height * 2) so floors made
 * of full blocks, slabs and stairs are all represented without touching Minecraft classes.
 */
final class PathPlanner {
    interface World {
        /** A player can stand at (x, y2 / 2.0, z): support below, 1.8 blocks of free space above. */
        boolean standable(int x, int y2, int z);

        /** Enough free space above the head to jump from this position. */
        boolean headroom(int x, int y2, int z);

        /** The player body can move between these two feet heights inside this column (for drops). */
        boolean clearPath(int x, int y2From, int y2To, int z);

        default boolean canMove(Node from, Node to) { return true; }
    }

    record Node(int x, int y2, int z) {
        double feet() { return y2 / 2.0; }
    }

    private record Entry(Node node, int cost, int estimate) {
        int score() { return cost + estimate; }
    }

    private PathPlanner() {}

    static List<Node> find(World world, Node start, Predicate<Node> goal, ToIntFunction<Node> heuristic, int maxNodes) {
        var search = new Search(world, start, goal, heuristic, maxNodes);
        while (!search.advance(Math.max(1, maxNodes))) { /* finish synchronously for pure callers */ }
        return search.result();
    }

    /** Tick-budgeted A*. The goal can represent any one of a set of interaction stands. */
    static final class Search {
        private static final int[] DX = {1, -1, 0, 0, 1, 1, -1, -1};
        private static final int[] DZ = {0, 0, 1, -1, 1, -1, 1, -1};
        private final World world;
        private final Predicate<Node> goal;
        private final ToIntFunction<Node> heuristic;
        private final int maxNodes;
        private final PriorityQueue<Entry> open = new PriorityQueue<>((a, b) -> a.score() != b.score()
                ? Integer.compare(a.score(), b.score()) : a.estimate() != b.estimate()
                ? Integer.compare(a.estimate(), b.estimate()) : a.node().y2() != b.node().y2()
                ? Integer.compare(a.node().y2(), b.node().y2()) : a.node().x() != b.node().x()
                ? Integer.compare(a.node().x(), b.node().x()) : Integer.compare(a.node().z(), b.node().z()));
        private final Map<Node, Integer> costs = new HashMap<>();
        private final Map<Node, Node> parents = new HashMap<>();
        private List<Node> result;
        private int visited;
        private boolean done;
        private boolean limitReached;

        Search(World world, Node start, Predicate<Node> goal, ToIntFunction<Node> heuristic, int maxNodes) {
            this.world = world;
            this.goal = goal;
            this.heuristic = heuristic;
            this.maxNodes = maxNodes;
            if (world.standable(start.x(), start.y2(), start.z())) {
                costs.put(start, 0);
                open.add(new Entry(start, 0, heuristic.applyAsInt(start)));
            }
        }

        /** True when a path was found, the frontier was exhausted, or the total budget ran out. */
        boolean advance(int allowance) {
            for (int i = 0; !done && i < allowance; i++) {
                var current = open.poll();
                if (current == null) { done = true; break; }
                if (visited >= maxNodes) { limitReached = true; done = true; break; }
                if (current.cost() != costs.get(current.node())) continue;
                visited++;
                if (goal.test(current.node())) {
                    result = rebuild(parents, current.node());
                    done = true;
                } else {
                    expand(current);
                }
            }
            if (!done && visited >= maxNodes && !open.isEmpty()) { limitReached = true; done = true; }
            if (open.isEmpty()) done = true;
            return done;
        }

        List<Node> result() { return result; }
        boolean limitReached() { return limitReached; }

        private void expand(Entry current) {
            Node at = current.node();
            for (int dir = 0; dir < DX.length; dir++) {
                int x = at.x() + DX[dir];
                int z = at.z() + DZ[dir];
                boolean diagonal = dir >= 4;
                if (diagonal && (!world.standable(x, at.y2(), at.z()) || !world.standable(at.x(), at.y2(), z))) continue;
                for (int dy = diagonal ? 0 : -6; dy <= (diagonal ? 0 : 2); dy++) {
                    int y = at.y2() + dy;
                    if (!world.standable(x, y, z)) continue;
                    if (dy > 1 && !world.headroom(at.x(), at.y2(), at.z())) continue;
                    if (dy < 0 && !world.clearPath(x, y, at.y2(), z)) continue;
                    var next = new Node(x, y, z);
                    int cost = current.cost() + (diagonal ? 14 : 10) + Math.abs(dy) * 2;
                    if (cost >= costs.getOrDefault(next, Integer.MAX_VALUE) || !world.canMove(at, next)) continue;
                    costs.put(next, cost);
                    parents.put(next, at);
                    open.add(new Entry(next, cost, heuristic.applyAsInt(next)));
                }
            }
        }
    }

    private static List<Node> rebuild(Map<Node, Node> parents, Node goal) {
        var path = new ArrayList<Node>();
        for (Node at = goal; at != null; at = parents.get(at)) path.add(at);
        Collections.reverse(path);
        return List.copyOf(path);
    }
}
