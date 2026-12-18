package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * What an author sets on an Inertialization node besides its default blend profile and its two filters — Unreal's
 * {@code FAnimNode_Inertialization} ({@code AnimNode_Inertialization.h:315–348}) under Unreal's names.
 *
 * <p>Not here: {@code bForwardRequestsThroughSkippedCachedPoseNodes}, because requests here always reach every node
 * downstream of a cache ({@code BlendRequestRouting}), and {@code Tag}, because nothing here sends tagged requests yet.
 */
public final class InertializationSettings {

    /** Unreal's {@code bResetOnBecomingRelevant}: a node that comes back after missing updates drops its blend. */
    @Configurable(
            name = "es.inertialization.reset_on_becoming_relevant",
            tips = "es.inertialization.reset_on_becoming_relevant.tips")
    public boolean resetOnBecomingRelevant = false;
}
