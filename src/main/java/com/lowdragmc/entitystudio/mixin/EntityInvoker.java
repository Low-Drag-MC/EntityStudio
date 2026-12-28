package com.lowdragmc.entitystudio.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * The parts of {@code Entity.move} a turned body's sweep does itself (doc 43, R9.5), and a body the physics moves (doc 61
 * §3.12): vanilla keeps them protected or private because only {@code move} calls them, and neither is moved by
 * {@code move}.
 */
@Mixin(Entity.class)
public interface EntityInvoker {

    @Invoker("checkFallDamage")
    void entitystudio$checkFallDamage(double y, boolean onGround, BlockState state, BlockPos pos);

    /** A move cut back from an edge — a sneaking player's ({@code Player} overrides it); anything else's as asked. */
    @Invoker("maybeBackOffFromEdge")
    Vec3 entitystudio$maybeBackOffFromEdge(Vec3 move, MoverType type);

    @Invoker("tryCheckInsideBlocks")
    void entitystudio$tryCheckInsideBlocks();

    /** A driven body's fall-flying flag (7), written from its mover's state ({@code publishVanillaFlags}). */
    @Invoker("setSharedFlag")
    void entitystudio$setSharedFlag(int flag, boolean set);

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
    boolean entitystudio$vibrationAndSoundEffectsFromBlock(
            BlockPos pos, BlockState state, boolean playStepSound, boolean broadcastGameEvent, Vec3 entityPos);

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

    // ---- what the blocks do to a walk and a jump, which the mover's speeds are scaled by (MoveEnvSampler) ----

    /** The entity's own, so Soul Speed ({@code LivingEntity}'s movement efficiency) and a mod's override come along. */
    @Invoker("getBlockSpeedFactor")
    float entitystudio$getBlockSpeedFactor();

    @Invoker("getBlockJumpFactor")
    float entitystudio$getBlockJumpFactor();

    /** The block whose friction a walk feels: under the block the body stands on, not under its middle. */
    @Invoker("getBlockPosBelowThatAffectsMyMovement")
    BlockPos entitystudio$getBlockPosBelowThatAffectsMyMovement();

    /** Has it ride {@code vehicle} without that having it among its riders: what stands for a rider from afar is not one. */
    @Accessor("vehicle")
    void entitystudio$setVehicle(@Nullable Entity vehicle);
}
