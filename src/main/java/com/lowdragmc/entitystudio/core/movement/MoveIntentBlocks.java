package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.turn.TurnOverrideIntentBlock;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.warp.MotionWarpingIntentBlock;
import java.util.*;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Every kind of {@link MoveIntentBlock} anyone has declared.
 *
 * <p>Global and append-only: a block type is a static fact about a feature's shape. Registering twice under one id
 * returns the first registration, so a class initialiser that runs twice cannot split one feature's request into two
 * slices. An array lookup at runtime, since {@link MoveIntent#block(MoveIntentBlockType)} is on the per-driven-mover
 * per-tick path and is walked again for every tick a rollback replays.
 */
public final class MoveIntentBlocks {

    private static final Map<String, MoveIntentBlockType<?>> BY_ID = new LinkedHashMap<>();
    private static final List<MoveIntentBlockType<?>> BY_INDEX = new ArrayList<>();
    private static final Set<String> bootstrapped = new LinkedHashSet<>();

    private static List<MoveIntentBlockType<?>> sorted = List.of();
    private static int generation;

    private MoveIntentBlocks() {}

    @SuppressWarnings("unchecked")
    public static synchronized <T extends MoveIntentBlock> MoveIntentBlockType<T> register(
            String id, Supplier<T> factory, ESStateSchema<T> schema) {
        MoveIntentBlockType<?> existing = BY_ID.get(id);
        if (existing != null) {
            return (MoveIntentBlockType<T>) existing;
        }
        MoveIntentBlockType<T> type = new MoveIntentBlockType<>(id, factory, schema, BY_INDEX.size());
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
     * Makes {@code target} carry exactly what {@code source} carries, reusing the block objects it already has.
     *
     * <p>One implementation for {@link MoveIntent#copyFrom}, {@link MoveInput#copyFrom} and
     * {@link MoveInput#copyIntentBlocksFrom}, which each had their own copy of this loop and one got it subtly wrong.
     * All have to grow before indexing and empty a slot the source does not carry; the second matters: a block left
     * standing is a button pressed once and held for ever on the machine that saw the press, which reads as a network
     * fault and is not one.
     *
     * <p>Allocates only for a newly occupied slot; the steady state (the same feature asking every tick) copies field
     * by field into blocks already there.
     *
     * @return the array to keep, which is {@code target} unless it had to grow
     */
    static MoveIntentBlock[] mirror(MoveIntentBlock[] target, MoveIntentBlock[] source) {
        MoveIntentBlock[] into = target.length < source.length ? Arrays.copyOf(target, source.length) : target;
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

    /** The kind registered under {@code id}, or null. */
    @Nullable
    public static synchronized MoveIntentBlockType<?> byId(String id) {
        return BY_ID.get(id);
    }

    /**
     * The field {@code "es:character/jump"} names, or null — how a saved graph refers to one from outside
     * its block ({@link MoveIntentBlockType#fieldsNamed}).
     */
    @Nullable
    public static MoveInputField field(String qualifiedId) {
        int slash = qualifiedId.lastIndexOf('/');
        MoveIntentBlockType<?> type = slash <= 0 ? null : byId(qualifiedId.substring(0, slash));
        return type == null ? null : type.field(qualifiedId.substring(slash + 1));
    }

    /**
     * Every block type, ordered by id. Registration order is not portable and this is: two installations with the
     * same mods can load them in different orders, so anything addressing blocks by position — as
     * {@link MoveIntent#schema()} does, for a mask bit per field rather than an id string per block — uses this.
     */
    public static synchronized List<MoveIntentBlockType<?>> sorted() {
        return sorted;
    }

    /** Every kind a graph is offered — one that declared fields ({@link MoveIntentBlockType#authorable()}), by id. */
    public static synchronized List<MoveIntentBlockType<?>> authorable() {
        List<MoveIntentBlockType<?>> offered = new ArrayList<>();
        for (MoveIntentBlockType<?> type : sorted) {
            if (type.authorable()) {
                offered.add(type);
            }
        }
        return offered;
    }

    /**
     * Bumped by every registration, so a cached schema can notice it describes a world that no
     * longer exists — see {@link MoveIntent#schema()}.
     */
    public static synchronized int generation() {
        return generation;
    }

    /**
     * Registers every built-in block type, on both dists, before a packet can arrive.
     *
     * <p>A block registers when its declaring class loads, so a copy of the game that has not touched that class
     * builds a shorter schema, and the field indices of everything after the missing block do not line up — the bug
     * {@link MoveStateBlocks#bootstrap()} fixed on the state side, fixed here before it happens. The exposure is worse
     * here: a request is decoded by the server, which never runs a producer and has no reason to have touched a block's
     * class at all.
     *
     * <p>Called from {@code EntityStudio}'s common setup. Idempotent, so a second call (a test, a reload) costs a map
     * probe per kind.
     */
    public static synchronized void bootstrap() {
        // Named rather than scanned: a pure-core class cannot have the mod list. MoveIntentBlocksBootstrapTest
        // checks the hand-written list against the compiled classes.
        touch(CharacterIntentBlock.TYPE);
        touch(MontageMoveIntentBlock.TYPE);
        touch(MotionWarpingIntentBlock.TYPE);
        touch(TurnOverrideIntentBlock.TYPE);
    }

    /** Forces a type's declaring class to initialise, which is what registers it. */
    private static void touch(MoveIntentBlockType<?> type) {
        if (BY_ID.get(type.id()) != type) {
            throw new IllegalStateException("a move intent block was built without registering: " + type.id());
        }
        bootstrapped.add(type.id());
    }

    /** The ids {@link #bootstrap()} touched — what its test compares against the compiled classes. */
    public static synchronized Set<String> bootstrapped() {
        return Set.copyOf(bootstrapped);
    }
}
