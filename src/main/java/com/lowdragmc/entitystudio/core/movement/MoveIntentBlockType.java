package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.state.ESStateSchema;

import java.util.function.Supplier;

/**
 * The identity of a {@link MoveIntentBlock} kind — what a producer passes to
 * {@link MoveIntent#block(MoveIntentBlockType)} to get its own slice back.
 *
 * <p>Obtained once, from {@link MoveIntentBlocks#register}, and held in a static field. The
 * {@link #index()} is an array position assigned at registration, which makes lookup a single array
 * read rather than a map probe — this is on the per-driven-mover per-tick path, and on the replay
 * path it is walked once per replayed tick.
 *
 * <p><b>The index is never persisted or sent.</b> It depends on registration order and so on mod
 * load order, which is not guaranteed to match between two installations; the {@link #id()} is what
 * would travel, and where a block's fields are addressed positionally the order used is
 * {@linkplain MoveIntentBlocks#sorted() the id ordering}, which two installations with the same mods
 * agree on however they loaded them. This is the same rule {@link MoveStateBlockType} states, and it
 * is stated twice on purpose: getting it backwards means a client's jump is decoded as somebody
 * else's aim flag with nothing to indicate why.
 */
public final class MoveIntentBlockType<T extends MoveIntentBlock> {

    private final String id;
    private final Supplier<T> factory;
    private final int index;
    private final ESStateSchema<T> schema;
    private final T defaults;
    private final boolean oneShot;

    MoveIntentBlockType(String id, Supplier<T> factory, ESStateSchema<T> schema, int index,
                        boolean oneShot) {
        this.id = id;
        this.factory = factory;
        this.schema = schema;
        this.index = index;
        this.oneShot = oneShot;
        this.defaults = factory.get();
    }

    /**
     * Whether this block is an event that happens once — see
     * {@link MoveIntentBlocks#registerEvent}.
     *
     * <p>What reads it is anything that may decline to simulate a request: a one-shot block has to
     * be carried on to whichever request <i>is</i> simulated, where an absolute one can simply be
     * superseded.
     */
    public boolean oneShot() {
        return oneShot;
    }

    /** Namespaced and stable — {@code "es:character"}, {@code "mymod:parry"}. */
    public String id() {
        return id;
    }

    public int index() {
        return index;
    }

    public T create() {
        return factory.get();
    }

    /**
     * What this block puts on the wire, declared once.
     *
     * <p>A request has only one channel — client to server, {@link MoveIntent#schema()} asking for
     * {@link ESStateSchema#allMask()} — so unlike {@link MoveStateBlockType#schema()} there is no
     * {@code NET}/{@code SAVE} distinction to draw here. Every field travels, because the server has
     * to reproduce the simulation the client already ran and a field it was not told about is a
     * field the two ends disagree about.
     */
    public ESStateSchema<T> schema() {
        return schema;
    }

    /**
     * A shared instance holding the values a fresh block has. <b>Read only.</b>
     *
     * <p>It exists so that "this request never carried this block" can be answered with the block's
     * defaults instead of a null — which is what {@link MoveIntent#matches} already means by an empty
     * slot, and what lets a mode read its own block unconditionally rather than null-checking on the
     * simulation path. Mutating it would give every request in the game somebody else's aim point.
     */
    public T defaults() {
        return defaults;
    }

    @Override
    public String toString() {
        return "MoveIntentBlockType(" + id + ")";
    }
}
