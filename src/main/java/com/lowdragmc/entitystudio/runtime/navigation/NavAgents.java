package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.Stance;
import com.lowdragmc.entitystudio.core.movement.modes.ClimbingMode;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FlightSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import com.lowdragmc.entitystudio.core.navigation.NavAgent;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MoveEnvSampler;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The agent a body is</b> — a {@link NavAgent} from the entity's own numbers (doc 50 §4.10 ③), Unreal's
 * {@code bUpdateNavAgentWithOwnersCollision}: its standing size, the step its mover steps, the jump its mover jumps,
 * how high it climbs out of water, the fall it takes, its speeds. Read from where the mover reads them — the step and
 * the gravity through {@link MoveEnvSampler} itself — so what the search plans is what this body does. They were in
 * three places (the body shape, the movement settings, the entity type) and nothing put them together.
 *
 * <p>The authored settings, not what a modifier makes of them this tick. Server thread: it reads the level, as the
 * mover's sampling does.
 */
public final class NavAgents {

    /** A tick, in seconds: the mover integrates a jump tick by tick. */
    private static final float TICK = 0.05f;
    /**
     * How far under the apex a planned jump stops: the body's feet have to clear the edge while it is still moving
     * on, not only touch it at the top — so a jump the search plans is one the mover lands.
     */
    private static final float JUMP_MARGIN = 2f / 16f;
    /** The fall taken by a body with no safe-fall attribute to say — vanilla's three blocks. */
    private static final float DEFAULT_DROP = 3f;
    /** The top of the water in its block, as cells store a source's: where a climb out leaves the water. */
    private static final float WATER_TOP = 14f / 16f;
    /** A climb's speeds, for a climbing mode that is not a {@link ClimbingMode} to ask. */
    private static final float CLIMB_UP = 2.4f;
    private static final float CLIMB_DOWN = 3f;

    private NavAgents() {
    }

    /**
     * The agent {@code entity} is, able to do {@code capabilities} (bits, {@link NavCapabilities#bits}) — less
     * swimming and climbing when its mover has no mode for them. Null when no mover drives it.
     */
    @Nullable
    public static NavAgent of(Entity entity, int capabilities) {
        MovementComponent mover = DrivenEntities.drivingMover(entity);
        if (mover == null) {
            return null;
        }
        SharedSettings settings = mover.settings();
        MoveEnv env = new MoveEnv();
        MoveEnvSampler.sample(entity, env, settings);
        EntityDimensions size = standingSize(entity, mover);
        CharacterMovementSettings character = settings.characterMovement();
        SwimmingSettings water = settings.get(SwimmingSettings.TYPE);
        // the modes the mover goes into: swimming by the id its settings name, climbing by its own
        String swimMode = character == null ? MovementModes.SWIMMING : character.swimmingMovementMode;
        if (water == null || mover.findMode(swimMode) == null) {
            capabilities &= ~NavCapabilities.bits(NavCapabilities.SWIM);
        }
        MovementMode climbing = mover.findMode(MovementModes.CLIMBING);
        if (climbing == null) {
            capabilities &= ~NavCapabilities.bits(NavCapabilities.CLIMB);
        }
        FlightSettings flight = settings.get(FlightSettings.TYPE);
        if (flight == null || mover.findMode(MovementModes.FLYING) == null) {
            capabilities &= ~NavCapabilities.bits(NavCapabilities.FLY);
        }
        float jumpSpeed = character == null ? 0f : character.jumpUpwardsSpeed;
        float jump = jumpSpeed <= 0f ? 0f : Math.max(0f, jumpApex(jumpSpeed, env.gravity) - JUMP_MARGIN);
        float drop = DEFAULT_DROP;
        if (entity instanceof LivingEntity living) {
            var safeFall = living.getAttribute(Attributes.SAFE_FALL_DISTANCE);
            if (safeFall != null) {
                drop = (float) safeFall.getValue();
            }
        }
        float walk = character == null ? 0f : character.maxSpeed;
        float swim = water == null ? 0f : water.swimSpeed;
        float up = CLIMB_UP;
        float down = CLIMB_DOWN;
        if (climbing instanceof ClimbingMode ladder) {
            // what a held climb assigns, less the tick of gravity the climb then loses — vanilla's 0.2 a tick less 0.08
            up = Math.max(0.1f, ladder.climbUpSpeed() - env.gravity * TICK);
            down = ladder.slideSpeed();
        }
        int swimExit = water == null ? NavAgent.NO_SWIM_EXIT : swimExit16(water.outOfWaterSpeed, env.gravity);
        NavAgent agent = NavAgent.of(size.width(), size.height(), env.stepHeight, jump, drop, walk, swim, up, down,
                capabilities).withSwimExit(swimExit);
        return agent.flies() ? agent.withFlight(flight.flySpeed) : agent;
    }

    /**
     * How high a jump at {@code speed} blocks a second rises under {@code gravity}, integrated as the mover does it
     * ({@code FallingMode}): the take-off tick rises by the whole speed, and gravity comes off each tick after. 8.4
     * under 32 is 0.42 + 0.34 + … + 0.02 = 1.32 — vanilla's 0.42 a tick, with no air drag. Nothing, for a body
     * nothing pulls down: a jump of it lands nowhere the search could plan.
     */
    public static float jumpApex(float speed, float gravity) {
        if (gravity <= 0f) {
            return 0f;
        }
        float height = speed * TICK;
        float velocity = speed;
        while ((velocity -= gravity * TICK) > 0f) {
            height += velocity * TICK;
        }
        return height;
    }

    /**
     * <b>How high a body climbs out of water</b>, sixteenths above the floor of the water it swims in — its mover's
     * climb out ({@code SwimmingMode.climbOut}): up the bank's face to the water's top, then on up at
     * {@code outOfWaterSpeed} as the falling mode carries it out, gravity taken off first; less a jump's margin. 6
     * under 32 is 0.875 + 0.42 − 0.125, so 18: a bank level with the water and a snow layer on it, which is what the
     * mover was measured to do ({@code MovementGameTest}). {@link NavAgent#NO_SWIM_EXIT} for a body that does not
     * climb out, or one nothing pulls down.
     */
    public static int swimExit16(float outOfWaterSpeed, float gravity) {
        if (outOfWaterSpeed <= 0f || gravity <= 0f) {
            return NavAgent.NO_SWIM_EXIT;
        }
        float rise = 0f;
        float velocity = outOfWaterSpeed;
        while ((velocity -= gravity * TICK) > 0f) {
            rise += velocity * TICK;
        }
        return Math.max(NavAgent.NO_SWIM_EXIT, (int) Math.floor((WATER_TOP + rise - JUMP_MARGIN) * 16f + 1.0E-3f));
    }

    /** The body's standing size: its shape's, when a shape says one, scaled as the body is; otherwise its own. */
    private static EntityDimensions standingSize(Entity entity, MovementComponent mover) {
        BodyShapeComponent shape = mover.bodyShape();
        if (shape != null && shape.isActive()) {
            EntityDimensions standing = shape.dimensions(Stance.STANDING);
            return entity instanceof LivingEntity living ? standing.scale(living.getScale()) : standing;
        }
        return entity.getDimensions(Pose.STANDING);
    }
}
