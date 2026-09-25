package com.lowdragmc.entitystudio.runtime.collision;

import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * What an entity carries as a body — the attachment behind {@link Body}. Made on first write only;
 * an entity nobody has touched reads the defaults without one.
 */
public final class BodyState {

    /** The entity's own switch — Unreal's {@code SetActorEnableCollision}. */
    boolean collisionEnabled = true;

    /** Whether volumes that report overlaps see this body — the Pawn capsule's {@code bGenerateOverlapEvents}. */
    boolean generateOverlapEvents = true;

    /** A profile set in Java for this one entity, or null for the usual lookup. */
    @Nullable
    String profileOverride;

    /** The channels this entity's live volumes answer — see {@link Body#volumeMask(net.minecraft.world.entity.Entity)}. */
    long volumeMask;

    /** The object types this entity's live volumes are. */
    long volumeTypeMask;

    /** Per live volume: its object type bit and the channels it answers, side by side. */
    long[] volumeTypes = new long[0];
    long[] volumeAnswers = new long[0];
    /** The live volumes themselves, in the same order — see {@link Body#liveVolumes}. */
    List<ColliderComponent> volumes = List.of();

    /** The channel registry version {@link #volumeMask} was computed against; -1 when stale. */
    int volumeMaskVersion = -1;

    /** The delegates, once anybody subscribed — see {@link Body#events}. */
    @Nullable
    BodyEvents events;
}
