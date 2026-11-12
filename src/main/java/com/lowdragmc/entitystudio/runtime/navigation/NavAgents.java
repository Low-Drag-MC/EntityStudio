package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MovementForNavigation;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MoveEnvSampler;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import java.util.function.UnaryOperator;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The agent a body is</b> — a {@link NavAgent} from the body and what its mover says it does (doc 50 §4.10 ③,
 * doc 59 §9.4). From the body, as Unreal's {@code UpdateNavAgent} reads its collision: its standing size, the step it
 * steps, the fall it takes. From the mover, whatever kind it is, its own answer
 * ({@link MovementComponent#movementForNavigation}): its speeds, its jump, its climb out of water. What it can do is
 * what it was told it can — its nav mover's capabilities, as Unreal's nav agent's — never what navigation guesses from
 * a mover's modes.
 *
 * <p>Server thread: it reads the level, as the mover's sampling does.
 */
public final class NavAgents {

    /**
     * How far under the apex a planned jump stops: the body's feet have to clear the edge while it is still moving
     * on, not only touch it at the top — so a jump the search plans is one the mover lands.
     */
    private static final float JUMP_MARGIN = 2f / 16f;
    /** The fall taken by a body with no safe-fall attribute to say — vanilla's three blocks. */
    private static final float DEFAULT_DROP = 3f;
    /** The top of the water in its block, as cells store a source's: where a climb out leaves the water. */
    private static final float WATER_TOP = 14f / 16f;

    private NavAgents() {}

    /** {@link #of(Entity, int, UnaryOperator)}, as its mover says it moves. */
    @Nullable
    public static NavAgent of(Entity entity, int capabilities) {
        return of(entity, capabilities, UnaryOperator.identity());
    }

    /**
     * The agent {@code entity} is, able to do {@code capabilities} (bits, {@link
     * com.lowdragmc.entitystudio.core.navigation.NavCapabilities#bits}), moving as its mover says after
     * {@code adjust} — a nav mover's own numbers over its mover's. A speed its mover gives as 0 is its walking speed.
     * Null when no mover drives it.
     */
    @Nullable
    public static NavAgent of(Entity entity, int capabilities, UnaryOperator<MovementForNavigation> adjust) {
        MovementComponent mover = DrivenEntities.drivingMover(entity);
        if (mover == null) {
            return null;
        }
        MoveEnv env = new MoveEnv();
        MoveEnvSampler.sample(entity, env, mover.settings());
        EntityDimensions size = standingSize(entity, mover);
        MovementForNavigation movement = adjust.apply(mover.movementForNavigation());
        float jump = movement.jumpHeight() <= 0f ? 0f : Math.max(0f, movement.jumpHeight() - JUMP_MARGIN);
        float drop = DEFAULT_DROP;
        if (entity instanceof LivingEntity living) {
            var safeFall = living.getAttribute(Attributes.SAFE_FALL_DISTANCE);
            if (safeFall != null) {
                drop = (float) safeFall.getValue();
            }
        }
        float walk = movement.walkSpeed();
        return NavAgent.of(
                        size.width(),
                        size.height(),
                        env.stepHeight,
                        jump,
                        drop,
                        walk,
                        orWalking(movement.swimSpeed(), walk),
                        orWalking(movement.climbUpSpeed(), walk),
                        orWalking(movement.climbDownSpeed(), walk),
                        capabilities)
                .withSwimExit(swimExit16(movement.climbOutHeight()))
                .withFlySpeed(movement.flySpeed());
    }

    private static float orWalking(float speed, float walk) {
        return speed > 0f ? speed : walk;
    }

    /**
     * <b>How high a body climbs out of water</b>, sixteenths above the floor of the water it swims in: the water's top,
     * then {@code climbOutHeight} on up, less a jump's margin. 0.42 over is 0.875 + 0.42 − 0.125, so 18: a bank level
     * with the water and a snow layer on it, which is what the mover was measured to do ({@code MovementGameTest}).
     * {@link NavAgent#NO_SWIM_EXIT} for a body that does not climb out.
     */
    public static int swimExit16(float climbOutHeight) {
        if (climbOutHeight < 0f) {
            return NavAgent.NO_SWIM_EXIT;
        }
        return Math.max(
                NavAgent.NO_SWIM_EXIT, (int) Math.floor((WATER_TOP + climbOutHeight - JUMP_MARGIN) * 16f + 1.0E-3f));
    }

    /** The body's standing size: its shape's, when a shape says one, scaled as the body is; otherwise its own. */
    private static EntityDimensions standingSize(Entity entity, MovementComponent mover) {
        BodyShapeComponent shape = mover.bodyShape();
        if (shape != null && shape.isActive()) {
            EntityDimensions standing = shape.standing().dimensions();
            return entity instanceof LivingEntity living ? standing.scale(living.getScale()) : standing;
        }
        return entity.getDimensions(Pose.STANDING);
    }
}
