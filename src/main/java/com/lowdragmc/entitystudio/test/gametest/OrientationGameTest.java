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
 * <b>Where a body points, as a fact about the world rather than about a picture.</b>
 *
 * <p>The arithmetic is proved in {@code core} without a world ({@code RotationTest},
 * {@code OrientationTest}). What only a running world can show is the other half, and it is the half
 * that was actually wrong: <b>who writes the angle, in what order, and whether the number anybody
 * asks for afterwards is the same one that gets drawn.</b>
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
     * <b>A driven body's facing survives vanilla's own tick.</b>
     *
     * <p>{@code LivingEntity.tick()} ends by working out a body angle from the direction the entity
     * has travelled and easing {@code yBodyRot} toward it. That rule and ours answer the same
     * question and disagree by exactly the interesting amount — a body held to the camera, a strafe,
     * an unfinished turn — so the loser is whoever ran first.
     *
     * <p>The order here is deliberately the <b>server's player</b> order, which is the one that
     * bites: {@code ServerPlayer.tick()} does not call {@code super.tick()}, so the
     * {@code LivingEntity} chain runs from {@code doTick()} in the connection tick, <i>after</i> the
     * level tick our mover ran in. Everywhere else — every client, and every mob on the server —
     * ours runs second and wins by ordering. So this ticks the tree first and vanilla second, and
     * without the re-assert in {@code LivingEntityMixin} the angle comes back as vanilla's guess
     * with nothing to say it changed.
     *
     * <p><b>Vanilla has three of these rules and they are in three different classes</b>, which is
     * itself an argument for a re-assert rather than for suppressing each one:
     *
     * <ul>
     *   <li>{@code LivingEntity.tickHeadTurn} eases {@code yBodyRot} toward the direction of travel
     *       and then clamps it to within {@code getMaxHeadRotationRelativeToBody()} of the look.
     *       This is the one a <b>player</b> uses.</li>
     *   <li>{@code Mob} overrides the method and hands the job to {@code BodyRotationControl}, which
     *       assigns {@code yBodyRot = getYRot()} outright the moment the mob is moving.</li>
     *   <li>{@code ArmorStand} overrides it too, and assigns {@code yBodyRot = getYRot()}
     *       unconditionally.</li>
     * </ul>
     *
     * <p>All three destroy the body/look separation this milestone is about, and a test against one
     * of them is green while the other two run. Two are covered below; a player's is not directly,
     * and that is a stated gap rather than an oversight — {@code helper.makeMockServerPlayerInLevel}
     * gives a player whose connection refuses payloads, so attaching a prefab to one (which is a
     * replicated data attachment) throws before anything can be measured. What makes the gap narrow
     * is that all three rules run from the same call site inside {@code LivingEntity.tick}, and the
     * re-assert is injected at that method's TAIL: it is after all of them or after none. The two
     * below are also the <i>stronger</i> pair — an unconditional assignment onto the look, against a
     * player's clamp toward it.
     *
     * <p>The disagreement is set up on purpose and is large: a look direction of 170° against a body
     * held at 0°. With no disagreement — a body walking the way it faces — every one of those rules
     * agrees with ours and the assertion measures nothing.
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
     * <b>A producer that steers but does not look leaves the leash inert.</b>
     *
     * <p>This is the property that lets one prefab be worn by a player and spawned as a mob without
     * being re-authored, and it is the half that lives <i>outside</i> the solver: the arithmetic
     * ({@code RotationTest.withNothingLookingTheLeashDoesNotApply}) is only correct if the flag it
     * branches on is set honestly, and the flag is set by the component.
     *
     * <p>The way it goes wrong is quiet and one line long. Every request carries a yaw — it is the
     * frame {@code forward}/{@code strafe} were measured in, and the world-space push cannot be
     * rebuilt without it — and that yaw is seeded from the body's own facing when nothing is
     * looking. Latch it as a control rotation anyway and the mover reports itself as steered, so the
     * leash starts applying, <b>against the body's own facing from a moment ago</b>. At the default
     * 50° that is invisible, because a default turn rate cannot cover 50° in a tick. At zero — which
     * is what a strafing character is authored with — the body may never be anywhere but where it
     * already is, and an AI wearing that prefab is pinned to its spawn angle for the rest of its
     * life, walking sideways, for ever.
     *
     * <p>So this asks for the tightest leash there is and then checks that a producer with no camera
     * turns anyway.
     *
     * <p>⚠️ The producer applies the orientation policy itself — "face the camera" — because that
     * is where the policy lives (Unreal's example character, {@code OrientationPolicy}); a producer
     * that asked for no facing would not turn the body at all, which is a different claim.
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
     * <b>Get Angular Velocity Degrees is the turn the body made</b> — Unreal's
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
     * And an entity nobody drives is left entirely to vanilla.
     *
     * <p>The other half of the gate. A re-assert that fired for everything would freeze every mob in
     * the world at whatever angle it was spawned at, which is a bug report about pigs rather than
     * about EntityStudio — and the assertion above passes either way.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUndrivenBodyKeepsVanillasFacing(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        // ⚠️ No AI, and it is the assertion that needs it rather than the subject. Vanilla's own
        // tickHeadTurn eases yBodyRot toward the direction of travel, so a pig that its random goal
        // selection happens to send walking during these five ticks fails a test about something
        // else entirely — observed three times, always while changing unrelated code, always
        // landing on a different angle. tickHeadTurn still runs; there is simply nothing for it to
        // turn toward. Our own re-assert would still be caught, because it writes the MOVER's yaw
        // and a fresh mover's is zero.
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
     * <b>The look and the body are two different angles on one entity, and both are correct.</b>
     *
     * <p>This is the milestone in one assertion. With something steering, {@code yRot} is where the
     * controller is looking — which is what every vanilla system means by facing: ray casts, aggro,
     * {@code getLookAngle}, the camera — and {@code yBodyRot} is where the body points. Getting that
     * wrong in the obvious direction (writing the body angle into {@code yRot}) makes a character
     * shoot where its shoulders point instead of where its player is aiming.
     *
     * <p>⚠️ <b>The camera moving is not, on its own, a reason for the body to turn.</b> With
     * nothing asking the body to face anywhere there is no orientation intent at all, so the body
     * stays where it is however far the look swings — Unreal's rule, where a zero
     * {@code OrientationIntent} means "no intent to change facing" and the mode keeps the current
     * orientation ({@code WalkingMode.cpp:64-68}).
     *
     * <p>⚠️⚠️ This used to assert the <b>leash</b> instead: a camera at 170° pulled the body to
     * exactly 120°, fifty degrees behind. That is a turn generator's job now
     * ({@code LeashedTurnGenerator}), picked per mode — but the milestone it was standing in for is
     * not, so the test keeps the two angles and drops the arithmetic that used to relate them.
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
     * <b>Whatever the entity is, "which way is it pointing" has one answer.</b>
     *
     * <p>Three kinds of entity and three different fields behind them — a mover's state, a living
     * entity's {@code yBodyRot}, a plain entity's {@code yRot} — and one method to ask. Callers that
     * worked it out themselves got it wrong in the obvious direction, because {@code getYRot()}
     * reads perfectly and is the <i>look</i>: the mount on a mob's back swung a quarter turn every
     * time the mob glanced sideways, and the mover on it reported the glance as the body's heading.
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
     * <b>An observing mount reports the host's body, not its head.</b>
     *
     * <p>A prefab attached as decoration exists partly so an animation graph on it can read a real
     * velocity and a real facing instead of differencing a position. The facing it must report is the
     * one the host is drawn at — {@code yBodyRot} — and the line that filled it in used to read
     * {@code getYRot()}, which is the head. The two agree exactly while a mob is looking straight
     * ahead, which is most of the time and all of the time in a test that does not turn one.
     *
     * <p>The pitch half was worse and is why this asserts it: it wrote {@code getXRot()} into the
     * <i>body</i> pitch, so a mount on a host looking at the sky reported a body pitched ninety
     * degrees, and anything blending on it leaned over.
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
     * <b>A copy that is told its orientation keeps what it was told.</b>
     *
     * <p>A simulated proxy — every other client's view of a character — takes its state from the
     * replication channel. Its backend used to overwrite the facing with {@code entity.getYRot()} on
     * every tick, on the argument that "vanilla replicates the facing in the same packet as the
     * position". Vanilla does replicate <i>a</i> facing, and it is the look; the body angle it does
     * not replicate at all. So the number that had crossed the wire was thrown away and replaced with
     * one that is a different quantity — which means a strafing character faces its travel direction
     * on every screen except its own, and there is nothing anywhere to say so.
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
     * <b>What is drawn is what the data says.</b>
     *
     * <p>The user-facing requirement, stated as an assertion: the orientation a renderer uses and the
     * orientation code can ask for are the same object, so an animation cannot be "turned to look
     * right" independently of the number every other system reads.
     *
     * <p>Checked as a <b>direction</b> rather than as a float, because that is the form the mistake
     * takes: a renderer that applies the angle with the wrong sign draws a body facing the mirror
     * image of what it reports, and both numbers are the same.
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
     * <b>A rollback reaches the body and leaves the look alone.</b>
     *
     * <p>Orientation is simulation state, so a correction restores it and a replay reproduces it.
     * What this adds to the pure-arithmetic version in {@code RotationTest} is the world: a rollback
     * that restored the state and stopped there would leave the body drawn wherever the mispredicted
     * run had put it, and one that wrote the restored angle into {@code yRot} would yank a player's
     * <i>camera</i> a few degrees sideways on every correction — which is the more expensive of the
     * two mistakes and the one that reads as network jitter.
     *
     * <p>The tick is part of the assertion rather than incidental to it. {@code MoveSnapshot} does
     * not touch the entity at all; the single writer of a body angle runs at the end of the tick a
     * rollback happens inside, and this is what says the two are actually joined up.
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
     * ⚠️⚠️⚠️ <b>A mover that is only watching does not get to say which way the body faces.</b>
     *
     * <p>An observing mover ({@code ESMountFlags} without {@code CONTROL}) never writes its facing to
     * the host — {@code applyOrientation} returns early — and <b>nothing writes the host's facing back
     * into it either</b>: {@code state.yaw} is seeded once when the prefab is attached and from then on
     * is whatever our own solver made of it, which follows the direction of <i>travel</i>.
     *
     * <p>So asking it "which way is this body pointing" answered with where the thing was going while
     * the body faced where its owner was looking, and everything drawn from that answer — every
     * additive mount, and the camera — swam against the body it was attached to. Found by wearing a
     * physics ribbon: <i>"我原地转相机朝向…这个东西一点都不贴身会有闪烁瞬移感"</i>, and it did not turn
     * with the player at all until they started moving.
     *
     * <p>The rule, stated once: <b>when nothing is driving a body, the body is the authority on its own
     * facing.</b> When something is driving it, that thing is — and the two agree, because a driving
     * mover writes its yaw onto the host every tick.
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
        // ⚠️ The full orientation as well, not just the yaw. It is a SECOND reader of the same rule —
        // every mount is drawn through it, and so is the camera — and it was changed in the same breath
        // as the yaw, so a test that pinned only the yaw would let half the fix be reverted in silence.
        Quaternionf drawn = IESEntity.of(pig).esOrientation(1f, new Quaternionf());
        Quaternionf hostFacing = Orientation.toQuaternion(-30f, 0f, 0f, new Quaternionf());
        assertTrue(
                helper,
                "and the orientation it is drawn with agrees with the host, not the watcher" + " (drawn " + drawn
                        + ", host " + hostFacing + ")",
                Math.abs(drawn.dot(hostFacing)) > 0.999f);

        // …and the moment something IS driving, that is the answer again — it is the replicated one,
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
