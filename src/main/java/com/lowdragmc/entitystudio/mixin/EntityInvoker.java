package com.lowdragmc.entitystudio.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * The parts of {@code Entity.move} a turned body's sweep does itself (doc 43, R9.5): vanilla keeps
 * them protected because only {@code move} calls them, and a body whose up is not the world's is not
 * moved by {@code move}.
 */
@Mixin(Entity.class)
public interface EntityInvoker {

    @Invoker("checkFallDamage")
    void entitystudio$checkFallDamage(double y, boolean onGround, BlockState state, BlockPos pos);

    @Invoker("tryCheckInsideBlocks")
    void entitystudio$tryCheckInsideBlocks();

    @Accessor("stuckSpeedMultiplier")
    Vec3 entitystudio$stuckSpeedMultiplier();

    @Accessor("stuckSpeedMultiplier")
    void entitystudio$setStuckSpeedMultiplier(Vec3 multiplier);
}
