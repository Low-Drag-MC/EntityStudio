package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.mixin.EntityInvoker;
import com.lowdragmc.entitystudio.runtime.ability.VanillaAttributeBridge;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.CommonHooks;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3fc;

/**
 * Reads the world once per tick into a {@link MoveEnv}, so the solver never has to. All of the world's influence on
 * movement passes through here, which keeps the solver a pure function and therefore replayable.
 *
 * <p>Facts only: it reports that the body is on a ladder, that a creative player may fly, that an elytra is open. What
 * those mean is decided on the mode table, where a third party can replace it.
 */
public final class MoveEnvSampler {

    private MoveEnvSampler() {}

    /**
     * Vanilla's id for the transient ×1.3 it puts on the speed attribute while sprinting
     * ({@code LivingEntity.SPRINTING_MODIFIER_ID}, private). {@link #sampleSpeedFactor} takes it back out: the walking
     * mode has its own sprint multiplier, and both would make a sprint 1.69×.
     */
    private static final ResourceLocation SPRINTING_MODIFIER = ResourceLocation.withDefaultNamespace("sprinting");

    /** Vanilla's gravity cap while slow-falling, blocks/s² ({@code Math.min(d0, 0.01)} per tick). */
    private static final float SLOW_FALLING_GRAVITY = 0.01f * 20f * 20f;

    /** Per-tick water drag with nothing helping, and with dolphin's grace — vanilla's f4. */
    private static final float WATER_RETENTION = 0.8f;

    private static final float DOLPHIN_RETENTION = 0.96F;

    /**
     * Fluid depth, read from the world rather than the entity's per-tick cache.
     *
     * <p>Not {@code Entity.getFluidHeight}: it is computed once per tick in {@code baseTick} and not recomputed when
     * something repositions the body. A replay restores old positions and re-samples at each, so every replayed tick
     * saw the current position's sample; rolling back across a shoreline replayed dry ticks as submerged and the
     * client ended metres from the server.
     *
     * <p>The arithmetic is vanilla's {@code updateFluidHeightAndDoFluidPushing}: the highest fluid surface overlapping
     * the box, measured from its bottom. Only the measurement is copied; the pushing, splash and fall-distance reset
     * would fire once per replayed tick.
     *
     * <p>The same pass looks {@link MoveEnv#FLUID_BELOW_REACH} under the box for a surface the feet are above
     * ({@link MoveEnv#fluidBelow}): one more layer of blocks, not a second walk.
     */
    private static void sampleFluid(Entity entity, MoveEnv env) {
        AABB box = entity.getBoundingBox().deflate(0.001);
        int minX = Mth.floor(box.minX);
        int maxX = Mth.ceil(box.maxX);
        int minY = Mth.floor(box.minY - MoveEnv.FLUID_BELOW_REACH);
        int maxY = Mth.ceil(box.maxY);
        int minZ = Mth.floor(box.minZ);
        int maxZ = Mth.ceil(box.maxZ);

        double water = 0.0;
        double lava = 0.0;
        double below = Double.POSITIVE_INFINITY;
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
                        double gap = box.minY - surface;
                        if (gap <= MoveEnv.FLUID_BELOW_REACH) {
                            below = Math.min(below, gap);
                        }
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
        env.fluidBelow = env.fluidHeight > 0f ? Float.POSITIVE_INFINITY : (float) below;
    }

    /**
     * Whether the body is on a climbable, and whether it is scaffolding (where crouching lowers rather than holds).
     * The block at the entity's own position, as {@code LivingEntity.onClimbable} tests: beside a ladder is not
     * climbing, inside its block is.
     */
    private static void sampleClimbable(Entity entity, MoveEnv env, Vector3fc up) {
        boolean upright = MovementUtils.isWorldUp(up);
        // a turned body's feet are in the block a hair up its up: blockPosition() floors them, which for an up
        // pointing partly down an axis is the block it stands on (on a ceiling, the ceiling)
        BlockPos feet = alongUp(entity, up, upright ? 0.0 : 1.0E-5);
        BlockState at = entity.level().getBlockState(feet);
        if (entity instanceof LivingEntity living) {
            // through NeoForge's ladder hook either way, so the trapdoor-as-ladder rule applies
            env.climbable = upright
                    ? living.onClimbable()
                    : CommonHooks.isLivingOnLadder(at, entity.level(), feet, living)
                            .isPresent();
        }
        // climbable for any entity, by the same ladder hook (the CLIMBABLE tag, a mod's isLadder, an open trapdoor
        // over a ladder) navigation plans climbs by (doc 50 §5.3); the tag alone planned a plain body up a hatch it
        // could not climb
        if (!env.climbable) {
            env.climbable = at.is(Blocks.SCAFFOLDING)
                    || at.isLadder(entity.level(), feet, entity instanceof LivingEntity living ? living : null);
        }
        env.scaffolding = env.climbable && at.is(Blocks.SCAFFOLDING);
    }

    /**
     * The two effects that change how a body falls. Slow falling is a cap on the way down, not a gravity multiplier
     * (vanilla checks {@code getDeltaMovement().y <= 0} at the top of {@code travel} and clamps {@code d0}), so it
     * goes into {@link MoveEnv#descentGravity}. Levitation replaces gravity, so it travels as a target speed with a
     * flag rather than an acceleration.
     */
    private static void sampleEffects(LivingEntity living, MoveEnv env) {
        if (living.hasEffect(MobEffects.SLOW_FALLING)) {
            env.descentGravity = Math.min(env.gravity, SLOW_FALLING_GRAVITY);
        }
        MobEffectInstance levitation = living.getEffect(MobEffects.LEVITATION);
        if (levitation != null) {
            env.levitating = true;
            // vanilla's 0.05 × (amplifier + 1) per tick, in blocks/s; amplifier 255 stays negative through the
            // byte wrap as in vanilla
            env.levitationSpeed = 0.05f * (levitation.getAmplifier() + 1) * 20f;
        }
    }

    /**
     * How much the speed attribute changes the walk, as a ratio against the attribute's own base: the authored walk
     * speed is the design speed, and the raw attribute would make one prefab walk at 4.3 on a player (base 0.1) and
     * 9.9 on a zombie (base 0.23).
     *
     * <p>Vanilla's sprint modifier is divided back out ({@code WalkingMode} has its own). It is an
     * {@code ADD_MULTIPLIED_TOTAL} of 0.3 applied last, so dividing by {@code 1 + amount} is exact. So is the
     * ability system's own ({@code VanillaAttributeBridge.ID}), a body's {@code es:move_speed} as Minecraft is told it:
     * the mover is given that as a modifier of its own ({@code MoveAttributesModifier}), and counted here too a slow of
     * a half would be a quarter.
     */
    private static void sampleSpeedFactor(LivingEntity living, MoveEnv env) {
        AttributeInstance speed = living.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) {
            return;
        }
        double base = speed.getBaseValue();
        if (base <= 1e-6) {
            return;
        }
        double value = speed.getValue();
        value = withoutScale(value, speed.getModifier(SPRINTING_MODIFIER));
        value = withoutScale(value, speed.getModifier(VanillaAttributeBridge.ID));
        env.speedFactor = (float) (value / base);
    }

    /** {@code value} with a "× total" modifier taken back out; as it is when there is none, or it made the value 0. */
    private static double withoutScale(double value, @Nullable AttributeModifier modifier) {
        if (modifier == null
                || modifier.operation() != AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                || 1.0 + modifier.amount() <= 1e-6) {
            return value;
        }
        return value / (1.0 + modifier.amount());
    }

    /**
     * What dolphin's grace and the water-efficiency attribute are worth as a speed multiplier. Vanilla expresses both
     * as lower drag: {@code f4} starts at 0.8, dolphin's grace pins it to 0.96, the attribute moves it toward 0.546. A
     * drag chain's terminal speed is {@code push / (1 − retention)}, so in {@code SwimmingMode}'s target-speed model
     * the multiplier is the ratio of terminal speeds, {@code (1 − 0.8) / (1 − f4)}: 1 with nothing helping, 5 under
     * dolphin's grace.
     */
    private static void sampleSwimFactor(LivingEntity living, MoveEnv env) {
        float retention = living.isSprinting() ? 0.9f : WATER_RETENTION;
        // getAttribute, not getAttributeValue, which throws for a type that does not declare the attribute and would
        // kill the entity's tick
        AttributeInstance water = living.getAttribute(Attributes.WATER_MOVEMENT_EFFICIENCY);
        float efficiency = water == null ? 0f : (float) water.getValue();
        if (!living.onGround()) {
            efficiency *= 0.5f;
        }
        if (efficiency > 0f) {
            retention += (0.54600006F - retention) * efficiency;
        }
        if (living.hasEffect(MobEffects.DOLPHINS_GRACE)) {
            retention = DOLPHIN_RETENTION;
        }
        float shed = 1f - retention;
        env.swimSpeedFactor = shed <= 1e-4f ? 1f : (1f - WATER_RETENTION) / shed;
    }

    /**
     * The pull {@code entity}'s mover falls it with, blocks a second each second: a living body's own (its gravity
     * attribute), vanilla's for any other — Minecraft gives a plain entity none of its own — and none with no gravity.
     */
    public static float gravity(Entity entity) {
        if (entity.isNoGravity()) {
            return 0f;
        }
        return entity instanceof LivingEntity living
                ? (float) (living.getGravity() * 20.0 * 20.0)
                : MoveEnv.VANILLA_GRAVITY;
    }

    /** {@link #sample(Entity, MoveEnv, SharedSettings, Vector3fc)} for a body standing the world's way up. */
    public static void sample(Entity entity, MoveEnv env, SharedSettings settings) {
        sample(entity, env, settings, MovementUtils.WORLD_UP);
    }

    /**
     * @param up the body's up (doc 43). The ground is the block under its feet along its down (on a wall, the wall);
     *           the block it stands in is the one up its up from them. The fluid stays the world's: a surface is
     *           level in the world whichever way the body stands, and Unreal measures water along world Z under any
     *           gravity too.
     */
    public static void sample(Entity entity, MoveEnv env, SharedSettings settings, Vector3fc up) {
        env.reset();
        env.position.set(entity.getX(), entity.getY(), entity.getZ());

        // vanilla's getBlockPosBelowThatAffectsMyMovement: half a block under the feet, under the block the body stands
        // on (one at the edge of ice slides as on ice). Asked of the state, so a mod's block that answers by place or
        // by who stands on it is heard, as vanilla's travel asks it
        BlockPos below = MovementUtils.isWorldUp(up)
                ? ((EntityInvoker) entity).entitystudio$getBlockPosBelowThatAffectsMyMovement()
                : alongUp(entity, up, -0.5000001);
        env.groundFriction = entity.level().getBlockState(below).getFriction(entity.level(), below, entity);
        // the body's own column, as LocalPlayer.tick asks: `below` follows the block it last stood on, which a teleport
        // leaves behind. And the chunk source, not Level.hasChunkAt, which a client answers true for every chunk
        env.groundLoaded = entity.level()
                .getChunkSource()
                .hasChunk(
                        SectionPos.blockToSectionCoord(entity.getBlockX()),
                        SectionPos.blockToSectionCoord(entity.getBlockZ()));
        // the target speed's: what move() does with the factor lands in deltaMovement, which the mover writes over
        sampleBlockFactors(entity, env, up);

        sampleFluid(entity, env);

        env.stepHeight = entity.maxUpStep();

        // attributes and effects exist on LivingEntity only; for a plain Entity the authored settings are the answer
        if (entity instanceof LivingEntity living) {
            env.gravity = gravity(living);
            env.descentGravity = env.gravity;
            sampleSpeedFactor(living, env);
            sampleJumpPower(living, env);
            sampleEffects(living, env);
            sampleSwimFactor(living, env);
            // the wing and the seat only; whether it is open is CharacterMoveBlock.gliding, which the mover writes
            // back into vanilla's flag (see MoveEnv.mayGlide)
            env.mayGlide = !living.isPassenger()
                    && living.getItemBySlot(EquipmentSlot.CHEST).canElytraFly(living);
            // what vanilla's sprint rules ask of the body (LocalPlayer.aiStep, canStartSprinting)
            env.underWater = living.isUnderWater();
            env.usingItem = living.isUsingItem();
            env.blind = living.hasEffect(MobEffects.BLINDNESS);
        } else {
            // gravity keeps reset()'s value, vanilla's. Not "0 when terminalVelocity is 0", which made a falling
            // mode's speed cap a hidden gravity switch; turning gravity off is isNoGravity(), below.
            env.speedFactor = 1f;
        }
        if (entity instanceof Player player) {
            // permission only; whether the body is flying is CharacterMoveBlock.flying, which an action toggles and
            // the mover writes back into Abilities.flying (see MoveEnv.mayFly)
            env.mayFly = player.getAbilities().mayfly;
            // hasEnoughFoodToStartSprinting, word for word
            env.fedEnoughToSprint =
                    player.isPassenger() || player.getFoodData().getFoodLevel() > 6 || player.getAbilities().mayfly;
        }
        if (entity.isNoGravity()) {
            env.gravity = 0f;
            env.descentGravity = 0f;
        }
        sampleClimbable(entity, env, up);
    }

    /**
     * Vanilla's {@code getBlockSpeedFactor} and {@code getBlockJumpFactor}: the block the feet are in, and when that
     * changes nothing, the one under them that moves the body ({@code getBlockPosBelowThatAffectsMyMovement}, which
     * follows the block the body stands on). Asked of the entity, so a living body's movement efficiency (Soul Speed,
     * which takes soul sand's slowdown away) and a mod's own override answer. A turned body (doc 43) is asked the same
     * two blocks along its up, and the efficiency by hand.
     */
    private static void sampleBlockFactors(Entity entity, MoveEnv env, Vector3fc up) {
        if (MovementUtils.isWorldUp(up)) {
            EntityInvoker vanilla = (EntityInvoker) entity;
            env.blockSpeedFactor = vanilla.entitystudio$getBlockSpeedFactor();
            env.jumpFactor = vanilla.entitystudio$getBlockJumpFactor();
            return;
        }
        BlockState in = entity.level().getBlockState(alongUp(entity, up, 0.0));
        BlockState under = entity.level().getBlockState(alongUp(entity, up, -0.500001));
        float speed = in.getBlock().getSpeedFactor();
        if (speed == 1f && !in.is(Blocks.WATER) && !in.is(Blocks.BUBBLE_COLUMN)) {
            speed = under.getBlock().getSpeedFactor();
        }
        if (entity instanceof LivingEntity living) {
            AttributeInstance efficiency = living.getAttribute(Attributes.MOVEMENT_EFFICIENCY);
            speed = Mth.lerp(efficiency == null ? 0f : (float) efficiency.getValue(), speed, 1f);
        }
        float jump = in.getBlock().getJumpFactor();
        env.blockSpeedFactor = speed;
        env.jumpFactor = jump == 1f ? under.getBlock().getJumpFactor() : jump;
    }

    /**
     * The rest of vanilla's {@code getJumpPower}: the jump-strength attribute against its own base, onto the block's
     * factor, and Jump Boost beside it. The ability system's own modifier on the attribute is taken back out, as in
     * {@link #sampleSpeedFactor}: a body's {@code es:jump_height_scale} reaches the mover as a modifier of its own.
     */
    static void sampleJumpPower(LivingEntity living, MoveEnv env) {
        AttributeInstance strength = living.getAttribute(Attributes.JUMP_STRENGTH);
        if (strength != null && strength.getBaseValue() > 1e-6) {
            double value = withoutScale(strength.getValue(), strength.getModifier(VanillaAttributeBridge.ID));
            env.jumpFactor *= (float) (value / strength.getBaseValue());
        }
        env.jumpBoost = living.getJumpBoostPower() * 20f;
    }

    /** The block {@code distance} up the body's up from its feet (down it, for a negative one). */
    private static BlockPos alongUp(Entity entity, Vector3fc up, double distance) {
        return Ships.blockAt(
                entity.level(),
                entity.getX() + up.x() * distance,
                entity.getY() + up.y() * distance,
                entity.getZ() + up.z() * distance);
    }
}
