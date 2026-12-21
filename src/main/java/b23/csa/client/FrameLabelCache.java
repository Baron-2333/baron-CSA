package b23.csa.client;

import java.util.LinkedHashMap;
import java.util.function.Consumer;

/** Render-thread only. Active working set is separate from bounded LRU history.
 * Releases occur ONLY at the next beginFrame, never while extraction holds references.
 * Hard admission budgets include both sets; rejected labels must use a non-texture fallback.
 */
final class FrameLabelCache<K, V> {
    private static final class Entry<V> {
        final V value;
        final long weight;
        long lastUsedFrame;
        Entry(V value, long weight, long frame) { this.value = value; this.weight = weight; this.lastUsedFrame = frame; }
    }
    private final LinkedHashMap<K, Entry<V>> entries = new LinkedHashMap<>(64, .75f, true);
    private final int historyLimit, hardLimit;
    private final long historyWeight, hardWeight;
    private long weight;
    private long frame;

    FrameLabelCache(int historyLimit, long historyWeight, int hardLimit, long hardWeight) {
        if (historyLimit < 0 || historyWeight < 0 || hardLimit < 1 || hardWeight < 1)
            throw new IllegalArgumentException("Invalid label cache budget");
        this.historyLimit = historyLimit; this.historyWeight = historyWeight;
        this.hardLimit = hardLimit; this.hardWeight = hardWeight;
    }

    void beginFrame(Consumer<V> release) {
        frame++;
        int oldCount = 0;
        long oldWeight = 0;
        for (var entry : entries.values()) if (entry.lastUsedFrame < frame - 1) {
            oldCount++; oldWeight += entry.weight;
        }
        var it = entries.values().iterator();
        while (it.hasNext() && (oldCount > historyLimit || oldWeight > historyWeight)) {
            var entry = it.next();
            if (entry.lastUsedFrame >= frame - 1) continue; // prior-frame working set is protected
            release.accept(entry.value);
            weight -= entry.weight; oldWeight -= entry.weight; oldCount--;
            it.remove();
        }
    }

    V get(K key) {
        var entry = entries.get(key);
        if (entry == null) return null;
        entry.lastUsedFrame = frame;
        return entry.value;
    }

    boolean canAdmit(long addedWeight) {
        return addedWeight >= 0 && entries.size() < hardLimit && addedWeight <= hardWeight - weight;
    }

    boolean put(K key, V value, long addedWeight) {
        if (entries.containsKey(key)) throw new IllegalArgumentException("Duplicate label cache key");
        if (!canAdmit(addedWeight)) return false;
        entries.put(key, new Entry<>(value, addedWeight, frame)); weight += addedWeight;
        return true;
    }
    int size() { return entries.size(); }
    long weight() { return weight; }
}
