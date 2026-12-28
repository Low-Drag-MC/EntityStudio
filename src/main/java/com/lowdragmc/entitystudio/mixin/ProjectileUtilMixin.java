package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.VanillaHits;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Minecraft's aiming, refined against our colliders (doc 28 §5).
 *
 * <p>This one helper is every vanilla path that asks "what did this line hit": arrows through their own
 * {@code findHitEntity}, snowballs through {@code getHitResult}, and the crosshair (also melee's target) from
 * {@code GameRenderer.pick}. It does both phases in one method, a broad phase ({@code level.getEntities(box)}) and one
 * {@code aabb.clip} per candidate, so refining it refines everything aimed, in one place.
 *
 * <p>It also fixes the broad phase, which the narrow one alone could not: a wing sticking out past the body's box means
 * {@code level.getEntities} does not even return the body, so a mixin replacing only the per-entity {@code clip} would
 * never be asked about it. Our own cast runs over the collision world's own tree, so a volume outside the body's box
 * is found normally.
 *
 * <p>Vanilla's answer is kept and compared, not replaced. Most entities have no colliders and only vanilla knows about
 * them, and where both answer the nearer one is the true one; cancelling vanilla would make every ordinary mob
 * unshootable near a prefab.
 *
 * <p>Both overloads are hooked. They do not delegate to each other (one carries a {@code distance}, the other an
 * {@code inflationAmount}, each with its own loop): the first is the crosshair's and the second everything thrown, so
 * hooking one would cover half the ways to hit something.
 */
@Mixin(ProjectileUtil.class)
public class ProjectileUtilMixin {

    /**
     * The crosshair's overload: {@code GameRenderer.pick}, and so melee's target too.
     *
     * <p>{@code distance} is a squared reach vanilla uses to reject a hit that is too far, and it is ignored here
     * because the caller re-checks, twice. In {@code GameRenderer.pick} the segment handed in is already cut to the
     * longer of the two ranges, the entity answer is kept only when it is nearer than the block the same look hit, and
     * whatever survives goes through {@code filterHitResult(..., entityInteractionRange)}, which turns anything out of
     * reach into a miss. So a collider cannot be picked through a wall or beyond arm's length, and re-deriving
     * vanilla's shrinking budget here would be a second version of that rule to keep in step.
     *
     * <p>This overload's result carries the true clip point, so it is measured directly, unlike the thrown one below.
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
     * Precise first (doc 41 §18 #5): an entity whose live volumes answer the aim is not tested as a box; its volumes
     * are, through the RETURN hook. Without this vanilla's box around a humanoid always wins (it is met before any limb
     * inside it) and the part is never known.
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

    /** The thrown overload: arrows and tridents, and anything through {@code getHitResult}. */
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
        // it ends at the block it met, which for a ship's is where that stands among the ship's
        Vec3 end = Ships.inWorld(level, endVec);
        entitystudio$refine(projectile, startVec, end, filter, callback, inflationAmount);
    }

    /**
     * Replaces vanilla's answer only when a collider was met sooner, and for a thrown one remembers where it met the
     * target, so the damage it deals next names the part (doc 41 §8.5).
     *
     * <p>Strictly sooner: a body whose collider and own box are both on the line would otherwise flip between the two
     * on rounding, and the hit location is what an arrow sticks at.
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
        // Only a thrown one remembers where it met: its damage follows in this same tick. The crosshair's pick is
        // the client's, and a swing is found again on the server (VanillaHits.onAttack).
        if (thrown) {
            VanillaHits.aimed(
                    shooter,
                    vanilla == null ? null : VanillaHits.bodyHit(vanilla.getEntity(), startVec, endVec, inflation));
        }
    }

    /**
     * How far along the line vanilla's own answer really was.
     *
     * <p>The thrown overload throws its hit location away: it ends with the one-argument
     * {@code new EntityHitResult(entity)}, which fills the location in as {@code entity.position()}, the target's feet,
     * not where the line met it. The crosshair overload keeps the clip point. Comparing a collider against the feet
     * decides hits wrongly both ways: an arrow shot down at something below measures four blocks to the feet and one to
     * the box it clipped, so a collider two blocks along looks nearer than a body vanilla met first and takes the hit
     * off it — an arrow passing through one thing to strike another.
     *
     * <p>Recomputed with vanilla's own inflation, so the two answers are measured the same way.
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

    private static final String ENTITYSTUDIO$GET_HIT_RESULT = "getHitResult(Lnet/minecraft/world/phys/Vec3;"
            + "Lnet/minecraft/world/entity/Entity;Ljava/util/function/Predicate;Lnet/minecraft/world/phys/Vec3;"
            + "Lnet/minecraft/world/level/Level;FLnet/minecraft/world/level/ClipContext$Block;)"
            + "Lnet/minecraft/world/phys/HitResult;";

    /**
     * A thrown thing's look for blocks — a snowball's, a potion's, a fireball's, a bobber's, a brush's — stops at a
     * buildable collider's face as at a block's (doc 83 §3.10). The entities are looked for only up to it.
     */
    @WrapOperation(
            method = ENTITYSTUDIO$GET_HIT_RESULT,
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)"
                                    + "Lnet/minecraft/world/phys/BlockHitResult;"))
    private static BlockHitResult entitystudio$surfacesAsBlocks(
            Level level,
            ClipContext context,
            Operation<BlockHitResult> original,
            @Local(argsOnly = true) Entity projectile) {
        BlockHitResult vanilla = original.call(level, context);
        return BuildableSurfaces.anywhere()
                ? BuildableSurfaces.struck(projectile, context.getFrom(), context.getTo(), vanilla)
                : vanilla;
    }

    /**
     * Nor is the surface's own collider hit: the look for entities runs up to the face, and meets the collider right
     * there, so the entity the surface is on would be struck after all.
     */
    @WrapOperation(
            method = ENTITYSTUDIO$GET_HIT_RESULT,
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/projectile/ProjectileUtil;getEntityHitResult("
                                    + "Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;"
                                    + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;"
                                    + "Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)"
                                    + "Lnet/minecraft/world/phys/EntityHitResult;"))
    private static EntityHitResult entitystudio$notTheSurfacesEntity(
            Level level,
            Entity projectile,
            Vec3 from,
            Vec3 to,
            AABB box,
            Predicate<Entity> filter,
            float margin,
            Operation<EntityHitResult> original) {
        EntityHitResult hit = original.call(level, projectile, from, to, box, filter, margin);
        return BuildableSurfaces.metAsFace(projectile, hit) ? null : hit;
    }
}
