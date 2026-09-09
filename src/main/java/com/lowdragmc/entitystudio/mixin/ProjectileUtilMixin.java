package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.collision.VanillaHits;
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

import java.util.function.Predicate;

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
     * <p>The {@code distance} argument is a squared reach that vanilla uses to reject a hit that is
     * too far; the caller re-checks it afterwards, so nothing is needed here beyond being nearer
     * than what vanilla found.
     */
    @Inject(
            method = "getEntityHitResult(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;"
                    + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;"
                    + "Ljava/util/function/Predicate;D)Lnet/minecraft/world/phys/EntityHitResult;",
            at = @At("RETURN"), cancellable = true)
    private static void entitystudio$aimAtColliders(
            Entity shooter, Vec3 startVec, Vec3 endVec, AABB boundingBox,
            Predicate<Entity> filter, double distance,
            CallbackInfoReturnable<EntityHitResult> callback) {
        entitystudio$refine(shooter, startVec, endVec, filter, callback);
    }

    /** The thrown overload — arrows, snowballs, tridents, anything through {@code getHitResult}. */
    @Inject(
            method = "getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;"
                    + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;"
                    + "Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)"
                    + "Lnet/minecraft/world/phys/EntityHitResult;",
            at = @At("RETURN"), cancellable = true)
    private static void entitystudio$aimAtCollidersThrown(
            Level level, Entity projectile, Vec3 startVec, Vec3 endVec, AABB boundingBox,
            Predicate<Entity> filter, float inflationAmount,
            CallbackInfoReturnable<EntityHitResult> callback) {
        entitystudio$refine(projectile, startVec, endVec, filter, callback);
    }

    /**
     * Replaces vanilla's answer only when a collider was met sooner.
     *
     * <p>⚠️ Strictly sooner. A body whose collider and whose own box are both on the line would
     * otherwise flip between the two on rounding, and the hit location is what an arrow sticks at.
     */
    private static void entitystudio$refine(Entity shooter, Vec3 startVec, Vec3 endVec,
                                            Predicate<Entity> filter,
                                            CallbackInfoReturnable<EntityHitResult> callback) {
        VanillaHits.Hit ours = VanillaHits.nearest(shooter, startVec, endVec, filter);
        if (ours == null) {
            return;
        }
        EntityHitResult vanilla = callback.getReturnValue();
        if (vanilla != null
                && startVec.distanceToSqr(vanilla.getLocation()) <= ours.distanceSqr()) {
            return;
        }
        callback.setReturnValue(new EntityHitResult(ours.entity(), ours.location()));
    }
}
