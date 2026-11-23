package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBuilder;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.function.Consumer;

/**
 * One node of a compiled animation graph. The compiled form is immutable, children referenced directly (pose pins
 * take one connection, so the pose flow is a tree); all mutable per-instance state lives in
 * {@link AnimGraphInstance}, indexed by {@link #stateSlot}.
 *
 * <p>Three phases (design doc 06 §4):
 * <ul>
 *   <li>{@code reset}/{@link #initializeSubtree}: instance creation and state re-entry — playheads back to start,
 *       cursors invalidated.</li>
 *   <li>{@link #updateNode}: top-down weight and time propagation. Branches below {@link #RELEVANCY_EPS} are
 *       skipped entirely, so their time freezes. Value pins are evaluated here.</li>
 *   <li>{@link #evaluate}: bottom-up pose production; pulls only the branches that were active in update.</li>
 * </ul>
 */
public abstract class AnimNode {

    /** Branches with less update weight than this are pruned: not updated, time frozen. */
    public static final float RELEVANCY_EPS = 1e-4f;

    /**
     * Unreal's {@code ZERO_ANIMWEIGHT_THRESH}: the weight under which a node's own input is not there, which the nodes
     * ported from Unreal test their local weights against ({@link BlendListNode}, {@link BlendNode}).
     */
    public static final float ZERO_ANIMWEIGHT_THRESH = 1e-5f;

    /**
     * Index into the instance's node-state array, or {@code -1} for stateless nodes. Set once: at construction, or by
     * {@code AnimGraphBuilder.build()} for a node made with {@code AnimGraphBuilder.AUTO}.
     */
    protected int stateSlot;
    /**
     * Slot in the instance's debug-weight array, or {@code -1} for a node built in Java rather than compiled from an
     * editor graph. Every compile assigns one; whether anything is recorded into it is the instance's choice
     * ({@link AnimGraphInstance#acquireDebug}).
     */
    private int debugSlot = -1;

    protected AnimNode(int stateSlot) {
        this.stateSlot = stateSlot;
    }

    /** Assembly-time only: gives a node made with {@code AnimGraphBuilder.AUTO} the slot the builder issued. */
    public void assignStateSlot(int slot) {
        if (stateSlot != AnimGraphBuilder.AUTO) {
            throw new IllegalStateException(getClass().getSimpleName() + " already has state slot " + stateSlot);
        }
        stateSlot = slot;
    }

    /** Compile-time only: binds this node to a debug-weight slot (see {@link #debugSlot}). */
    public void assignDebugSlot(int debugSlot) {
        this.debugSlot = debugSlot;
    }

    public int debugSlot() {
        return debugSlot;
    }

    /**
     * This node's index into the instance's node-state array, or {@code -1} when it keeps none. Exposed so an
     * assembler can check no two nodes share one ({@code AnimGraphBuilder.build()}): at run time sharing is silent —
     * two players advance one playhead and the pose is merely wrong.
     */
    public int stateSlot() {
        return stateSlot;
    }

    /** Creates this node's mutable per-instance state, or {@code null} for stateless nodes. */
    protected Object createState(AnimGraphBinding binding) {
        return null;
    }

    /** Resets this node's own state to initial values (non-recursive; see {@link #initializeSubtree}). */
    protected void reset(AnimGraphInstance instance) {}

    /** Visits direct children (for a state machine: every state's pose root). */
    protected void visitChildren(Consumer<AnimNode> visitor) {}

    /**
     * What every parent calls: records this node's update weight for the data-flow overlay (the editor's preview, the
     * debugger), then runs the node. An instance nobody is debugging answers with one field read, so a graph in the
     * game pays nothing measurable for it.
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
     * An alpha clamped to {@code [0, 1]} as Unreal's {@code FMath::Clamp} ({@code Max(Min(X, 1), 0)}) clamps it: NaN
     * to 1, where {@link #clamp01} lets NaN through. An alpha pin that divides by zero then means the whole of what the
     * alpha drives, as it does there, rather than a value every relevance test reads as nothing.
     */
    protected static float clampAlpha(float v) {
        return v < 0f ? 0f : v < 1f ? v : 1f;
    }
}
