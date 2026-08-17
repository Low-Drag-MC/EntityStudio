package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementProfiles;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * The movement solver driving a real entity in a real world.
 *
 * <p>What the unit tests cannot reach: {@code MoveEnvSampler} reading actual blocks, and
 * {@code EntityMovementTarget} landing the result through {@code Entity.move} — which is where
 * vanilla's collision, step-up and block side effects come from. The unit tests prove the solver is
 * right; these prove it is <i>connected</i>.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MovementGameTest {

    private MovementGameTest() {
    }

    /**
     * A floor to walk on, because the {@code empty} template is a single block.
     *
     * <p>Worth stating plainly: without this the subject walks off the one-block structure within
     * two ticks and spends the test falling, then lands beside it and grinds against its side.
     * Every assertion here still passed that way — travel distance because falling forwards is
     * still travel, and speed because it happened to be sampled mid-fall. A green test measuring an
     * entity tumbling off a plinth is exactly the shape of coverage this project keeps getting
     * caught by.
     */
    /**
     * How long these may walk before the test area's own barrier is in the way.
     *
     * <p>GameTest sizes its barrier box to the structure, and {@code empty} is one block, so a
     * subject at walking pace reaches the wall in about a second and stops dead. That is not a bug
     * in the mover, but it makes anything measured over a longer run meaningless — so these
     * measure the acceleration curve, which is complete in three ticks, rather than distance over
     * time.
     */
    private static final int TICKS_BEFORE_THE_WALL = 10;

    private static void buildFloor(GameTestHelper helper) {
        for (int x = -2; x <= 10; x++) {
            for (int z = -2; z <= 14; z++) {
                helper.setBlock(new BlockPos(x, 1, z), net.minecraft.world.level.block.Blocks.STONE);
            }
        }
    }

    private static StudioEntity spawnMover(GameTestHelper helper, BlockPos at) {
        MovementProfiles.registerDefaults();
        buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        entity.setMovementProfile(MovementProfiles.HUMANOID);
        return entity;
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
            entity.tick();
        }

        double travelled = entity.getZ() - startZ;
        assertTrue(helper, "it should have covered ground, got " + travelled, travelled > 1.0);
        assertEq(helper, "and reached its walking speed", movement.settings().maxWalkSpeed,
                movement.horizontalSpeed(), 0.05f);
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
            entity.tick();
        }
        for (int i = 0; i < 40; i++) {
            entity.tick();   // nothing asked for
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
            entity.tick();
        }
        assertTrue(helper, "it should be falling", movement.isFalling());
        assertTrue(helper, "and going down, got " + movement.verticalSpeed(),
                movement.verticalSpeed() < 0f);

        for (int i = 0; i < 60 && !movement.isGrounded(); i++) {
            entity.tick();
        }

        assertTrue(helper, "it should have landed", movement.isGrounded());
        assertEq(helper, "and be walking again", MovementModes.WALKING, movement.modeId());
        assertEq(helper, "with no residual fall speed", 0f, movement.verticalSpeed(), 1e-4f);
        assertTrue(helper, "and be lower than it started", entity.getY() < startY);
        helper.succeed();
    }

    /** A jump leaves the ground, comes back, and costs exactly one jump. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEntityJumpsAndLands(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent movement = entity.movement();

        for (int i = 0; i < 10 && !movement.isGrounded(); i++) {
            entity.tick();
        }
        assertTrue(helper, "settled on the ground first", movement.isGrounded());
        double groundY = entity.getY();

        movement.setJumpHeld(true);
        entity.tick();
        assertEq(helper, "one jump spent", 1, movement.jumpCount());
        assertTrue(helper, "going up, got " + movement.verticalSpeed(), movement.verticalSpeed() > 0f);
        movement.setJumpHeld(false);

        double peak = entity.getY();
        for (int i = 0; i < 60 && !movement.isGrounded(); i++) {
            entity.tick();
            peak = Math.max(peak, entity.getY());
        }

        assertTrue(helper, "it should have got off the ground, peak " + (peak - groundY),
                peak - groundY > 0.8);
        assertTrue(helper, "and come back down", movement.isGrounded());
        assertEq(helper, "jump budget refreshed on landing", 0, movement.jumpCount());
        helper.succeed();
    }

    /** Settings are what an author changes, so they had better change the outcome. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void differentSettingsMoveDifferently(GameTestHelper helper) {
        StudioEntity slow = spawnMover(helper, new BlockPos(1, 2, 1));
        StudioEntity fast = spawnMover(helper, new BlockPos(3, 2, 1));
        slow.movement().setMaxWalkSpeed(2f);
        fast.movement().setMaxWalkSpeed(8f);

        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            slow.movement().addInputVector(0f, 0f, 1f);
            fast.movement().addInputVector(0f, 0f, 1f);
            slow.tick();
            fast.tick();
        }

        assertTrue(helper, "the faster profile should be faster: "
                        + slow.movement().horizontalSpeed() + " vs " + fast.movement().horizontalSpeed(),
                fast.movement().horizontalSpeed() > slow.movement().horizontalSpeed() * 1.5f);
        helper.succeed();
    }

    /** Moving must not make the server read an asset — doc 16 §4.1, asserted rather than assumed. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void movingResolvesNoAssets(GameTestHelper helper) {
        PrefabAssets.Resolver previous = PrefabAssets.resolver();
        CountingResolver counting = new CountingResolver();
        PrefabAssets.install(counting);
        try {
            StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
            for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
                entity.movement().addInputVector(0f, 0f, 1f);
                entity.tick();
            }
            assertEq(helper, "the server resolved no assets while moving", 0, counting.calls);
        } finally {
            PrefabAssets.install(previous);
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
            entity.tick();
        }

        Vector3f velocity = movement.velocity(new Vector3f());
        assertTrue(helper, "velocity should be along +Z, got " + velocity, velocity.z > 3f);
        assertTrue(helper, "and match the horizontal speed",
                Math.abs(velocity.length() - movement.horizontalSpeed()) < 0.2f);
        assertTrue(helper, "with a max speed to normalise against", movement.maxSpeed() > 0f);
        helper.succeed();
    }

    /**
     * The animation seam reads the mover, not a guess.
     *
     * <p>Before this, {@code AnimContext.SPEED} came from differencing observed positions over a
     * quarter-second window — necessary when nothing knew the real velocity, and a quarter second
     * of lag plus a low-pass once it did. A blend space driven by it lagged the character.
     *
     * <p>The window is still there and still correct for hosts with no mover; what this asserts is
     * that a host <i>with</i> one bypasses it. The tell is exactness: the estimate is smoothed, so
     * it can never equal the mover's own number.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theAnimationSeamReadsTheMoverDirectly(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent movement = entity.movement();
        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            movement.addInputVector(0f, 0f, 1f);
            entity.tick();
        }
        assertTrue(helper, "the subject has to actually be moving for this to mean anything",
                movement.horizontalSpeed() > 1f);

        var host = new com.lowdragmc.entitystudio.runtime.animation.EntityAnimHost(entity);
        host.update(0.05f);   // one frame: nowhere near enough for the window to have an answer

        assertTrue(helper, "the seam should find the mover",
                host.movement() != null);
        assertEq(helper, "and report its speed exactly, not a smoothed estimate",
                movement.horizontalSpeed(), host.movementHorizontalSpeed(), 1e-6f);

        var context = new com.lowdragmc.entitystudio.runtime.animation.AnimContext();
        host.derive(context);
        assertEq(helper, "which is what the graph reads", movement.horizontalSpeed(),
                context.getFloat(com.lowdragmc.entitystudio.runtime.animation.AnimContext.SPEED, -1f),
                1e-6f);
        assertTrue(helper, "grounded comes from the mover too",
                context.getBool(com.lowdragmc.entitystudio.runtime.animation.AnimContext.GROUNDED, false));
        helper.succeed();
    }

    /**
     * An entity with no mover still animates — the fallback is a supported path, not a stub.
     *
     * <p>A vanilla pig wearing a prefab is moved by its own AI, and its blueprint has to work.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEntityWithNoMoverFallsBackToObservingIt(GameTestHelper helper) {
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(1, 2, 1));
        var host = new com.lowdragmc.entitystudio.runtime.animation.EntityAnimHost(pig);

        assertTrue(helper, "a pig has no mover", host.movement() == null);

        var context = new com.lowdragmc.entitystudio.runtime.animation.AnimContext();
        for (int i = 0; i < 10; i++) {
            pig.tick();
            host.update(0.05f);
        }
        host.derive(context);

        assertTrue(helper, "and it still gets a speed, whatever it is",
                context.getFloat(com.lowdragmc.entitystudio.runtime.animation.AnimContext.SPEED, -1f) >= 0f);
        assertTrue(helper, "and a grounded flag from the entity itself",
                context.getBool(com.lowdragmc.entitystudio.runtime.animation.AnimContext.GROUNDED, false)
                        == pig.onGround());
        helper.succeed();
    }

    /** Counts every asset lookup, so "the server touched nothing" is observable. */
    private static final class CountingResolver implements PrefabAssets.Resolver {
        int calls;

        @Override
        public com.lowdragmc.entitystudio.core.mesh.Mesh mesh(String ref) {
            calls++;
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.material.MaterialData material(String ref) {
            calls++;
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.clip.Clip clip(String ref) {
            calls++;
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.skeleton.Skeleton skeleton(String ref) {
            calls++;
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.clip.BlendSpace blendSpace(String ref) {
            calls++;
            return null;
        }

        @Override
        public net.minecraft.nbt.CompoundTag blueprintIr(String ref) {
            calls++;
            return null;
        }

        @Override
        public net.minecraft.nbt.CompoundTag blueprintEventGraph(String ref) {
            calls++;
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.runtime.prefab.ESObject prefabTemplate(String ref) {
            calls++;
            return null;
        }
    }
}
