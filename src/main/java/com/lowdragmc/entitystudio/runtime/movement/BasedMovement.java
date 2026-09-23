package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.core.movement.MovementBaseResolver;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>Finds what a body is standing on</b> — the world half of Unreal's based movement, which is all
 * that is left of it here.
 *
 * <p>The <i>carrying</i> used to be here too, as a sampled velocity differenced from the platform's
 * position between ticks. It is gone: {@code MoveState} stores a body's location relative to its
 * base, so being carried is what {@code MoveState.updateCurrentMovementBase} already does — and
 * that version turns a rider with a turning platform, which a velocity cannot express at all.
 *
 * <h2>⚠️ Minecraft has no moving platforms, so this is about ours</h2>
 *
 * <p>Vanilla carries nothing: stand on a boat and it slides out from under you. Almost nothing in
 * the game is even standable — {@code canBeCollidedWith} is false for every mob, and
 * {@code ColliderPartEntity} says no on purpose. What <b>is</b> standable and can move under its own
 * power is a boat, a shulker, and anything an EntityStudio mover has been mounted on with
 * {@code CONTROL}, which is the case this exists for: a prefab driving a boat is a moving platform,
 * and until now a body standing on one was left behind.
 *
 * <p>⚠️⚠️ So this deliberately does <b>not</b> look for a base under every body in the world every
 * tick. It asks only when the body is standing on something, and the query is one small box.
 */
public final class BasedMovement implements MovementBaseResolver {

    /** How far below the feet to look for something to stand on. */
    private static final double REACH = 0.08;

    /**
     * An entity, seen as something to stand on.
     *
     * <p>⚠️ Reused rather than allocated per tick, and it is <b>handed to the state</b>, which keeps
     * the reference. That is safe only because there is one of these per mover and the state's copy
     * is compared by {@link MovementBase#id()}, never by identity — see
     * {@code MoveState.isOnMovementBase}.
     */
    private static final class EntityBase implements MovementBase {

        private Entity entity;

        EntityBase(Entity entity) {
            this.entity = entity;
        }

        @Override
        public int id() {
            return entity.getId();
        }

        @Override
        public boolean isValidBase() {
            return entity.isAlive();
        }

        @Override
        public double baseX() {
            return entity.getX();
        }

        @Override
        public double baseY() {
            return entity.getY();
        }

        @Override
        public double baseZ() {
            return entity.getZ();
        }

        /**
         * ⚠️ {@code getYRot()}, which on a boat is the way it points and on a living entity is where
         * its <b>head</b> is looking. That is the honest reading of "which way does this thing
         * face": a mob's body angle is {@code yBodyRot}, it is not replicated, and every client
         * re-derives it from the direction it sees the mob travelling — so basing a rider's facing
         * on it would give every watcher a different answer.
         */
        @Override
        public float baseYaw() {
            return entity.getYRot();
        }
    }

    @Nullable
    private EntityBase found;
    @Nullable
    private Level resolveIn;

    /**
     * What {@code body} is standing on, or null.
     *
     * @param grounded whether the body is standing on anything at all. Nothing is looked for in the
     *                 air, which is both right and what keeps this off the hot path for every
     *                 falling body in the world
     */
    @Nullable
    public MovementBase find(@Nullable Entity body, boolean grounded) {
        resolveIn = body == null ? null : body.level();
        Entity base = grounded && body != null ? findBase(body) : null;
        if (base == null) {
            found = null;
            return null;
        }
        if (found == null) {
            found = new EntityBase(base);
        } else {
            found.entity = base;
        }
        return found;
    }

    /**
     * Turns an id from a decoded state back into a base — see {@link MovementBaseResolver}.
     *
     * <p>⚠️ In the level the last {@link #find} was made against, which is the mover's own. There is
     * no global "entity 57"; ids are per level, and resolving one in the wrong dimension would
     * attach a body to whatever happened to share the number.
     */
    @Nullable
    @Override
    public MovementBase resolve(int id) {
        return resolveIn == null ? null : resolve(resolveIn, id);
    }

    /**
     * The same lookup in a level given outright — for a caller that needs a base before this tick's
     * {@link #find} has said which level the mover is in: a base-relative request is applied before
     * the tick that finds the floor.
     */
    @Nullable
    public MovementBase resolve(Level level, int id) {
        Entity base = level.getEntity(id);
        if (base == null || !base.isAlive()) {
            return null;
        }
        if (found != null && found.entity == base) {
            return found;
        }
        // ⚠️ A separate object, not `found` rewritten: `find` may have already answered for this
        // tick, and overwriting its entity would silently move the body onto the platform it is
        // being re-attached to historically rather than the one it is standing on now.
        return new EntityBase(base);
    }

    /**
     * The collidable entity directly under {@code body}, or null.
     *
     * <p>A thin box just below the feet: anything overlapping it is something the body is resting
     * on. ⚠️ The <b>first</b> of them, not the nearest — a body bridging two platforms is standing
     * on both and there is no right answer, so this picks one and keeps picking it, which at least
     * does not flicker between them.
     */
    @Nullable
    private Entity findBase(Entity body) {
        AABB box = body.getBoundingBox();
        AABB feet = new AABB(box.minX, box.minY - REACH, box.minZ, box.maxX, box.minY, box.maxZ);
        List<Entity> under = body.level().getEntities(body, feet, Entity::canBeCollidedWith);
        if (under.isEmpty()) {
            return null;
        }
        Entity previous = found == null ? null : found.entity;
        for (Entity candidate : under) {
            if (candidate == previous) {
                return candidate;   // keep the one we already had, so a tie does not flicker
            }
        }
        return under.getFirst();
    }
}
