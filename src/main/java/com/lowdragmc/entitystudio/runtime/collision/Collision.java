package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * The one way to ask the collision layer anything — Unreal's {@code UWorld} query functions and
 * {@code UKismetSystemLibrary}'s trace / overlap nodes, as one Java entry (doc 41 §5).
 *
 * <p>Three actions, each then filtered one of three ways and asked one of three questions:
 * <pre>{@code
 * HitResult first = Collision.trace(level, eye, target).byChannel(CollisionChannels.VISIBILITY_ID).single();
 * List<HitResult> cut = Collision.sweep(level, blade, turn, from, to).byChannel(ATTACK_ID).ignore(self).multi();
 * List<OverlapResult> near = Collision.overlap(level, EsShape.sphere(6), NO_TURN, at).byObjectTypes(BODY_ID).multi();
 * }</pre>
 *
 * <p>Every query meets three kinds of thing through the same rules (doc 41 §0.2): volumes (in the collision world),
 * bodies (every entity's own box, found through the level's own entity index) and blocks. A body is met only when its
 * entity has no live volume answering the question — precise first ({@link Body}).
 *
 * <p>Both sides may ask; only one side may act. A hit found on a client is for what the client may do alone.
 */
public final class Collision {

    /** No turn — for a sphere, or a box that is axis-aligned. */
    public static final Quaternionf NO_TURN = new Quaternionf();

    private Collision() {}

    /** A ray from {@code from} to {@code to}. Unreal's {@code LineTrace...}. */
    public static TraceQuery trace(Level level, Vec3 from, Vec3 to) {
        return new TraceQuery(level, null, NO_TURN, from, to, null);
    }

    /** A shape travelling from {@code from} to {@code to}, turned by {@code rotation}. Unreal's {@code Sweep...}. */
    public static TraceQuery sweep(Level level, EsShape shape, Quaternionf rotation, Vec3 from, Vec3 to) {
        return new TraceQuery(level, shape, rotation, from, to, null);
    }

    /** A shape standing at {@code at}. Unreal's {@code Overlap...}. */
    public static OverlapQuery overlap(Level level, EsShape shape, Quaternionf rotation, Vec3 at) {
        return new OverlapQuery(level, shape, rotation, at, null);
    }

    /**
     * A volume's own shape travelling from {@code from} to {@code to}, asking as the volume — its type
     * and its table. Unreal's {@code ComponentSweepMulti}: the volume and its own entity are left out.
     * A volume out of the world (off, or with nowhere honest to be) finds nothing: in Unreal a
     * component with no collision has no physics state to ask with
     * ({@code UPrimitiveComponent::ShouldCreatePhysicsState}, and {@code FBodyInstance::OverlapMulti} logs
     * "No physics data" and returns false).
     */
    public static TraceQuery sweepVolume(ColliderComponent volume, Vec3 from, Vec3 to) {
        volume.syncNow();
        Entity host = volume.host();
        Level level = volume.isInWorld() ? volume.level() : null;
        TraceQuery query = new TraceQuery(
                        level, volume.worldShape(new EsShape()), volume.worldRotation(), from, to, volume)
                .byVolume(volume);
        volume.ignoringWhatItIgnores(query);
        return host == null ? query : query.ignore(host);
    }

    /**
     * A volume's own shape where it stands, asking as the volume. Unreal's {@code ComponentOverlapMulti}:
     * only the volume itself is left out — its entity's other volumes and its body can be found — and
     * whatever it was told to ignore ({@code ignoreWhenOverlapping}). Out of the world, it finds
     * nothing (see {@link #sweepVolume}).
     */
    public static OverlapQuery overlapVolume(ColliderComponent volume) {
        volume.syncNow();
        Level level = volume.isInWorld() ? volume.level() : null;
        return volume.ignoringWhatItIgnores(new OverlapQuery(
                        level,
                        volume.worldShape(new EsShape()),
                        volume.worldRotation(),
                        volume.worldPositionAbsolute(),
                        volume)
                .byVolume(volume));
    }
}
