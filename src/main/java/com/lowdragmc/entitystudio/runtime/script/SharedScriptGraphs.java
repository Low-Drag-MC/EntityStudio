package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.util.IdentityWeakCache;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.Platform;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;

/**
 * Saved script graphs, each read once and shared by every runner over it, as an Animation Blueprint's Event Graph is
 * ({@code SharedEventGraphs}). What a run changes lives in the runner's executor, its environment (variables, and the
 * member nodes' calls: {@code MemberCallScope}) and its host, so runners over one graph keep apart.
 *
 * <p>Keyed by the saved tag's identity: saving an asset makes a new tag, which is read afresh.
 *
 * <p>One copy per thread: a graph prepared for running (KilaGraph's {@code PreparedGraph}) may not be shared across
 * threads unsealed, and one tag can be asked for from both sides — a world played alone looks a prefab class up in the
 * client's library first, from the server thread.
 */
public final class SharedScriptGraphs {

    private static final IdentityWeakCache<CompoundTag, Entry> GRAPHS = new IdentityWeakCache<>();

    private SharedScriptGraphs() {}

    /**
     * The graph saved in {@code tag}, read as {@code factory}'s type, shared with every other runner on this thread.
     *
     * @throws RuntimeException what reading it threw — not kept, so it is tried again next time
     */
    public static EsScriptGraph get(CompoundTag tag, Supplier<? extends EsScriptGraph> factory) {
        return get(tag, factory, Thread.currentThread());
    }

    /** {@link #get(CompoundTag, Supplier)} for {@code owner}'s use: a preload reading ahead on a worker. */
    public static EsScriptGraph get(CompoundTag tag, Supplier<? extends EsScriptGraph> factory, Thread owner) {
        return GRAPHS.get(tag, key -> new Entry()).graph(tag, factory, owner);
    }

    /** Whether {@code tag}'s graph has been read for sharing on {@code thread}. */
    public static boolean isRead(CompoundTag tag, Thread thread) {
        Entry entry = GRAPHS.get(tag);
        return entry != null && entry.isRead(thread);
    }

    private record Read(Supplier<?> factory, EsScriptGraph graph) {}

    private static final class Entry {
        private final Map<Thread, List<Read>> byThread = new WeakHashMap<>(2);
        private int reloads = ESAssets.reloadGeneration();

        synchronized boolean isRead(Thread thread) {
            List<Read> reads = byThread.get(thread);
            return reads != null && !reads.isEmpty();
        }

        synchronized EsScriptGraph graph(CompoundTag tag, Supplier<? extends EsScriptGraph> factory, Thread owner) {
            // reading a graph reads other assets too (a Get Script Variable's type, a spawned class's parameters):
            // /es reload reads it again, as it compiles state trees again
            if (reloads != ESAssets.reloadGeneration()) {
                reloads = ESAssets.reloadGeneration();
                byThread.clear();
            }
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
            // straight to the graph model rather than through GraphResource: the resource API's signatures name
            // editor GUI types, and a prefab carrying a script has to load (and run) on a dedicated server too
            fresh.graphModel.deserializeNBT(Platform.getFrozenRegistry(), tag);
            // before any executor sees it: each runner keeps its member calls in the slots this numbers
            MemberNodes.numberShared(fresh.graphModel);
            fresh.markShared();
            reads.add(new Read(factory, fresh));
            return fresh;
        }
    }
}
