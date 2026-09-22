package com.lowdragmc.entitystudio.core.movement;

/**
 * <b>Something a mover is standing on and moves with</b> — Unreal's movement base, as the few
 * numbers the simulation needs from it.
 *
 * <p>An interface rather than an entity because {@code core.movement} does not know what a
 * Minecraft entity is, and because the simulation only ever asks a base four questions: where is
 * it, which way is it facing, is it still there, and what do I call it on the wire.
 *
 * <h2>⚠️ A yaw, not a full rotation, and that is a deliberate narrowing of Unreal's</h2>
 *
 * <p>{@code FMoverDefaultSyncState} captures a {@code FQuat} because a base there is a
 * {@code UPrimitiveComponent} that may be oriented any way at all. Here a base is an entity, its
 * collision shape is an axis-aligned box whatever it is drawn like, and {@code yRot} is the only
 * angle vanilla turns one by. Carrying a quaternion would mean carrying two angles nothing can
 * ever set, converting through them on every access, and — because the body's own facing is three
 * Euler floats — round-tripping an orientation through a quaternion twenty times a second, which
 * is exactly where a replay's exact comparison stops being exact.
 *
 * <h2>⚠️ No bone name, and the reason is structural rather than an omission</h2>
 *
 * <p>Unreal's base carries a {@code MovementBaseBoneName} because one skeletal mesh component has
 * many bones and a rider stands on one of them. Here a per-bone collider <i>is its own entity</i>
 * with its own id, so {@link #id()} already names the bone. Adding a second name that nothing could
 * ever set would read like a feature and be a lie.
 */
public interface MovementBase {

    /**
     * What this base is called on the wire — an entity id.
     *
     * <p>A correction carries this rather than the object, so a client that rolls back re-finds the
     * same platform and replays against it. See {@link MoveState#resolveMovementBase}.
     */
    int id();

    /**
     * Whether the base still exists.
     *
     * <p>Asked every time its transform is captured: a platform can be killed, removed or unloaded
     * while somebody is standing on it, and a mover that kept a stale capture would be positioned
     * relative to a transform that had stopped being updated — which reads as the body slowly
     * drifting rather than as anything about the platform.
     */
    boolean isValidBase();

    double baseX();

    double baseY();

    double baseZ();

    /** Which way the base faces, degrees, Minecraft's convention — see {@link Orientation}. */
    float baseYaw();
}
