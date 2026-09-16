package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.state.ESStateSchema;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Every kind of {@link MoveIntentBlock} anyone has declared.
 *
 * <p>Global and append-only: a block type is a static fact about a feature's shape. Registering
 * twice under one id returns the first registration rather than creating a second, so a class
 * initialiser that runs twice cannot split one feature's request into two slices.
 *
 * <p>Small enough to be an array lookup at runtime, which matters because
 * {@link MoveIntent#block(MoveIntentBlockType)} is on the per-driven-mover per-tick path and is
 * walked again for every tick a rollback replays.
 */
public final class MoveIntentBlocks {

    private static final Map<String, MoveIntentBlockType<?>> BY_ID = new LinkedHashMap<>();
    private static final List<MoveIntentBlockType<?>> BY_INDEX = new ArrayList<>();
    private static final Set<String> bootstrapped = new LinkedHashSet<>();

    private static List<MoveIntentBlockType<?>> sorted = List.of();
    private static int generation;

    private MoveIntentBlocks() {
    }

    public static synchronized <T extends MoveIntentBlock> MoveIntentBlockType<T> register(
            String id, Supplier<T> factory, ESStateSchema<T> schema) {
        return register(id, factory, schema, false);
    }

    /**
     * Registers a block that is a <b>one-shot event</b> rather than a standing value.
     *
     * <p>The difference is what happens when a request is not simulated. Every other block is
     * <i>absolute</i> — "the stick is here, crouch is held" — so a request that never runs costs
     * nothing, because the next one restates the whole truth. An event says "this happened, once",
     * and the requests after it deliberately say nothing about it
     * ({@code MovementComponent.gatherInput}: <i>"the block is an event, and a request that does
     * not carry it means no change"</i>). Lose that one request and the event is gone for ever —
     * and unlike a position, nothing pulls it back, because a correction restores where a body was
     * and not what it was asked to do.
     *
     * <p>⚠️⚠️⚠️ Measured, from a real session: the server's queue drops its oldest request when it
     * overflows, which silently destroyed the {@code es:montage_move} START of an attack. The
     * server then had no montage carrying the body while the client did, so the walk kept turning
     * the held keys into travel on one side only — "一边平A一边移动" — and the correction that
     * followed pushed that walk back onto the client. Seven of ten corrections in one session were
     * this. {@link MoveIntent#carryEventsFrom} is what stops it.
     */
    public static synchronized <T extends MoveIntentBlock> MoveIntentBlockType<T> registerEvent(
            String id, Supplier<T> factory, ESStateSchema<T> schema) {
        return register(id, factory, schema, true);
    }

    @SuppressWarnings("unchecked")
    private static synchronized <T extends MoveIntentBlock> MoveIntentBlockType<T> register(
            String id, Supplier<T> factory, ESStateSchema<T> schema, boolean oneShot) {
        MoveIntentBlockType<?> existing = BY_ID.get(id);
        if (existing != null) {
            return (MoveIntentBlockType<T>) existing;
        }
        MoveIntentBlockType<T> type = new MoveIntentBlockType<>(id, factory, schema, BY_INDEX.size(),
                oneShot);
        BY_ID.put(id, type);
        BY_INDEX.add(type);
        List<MoveIntentBlockType<?>> resorted = new ArrayList<>(BY_INDEX);
        resorted.sort(Comparator.comparing(MoveIntentBlockType::id));
        sorted = List.copyOf(resorted);
        generation++;
        // every request's fields are the union of every block's, so anything holding a built schema
        // has just been told about a world with one more thing in it
        ESStateSchema.invalidate();
        return type;
    }

    /** How many kinds exist. Public so a codec can walk them all — {@link #sorted()} is the order. */
    public static int count() {
        return BY_INDEX.size();
    }

    /**
     * <b>Makes {@code target} carry exactly what {@code source} carries</b>, reusing the block
     * objects it already has.
     *
     * <p>⚠️ <b>One implementation because there were three, and one of them was subtly wrong.</b>
     * {@link MoveIntent#copyFrom}, {@link MoveInput#copyFrom} and
     * {@link MoveInput#copyIntentBlocksFrom} each grew their own copy of this loop. Every one of them
     * has to get the same two things right — grow before indexing, and <b>empty a slot the source
     * does not carry</b> — and the second is the one that matters: a block left standing is a button
     * that was pressed once and is held for ever, on the machine that saw the press and nowhere
     * else. That reads as a network fault and is not one.
     *
     * <p>Allocates only for a slot that is newly occupied. The steady state — the same feature
     * asking every tick — copies field by field into blocks that are already there, which is what
     * keeps this off the allocation profile on the per-driven-mover path.
     *
     * @return the array to keep, which is {@code target} unless it had to grow
     */
    static MoveIntentBlock[] mirror(MoveIntentBlock[] target, MoveIntentBlock[] source) {
        MoveIntentBlock[] into = target.length < source.length
                ? java.util.Arrays.copyOf(target, source.length) : target;
        for (int i = 0; i < into.length; i++) {
            MoveIntentBlock from = i < source.length ? source[i] : null;
            if (from == null) {
                into[i] = null;
                continue;
            }
            if (into[i] == null) {
                into[i] = BY_INDEX.get(i).create();
            }
            into[i].copyFrom(from);
        }
        return into;
    }

    public static MoveIntentBlockType<?> byIndex(int index) {
        return BY_INDEX.get(index);
    }

    /**
     * Every block type, ordered by id.
     *
     * <p><b>Registration order is not portable and this is.</b> Two installations with the same mods
     * can load them in different orders, so anything that addresses blocks by position — which is
     * what {@link MoveIntent#schema()} does, to get a mask bit per field rather than an id string per
     * block — has to agree on the ordering some other way. Sorting by id is that way.
     */
    public static synchronized List<MoveIntentBlockType<?>> sorted() {
        return sorted;
    }

    /**
     * Bumped by every registration, so a cached schema can notice it describes a world that no
     * longer exists — see {@link MoveIntent#schema()}.
     */
    public static synchronized int generation() {
        return generation;
    }

    /**
     * <b>Registers every built-in block type, on both dists, before a packet can arrive.</b>
     *
     * <p>⚠️ <b>This exists because the state side already paid for not having it.</b> A block
     * registers as a side effect of its declaring class being loaded, so a copy of the game that has
     * not touched that class yet builds a <b>shorter schema</b> than one that has, and the field
     * indices of everything after the missing block do not line up. On the state side that produced
     * a walking character decoded against a schema with no room for its legs on every watching
     * client — {@code isGrounded()} answered false for ever, every blueprint animated the in-air
     * state, and nothing threw or logged. The fix there was
     * {@link MoveStateBlocks#bootstrap()}; this is the same fix made before the same bug.
     *
     * <p>The exposure here is worse, not better: a request is decoded by the <b>server</b>, which
     * never runs a producer and has no reason to have touched a block's class at all.
     *
     * <p>Called from {@code EntityStudio}'s common setup. Idempotent, so a second call — a test, a
     * reload — costs a map probe per kind.
     */
    public static synchronized void bootstrap() {
        // Named rather than scanned, for the reason MoveStateBlocks.bootstrap gives: a pure-core
        // class cannot have the mod list, and the hand-written list is checked by
        // MoveIntentBlocksBootstrapTest against the compiled classes.
        touch(CharacterIntentBlock.TYPE);
        touch(MontageMoveIntentBlock.TYPE);
    }

    /** Forces a type's declaring class to initialise, which is what registers it. */
    private static void touch(MoveIntentBlockType<?> type) {
        if (BY_ID.get(type.id()) != type) {
            throw new IllegalStateException("a move intent block was built without registering: "
                    + type.id());
        }
        bootstrapped.add(type.id());
    }

    /** The ids {@link #bootstrap()} touched — what its test compares against the compiled classes. */
    public static synchronized Set<String> bootstrapped() {
        return Set.copyOf(bootstrapped);
    }
}
