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
 * them protected or private because only {@code move} calls them, and a body whose up is not the
 * world's is not moved by {@code move}.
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

    // ---- footsteps and their vibrations ----

    @Invoker("getMovementEmission")
    Entity.MovementEmission entitystudio$getMovementEmission();

    @Invoker("isStateClimbable")
    boolean entitystudio$isStateClimbable(BlockState state);

    @Invoker("vibrationAndSoundEffectsFromBlock")
    boolean entitystudio$vibrationAndSoundEffectsFromBlock(BlockPos pos, BlockState state, boolean playStepSound,
                                                          boolean broadcastGameEvent, Vec3 entityPos);

    /** Where the next step falls, as walked distance — the method, which works it out from here. */
    @Invoker("nextStep")
    float entitystudio$nextStep();

    /** Where the next step falls — the field. */
    @Accessor("nextStep")
    float entitystudio$nextStepAt();

    @Accessor("nextStep")
    void entitystudio$setNextStepAt(float at);

    @Invoker("waterSwimSound")
    void entitystudio$waterSwimSound();

    @Invoker("processFlappingMovement")
    void entitystudio$processFlappingMovement();

    // ---- the fire checks at the end of a move ----

    @Invoker("getFireImmuneTicks")
    int entitystudio$getFireImmuneTicks();

    @Invoker("playEntityOnFireExtinguishedSound")
    void entitystudio$playEntityOnFireExtinguishedSound();
}
