package com.lowdragmc.entitystudio.core.util;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * Values worked out from objects told apart by identity, each kept for as long as its object is held elsewhere — a
 * saved asset's form for the runtime, made once per saved object: saving makes a new object, so what was edited is
 * worked out afresh, and the old one goes with what was made of it.
 *
 * <p>A value must not hold its own key, or neither is ever let go. Safe from any thread; two threads making the same
 * value at once are both handed the first one kept.
 */
public final class IdentityWeakCache<K, V> {

    private final ReferenceQueue<K> collected = new ReferenceQueue<>();
    private final Map<Key<K>, V> values = new ConcurrentHashMap<>();

    /** The value kept for {@code key}, or null. */
    @Nullable
    public V get(K key) {
        sweep();
        return values.get(new Key<>(key, null));
    }

    /**
     * The value kept for {@code key}, made by {@code make} when there is none. Made outside any lock, so it may ask this
     * cache for others.
     */
    public V get(K key, Function<? super K, ? extends V> make) {
        V kept = get(key);
        if (kept != null) {
            return kept;
        }
        V made = make.apply(key);
        if (made == null) {
            return null;
        }
        V won = values.putIfAbsent(new Key<>(key, collected), made);
        return won != null ? won : made;
    }

    public void remove(K key) {
        values.remove(new Key<>(key, null));
    }

    public void clear() {
        values.clear();
    }

    public int size() {
        sweep();
        return values.size();
    }

    @SuppressWarnings("unchecked")
    private void sweep() {
        for (Reference<? extends K> gone; (gone = collected.poll()) != null; ) {
            values.remove((Key<K>) gone);
        }
    }

    private static final class Key<K> extends WeakReference<K> {
        private final int hash;

        Key(K key, @Nullable ReferenceQueue<K> queue) {
            super(key, queue);
            this.hash = System.identityHashCode(key);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            if (other == this) {
                return true;
            }
            Object key = get();
            return key != null && other instanceof Key<?> that && that.get() == key;
        }
    }
}
