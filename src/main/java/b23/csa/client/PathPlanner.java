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
    }

    record Node(int x, int y2, int z) {
        double feet() { return y2 / 2.0; }
    }

    private record Entry(Node node, int score, int estimate) {}

    private PathPlanner() {}

    /**
     * Returns the path from start to the first accepted goal (inclusive), or null when none is found before
     * visiting maxNodes positions. Horizontal steps cost 1.0, climbing costs extra and drops cost a little extra.
     */
    static List<Node> find(World world, Node start, Predicate<Node> goal, ToIntFunction<Node> heuristic, int maxNodes) {
        if (goal.test(start)) return List.of(start);
        if (!world.standable(start.x(), start.y2(), start.z())) return null;
        var open = new PriorityQueue<Entry>((a, b) -> a.score != b.score ? Integer.compare(a.score, b.score)
                : a.estimate != b.estimate ? Integer.compare(a.estimate, b.estimate)
                : a.node.y2() != b.node.y2() ? Integer.compare(a.node.y2(), b.node.y2())
                : a.node.x() != b.node.x() ? Integer.compare(a.node.x(), b.node.x())
                : Integer.compare(a.node.z(), b.node.z()));
        var costs = new HashMap<Node, Integer>();
        var parents = new HashMap<Node, Node>();
        costs.put(start, 0);
        open.add(new Entry(start, heuristic.applyAsInt(start), heuristic.applyAsInt(start)));
        int visited = 0;
        int[] dx = {1, -1, 0, 0};
        int[] dz = {0, 0, 1, -1};
        while (!open.isEmpty()) {
            Entry current = open.poll();
            int known = costs.getOrDefault(current.node(), Integer.MAX_VALUE);
            if (current.score() - heuristic.applyAsInt(current.node()) > known) continue;
            if (++visited > maxNodes) return null;
            if (goal.test(current.node())) return rebuild(parents, current.node());
            for (int dir = 0; dir < 4; dir++) {
                int nx = current.node().x() + dx[dir];
                int nz = current.node().z() + dz[dir];
                for (int dy2 = -6; dy2 <= 2; dy2++) {
                    int ny2 = current.node().y2() + dy2;
                    if (!world.standable(nx, ny2, nz)) continue;
                    if (dy2 > 0 && !world.headroom(current.node().x(), current.node().y2(), current.node().z())) continue;
                    if (dy2 < 0 && !world.clearPath(nx, ny2, current.node().y2(), nz)) continue;
                    int step = 10 + Math.abs(dy2) * 2;
                    int cost = known + step;
                    Node next = new Node(nx, ny2, nz);
                    Integer previous = costs.get(next);
                    if (previous != null && previous <= cost) continue;
                    costs.put(next, cost);
                    parents.put(next, current.node());
                    int estimate = heuristic.applyAsInt(next);
                    open.add(new Entry(next, cost + estimate, estimate));
                }
            }
        }
        return null;
    }

    private static List<Node> rebuild(Map<Node, Node> parents, Node goal) {
        var path = new ArrayList<Node>();
        for (Node at = goal; at != null; at = parents.get(at)) path.add(at);
        Collections.reverse(path);
        return List.copyOf(path);
    }
}
