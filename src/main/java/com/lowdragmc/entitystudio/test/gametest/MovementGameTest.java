package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget;
import com.lowdragmc.entitystudio.runtime.movement.MovementProfiles;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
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

    private static StudioEntity spawnMover(GameTestHelper helper, BlockPos at) {
        MovementProfiles.registerDefaults();
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        entity.setMovementProfile(MovementProfiles.HUMANOID);
        return entity;
    }

    /**
     * <b>Real water, sampled from real blocks.</b>
     *
     * <p>The unit tests set {@code MoveEnv.fluidHeight} by hand, which proves the rule fires but not
     * that anything ever sets it: {@code MoveEnvSampler} calling {@code Entity.getFluidHeight} is
     * the join between "there is water here" and "the solver knows", and it is exactly the kind of
     * seam that can be missing while every test above it stays green.
     *
     * <p>Also the only place the whole chain runs: a block of water, a sampler, a table-level rule,
     * a mode nobody asked for by name, and vanilla's own {@code move} landing the result.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEntityInWaterSwims(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent movement = entity.movement();
        fillPool(helper);

        for (int i = 0; i < 6; i++) {
            entity.tick();
        }
        assertEq(helper, "deep water should have taken over, whatever it was doing",
                MovementModes.SWIMMING, movement.modeId());
        assertTrue(helper, "and it is a swimming mode, not just an id",
                movement.settings() != null && !movement.isFalling());

        // sinking, but nothing like falling: the point of the mode is that the medium is thick
        double sank = entity.getY();
        for (int i = 0; i < 20; i++) {
            entity.tick();
        }
        sank -= entity.getY();
        assertTrue(helper, "it should have settled downward, got " + sank, sank >= 0.0);
        assertTrue(helper, "but nowhere near falling speed, got " + sank, sank < 2.0);
        assertEq(helper, "and still be swimming", MovementModes.SWIMMING, movement.modeId());
        helper.succeed();
    }

    /**
     * Out of the water, back to falling — the half of the rule that lives in the mode.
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
            entity.tick();
        }
        assertEq(helper, "in the water first", MovementModes.SWIMMING, movement.modeId());

        drainPool(helper);
        for (int i = 0; i < 6; i++) {
            entity.tick();
        }
        assertTrue(helper, "out of the water it must not still be swimming, got "
                + movement.modeId(), !MovementModes.SWIMMING.equals(movement.modeId()));
        helper.succeed();
    }

    /** Two blocks deep, so {@code getFluidHeight} clears the default threshold comfortably. */
    private static void fillPool(GameTestHelper helper) {
        for (int y = 2; y <= 3; y++) {
            for (int x = 0; x <= 3; x++) {
                for (int z = 0; z <= 3; z++) {
                    helper.setBlock(new BlockPos(x, y, z), net.minecraft.world.level.block.Blocks.WATER);
                }
            }
        }
    }

    private static void drainPool(GameTestHelper helper) {
        for (int y = 2; y <= 3; y++) {
            for (int x = 0; x <= 3; x++) {
                for (int z = 0; z <= 3; z++) {
                    helper.setBlock(new BlockPos(x, y, z), net.minecraft.world.level.block.Blocks.AIR);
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
        slow.movement().settings().maxWalkSpeed = 2f;
        fast.movement().settings().maxWalkSpeed = 8f;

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
        PrefabAssets.Resolver previous = PrefabAssets.server();
        CountingResolver counting = new CountingResolver();
        PrefabAssets.installServer(counting);
        try {
            StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
            for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
                entity.movement().addInputVector(0f, 0f, 1f);
                entity.tick();
            }
            assertEq(helper, "the server resolved no assets while moving", 0, counting.calls);
        } finally {
            PrefabAssets.installServer(previous);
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
                movement.horizontalSpeed(), host.view().horizontalSpeed(), 1e-6f);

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

    /**
     * Nothing has steered this mover, so its control rotation is its own facing.
     *
     * <p>{@code controlYaw} used to be the raw field, and nothing calls {@code setControlRotation}
     * until a controller exists — so every mover in the game reported a control yaw of 0°. An
     * animation graph computing an aim offset as {@code controlYaw - actorYaw} therefore read the
     * entity's whole facing as head turn: a mover facing south twisted 180°. Nothing consumed it
     * yet, which is exactly how it would have shipped.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnsteeredMoverLooksWhereItFaces(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        entity.setYRot(120f);
        CharacterMovementComponent movement = entity.movement();

        assertTrue(helper, "nothing has steered it yet", !movement.hasControlRotation());
        assertEq(helper, "so the control yaw is the body's own", 120f, movement.controlYaw(), 1e-3f);

        var host = new com.lowdragmc.entitystudio.runtime.animation.EntityAnimHost(entity);
        assertEq(helper, "which makes the aim offset the graph computes zero, not 120 degrees",
                0f, host.view().controlYaw() - entity.getYRot(), 1e-3f);

        movement.setControlRotation(150f, 10f);
        assertTrue(helper, "and a controller takes over once there is one",
                movement.hasControlRotation());
        assertEq(helper, "reporting what it set", 150f, movement.controlYaw(), 1e-3f);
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
        CharacterMovementComponent movement = new CharacterMovementComponent();
        CompoundTag state = new CompoundTag();
        state.putString("mode", MovementModes.WALKING);
        state.putBoolean("grounded", true);

        movement.deserializeState(state);   // arrives before anything has asked for the table
        assertEq(helper, "the replicated mode is what it was told", MovementModes.WALKING,
                movement.modeId());

        movement.isFalling();               // the first question that needs the table
        assertEq(helper, "and it survives the table being built", MovementModes.WALKING,
                movement.modeId());
        helper.succeed();
    }

    /**
     * A mover that has never ticked still says which mode it is in.
     *
     * <p>{@code MoveState.modeId} starts undecided, so without the table being consulted first this
     * would replicate an empty id — which the receiver has to throw away, leaving the client
     * whatever it happened to have. The cost of getting it wrong is a mover that is silently in no
     * mode at all, so the round trip is asserted rather than assumed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNeverTickedMoverReplicatesItsStartingMode(GameTestHelper helper) {
        CharacterMovementComponent fresh = new CharacterMovementComponent();
        CompoundTag replicated = fresh.serializeState();
        assertTrue(helper, "it has something to send", replicated != null);
        assertEq(helper, "and it is a real mode, not \"undecided\"", MovementModes.FALLING,
                replicated.getString("mode"));

        CharacterMovementComponent receiver = new CharacterMovementComponent();
        receiver.deserializeState(replicated);
        assertEq(helper, "which round-trips", fresh.modeId(), receiver.modeId());

        CompoundTag undecided = new CompoundTag();
        undecided.putString("mode", "");
        receiver.deserializeState(undecided);
        assertEq(helper, "and an empty id is refused rather than adopted", MovementModes.FALLING,
                receiver.modeId());
        helper.succeed();
    }

    /**
     * A mover rolled back to a state captured before it chose a mode picks one up again.
     *
     * <p>A correction restores a whole {@link com.lowdragmc.entitystudio.core.movement.MoveState}
     * verbatim, and one taken before the mover had decided carries {@code NONE}. Filling the
     * starting mode in only once, when the table is built, would leave that restored mover pointing
     * at no mode — and the solver reads that as "stay where you are", forever, silently. This is the
     * cost of {@code modeId} having an undecided value at all, so it is asserted.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRollbackToAnUndecidedStateRecovers(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent movement = entity.movement();
        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            movement.addInputVector(0f, 0f, 1f);
            entity.tick();
        }
        assertTrue(helper, "moving before the rollback", movement.horizontalSpeed() > 1f);

        movement.state().copyFrom(new MoveState());   // a checkpoint from before it had decided
        assertEq(helper, "the restored state is undecided", MovementModes.NONE, movement.modeId());

        double before = entity.getZ();
        for (int i = 0; i < TICKS_BEFORE_THE_WALL; i++) {
            movement.addInputVector(0f, 0f, 1f);
            entity.tick();
        }
        assertTrue(helper, "it chose a mode again, got \"" + movement.modeId() + "\"",
                !movement.modeId().isEmpty());
        assertTrue(helper, "and is moving again, got " + (entity.getZ() - before),
                entity.getZ() - before > 0.5);
        helper.succeed();
    }

    /**
     * <b>Intent, modes, and no legs.</b> The shape a hovering boss or a camera pawn is.
     *
     * <p>The mode machine used to be implemented on {@link CharacterMovementComponent}, so this had
     * to inherit a jump budget, a walk speed and a floor it would never read — the same weld Unreal
     * has between its mode machine and {@code ACharacter}, and the reason a floating pawn there
     * routes around the component instead of using it. Building the table on
     * {@link MovementComponent} is what makes this class compile at all, and asserting that it never
     * allocates {@code CharacterMoveBlock} is what makes "does not pay for legs" observable rather
     * than asserted in a comment.
     *
     * <p>It extends {@link MovementComponent} <b>directly</b> and still steers, which is the other
     * half of the same point: intent is not a level you inherit. There used to be a
     * {@code PawnMovementComponent} between the two, and a mover that wanted modes without a floor
     * had to pick a rung on that ladder before knowing whether anything would ever drive it.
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
        assertEq(helper, "and stayed there — nothing in its table asks for another",
                HoverMovement.HOVER, hover.modeId());
        assertTrue(helper, "and moved, got " + (entity.getZ() - startZ), entity.getZ() - startZ > 1.0);
        // three blocks above the floor the whole time: its one mode applies no gravity, and there is
        // no other mode in the table to hand the tick to. Not a claim about falling being refused —
        // nothing here requests it — but about a single-mode table being enough to run a mover.
        assertEq(helper, "while holding its height in mid-air",
                (float) startY, (float) entity.getY(), 1e-3f);
        assertTrue(helper, "genuinely in the air, not resting on the floor", !entity.onGround());
        assertTrue(helper, "and never allocated the state only legs need",
                hover.state().peek(CharacterMoveBlock.TYPE) == null);
        // and it is not the kind of thing that gets asked about floors at all. That used to be a
        // method on the universal read interface answering false; a mover with no legs now simply
        // is not a CharacterMovementView, which is Unreal's own layering — IsFalling and IsSwimming
        // live on INavMovementInterface, not on UMovementComponent
        // Through the interface a reader actually holds, because the compiler refuses the direct
        // instanceof — HoverMovement is final and provably not one, which is the strongest form this
        // claim can take and also unassertable.
        com.lowdragmc.entitystudio.runtime.movement.MovementView asRead = hover;
        assertTrue(helper, "a mover with no legs is not asked about them",
                !(asRead instanceof com.lowdragmc.entitystudio.runtime.movement.CharacterMovementView));
        helper.succeed();
    }

    // ---- facing ----

    /**
     * <b>The facing the solver decided on reaches the entity.</b>
     *
     * <p>The seam, end to end: rotation is computed in {@code core} with no world in sight, and this
     * is the only place it becomes a body that has turned. Nothing else asserts the two are
     * connected, and the failure if they are not is an entity that walks east while facing north —
     * correct in every number a test normally looks at.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theFacingTheSolverDecidedOnReachesTheEntity(GameTestHelper helper) {
        StudioEntity entity = spawnMover(helper, new BlockPos(2, 2, 2));
        CharacterMovementComponent mover = entity.movement();
        mover.settings().rotationMode = com.lowdragmc.entitystudio.core.movement.RotationMode.TO_MOVEMENT;
        mover.settings().turnRate = -1f;   // snap, so one tick is the whole answer

        mover.addInputVector(1f, 0f, 0f);   // due east
        entity.tick();

        assertEq(helper, "the mover decided on a facing", -90f, mover.state().yaw, 1e-3f);
        assertEq(helper, "and the entity is wearing it", -90f, entity.getYRot(), 1e-3f);
        helper.succeed();
    }

    /**
     * Installing a mover on something does not spin it round.
     *
     * <p>The facing became simulation state, and a mover that started its copy at zero would turn
     * whatever it was attached to due north on its first tick — an entity spawned facing a player
     * turning its back the instant it is given legs.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void installingAMoverKeepsTheFacingItFound(GameTestHelper helper) {
        MovementProfiles.registerDefaults();
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        entity.setYRot(123f);
        entity.setMovementProfile(MovementProfiles.HUMANOID);

        assertEq(helper, "the mover adopted the facing it found", 123f,
                entity.movement().state().yaw, 1e-3f);
        entity.tick();   // and no intent, so nothing should have turned it
        assertEq(helper, "and a tick with nothing asked for leaves it there", 123f,
                entity.getYRot(), 1e-3f);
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
        public boolean isFlying() {
            return true;
        }

        @Override
        public void generateMove(MoveState state, MoveInput input, MoveEnv env,
                                 MoveSettings settings, ProposedMove out) {
            out.velocity.set(input.intent).mul(6f);   // no gravity: hovering is the whole point
            out.delta.set(out.velocity).mul(input.dt);
        }

        @Override
        public void simulate(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                             ProposedMove proposed, MoveExecutor executor,
                             MoveExecutor.SweepResult sweep) {
            sweep.reset();
            executor.sweep(proposed.delta, sweep);
            state.velocity.set(proposed.velocity);
        }
    };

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
