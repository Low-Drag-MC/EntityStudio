package com.lowdragmc.entitystudio.client.render.mesh;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * Values kept per {@link Mesh} object, by identity, for as long as the mesh itself is held: the library holds a mesh
 * until it is unloaded, an entity drawing it holds it after (doc 66 §7.1). One nothing holds any more takes its value
 * with it, let go of on the next lookup. A value must not hold its mesh, or neither ever goes.
 *
 * <p>Render thread only, as the GL objects such values own are.
 */
public final class MeshKeyed<V> {

    private final ReferenceQueue<Mesh> collected = new ReferenceQueue<>();
    private final Map<Object, V> values = new HashMap<>();
    /** Looked up by, so a lookup per draw makes nothing. */
    private final Probe probe = new Probe();

    private final Consumer<? super V> release;

    /** @param release what letting go of a value takes: its GL objects deleted, say */
    public MeshKeyed(Consumer<? super V> release) {
        this.release = release;
    }

    @Nullable
    public V get(Mesh mesh) {
        sweep();
        probe.mesh = mesh;
        try {
            return values.get(probe);
        } finally {
            probe.mesh = null;
        }
    }

    public V computeIfAbsent(Mesh mesh, Function<? super Mesh, ? extends V> make) {
        V kept = get(mesh);
        if (kept == null) {
            kept = make.apply(mesh);
            values.put(new Key(mesh, collected), kept);
        }
        return kept;
    }

    /** Lets go of one mesh's value now, for a holder done with the mesh before the collector is. */
    public void release(Mesh mesh) {
        sweep();
        probe.mesh = mesh;
        try {
            V value = values.remove(probe);
            if (value != null) {
                release.accept(value);
            }
        } finally {
            probe.mesh = null;
        }
    }

    /** Lets go of the value of every mesh nothing holds any more. */
    public void sweep() {
        for (Reference<? extends Mesh> gone; (gone = collected.poll()) != null; ) {
            V value = values.remove(gone);
            if (value != null) {
                release.accept(value);
            }
        }
    }

    public Collection<V> values() {
        sweep();
        return values.values();
    }

    public int size() {
        sweep();
        return values.size();
    }

    /** Lets go of every value. */
    public void clear() {
        sweep();
        new ArrayList<>(values.values()).forEach(release);
        values.clear();
    }

    private static final class Key extends WeakReference<Mesh> {
        private final int hash;

        Key(Mesh mesh, ReferenceQueue<Mesh> queue) {
            super(mesh, queue);
            this.hash = System.identityHashCode(mesh);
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
            Mesh mesh = get();
            return mesh != null && other instanceof Probe probe && probe.mesh == mesh;
        }
    }

    private static final class Probe {
        @Nullable
        private Mesh mesh;

        @Override
        public int hashCode() {
            return System.identityHashCode(mesh);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key key && mesh != null && key.get() == mesh;
        }
    }
}
