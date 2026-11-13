package com.lowdragmc.entitystudio.runtime.movement;

import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A mover was stopped by something — Unreal's {@code HandleImpact} / {@code OnHandleImpact}, as handed to a script.
 * Movement already recovers from a collision ({@code MovementUtils.adoptSweptVelocity} slides the body along the wall);
 * this is for reacting to one: a thud, a stagger, a wall-jump, a charge breaking the door it ran into.
 *
 * @param entity    who was stopped
 * @param modeId    the movement mode running when it happened, as in Unreal's {@code FMoverOnImpactParams}: hitting a
 *                  wall while gliding and while walking are different events to an author
 * @param normal    which way the obstruction pushed back, pointing at the mover; axis aligned (see
 *                  {@link ImpactRecorder})
 * @param attempted the displacement asked for this tick, in blocks
 * @param achieved  what the world allowed, in blocks
 * @param lostSpeed how much speed the obstruction took, in blocks per second. The number to branch on: brushing a
 *                  corner and running into a wall raise the same flags
 * @param landing   whether this was the body meeting the ground after being airborne, rather than running into
 *                  something
 */
public record MovementImpact(
        @Nullable Entity entity,
        String modeId,
        Vector3f normal,
        Vector3f attempted,
        Vector3f achieved,
        float lostSpeed,
        boolean landing) {

    /** The same impact, aimed at whoever it happened to. */
    public MovementImpact on(@Nullable Entity who) {
        return new MovementImpact(who, modeId, normal, attempted, achieved, lostSpeed, landing);
    }
}
