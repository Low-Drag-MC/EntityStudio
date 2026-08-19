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
 * <p>The estimate is worth describing because it is not a difference of positions. A client entity
 * does not move smoothly: the server sends its position every couple of ticks and the client
 * applies it in one step, so a per-frame delta is a run of zeros punctuated by a jump, and
 * differencing it measures the packet rate rather than the speed — it read 0.5 for something
 * genuinely moving at 4. Accumulating over a window longer than the packet interval turns it back
 * into a velocity, and a low-pass keeps the step between windows from reaching the blend as a step.
 *
 * <p>Keyed on {@code Entity}, not on this project's own entity type, because the thing being
 * animated is now routinely something we did not write.
 */
public final class EntityAnimHost implements MovementHost {

    /**
     * How long position deltas accumulate before they become a velocity.
     *
     * <p>Longer than the server's position update interval, or the answer is the packet rate.
     */
    private static final float VELOCITY_WINDOW = 0.25f;

    private final Entity entity;

    private double windowX, windowY, windowZ;
    private float windowTime;
    private boolean hasWindow;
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
     * Advances the fallback estimate. Cheap and unconditional: an entity that gains a movement
     * component mid-flight should not also gain a stale window.
     */
    public void update(float dt) {
        if (!hasWindow) {
            windowX = entity.getX();
            windowY = entity.getY();
            windowZ = entity.getZ();
            windowTime = 0f;
            hasWindow = true;
        }
        windowTime += dt;
        if (windowTime >= VELOCITY_WINDOW) {
            estimated.set((float) ((entity.getX() - windowX) / windowTime),
                    (float) ((entity.getY() - windowY) / windowTime),
                    (float) ((entity.getZ() - windowZ) / windowTime));
            windowX = entity.getX();
            windowY = entity.getY();
            windowZ = entity.getZ();
            windowTime = 0f;
        }
        float horizontal = (float) Math.sqrt(estimated.x * estimated.x + estimated.z * estimated.z);
        smoothedSpeed += (horizontal - smoothedSpeed) * Math.min(1f, dt * 8f);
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
