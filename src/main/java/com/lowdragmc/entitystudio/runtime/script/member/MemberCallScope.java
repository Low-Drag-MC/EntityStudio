package com.lowdragmc.entitystudio.runtime.script.member;

import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * <b>The member calls of one run of a graph a crowd shares</b> — an Animation Blueprint's Event Graph, one graph object
 * per blueprint and one executor per entity ({@code SharedEventGraphs}).
 *
 * <p>A member node keeps what its calls need — the binding while it runs, what it was aimed at, which pins are wired
 * ({@link MemberCall}) — and in a script's graph, one per runner, the node itself is the right place. In a shared graph
 * it is not: two entities on two workers would write one object. So an executor whose environment is a
 * {@link Holder} keeps one {@code MemberCall} per member node here, and the node asks for it by the slot its graph
 * numbered it with ({@link MemberNodes#numberShared}) — an array read, not a map lookup. A node added after the graph
 * was numbered (a live document being edited) has no slot and is found by identity instead.
 */
public final class MemberCallScope {

    /** An executor environment that keeps its member calls apart from every other executor's. */
    public interface Holder {
        MemberCallScope memberCalls();
    }

    private MemberCall[] slots = new MemberCall[0];
    @Nullable
    private Map<MemberNodes.MemberNode<?>, MemberCall> unnumbered;

    /** This run's call state for {@code node}, made the first time the node runs here. */
    MemberCall of(MemberNodes.MemberNode<?> node) {
        int slot = node.slot;
        MemberCall call;
        if (slot >= 0) {
            MemberCall[] known = slots;
            call = slot < known.length ? known[slot] : null;
            if (call == null) {
                call = new MemberCall();
                if (slot >= known.length) {
                    MemberCall[] grown = new MemberCall[Math.max(slot + 1, known.length * 2)];
                    System.arraycopy(known, 0, grown, 0, known.length);
                    slots = grown;
                }
                slots[slot] = call;
            }
        } else {
            if (unnumbered == null) {
                unnumbered = new IdentityHashMap<>();
            }
            call = unnumbered.computeIfAbsent(node, n -> new MemberCall());
        }
        call.follow(node);
        return call;
    }
}
