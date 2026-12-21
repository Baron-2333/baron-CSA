package b23.csa.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;

/** Standalone: javac FrameLabelCache.java LabelCacheTest.java; java ...LabelCacheTest.
 * --legacy runs the identical warm-page assertion against the old 384-entry trim (expected RED).
 */
public final class LabelCacheTest {
    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("--legacy")) {
            var legacy = new LinkedHashMap<Integer, Integer>(1024, .75f, true);
            for (int frame = 0; frame < 4; frame++) {
                var it = legacy.values().iterator();
                while (it.hasNext() && legacy.size() > 384) { it.next(); it.remove(); }
                int misses = 0;
                for (int key = 0; key < 702; key++) if (legacy.put(key, key) == null) misses++;
                if (frame > 0) check(misses == 0, "702 static labels: warm misses=" + misses);
            }
            throw new AssertionError("Legacy regression unexpectedly passed");
        }
        var released = new ArrayList<Integer>();
        var cache = new FrameLabelCache<Integer, Integer>(384, 4_000_000, 4096, 32_000_000);
        for (int frame = 0; frame < 8; frame++) {
            cache.beginFrame(released::add);
            int misses = 0;
            for (int key = 0; key < 702; key++) {
                if (cache.get(key) == null) {
                    misses++;
                    check(cache.put(key, key, 12_000), "Visible page fits hard budget");
                }
            }
            if (frame > 0) check(misses == 0, "702 static labels must have zero warm misses");
            check(released.isEmpty(), "Active labels cannot be released, including during draw");
        }
        // Turn page, then shrink. Old history is collected only at following frame boundaries.
        cache.beginFrame(released::add);
        for (int key = 702; key < 1404; key++) check(cache.put(key, key, 12_000), "New page admitted");
        check(released.isEmpty(), "Page switch must not release queued references during draw");
        cache.beginFrame(released::add);
        check(cache.size() <= 702 + 384, "History respects pixel budget independently of active page");
        for (int key = 702; key < 712; key++) check(cache.get(key) != null, "New page retained");
        cache.beginFrame(released::add);
        check(cache.size() <= 10 + 384, "Shrinking window reclaims obsolete page");
        cache.beginFrame(released::add);
        check(cache.size() <= 384, "Empty frame makes all labels bounded history");
        var limited = new FrameLabelCache<Integer, Integer>(2, 20, 5, 50);
        limited.beginFrame(released::add);
        int accepted = 0;
        for (int key = 0; key < 10000; key++) if (limited.put(key, key, 10)) accepted++;
        check(accepted == 5 && limited.size() == 5 && limited.weight() == 50,
                "Pathological single frame stops admitting at hard count/pixel limit; caller uses vanilla");
        check(!limited.put(10001, 1, 51), "Oversized texture rejected without eviction");
        System.out.println("PASS: active working set, history collection, deferred release and hard admission budgets");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
