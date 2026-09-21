package com.lowdragmc.entitystudio.core.animgraph;

import org.jetbrains.annotations.Nullable;

/**
 * Where a component's Animation Blueprint comes from — <b>an asset an author saved, or Java code</b>.
 *
 * <p>A blueprint is a pose graph plus an Event Graph, and this hands over both. Everything after
 * that is identical, so nothing downstream can tell the two apart — a Java blueprint is a second
 * front-end, not a second runtime.
 *
 * <p>Unreal branches in the same place: {@code FAnimInstanceProxy::Initialize} takes
 * {@code GetCustomRootNode()} when there is no generated Animation Blueprint class
 * ({@code AnimInstanceProxy.h:630}, used by the IK Rig, IK Retarget and Physics Control editors).
 */
public interface AnimBlueprintSource {

    /**
     * The pose graph.
     *
     * @param debugInfo per-node weight slots for the blueprint editor's overlay; a Java source has
     *                  no editor nodes and ignores it
     * @param rootMotionOverride the viewport's "Process Root Motion" toggle, or null.
     *                  ⚠️ Honouring it is not optional — the host decides whether the binding may
     *                  be <i>shared</i> from whether an override is in play, so ignoring it hands a
     *                  crowd a graph in the wrong mode.
     * @return the compiled graph, or {@code null} to keep the last good instance running. A source
     *         that returns null must log its own reason; the host has nothing to add.
     */
    @Nullable
    CompiledAnimGraph compile(boolean debugInfo, @Nullable RootMotionMode rootMotionOverride);

    /**
     * A fresh Event Graph runner for one entity, or {@code null} when this blueprint derives no
     * variables of its own.
     *
     * <p><b>Per instance, not per graph.</b> A runner holds this entity's cross-frame state — a
     * damped value, a Previous Value node — so handing the same one to two entities makes them
     * share it. The compiled graph above is the opposite: immutable, and shared by the crowd.
     */
    @Nullable
    default EventGraphRunner newEventRunner(CompiledAnimGraph graph) {
        return null;
    }
}
