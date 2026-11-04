package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.notify.NotifyFire;

/**
 * The Event Graph, as {@code core} is allowed to know it: something that derives parameter values
 * once per update, before the pose graph reads a single one of them.
 *
 * <p><b>Why this is an interface and not an implementation.</b> The Event Graph is a KilaGraph
 * blueprint now, and a blueprint is an LDLib2 graph model executed by KilaGraph's interpreter —
 * neither of which {@code core} may name (design doc 01 §3, enforced by
 * {@code ArchitectureGuardTest.coreLayerIsPure}). The pose graph, the parameter block and the
 * update order are all core's, so the dependency is inverted rather than the layer rule bent: core
 * declares the hole, {@code runtime/eventgraph} fills it. This is the same move doc 17 D7 made when
 * {@code ESObject} stopped extending LDLib2's {@code SceneObject}.
 *
 * <p><b>The contract is "write into the parameter block".</b> An implementation reads whatever it
 * likes — strings, item stacks, lists, the world — but what it hands the pose graph is what the
 * pose graph can read: fixed-width numbers in {@link AnimGraphInstance}'s parameter block. That
 * boundary is the ABI between the two graphs (design doc README §4.1), and it is the reason the
 * Event Graph could change execution models without the pose graph noticing.
 *
 * <p>Called from inside {@link AnimGraphInstance#update} rather than by the host, so that a value
 * the Event Graph computes is the value <i>this same update</i> reads. A host that ran it itself
 * would be one frame late on everything derived, and nothing would report it.
 */
@FunctionalInterface
public interface EventGraphRunner {

    /**
     * Derives this update's parameter values.
     *
     * @param instance the graph being updated — read and write its parameter block through
     *                 {@link AnimGraphInstance#paramIndex}, {@link AnimGraphInstance#getParam} and
     *                 {@link AnimGraphInstance#setParamRaw}
     * @param deltaSeconds time owed since this runner last ran, <b>not</b> the frame delta. Under
     *                     Update Rate Optimization ({@link AnimGraphInstance#setEventUpdateInterval})
     *                     skipped frames are accumulated into it rather than dropped, which is what
     *                     lets a damped node running at 10Hz settle on the same curve as one at
     *                     60Hz. An implementation that ignores it changes how the character feels
     *                     the moment a host turns the rate down.
     */
    void run(AnimGraphInstance instance, float deltaSeconds);

    /**
     * Whether {@link #run} may be called from a worker thread this frame.
     *
     * <p>False by default, which is the honest answer for an implementation that has not thought
     * about it: the host then keeps running it where the world is single-threaded. Saying yes is a
     * statement about {@link #run}'s whole call tree — {@link #onNotify} is never on a worker, see
     * there — so only an implementation that can <i>check</i> should. See
     * {@code EventGraphExecution}, where the check is that KilaGraph's shared prepared structure has
     * been sealed against the late growth that would otherwise race.
     *
     * <p>Asked once per instance per frame on the render thread, before anything forks.
     */
    default boolean readyForWorker() {
        return false;
    }

    /**
     * A notify with no handler of its own — a <i>named</i> notify — being delivered to the Event
     * Graph.
     *
     * <p>Unreal's second dispatch path: {@code UAnimInstance::TriggerSingleAnimNotify} looks for a
     * function called {@code AnimNotify_<Name>} and calls it ({@code AnimInstance.cpp:2071-2124}),
     * which is what an AnimBP event node compiles to. The equivalent here is an {@code On Anim
     * Notify} entry — or, for a state, the {@code On Anim Notify State Begin / Tick / End} entries —
     * so this is the second way a graph gets entered, and the reason a notify an author places on
     * a clip does anything at all.
     *
     * <p><b>On the game thread</b>, from {@link AnimGraphInstance#dispatchNotifies}, after the update
     * that found the notify has been joined — never from inside the tree walk. A handler is
     * author-written graph code that may do anything; the thread it runs on is not the graph's to
     * choose. See {@code NotifyDispatcher}.
     *
     * <p><b>Default no-op</b>, and the interface stays functional: a runner that only derives
     * variables is a complete runner.
     */
    default void onNotify(AnimGraphInstance instance, NotifyFire fire) {
    }

    /**
     * The instance is built — Unreal's {@code Blueprint Initialize Animation} ({@code AnimInstance.cpp:432}), once,
     * before its first update. Game thread.
     */
    default void initialize(AnimGraphInstance instance) {
    }

    /**
     * What owns the instance started running — Unreal's {@code Blueprint Begin Play}, from the skeletal mesh
     * component's {@code BeginPlay} ({@code SkeletalMeshComponent.cpp:1458-1470}): in a level, not in an editor's
     * preview. Game thread.
     */
    default void beginPlay(AnimGraphInstance instance) {
    }

    /**
     * Once a game tick on the game thread — what the graph listens to looked for again, so a source that arrives late
     * is heard.
     */
    default void tick(AnimGraphInstance instance) {
    }

    /** The frame's pose was evaluated — Unreal's {@code Blueprint Post Evaluate Animation} ({@code AnimInstance.cpp:1115}). Game thread. */
    default void postEvaluate(AnimGraphInstance instance) {
    }

    /**
     * Its linked layers are linked — Unreal's {@code Blueprint Linked Animation Layers Initialized}
     * ({@code AnimInstance.cpp:440-443}). Game thread.
     */
    default void linkedLayersInitialized(AnimGraphInstance instance) {
    }

    /**
     * The instance is going, or what owns it switched off: what its graph started — waits, tasks, bindings, timers —
     * let go. Game thread.
     */
    default void retire(AnimGraphInstance instance) {
    }

    /**
     * What owns the instance switched back on after {@link #retire}: its graph takes waits and bindings again — and,
     * in a level, plays again from {@link #beginPlay}, as a script component switched back on does. Game thread.
     */
    default void reopen(AnimGraphInstance instance) {
    }
}
