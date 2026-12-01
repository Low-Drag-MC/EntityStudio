package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.instant.JumpImpulseEffect;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.*;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * The movement solver driving a real entity in a real world.
 *
 * <p>What the unit tests cannot reach: {@code MoveEnvSampler} reading actual blocks, and
 * {@code EntityMovementTarget} landing the result through {@code Entity.move}, which is where vanilla's collision,
 * step-up and block side effects come from. The unit tests prove the solver is right; these prove it is connected.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MovementGameTest {

    private MovementGameTest() {}

    /**
     * How long these may walk before the test area's own barrier is in the way.
     *
     * <p>GameTest sizes its barrier box to the structure, and {@code empty} is one block, so a subject at walking pace
     * reaches the wall in about a second and stops dead. That makes anything measured over a longer run meaningless,
     * so these measure the acceleration curve, which is complete in three ticks, rather than distance over time.
     */
    private static final int TICKS_BEFORE_THE_WALL = 10;

    private static StudioEntity spawnMover(GameTestHelper helper, BlockPos at) {
        // A floor, because the empty template is a single block: without it the subject walks off within two ticks,
        // falls, and grinds against the structure's side, and travel and speed assertions still pass on that.
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.give(entity);
        return entity;
    }

    /**
     * Real water, sampled from real blocks.
     *
     * <p>The unit tests set {@code MoveEnv.fluidHeight} by hand, which proves the rule fires but not that anything sets
     * it: {@code MoveEnvSampler} calling {@code Entity.getFluidHeight} is the join between "there is water here" and
     * "the solver knows", the kind of seam that can be missing while every test above it stays green.
     *
     * <p>Also where the whole chain runs: a block of water, a sampler, a table-level rule, a mode nobody asked for by
     * name, and vanilla's own {@code move} landing the result.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEntityInWaterSwims(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent movement = entity.movement();
        fillPool(helper);

        for (int i = 0; i < 6; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertEq(
                helper,
                "deep water should have taken over, whatever it was doing",
                MovementModes.SWIMMING,
                movement.modeId());
        assertTrue(
                helper,
                "and it is a swimming mode, not just an id",
                movement.settings() != null && !movement.isFalling());

        // sinking, but nothing like falling: the point of the mode is that the medium is thick
        double sank = entity.getY();
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(entity);
        }
        sank -= entity.getY();
        assertTrue(helper, "it should have settled downward, got " + sank, sank >= 0.0);
        assertTrue(helper, "but nowhere near falling speed, got " + sank, sank < 2.0);
        assertEq(helper, "and still be swimming", MovementModes.SWIMMING, movement.modeId());
        helper.succeed();
    }

    /**
     * Out of the water, back to falling: the half of the rule that lives in the mode.
     *
     * <p>Entering is a table-level transition; leaving is {@code SwimmingMode} noticing, because
     * only the mode that is in the fluid can. Both halves have to work or a mover swims through the
     * air after climbing out, and nothing throws.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void leavingTheWaterEndsTheSwim(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent movement = entity.movement();
        fillPool(helper);

        for (int i = 0; i < 6; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "in the water first", MovementModes.SWIMMING, movement.modeId());

        drainPool(helper);
        for (int i = 0; i < 6; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(
                helper,
                "out of the water it must not still be swimming, got " + movement.modeId(),
                !MovementModes.SWIMMING.equals(movement.modeId()));
        helper.succeed();
    }

    /**
     * Jump held at the surface of a deep pool: the body bobs out of the water and back, and stays a swimmer through
     * each bob ({@code SwimmingSettings.stopImmersionDepth}), so an animation following "is swimming" does not flicker.
     * It used to fall every time its feet left the water, until it was the start depth deep again: 8 mode changes in
     * 100 ticks, 20 of them falling. Thrown well clear of the water, it still leaves the swim.
     */
    @GameTest(template = "empty", batch = "swim_surface")
    @PrefixGameTestTemplate(false)
    public static void aSwimmerHoldingJumpAtTheSurfaceStaysSwimming(GameTestHelper helper) {
        InputProducerGameTest.registerTestTypes();
        ESGameTestHelpers.buildFloor(helper);
        // a pool four deep (y 2..5) at x, z 1..3, walled a block above its top
        var stone = Blocks.STONE.defaultBlockState();
        for (int y = 2; y <= 6; y++) {
            for (int i = 0; i <= 4; i++) {
                helper.setBlock(new BlockPos(i, y, 0), stone);
                helper.setBlock(new BlockPos(i, y, 4), stone);
                helper.setBlock(new BlockPos(0, y, i), stone);
                helper.setBlock(new BlockPos(4, y, i), stone);
            }
        }
        fill(helper, 1, 2, 1, 3, 5, 3, Blocks.WATER.defaultBlockState());
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 3, 2));
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject("Swimmer");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new InputProducerGameTest.ScriptedProducer().asking(0f, 0f, MoveFlags.JUMP));
            return root;
        });
        CharacterMovementComponent movement = body.movement();
        for (int i = 0; i < 60; i++) {
            ESGameTestHelpers.tick(body);
        }
        // a water source's top is 8/9 of its block
        double surface = helper.absolutePos(new BlockPos(0, 5, 0)).getY() + 8.0 / 9.0;
        String last = movement.modeId();
        int changes = 0;
        int notSwimming = 0;
        int out = 0;
        for (int i = 0; i < 100; i++) {
            ESGameTestHelpers.tick(body);
            String mode = movement.modeId();
            if (!mode.equals(last)) {
                changes++;
            }
            if (!MovementModes.SWIMMING.equals(mode)) {
                notSwimming++;
            }
            if (body.getY() > surface) {
                out++;
            }
            last = mode;
        }
        assertTrue(helper, "the feet came out of the water now and then: " + out + " of 100 ticks", out > 0);
        assertTrue(
                helper,
                "and it swam through it: " + changes + " mode changes, " + notSwimming + " ticks not swimming",
                changes < 2 && notSwimming == 0);

        movement.setVelocity(0f, 12f, 0f);
        boolean left = false;
        for (int i = 0; i < 10 && !left; i++) {
            ESGameTestHelpers.tick(body);
            left = !MovementModes.SWIMMING.equals(movement.modeId());
        }
        assertTrue(helper, "thrown out of the water, it falls: " + movement.modeId(), left);
        body.discard();
        helper.succeed();
    }

    /**
     * A swimmer climbs out onto a bank level with the water, and not onto one a block higher (doc 50 §4.10 ②).
     * Vanilla's climb out ({@code LivingEntity.travel}), which this mover once lacked: a body that went into a pond
     * could not leave it, and navigation could plan no way out of water but a beach.
     *
     * <p>Four swim at the far bank of a pool two deep, each at its own stretch of it: pushing and holding Jump, as a
     * person swims for a bank, at a bank level with the water (its top the water block's top) and at the same with two
     * layers of snow on it (the 2/16 navigation allows on top, {@code NavAgent.SWIM_EXIT}); asking a velocity that
     * rises, as a path follower does, at a level bank (a velocity request once took the climb's speed away); and
     * pushing and holding Jump at a bank a block higher, which is not climbed.
     *
     * <p>Alone in its batch: its pool and bank fill ten blocks by ten, and the grid puts the next test six away.
     */
    @GameTest(template = "empty", batch = "swim_out")
    @PrefixGameTestTemplate(false)
    public static void aSwimmerClimbsOutOntoABankLevelWithTheWater(GameTestHelper helper) {
        InputProducerGameTest.registerTestTypes();
        ESGameTestHelpers.buildFloor(helper);
        // a pool two deep at x 1..8, z 1..4, walled to the water's top; beyond it a bank (z 5..8) level with the water
        // — snow on it at x 3..4, a block higher at x 7..9 — and a wall behind it, so a body that climbs out stays on
        // it
        var stone = Blocks.STONE.defaultBlockState();
        for (int y = 2; y <= 3; y++) {
            for (int x = 0; x <= 9; x++) {
                helper.setBlock(new BlockPos(x, y, 0), stone);
                for (int z = 5; z <= 8; z++) {
                    helper.setBlock(new BlockPos(x, y, z), stone);
                }
            }
            for (int z = 0; z <= 4; z++) {
                helper.setBlock(new BlockPos(0, y, z), stone);
                helper.setBlock(new BlockPos(9, y, z), stone);
            }
        }
        var snow = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 2);
        for (int z = 5; z <= 8; z++) {
            for (int x = 3; x <= 4; x++) {
                helper.setBlock(new BlockPos(x, 4, z), snow);
            }
            for (int x = 7; x <= 9; x++) {
                helper.setBlock(new BlockPos(x, 4, z), stone);
            }
        }
        for (int x = 0; x <= 9; x++) {
            for (int y = 4; y <= 6; y++) {
                helper.setBlock(new BlockPos(x, y, 9), stone);
            }
        }
        fill(helper, 1, 2, 1, 8, 3, 4, Blocks.WATER.defaultBlockState());
        StudioEntity level = swimmingAshore(helper, new BlockPos(1, 3, 3), 0f);
        StudioEntity snowy = swimmingAshore(helper, new BlockPos(3, 3, 3), 0f);
        // asking to rise only slowly: a request that rises well gets it out anyway, the climb's speed carried into
        // the fall out of the water; slowly, only the climb's own speed up the bank's face gets it out in time
        StudioEntity steered = swimmingAshore(helper, new BlockPos(5, 3, 3), 0.3f);
        StudioEntity higher = swimmingAshore(helper, new BlockPos(7, 3, 3), 0f);
        double bankTop = helper.absolutePos(new BlockPos(0, 4, 0)).getY();
        double bankFace = helper.absolutePos(new BlockPos(0, 0, 5)).getZ();
        for (int i = 0; i < 80; i++) {
            ESGameTestHelpers.tick(level);
            ESGameTestHelpers.tick(snowy);
            ESGameTestHelpers.tick(steered);
            ESGameTestHelpers.tick(higher);
            if (i == 39) {
                // rising at 0.3 a second it would still be a second and more short of the water's top
                assertOnTheBank(
                        helper,
                        steered,
                        bankTop,
                        bankFace,
                        "asked by a velocity, as a path follower asks, it climbs at the climb's speed — out in two seconds");
            }
        }
        assertOnTheBank(helper, level, bankTop, bankFace, "out onto the bank level with the water");
        assertOnTheBank(helper, snowy, bankTop + 2.0 / 16.0, bankFace, "and onto it with two layers of snow on it");
        assertTrue(
                helper,
                "but not up a bank a block higher: at z " + (higher.getZ() - bankFace) + " from its face",
                higher.getZ() < bankFace);
        level.discard();
        snowy.discard();
        steered.discard();
        higher.discard();
        helper.succeed();
    }

    /**
     * And out of a pool a block deep, the body standing on its bottom, asked by a velocity that rises as a path
     * follower asks: the climb's probe is out of the water only near its top, so a body on the bottom has to come up
     * first.
     */
    @GameTest(template = "empty", batch = "swim_out_shallow")
    @PrefixGameTestTemplate(false)
    public static void aSwimmerClimbsOutOfAPoolABlockDeep(GameTestHelper helper) {
        InputProducerGameTest.registerTestTypes();
        ESGameTestHelpers.buildFloor(helper);
        // a pool a block deep at x 1..3, z 1..3, a bank level with it beyond (z 4..6) and a wall behind that
        var stone = Blocks.STONE.defaultBlockState();
        for (int x = 0; x <= 4; x++) {
            helper.setBlock(new BlockPos(x, 2, 0), stone);
            for (int z = 4; z <= 6; z++) {
                helper.setBlock(new BlockPos(x, 2, z), stone);
            }
            for (int y = 3; y <= 5; y++) {
                helper.setBlock(new BlockPos(x, y, 7), stone);
            }
        }
        for (int z = 0; z <= 3; z++) {
            helper.setBlock(new BlockPos(0, 2, z), stone);
            helper.setBlock(new BlockPos(4, 2, z), stone);
        }
        fill(helper, 1, 2, 1, 3, 2, 3, Blocks.WATER.defaultBlockState());
        StudioEntity swimmer = swimmingAshore(helper, new BlockPos(2, 2, 2), 1.5f);
        double bankTop = helper.absolutePos(new BlockPos(0, 3, 0)).getY();
        double bankFace = helper.absolutePos(new BlockPos(0, 0, 4)).getZ();
        for (int i = 0; i < 80; i++) {
            ESGameTestHelpers.tick(swimmer);
        }
        assertOnTheBank(helper, swimmer, bankTop, bankFace, "out of the shallow pool onto its bank");
        swimmer.discard();
        helper.succeed();
    }

    private static void assertOnTheBank(
            GameTestHelper helper, StudioEntity body, double top, double face, String what) {
        assertTrue(
                helper,
                what + ": at y " + (body.getY() - top) + " from the bank's top, z " + (body.getZ() - face)
                        + " from its face",
                body.getY() >= top - 1.0E-3 && body.getZ() > face);
    }

    private static void fill(GameTestHelper helper, int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    helper.setBlock(new BlockPos(x, y, z), state);
                }
            }
        }
    }

    /**
     * A body swimming for a bank at +Z: pushing forward with Jump held, as a person swims, when {@code rising} is 0;
     * otherwise asking for a world velocity forward and {@code rising} up, as a path follower does.
     */
    private static StudioEntity swimmingAshore(GameTestHelper helper, BlockPos at, float rising) {
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        body.setYRot(0f);
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject("Swimmer");
            root.addComponent(new CharacterMovementComponent());
            InputProducerGameTest.ScriptedProducer asks = new InputProducerGameTest.ScriptedProducer();
            root.addComponent(rising > 0f ? asks.movingAt(0f, rising, 2.2f) : asks.asking(1f, 0f, MoveFlags.JUMP));
            return root;
        });
        return body;
    }

    /** Two blocks deep, so {@code getFluidHeight} clears the default threshold comfortably. */
    private static void fillPool(GameTestHelper helper) {
        for (int y = 2; y <= 3; y++) {
            for (int x = 0; x <= 3; x++) {
                for (int z = 0; z <= 3; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.WATER);
                }
            }
        }
    }

    private static void drainPool(GameTestHelper helper) {
        for (int y = 2; y <= 3; y++) {
            for (int x = 0; x <= 3; x++) {
                for (int z = 0; z <= 3; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                }
            }
        }
    }

    /** Intent in, distance out — through the sampler, the solver and vanilla's own collision. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEntityWalksWhenGivenIntent(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent movement = entity.movement();
        assertTrue(helper, "it has a mover", movement != null);

        double startZ = entity.getZ();
        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            movement.addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(entity);
        }

        double travelled = entity.getZ() - startZ;
        assertTrue(helper, "it should have covered ground, got " + travelled, travelled > 1.0);
        assertEq(
                helper,
                "and reached its walking speed",
                movement.settings().characterMovement().maxSpeed,
                movement.horizontalSpeed(),
                0.05f);
        assertEq(helper, "on the ground", MovementModes.WALKING, movement.modeId());
        helper.succeed();
    }

    /** No intent, no motion — and a real stop, not a creep a blend would read as walking. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEntityWithNoIntentComesToRest(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent movement = entity.movement();

        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            movement.addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(entity);
        }
        for (int i = 0; i < 40; i++) {
            ESGameTestHelpers.tick(entity); // nothing asked for
        }

        assertEq(helper, "stopped dead", 0f, movement.horizontalSpeed(), 1e-4f);
        helper.succeed();
    }

    /** Gravity is sampled from the world, and the floor is found by vanilla's own sweep. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEntityFallsAndLands(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 6, 1));
        CharacterMovementComponent movement = entity.movement();
        double startY = entity.getY();

        for (int i = 0; i < 5; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(helper, "it should be falling", movement.isFalling());
        assertTrue(helper, "and going down, got " + movement.verticalSpeed(), movement.verticalSpeed() < 0f);

        for (int i = 0; i < 60 && !movement.isGrounded(); i++) {
            ESGameTestHelpers.tick(entity);
        }

        assertTrue(helper, "it should have landed", movement.isGrounded());
        assertEq(helper, "and be walking again", MovementModes.WALKING, movement.modeId());
        assertEq(helper, "with no residual fall speed", 0f, movement.verticalSpeed(), 1e-4f);
        assertTrue(helper, "and be lower than it started", entity.getY() < startY);
        helper.succeed();
    }

    /**
     * A jump leaves the ground as high as vanilla's, and comes back.
     *
     * <p>The height is the point. The jump is an instant effect that puts the body in the air mode before the modes
     * are asked (Unreal's shape), and the air mode takes its gravity off before it moves, which on the tick the body
     * leaves the ground would rise it a third of a block less than vanilla's 0.42 a tick, and not clear a block.
     * {@code FallingMode}'s take-off tick is what keeps it: the peak is vanilla's arc without its drag, 1.32.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEntityJumpsAndLands(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, JUMP_AT);
        CharacterMovementComponent movement = entity.movement();
        double groundY = standing(helper, entity);

        movement.setJumpHeld(true);
        step(entity);
        assertTrue(helper, "in the air mode: " + movement.modeId(), movement.isFalling());
        assertEq(
                helper,
                "and up by vanilla's 0.42 on the tick it jumped",
                0.42f,
                (float) (entity.getY() - groundY),
                1e-3f);
        movement.setJumpHeld(false);

        double peak = entity.getY();
        for (int i = 0; i < 60 && !movement.isGrounded(); i++) {
            step(entity);
            peak = Math.max(peak, entity.getY());
        }

        assertEq(helper, "as high as vanilla's jump without its drag", 1.32f, (float) (peak - groundY), 0.01f);
        assertTrue(helper, "and come back down", movement.isGrounded());
        helper.succeed();
    }

    /**
     * Where the jump tests stand: the middle of the floor, clear of the barrier ring GameTest puts round the
     * structure; a body a jump carries onto that lands a block higher than it left.
     */
    private static final BlockPos JUMP_AT = new BlockPos(3, 2, 3);

    /**
     * One tick the way the level runs one: the entity's clock first, then the entity.
     *
     * <p>{@code ServerLevel.tickNonPassenger} advances {@code tickCount} before it ticks, and a
     * hand-driven tick does not — so every tick of a test driven by {@link ESGameTestHelpers#tick}
     * is the same frame to a mover that numbers its frames by it. {@code MultiJumpMove} jumps once a
     * frame, so on a frozen clock the jump in the air never comes.
     */
    private static void step(StudioEntity entity) {
        entity.tickCount++;
        ESGameTestHelpers.tick(entity);
    }

    /** Ticks a fresh mover until it stands, and says where. */
    private static double standing(GameTestHelper helper, StudioEntity entity) {
        for (int i = 0; i < 10 && !entity.movement().isGrounded(); i++) {
            step(entity);
        }
        assertTrue(helper, "settled on the ground first", entity.movement().isGrounded());
        return entity.getY();
    }

    /** One press: down for a tick, then up. */
    private static void press(StudioEntity entity) {
        entity.movement().setJumpHeld(true);
        step(entity);
        entity.movement().setJumpHeld(false);
    }

    /**
     * Unreal's {@code bHandleJump}: off, the jump goes down and the mover does not jump — whatever
     * jumps it is somebody else's.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoverThatDoesNotHandleTheJumpDoesNotJump(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, JUMP_AT);
        CharacterMovementComponent movement = entity.movement();
        double groundY = standing(helper, entity);
        movement.setHandleJump(false);

        movement.setJumpHeld(true);
        for (int i = 0; i < 5; i++) {
            step(entity);
        }

        assertEq(helper, "stayed where it stood", 0f, (float) (entity.getY() - groundY), 1e-3f);
        assertTrue(helper, "on its feet", movement.isGrounded());
        helper.succeed();
    }

    /** A held jump is one press: it takes off once and does not go again when it lands. */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aHeldJumpJumpsOnce(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, JUMP_AT);
        CharacterMovementComponent movement = entity.movement();
        double groundY = standing(helper, entity);

        movement.setJumpHeld(true);
        step(entity);
        assertTrue(helper, "took off", movement.isFalling());
        for (int i = 0; i < 60 && !movement.isGrounded(); i++) {
            step(entity);
        }
        assertTrue(helper, "landed, still holding", movement.isGrounded());
        for (int i = 0; i < 6; i++) {
            step(entity);
        }

        assertTrue(helper, "and stays down until it is let go and pressed again", movement.isGrounded());
        assertEq(helper, "on the floor it jumped from", 0f, (float) (entity.getY() - groundY), 1e-3f);
        helper.succeed();
    }

    /**
     * Unreal's {@code CanActorJump}: standing on something. A fresh press in the air, with no jumps in
     * the air to spend, is nothing — as vanilla's is.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPressInTheAirIsNotAJump(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, JUMP_AT);
        CharacterMovementComponent movement = entity.movement();
        standing(helper, entity);

        press(entity);
        for (int i = 0; i < 3; i++) {
            step(entity);
        }
        float before = movement.verticalSpeed();
        press(entity);

        assertTrue(
                helper,
                "still only gravity: " + before + " -> " + movement.verticalSpeed(),
                movement.verticalSpeed() < before);
        helper.succeed();
    }

    /**
     * The jump's speed is the one the tick's modifiers leave — a modifier scaling it scales the jump,
     * as it did when walking jumped with the settings the tick derived.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aModifierScalingTheJumpScalesIt(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, JUMP_AT);
        CharacterMovementComponent movement = entity.movement();
        ScaledSpeedModifier halved = ScaledSpeedModifier.of(1f, -1f);
        halved.jumpScale = 0.5f;
        movement.queueModifier(halved);
        double groundY = standing(helper, entity);
        step(entity); // and running

        press(entity);

        assertEq(helper, "half vanilla's 0.42 on the tick it jumped", 0.21f, (float) (entity.getY() - groundY), 1e-3f);
        helper.succeed();
    }

    /**
     * A double jump is a number: one jump in the air, and then none until the body stands again; a
     * {@code MultiJumpMove} from the ground up, which is Unreal's example pawn built in.
     */
    @GameTest(template = "empty", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void oneJumpInTheAirIsADoubleJump(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, JUMP_AT);
        CharacterMovementComponent movement = entity.movement();
        double groundY = standing(helper, entity);
        movement.setMaximumInAirJumps(1);

        press(entity);
        assertTrue(helper, "took off", movement.isFalling());
        assertEq(helper, "vanilla's 0.42 on the tick it jumped", 0.42f, (float) (entity.getY() - groundY), 1e-3f);
        for (int i = 0; i < 4; i++) {
            step(entity);
        }
        press(entity);
        assertEq(helper, "the jump in the air, at the jump's speed", 8.4f, movement.verticalSpeed(), 1e-3f);
        for (int i = 0; i < 3; i++) {
            step(entity);
        }
        float before = movement.verticalSpeed();
        press(entity);
        assertTrue(
                helper,
                "and a third press buys nothing: " + before + " -> " + movement.verticalSpeed(),
                movement.verticalSpeed() < before);

        double peak = entity.getY();
        for (int i = 0; i < 80 && !movement.isGrounded(); i++) {
            step(entity);
            peak = Math.max(peak, entity.getY());
        }
        assertTrue(helper, "higher than one jump goes: " + (peak - groundY), peak - groundY > 1.32 + 0.5);
        assertTrue(helper, "landed", movement.isGrounded());

        step(entity);
        double landedY = entity.getY();
        press(entity);
        assertTrue(helper, "standing again, it jumps again", entity.getY() - landedY > 0.4);
        helper.succeed();
    }

    /**
     * A body a client steers, moved by something else on a tick with none of that client's requests due (a teleport,
     * after which the client holds still until the world around it arrives), says it moved. No frame ran to declare it,
     * and the sync read the new place off the world unannounced: sent only when its audit came round, and logged as a
     * missing {@code markStateDirty()}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSteeredBodyMovedOnATickWithNoFrameSaysSo(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent movement = entity.movement();
        standing(helper, entity);
        movement.prediction(); // steered by a client that has sent nothing yet
        movement.updateTick(0.05f);
        movement.clearStateDirty();
        movement.updateTick(0.05f);
        assertTrue(helper, "standing where it was, a tick with no frame declares nothing", !movement.isStateDirty());

        entity.setPos(entity.getX() + 3.0, entity.getY(), entity.getZ());
        movement.updateTick(0.05f);
        assertTrue(helper, "moved, it declares it", movement.isStateDirty());
        assertEq(helper, "where it was put", entity.getX(), movement.state().locationX(), 1e-9);
        helper.succeed();
    }

    /**
     * A copy predicting its own body jumps on the tick it pressed, and once: the jump's effect is queued from the
     * pre-simulation hook, which makes it that tick's. Queued the ordinary way, a predicting copy's own effect rides
     * its next request, so the jump would leave a tick late (behind the server, which runs it on the tick it was
     * pressed) and a replay would apply it twice: once from the recorded frame and again from the hook.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPredictingCopyJumpsOnTheTickItPressedAndOnce(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, JUMP_AT);
        CharacterMovementComponent movement = entity.movement();
        double groundY = standing(helper, entity);
        movement.owner().addComponent(new WalkForwardComponent());
        movement.assumeRole(MovementRole.AUTONOMOUS);
        ReplayBackend backend = new ReplayBackend(64);
        movement.setBackend(backend);
        step(entity);
        int mark = backend.latestTick();

        press(entity);
        assertEq(
                helper, "up by vanilla's 0.42 on the tick it pressed", 0.42f, (float) (entity.getY() - groundY), 1e-3f);
        for (int i = 0; i < 3; i++) {
            step(entity);
        }
        double y = entity.getY();
        assertTrue(helper, "the mark was still in the ring", backend.replayFrom(movement, entity, mark));
        assertTrue(
                helper,
                "and a replay of it lands in the same place: " + y + " vs " + entity.getY(),
                Math.abs(y - entity.getY()) < 1e-9);
        helper.succeed();
    }

    /**
     * A double jumper whose move ended by landing jumps again the very next tick it can: a move that
     * has finished is gone for the handler's purposes, though the solve that drops it comes after.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aDoubleJumperJumpsAgainTheTickAfterItLands(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, JUMP_AT);
        CharacterMovementComponent movement = entity.movement();
        standing(helper, entity);
        movement.setMaximumInAirJumps(2);

        press(entity); // from the ground, and no jump in the air after it
        for (int i = 0; i < 60 && !movement.isGrounded(); i++) {
            step(entity);
        }
        assertTrue(helper, "landed", movement.isGrounded());
        step(entity); // the move sees the floor and ends
        double landedY = entity.getY();
        press(entity);

        assertEq(helper, "and the next press jumps", 0.42f, (float) (entity.getY() - landedY), 1e-3f);
        helper.succeed();
    }

    /**
     * And on the tick it lands, before the move from the last time in the air has seen the floor and ended: the press
     * is a new jump's, with its jumps in the air. It used to be the old move's: with a jump in the air left unused it
     * took the press for that one and then ended, a jump off the ground with no double jump after it.
     */
    @GameTest(template = "empty", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aDoubleJumperPressingTheTickItLandsGetsAWholeNewJump(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, JUMP_AT);
        CharacterMovementComponent movement = entity.movement();
        standing(helper, entity);
        movement.setMaximumInAirJumps(1);

        press(entity); // and its jump in the air left unused, so the move is still running on landing
        for (int i = 0; i < 80 && !movement.isGrounded(); i++) {
            step(entity);
        }
        assertTrue(helper, "landed", movement.isGrounded());
        double landedY = entity.getY();

        press(entity); // on the tick after landing, with nothing stepped between
        assertEq(helper, "it jumps", 0.42f, (float) (entity.getY() - landedY), 1e-3f);
        for (int i = 0; i < 4; i++) {
            step(entity);
        }
        press(entity);
        assertEq(helper, "and has its jump in the air again", 8.4f, movement.verticalSpeed(), 1e-3f);
        helper.succeed();
    }

    /**
     * Walked off an edge, the jumps in the air are there to use: Unreal's example pawn queues its double jump on the
     * switch from walking to falling ("CheckDoubleJumpTransfer"). Queued only by a jump from the ground, a body that
     * stepped off a ledge had none.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aDoubleJumperThatWalksOffAnEdgeCanJumpInTheAir(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, JUMP_AT);
        CharacterMovementComponent movement = entity.movement();
        standing(helper, entity);
        movement.setMaximumInAirJumps(1);

        // the floor goes from under it and the walk ends at the edge; lifted clear rather than a block taken away:
        // GameTest lays tests out closer than their floors reach, and a hole punched in this one's is a hole in a
        // neighbour's
        entity.setPos(entity.getX(), entity.getY() + 3, entity.getZ());
        for (int i = 0; i < 2; i++) {
            step(entity);
        }
        assertTrue(helper, "falling", movement.isFalling());
        press(entity);
        assertEq(helper, "and the press is a jump in the air", 8.4f, movement.verticalSpeed(), 1e-3f);
        helper.succeed();
    }

    /**
     * A jump decided before the tick is decided again on a replay of it: the key's edge is worked
     * out from the state the replay restored, and the pre-simulation hook runs again. So a
     * correction reaching back before a jump lands where the jump went, and a double jump's move, queued from the hook,
     * is queued again rather than twice. On a copy predicting its own body, the one that replays (see
     * {@link #aPredictingCopyJumpsOnTheTickItPressedAndOnce}).
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aJumpIsReplayedToTheSameArc(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, JUMP_AT);
        CharacterMovementComponent movement = entity.movement();
        double groundY = standing(helper, entity);
        movement.setMaximumInAirJumps(1);
        movement.owner().addComponent(new WalkForwardComponent());
        movement.assumeRole(MovementRole.AUTONOMOUS);
        ReplayBackend backend = new ReplayBackend(64);
        movement.setBackend(backend);
        for (int i = 0; i < 3; i++) {
            step(entity);
        }
        int mark = backend.latestTick();

        press(entity);
        assertEq(
                helper,
                "a predicting copy leaves on the tick it pressed",
                0.42f,
                (float) (entity.getY() - groundY),
                1e-3f);
        for (int i = 0; i < 3; i++) {
            step(entity);
        }
        press(entity);
        for (int i = 0; i < 2; i++) {
            step(entity);
        }
        double y = entity.getY();
        MoveState expected = movement.state().copy();
        assertTrue(helper, "it jumped twice: " + (y - groundY), y - groundY > 1.5);

        assertTrue(helper, "the mark was still in the ring", backend.replayFrom(movement, entity, mark));
        assertTrue(
                helper,
                "replayed to the same height: " + y + " vs " + entity.getY(),
                Math.abs(y - entity.getY()) < 1e-9);
        assertTrue(
                helper,
                "and to the same state, the double jump's move included",
                movement.state().matches(expected));
        helper.succeed();
    }

    /**
     * What a pre-simulation hook queues is this tick's, as Unreal's {@code OnPreSimulationTick},
     * which is where its character mover jumps from. Queued anywhere else it waits for the next.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatAPreSimulationHookQueuesIsThisTicks(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, JUMP_AT);
        CharacterMovementComponent movement = entity.movement();
        double groundY = standing(helper, entity);
        boolean[] queued = {false};
        MovementComponent.PreSimulationListener launch = (mover, input) -> {
            if (!queued[0]) {
                queued[0] = mover.queueInstantEffect(JumpImpulseEffect.of(8.4f));
            }
        };
        movement.addPreSimulationListener(launch);

        step(entity);
        movement.removePreSimulationListener(launch);

        assertTrue(helper, "the hook queued", queued[0]);
        assertEq(
                helper,
                "and the jump happened on the tick it was queued in",
                0.42f,
                (float) (entity.getY() - groundY),
                1e-3f);
        helper.succeed();
    }

    /** Settings are what an author changes, so they had better change the outcome. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void differentSettingsMoveDifferently(GameTestHelper helper) {
        StudioEntity slow = spawnMover(helper, new BlockPos(1, 2, 1));
        StudioEntity fast = spawnMover(helper, new BlockPos(3, 2, 1));
        slow.movement().settings().characterMovement().maxSpeed = 2f;
        fast.movement().settings().characterMovement().maxSpeed = 8f;

        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            slow.movement().addInputVector(0f, 0f, 1f);
            fast.movement().addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(slow);
            ESGameTestHelpers.tick(fast);
        }

        assertTrue(
                helper,
                "the faster profile should be faster: " + slow.movement().horizontalSpeed() + " vs "
                        + fast.movement().horizontalSpeed(),
                fast.movement().horizontalSpeed() > slow.movement().horizontalSpeed() * 1.5f);
        helper.succeed();
    }

    /**
     * Moving must not make the server read an asset (doc 16 §4.1), asserted rather than assumed.
     *
     * <p>The counter sits in the library the tree was built with. {@code spawnMover} installs its own, so a counter
     * installed around it counts a library nothing asks and is zero whatever moving does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void movingResolvesNoAssets(GameTestHelper helper) {
        ESAssets previous = ESAssets.server();
        CountingSource counting = new CountingSource();
        ESAssets.installServer(ESAssets.of(counting, MoverPrefabs.source(mover -> {})));
        try {
            ESGameTestHelpers.buildFloor(helper);
            StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
            IESEntity.of(entity)
                    .addESMount(new ESMount(MoverPrefabs.MOUNT, MoverPrefabs.REF, ESMountFlags.CONTROL_ONLY));
            ESGameTestHelpers.tick(entity);
            assertTrue(
                    helper, "the mover was built from this library", entity.movement() != null && counting.prefabs > 0);
            for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
                entity.movement().addInputVector(0f, 0f, 1f);
                ESGameTestHelpers.tick(entity);
            }
            assertEq(helper, "the server resolved no assets while moving", 0, counting.calls);
        } finally {
            ESAssets.installServer(previous);
        }
        helper.succeed();
    }

    /** The velocity the ABP will read is the mover's own, not a position difference. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void velocityIsAvailableAsFirstHandState(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent movement = entity.movement();

        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            movement.addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(entity);
        }

        Vector3f velocity = movement.velocity(new Vector3f());
        assertTrue(helper, "velocity should be along +Z, got " + velocity, velocity.z > 3f);
        assertTrue(
                helper,
                "and match the horizontal speed",
                Math.abs(velocity.length() - movement.horizontalSpeed()) < 0.2f);
        assertTrue(helper, "with a max speed to normalise against", movement.maxSpeed() > 0f);
        helper.succeed();
    }

    /**
     * A mover riding on somebody else's entity reports that entity, first-hand.
     *
     * <p>A prefab mounted without {@code ESMountFlags.CONTROL} on a pig gets the pig as its host and must not move it,
     * so its mover never solves anything; its numbers come from {@code SimulatedBackend}, handed the velocity, the
     * facing and the contact flag by vanilla's own replication, on the tick they happened, with nothing to estimate.
     * (The deleted {@code ObservedMovement} differenced the observed position over a quarter-second window: exact in
     * steady state, a quarter to half a second late at every start, stop and turn, where locomotion blending is
     * judged.) Unreal reaches the same conclusion: {@code FRepMovement} carries {@code LinearVelocity} so a simulated
     * proxy never has to differentiate a position.
     *
     * <p>Asserted against the pig's own {@code deltaMovement} rather than a threshold, so the claim is "it is reporting
     * this entity" rather than "some number came out".
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoverMountedOnSomebodyElseReportsThatEntityFirstHand(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = MoverPrefabs.observe(pig);
        assertTrue(helper, "the pig carries a mover that observes it", mover != null);
        assertTrue(helper, "which must not be allowed to move it", !mover.ownsTarget());

        pig.setYRot(37f);
        pig.setDeltaMovement(0.15, 0.0, 0.2);
        ESGameTestHelpers.tick(pig);

        // Compared against the pig as it stands after its own tick, not against the numbers set
        // above: vanilla's tick applies its drag to them (0.91 a tick on the ground), and asserting
        // the input would be asserting that we ignore the host, which is the opposite of the claim.
        var replicated = pig.getDeltaMovement();
        // 20 because everything in core/movement is per second and vanilla's displacement is per tick
        float expected = (float) Math.sqrt(replicated.x * replicated.x + replicated.z * replicated.z) * 20f;
        assertTrue(helper, "the host has to actually be moving for this to mean anything", expected > 1f);
        assertEq(
                helper,
                "its speed is the host's replicated velocity, exactly",
                expected,
                mover.horizontalSpeed(),
                1e-3f);
        assertEq(helper, "and its facing is the host's", pig.getYRot(), mover.yaw(), 1e-3f);

        // And the contact, asserted where there is some: handed a level velocity, the pig is not on the floor yet
        // after its first tick, and "not grounded == not grounded" says nothing (a mover watching a pig once reported
        // it falling for good without this failing)
        for (int i = 0; i < 5 && !pig.onGround(); i++) {
            ESGameTestHelpers.tick(pig);
        }
        assertTrue(helper, "the host stands", pig.onGround());
        assertTrue(helper, "and so does the mover watching it", mover.isGrounded());
        assertTrue(
                helper,
                "in its ground mode, so it holds the ground tag",
                mover.hasGameplayTag(MoverTags.IS_ON_GROUND, true));
        pig.discard();
        helper.succeed();
    }

    /**
     * Nothing has steered this mover, so its aim offset is zero.
     *
     * <p>Asserted as a difference rather than a pair of numbers, because the difference is what downstream reads: an
     * animation graph computes the aim offset as {@code Get Control Yaw − Get Actor Yaw}, and an unsteered body is not
     * looking anywhere other than where it points.
     *
     * <p>Two earlier versions were wrong in opposite directions. The raw {@code controlYaw} field made every mover
     * report 0°, so a body facing south read as 180° of head turn. Falling back to the entity's {@code yRot} is a third
     * quantity again: on a living entity the head, on a plain one whatever somebody last set by hand. So the fallback
     * is the mover's own facing, and the pair that has to agree is the pair the graph subtracts.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnsteeredMoverLooksWhereItFaces(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent movement = entity.movement();
        movement.state().yaw = 120f;
        ESGameTestHelpers.tick(entity);

        assertTrue(helper, "nothing has steered it yet", !movement.hasControlRotation());
        assertEq(helper, "so the control yaw is the body's own", 120f, movement.controlYaw(), 1e-3f);
        assertEq(
                helper,
                "which makes the aim offset the graph computes zero, not 120 degrees",
                0f,
                movement.controlYaw() - movement.yaw(),
                1e-3f);
        assertEq(helper, "and with nothing steering, the look really is the body", 120f, entity.getYRot(), 1e-3f);

        movement.setControlRotation(150f, 10f);
        assertTrue(helper, "and a controller takes over once there is one", movement.hasControlRotation());
        assertEq(helper, "reporting what it set", 150f, movement.controlYaw(), 1e-3f);
        assertEq(
                helper,
                "which is now genuinely an offset from the body",
                30f,
                movement.controlYaw() - movement.yaw(),
                1e-3f);
        helper.succeed();
    }

    /**
     * A mode that arrived from the server survives the first look at the mode table.
     *
     * <p>The table is built lazily, and building it is also what decides where a fresh mover starts.
     * Doing that unconditionally overwrote a replicated mode, because on the client the first thing
     * to ask for the table is the animation graph — some way after the state arrived. The symptom is
     * the client animating a falling character walking, for as long as it takes the next update.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReplicatedModeSurvivesTheTableBeingBuilt(GameTestHelper helper) {
        CharacterMovementComponent sender = new CharacterMovementComponent();
        sender.settleState();
        sender.state().modeId = MovementModes.WALKING;
        var schema = sender.stateSchema();
        var wire = new ESStateBytes();
        schema.write(sender, schema.netMask(), wire);

        CharacterMovementComponent movement = new CharacterMovementComponent();
        // arrives before anything on this side has asked for the table
        schema.read(movement, schema.netMask(), ESStateBytes.reading(wire.toByteArray()));
        assertEq(helper, "the replicated mode is what it was told", MovementModes.WALKING, movement.modeId());

        movement.isFalling(); // the first question that needs the table
        assertEq(helper, "and it survives the table being built", MovementModes.WALKING, movement.modeId());
        helper.succeed();
    }

    /**
     * A mover that has never ticked still says which mode it is in.
     *
     * <p>{@code MoveState.modeId} starts undecided, so without the table being consulted first this would replicate an
     * empty id, which the receiver has to throw away, leaving the client whatever it had: a mover silently in no mode.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNeverTickedMoverReplicatesItsStartingMode(GameTestHelper helper) {
        CharacterMovementComponent fresh = new CharacterMovementComponent();
        assertEq(
                helper, "a mover nothing has touched is genuinely undecided", MovementModes.NONE, fresh.state().modeId);

        // what the wire does to every component before it reads one — see ESComponent.settleState
        fresh.settleState();
        assertEq(helper, "and settling is what decides it", MovementModes.FALLING, fresh.state().modeId);

        var schema = fresh.stateSchema();
        var replicated = new ESStateBytes();
        schema.write(fresh, schema.netMask(), replicated);
        assertTrue(helper, "it has something to send", replicated.size() > 0);

        CharacterMovementComponent receiver = new CharacterMovementComponent();
        schema.read(receiver, schema.netMask(), ESStateBytes.reading(replicated.toByteArray()));
        assertEq(helper, "which round-trips", fresh.modeId(), receiver.modeId());
        helper.succeed();
    }

    /**
     * A mover rolled back to a state captured before it chose a mode picks one up again.
     *
     * <p>A correction restores a whole {@link com.lowdragmc.entitystudio.core.movement.MoveState}
     * verbatim, and one taken before the mover had decided carries {@code NONE}. Filling the starting mode in only
     * once, when the table is built, would leave that restored mover pointing at no mode, which the solver reads as
     * "stay where you are", for ever, silently: the cost of {@code modeId} having an undecided value at all.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRollbackToAnUndecidedStateRecovers(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent movement = entity.movement();
        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            movement.addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(helper, "moving before the rollback", movement.horizontalSpeed() > 1f);

        movement.state().copyFrom(new MoveState()); // a checkpoint from before it had decided
        assertEq(helper, "the restored state is undecided", MovementModes.NONE, movement.modeId());

        double before = entity.getZ();
        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            movement.addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(
                helper,
                "it chose a mode again, got \"" + movement.modeId() + "\"",
                !movement.modeId().isEmpty());
        assertTrue(helper, "and is moving again, got " + (entity.getZ() - before), entity.getZ() - before > 0.5);
        helper.succeed();
    }

    /**
     * Intent, modes, and no legs: the shape a hovering boss or a camera pawn is.
     *
     * <p>The mode machine is built on {@link MovementComponent}, not {@link CharacterMovementComponent}, so this does
     * not inherit a jump budget, a walk speed and a floor it would never read (the weld Unreal has between its mode
     * machine and {@code ACharacter}, and the reason a floating pawn there routes around the component). Asserting it
     * never allocates {@code CharacterMoveBlock} makes "does not pay for legs" observable.
     *
     * <p>It extends {@link MovementComponent} directly and still steers: intent is not a level you inherit (there is
     * no {@code PawnMovementComponent} rung to pick between the two).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoverCanHaveModesWithoutHavingLegs(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 4, 1));
        HoverMovement hover = new HoverMovement();
        hover.setTarget(new EntityMovementTarget(entity));

        double startZ = entity.getZ();
        double startY = entity.getY();
        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            hover.addInputVector(0f, 0f, 1f);
            hover.tickMovement();
        }

        assertEq(helper, "it started in its own table's mode", HoverMovement.HOVER, hover.modeId());
        assertEq(
                helper,
                "and stayed there — nothing in its table asks for another",
                HoverMovement.HOVER,
                hover.modeId());
        assertTrue(helper, "and moved, got " + (entity.getZ() - startZ), entity.getZ() - startZ > 1.0);
        // three blocks above the floor the whole time: its one mode applies no gravity, and there is no other mode in
        // the table to hand the tick to. Not a claim about falling being refused (nothing here requests it) but about
        // a single-mode table being enough to run a mover.
        assertEq(helper, "while holding its height in mid-air", (float) startY, (float) entity.getY(), 1e-3f);
        assertTrue(helper, "genuinely in the air, not resting on the floor", !entity.onGround());
        assertTrue(
                helper,
                "and never allocated the state only legs need",
                hover.state().peek(CharacterMoveBlock.TYPE) == null);
        // and it is not asked about floors at all: a mover with no legs is not a CharacterMovementView, which is
        // Unreal's own layering (IsFalling and IsSwimming live on INavMovementInterface, not UMovementComponent).
        // Through the interface a reader holds, because the compiler refuses the direct instanceof: HoverMovement is
        // final and provably not one, the strongest form of this claim and unassertable.
        MovementView asRead = hover;
        assertTrue(helper, "a mover with no legs is not asked about them", !(asRead instanceof CharacterMovementView));
        helper.succeed();
    }

    // ---- velocity input ----

    /**
     * A velocity asked for is the velocity the body moves at: Unreal's
     * {@code SetVelocityInput}, end to end through the component: set, consumed, simulated, swept.
     * Taken outright here, so the claim is exact rather than "approaches".
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aVelocityInputMovesTheBodyAtThatVelocity(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(2, 2, 2));
        CharacterMovementComponent mover = entity.movement();
        mover.settings().characterMovement().useAccelerationForVelocityMove = false;
        for (int i = 0; i < 4; i++) { // settle onto the floor first
            ESGameTestHelpers.tick(entity);
        }

        // Four, past what one tick of acceleration reaches: at two, accelerating to it and taking it outright arrive
        // on the same tick and this test could not tell them apart
        double fromX = entity.getX();
        mover.setVelocityInput(new Vector3f(4f, 0f, 0f));
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "the velocity at once, not accelerated to", 4f, mover.horizontalSpeed(), 1e-3f);
        for (int i = 0; i < 9; i++) {
            mover.setVelocityInput(new Vector3f(4f, 0f, 0f));
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "four blocks a second for half a second", 2.0, entity.getX() - fromX, 0.02);
        helper.succeed();
    }

    // ---- facing ----

    /**
     * A facing set by hand lasts one tick, like everything else in the intent. Latched, the last thing that ever asked
     * would be the answer for ever: a body still turning toward a direction a script stopped asking for minutes ago.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHandSetFacingLastsOneTick(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(2, 2, 2));
        CharacterMovementComponent mover = entity.movement();
        mover.settings().characterMovement().turningRate = 100f; // five degrees a tick

        mover.setOrientationIntent(new Vector3f(1f, 0f, 0f)); // east, ninety degrees away
        ESGameTestHelpers.tick(entity);
        float after = mover.state().yaw;
        assertEq(helper, "it turned for the tick it was asked", -5f, after, 1e-3f);

        for (int i = 0; i < 5; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "and not after", after, mover.state().yaw, 1e-3f);
        helper.succeed();
    }

    /**
     * The facing the solver decided on reaches the entity.
     *
     * <p>The seam, end to end: rotation is computed in {@code core} with no world in sight, and this is where it becomes
     * a body that has turned. The failure if the two are not connected is an entity that walks east while facing north,
     * correct in every number a test normally looks at.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theFacingTheSolverDecidedOnReachesTheEntity(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(2, 2, 2));
        CharacterMovementComponent mover = entity.movement();
        mover.settings().characterMovement().turningRate = -1f; // snap, so one tick is the whole answer

        mover.addInputVector(1f, 0f, 0f); // due east
        mover.setOrientationIntent(new Vector3f(1f, 0f, 0f)); // and asked to face it
        ESGameTestHelpers.tick(entity);

        assertEq(helper, "the mover decided on a facing", -90f, mover.state().yaw, 1e-3f);
        assertEq(helper, "and the entity is wearing it", -90f, entity.getYRot(), 1e-3f);
        helper.succeed();
    }

    /**
     * Installing a mover on something does not spin it round.
     *
     * <p>The facing is simulation state, and a mover that started its copy at zero would turn whatever it was attached
     * to due north on its first tick: an entity spawned facing a player turning its back the instant it is given legs.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void installingAMoverKeepsTheFacingItFound(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        entity.setYRot(123f);
        MoverPrefabs.give(entity);

        assertEq(
                helper,
                "the mover adopted the facing it found",
                123f,
                entity.movement().state().yaw,
                1e-3f);
        ESGameTestHelpers.tick(entity); // and no intent, so nothing should have turned it
        assertEq(helper, "and a tick with nothing asked for leaves it there", 123f, entity.getYRot(), 1e-3f);
        helper.succeed();
    }

    /** A mover with intent and one mode of its own — no floor, no jump, no walk speed. */
    private static final class HoverMovement extends MovementComponent {
        static final String HOVER = "test:hover";

        @Override
        public String type() {
            return "test_hover_movement";
        }

        @Override
        protected ModeTable buildModes(ModeTable table) {
            return table.put(HOVER_MODE).starting(HOVER);
        }
    }

    private static final MovementMode HOVER_MODE = new MovementMode() {
        @Override
        public String id() {
            return HoverMovement.HOVER;
        }

        @Override
        public GameplayTagContainer gameplayTags() {
            return GameplayTagContainer.of(MoverTags.IS_FLYING);
        }

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
            out.velocity.set(input.intent).mul(6f); // no gravity: hovering is the whole point
            out.delta.set(out.velocity).mul(input.dt);
        }

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult sweep) {
            sweep.reset();
            executor.sweep(proposed.delta, sweep);
            state.velocity.set(proposed.velocity);
        }
    };

    /** Counts every asset lookup but the prefab's, so "the server touched nothing" is observable. */
    private static final class CountingSource implements AssetSource {
        int calls;
        int prefabs;

        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind == ESAssetKinds.PREFAB) {
                prefabs++;
            } else {
                calls++;
            }
            return null;
        }
    }
    /**
     * A mover-driven body can be knocked back.
     *
     * <p>Before layered moves it could not: the identical {@code knockback(1.0, 0, -1)} moved an ordinary pig 6.61
     * blocks and a mover-driven pig 0.00. Vanilla writes the shove into {@code deltaMovement}, and
     * {@code EntityMovementTarget.sweep} overwrites {@code deltaMovement} from the mover's own velocity every tick, so
     * a driven entity was silently immune to being hit.
     *
     * <p>Compared against a plain pig rather than a constant, so the assertion is "ours moves like vanilla's" rather
     * than "ours moves at all": a knockback that worked but felt different is a divergence nobody can report usefully.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDrivenBodyIsKnockedBackLikeAnyOther(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig plain = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        Pig driven = ESGameTestHelpers.pig(helper, new BlockPos(3, 2, 1));
        MoverPrefabs.give(driven);

        plain.setDeltaMovement(0, 0, 0);
        driven.setDeltaMovement(0, 0, 0);
        double plainZ = plain.getZ();
        double drivenZ = driven.getZ();

        plain.knockback(1.0, 0.0, -1.0);
        driven.knockback(1.0, 0.0, -1.0);
        for (int i = 0; i < 10; i++) {
            plain.tick();
            ESGameTestHelpers.tick(driven);
        }

        double plainMoved = plain.getZ() - plainZ;
        double drivenMoved = driven.getZ() - drivenZ;
        assertTrue(helper, "the control really was knocked back (" + plainMoved + ")", plainMoved > 1.0);
        assertTrue(
                helper,
                "and so was the driven one (" + drivenMoved + ", control " + plainMoved + ")",
                drivenMoved > 1.0);
        // half an order of magnitude either way is generous and still catches "it barely twitched"
        assertTrue(
                helper,
                "by a comparable distance — driven " + drivenMoved + " vs plain " + plainMoved,
                drivenMoved > plainMoved * 0.4 && drivenMoved < plainMoved * 2.5);
        helper.succeed();
    }

    /**
     * A hit that does nothing does nothing: the noise floor of the push channel.
     *
     * <p>Vanilla skips its assignment entirely when {@code strength} has been reduced to zero by knockback resistance,
     * so there is no difference for {@code absorbExternalPush} to find and no move to queue. Worth asserting because
     * the mechanism is a subtraction: anything that makes it fire on nothing would make every driven body twitch,
     * continuously, and the first place anyone would look is the animation.
     *
     * <p>It also pins the epsilon from below. {@code LivingEntity.aiStep} culls components of
     * {@code deltaMovement} under 0.003 every tick, which is a difference we did not make.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFullyResistedHitDoesNotBrakeTheBody(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        // side by side rather than before-and-after: the subject is braking the whole time, so "the speed did not
        // change" is false even when nothing happened; a control doing the identical thing minus the hit is the
        // comparison that means something
        Pig hit = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        Pig control = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 1));
        CharacterMovementComponent hitMover = MoverPrefabs.give(hit);
        CharacterMovementComponent controlMover = MoverPrefabs.give(control);
        ESGameTestHelpers.tick(hit);
        ESGameTestHelpers.tick(control);
        // queued, so both take it on their next tick, the one the hit lands before
        hitMover.setVelocity(0f, 0f, 6f);
        controlMover.setVelocity(0f, 0f, 6f);

        hit.knockback(0.0, 0.0, -1.0);
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(hit);
            ESGameTestHelpers.tick(control);
            if (i == 0) {
                // compared while still braking: by the third tick the walking deceleration has stopped both, and
                // stopped bodies compare equal whatever the hit did
                assertTrue(
                        helper,
                        "the one nobody hit is braking, not stopped: " + controlMover.horizontalSpeed(),
                        controlMover.horizontalSpeed() > 0.1f);
                assertEq(
                        helper,
                        "and the one hit is braking alike",
                        controlMover.horizontalSpeed(),
                        hitMover.horizontalSpeed(),
                        1e-4f);
            }
        }

        assertEq(helper, "no move was queued", 0, hitMover.state().layered.size());
        assertEq(
                helper,
                "and it is doing exactly what the one nobody hit is doing",
                controlMover.horizontalSpeed(),
                hitMover.horizontalSpeed(),
                1e-4f);
        helper.succeed();
    }

    /**
     * Locked movement input is not walked on: Unreal's {@code SetIgnoreMoveInput}, through
     * the real entity, the real gather and the real solver.
     *
     * <p>Against a control body doing the same thing unlocked, because "it did not move" is also
     * what a test that forgot to push reports.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyWhoseMoveInputIsIgnoredDoesNotWalk(GameTestHelper helper) {
        StudioEntity locked = spawnMover(helper, new BlockPos(1, 2, 1));
        StudioEntity control = spawnMover(helper, new BlockPos(3, 2, 1));
        // On the controller, and found the way production finds it: the mover asks its controller as
        // APawn::IsMoveInputIgnored does, so a broken lookup fails here.
        MoverPrefabs.controller(locked).setIgnoreMoveInput(true);

        double lockedFrom = locked.getZ();
        double controlFrom = control.getZ();
        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            locked.movement().addInputVector(0f, 0f, 1f);
            control.movement().addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(locked);
            ESGameTestHelpers.tick(control);
        }

        assertTrue(
                helper,
                "the control must really have walked, or this proves nothing: " + (control.getZ() - controlFrom),
                control.getZ() - controlFrom > 1.0);
        assertEq(helper, "and the locked one has not moved", lockedFrom, locked.getZ(), 1e-3f);
        helper.succeed();
    }

    /**
     * The locks stack, which is the whole reason Unreal counts instead of using a boolean: two systems can hold one,
     * and the body stays locked until both let go. A boolean fails on the second assertion, which is the bug it stands
     * for: a cutscene locks the controls, an ability already running ends and unlocks them, and the player walks out
     * of the cutscene.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoLocksBothHaveToBeReleased(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = entity.movement();
        var controller = MoverPrefabs.controller(entity);

        controller.setIgnoreMoveInput(true);
        controller.setIgnoreMoveInput(true);
        assertTrue(helper, "two locks held", mover.isMoveInputIgnored());

        controller.setIgnoreMoveInput(false);
        assertTrue(helper, "one released is still locked", mover.isMoveInputIgnored());

        controller.setIgnoreMoveInput(false);
        assertTrue(helper, "and both released is free", !mover.isMoveInputIgnored());

        // and it does not go negative, or the next lock would take two calls to undo
        controller.setIgnoreMoveInput(false);
        controller.setIgnoreMoveInput(true);
        assertTrue(helper, "one lock after an over-release still locks", mover.isMoveInputIgnored());

        controller.resetIgnoreMoveInput();
        assertTrue(helper, "and a reset undoes all of them", !mover.isMoveInputIgnored());
        helper.succeed();
    }

    /**
     * A move lock is not a stun. Unreal's {@code IgnoreMoveInput} gates {@code AddMovementInput} and nothing else; a
     * body that may not walk may still jump, still be aimed and still carry whatever a script put in its intent
     * blocks. The single boolean this replaced swallowed all four, and a stun ate mechanics nobody had connected to
     * it. Only the jump is checked here.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoveLockTakesTheWalkAndNothingElse(GameTestHelper helper) {
        StudioEntity locked = spawnMover(helper, new BlockPos(1, 2, 1));
        StudioEntity control = spawnMover(helper, new BlockPos(3, 2, 1));
        // Land first: a body spawned in the air is falling, and a jump asked for on its first tick is one in mid-air,
        // which the mode rightly refuses and which reads exactly like the lock having swallowed it.
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(locked);
            ESGameTestHelpers.tick(control);
        }
        assertEq(
                helper,
                "it is on the ground before the jump",
                MovementModes.WALKING,
                locked.movement().modeId());

        MoverPrefabs.controller(locked).setIgnoreMoveInput(true);
        for (int i = 0; i < 2; i++) {
            locked.movement().setIntentFlag(MoveFlags.JUMP, true);
            control.movement().setIntentFlag(MoveFlags.JUMP, true);
            ESGameTestHelpers.tick(locked);
            ESGameTestHelpers.tick(control);
        }

        assertTrue(
                helper,
                "the control must really have jumped, or this proves nothing: "
                        + control.movement().modeId(),
                MovementModes.FALLING.equals(control.movement().modeId()));
        assertEq(
                helper,
                "and the locked body jumped too — a move lock is not a stun",
                control.movement().modeId(),
                locked.movement().modeId());
        helper.succeed();
    }
}
