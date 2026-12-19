package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.core.movement.OrientationPolicy;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.control.InputProducerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ActorLibrary;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.ReplayBackend;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * The pull: a mover asks its tree what to do, immediately before it does it.
 *
 * <p>This replaced the rule the old {@code MovementComponent.ticksItself} stated, that an autonomous mover was skipped
 * by the tree pump because its input source owned its clock: a workaround for a push model, where keys were read by a
 * client-side event and the mover ticked from there, so the tree ticking it too would have simulated twice. With the
 * gather inside the mover's own tick the ordering is a statement rather than a coincidence.
 *
 * <p>Producers here go through a deep copy, like every other component. A prefab is instantiated by
 * {@code ESObject.copy}, which re-creates each component through {@code ESComponents.create} and an NBT round trip, so
 * a test component has to be registered and has to persist what it was configured with, and the live one is never the
 * object the test built. Getting that wrong produces a producer that exists and asks for nothing, indistinguishable
 * from a pull that never happened.
 */
@GameTestHolder(EntityStudio.MODID)
public final class InputProducerGameTest {

    private InputProducerGameTest() {}

    /**
     * Registered at class load, before any test in this run executes.
     *
     * <p>A block registration changes {@link MoveIntent#schema()} for the whole process (every request gains that
     * block's fields), so doing it lazily, the first time a producer wrote one, would widen the schema between another
     * test's encode and its decode. Game tests inside one batch run concurrently, so that interleaving is real; the
     * symptom would be a shape-digest mismatch in a test that has nothing to do with this file. Holder classes are
     * loaded when the test registry scans them, before the first test runs.
     */
    static {
        MoveIntentBlocks.bootstrap();
        ParryIntentBlock.register();
    }

    /**
     * A block this package has no business knowing about: the extension point, as a fixture.
     *
     * <p>Declared here rather than in {@code core} on purpose: the claim is that a feature nobody anticipated can put
     * a field in a request and read it back out at the solver, and a block living next to {@link CharacterIntentBlock}
     * would prove that only for blocks that ship with the mod.
     */
    public static final class ParryIntentBlock implements MoveIntentBlock {

        static final ESStateSchema<ParryIntentBlock> SCHEMA = ESStateSchema.<ParryIntentBlock>builder()
                .bool("held", ESStateField.NET, b -> b.held, (b, v) -> b.held = v)
                .f32("charge", ESStateField.NET, b -> b.charge, (b, v) -> b.charge = v)
                .build();

        public static final MoveIntentBlockType<ParryIntentBlock> TYPE =
                MoveIntentBlocks.register("estest:parry", ParryIntentBlock::new, SCHEMA);

        /** Forces this class to initialise, which is what registers it. See the static block above. */
        static void register() {}

        public boolean held;
        public float charge;

        @Override
        public void copyFrom(MoveIntentBlock other) {
            ParryIntentBlock source = (ParryIntentBlock) other;
            held = source.held;
            charge = source.charge;
        }

        @Override
        public boolean matches(MoveIntentBlock other) {
            ParryIntentBlock source = (ParryIntentBlock) other;
            return held == source.held && Float.compare(charge, source.charge) == 0;
        }

        @Override
        public void reset() {
            held = false;
            charge = 0f;
        }
    }

    /**
     * A producer that records that it was asked, and asks for what it was configured with.
     *
     * <p>{@code @Persisted} rather than plain fields because of the deep copy above: without it the live component asks
     * for zero and every assertion below fails for a reason that has nothing to do with the pull.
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
        /** A world velocity asked for instead of the push, as a path follower asks ({@link #movingAt}). */
        @Persisted
        private boolean byVelocity;

        @Persisted
        private float velocityX;

        @Persisted
        private float velocityY;

        @Persisted
        private float velocityZ;
        /**
         * Where this producer claims to be looking, and whether it claims at all.
         *
         * <p>Load-bearing for anything about turning. {@code forward}/{@code strafe} are measured against the yaw in
         * the request, and a producer that states none leaves the seed standing, which is the body's own facing and so
         * moves as the body turns. "Walk backwards" then means "backwards from wherever you are now", a target that
         * runs away from the body chasing it, and the body converges somewhere short of where a test expects.
         */
        @Persisted
        private boolean hasLook;

        @Persisted
        private float lookYaw;

        @Persisted
        private float lookPitch;

        /** Whether this producer writes a {@link ParryIntentBlock}, and what into it. */
        @Persisted
        private boolean parrying;

        @Persisted
        private float parryCharge;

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

        /** Asks for a world velocity, blocks a second, instead of a push. */
        public ScriptedProducer movingAt(float x, float y, float z) {
            this.byVelocity = true;
            this.velocityX = x;
            this.velocityY = y;
            this.velocityZ = z;
            return this;
        }

        /** Claims a look direction, which is the frame forward and strafe are measured in. */
        public ScriptedProducer looking(float yaw, float pitch) {
            this.hasLook = true;
            this.lookYaw = yaw;
            this.lookPitch = pitch;
            return this;
        }

        /**
         * Asks for something no built-in field can carry.
         *
         * <p>{@code held == false} means the block is not written at all this tick, the case that matters: it is what a
         * released button looks like.
         */
        public ScriptedProducer parrying(boolean held, float charge) {
            this.parrying = held;
            this.parryCharge = charge;
            return this;
        }

        /**
         * Also asks for a facing, the way a real producer does ({@code OrientationPolicy} with Unreal's two flags). Off
         * by default, and that default is a claim of its own: a producer that asks for no facing turns nothing,
         * whatever it pushes.
         */
        public ScriptedProducer orienting(boolean toMovement, boolean maintainLast) {
            this.orients = true;
            this.orientToMovement = toMovement;
            this.maintainLast = maintainLast;
            return this;
        }

        @Persisted
        private boolean orients;

        @Persisted
        private boolean orientToMovement;

        @Persisted
        private boolean maintainLast;

        private final OrientationPolicy orientation = new OrientationPolicy();

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void produceInput(int simTick, MoveIntentBuilder out) {
            CALLS.add(label);
            if (hasLook) {
                out.look(lookYaw, lookPitch);
            }
            if (byVelocity) {
                out.moveVelocity(velocityX, velocityY, velocityZ);
            } else {
                out.move(forward, strafe);
            }
            out.flag(flags, true);
            if (parrying) {
                ParryIntentBlock parry = out.block(ParryIntentBlock.TYPE);
                parry.held = true;
                parry.charge = parryCharge;
            }
            if (orients) {
                orientation.apply(out, orientToMovement, maintainLast);
            }
        }
    }

    private static boolean registered;

    /** Also for other tests that steer with {@link ScriptedProducer}. */
    static void registerTestTypes() {
        if (!registered) {
            registered = true;
            ESComponents.register(ScriptedProducer.TYPE, ScriptedProducer::new);
        }
    }

    /**
     * Sampled this tick, moving this tick: the reason for pulling.
     *
     * <p>One tick only: a mover that gathered after it simulated would have a speed of zero here and the right speed
     * on the tick after, which in a running game reads as "the controls feel slightly heavy" and in a test reads as a
     * passing assertion if it ticks twice.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProducerReachesTheSameTickItWasSampledIn(GameTestHelper helper) {
        StudioEntity entity = spawnWithKeys(helper);
        MovementComponent mover = ESEntityRuntime.mover(entity);
        ScriptedProducer keys = ESEntityRuntime.find(entity, ScriptedProducer.class);
        if (mover == null || keys == null) {
            helper.fail("the tree did not build");
            return;
        }

        assertEq(helper, "standing still to begin with", 0f, mover.horizontalSpeed(), 1e-4f);
        keys.asking(1f, 0f, MoveFlags.NONE);
        ESGameTestHelpers.tick(entity);

        assertTrue(
                helper,
                "one tick after the key was read it is moving, got " + mover.horizontalSpeed(),
                mover.horizontalSpeed() > 0.5f);
        helper.succeed();
    }

    /**
     * Two producers on one tree, combined in tree order, each asked exactly once.
     *
     * <p>Doc 21 Phase 2's exit criterion. The two ask for perpendicular things, so a run that dropped either one still
     * moves, but in a direction that names which one was lost.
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
        MovementComponent mover = ESEntityRuntime.mover(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }
        // The facing must not follow the push, or the two contributions rotate into each other and the axis test
        // below stops distinguishing them; it does not, because neither producer asks for a facing.

        // cleared after the attach, which ticks the tree once to build it: counting those calls would measure the
        // fixture rather than the tick under test
        ScriptedProducer.CALLS.clear();
        ESGameTestHelpers.tick(entity);
        assertEq(
                helper,
                "asked in tree order, once each",
                List.of("root", "child"),
                List.copyOf(ScriptedProducer.CALLS));
        // forward from one and strafe from the other, on a body facing +Z: a run that dropped the child moves along +Z
        // alone and one that dropped the root along +X alone
        assertTrue(
                helper,
                "both contributions reached the solver, velocity was " + mover.state().velocity,
                Math.abs(mover.state().velocity.x) > 0.5f && Math.abs(mover.state().velocity.z) > 0.5f);
        helper.succeed();
    }

    /**
     * A producer inside a nested prefab is asked (doc 42 §7.1).
     *
     * <p>This used to assert the opposite: the producer walk stopped at a nested prefab, so a sword under
     * {@code hand.R} could not steer the character holding it. The user overturned that for Unity's rule (once a prefab
     * is read, a nested one is part of its tree and every search goes through it), because the use that matters is a
     * character with its model, and whatever the model carries, nested inside. The price is knowingly paid: a sword
     * that steers, hung off a hand, steers whoever holds it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProducerInsideANestedPrefabIsAsked(GameTestHelper helper) {
        registerTestTypes();
        StudioEntity entity = spawn(helper);
        ResourceLocation nestedRef = ResourceLocation.fromNamespaceAndPath("estest", "producer_nested");
        ESObject nestedTemplate = new ESObject("nested");
        nestedTemplate.addComponent(new ScriptedProducer().named("nested").asking(1f, 0f, MoveFlags.NONE));
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Outer");
            root.addComponent(new CharacterMovementComponent());
            PrefabUtility.instantiatePrefab(root, nestedRef, ref -> nestedTemplate);
            return root;
        });
        MovementComponent mover = ESEntityRuntime.mover(entity);
        if (mover == null) {
            helper.fail("the tree did not build");
            return;
        }

        ScriptedProducer.CALLS.clear();
        ESGameTestHelpers.tick(entity);
        assertTrue(
                helper,
                "the nested producer was asked, calls were " + ScriptedProducer.CALLS,
                ScriptedProducer.CALLS.contains("nested"));
        assertTrue(helper, "and the outer mover moved, got " + mover.horizontalSpeed(), mover.horizontalSpeed() > 0.5f);
        helper.succeed();
    }

    /**
     * A producer added after the tree has already been gathered from is found.
     *
     * <p>The list is cached against {@code ESObject.structureEpoch}, because walking the objects every tick on every
     * driven mover is a cost that only shows up at a thousand of them. A cache that never invalidates is worse than
     * none: a script or a line of Java can add a component to a running tree, and the failure is a producer that exists
     * and is silently never asked.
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
        MovementComponent mover = ESEntityRuntime.mover(entity);
        if (mover == null || mover.owner() == null) {
            helper.fail("the tree did not build");
            return;
        }

        ESGameTestHelpers.tick(entity);
        assertEq(helper, "nothing to ask yet", 0f, mover.horizontalSpeed(), 1e-4f);

        mover.owner().addComponent(new ScriptedProducer().named("late").asking(1f, 0f, MoveFlags.NONE));
        ESGameTestHelpers.tick(entity);

        assertTrue(
                helper,
                "the late producer was asked, calls were " + ScriptedProducer.CALLS,
                ScriptedProducer.CALLS.contains("late"));
        assertTrue(helper, "and it moved, got " + mover.horizontalSpeed(), mover.horizontalSpeed() > 0.5f);
        helper.succeed();
    }

    /**
     * With no producer at all, intent pushed in by hand survives the gather.
     *
     * <p>"Nobody is steering this" and "somebody is steering it and asked for nothing" are the same zeros in a built
     * request, and applying them either way is not harmless: {@code MoveIntent.applyTo} is absolute, clearing every
     * flag it knows and latching a control rotation. Three tests went red when the gather once applied
     * unconditionally; this one pins it directly.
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

        assertTrue(
                helper,
                "the hand-pushed vector reached the solver, got " + mover.horizontalSpeed(),
                mover.horizontalSpeed() > 0.5f);
        assertTrue(helper, "and nothing claims to have steered it", !mover.hasControlRotation());
        helper.succeed();
    }

    /**
     * Let go mid-turn and the body finishes turning: Unreal's {@code bMaintainLastInputOrientation}, and doc 21 Phase
     * 3's exit criterion.
     *
     * <p>Without it the body stops at whatever angle it had reached when the key came up, which looks like an animation
     * fault, gets investigated as one, and is an input decision.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void releasingTheStickMidTurnLetsTheBodyFinishTurning(GameTestHelper helper) {
        StudioEntity entity = spawnWithKeys(helper);
        MovementComponent mover = ESEntityRuntime.mover(entity);
        ScriptedProducer keys = ESEntityRuntime.find(entity, ScriptedProducer.class);
        if (mover == null || keys == null) {
            helper.fail("the tree did not build");
            return;
        }
        // face where it is going rather than where it is looking, so this measures the release rule and nothing else;
        // the producer's decision, as it is Unreal's
        keys.orienting(true, true);
        mover.settings().characterMovement().turningRate = 200f; // slow enough that a 180 takes eighteen ticks
        mover.state().yaw = 0f;
        entity.setYRot(0f);
        // a fixed frame to measure "backwards" against: without one, forward/strafe are relative to the body's own
        // facing and the target turns with it
        keys.looking(0f, 0f);

        // ask for "straight backwards", which is a 180 degree turn
        for (int i = 0; i < 2; i++) {
            keys.asking(-1f, 0f, MoveFlags.NONE);
            ESGameTestHelpers.tick(entity);
        }
        float partWayRound = Math.abs(mover.state().yaw);
        assertTrue(
                helper,
                "two ticks in, the turn is under way but not finished, at " + partWayRound,
                partWayRound > 5f && partWayRound < 170f);

        // and now nothing is pressed at all, for long enough to finish
        for (int i = 0; i < 30; i++) {
            keys.asking(0f, 0f, MoveFlags.NONE);
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "the body finished the turn it had started", 180f, Math.abs(mover.state().yaw), 1f);
        helper.succeed();
    }

    /**
     * The player's input component decides the facing, from its own two flags, where Unreal keeps them: on the
     * producer ({@code AMoverExamplesCharacter}'s {@code bOrientRotationToMovement} and
     * {@code bMaintainLastInputOrientation}). They were once settings the mover applied, and every other test of the
     * policy is arithmetic over a builder: this is the one that says the component actually runs it, over what it
     * gathered, and that the answer reaches the body.
     *
     * <p>Driven through {@code externalIntent()}, what another object's script writes into, so it needs neither a
     * client nor a keyboard, and goes through the same drain a key does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void thePlayerInputComponentDecidesTheFacingFromItsOwnFlags(GameTestHelper helper) {
        StudioEntity entity = spawnWithPlayerInput(helper);
        MovementComponent mover = ESEntityRuntime.mover(entity);
        PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
        if (mover == null || input == null) {
            helper.fail("the tree did not build");
            return;
        }
        mover.settings().characterMovement().turningRate = -1f; // snap: one tick is the answer

        input.setOrientRotationToMovement(true);
        input.externalIntent().look(0f, 0f).move(0f, 1f); // strafing left, looking along +Z
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "facing the travel: left of +Z is +X", -90f, mover.state().yaw, 1e-3f);

        input.setOrientRotationToMovement(false);
        input.externalIntent().look(30f, 0f).move(0f, 1f); // the same push, looking elsewhere
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "facing the camera, whatever the push", 30f, mover.state().yaw, 1e-3f);
        helper.succeed();
    }

    /**
     * Interrupted steering forgets the direction it was holding. The memory that makes "Finish Turns" work belongs to
     * the steering that set it; when the steering stops (a tick with no request at all) the next one must not turn the
     * body toward wherever somebody was heading before. It used to be the mover's to forget, on a role change, when the
     * policy lived there.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGapInTheSteeringForgetsTheHeldDirection(GameTestHelper helper) {
        StudioEntity entity = spawnWithPlayerInput(helper);
        MovementComponent mover = ESEntityRuntime.mover(entity);
        PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
        if (mover == null || input == null) {
            helper.fail("the tree did not build");
            return;
        }
        mover.settings().characterMovement().turningRate = 200f; // a 180 takes eighteen ticks
        input.setOrientRotationToMovement(true);
        input.setMaintainLastInputOrientation(true);

        for (int i = 0; i < 2; i++) {
            input.externalIntent().look(0f, 0f).move(-1f, 0f); // straight backwards
            ESGameTestHelpers.tick(entity);
        }
        float partWay = Math.abs(mover.state().yaw);
        assertTrue(helper, "the turn is under way, at " + partWay, partWay > 5f && partWay < 170f);

        ESGameTestHelpers.tick(entity); // nobody steering at all for a tick
        for (int i = 0; i < 30; i++) {
            input.externalIntent().look(0f, 0f); // steering again, asking for nothing
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "the half-finished turn was not resumed", partWay, Math.abs(mover.state().yaw), 1e-3f);

        // and the control, without the gap: the same release does finish the turn
        for (int i = 0; i < 2; i++) {
            input.externalIntent().look(0f, 0f).move(-1f, 0f);
            ESGameTestHelpers.tick(entity);
        }
        for (int i = 0; i < 30; i++) {
            input.externalIntent().look(0f, 0f);
            ESGameTestHelpers.tick(entity);
        }
        assertEq(
                helper,
                "or this proves nothing: an unbroken release finishes",
                180f,
                Math.abs(mover.state().yaw),
                1e-3f);
        helper.succeed();
    }

    /**
     * A script's Orientation Intent beats the component's flags, both ways round: a direction is faced whatever the
     * push, and a zero direction ("deliberately do not turn") holds the body where the flags would have turned it. The
     * second is the one a drain that dropped the zero would lose, because a zero in the request is also what "nobody
     * decided" looks like.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptsOrientToBeatsTheComponentsFlags(GameTestHelper helper) {
        StudioEntity entity = spawnWithPlayerInput(helper);
        MovementComponent mover = ESEntityRuntime.mover(entity);
        PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
        if (mover == null || input == null) {
            helper.fail("the tree did not build");
            return;
        }
        mover.settings().characterMovement().turningRate = -1f;
        input.setOrientRotationToMovement(true);

        input.externalIntent().look(0f, 0f).move(0f, 1f).orientToYaw(135f);
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "the script's facing, not the push's", 135f, mover.state().yaw, 1e-3f);

        input.externalIntent().look(0f, 0f).move(0f, 1f).orientToNothing();
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "and held where it was, though the flag says face the push", 135f, mover.state().yaw, 1e-3f);
        helper.succeed();
    }

    /**
     * A subclass the way {@code PlayerInputComponent}'s javadoc says to write one: its own id, and one rule of its own,
     * always facing the camera whatever the inherited flag says.
     */
    public static final class FacesTheCamera extends PlayerInputComponent {
        public static final String TYPE = "estest_faces_camera";

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        protected void produceOrientation(MoveIntentBuilder out) {
            out.orientToYaw(out.yaw());
        }
    }

    /**
     * A Java subclass of the player's input component is a component like the base: registered through
     * {@code declare}, it drives the body by its own rule, and it is still itself after a save, the half a subclass
     * that inherited the base's {@code type()} would lose without a word.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlayerInputSubclassDrivesTheBodyAndSurvivesASave(GameTestHelper helper) {
        ESComponents.register(PlayerInputComponent.declare(FacesTheCamera.TYPE, FacesTheCamera::new));
        StudioEntity entity = spawn(helper);
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new FacesTheCamera());
            return root;
        });
        MovementComponent mover = ESEntityRuntime.mover(entity);
        FacesTheCamera input = ESEntityRuntime.find(entity, FacesTheCamera.class);
        if (mover == null || input == null) {
            helper.fail("the tree did not build");
            return;
        }
        mover.settings().characterMovement().turningRate = -1f;
        input.setOrientRotationToMovement(true); // which the base would obey: 60 - 90 = -30

        input.externalIntent().look(60f, 0f).move(0f, 1f);
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "the subclass's rule, not the flag's", 60f, mover.state().yaw, 1e-3f);

        ESObject saved = new ESObject("Saved");
        saved.addComponent(new FacesTheCamera());
        ESObject reloaded = ESObject.deserialize(saved.serialize());
        assertTrue(
                helper,
                "and it comes back as itself, not as the base component",
                reloaded.getComponent(FacesTheCamera.class) != null);
        helper.succeed();
    }

    /**
     * A server's pending input is its last (doc 94 §12, review item 1): it has no frames, so what it is asked arrives
     * with each tick's request. Once it answered nothing — the copy simulating the body read the frames a server never
     * has. Whether a script listens, and even with a frame of handlers run on it, which nothing in a game does. The
     * client's side, the frame's keys before any tick takes them, is {@code es_mp_pending_input} and
     * {@code es_dodge_example}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theServersPendingInputIsItsLast(GameTestHelper helper) {
        StudioEntity entity = spawnWithPlayerInput(helper);
        MovementComponent mover = ESEntityRuntime.mover(entity);
        PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
        if (mover == null || input == null) {
            helper.fail("the tree did not build");
            return;
        }
        assertTrue(helper, "set up: the server's copy is the one simulating it", input.steeredHere());
        float yaw = input.controlYaw();
        input.externalIntent().move(1f, 0f);
        ESGameTestHelpers.tick(entity);
        assertPush(
                helper, "set up: the last is what the tick was asked", push(1f, 0f, yaw), mover.getLastInputVector());
        assertPush(
                helper, "⭐ no script listening: pending is the last", push(1f, 0f, yaw), mover.getPendingInputVector());

        try (Subscription handler = PlayerInputComponent.ON_INPUT_ACTION.listen(
                input, in -> in.intent().move(0f, 1f))) {
            input.externalIntent().move(1f, 0f);
            ESGameTestHelpers.tick(entity);
            assertPush(
                    helper,
                    "⭐ a script listening, whose frames a server never runs: pending is the last",
                    push(1f, 0f, yaw),
                    mover.getPendingInputVector());
            PlayerInputComponent.handleKeysFirst(entity, body -> 0.05);
            assertPush(
                    helper,
                    "⭐ and still with a frame of them run here",
                    push(1f, 0f, yaw),
                    mover.getPendingInputVector());
            assertPush(
                    helper,
                    "and the script node reads the same",
                    push(1f, 0f, yaw),
                    ActorLibrary.getPendingMovementInputVector(entity));
        }
        helper.succeed();
    }

    /**
     * The frame's handlers run ahead of its presses once ({@link PlayerInputComponent#handleKeysFirst}), and the frame
     * pass runs them no second time; a frame the pass skipped costs the next one nothing. A component the frame pass
     * would not run (its frame switched off, or itself) runs none ahead of it either, and one added later is found.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theKeysAreHandledFirstOnceAFrame(GameTestHelper helper) {
        StudioEntity entity = spawnWithPlayerInput(helper);
        PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
        if (input == null) {
            helper.fail("the tree did not build");
            return;
        }
        int[] runs = {0};
        int[] laterRuns = {0};
        PlayerInputComponent later = new PlayerInputComponent();
        try (Subscription handler = PlayerInputComponent.ON_INPUT_ACTION.listen(input, in -> runs[0]++);
                Subscription laterHandler = PlayerInputComponent.ON_INPUT_ACTION.listen(later, in -> laterRuns[0]++)) {
            PlayerInputComponent.handleKeysFirst(entity, body -> 0.05);
            input.updateFrame(0.05f);
            assertEq(helper, "the frame's handlers ran, and not again in the frame pass", 1, runs[0]);

            PlayerInputComponent.handleKeysFirst(entity, body -> 0.05); // a frame whose pass skipped the tree
            PlayerInputComponent.handleKeysFirst(entity, body -> 0.05);
            assertEq(helper, "⭐ a frame its pass skipped costs the next one nothing", 3, runs[0]);
            input.updateFrame(0.05f);
            assertEq(helper, "and that one's pass runs them no second time", 3, runs[0]);

            input.setFrameEnabled(false);
            PlayerInputComponent.handleKeysFirst(entity, body -> 0.05);
            assertEq(helper, "⭐ its frame switched off, none ahead of the pass either", 3, runs[0]);
            input.setFrameEnabled(true);
            input.setEnabled(false);
            PlayerInputComponent.handleKeysFirst(entity, body -> 0.05);
            assertEq(helper, "⭐ nor switched off itself", 3, runs[0]);
            input.setEnabled(true);
            PlayerInputComponent.handleKeysFirst(entity, body -> 0.05);
            assertEq(helper, "and on again, they run", 4, runs[0]);

            ESObject part = new ESObject("Later");
            part.addComponent(later);
            input.owner().addChild(part);
            PlayerInputComponent.handleKeysFirst(entity, body -> 0.05);
            assertEq(helper, "⭐ one added to the tree is found", 1, laterRuns[0]);
            assertEq(helper, "beside the first", 5, runs[0]);
        }
        helper.succeed();
    }

    /** A forward and left push at {@code yaw}, in the world, as the mover reads one. */
    private static Vector3f push(float forward, float left, float yaw) {
        CharacterIntentBlock block = new CharacterIntentBlock();
        block.forward = forward;
        block.strafe = left;
        block.yaw = yaw;
        return block.worldPush(new Vector3f());
    }

    private static void assertPush(GameTestHelper helper, String label, Vector3f expected, Vector3f actual) {
        assertTrue(helper, label + ": " + expected + " expected, " + actual, expected.distance(actual) < 1e-4f);
    }

    /** A body with a mover and the real player input component, and nothing else. */
    private static StudioEntity spawnWithPlayerInput(GameTestHelper helper) {
        StudioEntity entity = spawn(helper);
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new PlayerInputComponent());
            return root;
        });
        return entity;
    }

    /**
     * A predicting copy is ticked by the tree like every other, and records what it ran.
     *
     * <p>The rule that replaced {@code ticksItself}. What makes it safe is that the gather happens inside the same
     * tick, so there is no second clock to disagree with; what proves it is that the backend's history advances by
     * exactly one frame per tick.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPredictingMoverIsTickedByItsTreeExactlyOnce(GameTestHelper helper) {
        StudioEntity entity = spawnWithKeys(helper);
        MovementComponent mover = ESEntityRuntime.mover(entity);
        ScriptedProducer keys = ESEntityRuntime.find(entity, ScriptedProducer.class);
        if (mover == null || keys == null) {
            helper.fail("the tree did not build");
            return;
        }
        ReplayBackend replay = new ReplayBackend();
        mover.setRole(MovementRole.AUTONOMOUS);
        mover.setBackend(replay);

        for (int i = 0; i < 5; i++) {
            keys.asking(1f, 0f, MoveFlags.NONE);
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "one recorded frame per tick", 5, replay.recorded());
        assertEq(helper, "numbered from zero, without gaps", 4, replay.latestTick());
        assertTrue(helper, "and it actually moved, got " + mover.horizontalSpeed(), mover.horizontalSpeed() > 1f);
        helper.succeed();
    }

    /**
     * A block a producer wrote arrives at the solver: the half of the extension point that had no reader at all.
     *
     * <p>The write half is covered several times over: {@code MoveIntentTest} takes a third-party block through the
     * schema and back, and the prone demo takes a registered flag from a key to a movement mode. What nothing
     * exercised is the last hop, {@code MoveIntent.applyTo} → {@code MovementComponent.receiveIntentBlocks} →
     * {@code MoveInput.copyIntentBlocksFrom} → {@code MoveInput.intentBlock}. Both {@code MoveInput} methods once had
     * no caller in production or test: the blocks were copied into an array every tick and nothing looked at one.
     *
     * <p>{@code copyIntentBlocksFrom} grows an array, indexes by a registration-order slot and creates missing entries;
     * each is a place to be off by one, and the failure is a mode reading somebody else's block, the fault the
     * bootstrap registries exist to prevent, arriving through a different door.
     *
     * <p>Written as a third party throughout: the block is declared in this file, the producer writes it through
     * {@link MoveIntentBuilder#block}, and the assertion reads it through the type. Nothing in {@code core} knows it
     * exists.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlockAProducerWroteReachesTheSolver(GameTestHelper helper) {
        StudioEntity entity = spawnWithKeys(helper);
        MovementComponent mover = ESEntityRuntime.mover(entity);
        ScriptedProducer keys = ESEntityRuntime.find(entity, ScriptedProducer.class);
        if (mover == null || keys == null) {
            helper.fail("the tree did not build");
            return;
        }

        // Asserted before anything asks, so the assertion below cannot pass because the block was there all along.
        // This is also the only statement that "carries nothing" is expressible.
        ESGameTestHelpers.tick(entity);
        assertTrue(
                helper,
                "nothing asked for it, so the request carries none",
                mover.consumedInput().peekIntentBlock(ParryIntentBlock.TYPE) == null);
        assertEq(
                helper,
                "and reading it anyway answers the block's defaults rather than throwing",
                0f,
                mover.consumedInput().intentBlock(ParryIntentBlock.TYPE).charge,
                0f);

        keys.parrying(true, 0.75f);
        ESGameTestHelpers.tick(entity);

        ParryIntentBlock arrived = mover.consumedInput().peekIntentBlock(ParryIntentBlock.TYPE);
        if (arrived == null) {
            helper.fail("the block a producer wrote never reached the solver's input");
            return;
        }
        assertTrue(helper, "and it is the one that was asked for", arrived.held);
        assertEq(helper, "with the value it was asked for", 0.75f, arrived.charge, 1e-5f);
        helper.succeed();
    }

    /**
     * …and stops arriving the moment nobody asks, the harder half.
     *
     * <p>A request is the complete statement of what was wanted that tick, so a block left standing from the previous
     * one is a button pressed once and held for ever. It would show up only on the machine that saw the press, the
     * driving client, so what a player reports is "the server keeps yanking me back", while the mover behaves perfectly
     * on both ends according to two different requests.
     *
     * <p>{@code copyIntentBlocksFrom} nulls a slot the request does not carry for exactly this; this test is what runs
     * that line against an assertion.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlockStopsArrivingWhenTheProducerStopsAskingForIt(GameTestHelper helper) {
        StudioEntity entity = spawnWithKeys(helper);
        MovementComponent mover = ESEntityRuntime.mover(entity);
        ScriptedProducer keys = ESEntityRuntime.find(entity, ScriptedProducer.class);
        if (mover == null || keys == null) {
            helper.fail("the tree did not build");
            return;
        }

        keys.parrying(true, 1f);
        ESGameTestHelpers.tick(entity);
        assertTrue(
                helper,
                "it was asked for to begin with, or the release proves nothing",
                mover.consumedInput().peekIntentBlock(ParryIntentBlock.TYPE) != null);

        // The producer keeps producing, it just stops writing this block. "Nobody is steering" is a different branch
        // (gatherAndApply skips an untouched builder), and taking it here would pass for the wrong reason.
        keys.parrying(false, 0f).asking(1f, 0f, MoveFlags.NONE);
        ESGameTestHelpers.tick(entity);

        assertTrue(
                helper,
                "and the block is gone, not held over from the tick before",
                mover.consumedInput().peekIntentBlock(ParryIntentBlock.TYPE) == null);
        assertTrue(
                helper,
                "while the producer is demonstrably still steering",
                mover.consumedInput().intent.length() > 0.1f);
        helper.succeed();
    }

    private static StudioEntity spawn(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        return helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
    }

    /**
     * An entity whose prefab carries a mover and a producer a test can dictate to.
     *
     * <p>Not a {@code PlayerInputComponent} with numbers poked into it (that stopped being possible when the component
     * became "run a script over whatever actions are bound"): none of these tests is about a keyboard. They are about
     * the pull, that it happens inside the mover's own tick, in tree order, exactly once, and a scripted producer says
     * that without a client.
     *
     * <p>The keyboard's own path is covered where it can be: {@code ClientKeys.hold} drives the whole chain from a key
     * downwards in the {@code es_player} scenario.
     */
    private static StudioEntity spawnWithKeys(GameTestHelper helper) {
        StudioEntity entity = spawn(helper);
        registerTestTypes();
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new ScriptedProducer().named("keys"));
            return root;
        });
        return entity;
    }
}
