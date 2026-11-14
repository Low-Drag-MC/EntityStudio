package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.Platform;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * Saved script graphs, each read once and shared by every runner over it, as an Animation Blueprint's Event Graph is
 * ({@code SharedEventGraphs}). Before this an ability's every start, every state entered with a graph task and every
 * script component on every spawn read its graph from the tag again (doc 66 §6.1).
 *
 * <p>A graph is only its definition. What a run changes lives in the runner's executor (values, node memory), its
 * environment (variables, and the member nodes' calls: {@code MemberCallScope}) and its host (waits, tasks) — so many
 * runners over one graph keep apart.
 *
 * <p>Keyed by the saved tag's identity: saving an asset makes a new tag, so what was edited is read afresh, and a tag
 * nobody holds any more is dropped with the graph read from it.
 *
 * <p>Shared within a thread, one copy per thread that asks: a graph prepared for running (KilaGraph's
 * {@code PreparedGraph}) may not be shared across threads unsealed, and one tag can be asked for from both sides — a
 * world played alone looks a prefab class up in the client's library first, from the server thread. A preload reading
 * ahead on a worker names the thread it reads for.
 */
public final class SharedScriptGraphs {

    private static final ReferenceQueue<CompoundTag> COLLECTED = new ReferenceQueue<>();
    private static final Map<Key, Entry> GRAPHS = new ConcurrentHashMap<>();

    private SharedScriptGraphs() {}

    /**
     * The graph saved in {@code tag}, read as {@code factory}'s type, shared with every other runner on this thread.
     *
     * @throws RuntimeException what reading it threw — not kept, so it is tried again next time
     */
    public static EsScriptGraph get(CompoundTag tag, Supplier<? extends EsScriptGraph> factory) {
        return get(tag, factory, Thread.currentThread());
    }

    /** {@link #get(CompoundTag, Supplier)} read for {@code owner}'s use: a preload reading ahead on a worker. */
    public static EsScriptGraph get(CompoundTag tag, Supplier<? extends EsScriptGraph> factory, Thread owner) {
        sweep();
        Entry entry = GRAPHS.get(new Key(tag, null));
        if (entry == null) {
            entry = GRAPHS.computeIfAbsent(new Key(tag, COLLECTED), key -> new Entry());
        }
        return entry.graph(tag, factory, owner);
    }

    /** Whether {@code tag}'s graph has been read for sharing on {@code thread}, as any type. For tests. */
    public static boolean isRead(CompoundTag tag, Thread thread) {
        Entry entry = GRAPHS.get(new Key(tag, null));
        return entry != null && entry.isRead(thread);
    }

    private static EsScriptGraph read(CompoundTag tag, EsScriptGraph graph) {
        // straight to the graph model rather than through GraphResource: the resource API's signatures name
        // editor GUI types, and a prefab carrying a script has to load (and run) on a dedicated server too
        graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), tag);
        return graph;
    }

    private static void sweep() {
        for (Reference<? extends CompoundTag> gone; (gone = COLLECTED.poll()) != null; ) {
            GRAPHS.remove((Key) gone);
        }
    }

    /** A saved tag, by identity, held weakly. */
    private static final class Key extends WeakReference<CompoundTag> {
        private final int hash;

        Key(CompoundTag tag, @Nullable ReferenceQueue<CompoundTag> queue) {
            super(tag, queue);
            this.hash = System.identityHashCode(tag);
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
            CompoundTag tag = get();
            return tag != null && other instanceof Key key && key.get() == tag;
        }
    }

    /** One graph per type a tag was read as; a tag is in practice only ever read as the type that saved it. */
    private record Read(Supplier<?> factory, EsScriptGraph graph) {}

    /** What one tag was read into, per thread: a thread gone (a server stopped) lets go of its copies. */
    private static final class Entry {
        private final Map<Thread, List<Read>> byThread = new WeakHashMap<>(2);

        synchronized boolean isRead(Thread thread) {
            List<Read> reads = byThread.get(thread);
            return reads != null && !reads.isEmpty();
        }

        synchronized EsScriptGraph graph(CompoundTag tag, Supplier<? extends EsScriptGraph> factory, Thread owner) {
            List<Read> reads = byThread.computeIfAbsent(owner, thread -> new ArrayList<>(1));
            for (Read read : reads) {
                if (read.factory == factory) {
                    return read.graph;
                }
            }
            // a factory not seen yet may still make a type already read: the same method reference written twice
            EsScriptGraph fresh = factory.get();
            for (Read read : reads) {
                if (read.graph.getClass() == fresh.getClass()) {
                    reads.add(new Read(factory, read.graph));
                    return read.graph;
                }
            }
            read(tag, fresh);
            // before any executor sees it: each runner keeps its member calls in the slots this numbers
            MemberNodes.numberShared(fresh.graphModel);
            fresh.markShared();
            reads.add(new Read(factory, fresh));
            return fresh;
        }
    }
}
