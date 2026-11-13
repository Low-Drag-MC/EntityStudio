package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.graph.GraphLayeredMove;
import java.util.*;
import java.util.function.Supplier;

/**
 * Every kind of {@link LayeredMove} anyone has declared. Global and append-only, like {@code MoveStateBlocks}: a move
 * kind is a static fact about a feature, and registering an id twice returns the first registration so a class
 * initialiser running twice cannot split one feature in two.
 *
 * <p>{@link #sorted()} is the id ordering, which anything positional must use ({@link LayeredMoveType}).
 */
public final class LayeredMoves {

    private static final Map<String, LayeredMoveType<?>> BY_ID = new LinkedHashMap<>();
    private static List<LayeredMoveType<?>> sorted = List.of();

    private LayeredMoves() {}

    /**
     * Registers every built-in kind, so both ends of a connection have the same list.
     *
     * <p>Registration is a side effect of class-loading, and which classes a side has loaded depends on what it has
     * happened to do, while a decoder runs before anything has. Without this the wire index meant different things on
     * the two sides, silently: a client that had never loaded {@code LinearVelocityMove} had an empty registry,
     * {@link #byIndex} answered null, {@link LayeredMoveGroup#read} took it for a kind this build lacks and dropped the
     * move, and a server's shove never reached the person shoved. {@code MoveStateBlocks} has the same shape and
     * bootstraps the same way.
     *
     * <p>Called from {@code EntityStudio}'s common setup, on both dists, before a packet can arrive. Idempotent.
     */
    public static synchronized void bootstrap() {
        // Named rather than scanned: an annotation scan needs the mod list, which a pure-core class cannot have, and
        // a forgotten entry fails loudly — LayeredMovesBootstrapTest compares the compiled classes against exactly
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
        // One kind for every graph an author writes (GraphLayeredMove's class note): a kind per asset would put the
        // library into the wire index, and the two ends deliberately hold different libraries.
        touch(GraphLayeredMove.TYPE);
    }

    /** Forces a type's declaring class to initialise, which is what registers it. */
    private static void touch(LayeredMoveType<?> type) {
        if (BY_ID.get(type.id()) != type) {
            throw new IllegalStateException("a layered move type was built without registering: " + type.id());
        }
        bootstrapped.add(type.id());
    }

    /**
     * The ids {@link #bootstrap()} itself listed, not everything registered. That is the completeness guard's whole
     * value: by the time a test looks, the registry holds whatever any other test class-loaded, so "is this kind
     * registered?" would pass for a kind nobody listed.
     */
    public static synchronized Set<String> bootstrapped() {
        return Set.copyOf(bootstrapped);
    }

    private static final Set<String> bootstrapped = new LinkedHashSet<>();

    @SuppressWarnings("unchecked")
    public static synchronized <T extends LayeredMove> LayeredMoveType<T> register(String id, Supplier<T> factory) {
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
     * The type at a wire index, or null when this installation does not have it — almost always a bug, since
     * {@link #bootstrap} registers the same list on both ends: either it did not run or a kind was added without being
     * listed there. {@link LayeredMoveGroup#read} logs it rather than dropping the move quietly.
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
