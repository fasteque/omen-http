package ch.fasteque.omen.internal.dedup;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A bounded, thread-safe set of keys already seen. When an addition takes it past its bound, every key is forgotten
 * and the store starts over with that key: memory stays bounded and the hot path stays lock-free, at the cost of
 * occasionally reporting a key as new again.
 */
public final class SeenKeys {

    private final Set<String> keys = ConcurrentHashMap.newKeySet();
    private final int maxKeys;
    private final Runnable onReset;
    private final Object resetLock = new Object();

    /**
     * Creates a store.
     *
     * @param maxKeys the bound, positive
     * @param onReset called after the store was cleared because it was full
     * @throws IllegalArgumentException if {@code maxKeys} is not positive
     */
    public SeenKeys(int maxKeys, Runnable onReset) {
        if (maxKeys <= 0) {
            throw new IllegalArgumentException("maxKeys must be positive: " + maxKeys);
        }
        this.maxKeys = maxKeys;
        this.onReset = onReset;
    }

    /**
     * Records a key, atomically.
     *
     * @param key the key
     * @return {@code true} if the key was not remembered yet
     */
    public boolean firstTime(String key) {
        if (!keys.add(key)) {
            return false;
        }
        if (keys.size() > maxKeys) {
            boolean reset = false;
            synchronized (resetLock) {
                if (keys.size() > maxKeys) {
                    keys.clear();
                    keys.add(key);
                    reset = true;
                }
            }
            if (reset) {
                onReset.run();
            }
        }
        return true;
    }

    /**
     * Returns how many keys are remembered.
     *
     * @return the current size
     */
    public int size() {
        return keys.size();
    }
}
