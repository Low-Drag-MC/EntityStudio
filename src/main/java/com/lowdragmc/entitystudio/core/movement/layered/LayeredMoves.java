package com.lowdragmc.entitystudio.core.movement.layered;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Every kind of {@link LayeredMove} anyone has declared.
 *
 * <p>Global and append-only, like {@code MoveStateBlocks} and for the same reasons: a move kind is a
 * static fact about a feature, and registering twice under one id returns the first registration so
 * that a class initialiser running twice cannot split one feature in two.
 *
 * <p>{@link #sorted()} is the id ordering, which is what anything positional must use — see
 * {@link LayeredMoveType}.
 */
public final class LayeredMoves {

    private static final Map<String, LayeredMoveType<?>> BY_ID = new LinkedHashMap<>();
    private static List<LayeredMoveType<?>> sorted = List.of();

    private LayeredMoves() {
    }

    /**
     * <b>Registers every built-in kind, so that both ends of a connection have the same list.</b>
     *
     * <p>⚠️ Without this the wire index means different things on the two sides — and the failure is
     * silent in the worst way. Measured: a server pushing a player sent corrections carrying
     * {@code layered=1} for two seconds, and the client decoded every one of them as
     * {@code layered=0}, because the client had never <i>class-loaded</i> {@code LinearVelocityMove}
     * and so its registry was empty. {@link #byIndex} answered null, {@link LayeredMoveGroup#read}
     * took that to mean "a kind this build does not have", and dropped the move. Nothing threw; the
     * shove simply never reached the person being shoved.
     *
     * <p>Registration by class-load is what caused it, and it cannot be relied on: which classes a
     * side has touched depends on what that side has happened to <i>do</i>, and a decoder runs before
     * anything has done anything. {@code MoveStateBlocks} has the same shape and this javadoc used to
     * say it was "protected only by accident — the schema digest catches a block-count mismatch".
     * ⚠️ It was not: the digest is only written on a <i>full</i> message, so a delta decoded against a
     * short schema silently dropped a walking character's legs. It bootstraps too now.
     *
     * <p>Called from {@code EntityStudio}'s common setup, on both dists, before a packet can arrive.
     * Idempotent, so a second call — a test, a reload — costs a map probe per kind.
     */
    public static synchronized void bootstrap() {
        // Named rather than scanned: an annotation scan needs the mod list, which a pure-core class
        // cannot have, and a list somebody has to edit is a list that fails loudly when they forget
        // — LayeredMovesBootstrapTest reads the compiled classes and compares them against exactly
        // what this method touched.
        touch(LinearVelocityMove.TYPE);
        touch(MontageRootMotionMove.TYPE);
        touch(JumpImpulseMove.TYPE);
        touch(JumpToMove.TYPE);
        touch(MoveToMove.TYPE);
        touch(MoveToDynamicMove.TYPE);
        touch(RadialImpulseMove.TYPE);
        touch(LaunchMove.TYPE);
        touch(MultiJumpMove.TYPE);
        // ⚠️ ONE kind for every graph an author writes — see GraphLayeredMove's class note. A kind
        // per asset would put the library into the wire index, and the two ends deliberately hold
        // different libraries.
        touch(com.lowdragmc.entitystudio.core.movement.graph.GraphLayeredMove.TYPE);
    }

    /** Forces a type's declaring class to initialise, which is what registers it. */
    private static void touch(LayeredMoveType<?> type) {
        if (BY_ID.get(type.id()) != type) {
            throw new IllegalStateException("a layered move type was built without registering: "
                    + type.id());
        }
        bootstrapped.add(type.id());
    }

    /**
     * The ids {@link #bootstrap()} itself listed — <b>not</b> everything that happens to be
     * registered.
     *
     * <p>The distinction is the whole value of the completeness guard. Registration is a side effect
     * of class-loading, so by the time a test looks, the global registry contains whatever any other
     * test happened to touch; asking it "is this kind registered?" would answer yes for a kind
     * nobody had listed, and the guard would pass while the bug it exists for was still there.
     */
    public static synchronized java.util.Set<String> bootstrapped() {
        return java.util.Set.copyOf(bootstrapped);
    }

    private static final java.util.Set<String> bootstrapped = new java.util.LinkedHashSet<>();

    @SuppressWarnings("unchecked")
    public static synchronized <T extends LayeredMove> LayeredMoveType<T> register(
            String id, Supplier<T> factory) {
        LayeredMoveType<?> existing = BY_ID.get(id);
        if (existing != null) {
            return (LayeredMoveType<T>) existing;
        }
        LayeredMoveType<T> type = new LayeredMoveType<>(id, factory);
        BY_ID.put(id, type);
        List<LayeredMoveType<?>> rebuilt = new ArrayList<>(BY_ID.values());
        rebuilt.sort(Comparator.comparing(LayeredMoveType::id));
        sorted = List.copyOf(rebuilt);
        return type;
    }

    /** By id, the ordering anything positional uses. */
    public static synchronized List<LayeredMoveType<?>> sorted() {
        return sorted;
    }

    static synchronized int indexOf(LayeredMoveType<?> type) {
        return sorted.indexOf(type);
    }

    /**
     * The type at a wire index, or null when this installation does not have it.
     *
     * <p>⚠️ Null used to be an ordinary answer meaning "a kind from a newer build". It is now almost
     * always a <b>bug</b>: {@link #bootstrap} guarantees both ends of a connection registered the
     * same list, so an index that does not resolve means either the bootstrap did not run or
     * somebody added a kind without adding it there. {@link LayeredMoveGroup#read} says so out loud
     * rather than dropping the move quietly, which is how this cost two hours once.
     */
    public static synchronized LayeredMoveType<?> byIndex(int index) {
        List<LayeredMoveType<?>> list = sorted;
        return index >= 0 && index < list.size() ? list.get(index) : null;
    }

    /** The type with an id, or null. What a save is read with. */
    public static synchronized LayeredMoveType<?> byId(String id) {
        return BY_ID.get(id);
    }
}
