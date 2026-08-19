package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;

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

        env.fluidHeight = (float) Math.max(entity.getFluidHeight(net.minecraft.tags.FluidTags.WATER),
                entity.getFluidHeight(net.minecraft.tags.FluidTags.LAVA));
        env.inLava = entity.getFluidHeight(net.minecraft.tags.FluidTags.LAVA) > 0;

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
