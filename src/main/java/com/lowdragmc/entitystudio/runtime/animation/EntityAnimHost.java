package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * One entity, as something an animation graph can ask questions about.
 *
 * <p><b>Two sources, one answer.</b> When the entity has a movement component the numbers come from
 * it, first-hand: it computed them, so there is nothing to estimate. When it does not — a vanilla
 * mob wearing a prefab, an entity moved by something else entirely — they are recovered from the
 * position it is observed at, which is all anyone can do.
 *
 * <p>The estimate is worth describing, and so is what it used to be. A client entity does not move
 * on a frame: {@code clientLerpStep} moves it exactly once per tick, so a per-frame delta is a run
 * of zeros punctuated by a jump, and differencing it measures the frame rate rather than the speed —
 * it read 0.5 for something genuinely moving at 4.
 *
 * <p>The first fix for that was a quarter-second accumulation window, which removed the zeros by
 * being far longer than any of them. It also put the answer <b>a quarter to half a second late</b>:
 * the window has to fill before it reports at all, and the low-pass behind it took as long again. In
 * steady state that is exact and invisible; at every start, stop and turn — which is precisely where
 * locomotion blending is judged — it is wrong for ten to fourteen ticks.
 *
 * <p>What it should have been is sampling on the <b>tick</b>, where the movement happens. One tick of
 * latency, no window, and the low-pass only has to smooth the unevenness of the interpolation rather
 * than a step between windows. Unreal never estimates at all — {@code FRepMovement} carries a
 * velocity — which is what {@code MovementRole.SIMULATED} now does for anything that has a mover.
 * This path is what is left for an entity that genuinely has none: a vanilla mob wearing a prefab,
 * moved by its own AI.
 *
 * <p>Keyed on {@code Entity}, not on this project's own entity type, because the thing being
 * animated is now routinely something we did not write.
 */
public final class EntityAnimHost implements MovementHost {

    /** Ticks per second, because everything downstream is per second and a tick is not. */
    private static final float TICK_RATE = 20f;

    /**
     * How fast the smoothed speed chases the sampled one, per second.
     *
     * <p>A time constant of a twentieth of a second — one tick. Enough to take the unevenness out of
     * the interpolation, short enough that it is not what anyone would call late. It was a fifth of
     * this, because it had to hide the step between quarter-second windows.
     */
    private static final float SMOOTHING_RATE = 20f;

    private final Entity entity;

    private double lastX, lastY, lastZ;
    private boolean sampled;
    private final Vector3f estimated = new Vector3f();
    private float smoothedSpeed;

    public EntityAnimHost(Entity entity) {
        this.entity = entity;
    }

    public Entity entity() {
        return entity;
    }

    /** The mover, when this entity has one. Null is the ordinary case for a vanilla mob. */
    @Nullable
    public MovementView movement() {
        return entity instanceof IESEntity studio ? studio.esMovement() : null;
    }

    /**
     * Samples the position. <b>Once per tick, and only per tick.</b>
     *
     * <p>The entity moves exactly once a tick, so this is the only rate at which a difference means
     * anything: sampled on the frame it reads zero two frames in three and a jump on the third, and
     * sampled over a window it reads a quarter of a second ago.
     */
    public void updateOnTick() {
        if (!sampled) {
            lastX = entity.getX();
            lastY = entity.getY();
            lastZ = entity.getZ();
            sampled = true;
            return;
        }
        estimated.set((float) ((entity.getX() - lastX) * TICK_RATE),
                (float) ((entity.getY() - lastY) * TICK_RATE),
                (float) ((entity.getZ() - lastZ) * TICK_RATE));
        lastX = entity.getX();
        lastY = entity.getY();
        lastZ = entity.getZ();
    }

    /**
     * Smooths what was sampled, for display. Per frame, and presentation only — nothing decided by
     * the simulation may depend on it.
     */
    public void update(float dt) {
        float horizontal = (float) Math.sqrt(estimated.x * estimated.x + estimated.z * estimated.z);
        smoothedSpeed += (horizontal - smoothedSpeed) * Math.min(1f, dt * SMOOTHING_RATE);
    }

    /**
     * Fills the derived half of the context (design doc 16 §2.2).
     *
     * <p>Derived rather than replicated, either way: every client already has what these come from,
     * so sending them would spend bandwidth to create a second source of truth that can disagree
     * with the first.
     */
    public void derive(AnimContext context) {
        MovementView movement = movement();
        if (movement != null) {
            context.setFloat(AnimContext.SPEED, movement.horizontalSpeed());
            context.setFloat(AnimContext.VERTICAL_SPEED, movement.verticalSpeed());
            context.setBool(AnimContext.GROUNDED, movement.isGrounded());
            context.setBool(AnimContext.FALLING, movement.isFalling());
        } else {
            context.setFloat(AnimContext.SPEED, smoothedSpeed);
            context.setFloat(AnimContext.VERTICAL_SPEED, estimated.y);
            context.setBool(AnimContext.GROUNDED, entity.onGround());
            context.setBool(AnimContext.FALLING, !entity.onGround() && estimated.y < -0.1f);
        }
        context.setBool(AnimContext.IN_WATER, entity.isInWater());
    }

    // ---- AnimHost ----

    @Override
    public Vector3f velocity() {
        MovementView movement = movement();
        return movement == null ? new Vector3f(estimated) : movement.velocity(new Vector3f());
    }

    @Override
    public float yaw() {
        return entity.getYRot();
    }

    @Override
    public boolean grounded() {
        MovementView movement = movement();
        return movement == null ? entity.onGround() : movement.isGrounded();
    }

    @Override
    public Vector3f position() {
        return new Vector3f((float) entity.getX(), (float) entity.getY(), (float) entity.getZ());
    }

    // ---- MovementHost: zero when there is no mover, never a guess dressed as a fact ----

    @Override
    public Vector3f movementVelocity(Vector3f dest) {
        MovementView movement = movement();
        return movement == null ? dest.set(estimated) : movement.velocity(dest);
    }

    @Override
    public float movementHorizontalSpeed() {
        MovementView movement = movement();
        return movement == null ? smoothedSpeed : movement.horizontalSpeed();
    }

    @Override
    public float movementMaxSpeed() {
        MovementView movement = movement();
        return movement == null ? 0f : movement.maxSpeed();
    }

    @Override
    public String movementModeId() {
        MovementView movement = movement();
        return movement == null ? "" : movement.modeId();
    }

    @Override
    public boolean movementGrounded() {
        return grounded();
    }

    @Override
    public boolean movementFalling() {
        MovementView movement = movement();
        return movement == null
                ? !entity.onGround() && estimated.y < -0.1f
                : movement.isFalling();
    }

    /**
     * From the mover when there is one, and from vanilla's own swim flag when there is not.
     *
     * <p>The fallback is the same bargain the rest of this class makes: an entity with no
     * EntityStudio mover still animates, off whatever the vanilla entity already knows about itself.
     * {@code isSwimming} rather than {@code isInWater} because the former is vanilla's "actually
     * swimming" and the latter is true of anything standing in a puddle.
     */
    @Override
    public boolean movementSwimming() {
        MovementView movement = movement();
        return movement == null ? entity.isSwimming() : movement.isSwimming();
    }

    @Override
    public Vector3f movementGroundNormal(Vector3f dest) {
        MovementView movement = movement();
        return movement == null ? dest.set(0f, 1f, 0f) : movement.groundNormal(dest);
    }

    @Override
    public float controlYaw() {
        MovementView movement = movement();
        return movement == null ? entity.getYRot() : movement.controlYaw();
    }
}
