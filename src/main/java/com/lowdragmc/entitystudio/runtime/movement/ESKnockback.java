package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Vector3f;

/**
 * <b>Vanilla's knockback, turned into a layered move.</b>
 *
 * <p>{@code LivingEntity.knockback} writes a new value into {@code deltaMovement}. A mover-driven
 * body overwrites {@code deltaMovement} from its own velocity on every single tick
 * ({@code EntityMovementTarget.sweep}), so vanilla's shove was gone before it could displace
 * anything — measured, before this existed: the same {@code knockback(1.0, 0, -1)} moved an ordinary
 * pig <b>6.61 blocks</b> and a mover-driven pig <b>0.00</b>. Not "knockback was unreliable"; a body
 * with an EntityStudio mover could not be knocked back at all, by anything.
 *
 * <p><b>The formula is vanilla's, transcribed rather than invented.</b> Getting hit should feel the
 * same whether or not the thing hit is ours, and "our knockback is a bit different" is the kind of
 * divergence nobody can debug from a bug report. From {@code LivingEntity.knockback}:
 *
 * <pre>{@code
 * setDeltaMovement(vec3.x / 2.0 - dir.x,
 *                  onGround() ? Math.min(0.4, vec3.y / 2.0 + strength) : vec3.y,
 *                  vec3.z / 2.0 - dir.z);
 * }</pre>
 *
 * <p>Two things are worth noticing in it, because both are easy to get wrong when copying:
 * <b>existing horizontal motion is halved</b> rather than kept — so a sprinting body is slowed as
 * well as pushed — and <b>the upward part only happens on the ground</b>, capped at 0.4, so a body
 * already in the air is pushed sideways and keeps whatever vertical motion it had.
 *
 * <p>⚠️ <b>Blocks per tick versus blocks per second.</b> Vanilla's numbers are per tick; everything
 * in {@code core.movement} is per second. The conversion is here, at the boundary, exactly once.
 */
public final class ESKnockback {

    /** Vanilla's units are per tick; ours are per second. */
    private static final float TICKS_PER_SECOND = 20f;

    private ESKnockback() {
    }

    /**
     * Applies vanilla's knockback arithmetic to a mover.
     *
     * <p>{@link MoveMixMode#OVERRIDE_VELOCITY} with a duration of zero: the formula computes a whole
     * new velocity from the old one, so it replaces rather than adds, and it is a single event
     * rather than a force applied over time. That is the same shape vanilla has — one assignment to
     * {@code deltaMovement} — expressed as something a replay can reproduce.
     *
     * @param strength already scaled by knockback resistance and by the NeoForge event — vanilla
     *                 assigns both back into its own parameter, so the mixin's TAIL sees the adjusted
     *                 value. Zero or less means the hit was fully resisted and does nothing.
     * @param dirX     the unnormalised direction the hit came <i>from</i>, vanilla's convention
     */
    public static void apply(LivingEntity entity, MovementComponent mover, double strength,
                             double dirX, double dirZ) {
        if (strength <= 0.0) {
            // vanilla guards the whole assignment with `if (!(strength <= 0.0))` and then falls
            // through to the end of the method, so a fully-resisted hit still reaches our TAIL
            // injection. Without this, that hit would apply the formula anyway — and the formula
            // HALVES the existing velocity, so full knockback resistance would read as a body
            // being braked by every attack that failed to move it.
            return;
        }
        double lengthSquared = dirX * dirX + dirZ * dirZ;
        if (lengthSquared < 1.0E-5) {
            // vanilla randomises a direction here rather than dropping the hit. We must not: a
            // random number inside a move that a client replays is a move the two ends disagree
            // about, every time. A hit with no direction pushes nobody.
            return;
        }
        double scale = strength / Math.sqrt(lengthSquared);
        double pushX = dirX * scale;
        double pushZ = dirZ * scale;

        Vector3f current = mover.velocity(new Vector3f());
        // per tick, to do vanilla's arithmetic in vanilla's units
        float wasX = current.x / TICKS_PER_SECOND;
        float wasY = current.y / TICKS_PER_SECOND;
        float wasZ = current.z / TICKS_PER_SECOND;

        boolean grounded = grounded(mover, entity);
        float x = (float) (wasX / 2.0 - pushX);
        float y = grounded ? (float) Math.min(0.4, wasY / 2.0 + strength) : wasY;
        float z = (float) (wasZ / 2.0 - pushZ);

        LinearVelocityMove move = LinearVelocityMove.impulse(
                x * TICKS_PER_SECOND, y * TICKS_PER_SECOND, z * TICKS_PER_SECOND);
        mover.queueLayeredMove(move);
    }

    /**
     * The mover's own answer, not the entity's.
     *
     * <p>{@code entity.onGround()} is set by {@code Entity.move}, which for a driven body is the
     * mover's own sweep from last tick — so it is usually the same answer. Usually is not good
     * enough for a branch that decides whether a hit sends a body upward at all: the mover's block
     * is what the solver itself used, and asking it means a knockback replayed during a correction
     * reaches the same branch as the original run.
     */
    private static boolean grounded(MovementComponent mover, LivingEntity entity) {
        CharacterMoveBlock legs = mover.state().peek(CharacterMoveBlock.TYPE);
        return legs == null ? entity.onGround() : legs.grounded;
    }
}
