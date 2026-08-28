package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.state.ESStateSchema;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Every kind of {@link MoveStateBlock} anyone has declared.
 *
 * <p>Global and append-only: a block type is a static fact about a feature's shape, the same way an
 * animation variable's type is. Registering twice under one id returns the first registration
 * rather than creating a second, so a class initialiser that runs twice cannot split one feature's
 * state into two slices.
 *
 * <p>Small enough to be an array lookup at runtime, which matters because
 * {@link MoveState#block(MoveStateBlockType)} is on the per-mover per-tick path.
 */
public final class MoveStateBlocks {

    private static final Map<String, MoveStateBlockType<?>> BY_ID = new LinkedHashMap<>();
    private static final List<MoveStateBlockType<?>> BY_INDEX = new ArrayList<>();

    private static List<MoveStateBlockType<?>> sorted = List.of();
    private static int generation;

    private MoveStateBlocks() {
    }

    @SuppressWarnings("unchecked")
    public static synchronized <T extends MoveStateBlock> MoveStateBlockType<T> register(
            String id, Supplier<T> factory, ESStateSchema<T> schema) {
        MoveStateBlockType<?> existing = BY_ID.get(id);
        if (existing != null) {
            return (MoveStateBlockType<T>) existing;
        }
        MoveStateBlockType<T> type = new MoveStateBlockType<>(id, factory, schema, BY_INDEX.size());
        BY_ID.put(id, type);
        BY_INDEX.add(type);
        List<MoveStateBlockType<?>> resorted = new ArrayList<>(BY_INDEX);
        resorted.sort(Comparator.comparing(MoveStateBlockType::id));
        sorted = List.copyOf(resorted);
        generation++;
        // a mover's replicated fields include every block's, so anything holding a built schema has
        // just been told about a world with one more thing in it
        ESStateSchema.invalidate();
        return type;
    }

    /**
     * How many kinds exist. Public so a codec can walk them all — see {@link #sorted()}, which is
     * the order to walk them in.
     */
    public static int count() {
        return BY_INDEX.size();
    }

    public static MoveStateBlockType<?> byIndex(int index) {
        return BY_INDEX.get(index);
    }

    /**
     * Every block type, ordered by id.
     *
     * <p><b>Registration order is not portable and this is.</b> Two installations with the same mods
     * can load them in different orders, so anything that addresses blocks by position — which is
     * what {@link MoveState#schema()} does, to get a mask bit per field rather than an id string per
     * block — has to agree on the ordering some other way. Sorting by id is that way.
     */
    public static synchronized List<MoveStateBlockType<?>> sorted() {
        return sorted;
    }

    /**
     * Bumped by every registration.
     *
     * <p>{@link MoveState#schema()} is built from {@link #sorted()} and caches it; a block whose
     * class is loaded late — a mode that only registers when it first runs — would otherwise leave
     * that cache describing a world that no longer exists. Comparing the generation is what makes
     * the schema rebuild instead.
     */
    public static synchronized int generation() {
        return generation;
    }

    /**
     * <b>Registers every built-in block type, on both dists, before a packet can arrive.</b>
     *
     * <p>⚠️ <b>The bug this exists for is only visible with two clients.</b> A block registers as a
     * side effect of its declaring class being loaded — {@code CharacterMoveBlock.TYPE} is touched
     * the first time a {@code WalkingMode} runs. {@link MoveState#schema()} is built from
     * {@link #sorted()}, so a copy that has not run a mode yet has a <b>shorter schema</b> than one
     * that has, and the field indices of everything after the missing block do not line up.
     *
     * <p>A watcher is exactly that copy: it never runs a mode, it is told the answer. So the state
     * message describing a walking character arrived with the block's bits set and was decoded
     * against a schema that had no room for them. The block was never allocated,
     * {@code isGrounded()} answered false for ever, and every animation blueprint reading
     * {@code Grounded} put a walking body into its in-air state — <b>a model that drifts without
     * animating</b>. Nothing threw and nothing was logged: the shape digest that would have caught
     * it is only written on a <i>full</i> message, and a delta carries no shape at all.
     *
     * <p>{@code LayeredMoves} had the same shape and was fixed the same way; its javadoc said this
     * class "has the same shape and is protected only by accident — the schema digest catches a
     * block-count mismatch". That was the accident, and this is it not being one.
     *
     * <p>Called from {@code EntityStudio}'s common setup. Idempotent, so a second call — a test, a
     * reload — costs a map probe per kind.
     */
    public static synchronized void bootstrap() {
        // Named rather than scanned, for the reason LayeredMoves.bootstrap gives: a pure-core class
        // cannot have the mod list, and a hand-written list is checked by
        // MoveStateBlocksBootstrapTest against the compiled classes.
        touch(CharacterMoveBlock.TYPE);
    }

    /** Forces a type's declaring class to initialise, which is what registers it. */
    private static void touch(MoveStateBlockType<?> type) {
        if (BY_ID.get(type.id()) != type) {
            throw new IllegalStateException("a move state block was built without registering: "
                    + type.id());
        }
        bootstrapped.add(type.id());
    }

    /** The ids {@link #bootstrap()} touched — what its test compares against the compiled classes. */
    public static synchronized java.util.Set<String> bootstrapped() {
        return java.util.Set.copyOf(bootstrapped);
    }

    private static final java.util.Set<String> bootstrapped = new java.util.LinkedHashSet<>();
}
