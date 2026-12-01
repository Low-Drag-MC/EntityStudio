package com.lowdragmc.entitystudio.core.animgraph;

import org.jetbrains.annotations.Nullable;

/**
 * Where a component's Animation Blueprint comes from: an asset an author saved, or Java code. Either hands over a pose
 * graph and an Event Graph, and nothing downstream can tell the two apart — a Java blueprint is a second front-end,
 * not a second runtime.
 *
 * <p>Unreal branches in the same place: {@code FAnimInstanceProxy::Initialize} takes {@code GetCustomRootNode()} when
 * there is no generated Animation Blueprint class (the IK Rig, IK Retarget and Physics Control editors use that).
 */
public interface AnimBlueprintSource {

    /**
     * The pose graph.
     *
     * @param rootMotionOverride a mode to build the graph in instead of its own, or null. The host passes null: a
     *                           preview playing in place holds its roots on the instance
     *                           ({@link AnimGraphInstance#setRootsHeldInPlace}) and leaves the mode alone. Honour a
     *                           mode when one is given.
     * @return the compiled graph, or {@code null} to keep the last good instance running. A source that returns null
     *         must log its own reason; the host has nothing to add.
     */
    @Nullable
    CompiledAnimGraph compile(@Nullable RootMotionMode rootMotionOverride);

    /**
     * A fresh Event Graph runner for one entity, or {@code null} when this blueprint derives no variables of its own.
     *
     * <p>Per instance, not per graph: a runner holds this entity's cross-frame state (a damped value, a Previous Value
     * node), so two entities handed one would share it. The compiled graph is the opposite: immutable, shared by the
     * crowd.
     */
    @Nullable
    default EventGraphRunner newEventRunner(CompiledAnimGraph graph) {
        return null;
    }
}
