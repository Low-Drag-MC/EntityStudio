package com.lowdragmc.entitystudio.runtime.prefab;

import java.util.Arrays;
import java.util.Comparator;

/**
 * <b>The components that take part in one update pass, flat and in order.</b>
 *
 * <p>There are two passes because Minecraft has two clocks. Unreal has one — its
 * {@code UActorComponent::TickComponent(float DeltaTime, …)} <i>is</i> the frame — so one list is all
 * it needs. Minecraft simulates at a fixed 20 Hz and draws as fast as it can, so
 * {@link Phase#TICK} and {@link Phase#FRAME} are different questions with different answers, and this
 * is one implementation answering both. Every owner holds one of each.
 *
 * <p>It replaced a recursive walk, and <b>not</b> because the walk was expensive: a rig is nested, the
 * walk pruned on {@code hasComponentsInSubtree}, and a 25-bone entity only ever visited three or four
 * objects. It replaced it because a walk cannot answer the question this has to:
 *
 * <h2>Order is a property of the entity, not of the document</h2>
 *
 * <p>A boss's mover must run before the wings' Animation Blueprint reads it — and the wings are a
 * <i>different mount</i>, so no traversal of either tree can put the two in the right order. Whichever
 * prefab happened to be attached first would win. Unreal solves this with tick groups and
 * {@code AddPrerequisite} on a global list; this is the same idea with the dependency graph traded for
 * one integer per phase ({@link ESComponentType#tickOrder()}, {@link ESComponentType#frameOrder()}),
 * which is all the ordering this project has ever needed.
 *
 * <p>So an entity's lists span every mount it carries ({@code ESEntityRuntime}), and a tree that is
 * not on an entity has its own ({@link PrefabInstance}). One implementation, two phases, two owners.
 *
 * <h2>What it also buys</h2>
 *
 * <ul>
 *   <li>A component whose class does not override the pass's hook is <b>never in the list</b> —
 *       Unreal's {@code bCanEverTick=false}, which does not register the tick function at all
 *       ({@code UActorComponent::RegisterComponentTickFunctions}). Ours is not declared but derived,
 *       so it cannot disagree with the class: {@link ESComponent#participatesInTick()}.
 *   <li>{@link ESComponent#setTickInterval(int)} — Unreal's {@code TickInterval}, which five
 *       hand-rolled countdowns in this codebase were each re-implementing.
 *   <li>{@link ESComponent#setTickEnabled(boolean)} / {@link ESComponent#setFrameEnabled(boolean)} —
 *       a component that has finished resolving can stand down without its owner knowing anything
 *       about it, and without leaving the list.
 * </ul>
 *
 * <h2>⚠️ The list is a snapshot, and that is safe for one specific reason</h2>
 *
 * <p>Components legitimately restructure the tree from inside their own update — a nested prefab
 * expands during {@code PrefabInstanceComponent}'s — so the array being iterated can name a component
 * that has since been detached. It is not re-derived to cope with that, and it does not have to be:
 * leaving a tree pushes {@link ESComponent#onDisable()} through the subtree, and the flag that push
 * maintains is the same flag the poll gates on. A component that stopped running this pass is skipped
 * this pass, without anything having to notice that the list changed underneath it.
 *
 * <p>Rebuilt when the shape it was built against changes — {@link ESObject#structureEpoch()} for a
 * single tree, a rolling hash of every mount's for an entity. Which means a component that appeared
 * <i>during</i> a pass first runs on the next one. That is a real change from the walk, which would
 * have reached it in the same pass, and it is the better definition: "what runs now" is decided once,
 * at the top, rather than by where in the traversal somebody added something.
 */
public final class ESUpdateList {

    /** Which of the two clocks a list belongs to. */
    public enum Phase {
        /** The simulation, fixed 20 Hz, both sides. */
        TICK,
        /** The display, variable rate, client only. */
        FRAME
    }

    /**
     * How long one simulation tick is, in seconds — what a component with no interval is handed.
     *
     * <p>Minecraft's tick is 1/20 s by definition. It is fixed on purpose: a solver that is replayed
     * during client prediction must step by the same amount every time or the replay diverges from
     * what it is replaying.
     */
    public static final float TICK_SECONDS = 1f / 20f;

    private static final ESComponent[] EMPTY = new ESComponent[0];

    private final Phase phase;
    private final Comparator<ESComponent> byOrder;

    private ESComponent[] list = EMPTY;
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

    public ESUpdateList(Phase phase) {
        this.phase = phase;
        this.byOrder = phase == Phase.TICK
                ? Comparator.comparingInt(component -> component.componentType().tickOrder())
                : Comparator.comparingInt(component -> component.componentType().frameOrder());
    }

    public Phase phase() {
        return phase;
    }

    /** Whether this list was built against a different shape and has to be collected again. */
    public boolean isStale(int shapeEpoch) {
        return shapeEpoch != builtEpoch;
    }

    /** How many components are in the list. Zero for an entity whose trees are all bones and meshes. */
    public int size() {
        return count;
    }

    /** The component at {@code index} in order — for tests, and for anything auditing the order. */
    public ESComponent get(int index) {
        if (index < 0 || index >= count) {
            throw new IndexOutOfBoundsException(index + " of " + count);
        }
        return list[index];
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
     * Adds every component of one tree that takes part in this phase, in document order.
     *
     * <p><b>Including a nested prefab's content</b>, which the boundary-respecting searches skip. A
     * nested prefab's components are entity data like any other: they are saved, they are sent, and a
     * sword that stopped ticking because it was somebody else's asset would be a sword that never
     * resolved its own nested gem.
     */
    public void add(ESObject root) {
        collect(root);
    }

    /** Finishes a rebuild: sorts by this phase's order and releases the old tail. */
    public void end() {
        // the tail beyond count still points at components from the previous build; a list that
        // shrank would otherwise hold the last one alive for as long as its owner lives
        Arrays.fill(list, count, list.length, null);
        if (!sorted && count > 1) {
            // stable, so within one order it is mount order then document order — a property of what
            // was attached and authored, never of how the sort happened to run
            Arrays.sort(list, 0, count, byOrder);
        }
    }

    /** Empties the list — the tree it described is gone. */
    public void clear() {
        Arrays.fill(list, null);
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
            if (phase == Phase.TICK ? component.participatesInTick() : component.participatesInFrame()) {
                append(component);
            }
        }
        var children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            collect(children.get(i));
        }
    }

    private void append(ESComponent component) {
        if (count == list.length) {
            list = Arrays.copyOf(list, Math.max(4, count * 2));
        }
        if (count > 0 && orderOf(component) < orderOf(list[count - 1])) {
            sorted = false;
        }
        list[count++] = component;
    }

    private int orderOf(ESComponent component) {
        return phase == Phase.TICK
                ? component.componentType().tickOrder()
                : component.componentType().frameOrder();
    }

    // ---- running ----

    /**
     * Advances everything in the list that is due, in tick order. <b>Both sides run this.</b>
     *
     * <p>A handful of O(1) reads decide whether a given component runs — it is active, its own switch
     * is on, and its interval has come round. None of them is a walk, and that is deliberate: this is
     * the per-component-per-pass cost of the whole framework.
     *
     * <p>⚠️ Two methods rather than one taking the phase, because a list built for one pass holds the
     * wrong components for the other and would run them perfectly happily. The check costs a branch
     * per pass and turns "the frame components all ticked" into a throw.
     *
     * @return how many update calls were made, for {@code StudioProfiler}. Counted and handed back
     *         rather than added to a static, because a single-player game pumps trees on two threads
     *         and a shared counter would report a number that is neither side's.
     */
    public int runTick() {
        require(Phase.TICK);
        ESComponent[] components = list;
        int ran = 0;
        for (int i = 0; i < count; i++) {
            ESComponent component = components[i];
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

    /**
     * Advances everything in the list, in frame order. <b>Client only.</b>
     *
     * @param deltaSeconds real time since the previous frame
     * @param ownerSeen    whether whatever owns these trees was drawn recently — see
     *                     {@link ESComponentType.FrameVisibility}
     */
    public int runFrame(float deltaSeconds, boolean ownerSeen) {
        return runFrame(deltaSeconds, ownerSeen, null);
    }

    /**
     * @param workers where to put the components that also have a worker half
     *                ({@link ESComponent#evaluateFrame()}), so the driver can run them all at once
     *                on several threads. <b>Null runs each one inline, immediately</b> — which is the
     *                serial path, and is what the renderer's catch-up and every test take
     */
    public int runFrame(float deltaSeconds, boolean ownerSeen,
                        @org.jetbrains.annotations.Nullable java.util.List<ESComponent> workers) {
        require(Phase.FRAME);
        ESComponent[] components = list;
        int ran = 0;
        for (int i = 0; i < count; i++) {
            ESComponent component = components[i];
            if (component.pollFrame(ownerSeen)) {
                component.updateFrame(deltaSeconds);
                ran++;
                if (component.participatesInParallelFrame()) {
                    // the class declared a worker half; the instance decides whether it uses one
                    if (workers == null || !component.isParallelFrameEnabled()) {
                        component.evaluateFrame();
                    } else {
                        workers.add(component);
                    }
                }
            }
        }
        return ran;
    }

    /**
     * The end of the frame: every component with an {@link ESComponent#afterFrame} half, in list
     * order, <b>after the driver has joined every worker half</b>.
     *
     * <p>Not gated on {@link ESComponent#pollFrame}: a component that overrides this is called
     * every frame and decides for itself whether its {@code updateFrame} ran — the answer is a flag
     * it already holds, where re-asking the visibility question here could answer differently from
     * the answer given at the top of the same frame.
     */
    public int runAfterFrame(float deltaSeconds) {
        require(Phase.FRAME);
        ESComponent[] components = list;
        int ran = 0;
        for (int i = 0; i < count; i++) {
            ESComponent component = components[i];
            if (component.participatesInAfterFrame()) {
                component.afterFrame(deltaSeconds);
                ran++;
            }
        }
        return ran;
    }

    private void require(Phase expected) {
        if (phase != expected) {
            throw new IllegalStateException("this list holds the " + phase + " components of its trees, "
                    + "and was asked to run the " + expected + " pass over them");
        }
    }

}
