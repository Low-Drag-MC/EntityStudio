package com.lowdragmc.entitystudio.runtime.prefab;

import java.util.Arrays;

/**
 * <b>The components that tick, flat and in order</b> — the one thing that advances a simulation tick.
 *
 * <p>It replaced a recursive walk ({@code ESObject.tickSubtree}), and <b>not</b> because the walk was
 * expensive: a rig is nested, the walk pruned on {@code hasComponentsInSubtree}, and a 25-bone entity
 * only ever visited three or four objects. It replaced it because a walk cannot answer the question
 * this has to:
 *
 * <h2>Order is a property of the entity, not of the document</h2>
 *
 * <p>A boss's mover must run before the wings' Animation Blueprint reads it — and the wings are a
 * <i>different mount</i>, so no traversal of either tree can put the two in the right order. Whichever
 * prefab happened to be attached first would win. Unreal solves this with tick groups and
 * {@code AddPrerequisite} on a global list; this is the same idea with the dependency graph traded for
 * one integer ({@link ESComponentType#tickOrder()}), which is all the ordering this project has ever
 * needed.
 *
 * <p>So an entity's list spans every mount it carries ({@code ESEntityRuntime}), and a tree that is
 * not on an entity has its own ({@link PrefabInstance#updateTick()}). One implementation, two owners.
 *
 * <h2>What it also buys</h2>
 *
 * <ul>
 *   <li>A kind of component that declares {@link ESComponentType#neverTicks()} is <b>never in the
 *       list</b> — Unreal's {@code bCanEverTick=false}, which does not register the tick function at
 *       all ({@code UActorComponent::RegisterComponentTickFunctions}). Five of the eight types that
 *       ship here have an empty {@code updateTick}; they used to be virtual-called into every tick.
 *   <li>{@link ESComponent#setTickInterval(int)} — Unreal's {@code TickInterval}, which five hand-rolled
 *       countdowns in this codebase were each re-implementing.
 *   <li>{@link ESComponent#setTickEnabled(boolean)} — a component that has finished resolving can
 *       stand down without its owner knowing anything about it.
 * </ul>
 *
 * <h2>⚠️ The list is a snapshot, and that is safe for one specific reason</h2>
 *
 * <p>Components legitimately restructure the tree from inside their own tick — a nested prefab expands
 * during {@code PrefabInstanceComponent}'s — so the array being iterated can name a component that has
 * since been detached. It is not re-derived to cope with that, and it does not have to be: leaving a
 * tree pushes {@link ESComponent#onDisable()} through the subtree, and the flag that push maintains is
 * the same flag {@link ESComponent#pollTick()} gates on. A component that stopped running this tick is
 * skipped this tick, without anything having to notice that the list changed underneath it.
 *
 * <p>Rebuilt when the shape it was built against changes — {@link ESObject#structureEpoch()} for a
 * single tree, a rolling hash of every mount's for an entity. Which means a component that appeared
 * <i>during</i> a tick first runs on the next one. That is a real change from the walk, which would
 * have reached it in the same tick, and it is the better definition: "what ticks this tick" is decided
 * once, at the top of the tick, rather than by where in the traversal somebody added something.
 */
public final class ESTickList {

    /**
     * How long one simulation tick is, in seconds — what a component with no interval is handed.
     *
     * <p>Minecraft's tick is 1/20 s by definition. It is fixed on purpose: a solver that is replayed
     * during client prediction must step by the same amount every time or the replay diverges from
     * what it is replaying.
     */
    public static final float TICK_SECONDS = 1f / 20f;

    private static final ESComponent[] EMPTY = new ESComponent[0];

    private ESComponent[] ticking = EMPTY;
    private int count;
    /**
     * The shape this list was built against, or a value no shape produces.
     *
     * <p>Not a boolean "dirty" flag: the owner computes a number from the trees it holds and asks
     * whether it is the same one. That way nothing has to remember to invalidate — the paths that
     * change a tree already bump {@link ESObject#structureEpoch()}, and there is no second thing to
     * keep in step with the first.
     */
    private int builtEpoch = Integer.MIN_VALUE;
    /** Whether the collected orders came out non-decreasing, so the sort can be skipped. */
    private boolean sorted = true;

    /** Whether this list was built against a different shape and has to be collected again. */
    public boolean isStale(int shapeEpoch) {
        return shapeEpoch != builtEpoch;
    }

    /** How many components are in the list. Zero for an entity whose trees are all bones and meshes. */
    public int size() {
        return count;
    }

    /** The component at {@code index} in tick order — for tests, and for anything auditing the order. */
    public ESComponent get(int index) {
        if (index < 0 || index >= count) {
            throw new IndexOutOfBoundsException(index + " of " + count);
        }
        return ticking[index];
    }

    // ---- building ----

    /**
     * Starts a rebuild against {@code shapeEpoch}. Follow with {@link #add} per tree, then {@link #end}.
     *
     * <p>Three calls rather than one taking a collection, because the owners hold their trees in
     * different shapes — one holds a single root, the other a map it iterates in mount order — and
     * neither should have to allocate a list to describe that.
     */
    public void begin(int shapeEpoch) {
        builtEpoch = shapeEpoch;
        count = 0;
        sorted = true;
    }

    /**
     * Adds every ticking component of one tree, in document order.
     *
     * <p><b>Including a nested prefab's content</b>, which the boundary-respecting searches skip. A
     * nested prefab's components are entity data like any other: they are saved, they are sent, and a
     * sword that stopped ticking because it was somebody else's asset would be a sword that never
     * resolved its own nested gem.
     */
    public void add(ESObject root) {
        collect(root);
    }

    /** Finishes a rebuild: sorts by {@link ESComponentType#tickOrder()} and releases the old tail. */
    public void end() {
        // the tail beyond count still points at components from the previous build; a list that
        // shrank would otherwise hold the last one alive for as long as its owner lives
        Arrays.fill(ticking, count, ticking.length, null);
        if (!sorted && count > 1) {
            // stable, so within one order it is mount order then document order — a property of what
            // was attached and authored, never of how the sort happened to run
            Arrays.sort(ticking, 0, count, BY_ORDER);
        }
    }

    /** Empties the list — the tree it described is gone. */
    public void clear() {
        Arrays.fill(ticking, null);
        count = 0;
        builtEpoch = Integer.MIN_VALUE;
        sorted = true;
    }

    private void collect(ESObject object) {
        // a rig is mostly bones and a bone carries nothing: one boolean skips the branch, where
        // walking it costs a call and a list read per joint
        if (!object.hasComponentsInSubtree()) {
            return;
        }
        var components = object.components();
        for (int i = 0; i < components.size(); i++) {
            ESComponent component = components.get(i);
            if (component.componentType().ticks()) {
                append(component);
            }
        }
        var children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            collect(children.get(i));
        }
    }

    private void append(ESComponent component) {
        if (count == ticking.length) {
            ticking = Arrays.copyOf(ticking, Math.max(4, count * 2));
        }
        if (count > 0 && component.componentType().tickOrder()
                < ticking[count - 1].componentType().tickOrder()) {
            sorted = false;
        }
        ticking[count++] = component;
    }

    private static final java.util.Comparator<ESComponent> BY_ORDER =
            java.util.Comparator.comparingInt(component -> component.componentType().tickOrder());

    // ---- running ----

    /**
     * Advances everything in the list that is due, in order. <b>Both sides run this.</b>
     *
     * <p>Three O(1) reads decide whether a given component runs — it is active, its own tick switch is
     * on, and its interval has come round ({@link ESComponent#pollTick()}). None of them is a walk, and
     * that is deliberate: this is the per-component-per-tick cost of the whole framework.
     *
     * @return how many {@code updateTick} calls were made, for {@code StudioProfiler}. Counted and
     *         handed back rather than added to a static, because a single-player game pumps trees on
     *         two threads and a shared counter would report a number that is neither side's.
     */
    public int run() {
        ESComponent[] list = ticking;
        int ran = 0;
        for (int i = 0; i < count; i++) {
            ESComponent component = list[i];
            if (component.pollTick()) {
                // an interval means several ticks passed since this component last ran, and it is
                // told so. A component that was handed 1/20 whatever its interval would integrate a
                // sixtieth of the motion it was supposed to and nothing would say why
                component.updateTick(TICK_SECONDS * component.tickInterval());
                ran++;
            }
        }
        return ran;
    }
}
