package com.lowdragmc.entitystudio.runtime.movement;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.List;

/**
 * <b>What a body is standing on, and how fast it is moving</b> — Unreal's
 * {@code FBasedMovementInfo} / {@code UpdateBasedMovement}, reduced to the one number the solver
 * wants.
 *
 * <h2>⚠️ Minecraft has no moving platforms, so this is about ours</h2>
 *
 * <p>Vanilla carries nothing: stand on a boat and it slides out from under you. Almost nothing in
 * the game is even standable — {@code canBeCollidedWith} is false for every mob, and
 * {@code ColliderPartEntity} says no on purpose. What <b>is</b> standable and can move under its
 * own power is a boat, a shulker, and anything an EntityStudio mover has been mounted on with
 * {@code CONTROL}, which is the case this exists for: a prefab driving a boat is a moving platform,
 * and until now a body standing on one was left behind.
 *
 * <p>⚠️⚠️ So this deliberately does <b>not</b> look for a base under every body in the world every
 * tick. It asks only when the body is standing on something, and the query is one small box.
 *
 * <h2>⚠️ Rotation is not carried</h2>
 *
 * <p>Unreal turns a based character with its base ({@code bIgnoreBaseRotation}). We do not, and it
 * is a decision rather than an omission: in this project the facing has exactly one owner at a time
 * — that is what {@code turnBody}, the turn generators and the orientation policy are all about —
 * and a platform quietly turning a body would be a second one. A platform that should turn its
 * riders can say so from a script.
 */
public final class BasedMovement {

    /** How far below the feet to look for something to stand on. */
    private static final double REACH = 0.08;

    @Nullable
    private Entity base;
    private double lastX;
    private double lastY;
    private double lastZ;

    /**
     * Works out this tick's carry into {@code out}.
     *
     * @param grounded whether the body is standing on anything at all. Nothing is carried in the
     *                 air, which is both right and what keeps this off the hot path for every
     *                 falling body in the world
     * @param dt       seconds this tick covers
     */
    public void sample(@Nullable Entity body, boolean grounded, float dt, Vector3f out) {
        out.zero();
        Entity found = grounded && body != null && dt > 1e-6f ? findBase(body) : null;
        if (found == null) {
            base = null;
            return;
        }
        if (found != base) {
            // ⚠️ A base met for the first time carries nothing this tick: there is no previous
            // position to difference against, and inventing one from its velocity would make the
            // first tick of standing on a platform a lurch.
            base = found;
            remember(found);
            return;
        }
        out.set((float) ((found.getX() - lastX) / dt),
                (float) ((found.getY() - lastY) / dt),
                (float) ((found.getZ() - lastZ) / dt));
        remember(found);
    }

    /**
     * ⚠️ Subtracted as doubles and only the (small) difference narrowed, for the reason
     * {@code EntityMovementTarget} gives: a float cannot hold a Minecraft coordinate well enough to
     * subtract two of them.
     */
    private void remember(Entity found) {
        lastX = found.getX();
        lastY = found.getY();
        lastZ = found.getZ();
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
        for (Entity candidate : under) {
            if (candidate == base) {
                return candidate;   // keep the one we already had, so a tie does not flicker
            }
        }
        return under.getFirst();
    }
}
