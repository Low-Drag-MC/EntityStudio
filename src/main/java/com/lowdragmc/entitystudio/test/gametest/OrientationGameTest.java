package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.OrientationPolicy;
import com.lowdragmc.entitystudio.runtime.control.InputProducerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MoveSnapshot;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Where a body points, as a fact about the world rather than about a picture.
 *
 * <p>The arithmetic is proved in {@code core} without a world ({@code RotationTest}, {@code OrientationTest}). What
 * only a running world can show is the half that was actually wrong: who writes the angle, in what order, and whether
 * the number anybody asks for afterwards is the same one that gets drawn.
 *
 * <p>Every failure in this file is silent. A body facing the wrong way walks to the right place at
 * the right speed; two writers fighting over one angle produce a number that is right on one side of
 * a connection and stale on the other; a query that reads {@code getYRot()} instead of the body
 * angle returns a perfectly plausible float. Nothing throws and nothing logs.
 */
@GameTestHolder(EntityStudio.MODID)
public final class OrientationGameTest {

    private OrientationGameTest() {}

    /**
     * A driven body's facing survives vanilla's own tick.
     *
     * <p>{@code LivingEntity.tick()} ends by working out a body angle from the direction the entity has travelled and
     * easing {@code yBodyRot} toward it. That rule and ours disagree by exactly the interesting amount — a body held
     * to the camera, a strafe, an unfinished turn — so the loser is whoever ran first.
     *
     * <p>The order here is the server's player order, the one that bites: {@code ServerPlayer.tick()} does not call
     * {@code super.tick()}, so the {@code LivingEntity} chain runs from {@code doTick()} in the connection tick, after
     * the level tick our mover ran in. Everywhere else — every client, every mob on the server — ours runs second and
     * wins by ordering. So this ticks the tree first and vanilla second; without the re-assert in
     * {@code LivingEntityMixin} the angle comes back as vanilla's guess with nothing to say it changed.
     *
     * <p>Vanilla has three of these rules in three classes, itself an argument for a re-assert rather than
     * suppressing each:
     *
     * <ul>
     *   <li>{@code LivingEntity.tickHeadTurn} eases {@code yBodyRot} toward the direction of travel and clamps it to
     *       within {@code getMaxHeadRotationRelativeToBody()} of the look — the one a player uses;</li>
     *   <li>{@code Mob} hands the job to {@code BodyRotationControl}, which assigns {@code yBodyRot = getYRot()}
     *       outright the moment the mob is moving;</li>
     *   <li>{@code ArmorStand} assigns {@code yBodyRot = getYRot()} unconditionally.</li>
     * </ul>
     *
     * <p>All three destroy the body/look separation, and a test against one is green while the other two run. Two are
     * covered below. A player's is not directly, a stated gap: {@code helper.makeMockServerPlayerInLevel} gives a
     * player whose connection refuses payloads, so attaching a prefab to one (a replicated data attachment) throws
     * before anything can be measured. The gap is narrow: all three rules run from the same call site inside
     * {@code LivingEntity.tick}, and the re-assert is injected at that method's TAIL, after all of them or none. The
     * two below are also the stronger pair — an unconditional assignment onto the look, against a player's clamp toward
     * it.
     *
     * <p>The disagreement is large on purpose, a look of 170° against a body held at 0°: with none — a body walking
     * the way it faces — every one of those rules agrees with ours and the assertion measures nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void vanillasOwnTickDoesNotTakeTheFacingBack(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);

        // (1) ArmorStand: tickHeadTurn overridden to yBodyRot = getYRot(), every tick
        LivingEntity stand = helper.spawn(EntityType.ARMOR_STAND, new BlockPos(1, 2, 1));
        heldAt(helper, stand, 0f, 170f);
        stand.tick();
        assertEq(
                helper,
                "an armour stand's own head turn must not snap the body onto the look",
                0f,
                stand.yBodyRot,
                1e-3f);

        // (2) Mob: BodyRotationControl, which does the same while the mob is moving
        LivingEntity pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 1));
        heldAt(helper, pig, 0f, 170f);
        pig.xo = pig.getX() - 1; // vanilla's own "is it moving" test is a position difference
        pig.zo = pig.getZ();
        pig.tick();
        assertEq(helper, "and BodyRotationControl must not either", 0f, pig.yBodyRot, 1e-3f);
        helper.succeed();
    }

    /** Gives {@code entity} a mover holding its body at {@code bodyYaw} while looking at {@code lookYaw}. */
    private static void heldAt(GameTestHelper helper, LivingEntity entity, float bodyYaw, float lookYaw) {
        CharacterMovementComponent mover = MoverPrefabs.give(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        // nothing asks for a facing, so the only thing deciding the angle is this test
        mover.state().yaw = bodyYaw;
        mover.setControlRotation(lookYaw, 0f);
        ESLevelRuntime.tick(entity);
        assertEq(helper, "set up: the body is where it was put", bodyYaw, entity.yBodyRot, 1e-3f);
        assertEq(helper, "set up: and the look is somewhere else", lookYaw, entity.getYRot(), 1e-3f);
    }

    /**
     * A producer that steers but does not look leaves the leash inert.
     *
     * <p>What lets one prefab be worn by a player and spawned as a mob without being re-authored, and the half that
     * lives outside the turn generator: {@code LeashedTurnGenerator} skips a request nobody looked through
     * ({@code TurnGeneratorTest.aBodyNobodyIsLookingThroughIsNotLeashedToItself}), which is only right if the flag it
     * branches on is set honestly, and the component sets it.
     *
     * <p>Every request carries a yaw — the frame {@code forward}/{@code strafe} were measured in, without which the
     * world-space push cannot be rebuilt — seeded from the body's own facing when nothing is looking. Latch it as a
     * control rotation anyway and the mover reports itself steered, so a leash applies against the body's own facing
     * from a moment ago. At a leash of zero, what a strafing character is authored with, an AI wearing that prefab is
     * pinned to its spawn angle for ever, walking sideways.
     *
     * <p>No leash is installed here: this checks that nothing reports a control rotation and that the body turns. The
     * producer applies the orientation policy itself — "face the camera" — because that is where the policy lives
     * (Unreal's example character, {@code OrientationPolicy}); a producer that asked for no facing would not turn the
     * body at all, which is a different claim.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProducerThatDoesNotLookLeavesTheLeashInert(GameTestHelper helper) {
        registerTestTypes();
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new SteeringProducer());
            return root;
        });
        MovementComponent mover = ESEntityRuntime.mover(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        mover.settings().characterMovement().turningRate = -1f;
        mover.state().yaw = 0f;

        ESGameTestHelpers.tick(entity);

        assertTrue(helper, "nothing steering it is looking anywhere", !mover.hasControlRotation());
        assertEq(helper, "so it faces where it was asked to go, leash or no leash", -90f, mover.yaw(), 1e-3f);
        helper.succeed();
    }

    /**
     * Get Angular Velocity Degrees is the turn the body made — Unreal's
     * {@code GetAngularVelocityDegreesFromSyncState}, as an animation blueprint reads it to step round on the spot:
     * asked to face 90° to its left at its turning rate, the body turned one tick of it and says it is turning left at
     * that rate — negative, the way Minecraft's yaw shrinks — and neither pitching nor rolling.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theTurnRateIsTheTurnTheBodyMade(GameTestHelper helper) {
        registerTestTypes();
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new SteeringProducer());
            return root;
        });
        MovementComponent mover = ESEntityRuntime.mover(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        float rate = mover.settings().characterMovement().turningRate;
        mover.state().yaw = 0f;

        ESGameTestHelpers.tick(entity);

        assertEq(helper, "set up: it turned left, one tick of its rate", -rate * 0.05f, mover.yaw(), 1e-2f);
        Vector3f spin = mover.getAngularVelocityDegrees();
        assertEq(helper, "⭐ and says it is turning left at its rate", -rate, spin.y, 1e-2f);
        assertEq(helper, "not pitching", 0f, spin.x, 1e-3f);
        assertEq(helper, "not rolling", 0f, spin.z, 1e-3f);
        helper.succeed();
    }

    /**
     * An AI, in miniature: it says where to go and nothing at all about where to look — and asks,
     * through the policy, to face the camera if there is one.
     */
    public static final class SteeringProducer extends InputProducerComponent {

        public static final String TYPE = "estest_steering";

        private final OrientationPolicy orientation = new OrientationPolicy();

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void produceInput(int simTick, MoveIntentBuilder out) {
            out.move(0f, 1f); // hard left of wherever the body is pointing — a 90 degree turn
            orientation.apply(out, false, false); // face the camera, if there is one
        }
    }

    private static boolean registered;

    private static void registerTestTypes() {
        if (!registered) {
            registered = true;
            ESComponents.register(SteeringProducer.TYPE, SteeringProducer::new);
        }
    }

    /**
     * And an entity nobody drives is left entirely to vanilla: the other half of the gate. A re-assert that fired for
     * everything would freeze every mob at whatever angle it was spawned at, and
     * {@link #vanillasOwnTickDoesNotTakeTheFacingBack} passes either way.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUndrivenBodyKeepsVanillasFacing(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        // No AI, which the assertion needs rather than the subject: vanilla's tickHeadTurn eases yBodyRot
        // toward the direction of travel, so a pig its random goals send walking during these five ticks
        // fails a test about something else (it has, at a different angle each time). tickHeadTurn still
        // runs, with nothing to turn toward. Our own re-assert would still be caught: it writes the mover's
        // yaw, and a fresh mover's is zero.
        pig.setNoAi(true);
        pig.yBodyRot = 77f;
        pig.setYRot(77f);
        pig.setYHeadRot(77f);

        for (int i = 0; i < 5; i++) {
            pig.tick();
        }
        assertEq(helper, "nothing of ours touched it", 77f, pig.yBodyRot, 5f);
        helper.succeed();
    }

    /**
     * The look and the body are two different angles on one entity, and both are correct.
     *
     * <p>With something steering, {@code yRot} is where the controller is looking — what every vanilla system means
     * by facing: ray casts, aggro, {@code getLookAngle}, the camera — and {@code yBodyRot} is where the body points.
     * Writing the body angle into {@code yRot} makes a character shoot where its shoulders point instead of where its
     * player is aiming.
     *
     * <p>The camera moving is not, on its own, a reason for the body to turn. With nothing asking the body to face
     * anywhere there is no orientation intent, so the body stays where it is however far the look swings — Unreal's
     * rule, where a zero {@code OrientationIntent} means "no intent to change facing" and the mode keeps the current
     * orientation ({@code UWalkingMode::GenerateMove}). Dragging the body after the camera is a turn generator's job
     * ({@code LeashedTurnGenerator}), picked per mode, and not what this asserts.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSteeredBodyKeepsALookAngleAndABodyAngleAtOnce(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        CharacterMovementComponent mover = MoverPrefabs.give(pig);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        mover.settings().characterMovement().turningRate = -1f;
        mover.setControlRotation(170f, -20f);

        ESLevelRuntime.tick(pig);

        assertEq(helper, "the look is where the controller is looking", 170f, pig.getYRot(), 1e-3f);
        assertEq(helper, "and so is the head", 170f, pig.getYHeadRot(), 1e-3f);
        assertEq(helper, "and the pitch with it", -20f, pig.getXRot(), 1e-3f);
        assertEq(helper, "while the body, asked to move nowhere, has not turned", 0f, pig.yBodyRot, 1e-3f);
        assertEq(helper, "which is what the mover says too", 0f, mover.yaw(), 1e-3f);
        assertEq(helper, "and the body is still level", 0f, mover.pitch(), 1e-3f);
        helper.succeed();
    }

    /**
     * Whatever the entity is, "which way is it pointing" has one answer.
     *
     * <p>Three kinds of entity and three fields behind them — a mover's state, a living entity's {@code yBodyRot}, a
     * plain entity's {@code yRot} — and one method to ask. Callers that worked it out themselves read
     * {@code getYRot()}, which is the look: the mount on a mob's back swung a quarter turn every time the mob glanced
     * sideways, and the mover on it reported the glance as the body's heading.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyEntityAnswersTheSameQuestionTheSameWay(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);

        LivingEntity plainMob = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        plainMob.yBodyRot = 40f;
        plainMob.setYRot(95f); // looking well off to one side
        assertEq(
                helper,
                "a mob with nothing on it answers with its body, not its head",
                40f,
                IESEntity.of(plainMob).esBodyYaw(),
                1e-3f);

        StudioEntity bare = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 1));
        bare.setYRot(-25f);
        assertEq(
                helper,
                "a plain entity has one angle and that is the answer",
                -25f,
                IESEntity.of(bare).esBodyYaw(),
                1e-3f);

        LivingEntity driven = ESGameTestHelpers.pig(helper, new BlockPos(5, 2, 1));
        CharacterMovementComponent mover = MoverPrefabs.give(driven);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        mover.settings().characterMovement().turningRate = -1f;
        mover.setOrientationIntent(Orientation.forward(-60f, 0f, new Vector3f()));
        ESLevelRuntime.tick(driven);

        assertEq(
                helper,
                "and a driven one answers with its mover",
                -60f,
                IESEntity.of(driven).esBodyYaw(),
                1e-3f);
        assertEq(helper, "which is also what got written onto the body", -60f, driven.yBodyRot, 1e-3f);
        helper.succeed();
    }

    /**
     * An observing mount reports the host's body, not its head.
     *
     * <p>A prefab attached as decoration exists partly so an animation graph on it can read a real velocity and facing
     * instead of differencing a position. The facing is the one the host is drawn at, {@code yBodyRot}; it was once
     * read from {@code getYRot()}, the head, which agrees while a mob looks straight ahead — most of the time, and all
     * of the time in a test that does not turn one.
     *
     * <p>The pitch half was worse and is why this asserts it: {@code getXRot()} went into the body pitch, so a mount
     * on a host looking at the sky reported a body pitched ninety degrees, and anything blending on it leaned over.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anObservingMoverReadsTheHostsBodyNotItsHead(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        CharacterMovementComponent mover = MoverPrefabs.observe(pig);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        pig.yBodyRot = 33f;
        pig.setYRot(-88f); // head turned right round
        pig.setXRot(-70f); // and looking at the sky
        pig.setYHeadRot(-88f);

        ESLevelRuntime.tick(pig);

        assertEq(helper, "it reports the body it is hanging on", 33f, mover.yaw(), 1e-3f);
        assertEq(helper, "and not a body pitched at whatever the host is looking at", 0f, mover.pitch(), 1e-3f);
        assertEq(helper, "and it did not turn the host", -88f, pig.getYRot(), 1e-3f);
        assertEq(helper, "nor its body", 33f, pig.yBodyRot, 1e-3f);
        helper.succeed();
    }

    /**
     * A copy that is told its orientation keeps what it was told.
     *
     * <p>A simulated proxy — every other client's view of a character — takes its state from the replication channel.
     * Its backend once overwrote the facing with {@code entity.getYRot()} every tick, on the argument that vanilla
     * replicates the facing with the position. The facing vanilla replicates is the look; the body angle it does not
     * replicate at all. So a strafing character faced its travel direction on every screen except its own, with
     * nothing anywhere to say so.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProxyKeepsTheOrientationItWasSent(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        CharacterMovementComponent mover = MoverPrefabs.give(pig);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        mover.assumeRole(MovementRole.SIMULATED);
        ESLevelRuntime.tick(pig);

        // what arriving over the wire looks like from in here: a frame of the server's state, while
        // the entity's own look angle says something else entirely
        pig.setYRot(15f);
        pig.setXRot(0f);
        pig.setDeltaMovement(Vec3.ZERO);
        Vec3 at = pig.position();
        long frame = ESGameTestHelpers.clearFrame(pig.level());
        ESGameTestHelpers.tellProxy(mover, pig.level(), frame, said -> {
                    said.setLocationWorld(at.x, at.y, at.z);
                    said.yaw = -140f;
                    said.roll = 25f;
                })
                .advance();

        ESLevelRuntime.tick(pig);

        assertEq(helper, "the replicated body angle survived the tick", -140f, mover.yaw(), 1e-3f);
        assertEq(helper, "and the roll with it", 25f, mover.roll(), 1e-3f);
        assertEq(helper, "and it reached the body", -140f, pig.yBodyRot, 1e-3f);
        assertEq(
                helper,
                "while the look, which really does come from vanilla, is left alone",
                15f,
                pig.getYRot(),
                1e-3f);
        helper.succeed();
    }

    /**
     * What is drawn is what the data says.
     *
     * <p>The user-facing requirement, stated as an assertion: the orientation a renderer uses and the orientation code
     * can ask for are the same object, so an animation cannot be "turned to look right" independently of the number
     * every other system reads.
     *
     * <p>Checked as a direction rather than as a float, because that is the form the mistake takes: a renderer that
     * applies the angle with the wrong sign draws a body facing the mirror image of what it reports, and both numbers
     * are the same.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theDrawnOrientationIsTheQueriedOne(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        CharacterMovementComponent mover = MoverPrefabs.give(pig);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        mover.settings().characterMovement().turningRate = -1f;
        mover.addInputVector(1f, 0f, 0f); // due east
        mover.setOrientationIntent(new Vector3f(1f, 0f, 0f)); // and asked to face it
        ESLevelRuntime.tick(pig);

        assertEq(helper, "it faces east", -90f, mover.yaw(), 1e-3f);

        // the rotation a renderer is handed, applied to the body's own forward axis
        Vector3f drawn = IESEntity.of(pig).esOrientation(1f, new Quaternionf()).transform(new Vector3f(0f, 0f, 1f));
        assertTrue(helper, "and is drawn facing east too, got " + drawn, drawn.x > 0.99f && Math.abs(drawn.z) < 0.01f);
        helper.succeed();
    }

    /**
     * A rollback reaches the body and leaves the look alone.
     *
     * <p>Orientation is simulation state, so a correction restores it and a replay reproduces it. What this adds to
     * the pure-arithmetic version in {@code RotationTest} is the world: a rollback that restored the state and stopped
     * there would leave the body drawn wherever the mispredicted run put it, and one that wrote the restored angle into
     * {@code yRot} would yank a player's camera a few degrees sideways on every correction — the more expensive
     * mistake, and the one that reads as network jitter.
     *
     * <p>The tick is part of the assertion: {@code MoveSnapshot} does not touch the entity's angles; the single writer
     * of a body angle runs at the end of the tick a rollback happens inside, and this says the two are joined up.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRestoredStateReachesTheBodyAndNotTheLook(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        MovementComponent mover = MoverPrefabs.give(pig);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        ESLevelRuntime.tick(pig); // gives the mover its target
        // nothing asks for a facing, so nothing but the restore decides the angle
        mover.setControlRotation(64f, 0f); // somebody is looking, well away from the body

        var snapshot = new MoveSnapshot();
        mover.state().yaw = -12f;
        snapshot.capture(mover, pig);

        mover.state().yaw = 150f;
        pig.yBodyRot = 150f;
        snapshot.restore(mover, pig);
        assertEq(helper, "the state went back", -12f, mover.yaw(), 1e-3f);

        ESLevelRuntime.tick(pig);
        assertEq(helper, "and the tick it happened inside put it on the body", -12f, pig.yBodyRot, 1e-3f);
        assertEq(helper, "while the look was left where the player is pointing it", 64f, pig.getYRot(), 1e-3f);
        helper.succeed();
    }

    /**
     * A mover that is only watching does not get to say which way the body faces.
     *
     * <p>An observing mover ({@code ESMountFlags} without {@code CONTROL}) never writes its facing to the host —
     * {@code applyOrientation} returns early — and nothing writes the host's facing back into it either:
     * {@code state.yaw} is seeded once when the prefab is attached and from then on is whatever our own solver made of
     * it, which follows the direction of travel.
     *
     * <p>So asking it which way the body pointed answered with where the thing was going while the body faced where its
     * owner was looking, and everything drawn from that answer — every additive mount, and the camera — swam against
     * the body it was attached to. Found by wearing a physics ribbon: "我原地转相机朝向…这个东西一点都不贴身会有闪烁瞬移感", and it did not turn with the player at all
     * until they started moving.
     *
     * <p>The rule: when nothing is driving a body, the body is the authority on its own facing. When something is
     * driving it, that thing is — and the two agree, because a driving mover writes its yaw onto the host every tick.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWatchingMoverDoesNotDecideTheBodysFacing(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));

        CharacterMovementComponent watching = MoverPrefabs.observe(pig);
        assertTrue(helper, "the decoration brought a mover to watch with", watching != null);
        watching.state().yaw = 90f; // where our own solver drifted to
        pig.yBodyRot = -30f; // where the body actually faces
        pig.yBodyRotO = -30f; // …last tick too, so the drawn angle is not mid-interpolation
        assertEq(
                helper,
                "the host decides while nothing is driving it",
                -30f,
                IESEntity.of(pig).esBodyYaw(),
                1e-3f);
        // The full orientation as well, not just the yaw: a second reader of the same rule — every mount is
        // drawn through it, and so is the camera — so a test that pinned only the yaw would let half the fix
        // be reverted in silence.
        Quaternionf drawn = IESEntity.of(pig).esOrientation(1f, new Quaternionf());
        Quaternionf hostFacing = Orientation.toQuaternion(-30f, 0f, 0f, new Quaternionf());
        assertTrue(
                helper,
                "and the orientation it is drawn with agrees with the host, not the watcher" + " (drawn " + drawn
                        + ", host " + hostFacing + ")",
                Math.abs(drawn.dot(hostFacing)) > 0.999f);

        // …and the moment something is driving, that is the answer again — it is the replicated one,
        // and it is what the host's own angle was written from
        CharacterMovementComponent driving = MoverPrefabs.give(pig);
        driving.state().yaw = 120f;
        assertEq(
                helper,
                "and a driving mover takes it back",
                120f,
                IESEntity.of(pig).esBodyYaw(),
                1e-3f);
        helper.succeed();
    }
}
