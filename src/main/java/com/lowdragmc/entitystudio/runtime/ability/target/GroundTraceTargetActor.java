package com.lowdragmc.entitystudio.runtime.ability.target;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.prefab.ExposeOnSpawn;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.function.Predicate;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Aims at a spot on the ground — Unreal's {@code AGameplayAbilityTargetActor_GroundTrace}: where the aim lands,
 * straight down to the ground, and — when it has a size — the nearest spot back towards the caster where something
 * that size fits.
 *
 * <p>The size is {@link #collisionRadius} and {@link #collisionHeight}: a capsule when the height is more than twice
 * the radius, a sphere otherwise, a point with no radius. It can be confirmed only while the last trace found
 * somewhere to stand ({@link #isConfirmTargetingAllowed}), and the reticle is told which.
 *
 * <p>Three of Unreal's faults are not copied (doc 41 §17.10.4 #1–3): with {@code Instant} confirmation Unreal's never
 * confirms (it is asked before it has traced once) — this one traces first; when no spot is found Unreal leaves the
 * point lifted by the shape's height and the reticle floats — this one sets it back down; and a refused click does not
 * leave it deaf to the next one (the base class).
 */
public class GroundTraceTargetActor extends TraceTargetActor {

    public static final String TYPE = "ground_trace_target_actor";

    /** Unreal's 99999 cm straight down, in blocks. */
    private static final double DOWN = 999.99;
    /** Unreal's one-centimetre pull back off a wall, in blocks. */
    private static final double PULL_BACK = 0.01;

    private static final int DEBUG_BLACK = 0xFF000000;
    private static final int DEBUG_YELLOW = 0xFFFFFF00;

    /** How wide the thing to be placed is — Unreal's {@code CollisionRadius}; zero is a point. */
    @Configurable(name = "es.target_actor.collision_radius", tips = "es.target_actor.collision_radius.tips")
    @ExposeOnSpawn
    protected float collisionRadius;
    /** How tall — Unreal's {@code CollisionHeight}; a capsule when more than twice the radius. */
    @Configurable(name = "es.target_actor.collision_height", tips = "es.target_actor.collision_height.tips")
    @ExposeOnSpawn
    protected float collisionHeight;
    /**
     * Whether the ground is looked for through living bodies: aimed at one, the spot is the ground under it. Not
     * Unreal's, whose trace down stops on whatever is below — a big body aimed at is stood on.
     */
    @Configurable(name = "es.target_actor.ground_under_bodies", tips = "es.target_actor.ground_under_bodies.tips")
    @ExposeOnSpawn
    protected boolean groundUnderBodies;

    @Nullable
    private EsShape collisionShape;

    private float collisionHeightOffset;
    private boolean lastTraceWasGood;
    private boolean traced;

    @Override
    public String type() {
        return TYPE;
    }

    public void setCollisionRadius(float radius) {
        this.collisionRadius = radius;
    }

    public void setCollisionHeight(float height) {
        this.collisionHeight = height;
    }

    public void setGroundUnderBodies(boolean under) {
        this.groundUnderBodies = under;
    }

    public boolean lastTraceWasGood() {
        return lastTraceWasGood;
    }

    /** Unreal's {@code StartTargeting}: the shape, from the radius and height. */
    @Override
    public void startTargeting(AbilityActivation ability) {
        collisionShape = null;
        collisionHeightOffset = 0f;
        if (collisionRadius > 0f) {
            if (collisionHeight * 0.5f > collisionRadius) {
                // Unreal's capsule half height counts the caps; ours is the segment between them
                collisionShape = EsShape.capsule(collisionRadius, collisionHeight * 0.5f - collisionRadius);
                collisionHeightOffset = collisionHeight * 0.5f;
            } else {
                collisionShape = EsShape.sphere(collisionRadius);
                collisionHeight = 0f;
                collisionHeightOffset = collisionRadius;
            }
        } else {
            collisionRadius = collisionHeight = 0f;
        }
        super.startTargeting(ability);
    }

    /** Where the aim meets the ground — Unreal's {@code PerformTrace}. */
    @Override
    protected HitResult performTrace(Entity source) {
        traced = true;
        Level level = source.level();
        Vec3 traceStart = startLocation().location();
        Vec3 traceEnd = aimWithPlayerController(source, traceStart);

        // first where the player is pointing
        HitResult hit = lineTraceWithFilter(level, traceStart, traceEnd, source);
        if (!hit.blocking()) {
            hit = at(hit, traceEnd); // "default to end of trace line if we don't hit anything"
        }
        // then straight down from just short of it, so a wall is not scraped on the way
        Vec3 aim = traceEnd.subtract(traceStart);
        Vec3 pullBack = aim.lengthSqr() < 1e-12 ? Vec3.ZERO : aim.normalize().scale(PULL_BACK);
        Vec3 downFrom = hit.location().subtract(pullBack);
        Vec3 downTo = new Vec3(downFrom.x, downFrom.y - DOWN, downFrom.z);
        downFrom = new Vec3(downFrom.x, downFrom.y + collisionHeightOffset, downFrom.z);
        hit = lineTraceWithFilter(level, downFrom, downTo, source, metOnTheWayDown());

        lastTraceWasGood = true;
        if (collisionShape != null) {
            Vec3 lifted = hit.location().add(0, collisionHeightOffset, 0);
            // Unreal's GetActorLocation, which for a character is the middle of its capsule, not its feet
            Vec3 from = source.getBoundingBox().getCenter().add(0, collisionHeightOffset, 0);
            // Nothing below where it aims (the void, or past the loaded world) is no spot, said at once. Unreal
            // searches back towards the caster all the same, a sweep per 20–50 cm — tens of thousands a frame aimed at
            // the horizon. What it gives up: a spot at a cliff's edge found by aiming past it into the void.
            HitResult adjusted = hit.blocking() ? adjustCollisionResultForShape(level, from, lifted, source) : null;
            lastTraceWasGood = adjusted != null;
            // down again whichever way it went — Unreal lowers it only when a spot was found, leaving a refused spot's
            // reticle in the air by the shape's height (doc 41 §17.10.4 #2)
            hit = lastTraceWasGood
                    ? at(adjusted, adjusted.location().subtract(0, collisionHeightOffset, 0))
                    : at(hit, lifted.subtract(0, collisionHeightOffset, 0));
        }
        if (reticleActor != null) {
            reticleActor.setIsTargetValid(lastTraceWasGood);
            reticleActor.setLocation(hit.location());
        }
        // "Reset the trace start so the target data uses the correct origin"
        return from(hit, startLocation().location());
    }

    /**
     * The nearest spot back towards the caster where the shape fits — Unreal's {@code AdjustCollisionResultForShape}:
     * stepping back from the aim point in steps of half the radius (clamped to 0.2–0.5 blocks, Unreal's 20–50 cm),
     * sweeping the shape down at each, the first that does not start inside anything and lands on something that is
     * not a body.
     *
     * @return the spot, or null when there is none (or the aim is closer than the shape is wide)
     */
    @Nullable
    protected HitResult adjustCollisionResultForShape(
            Level level, Vec3 originalStart, Vec3 originalEnd, Entity source) {
        Vec3 movement = originalEnd.subtract(originalStart);
        double movement2D = Math.sqrt(movement.x * movement.x + movement.z * movement.z);
        drawShape(level, originalEnd, DEBUG_BLACK);
        if (movement2D <= collisionRadius * 2.0) {
            return null; // "Bad case!"
        }
        double increment = Mth.clamp(collisionRadius * 0.5, 0.2, 0.5);
        double lerpIncrement = increment / movement2D;
        for (double lerp = collisionRadius / movement2D; lerp < 1.0; lerp += lerpIncrement) {
            Vec3 start = originalEnd.subtract(movement.scale(lerp));
            Vec3 end = new Vec3(start.x, start.y - DOWN, start.z);
            HitResult local = sweepWithFilter(level, start, end, collisionShape, source, metOnTheWayDown());
            if (local.startPenetrating()) {
                drawShape(level, start, DebugDraw.RED);
                continue;
            }
            if (!local.blocking() || isLiving(local.entity())) {
                drawShape(level, local.location(), DEBUG_YELLOW);
                continue; // "Off the map, or hit an actor"
            }
            drawShape(level, local.location(), DebugDraw.GREEN);
            return local;
        }
        return null;
    }

    @Nullable
    private Predicate<Entity> metOnTheWayDown() {
        return groundUnderBodies ? entity -> !isLiving(entity) : null;
    }

    private static boolean isLiving(@Nullable Entity entity) {
        return Body.ownerOf(entity) instanceof LivingEntity;
    }

    /** Unreal's {@code bDebug} shapes here: black where the aim landed, then red / yellow / green per step tried. */
    private void drawShape(Level level, Vec3 at, int argb) {
        if (debug && collisionShape != null) {
            DebugDraw.shape(level, collisionShape, Collision.NO_TURN, at, argb, false, 0f);
        }
    }

    /**
     * Unreal's {@code IsConfirmTargetingAllowed}: the last trace found somewhere to stand. Traced first if it has not
     * been yet — Unreal asks an {@code Instant} one before its first tick, and it is never allowed.
     */
    @Override
    public boolean isConfirmTargetingAllowed() {
        if (!traced && sourceActor != null) {
            performTrace(sourceActor);
        }
        return lastTraceWasGood;
    }
}
