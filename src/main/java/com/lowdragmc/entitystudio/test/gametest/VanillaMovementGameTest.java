package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget;
import com.lowdragmc.entitystudio.runtime.movement.MoveEnvSampler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>The vanilla behaviours a driven body lost, back, against real blocks and real potions.</b>
 *
 * <p>Cancelling {@code LivingEntity.travel} takes away the whole of vanilla's movement, and the
 * javadoc on {@code LivingEntityMixin} used to list what that cost: elytra flight, levitation,
 * slow-falling, dolphin's grace, the water-efficiency attribute and the block-slipperiness curve —
 * plus the two nobody had written down, ladders and creative flight.
 *
 * <p>The unit tests prove the modes are right given a {@link MoveEnv}. <b>These prove something set
 * it.</b> That is not a formality: {@code MoveEnv.climbable} was sampled correctly, every tick, for
 * months, and no mode read it — a whole feature missing behind a field that looked handled.
 *
 * <h2>Two things about the harness that are easy to lose an afternoon to</h2>
 *
 * <ol>
 *   <li>⚠️ <b>GameTest sizes its barrier box to the structure, and {@code empty} is one block.</b> A
 *       body at walking pace hits the invisible wall in about a second and stops dead, with no
 *       error. Anything measuring speed here has to sample within a handful of ticks — the
 *       acceleration curve is complete in three — and anything measuring distance has to go
 *       upward.</li>
 *   <li>⚠️ <b>A mock player cannot carry a prefab.</b> {@code makeMockServerPlayerInLevel} has a
 *       connection that has negotiated no channels, so NeoForge's attachment sync throws
 *       "Payload neoforge:sync_attachments may not be sent to the client!" the moment a mount is
 *       attached. The two player-only facts are therefore driven through a standalone mover, which
 *       is a sharper test anyway: it isolates "the mover flies the body" from the mount plumbing
 *       that {@code ESMountGameTest} already covers.</li>
 * </ol>
 */
@GameTestHolder(EntityStudio.MODID)
public final class VanillaMovementGameTest {

    private VanillaMovementGameTest() {}

    /**
     * A batch of its own for the two tests that need a mock player.
     *
     * <p>⚠️ <b>A mock player is a broadcast target with a connection that can receive nothing.</b>
     * {@code makeMockServerPlayerInLevel} puts a real {@code ServerPlayer} in the level over a
     * connection that has negotiated no channels, so the moment <i>any</i> test running beside it
     * publishes component state to the players tracking an entity, the send throws
     * "Payload entitystudio:component_state may not be sent to the client!" — and the test that
     * fails is the one holding the player, not the one that sent it. Batches run one after another,
     * so putting these two on their own is what makes them about what they say they are about.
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
     * Stands a body in the ladder's block, <b>clear of the ladder's own collision plate</b>.
     *
     * <p>⚠️ A ladder is not a pass-through block. {@code LadderBlock} has a real collision shape
     * three sixteenths thick against its wall, which is why you can stand on the lip of one — and a
     * 0.8-wide body dropped in the middle of the block overlaps it by nine hundredths. Vanilla never
     * produces that arrangement, because a body that walks into a ladder is pushed out to the edge
     * of the plate; {@code helper.spawn} does, because it teleports. The result is a body that is
     * genuinely stuck: {@code Entity.move} refuses every axis, so the mode is right, the input is
     * right and the position never changes — which is exactly what this looks like from a failing
     * assertion, and nothing anywhere says "you are inside a block".
     */
    private static void standOnTheLadder(GameTestHelper helper, net.minecraft.world.entity.Entity entity, BlockPos at) {
        var centre = helper.absolutePos(at).getCenter();
        entity.setPos(centre.x - 0.12, helper.absolutePos(at).getY(), centre.z);
    }

    /**
     * <b>A body with no {@code onClimbable} climbs what the ladder hook calls a ladder</b> — here an open trapdoor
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
                        .setValue(net.minecraft.world.level.block.TrapDoorBlock.FACING, Direction.WEST)
                        .setValue(net.minecraft.world.level.block.TrapDoorBlock.OPEN, true));
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 5, 1));
        CharacterMovementComponent mover = MoverPrefabs.give(entity);
        standOnTheLadder(helper, entity, new BlockPos(1, 5, 1));

        // ⚠️ the sampler itself, with the feet in the hatch: a body that slips out of it is in the ladder below in a
        // tick or two, climbing by the tag — which the old sampler said too, so the mode alone proves nothing here
        com.lowdragmc.entitystudio.core.movement.MoveEnv env = new com.lowdragmc.entitystudio.core.movement.MoveEnv();
        com.lowdragmc.entitystudio.runtime.movement.MoveEnvSampler.sample(entity, env, mover.settings());
        assertTrue(helper, "a body standing in a hatch over a ladder is on something it can climb", env.climbable);
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "and climbs it", MovementModes.CLIMBING, mover.modeId());
        helper.succeed();
    }

    /**
     * <b>A body inside a ladder climbs it.</b>
     *
     * <p>The whole chain, none of which existed: a real {@code minecraft:ladder} → the sampler's
     * {@code onClimbable} / {@code BlockTags.CLIMBABLE} read → the table-level rule → a mode that
     * hauls on a horizontal collision. Before this the same body walked into the ladder and slid
     * back down it, because everything Minecraft knows about ladders is inside the method this
     * project cancels.
     *
     * <p>It is also the test that found the guard bug: standing at the foot of a ladder is a
     * <i>vertical</i> collision, so a lift that refused to fire against one could never start a
     * climb — right mode, right input, and the body at exactly its starting height for two seconds.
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
     * <b>Thirty blocks of ladder is not thirty blocks of fall damage.</b>
     *
     * <p>{@code handleOnClimbable} opens with {@code resetFallDistance()} and this is the only test
     * that can see it: {@code MovementMode.clearsFallDistance} is a property the solver states and
     * {@code MovementComponent} acts on, so both halves have to be connected. Sliding rather than
     * climbing on purpose — the accumulator only grows on the way down, which is exactly the
     * direction a ladder is dangerous in.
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
        // ⚠️ AND still be in the air. Vanilla resets the accumulator itself the moment anything
        // lands (Entity.checkFallDamage's first branch), so a slide that reaches the bottom of the
        // ladder inside the loop asserts nothing at all — which is exactly what the first version of
        // this test did, and it stayed green with the clearing removed.
        assertTrue(helper, "and still be sliding rather than standing at the bottom", !entity.onGround());
        assertEq(helper, "still on the ladder all the way", MovementModes.CLIMBING, mover.modeId());
        assertEq(helper, "and the world has been told to forget the drop", 0f, entity.fallDistance, 1e-4f);
        helper.succeed();
    }

    /**
     * <b>The sampler tells a ladder from a scaffold.</b>
     *
     * <p>{@link MoveEnv#scaffolding} exists for one difference — crouching holds you on a ladder and
     * lowers you on a scaffold — and it is worth a whole field only if something ever sets it
     * differently for the two. That the mode then does the right thing with it is a unit test, and
     * has to be: vanilla will not let a non-player body sink through scaffolding at all, because
     * {@code ScaffoldingBlock}'s collision shape asks {@code isDescending()}, which is the crouch
     * <i>pose</i> and something only a player ever adopts.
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
     * <b>A creative-mode player driven by a mover flies — once something asks it to.</b>
     *
     * <p>⚠️ <b>This test used to say "the ability is the whole trigger", and that is what changed.</b>
     * Setting {@code Abilities.flying} was enough, because the mode read it; the double tap that set
     * it was vanilla's, in {@code LocalPlayer.aiStep}, and a mover that had never heard of flight
     * flew anyway. Now the permission ({@code Abilities.mayfly}) and the decision
     * ({@code CharacterMoveBlock.flying}, flipped by a {@code TOGGLE_FLY} request) are separate, so
     * this test grants the first and asks for the second — and the flag it used to set is now an
     * <i>output</i>, asserted at the end.
     *
     * <p>The request is set straight on the mover, because there is no client here to press a key.
     *
     * <p>⚠️ <b>{@code setIntentFlag} and not {@code pulseIntentFlag}</b>, and the difference is a
     * trap worth naming: a pulse is held in {@code commandedFlags}, which {@code gatherAndApply}
     * folds into the request — and {@code StandaloneBackend.tick} never calls it. A hand-made mover
     * with no producers therefore drops every pulsed flag silently, which is exactly how this test
     * first read "asked for flight, still walking".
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
            var legs = mover.state().peek(com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock.TYPE);
            assertTrue(
                    helper,
                    "the ask reached the state (legs=" + (legs == null ? "unallocated" : String.valueOf(legs.flying))
                            + ", mode=" + mover.modeId()
                            + ", mayfly=" + player.getAbilities().mayfly + ")",
                    legs != null && legs.flying);
            // ⚠️ Let the descent it arrived with be arrested first. This body took off while
            // falling, and flight damps the vertical rather than zeroing it — vanilla's own
            // 0.6-per-tick retention, which FlyingMode keeps. Measuring from the instant of
            // take-off would be measuring that arrest, which is 0.07 blocks and reads exactly like
            // gravity still being on.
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
     * <b>An open elytra flies the body forward instead of dropping it.</b>
     *
     * <p>Same division as flight: {@code Player.startFallFlying} sets vanilla's shared flag 7, and
     * everything that keeps it set — the durability tick, the replication, the landing that clears
     * it — is vanilla's and outside {@code travel}. What was missing was the flight model, which is
     * the part {@code travel} was doing.
     *
     * <p>Measured as "goes further forward than it drops", because that is what a glide <i>is</i>
     * and it is false for every other mode a body can be in.
     */
    @GameTest(template = "empty", batch = MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void anOpenElytraGlidesRatherThanFalls(GameTestHelper helper) {
        var player = helper.makeMockServerPlayerInLevel();
        try {
            player.setPos(helper.absolutePos(new BlockPos(1, 8, 1)).getCenter());
            player.setYRot(0f); // looking along +Z, level
            player.setXRot(0f);
            player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
            player.startFallFlying();
            CharacterMovementComponent mover = new CharacterMovementComponent();
            mover.setTarget(new EntityMovementTarget(player));
            mover.setControlRotation(0f, 0f);

            double startY = player.getY();
            double startZ = player.getZ();
            for (int i = 0; i < 40; i++) {
                mover.setControlRotation(0f, 0f);
                mover.tickMovement();
            }

            assertEq(helper, "the flag is the whole trigger", MovementModes.GLIDING, mover.modeId());
            assertTrue(helper, "and the mover says so", mover.isGliding());
            double sank = startY - player.getY();
            double flew = player.getZ() - startZ;
            assertTrue(helper, "it should have gone somewhere, got " + flew, flew > 1.0);
            assertTrue(helper, "further forward than down: " + flew + " vs " + sank, flew > sank);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * <b>A potion of Swiftness makes a driven body walk faster.</b>
     *
     * <p>The attribute reached {@code MoveEnv} all along, in a field nothing read. Every speed and
     * slowness effect in the game therefore did nothing at all to anything wearing a mover, and the
     * field being present is precisely what made it look handled.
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
     * <b>Vanilla's own sprint modifier is not counted a second time.</b>
     *
     * <p>{@code LivingEntity.setSprinting} hangs a transient ×1.3 on the movement-speed attribute,
     * and {@code WalkingMode} has a sprint multiplier of its own — so reading the attribute raw
     * would make a sprint 1.69× on anything with an attribute map and 1.3× on anything without.
     * The subject here is sprinting <i>as far as vanilla is concerned</i> and has never been sent
     * {@code MoveFlags.SPRINT}, so the only thing that could speed it up is the double count.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void vanillasSprintModifierIsNotCountedTwice(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = MoverPrefabs.give(pig);
        // ⚠️ Asked for through the MOVER, not by setting the entity's flag. A driven body's sprint
        // is published from the simulation now (MovementComponent.publishVanillaFlags), so a flag
        // set from outside is overwritten on the next tick — and this test would be measuring a body
        // that vanilla had quietly stopped sprinting.
        mover.setSprintHeld(true);
        // ⚠️ and pushed the way the pig faces: vanilla sprints on a FORWARD push only, and a pig with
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
     * ⭐ <b>A driven body kicks up its run's dust by how fast it goes</b> (the user, 11-08: 粒子效果应该由速度来决定) —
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

    /** Pushes forward the way the pig faces: vanilla sprints on a forward push only. */
    private static void push(CharacterMovementComponent mover, Pig pig) {
        float yaw = pig.getYRot() * Mth.DEG_TO_RAD;
        mover.addInputVector(-Mth.sin(yaw), 0f, Mth.cos(yaw));
    }

    /**
     * <b>Levitation lifts a driven body, from a real potion.</b>
     *
     * <p>One of the four effects {@code LivingEntityMixin} listed as given up. The mode's arithmetic
     * is a unit test; what this adds is that {@code MoveEnvSampler} reads the amplifier and turns it
     * into the right speed — vanilla's {@code 0.05 × (amplifier + 1)} per tick, which at amplifier 0
     * is one block a second.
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
     * <b>A driven body that falls onto slime bounces</b>, as any entity does:
     * {@code SlimeBlock.updateEntityAfterFallOn} turns the fall round, from inside the mover's own
     * {@code Entity.move}.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aDrivenBodyBouncesOnSlime(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        // ⚠️ Clear of x = ±1 and z = ±1, where GameTest rings the structure in barriers two high:
        // a pig dropped at (1, 6, 1) lands on the one at (1, 2, 1) and never reaches the slime
        helper.setBlock(new BlockPos(5, 1, 5), Blocks.SLIME_BLOCK);
        // ⚠️ Not ESGameTestHelpers.pig: that one puts ground under a body spawned over air, which here
        // is a stone four blocks above the slime for the pig to stand on for ever
        Pig pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(5, 6, 5));
        pig.goalSelector.removeAllGoals(goal -> true);
        MoverPrefabs.give(pig);
        double slime = helper.absolutePos(new BlockPos(5, 2, 5)).getY();

        double rose = riseAfterLanding(pig, () -> pig.getY() - slime);
        assertTrue(helper, "four blocks down, and back up again: rose " + rose, rose > 1.5);
        helper.succeed();
    }

    /**
     * <b>A driven body's vanilla limbs swing while it walks</b> — {@code walkAnimation}, which every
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
                throw new net.minecraft.gametest.framework.GameTestAssertException(
                        "the level has ticked the pig " + pig.tickCount + " times");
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
     * How far {@code height} climbs again once it has come down to the ground — the ground being
     * where it first stops falling, within a few hundredths.
     */
    static double riseAfterLanding(net.minecraft.world.entity.Entity body, java.util.function.DoubleSupplier height) {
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
