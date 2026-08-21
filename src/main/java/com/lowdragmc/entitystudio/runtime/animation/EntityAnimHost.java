package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementView;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * One entity, as something an animation graph can ask questions about.
 *
 * <p><b>Two sources, one answer, and now one <i>type</i>.</b> When the entity has a movement
 * component the numbers come from it, first-hand: it computed them, so there is nothing to estimate.
 * When it does not — a vanilla mob wearing a prefab, an entity moved by something else entirely —
 * they come from an {@link ObservedMovement}, which is the same interface recovered from where the
 * entity is seen to be.
 *
 * <p>That the fallback is a {@link MovementView} rather than a second set of methods is the point.
 * This class used to carry a {@code movementXxx()} for every question with a
 * {@code movement == null ? estimate : real} inside each one — nine places to keep in step, and
 * every new question a tenth. {@link #view()} answers it once.
 *
 * <p>Keyed on {@code Entity}, not on this project's own entity type, because the thing being
 * animated is now routinely something we did not write.
 */
public final class EntityAnimHost implements AnimHost {

    private final Entity entity;
    private final ObservedMovement observed;

    public EntityAnimHost(Entity entity) {
        this.entity = entity;
        this.observed = new ObservedMovement(entity);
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
     * <b>What everything reads.</b> The entity's own mover when it has one, and an estimate when it
     * does not — never null, so no caller has to decide what to do about that.
     */
    public MovementView view() {
        MovementView movement = movement();
        return movement == null ? observed : movement;
    }

    /** Samples the position, once per tick. Only meaningful while there is no real mover. */
    public void updateOnTick() {
        observed.sampleOnTick();
    }

    /** Smooths what was sampled, for display. Per frame. */
    public void update(float dt) {
        observed.smooth(dt);
    }

    /**
     * Fills the derived half of the context (design doc 16 §2.2).
     *
     * <p>Derived rather than replicated, either way: every client already has what these come from,
     * so sending them would spend bandwidth to create a second source of truth that can disagree
     * with the first.
     */
    public void derive(AnimContext context) {
        MovementView movement = view();
        context.setFloat(AnimContext.SPEED, movement.horizontalSpeed());
        context.setFloat(AnimContext.VERTICAL_SPEED, movement.verticalSpeed());
        // a mover with no legs has no opinion about floors, and false is the honest answer rather
        // than an error — the same shape every reader of CharacterMovementView uses
        context.setBool(AnimContext.GROUNDED,
                movement instanceof CharacterMovementView legs && legs.isGrounded());
        context.setBool(AnimContext.FALLING,
                movement instanceof CharacterMovementView legs && legs.isFalling());
        context.setBool(AnimContext.IN_WATER, entity.isInWater());
    }

    // ---- AnimHost ----

    @Override
    public Vector3f velocity() {
        return view().velocity(new Vector3f());
    }

    @Override
    public float yaw() {
        return entity.getYRot();
    }

    @Override
    public boolean grounded() {
        return view() instanceof CharacterMovementView legs && legs.isGrounded();
    }

    @Override
    public Vector3f position() {
        return new Vector3f((float) entity.getX(), (float) entity.getY(), (float) entity.getZ());
    }
}
