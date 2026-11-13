package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.*;
import java.util.function.Supplier;

/**
 * Every kind of {@link MoveStateBlock} anyone has declared.
 *
 * <p>Global and append-only: a block type is a static fact about a feature's shape. Registering twice under one id
 * returns the first registration, so a class initialiser that runs twice cannot split one feature's state into two
 * slices. An array lookup at runtime, since {@link MoveState#block(MoveStateBlockType)} is on the per-mover per-tick
 * path.
 */
public final class MoveStateBlocks {

    private static final Map<String, MoveStateBlockType<?>> BY_ID = new LinkedHashMap<>();
    private static final List<MoveStateBlockType<?>> BY_INDEX = new ArrayList<>();

    private static List<MoveStateBlockType<?>> sorted = List.of();
    private static int generation;

    private MoveStateBlocks() {}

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

    /** How many kinds exist. Public so a codec can walk them all — {@link #sorted()} is the order. */
    public static int count() {
        return BY_INDEX.size();
    }

    public static MoveStateBlockType<?> byIndex(int index) {
        return BY_INDEX.get(index);
    }

    /**
     * Every block type, ordered by id. Registration order is not portable and this is: two installations with the
     * same mods can load them in different orders, so anything addressing blocks by position — as
     * {@link MoveState#schema()} does, for a mask bit per field rather than an id string per block — uses this.
     */
    public static synchronized List<MoveStateBlockType<?>> sorted() {
        return sorted;
    }

    /**
     * Bumped by every registration. {@link MoveState#schema()} is built from {@link #sorted()} and cached; a block
     * whose class loads late (a mode that registers when it first runs) would leave that cache describing a world that
     * no longer exists, and comparing the generation makes the schema rebuild instead.
     */
    public static synchronized int generation() {
        return generation;
    }

    /**
     * Registers every built-in block type, on both dists, before a packet can arrive.
     *
     * <p>A block registers when its declaring class loads ({@code CharacterMoveBlock.TYPE} the first time a
     * {@code WalkingMode} runs), and {@link MoveState#schema()} is built from {@link #sorted()}, so a copy that has
     * not run a mode has a shorter schema and the field indices after the missing block do not line up. A watcher is
     * that copy: it never runs a mode. A walking character's state arrived with the block's bits set and was decoded
     * against a schema with no room for them; {@code isGrounded()} answered false for ever and every animation
     * blueprint put a walking body in its in-air state. Visible only with two clients, and nothing threw or logged:
     * the shape digest is only written on a full message, and a delta carries no shape.
     *
     * <p>Called from {@code EntityStudio}'s common setup. Idempotent, so a second call (a test, a reload) costs a map
     * probe per kind.
     */
    public static synchronized void bootstrap() {
        // Named rather than scanned: a pure-core class cannot have the mod list. MoveStateBlocksBootstrapTest checks
        // the hand-written list against the compiled classes.
        touch(CharacterMoveBlock.TYPE);
    }

    /** Forces a type's declaring class to initialise, which is what registers it. */
    private static void touch(MoveStateBlockType<?> type) {
        if (BY_ID.get(type.id()) != type) {
            throw new IllegalStateException("a move state block was built without registering: " + type.id());
        }
        bootstrapped.add(type.id());
    }

    /** The ids {@link #bootstrap()} touched — what its test compares against the compiled classes. */
    public static synchronized Set<String> bootstrapped() {
        return Set.copyOf(bootstrapped);
    }

    private static final Set<String> bootstrapped = new LinkedHashSet<>();
}
