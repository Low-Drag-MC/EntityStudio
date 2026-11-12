package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.VanillaHits;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * <b>Minecraft's aiming, refined against our colliders</b> — doc 28 §5.
 *
 * <h2>Why here, and only here</h2>
 *
 * <p>This one helper is <b>every</b> vanilla path that asks "what did this line hit": an arrow and a
 * snowball reach it through {@code getHitResult}, and the crosshair — which is also melee's target —
 * reaches it from {@code GameRenderer.pick}. And it does both phases in one method: a broad phase
 * ({@code level.getEntities(box)}) and then one {@code aabb.clip} per candidate. So refining it
 * refines everything aimed, in one place.
 *
 * <p>⚠️ <b>It also fixes the broad phase, which the narrow one alone could not.</b> A wing that
 * sticks out beyond the body's box means the body is not even returned by
 * {@code level.getEntities} — so a mixin that only replaced the per-entity {@code clip} would never
 * be asked about it. Our own cast starts from the broad phase inwards, over the collision world's
 * own tree, so a volume outside the body's box is found normally.
 *
 * <p>⚠️ <b>Vanilla's answer is kept and compared, not replaced.</b> Most entities in the world have
 * no colliders at all and vanilla is the only one who knows about them; and where both answer, the
 * nearer one is the true one. Cancelling vanilla outright would make every ordinary mob unshootable
 * near a prefab.
 *
 * <h2>Two overloads, two implementations</h2>
 *
 * <p>They are not each other's delegates — one carries a {@code distance} and the other an
 * {@code inflationAmount}, and each has its own loop. Both are hooked, because the first is what a
 * player's crosshair uses and the second is what everything thrown uses; hooking one would have made
 * the feature work for exactly half the ways to hit something.
 */
@Mixin(ProjectileUtil.class)
public class ProjectileUtilMixin {

    /**
     * The crosshair's overload — {@code GameRenderer.pick}, and so melee's target too.
     *
     * <p>The {@code distance} argument is a squared reach vanilla uses to reject a hit that is too
     * far, and nothing is done with it here because <b>the caller re-checks, twice</b>. Read from
     * {@code GameRenderer.pick(Entity, double, double, float)}: the segment handed in is already cut
     * to the longer of the two ranges, the entity answer is kept only when it is nearer than the
     * block the same look already hit ({@code entityhitresult.getLocation().distanceToSqr(vec3) <
     * d2}), and whatever survives goes through {@code filterHitResult(..., entityInteractionRange)},
     * which turns anything out of reach into a miss. So a collider cannot be picked through a wall
     * or beyond arm's length, and re-deriving vanilla's shrinking budget here would only be a second
     * version of that rule to keep in step.
     *
     * <p>⚠️ This overload's result <b>does</b> carry the true clip point, so it is the one thing
     * measured directly — unlike the thrown one below.
     */
    @Inject(
            method = "getEntityHitResult(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;"
                    + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;"
                    + "Ljava/util/function/Predicate;D)Lnet/minecraft/world/phys/EntityHitResult;",
            at = @At("RETURN"),
            cancellable = true)
    private static void entitystudio$aimAtColliders(
            Entity shooter,
            Vec3 startVec,
            Vec3 endVec,
            AABB boundingBox,
            Predicate<Entity> filter,
            double distance,
            CallbackInfoReturnable<EntityHitResult> callback) {
        entitystudio$refine(shooter, startVec, endVec, filter, callback, -1f);
    }

    /** Where an entity answered by its volumes is, as far as vanilla's box test knows: nowhere. */
    private static final AABB ENTITYSTUDIO$NOWHERE = new AABB(0, -1.0E9, 0, 0, -1.0E9, 0);

    /**
     * <b>Precise first</b> (doc 41 §18 #5): an entity whose live volumes answer the aim is not tested
     * as a box — its volumes are, through the RETURN hook. Without this vanilla's box around a
     * humanoid always wins (it is met before any limb inside it) and the part is never known.
     */
    @WrapOperation(
            method = "getEntityHitResult(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;"
                    + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;"
                    + "Ljava/util/function/Predicate;D)Lnet/minecraft/world/phys/EntityHitResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;"))
    private static AABB entitystudio$boxUnlessPrecise(Entity entity, Operation<AABB> original) {
        return VanillaHits.aimsAtVolumes(entity) ? ENTITYSTUDIO$NOWHERE : original.call(entity);
    }

    /** The same for the thrown overload. */
    @WrapOperation(
            method = "getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;"
                    + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;"
                    + "Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)"
                    + "Lnet/minecraft/world/phys/EntityHitResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;"))
    private static AABB entitystudio$boxUnlessPreciseThrown(Entity entity, Operation<AABB> original) {
        return VanillaHits.aimsAtVolumes(entity) ? ENTITYSTUDIO$NOWHERE : original.call(entity);
    }

    /** The thrown overload — arrows, snowballs, tridents, anything through {@code getHitResult}. */
    @Inject(
            method = "getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;"
                    + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;"
                    + "Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)"
                    + "Lnet/minecraft/world/phys/EntityHitResult;",
            at = @At("RETURN"),
            cancellable = true)
    private static void entitystudio$aimAtCollidersThrown(
            Level level,
            Entity projectile,
            Vec3 startVec,
            Vec3 endVec,
            AABB boundingBox,
            Predicate<Entity> filter,
            float inflationAmount,
            CallbackInfoReturnable<EntityHitResult> callback) {
        entitystudio$refine(projectile, startVec, endVec, filter, callback, inflationAmount);
    }

    /**
     * Replaces vanilla's answer only when a collider was met sooner — and, for a thrown one, remembers
     * where it met the target, so the damage it deals next names the part (doc 41 §8.5).
     *
     * <p>⚠️ Strictly sooner. A body whose collider and whose own box are both on the line would
     * otherwise flip between the two on rounding, and the hit location is what an arrow sticks at.
     *
     * @param inflation the thrown overload's inflation, or a negative number for the crosshair one —
     *                  see {@link #entitystudio$vanillaDistanceSqr}
     */
    private static void entitystudio$refine(
            Entity shooter,
            Vec3 startVec,
            Vec3 endVec,
            Predicate<Entity> filter,
            CallbackInfoReturnable<EntityHitResult> callback,
            float inflation) {
        boolean thrown = inflation >= 0f;
        HitResult ours = VanillaHits.nearest(shooter, startVec, endVec, filter, thrown);
        EntityHitResult vanilla = callback.getReturnValue();
        if (ours != null
                && (vanilla == null
                        || entitystudio$vanillaDistanceSqr(vanilla, startVec, endVec, inflation)
                                > startVec.distanceToSqr(ours.impactPoint()))) {
            callback.setReturnValue(new EntityHitResult(ours.entity(), ours.impactPoint()));
            if (thrown) {
                VanillaHits.aimed(shooter, ours);
            }
            return;
        }
        // ⚠️ Only a thrown one remembers where it met: its damage follows in this same tick. The
        // crosshair's pick is the client's, and a swing is found again on the server (VanillaHits.onAttack).
        if (thrown) {
            VanillaHits.aimed(
                    shooter,
                    vanilla == null ? null : VanillaHits.bodyHit(vanilla.getEntity(), startVec, endVec, inflation));
        }
    }

    /**
     * How far along the line vanilla's own answer really was.
     *
     * <h2>⚠️ The thrown overload throws its hit location away</h2>
     *
     * <p>It ends with {@code new EntityHitResult(entity)} — the one-argument constructor, which fills
     * the location in as {@code entity.position()}: <b>the target's feet</b>, not where the line met
     * it. The crosshair overload uses the two-argument one and keeps the clip point.
     *
     * <p>So asking a returned {@code EntityHitResult} where it was hit gives two different kinds of
     * answer depending on which overload made it, and comparing a collider against the wrong one
     * decides hits wrongly in both directions. An arrow shot downward at something standing below
     * measures four blocks to the feet and one to the box it actually clipped: a collider two blocks
     * along then looks nearer than a body vanilla met first, and takes the hit off it — visibly, as
     * an arrow passing through one thing to strike another.
     *
     * <p>Recomputed here rather than worked around, with vanilla's own inflation, so the two answers
     * are measured the same way.
     */
    private static double entitystudio$vanillaDistanceSqr(
            EntityHitResult vanilla, Vec3 startVec, Vec3 endVec, float inflation) {
        if (inflation < 0f) {
            return startVec.distanceToSqr(vanilla.getLocation()); // already the clip point
        }
        AABB box = vanilla.getEntity().getBoundingBox().inflate(inflation);
        return box.clip(startVec, endVec)
                .map(startVec::distanceToSqr)
                // no clip means the segment started inside the box, which vanilla treats as here
                .orElse(0.0);
    }
}
