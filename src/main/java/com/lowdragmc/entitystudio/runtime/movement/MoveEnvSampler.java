package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;

/**
 * Reads the world once per tick into a {@link MoveEnv}, so the solver never has to.
 *
 * <p>The whole of the world's influence on movement passes through here, which is what makes the
 * solver a pure function and therefore replayable. It is also the only place that has to know
 * Minecraft's shape, so a change to how friction is looked up is a change to one method.
 */
public final class MoveEnvSampler {

    private MoveEnvSampler() {
    }

    /**
     * Fluid depth, read from the world rather than from the entity's own per-tick cache.
     *
     * <p><b>{@code Entity.getFluidHeight} could not be used here.</b> It returns a value computed
     * once per tick in {@code baseTick} and cached on the entity; nothing recomputes it when
     * something repositions the body. A replay does exactly that — it restores an old position and
     * re-samples at each step — so every replayed tick saw one frozen sample taken at the entity's
     * real, current position, no matter where the replay had actually put it. Rolling back from dry
     * land into water replayed the dry ticks as submerged and vice versa: the wrong mode, the wrong
     * acceleration, and a client that then disagrees with the server by metres. Everything else this
     * sampler reads is re-read correctly, which is why the problem was invisible.
     *
     * <p>The arithmetic is vanilla's own, from {@code updateFluidHeightAndDoFluidPushing}: the
     * greatest fluid surface overlapping the body's box, measured from the bottom of that box. Only
     * the measurement is copied — the pushing, the splash and the fall-distance reset stay where
     * they are, because a sampler that had side effects would fire them once per replayed tick.
     */
    private static void sampleFluid(Entity entity, MoveEnv env) {
        AABB box = entity.getBoundingBox().deflate(0.001);
        int minX = Mth.floor(box.minX);
        int maxX = Mth.ceil(box.maxX);
        int minY = Mth.floor(box.minY);
        int maxY = Mth.ceil(box.maxY);
        int minZ = Mth.floor(box.minZ);
        int maxZ = Mth.ceil(box.maxZ);

        double water = 0.0;
        double lava = 0.0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = minX; x < maxX; x++) {
            for (int y = minY; y < maxY; y++) {
                for (int z = minZ; z < maxZ; z++) {
                    at.set(x, y, z);
                    FluidState fluid = entity.level().getFluidState(at);
                    if (fluid.isEmpty()) {
                        continue;
                    }
                    double surface = y + fluid.getHeight(entity.level(), at);
                    if (surface < box.minY) {
                        continue;
                    }
                    double depth = surface - box.minY;
                    if (fluid.is(FluidTags.LAVA)) {
                        lava = Math.max(lava, depth);
                    } else if (fluid.is(FluidTags.WATER)) {
                        water = Math.max(water, depth);
                    }
                }
            }
        }
        env.fluidHeight = (float) Math.max(water, lava);
        env.inLava = lava > 0.0;
    }

    public static void sample(Entity entity, MoveEnv env, MoveSettings settings) {
        env.reset();

        BlockPos below = BlockPos.containing(entity.getX(),
                entity.getBoundingBox().minY - 0.5000001, entity.getZ());
        var state = entity.level().getBlockState(below);
        env.groundFriction = state.getBlock().getFriction();
        // getBlockSpeedFactor is protected; the block below already tells us what we need, and
        // vanilla applies its own factor inside move() anyway — this is only for the target speed
        env.blockSpeedFactor = state.is(net.minecraft.world.level.block.Blocks.SOUL_SAND) ? 0.4f
                : state.is(net.minecraft.world.level.block.Blocks.HONEY_BLOCK) ? 0.4f : 1f;

        sampleFluid(entity, env);

        env.stepHeight = entity.maxUpStep();

        // Attributes exist on LivingEntity only. A plain Entity has none — no gravity attribute, no
        // movement speed — so the authored settings are the whole answer for it, which is why they
        // are the fallback rather than a hard-coded number.
        if (entity instanceof LivingEntity living) {
            env.gravity = (float) (living.getGravity() * 20.0 * 20.0);
            var speed = living.getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null) {
                env.maxSpeed = (float) speed.getValue() * 20f;
            }
            env.climbable = living.onClimbable();
        } else {
            // gravity keeps whatever reset() put there, which is vanilla's. It used to be spelled
            // "0 when terminalVelocity is 0", which quietly made a falling mode's speed cap double
            // as a gravity switch — two meanings for one number, and the second one invisible.
            // Turning gravity off is isNoGravity(), just below.
            env.maxSpeed = settings.maxWalkSpeed;
        }
        if (entity.isNoGravity()) {
            env.gravity = 0f;
        }
        // scaffolding and ladders are climbable for anything, not just living entities
        if (!env.climbable) {
            var at = entity.level().getBlockState(entity.blockPosition());
            env.climbable = at.is(Blocks.SCAFFOLDING) || at.is(net.minecraft.tags.BlockTags.CLIMBABLE);
        }
    }
}
