package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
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
import org.joml.Vector3fc;

/**
 * Reads the world once per tick into a {@link MoveEnv}, so the solver never has to.
 *
 * <p>The whole of the world's influence on movement passes through here, which is what makes the
 * solver a pure function and therefore replayable. It is also the only place that has to know
 * Minecraft's shape, so a change to how friction is looked up is a change to one method.
 *
 * <p><b>Facts only.</b> Nothing here decides anything: it reports that the body is on a ladder, that
 * a creative player has flight switched on, that an elytra is open — and the rules about what those
 * mean live on the mode table, where a third party can replace them.
 */
public final class MoveEnvSampler {

    private MoveEnvSampler() {}

    /**
     * Vanilla's own id for the transient ×1.3 it hangs on the speed attribute while sprinting —
     * {@code LivingEntity.SPRINTING_MODIFIER_ID}, which is private.
     *
     * <p>Named here rather than approximated because {@link #sampleSpeedFactor} has to take it back
     * out: the walking mode already has a sprint multiplier of its own, so leaving vanilla's in
     * would make a sprint 1.69× instead of 1.3× and would do it only for entities that have an
     * attribute map.
     */
    private static final ResourceLocation SPRINTING_MODIFIER = ResourceLocation.withDefaultNamespace("sprinting");

    /**
     * Vanilla's gravity cap while slow-falling, blocks/s². {@code Math.min(d0, 0.01)} per tick.
     */
    private static final float SLOW_FALLING_GRAVITY = 0.01f * 20f * 20f;

    /** Per-tick water drag with nothing helping, and with dolphin's grace — vanilla's f4. */
    private static final float WATER_RETENTION = 0.8f;

    private static final float DOLPHIN_RETENTION = 0.96F;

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

    /**
     * Which climbable, if any — and whether crouching on it holds or lowers.
     *
     * <p>The block at the entity's own position, which is what {@code LivingEntity.onClimbable}
     * tests: standing beside a ladder is not climbing, standing inside its block is. Ladders,
     * vines and anything else in {@code BlockTags.CLIMBABLE} answer the first question; only
     * scaffolding answers the second, which is the whole reason it is worth telling them apart.
     */
    private static void sampleClimbable(Entity entity, MoveEnv env, Vector3fc up) {
        boolean upright = MovementUtils.isWorldUp(up);
        // ⚠️ A turned body's feet are in the block a hair up its up from them. blockPosition()
        // floors them, which for an up with any part pointing down an axis is the block it stands
        // ON — on a ceiling, the ceiling
        BlockPos feet = upright ? entity.blockPosition() : alongUp(entity, up, 1.0E-5);
        BlockState at = entity.level().getBlockState(feet);
        if (entity instanceof LivingEntity living) {
            // through NeoForge's ladder hook either way, so the trapdoor-as-ladder rule applies
            env.climbable = upright
                    ? living.onClimbable()
                    : CommonHooks.isLivingOnLadder(at, entity.level(), feet, living)
                            .isPresent();
        }
        // scaffolding and ladders are climbable for anything, not just living entities — by the same ladder hook a
        // living one is asked through (the CLIMBABLE tag, a mod's own isLadder, an open trapdoor over a ladder), which
        // is also what navigation plans its climbs by (doc 50 §5.3): the tag alone left a plain body planned up a
        // hatch it could not climb
        if (!env.climbable) {
            env.climbable = at.is(Blocks.SCAFFOLDING)
                    || at.isLadder(entity.level(), feet, entity instanceof LivingEntity living ? living : null);
        }
        env.scaffolding = env.climbable && at.is(Blocks.SCAFFOLDING);
    }

    /**
     * The two effects that change how a body falls, and the one that changes how fast it walks.
     *
     * <p>Slow falling is a <b>cap on the way down</b> and not a gravity multiplier — vanilla
     * evaluates {@code getDeltaMovement().y <= 0} once at the top of {@code travel} and clamps
     * {@code d0} — so it lands in {@link MoveEnv#descentGravity} rather than in the gravity itself.
     * Levitation <b>replaces</b> gravity, which is why it travels as a target speed with a flag
     * beside it rather than as another acceleration.
     */
    private static void sampleEffects(LivingEntity living, MoveEnv env) {
        if (living.hasEffect(MobEffects.SLOW_FALLING)) {
            env.descentGravity = Math.min(env.gravity, SLOW_FALLING_GRAVITY);
        }
        MobEffectInstance levitation = living.getEffect(MobEffects.LEVITATION);
        if (levitation != null) {
            env.levitating = true;
            // vanilla's 0.05 × (amplifier + 1) per tick. The multiply by 20 makes it blocks/s, and
            // amplifier 255 stays negative through the byte wrap exactly as it does in vanilla
            env.levitationSpeed = 0.05f * (levitation.getAmplifier() + 1) * 20f;
        }
    }

    /**
     * How much the body's own speed attribute changes its walk, as a ratio against its own base.
     *
     * <p>A ratio, not the raw value, because the authored walk speed on a prefab is the character's
     * design speed and the attribute is the world's opinion of it. Taking the attribute directly
     * would mean the same prefab walks at 4.3 on a player (base 0.1) and at 9.9 on a zombie (base
     * 0.23) with no potion anywhere in sight.
     *
     * <p>⚠️ Vanilla's own sprint modifier is divided back out, because {@code WalkingMode} has a
     * sprint multiplier of its own and two of them is 1.69×. It is an {@code ADD_MULTIPLIED_TOTAL}
     * of 0.3 applied last, so dividing by {@code 1 + amount} is exact rather than approximate.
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
        AttributeModifier sprinting = speed.getModifier(SPRINTING_MODIFIER);
        if (sprinting != null && 1.0 + sprinting.amount() > 1e-6) {
            value /= 1.0 + sprinting.amount();
        }
        env.speedFactor = (float) (value / base);
    }

    /**
     * What dolphin's grace and the water-efficiency attribute are worth as a speed multiplier.
     *
     * <p>Vanilla expresses both as a <b>lower drag</b>: {@code f4} starts at 0.8, dolphin's grace
     * pins it to 0.96, and the attribute interpolates it toward 0.546. A drag chain's terminal speed
     * is {@code push / (1 − retention)}, so the honest translation into {@code SwimmingMode}'s
     * target-speed model is the ratio of the two terminal speeds — {@code (1 − 0.8) / (1 − f4)},
     * which is 1 with nothing helping and 5 under dolphin's grace. That 5× is the effect players
     * know it by; a multiplier derived any other way would be a number somebody made up.
     */
    private static void sampleSwimFactor(LivingEntity living, MoveEnv env) {
        float retention = living.isSprinting() ? 0.9f : WATER_RETENTION;
        // getAttribute rather than getAttributeValue: the latter goes through AttributeSupplier,
        // which throws for a type that does not declare the attribute at all, and a sampler that
        // can throw is a sampler that can kill an entity's tick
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

    /** {@link #sample(Entity, MoveEnv, SharedSettings, Vector3fc)} for a body standing the world's way up. */
    public static void sample(Entity entity, MoveEnv env, SharedSettings settings) {
        sample(entity, env, settings, MovementUtils.WORLD_UP);
    }

    /**
     * @param up the body's up (doc 43). The ground it walks on is the block under its feet along
     *           its down — on a wall, the wall — and the block it stands in is the one up its up
     *           from them. The fluid it is in stays the world's: a fluid's surface is level in the
     *           world whichever way the body stands, and Unreal's water is measured the same way,
     *           along world Z under any gravity ({@code WaterMovementUtils.cpp:84-92},
     *           {@code SwimmingMode.cpp:58/69}).
     */
    public static void sample(Entity entity, MoveEnv env, SharedSettings settings, Vector3fc up) {
        env.reset();
        env.position.set(entity.getX(), entity.getY(), entity.getZ());

        // vanilla's getBlockPosBelowThatAffectsMyMovement: half a block under the feet
        BlockPos below = MovementUtils.isWorldUp(up)
                ? BlockPos.containing(entity.getX(), entity.getBoundingBox().minY - 0.5000001, entity.getZ())
                : alongUp(entity, up, -0.5000001);
        var state = entity.level().getBlockState(below);
        env.groundFriction = state.getBlock().getFriction();
        // getBlockSpeedFactor is protected; the block below already tells us what we need, and
        // vanilla applies its own factor inside move() anyway — this is only for the target speed
        env.blockSpeedFactor = state.is(Blocks.SOUL_SAND) ? 0.4f : state.is(Blocks.HONEY_BLOCK) ? 0.4f : 1f;

        sampleFluid(entity, env);

        env.stepHeight = entity.maxUpStep();

        // Attributes and effects exist on LivingEntity only. A plain Entity has none — no gravity
        // attribute, no movement speed, no potions — so the authored settings are the whole answer
        // for it, which is why they are the fallback rather than a hard-coded number.
        if (entity instanceof LivingEntity living) {
            env.gravity = (float) (living.getGravity() * 20.0 * 20.0);
            env.descentGravity = env.gravity;
            sampleSpeedFactor(living, env);
            sampleEffects(living, env);
            sampleSwimFactor(living, env);
            // vanilla's shared flag 7, which vanilla itself starts, sustains and clears — cancelling
            // travel never touched any of that, so this is a fact to read rather than one to own
            env.gliding = living.isFallFlying();
            // what vanilla's sprint rules ask of the body (LocalPlayer.aiStep, canStartSprinting)
            env.underWater = living.isUnderWater();
            env.usingItem = living.isUsingItem();
            env.blind = living.hasEffect(MobEffects.BLINDNESS);
        } else {
            // gravity keeps whatever reset() put there, which is vanilla's. It used to be spelled
            // "0 when terminalVelocity is 0", which quietly made a falling mode's speed cap double
            // as a gravity switch — two meanings for one number, and the second one invisible.
            // Turning gravity off is isNoGravity(), just below.
            env.speedFactor = 1f;
        }
        if (entity instanceof Player player) {
            // Permission only. Whether the body IS flying is CharacterMoveBlock.flying, which an
            // action toggles and this mover writes back into Abilities.flying — see MoveEnv.mayFly.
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

    /** The block {@code distance} up the body's up from its feet — down it, for a negative one. */
    private static BlockPos alongUp(Entity entity, Vector3fc up, double distance) {
        return BlockPos.containing(
                entity.getX() + up.x() * distance,
                entity.getY() + up.y() * distance,
                entity.getZ() + up.z() * distance);
    }
}
