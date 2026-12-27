package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.*;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.movement.settings.StanceSettings;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget;
import com.lowdragmc.entitystudio.runtime.movement.MoveEnvSampler;
import com.lowdragmc.entitystudio.runtime.movement.ReplayBackend;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.stats.Stats;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * The vanilla behaviours a driven body lost, back, against real blocks and real potions. Cancelling
 * {@code LivingEntity.travel} takes away the whole of vanilla's movement: elytra flight, levitation, slow-falling,
 * dolphin's grace, the water-efficiency attribute, the block-slipperiness curve, ladders and creative flight.
 *
 * <p>The unit tests prove the modes are right given a {@link MoveEnv}; these prove something set it. Not a formality:
 * {@code MoveEnv.climbable} was sampled correctly every tick for months and no mode read it.
 *
 * <p>Two harness traps:
 *
 * <ol>
 *   <li>GameTest sizes its barrier box to the structure, and {@code empty} is one block. A body at walking pace hits
 *       the invisible wall in about a second and stops dead, with no error. Anything measuring speed here has to sample
 *       within a handful of ticks — the acceleration curve is complete in three — and anything measuring distance has
 *       to go upward.
 *   <li>A mock player cannot carry a prefab: {@code makeMockServerPlayerInLevel}'s connection negotiated no channels,
 *       so NeoForge's attachment sync throws "Payload neoforge:sync_attachments may not be sent to the client!" the
 *       moment a mount is attached. The player-only tests drive a standalone mover instead, which also isolates "the
 *       mover flies the body" from the mount plumbing {@code ESMountGameTest} covers.
 * </ol>
 */
@GameTestHolder(EntityStudio.MODID)
public final class VanillaMovementGameTest {

    private VanillaMovementGameTest() {}

    /**
     * A batch of their own for tests that need a mock player (this file's and others').
     *
     * <p>A mock player is a broadcast target with a connection that can receive nothing: the moment any test running
     * beside it publishes component state to the players tracking an entity, the send throws "Payload
     * es:component_state may not be sent to the client!" — and the test that fails is the one holding the
     * player, not the one that sent it. Batches run one after another, so a batch of their own keeps them apart.
     */
    static final String MOCK_PLAYER_BATCH = "esMockPlayer";

    /** Long enough to reach a steady speed, short enough not to reach the test area's wall. */
    private static final int TICKS_BEFORE_THE_WALL = 6;

    /** A ladder column at x=1, mounted on stone at x=2, so nothing pops it off. */
    private static void buildLadder(GameTestHelper helper, int top) {
        for (int y = 2; y <= top; y++) {
            helper.setBlock(new BlockPos(2, y, 1), Blocks.STONE);
            helper.setBlock(
                    new BlockPos(1, y, 1),
                    Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.WEST));
        }
    }

    /**
     * Stands a body in the ladder's block, clear of the ladder's own collision plate. {@code LadderBlock} has a real
     * collision shape three sixteenths thick against its wall, and a 0.8-wide body dropped in the middle of the block
     * overlaps it by nine hundredths. Vanilla never produces that (a body walking into a ladder is pushed out to the
     * plate's edge); {@code helper.spawn} does, because it teleports. The body is then stuck: {@code Entity.move}
     * refuses every axis, the mode and input are right and the position never changes, with nothing saying "you are
     * inside a block".
     */
    private static void standOnTheLadder(GameTestHelper helper, Entity entity, BlockPos at) {
        var centre = helper.absolutePos(at).getCenter();
        entity.setPos(centre.x - 0.12, helper.absolutePos(at).getY(), centre.z);
    }

    /**
     * A body with no {@code onClimbable} climbs what the ladder hook calls a ladder — here an open trapdoor
     * over a ladder of its facing, a hatch (doc 50 §5.3). A {@code StudioEntity} is not living, so the sampler used
     * to ask only the {@code CLIMBABLE} tag, which a trapdoor is not in, while navigation asked NeoForge's
     * {@code isLadder} — and would have planned it up a hatch it then fell back down.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlainBodyClimbsAHatchAsTheLadderHookSays(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        buildLadder(helper, 4);
        helper.setBlock(new BlockPos(2, 5, 1), Blocks.STONE);
        helper.setBlock(
                new BlockPos(1, 5, 1),
                Blocks.OAK_TRAPDOOR
                        .defaultBlockState()
                        .setValue(TrapDoorBlock.FACING, Direction.WEST)
                        .setValue(TrapDoorBlock.OPEN, true));
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 5, 1));
        CharacterMovementComponent mover = MoverPrefabs.give(entity);
        standOnTheLadder(helper, entity, new BlockPos(1, 5, 1));

        // the sampler itself, with the feet in the hatch: a body that slips out of it is in the ladder below in a
        // tick or two, climbing by the tag — which the old sampler said too, so the mode alone proves nothing here
        MoveEnv env = new MoveEnv();
        MoveEnvSampler.sample(entity, env, mover.settings());
        assertTrue(helper, "a body standing in a hatch over a ladder is on something it can climb", env.climbable);
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "and climbs it", MovementModes.CLIMBING, mover.modeId());
        helper.succeed();
    }

    /**
     * A body inside a ladder climbs it, through the whole chain: a real {@code minecraft:ladder} → the sampler's
     * {@code onClimbable} / {@code BlockTags.CLIMBABLE} read → the table-level rule → a mode that hauls on a horizontal
     * collision. Everything Minecraft knows about ladders is inside the method this project cancels, so without it the
     * body walked into the ladder and slid back down.
     *
     * <p>Also guards the lift: standing at the foot of a ladder is a vertical collision, and a lift that refused to
     * fire against one could never start a climb — right mode, right input, the body at its starting height for two
     * seconds.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyInsideALadderClimbsIt(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        buildLadder(helper, 7);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        standOnTheLadder(helper, entity, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = MoverPrefabs.give(entity);

        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "standing in a ladder is climbing it", MovementModes.CLIMBING, mover.modeId());
        assertTrue(helper, "and the mover says so", mover.isClimbing());

        // pressing into the stone behind the ladder, which is what climbing looks like to the solver
        double startY = entity.getY();
        for (int i = 0; i < 40; i++) {
            mover.addInputVector(1f, 0f, 0f);
            ESGameTestHelpers.tick(entity);
        }
        double climbed = entity.getY() - startY;
        assertTrue(helper, "two seconds of climbing should cover a few blocks, got " + climbed, climbed > 2.0);
        helper.succeed();
    }

    /**
     * Thirty blocks of ladder is not thirty blocks of fall damage. Vanilla's {@code handleOnClimbable} opens with
     * {@code resetFallDistance()}; ours is {@code MovementMode.clearsFallDistance}, stated by the solver and acted on
     * by {@code MovementComponent}, and only this test sees both halves connected. Sliding rather than climbing on
     * purpose: the accumulator only grows on the way down, the direction a ladder is dangerous in.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void slidingDownALadderCostsNoFallDamage(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        buildLadder(helper, 10);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 10, 1));
        standOnTheLadder(helper, entity, new BlockPos(1, 10, 1));
        CharacterMovementComponent mover = MoverPrefabs.give(entity);
        entity.fallDistance = 0f;

        double startY = entity.getY();
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(entity);
        }

        double slid = startY - entity.getY();
        assertTrue(helper, "it has to actually go down, or this measures nothing: " + slid, slid > 2.0);
        // AND still be in the air. Vanilla resets the accumulator itself the moment anything lands
        // (Entity.checkFallDamage's first branch), so a slide that reaches the bottom inside the loop
        // asserts nothing — the first version did, and stayed green with the clearing removed.
        assertTrue(helper, "and still be sliding rather than standing at the bottom", !entity.onGround());
        assertEq(helper, "still on the ladder all the way", MovementModes.CLIMBING, mover.modeId());
        assertEq(helper, "and the world has been told to forget the drop", 0f, entity.fallDistance, 1e-4f);
        helper.succeed();
    }

    /**
     * The sampler tells a ladder from a scaffold. {@link MoveEnv#scaffolding} exists for one difference — crouching
     * holds you on a ladder and lowers you on a scaffold — and is worth a field only if something sets it differently
     * for the two. What the mode does with it is a unit test, and has to be: vanilla will not let a non-player body
     * sink through scaffolding at all, because {@code ScaffoldingBlock}'s collision shape asks {@code isDescending()},
     * the crouch pose, which only a player adopts.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theSamplerTellsALadderFromAScaffold(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        buildLadder(helper, 8);
        for (int y = 2; y <= 8; y++) {
            helper.setBlock(new BlockPos(5, y, 1), Blocks.SCAFFOLDING);
        }

        StudioEntity onLadder = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 5, 1));
        StudioEntity onScaffold = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(5, 5, 1));
        StudioEntity inTheOpen = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(7, 5, 1));

        MoveEnv env = new MoveEnv();
        SharedSettings settings = SharedSettings.defaults();

        MoveEnvSampler.sample(onLadder, env, settings);
        assertTrue(helper, "a ladder is climbable", env.climbable);
        assertTrue(helper, "and is not a scaffold", !env.scaffolding);

        MoveEnvSampler.sample(onScaffold, env, settings);
        assertTrue(helper, "scaffolding is climbable", env.climbable);
        assertTrue(helper, "and says so", env.scaffolding);

        MoveEnvSampler.sample(inTheOpen, env, settings);
        assertTrue(helper, "open air is neither", !env.climbable && !env.scaffolding);
        helper.succeed();
    }

    /**
     * A creative-mode player driven by a mover flies — once something asks it to. The permission
     * ({@code Abilities.mayfly}) and the decision ({@code CharacterMoveBlock.flying}, flipped by a {@code TOGGLE_FLY}
     * request) are separate, so this grants the first and asks for the second; vanilla's {@code Abilities.flying} is an
     * output, asserted at the end. (It used to be the trigger, set by vanilla's double tap in
     * {@code LocalPlayer.aiStep}, so a mover that had never heard of flight flew anyway.)
     *
     * <p>The request is set straight on the mover, because there is no client here to press a key — with
     * {@code setIntentFlag}, not {@code pulseIntentFlag}: a pulse is held in {@code commandedFlags}, which
     * {@code gatherAndApply} folds into the request, and {@code StandaloneBackend.tick} never calls it. A hand-made
     * mover with no producers drops every pulsed flag silently ("asked for flight, still walking").
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCreativeFlyingPlayerHoldsItsHeight(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var player = helper.makeMockServerPlayerInLevel();
        try {
            player.setPos(helper.absolutePos(new BlockPos(1, 6, 1)).getCenter());
            player.getAbilities().mayfly = true;
            CharacterMovementComponent mover = new CharacterMovementComponent();
            mover.setTarget(new EntityMovementTarget(player));

            // permission alone is not flight any more — the half of this that is new
            mover.tickMovement();
            assertTrue(
                    helper,
                    "permission alone does not fly, got " + mover.modeId(),
                    !MovementModes.FLYING.equals(mover.modeId()));

            mover.setIntentFlag(MoveFlags.TOGGLE_FLY, true);
            mover.tickMovement();
            mover.setIntentFlag(MoveFlags.TOGGLE_FLY, false); // and let go, or it is a hold
            var legs = mover.state().peek(CharacterMoveBlock.TYPE);
            assertTrue(
                    helper,
                    "the ask reached the state (legs=" + (legs == null ? "unallocated" : String.valueOf(legs.flying))
                            + ", mode=" + mover.modeId()
                            + ", mayfly=" + player.getAbilities().mayfly + ")",
                    legs != null && legs.flying);
            // Let the descent it arrived with be arrested first. This body took off while falling,
            // and flight damps the vertical rather than zeroing it — vanilla's own 0.6-per-tick
            // retention, which FlyingMode keeps. Measured from take-off, that arrest is 0.07 blocks
            // and reads exactly like gravity still being on.
            for (int i = 0; i < 10; i++) {
                mover.tickMovement();
            }
            double startY = player.getY();
            for (int i = 0; i < 40; i++) {
                mover.tickMovement();
            }

            assertEq(helper, "asking for it takes off", MovementModes.FLYING, mover.modeId());
            assertTrue(helper, "and the mover says so", mover.isFlying());
            assertEq(helper, "gravity is off", (float) startY, (float) player.getY(), 0.05f);
            assertTrue(helper, "and vanilla's own flag was written from our state", player.getAbilities().flying);

            // and it comes back the moment the permission does
            player.getAbilities().mayfly = false;
            for (int i = 0; i < 5; i++) {
                mover.tickMovement();
            }
            assertTrue(
                    helper, "letting go drops it, got " + mover.modeId(), !MovementModes.FLYING.equals(mover.modeId()));
            assertTrue(helper, "and vanilla's flag came off with it", !player.getAbilities().flying);
            assertTrue(helper, "and it really fell, got " + (startY - player.getY()), startY - player.getY() > 0.05);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * Space in the air with an elytra on opens it, and the open elytra flies the body forward instead of dropping it.
     * The wing is the mover's ({@code CharacterMoveBlock.gliding}) and vanilla's flag is written from it, for what reads
     * it outside the mover: here the Aviate One Cm statistic, which the server's bookkeeping counts from it.
     *
     * <p>Measured as "goes further forward than it drops": that is what a glide is, and it is false for every other
     * mode a body can be in.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void spaceInTheAirOpensAnElytraThatGlides(GameTestHelper helper) {
        var player = helper.makeMockServerPlayerInLevel();
        try {
            // high enough that two seconds of it do not reach the ground, which shuts the wing
            player.setPos(helper.absolutePos(new BlockPos(1, 24, 1)).getCenter());
            player.setYRot(0f); // looking along +Z, level
            player.setXRot(0f);
            player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
            CharacterMovementComponent mover = new CharacterMovementComponent();
            mover.setTarget(new EntityMovementTarget(player));
            for (int i = 0; i < 3; i++) {
                mover.setControlRotation(0f, 0f);
                mover.tickMovement();
            }
            assertTrue(helper, "falling, the elytra shut", !mover.isGliding() && !player.isFallFlying());

            mover.setJumpHeld(true);
            mover.setControlRotation(0f, 0f);
            mover.tickMovement();
            mover.setJumpHeld(false);
            assertEq(helper, "space opens it", MovementModes.GLIDING, mover.modeId());
            assertTrue(helper, "and vanilla's flag is written from the mover", player.isFallFlying());

            double startY = player.getY();
            double startZ = player.getZ();
            int aviated = player.getStats().getValue(Stats.CUSTOM.get(Stats.AVIATE_ONE_CM));
            for (int i = 0; i < 40; i++) {
                mover.setControlRotation(0f, 0f);
                mover.tickMovement();
            }

            assertTrue(
                    helper,
                    "kept open in the air (" + mover.modeId() + ", sank " + (startY - player.getY()) + ")",
                    mover.isGliding() && player.isFallFlying());
            double sank = startY - player.getY();
            double flew = player.getZ() - startZ;
            assertTrue(helper, "it should have gone somewhere, got " + flew, flew > 1.0);
            assertTrue(helper, "further forward than down: " + flew + " vs " + sank, flew > sank);
            int now = player.getStats().getValue(Stats.CUSTOM.get(Stats.AVIATE_ONE_CM));
            assertTrue(helper, "and counted as flown, " + aviated + " -> " + now, now > aviated);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * A driven body's open wing is vanilla's flag, and vanilla still spends the elytra on it: once every twenty ticks
     * of a glide, on the server ({@code LivingEntity.updateFallFlying} → {@code elytraFlightTick}), the flag it reads
     * written by the mover and its own write of it stopped. Landed, the wing shuts and the flag with it.
     *
     * <p>A pig, not a mock player: the durability is spent in the entity's own tick, which a mock player never gets. A
     * shaft a block wide keeps the glide from carrying it into the next test.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aDrivenBodysElytraIsVanillasFlagAndWearsDown(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        for (int y = 2; y <= 16; y++) {
            for (int x = 0; x <= 2; x++) {
                for (int z = 0; z <= 2; z++) {
                    if (x != 1 || z != 1) {
                        helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                    }
                }
            }
        }
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 15, 1));
        // the stone the helper stands it on: this one is in the air
        helper.setBlock(new BlockPos(1, 14, 1), Blocks.AIR);
        ItemStack elytra = new ItemStack(Items.ELYTRA);
        pig.setItemSlot(EquipmentSlot.CHEST, elytra);
        CharacterMovementComponent mover = MoverPrefabs.give(pig);
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(pig);
        }
        mover.setJumpHeld(true);
        ESGameTestHelpers.tick(pig);
        mover.setJumpHeld(false);
        assertTrue(helper, "opened, got " + mover.modeId(), mover.isGliding() && pig.isFallFlying());

        for (int i = 0; i < 30; i++) {
            ESGameTestHelpers.tick(pig);
        }
        assertTrue(helper, "still open", mover.isGliding() && pig.isFallFlying());
        assertTrue(helper, "worn down, damage " + elytra.getDamageValue(), elytra.getDamageValue() >= 1);

        for (int i = 0; i < 200 && !mover.isGrounded(); i++) {
            ESGameTestHelpers.tick(pig);
        }
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "down", mover.isGrounded());
        assertTrue(helper, "and the wing shut, the flag with it", !mover.isGliding() && !pig.isFallFlying());
        helper.succeed();
    }

    /**
     * A potion of Swiftness makes a driven body walk faster. The attribute once reached {@code MoveEnv} in a field
     * nothing read, so every speed and slowness effect did nothing to anything wearing a mover while looking handled.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPotionOfSwiftnessSpeedsUpADrivenBody(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig plain = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        Pig hasted = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 4));
        CharacterMovementComponent plainMover = MoverPrefabs.give(plain);
        CharacterMovementComponent hastedMover = MoverPrefabs.give(hasted);
        hasted.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 400, 0));

        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            plainMover.addInputVector(1f, 0f, 0f);
            hastedMover.addInputVector(1f, 0f, 0f);
            ESGameTestHelpers.tick(plain);
            ESGameTestHelpers.tick(hasted);
        }

        assertEq(
                helper,
                "the control walks at its authored speed",
                plainMover.settings().characterMovement().maxSpeed,
                plainMover.horizontalSpeed(),
                0.1f);
        // Swiftness I is +20% on the attribute
        assertEq(
                helper,
                "and the potion is worth a fifth more",
                plainMover.horizontalSpeed() * 1.2f,
                hastedMover.horizontalSpeed(),
                0.15f);
        helper.succeed();
    }

    /**
     * Jump Boost and the block jumped from reach a driven body's jump as they reach vanilla's ({@code getJumpPower}:
     * jump strength × the block's jump factor + the boost). The jump used the authored speed alone: 1.32 high with
     * Jump Boost V or without, and as high off honey as off stone.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void jumpBoostAndHoneyChangeTheJump(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        helper.setBlock(new BlockPos(6, 1, 4), Blocks.HONEY_BLOCK);
        Pig plain = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        Pig boosted = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 4));
        Pig onHoney = ESGameTestHelpers.pig(helper, new BlockPos(6, 2, 4));
        boosted.addEffect(new MobEffectInstance(MobEffects.JUMP, 400, 4));
        float plainRise = firstTickOfAJump(helper, plain);
        float boostedRise = firstTickOfAJump(helper, boosted);
        float honeyRise = firstTickOfAJump(helper, onHoney);
        assertEq(helper, "the control jumps at vanilla's 0.42 a tick", 0.42f, plainRise, 1e-3f);
        assertEq(helper, "Jump Boost V adds vanilla's 0.5", 0.92f, boostedRise, 1e-3f);
        assertEq(helper, "honey halves it", 0.21f, honeyRise, 1e-3f);
        helper.succeed();
    }

    /**
     * Put back on the ground by the server mid-jump, a driven body stays there: the velocity goes with the teleport, as
     * vanilla's client drops it for every axis not given relative. It carried on, and a body teleported just after a
     * glide slid five blocks past where it was put.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyTheServerPutsSomewhereStopsThere(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = MoverPrefabs.give(pig);
        for (int i = 0; i < 10 && !mover.isGrounded(); i++) {
            ESGameTestHelpers.tick(pig);
        }
        double x = pig.getX();
        double ground = pig.getY();
        double z = pig.getZ();
        mover.setJumpHeld(true);
        ESGameTestHelpers.tick(pig);
        mover.setJumpHeld(false);
        assertTrue(helper, "off the ground and rising", pig.getY() > ground && mover.velocity(new Vector3f()).y > 1f);

        pig.setPos(x, ground, z);
        mover.teleportedByTheServer(false, false, false);
        for (int i = 0; i < 5; i++) {
            ESGameTestHelpers.tick(pig);
        }

        assertEq(helper, "still where it was put, not jumping on from there", ground, pig.getY(), 1e-3);
        helper.succeed();
    }

    /**
     * A player the server puts far away is sent the chunks there as their client accepts, without the report of where
     * it stands that vanilla's sends next: a client driven by a mover leaves that out, and moves only once it has them.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void whoAcceptsATeleportIsSentTheChunksThere(GameTestHelper helper) {
        var player = helper.makeMockServerPlayerInLevel();
        try {
            player.connection.teleport(player.getX() + 600, player.getY(), player.getZ(), 0f, 0f);
            assertTrue(
                    helper,
                    "out of sight of where they were",
                    !player.getChunkTrackingView().contains(player.chunkPosition()));
            RidingGameTest.answerTeleport(helper, player);
            assertTrue(
                    helper,
                    "the chunks there are sent",
                    player.getChunkTrackingView().contains(player.chunkPosition()));
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /** Settles {@code pig} on its feet, jumps, and says how far the jump's first tick rose it. */
    private static float firstTickOfAJump(GameTestHelper helper, Pig pig) {
        CharacterMovementComponent mover = MoverPrefabs.give(pig);
        for (int i = 0; i < 10 && !mover.isGrounded(); i++) {
            ESGameTestHelpers.tick(pig);
        }
        assertTrue(helper, "standing before it jumps", mover.isGrounded());
        double ground = pig.getY();
        mover.setJumpHeld(true);
        ESGameTestHelpers.tick(pig);
        mover.setJumpHeld(false);
        return (float) (pig.getY() - ground);
    }

    /**
     * Soul sand slows a driven body as vanilla's {@code getBlockSpeedFactor} says, and Soul Speed — the movement
     * efficiency attribute — takes it back off; it was a fixed 0.4 that no enchantment touched.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void soulSpeedTakesSoulSandsSlowdownOff(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.SOUL_SAND);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = MoverPrefabs.give(pig);
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(pig);
        }
        MoveEnv env = new MoveEnv();
        MoveEnvSampler.sample(pig, env, mover.settings());
        assertEq(helper, "on soul sand", 0.4f, env.blockSpeedFactor, 1e-4f);

        var efficiency = pig.getAttribute(Attributes.MOVEMENT_EFFICIENCY);
        assertTrue(helper, "a pig has the attribute", efficiency != null);
        efficiency.addTransientModifier(new AttributeModifier(
                ResourceLocation.fromNamespaceAndPath("estest", "soul_speed"),
                1.0,
                AttributeModifier.Operation.ADD_VALUE));
        MoveEnvSampler.sample(pig, env, mover.settings());
        assertEq(helper, "with Soul Speed's whole efficiency, no slowdown at all", 1f, env.blockSpeedFactor, 1e-4f);
        helper.succeed();
    }

    /**
     * A body at the edge of ice, its middle over the air beside it, slides as on ice: the friction is the block it
     * stands on's, vanilla's {@code getBlockPosBelowThatAffectsMyMovement}, asked through NeoForge's
     * {@code getFriction(level, pos, entity)} as vanilla's travel asks it. It was the block under the body's middle —
     * air, 0.6 — and the block's own number, which a mod's block answering by place or by body never got to change.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyAtTheEdgeOfIceHasTheIcesFriction(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 1));
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.ICE);
        helper.setBlock(new BlockPos(2, 1, 1), Blocks.AIR);
        helper.setBlock(new BlockPos(3, 1, 1), Blocks.AIR);
        // its box from 1.85 to 2.75: on the ice by 0.15, its middle over the air
        var corner = helper.absolutePos(new BlockPos(2, 2, 1));
        pig.setPos(corner.getX() + 0.3, corner.getY(), corner.getZ() + 0.5);
        CharacterMovementComponent mover = MoverPrefabs.give(pig);
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(pig);
        }
        assertTrue(helper, "standing on the ice's edge", mover.isGrounded() && pig.getX() < corner.getX() + 0.45);
        MoveEnv env = new MoveEnv();
        MoveEnvSampler.sample(pig, env, mover.settings());
        assertEq(helper, "the ice's friction", Blocks.ICE.getFriction(), env.groundFriction, 1e-6f);
        helper.succeed();
    }

    /**
     * What navigation is told a body jumps is the jump its jump strength and Jump Boost make, as the jump itself is
     * ({@code MoveEnv.jumpSpeed}): planned with the authored speed alone, a boosted body was routed round ledges it
     * could jump. Not the block it stands on as it plans: a route is jumped from wherever it climbs.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void navigationIsToldTheJumpJumpBoostMakes(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        helper.setBlock(new BlockPos(6, 1, 4), Blocks.HONEY_BLOCK);
        Pig plain = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        Pig boosted = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 4));
        Pig onHoney = ESGameTestHelpers.pig(helper, new BlockPos(6, 2, 4));
        boosted.addEffect(new MobEffectInstance(MobEffects.JUMP, 400, 1));
        CharacterMovementComponent plainMover = MoverPrefabs.give(plain);
        CharacterMovementComponent boostedMover = MoverPrefabs.give(boosted);
        CharacterMovementComponent honeyMover = MoverPrefabs.give(onHoney);
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(plain);
            ESGameTestHelpers.tick(boosted);
            ESGameTestHelpers.tick(onHoney);
        }
        float jump = plainMover.movementForNavigation().jumpHeight();
        assertEq(helper, "the plain jump, vanilla's 1.32", 1.32f, jump, 0.01f);
        float higher = boostedMover.movementForNavigation().jumpHeight();
        assertTrue(helper, "Jump Boost II climbs higher: " + higher, higher > jump + 0.5f);
        assertEq(
                helper,
                "and honey underfoot as it plans changes nothing",
                jump,
                honeyMover.movementForNavigation().jumpHeight(),
                1e-4f);
        helper.succeed();
    }

    /**
     * A driven player's jump is a jump to the rest of the game: vanilla's {@code Player.jumpFromGround} counts it and
     * spends the food, 0.05 or 0.2 sprinting, on the server, and NeoForge's {@code LivingJumpEvent} is posted, which
     * mods listen for. Once: a replay of the tick it was in counts nothing and posts nothing.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aDrivenPlayersJumpIsCountedAndCostsFood(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var player = helper.makeMockServerPlayerInLevel();
        int[] heard = {0};
        Consumer<LivingEvent.LivingJumpEvent> listener = event -> {
            if (event.getEntity() == player) {
                heard[0]++;
            }
        };
        NeoForge.EVENT_BUS.addListener(listener);
        try {
            player.setPos(helper.absolutePos(new BlockPos(1, 2, 1)).getCenter().add(0, -0.5, 0));
            player.getAbilities().invulnerable = false;
            CharacterMovementComponent mover = new CharacterMovementComponent();
            mover.setTarget(new EntityMovementTarget(player));
            ReplayBackend backend = new ReplayBackend(64);
            mover.setBackend(backend);
            for (int i = 0; i < 10 && !mover.isGrounded(); i++) {
                mover.tickMovement();
            }
            assertTrue(helper, "standing", mover.isGrounded());
            int mark = backend.latestTick();
            var jumps = Stats.CUSTOM.get(Stats.JUMP);
            int counted = player.getStats().getValue(jumps);
            float exhaustion = player.getFoodData().getExhaustionLevel();

            mover.setJumpHeld(true);
            mover.tickMovement();
            mover.setJumpHeld(false);
            mover.tickMovement();
            assertTrue(helper, "it jumped (mode " + mover.modeId() + ")", !mover.isGrounded());
            assertEq(helper, "one jump counted", counted + 1, player.getStats().getValue(jumps));
            assertEq(
                    helper,
                    "and a walking jump's food spent",
                    exhaustion + 0.05f,
                    player.getFoodData().getExhaustionLevel(),
                    1e-5f);
            assertEq(helper, "and the jump event posted", 1, heard[0]);

            assertTrue(helper, "the jump's tick was still in the ring", backend.replayFrom(mover, player, mark));
            assertEq(
                    helper,
                    "a replay counts nothing",
                    counted + 1,
                    player.getStats().getValue(jumps));
            assertEq(
                    helper,
                    "and spends nothing",
                    exhaustion + 0.05f,
                    player.getFoodData().getExhaustionLevel(),
                    1e-5f);
            assertEq(helper, "and posts nothing", 1, heard[0]);
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * A player a mover drops ten blocks is hurt by the landing. {@code ServerPlayer.checkFallDamage} is empty (vanilla
     * counts a player's fall in {@code handleMovePlayer}), so the call {@code Entity.move} makes did nothing, and a
     * player wearing a driving prefab took no fall damage at all; {@code ServerPlayerBookkeeping} counts it now. Replace
     * and Moves Only both drive the body through this same tick.
     *
     * <p>Started after a new player's sixty ticks of spawn protection, which would refuse the landing on its own.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER_BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aDrivenPlayerIsHurtByAFall(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var player = helper.makeMockServerPlayerInLevel();
        float[] fell = {-1f};
        Consumer<LivingFallEvent> listener = event -> {
            if (event.getEntity() == player) {
                fell[0] = event.getDistance();
            }
        };
        NeoForge.EVENT_BUS.addListener(listener);
        helper.runAfterDelay(61, () -> {
            try {
                player.setPos(
                        helper.absolutePos(new BlockPos(1, 12, 1)).getCenter().add(0, -0.5, 0));
                player.getAbilities().invulnerable = false;
                player.getAbilities().mayfly = false;
                player.resetFallDistance();
                player.setHealth(player.getMaxHealth());
                CharacterMovementComponent mover = new CharacterMovementComponent();
                mover.setTarget(new EntityMovementTarget(player));
                for (int i = 0; i < 3; i++) {
                    mover.tickMovement();
                }
                assertTrue(helper, "falling (" + mover.modeId() + ")", !mover.isGrounded());
                assertTrue(
                        helper, "and the fall is being counted, got " + player.fallDistance, player.fallDistance > 0f);
                for (int i = 0; i < 60 && !mover.isGrounded(); i++) {
                    mover.tickMovement();
                }
                assertTrue(helper, "it landed", mover.isGrounded());
                // all but the landing tick's own step, which Entity.checkFallDamage does not add once on the ground —
                // the same for a vanilla player, whose landing packet's drop is not counted either
                assertTrue(
                        helper, "the landing heard most of the drop, got " + fell[0], fell[0] > 8f && fell[0] <= 10f);
                assertEq(
                        helper,
                        "and cost what that fall costs",
                        player.getMaxHealth() - (float) Math.ceil(fell[0] - 3f),
                        player.getHealth(),
                        1e-3f);
                assertEq(helper, "and the fall was spent", 0f, player.fallDistance, 1e-4f);
            } finally {
                NeoForge.EVENT_BUS.unregister(listener);
                helper.getLevel().getServer().getPlayerList().remove(player);
            }
            helper.succeed();
        });
    }

    /**
     * A sprinting jump is pushed along the facing, vanilla's 0.2 a tick from {@code LivingEntity.jumpFromGround}: a
     * sprint jump goes further than the sprint. A walking jump is not pushed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSprintingJumpIsPushedAlongTheFacing(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig jumper = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        Pig runner = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 4));
        Pig walker = ESGameTestHelpers.pig(helper, new BlockPos(5, 2, 1));
        CharacterMovementComponent jumping = MoverPrefabs.give(jumper);
        CharacterMovementComponent running = MoverPrefabs.give(runner);
        CharacterMovementComponent walking = MoverPrefabs.give(walker);
        jumping.setSprintHeld(true);
        running.setSprintHeld(true);
        for (int i = 0; i < TICKS_BEFORE_THE_WALL - 1; i++) {
            push(jumping, jumper);
            push(running, runner);
            push(walking, walker);
            ESGameTestHelpers.tick(jumper);
            ESGameTestHelpers.tick(runner);
            ESGameTestHelpers.tick(walker);
        }
        assertTrue(helper, "sprinting on the ground", jumping.isSprinting() && jumping.isGrounded());
        float walkSpeed = walking.horizontalSpeed();

        jumping.setJumpHeld(true);
        walking.setJumpHeld(true);
        push(jumping, jumper);
        push(running, runner);
        push(walking, walker);
        ESGameTestHelpers.tick(jumper);
        ESGameTestHelpers.tick(runner);
        ESGameTestHelpers.tick(walker);
        assertTrue(helper, "both jumped", !jumping.isGrounded() && !walking.isGrounded());
        float gained = jumping.horizontalSpeed() - running.horizontalSpeed();
        // 4 a second, less the tick of air control pulling toward the sprint's speed
        assertTrue(helper, "the sprint jump is about 4 a second faster than the sprint: " + gained, gained > 3f);
        Vector3f going = new Vector3f(jumping.state().velocity.x, 0f, jumping.state().velocity.z).normalize();
        float yaw = jumper.getYRot() * Mth.DEG_TO_RAD;
        assertTrue(helper, "along the facing: " + going, going.dot(-Mth.sin(yaw), 0f, Mth.cos(yaw)) > 0.99f);
        assertEq(helper, "and a walking jump keeps its walk", walkSpeed, walking.horizontalSpeed(), 0.3f);
        helper.succeed();
    }

    /**
     * Vanilla's own sprint modifier is not counted a second time. {@code LivingEntity.setSprinting} hangs a transient
     * ×1.3 on the movement-speed attribute, and {@code WalkingMode} has a sprint multiplier of its own — so reading the
     * attribute raw would make a sprint 1.69× on anything with an attribute map and 1.3× on anything without.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void vanillasSprintModifierIsNotCountedTwice(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = MoverPrefabs.give(pig);
        // Asked for through the MOVER, not by setting the entity's flag. A driven body's sprint is
        // published from the simulation (MovementComponent.publishVanillaFlags), so a flag set from
        // outside is overwritten on the next tick — and this would measure a body that vanilla had
        // quietly stopped sprinting.
        mover.setSprintHeld(true);
        // and pushed the way the pig faces: vanilla sprints on a FORWARD push only, and a pig with
        // no look is measured against its own facing — pushed along +x it was strafing
        float yaw = pig.getYRot() * Mth.DEG_TO_RAD;

        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            mover.addInputVector(-Mth.sin(yaw), 0f, Mth.cos(yaw));
            ESGameTestHelpers.tick(pig);
        }

        assertTrue(helper, "the stance reached vanilla, which hangs its modifier on it", pig.isSprinting());
        assertTrue(helper, "and the mover is the one sprinting", mover.isSprinting());
        // The point of the test: ONE multiplier, not two. Vanilla's own ADD_MULTIPLIED_TOTAL 0.3 is
        // divided back out by MoveEnvSampler, so what is left is the mode's own sprint multiplier —
        // maxSpeed() for a walking mover. Counting both would be 1.69x, which is what this catches.
        assertEq(
                helper,
                "the sprint is the mode's multiplier and not vanilla's on top of it",
                mover.maxSpeed(),
                mover.horizontalSpeed(),
                0.15f);
        assertTrue(
                helper,
                "which is well short of 1.69x the walk, got " + mover.horizontalSpeed(),
                mover.horizontalSpeed() < mover.settings().characterMovement().maxSpeed * 1.6f);
        helper.succeed();
    }

    /**
     * A driven body kicks up its run's dust by how fast it goes (the user's ruling: 粒子效果应该由速度来决定) —
     * {@code canSpawnSprintParticle} with its sprint term replaced (EntityMixin). Flat out it does; stopped dead with the
     * flag still up (a wall, a move holding it where it stands) it does not; switched off it does not; walking is short
     * of the share, and a lower share makes even a walk kick it up; a body with nothing of ours is vanilla's.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDrivenBodyKicksUpRunDustByHowFastItGoes(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig runner = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent running = MoverPrefabs.give(runner);
        Pig walker = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 1));
        CharacterMovementComponent walking = MoverPrefabs.give(walker);
        running.setSprintHeld(true);
        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            push(running, runner);
            push(walking, walker);
            ESGameTestHelpers.tick(runner);
            ESGameTestHelpers.tick(walker);
        }

        assertTrue(helper, "the runner sprints", runner.isSprinting());
        assertTrue(helper, "⭐ flat out: dust, at " + running.horizontalSpeed(), runner.canSpawnSprintParticle());
        running.setRunParticles(false);
        assertTrue(helper, "⭐ switched off: none", !runner.canSpawnSprintParticle());
        running.setRunParticles(true);
        running.stopMovementImmediately();
        assertTrue(helper, "stopped dead, the flag is still up", runner.isSprinting());
        assertTrue(helper, "⭐ and no dust", !runner.canSpawnSprintParticle());

        assertTrue(
                helper,
                "the walker walks flat out, at " + walking.horizontalSpeed(),
                walking.horizontalSpeed() > walking.settings().characterMovement().maxSpeed * 0.9f
                        && !walker.isSprinting());
        assertTrue(helper, "⭐ short of the share: no dust", !walker.canSpawnSprintParticle());
        walking.setRunParticleSpeed(0.5f);
        assertTrue(
                helper,
                "⭐ at half the sprint speed, a walk kicks it up — not sprinting",
                walker.canSpawnSprintParticle());

        Pig plain = ESGameTestHelpers.pig(helper, new BlockPos(7, 2, 1));
        plain.setSprinting(true);
        assertTrue(
                helper, "a body with nothing of ours: vanilla's flag, standing still", plain.canSpawnSprintParticle());
        helper.succeed();
    }

    /**
     * The share is of the sprint the body could do now, not of the authored one: a walk under Swiftness II is past the
     * authored sprint's share and still a walk, so no dust; a sprint slowed to half by a modifier is short of it and
     * still a sprint, so dust.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void runDustIsMeasuredAgainstTheSprintTheBodyCanDoNow(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig hasted = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent walking = MoverPrefabs.give(hasted);
        hasted.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 200, 1));
        Pig slowed = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 1));
        CharacterMovementComponent running = MoverPrefabs.give(slowed);
        running.setSprintHeld(true);
        running.queueModifier(ScaledSpeedModifier.of(0.5f, -1f));
        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            push(walking, hasted);
            push(running, slowed);
            ESGameTestHelpers.tick(hasted);
            ESGameTestHelpers.tick(slowed);
        }

        var authored = walking.settings();
        float authoredSprint =
                authored.characterMovement().maxSpeed * authored.get(StanceSettings.TYPE).sprintMultiplier;
        float share = walking.runParticleSpeed();
        assertTrue(
                helper,
                "the hasted body walks past the authored sprint's share, at " + walking.horizontalSpeed(),
                !hasted.isSprinting() && walking.horizontalSpeed() > share * authoredSprint);
        assertTrue(helper, "⭐ a walk, however hasted, raises no dust", !hasted.canSpawnSprintParticle());
        assertTrue(
                helper,
                "the slowed body sprints short of the authored sprint's share, at " + running.horizontalSpeed(),
                slowed.isSprinting() && running.horizontalSpeed() < share * authoredSprint);
        assertTrue(helper, "⭐ a sprint, however slowed, raises it", slowed.canSpawnSprintParticle());
        helper.succeed();
    }

    /** Pushes forward the way the pig faces: vanilla sprints on a forward push only. */
    private static void push(CharacterMovementComponent mover, Pig pig) {
        float yaw = pig.getYRot() * Mth.DEG_TO_RAD;
        mover.addInputVector(-Mth.sin(yaw), 0f, Mth.cos(yaw));
    }

    /**
     * Levitation lifts a driven body, from a real potion. The mode's arithmetic is a unit test; this adds that
     * {@code MoveEnvSampler} reads the amplifier and turns it into vanilla's {@code 0.05 × (amplifier + 1)} per tick —
     * one block a second at amplifier 0.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void levitationLiftsADrivenBody(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = MoverPrefabs.give(pig);
        pig.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 400, 0));

        double startY = pig.getY();
        for (int i = 0; i < 40; i++) {
            ESGameTestHelpers.tick(pig);
        }

        double rose = pig.getY() - startY;
        assertTrue(helper, "two seconds of levitation I is about two blocks, got " + rose, rose > 1.0 && rose < 3.0);
        assertEq(helper, "at the effect's own speed", 1f, mover.state().velocity.y, 0.1f);
        helper.succeed();
    }

    /**
     * A driven body that falls onto slime bounces, as any entity does:
     * {@code SlimeBlock.updateEntityAfterFallOn} turns the fall round, from inside the mover's own
     * {@code Entity.move}.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aDrivenBodyBouncesOnSlime(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        // Clear of x = ±1 and z = ±1, where GameTest rings the structure in barriers two high:
        // a pig dropped at (1, 6, 1) lands on the one at (1, 2, 1) and never reaches the slime
        helper.setBlock(new BlockPos(5, 1, 5), Blocks.SLIME_BLOCK);
        // Not ESGameTestHelpers.pig: that one puts ground under a body spawned over air, which here
        // is a stone four blocks above the slime for the pig to stand on for ever
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(5, 6, 5));
        pig.goalSelector.removeAllGoals(goal -> true);
        MoverPrefabs.give(pig);
        double slime = helper.absolutePos(new BlockPos(5, 2, 5)).getY();

        double rose = riseAfterLanding(pig, () -> pig.getY() - slime);
        assertTrue(helper, "four blocks down, and back up again: rose " + rose, rose > 1.5);
        helper.succeed();
    }

    /**
     * A driven body that lands on slime keeps its speed across, as in vanilla: the block is stepped on after the
     * landing, with the bounce it made of the fall, and a bounce spares the body the slime's damping. Shown a stopped
     * fall instead, every landing on slime took 60% off.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aDrivenBodyLandingOnSlimeKeepsItsSpeedAcross(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        // wide enough to land on whichever way the test area is turned, and clear of the barriers at x, z = ±1
        for (int x = 3; x <= 7; x++) {
            for (int z = 3; z <= 7; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.SLIME_BLOCK);
            }
        }
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(5, 4, 5));
        pig.goalSelector.removeAllGoals(goal -> true);
        CharacterMovementComponent mover = MoverPrefabs.give(pig);
        // moving across all the way down (with no input the air brakes it), then left alone from the landing on
        boolean landed = false;
        for (int i = 0; i < 40 && !landed; i++) {
            mover.state().velocity.x = 2f;
            ESGameTestHelpers.tick(pig);
            landed = pig.onGround();
        }
        assertTrue(helper, "it landed on the slime", landed);
        float landing = mover.horizontalSpeed();
        // the frame after the landing takes what the slime did: the bounce, and no damping with it. That frame starts
        // on
        // the ground with no input, so the walk brakes it by about half anyway; the damping on top took it to nothing
        ESGameTestHelpers.tick(pig);
        float after = mover.horizontalSpeed();
        assertTrue(helper, "moving across as it landed: " + landing, landing > 1.5f);
        assertTrue(
                helper,
                "and still moving across off the bounce: " + after + " against " + landing,
                after > landing * 0.3f);
        helper.succeed();
    }

    /**
     * A driven body's vanilla limbs swing while it walks — {@code walkAnimation}, which every
     * vanilla renderer draws the legs from. Real ticks, in the order the level runs them: the stride
     * is measured from where the entity was at the start of the tick, and the mover moves it after
     * the entity's own tick.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aDrivenBodysLegsSwingAsItWalks(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 2));
        CharacterMovementComponent mover = MoverPrefabs.give(pig);
        double startZ = pig.getZ();
        helper.onEachTick(() -> mover.addInputVector(0f, 0f, 1f));
        // fifteen of the PIG's ticks, not of the test's: the level ticks it on its own schedule
        helper.succeedWhen(() -> {
            if (pig.tickCount < 15) {
                throw new GameTestAssertException("the level has ticked the pig " + pig.tickCount + " times");
            }
            float speed = pig.walkAnimation.speed();
            assertTrue(helper, "it walked, " + (pig.getZ() - startZ), pig.getZ() - startZ > 1.0);
            assertTrue(helper, "and its legs swing, at " + speed, speed > 0.3f);
            // and vanilla's own step of them is skipped — RemotePlayer.tick makes one every tick on a
            // watching client, and with the mover's that would swing the legs twice as fast
            float position = pig.walkAnimation.position();
            pig.calculateEntityAnimation(false);
            assertEq(helper, "vanilla does not step them a second time", position, pig.walkAnimation.position(), 0f);
        });
    }

    /**
     * A mob a mover drives is moved by it alone, also one that moves itself in a {@code travel} of its own and never
     * comes to {@code LivingEntity}'s: a flier, a fish in water. The control is the same mob undriven.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDrivenFlierIsNotMovedTwice(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        for (EntityType<? extends Mob> kind :
                List.of(EntityType.PHANTOM, EntityType.GHAST, EntityType.ALLAY, EntityType.COD)) {
            String name = kind.toShortString() + ": ";
            for (int x : new int[] {2, 6}) {
                helper.setBlock(new BlockPos(x, 3, 3), kind == EntityType.COD ? Blocks.WATER : Blocks.AIR);
            }
            Mob bare = helper.spawnWithNoFreeWill(kind, new BlockPos(2, 3, 3));
            Mob driven = helper.spawnWithNoFreeWill(kind, new BlockPos(6, 3, 3));
            MoverPrefabs.give(driven);
            assertTrue(helper, name + "a mover drives it", DrivenEntities.isDriven(driven));
            assertTrue(helper, name + "undriven it goes on its own", wentOnItsOwn(bare) > 0.05);
            assertEq(helper, name + "nothing but its mover moves it", 0.0, wentOnItsOwn(driven), 1e-9);
            bare.discard();
            driven.discard();
        }
        helper.setBlock(new BlockPos(2, 3, 3), Blocks.AIR);
        helper.setBlock(new BlockPos(6, 3, 3), Blocks.AIR);
        helper.succeed();
    }

    /** How far a mob goes by its own tick, before any mover runs, with a push upwards. */
    private static double wentOnItsOwn(Mob mob) {
        mob.setDeltaMovement(0, 0.2, 0);
        Vec3 was = mob.position();
        mob.tick();
        return mob.position().distanceTo(was);
    }

    /**
     * A driven body walks slower over slime, as any entity does: {@code SlimeBlock.stepOn} damps the walk. Slower only,
     * not by vanilla's amount ({@code EntityMovementTarget.standOn}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDrivenBodyWalksSlowerOverSlime(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        for (int x = -1; x <= 8; x++) {
            helper.setBlock(new BlockPos(x, 1, 4), Blocks.SLIME_BLOCK);
        }
        Pig plain = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        Pig slowed = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 4));
        CharacterMovementComponent plainMover = MoverPrefabs.give(plain);
        CharacterMovementComponent slowedMover = MoverPrefabs.give(slowed);

        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            plainMover.addInputVector(1f, 0f, 0f);
            slowedMover.addInputVector(1f, 0f, 0f);
            ESGameTestHelpers.tick(plain);
            ESGameTestHelpers.tick(slowed);
        }

        float plainSpeed = plainMover.horizontalSpeed();
        float slowedSpeed = slowedMover.horizontalSpeed();
        assertEq(
                helper,
                "the control walks at its authored speed",
                plainMover.settings().characterMovement().maxSpeed,
                plainSpeed,
                0.1f);
        assertTrue(
                helper,
                "the slowed one stands on the slime",
                slowed.onGround()
                        && slowed.level().getBlockState(slowed.getOnPosLegacy()).is(Blocks.SLIME_BLOCK));
        assertTrue(
                helper,
                "over slime it walks slower: " + slowedSpeed + " against " + plainSpeed,
                slowedSpeed < plainSpeed * 0.8f);
        assertTrue(helper, "but it does walk: " + slowedSpeed, slowedSpeed > 0.3f);
        helper.succeed();
    }

    /**
     * How far {@code height} climbs again once it has come down to the ground — the ground being
     * where it first stops falling, within a few hundredths.
     */
    static double riseAfterLanding(Entity body, DoubleSupplier height) {
        boolean landed = false;
        double highest = 0.0;
        for (int i = 0; i < 100; i++) {
            ESGameTestHelpers.tick(body);
            double now = height.getAsDouble();
            if (!landed) {
                landed = now < 0.05;
            } else {
                highest = Math.max(highest, now);
            }
        }
        return landed ? highest : -1.0;
    }
}
