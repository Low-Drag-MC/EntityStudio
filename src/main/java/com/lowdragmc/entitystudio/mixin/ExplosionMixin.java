package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.LineOfSight;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A blast's damage and knockback stopped by what hides a body from sight ({@link LineOfSight}: a scene's wall, a car's
 * body) as by a block (doc 83 §14). Vanilla counts the rays from points on the body to the blast's middle that no block
 * stops; a ray a collider stops counts as stopped. What the blast breaks is the blocks' business only.
 */
@Mixin(Explosion.class)
public abstract class ExplosionMixin {

    /** The entity the blast going off on this thread is from: its own colliders, round its middle, shield nothing. */
    @Unique
    private static final ThreadLocal<Entity> entitystudio$blasting = new ThreadLocal<>();

    @Shadow
    @Nullable
    public abstract Entity getDirectSourceEntity();

    /** Around the whole blast, as one blast can set off another inside it (an end crystal it strikes). */
    @WrapMethod(method = "explode")
    private void entitystudio$fromItsSource(Operation<Void> original) {
        Entity outer = entitystudio$blasting.get();
        entitystudio$blasting.set(Body.ownerOf(getDirectSourceEntity()));
        try {
            original.call();
        } finally {
            entitystudio$blasting.set(outer);
        }
    }

    /**
     * The body asked about now on this thread — the dragon for its head, as a part is its owner — while something that
     * hides from sight may stand in the box round it and the blast; null otherwise.
     */
    @Unique
    private static final ThreadLocal<Entity> entitystudio$shielded = new ThreadLocal<>();

    /** Once per body, not per ray: with nothing that hides in the box round it and the blast, each ray is vanilla's. */
    @WrapMethod(method = "getSeenPercent")
    private static float entitystudio$wallsNear(Vec3 middle, Entity struck, Operation<Float> original) {
        Entity outer = entitystudio$shielded.get();
        Entity owner = Body.ownerOf(struck);
        // vanilla's points on a body narrower than half a block stand off its +x and +z sides
        AABB reach = struck.getBoundingBox().minmax(new AABB(middle, middle)).inflate(0.5);
        entitystudio$shielded.set(
                LineOfSight.mayHide(struck.level(), reach, entitystudio$blasting.get(), owner) ? owner : null);
        try {
            return original.call(middle, struck);
        } finally {
            entitystudio$shielded.set(outer);
        }
    }

    @WrapOperation(
            method = "getSeenPercent",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private static BlockHitResult entitystudio$notThroughColliders(
            Level level, ClipContext ray, Operation<BlockHitResult> original) {
        BlockHitResult hit = original.call(level, ray);
        Entity shielded = entitystudio$shielded.get();
        // a hair short of the middle, not sight's tenth of a block: a creeper standing on a thin floor is that close
        if (hit.getType() != HitResult.Type.MISS
                || shielded == null
                || LineOfSight.nothingBetween(
                        level, ray.getFrom(), ray.getTo(), entitystudio$blasting.get(), shielded, 1.0E-3)) {
            return hit;
        }
        // not a miss is all getSeenPercent counts
        return new BlockHitResult(hit.getLocation(), hit.getDirection(), hit.getBlockPos(), false);
    }
}
