package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;

import java.util.function.Consumer;

/**
 * One node of a compiled animation graph. The compiled form is an immutable object graph
 * (children referenced directly — the pose flow is a tree thanks to single-connection pose
 * pins); all mutable per-instance state lives in {@link AnimGraphInstance} indexed by
 * {@link #stateSlot}.
 *
 * <p>Three phases (design doc 06 §4):
 * <ul>
 *   <li>{@code reset}/{@link #initializeSubtree}: instance creation and state re-entry —
 *       playheads back to start, cursors invalidated.</li>
 *   <li>{@link #updateNode}: top-down weight and time propagation. Branches below the
 *       {@link #RELEVANCY_EPS} weight are skipped entirely — their time freezes. Value pins
 *       are evaluated here.</li>
 *   <li>{@link #evaluate}: bottom-up pose production; only pulls branches that were active
 *       in update.</li>
 * </ul>
 */
public abstract class AnimNode {

    /** Branches with less update weight than this are pruned: not updated, time frozen. */
    public static final float RELEVANCY_EPS = 1e-4f;

    /**
     * Unreal's {@code ZERO_ANIMWEIGHT_THRESH}: the weight under which a node's own input is not there — what the nodes
     * ported from Unreal test their local weights against ({@link BlendListNode}, {@link BlendNode}).
     */
    public static final float ZERO_ANIMWEIGHT_THRESH = 1e-5f;

    /** Index into the instance's node-state array, or {@code -1} for stateless nodes. */
    protected final int stateSlot;
    /**
     * Slot in the instance's debug-weight array, or {@code -1} when this node carries no tooling
     * identity (built in Java rather than compiled from an editor graph). Every compile assigns one;
     * whether anything is <i>recorded</i> into it is the instance's ({@link AnimGraphInstance#acquireDebug}).
     */
    private int debugSlot = -1;

    protected AnimNode(int stateSlot) {
        this.stateSlot = stateSlot;
    }

    /** Compile-time only: binds this node to a debug-weight slot (see {@link #debugSlot}). */
    public void assignDebugSlot(int debugSlot) {
        this.debugSlot = debugSlot;
    }

    public int debugSlot() {
        return debugSlot;
    }

    /**
     * This node's index into the instance's node-state array, or {@code -1} when it keeps none.
     *
     * <p>Exposed so an assembler can check that no two nodes were handed the same one — see
     * {@code AnimGraphBuilder.build()}. Sharing a slot is silent at run time: two players advance
     * one playhead, and the pose is merely wrong.
     */
    public int stateSlot() {
        return stateSlot;
    }

    /** Creates this node's mutable per-instance state, or {@code null} for stateless nodes. */
    protected Object createState(AnimGraphBinding binding) {
        return null;
    }

    /** Resets this node's own state to initial values (non-recursive; see {@link #initializeSubtree}). */
    protected void reset(AnimGraphInstance instance) {
    }

    /** Visits direct children (for a state machine: every state's pose root). */
    protected void visitChildren(Consumer<AnimNode> visitor) {
    }

    /**
     * The single choke point every parent calls — records this node's update weight for the
     * data-flow overlay (the editor's preview, the debugger), then runs the node. The instance is
     * asked first: every compiled node has a slot now, and an instance nobody is debugging answers
     * with one field read, so a graph in the game pays nothing measurable for it.
     */
    public final void update(AnimGraphInstance instance, float weight, float dt) {
        if (instance.isDebugEnabled()) {
            instance.recordDebugWeight(debugSlot, stateSlot, weight);
        }
        updateNode(instance, weight, dt);
    }

    protected abstract void updateNode(AnimGraphInstance instance, float weight, float dt);

    public abstract void evaluate(AnimGraphInstance instance, LocalPose out);

    /** Pre-order visit of this node and everything below it (compiler/tooling traversal). */
    public final void visitSubtree(Consumer<AnimNode> visitor) {
        visitor.accept(this);
        visitChildren(child -> child.visitSubtree(visitor));
    }

    /** Recursively resets this node and everything below it (instance creation, state re-entry). */
    public final void initializeSubtree(AnimGraphInstance instance) {
        reset(instance);
        visitChildren(child -> child.initializeSubtree(instance));
    }

    /** Recursively allocates per-instance state objects; called once per instance before first reset. */
    public final void allocateStates(AnimGraphInstance instance, AnimGraphBinding binding) {
        if (stateSlot >= 0) {
            instance.setNodeState(stateSlot, createState(binding));
        }
        visitChildren(child -> child.allocateStates(instance, binding));
    }

    protected static boolean relevant(float weight) {
        return weight >= RELEVANCY_EPS;
    }

    protected static float clamp01(float v) {
        return v < 0f ? 0f : Math.min(v, 1f);
    }

    /**
     * An alpha clamped to {@code [0, 1]} as Unreal's {@code FMath::Clamp} clamps it — <b>NaN to 1</b>, where
     * {@link #clamp01} lets NaN through ({@code Max(Min(X, 1), 0)}, {@code GenericPlatformMath.h:966-970}). An alpha pin
     * that divides by zero then means the whole of what the alpha drives, as it does there, rather than a value every
     * relevance test reads as nothing.
     */
    protected static float clampAlpha(float v) {
        return v < 0f ? 0f : v < 1f ? v : 1f;
    }
}
