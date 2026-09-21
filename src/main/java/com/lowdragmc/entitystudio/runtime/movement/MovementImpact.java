package com.lowdragmc.entitystudio.runtime.movement;

import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>A mover was stopped by something</b> — Unreal's {@code HandleImpact} / {@code OnHandleImpact},
 * as the thing a script is handed.
 *
 * <p>Movement already <i>recovers</i> from a collision: {@code MovementUtils.adoptSweptVelocity}
 * takes whatever the world allowed and the body slides along the wall. What nothing could do was
 * <b>react</b> to one — a thud, dust, a stagger, a wall-jump, a charge that breaks the door it ran
 * into. The flags were read to fix the velocity and then thrown away, on every tick, in every mode.
 *
 * @param entity    who was stopped
 * @param modeId    the movement mode that was running when it happened — Unreal puts the same thing
 *                  in {@code FMoverOnImpactParams}, because "hit a wall while gliding" and "hit a
 *                  wall while walking" are different events to an author
 * @param normal    which way the obstruction pushed back, pointing at the mover. <b>Axis aligned</b>
 *                  — see {@link ImpactRecorder}
 * @param attempted the displacement that was asked for this tick, in blocks
 * @param achieved  what the world allowed, in blocks
 * @param lostSpeed how much speed the obstruction took, in blocks per second. <b>The number to
 *                  branch on</b>: brushing a corner and running into a wall are the same flags and
 *                  very different numbers
 * @param landing   whether this was the body meeting the ground after being airborne, rather than
 *                  running into something
 */
public record MovementImpact(@Nullable Entity entity, String modeId, Vector3f normal,
                             Vector3f attempted, Vector3f achieved, float lostSpeed,
                             boolean landing) {

    /** The same impact, aimed at whoever it happened to. */
    public MovementImpact on(@Nullable Entity who) {
        return new MovementImpact(who, modeId, normal, attempted, achieved, lostSpeed, landing);
    }
}
