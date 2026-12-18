package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.LineOfSight;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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

    /** The cover for the body asked about now on this thread; null with nothing there. */
    @Unique
    private static final ThreadLocal<LineOfSight.Cover> entitystudio$cover = new ThreadLocal<>();

    /** A hair short of the middle, not sight's tenth of a block: a creeper standing on a thin floor is that close. */
    @Unique
    private static final double SLACK = 1.0E-3;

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
     * Once per body, not per ray: with nothing that hides between it and the blast — the hull of its points and the
     * blast's middle — each ray is vanilla's.
     */
    @WrapMethod(method = "getSeenPercent")
    private static float entitystudio$wallsNear(Vec3 middle, Entity struck, Operation<Float> original) {
        LineOfSight.Cover outer = entitystudio$cover.get();
        // vanilla's points on a body narrower than half a block stand off its +x and +z sides
        AABB points = struck.getBoundingBox().inflate(0.5);
        entitystudio$cover.set(LineOfSight.coverToward(
                struck.level(), points, middle, entitystudio$blasting.get(), Body.ownerOf(struck)));
        try {
            return original.call(middle, struck);
        } finally {
            entitystudio$cover.set(outer);
        }
    }

    /**
     * The colliders' shapes before the blocks: a ray one of them stops needs no walk through the blocks. The world after
     * them, for a ray the shapes cannot answer: a ray the blocks stop needs no query.
     */
    @WrapOperation(
            method = "getSeenPercent",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private static BlockHitResult entitystudio$notThroughColliders(
            Level level, ClipContext ray, Operation<BlockHitResult> original) {
        LineOfSight.Cover cover = entitystudio$cover.get();
        if (cover == null) {
            return original.call(level, ray);
        }
        Vec3 from = ray.getFrom();
        Vec3 to = ray.getTo();
        LineOfSight.Cover.Answer answer = cover.answer(from, to, SLACK);
        if (answer == LineOfSight.Cover.Answer.HIDDEN) {
            return entitystudio$stopped(to);
        }
        BlockHitResult blocks = original.call(level, ray);
        if (answer == LineOfSight.Cover.Answer.ASK
                && blocks.getType() == HitResult.Type.MISS
                && cover.worldHides(from, to, SLACK)) {
            return entitystudio$stopped(to);
        }
        return blocks;
    }

    /** Not a miss is all getSeenPercent counts. */
    @Unique
    private static BlockHitResult entitystudio$stopped(Vec3 to) {
        return new BlockHitResult(to, Direction.UP, BlockPos.containing(to), false);
    }
}
