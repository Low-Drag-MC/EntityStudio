package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;

import com.lowdragmc.entitystudio.runtime.control.InputProducerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.ReplayBackend;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>The pull: a mover asks its tree what to do, immediately before it does it.</b>
 *
 * <p>This replaces the rule {@code MovementComponent.ticksItself} used to state — that an autonomous
 * mover was skipped by the tree pump because its input source owned its clock. That was a workaround
 * for a push model: keys were read by a client-side event and the mover was ticked from there, so
 * the tree ticking it as well would have simulated twice. With the gather inside the mover's own
 * tick the ordering is a statement rather than a coincidence, and the branch is gone.
 *
 * <p><b>Producers here go through a deep copy, like every other component.</b> A prefab is
 * instantiated by {@code ESObject.deepCopy}, which re-creates each component through
 * {@code ESComponents.create} and an NBT round trip — so a test component has to be registered and
 * has to persist what it was configured with, and the live one is never the object the test built.
 * Getting that wrong produces a producer that exists and asks for nothing, which is indistinguishable
 * from a pull that never happened.
 */
@GameTestHolder(EntityStudio.MODID)
public final class InputProducerGameTest {

    private InputProducerGameTest() {
    }

    /**
     * A producer that records that it was asked, and asks for what it was configured with.
     *
     * <p>{@code @Persisted} rather than plain fields because of the deep copy above: without it the
     * live component asks for zero and every assertion below fails for a reason that has nothing to
     * do with the pull.
     */
    public static final class ScriptedProducer extends InputProducerComponent {

        public static final String TYPE = "estest_scripted_input";

        /** Every gather any of these took part in, in order. Cleared by each test that reads it. */
        public static final List<String> CALLS = new ArrayList<>();

        @Persisted
        private String label = "?";
        @Persisted
        private float forward;
        @Persisted
        private float strafe;
        @Persisted
        private int flags;

        public ScriptedProducer named(String label) {
            this.label = label;
            return this;
        }

        public ScriptedProducer asking(float forward, float strafe, int flags) {
            this.forward = forward;
            this.strafe = strafe;
            this.flags = flags;
            return this;
        }

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void produceInput(int simTick, MoveIntentBuilder out) {
            CALLS.add(label);
            out.move(forward, strafe);
            out.flag(flags, true);
        }
    }

    private static boolean registered;

    private static void registerTestTypes() {
        if (!registered) {
            registered = true;
            ESComponents.register(ScriptedProducer.TYPE, ScriptedProducer::new);
        }
    }

    /**
     * <b>Sampled this tick, moving this tick.</b> The whole reason for pulling.
     *
     * <p>One tick, and one tick only: a mover that gathered after it simulated would have a speed of
     * zero here and the right speed on the tick after, which in a running game reads as "the
     * controls feel slightly heavy" and in a test reads as a passing assertion if the loop runs
     * twice. So the loop runs once.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProducerReachesTheSameTickItWasSampledIn(GameTestHelper helper) {
        StudioEntity entity = spawnWithKeys(helper);
        MovementComponent mover = ESEntityInstances.mover(entity);
        PlayerInputComponent keys = ESEntityInstances.find(entity, PlayerInputComponent.class);
        if (mover == null || keys == null) {
            helper.fail("the tree did not build");
            return;
        }

        assertEq(helper, "standing still to begin with", 0f, mover.horizontalSpeed(), 1e-4f);
        keys.sample(1f, 0f, 0f, 0f, MoveFlags.NONE);
        ESGameTestHelpers.tick(entity);

        assertTrue(helper, "one tick after the key was read it is moving, got "
                + mover.horizontalSpeed(), mover.horizontalSpeed() > 0.5f);
        helper.succeed();
    }

    /**
     * Two producers on one tree, combined in tree order, each asked exactly once.
     *
     * <p>Doc 21 Phase 2's exit criterion. The two ask for perpendicular things, so a run that
     * dropped either one still moves — but in a direction that names which one was lost.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoProducersCombineInTreeOrderAndAreAskedOnce(GameTestHelper helper) {
        registerTestTypes();
        StudioEntity entity = spawn(helper);
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new ScriptedProducer().named("root").asking(1f, 0f, MoveFlags.NONE));
            ESObject child = new ESObject("child");
            child.addComponent(new ScriptedProducer().named("child").asking(0f, 1f, MoveFlags.NONE));
            root.addChild(child);
            return root;
        });
        MovementComponent mover = ESEntityInstances.mover(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        // the facing must not follow the push, or the two contributions rotate into each other and
        // the axis test below stops distinguishing them
        mover.settings().turnBody = false;

        // after the attach, which ticks the tree once to build it — those calls are real and
        // counting them here would measure the fixture rather than the tick under test
        ScriptedProducer.CALLS.clear();
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "asked in tree order, once each", List.of("root", "child"),
                List.copyOf(ScriptedProducer.CALLS));
        // forward from one and strafe from the other, on a body facing +Z: a run that dropped the
        // child moves along +Z alone and one that dropped the root along +X alone
        assertTrue(helper, "both contributions reached the solver, velocity was "
                        + mover.state().velocity,
                Math.abs(mover.state().velocity.x) > 0.5f
                        && Math.abs(mover.state().velocity.z) > 0.5f);
        helper.succeed();
    }

    /**
     * A producer inside another prefab's content steers that prefab, not whatever it hangs on.
     *
     * <p>A sword prefab under {@code hand.R} is another asset with its own components; if the outer
     * mover swept the whole subtree it would be driven by the sword. {@code ESObject} marks that
     * frontier — {@code PrefabInstanceComponent} sets it on the content it expands — and the
     * producer walk stops there, exactly as the pose search does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProducerBeyondAPrefabBoundaryIsNotAsked(GameTestHelper helper) {
        registerTestTypes();
        StudioEntity entity = spawn(helper);
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Outer");
            root.addComponent(new CharacterMovementComponent());
            ESObject nested = new ESObject("nested").setPrefabBoundary(true);
            nested.addComponent(new ScriptedProducer().named("nested").asking(1f, 0f, MoveFlags.NONE));
            root.addChild(nested);
            return root;
        });
        MovementComponent mover = ESEntityInstances.mover(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }

        ScriptedProducer.CALLS.clear();
        ESGameTestHelpers.tick(entity);
        assertTrue(helper, "the nested producer was never asked, calls were "
                + ScriptedProducer.CALLS, ScriptedProducer.CALLS.isEmpty());
        assertEq(helper, "so the outer mover is standing still", 0f, mover.horizontalSpeed(), 1e-4f);
        helper.succeed();
    }

    /**
     * A producer added after the tree has already been gathered from is found.
     *
     * <p>The list is cached against {@code ESObject.structureEpoch}, because walking the objects
     * every tick on every driven mover is the kind of cost that only shows up at a thousand of them.
     * A cache that never invalidates is worse than no cache: the nested prefab case expands
     * <i>during</i> a tick, so the shape genuinely does change under it, and the failure is a
     * producer that exists and is silently never asked.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProducerAddedAfterTheFirstGatherIsFound(GameTestHelper helper) {
        registerTestTypes();
        ScriptedProducer.CALLS.clear();
        StudioEntity entity = spawn(helper);
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            return root;
        });
        MovementComponent mover = ESEntityInstances.mover(entity);
        if (mover == null || mover.owner() == null) {
            helper.fail("the tree did not build");
            return;
        }

        ESGameTestHelpers.tick(entity);
        assertEq(helper, "nothing to ask yet", 0f, mover.horizontalSpeed(), 1e-4f);

        mover.owner().addComponent(new ScriptedProducer().named("late").asking(1f, 0f, MoveFlags.NONE));
        ESGameTestHelpers.tick(entity);

        assertTrue(helper, "the late producer was asked, calls were " + ScriptedProducer.CALLS,
                ScriptedProducer.CALLS.contains("late"));
        assertTrue(helper, "and it moved, got " + mover.horizontalSpeed(),
                mover.horizontalSpeed() > 0.5f);
        helper.succeed();
    }

    /**
     * With no producer at all, intent pushed in by hand survives the gather.
     *
     * <p>"Nobody is steering this" and "somebody is steering it and asked for nothing" are the same
     * zeros in a built request, and applying them either way is not harmless:
     * {@code MoveIntent.applyTo} is absolute — it clears every flag it knows and latches a control
     * rotation. Three existing tests went red the moment the gather applied unconditionally, which
     * is the only reason this one exists rather than the fault shipping.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnsteeredMoverKeepsIntentPushedInByHand(GameTestHelper helper) {
        StudioEntity entity = spawn(helper);
        CharacterMovementComponent mover = MoverPrefabs.give(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }

        mover.addInputVector(0f, 0f, 1f);
        mover.setIntentFlag(MoveFlags.SPRINT, true);
        ESGameTestHelpers.tick(entity);

        assertTrue(helper, "the hand-pushed vector reached the solver, got "
                + mover.horizontalSpeed(), mover.horizontalSpeed() > 0.5f);
        assertTrue(helper, "and nothing claims to have steered it", !mover.hasControlRotation());
        helper.succeed();
    }

    /**
     * <b>Let go mid-turn and the body finishes turning.</b> Unreal's
     * {@code bMaintainLastInputOrientation}, and doc 21 Phase 3's exit criterion.
     *
     * <p>Without it the body stops at whatever angle it had reached when the key came up — which
     * looks like an animation fault, gets investigated as one, and is an input decision.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void releasingTheStickMidTurnLetsTheBodyFinishTurning(GameTestHelper helper) {
        StudioEntity entity = spawnWithKeys(helper);
        MovementComponent mover = ESEntityInstances.mover(entity);
        PlayerInputComponent keys = ESEntityInstances.find(entity, PlayerInputComponent.class);
        if (mover == null || keys == null) {
            helper.fail("the tree did not build");
            return;
        }
        // free the body from the look direction, so this measures the release rule and nothing else.
        // At the default leash of 50 a turn of 180 away from a camera that is not turning with it is
        // not a thing the body is allowed to do, which is correct and is a different test.
        mover.settings().bodyLookLeash = 180f;
        mover.settings().maintainLastOrientation = true;
        mover.settings().turnRate = 200f;   // slow enough that a 180 takes eighteen ticks
        mover.state().yaw = 0f;
        entity.setYRot(0f);

        // ask for "straight backwards", which is a 180 degree turn
        for (int i = 0; i < 2; i++) {
            keys.sample(-1f, 0f, 0f, 0f, MoveFlags.NONE);
            ESGameTestHelpers.tick(entity);
        }
        float partWayRound = Math.abs(mover.state().yaw);
        assertTrue(helper, "two ticks in, the turn is under way but not finished, at "
                + partWayRound, partWayRound > 5f && partWayRound < 170f);

        // and now nothing is pressed at all, for long enough to finish
        for (int i = 0; i < 30; i++) {
            keys.sample(0f, 0f, 0f, 0f, MoveFlags.NONE);
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "the body finished the turn it had started",
                180f, Math.abs(mover.state().yaw), 1f);
        helper.succeed();
    }

    /**
     * A predicting copy is ticked by the tree like every other, and records what it ran.
     *
     * <p>The rule that replaced {@code ticksItself}. What makes it safe is that the gather happens
     * inside the same tick — so there is no second clock to disagree with — and what proves it is
     * that the backend's history advances by exactly one frame per tick.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPredictingMoverIsTickedByItsTreeExactlyOnce(GameTestHelper helper) {
        StudioEntity entity = spawnWithKeys(helper);
        MovementComponent mover = ESEntityInstances.mover(entity);
        PlayerInputComponent keys = ESEntityInstances.find(entity, PlayerInputComponent.class);
        if (mover == null || keys == null) {
            helper.fail("the tree did not build");
            return;
        }
        ReplayBackend replay = new ReplayBackend();
        mover.setRole(MovementRole.AUTONOMOUS);
        mover.setBackend(replay);

        for (int i = 0; i < 5; i++) {
            keys.sample(1f, 0f, 0f, 0f, MoveFlags.NONE);
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "one recorded frame per tick", 5, replay.recorded());
        assertEq(helper, "numbered from zero, without gaps", 4, replay.latestTick());
        assertTrue(helper, "and it actually moved, got " + mover.horizontalSpeed(),
                mover.horizontalSpeed() > 1f);
        helper.succeed();
    }

    private static StudioEntity spawn(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        return helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
    }

    /** An entity whose prefab carries a mover and a keyboard-shaped producer. */
    private static StudioEntity spawnWithKeys(GameTestHelper helper) {
        StudioEntity entity = spawn(helper);
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new PlayerInputComponent());
            return root;
        });
        return entity;
    }
}
