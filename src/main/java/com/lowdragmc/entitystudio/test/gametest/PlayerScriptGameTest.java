package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.*;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.*;
import com.lowdragmc.entitystudio.runtime.input.*;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.*;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * A graph an author drew turning key presses into a movement request.
 *
 * <p>End to end, deliberately not a test of any one class: a script built as the editor would, hung on a
 * {@link PlayerInputComponent}, fed scripted action states, judged by whether the body moved. Everything between —
 * event node, readers, writers, builder, request, wire shape, solver — is only visible through that.
 *
 * <p>No keyboard: keys cannot exist on a server, so the test installs an {@link ActionSource} (the seam the client
 * fills in) and dictates what each action is worth. Not covered: a real key reaching a real action — that needs
 * {@code ClientKeys.hold} and lives in the UI scenarios.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PlayerScriptGameTest {

    private static final ResourceLocation PREFAB = ResourceLocation.fromNamespaceAndPath("estest", "scripted_player");
    private static final String MOUNT = "body";

    private static final String MOVE = "estest:move";
    private static final String JUMP = "estest:jump";
    private static final String PRONE = "estest:prone";

    private PlayerScriptGameTest() {}

    // ---- the scripted action source ----

    /** What each action is worth, dictated by a test rather than read from a keyboard. */
    private static final Map<String, ActionInstance> STATES = new HashMap<>();

    private static ActionInstance say(String actionId, InputValue value, boolean triggered) {
        ActionInstance instance = new ActionInstance();
        // through the evaluator a real action goes through, not a hand-filled struct that could disagree with it
        var def = new InputActionDef().valueType(value.type());
        var runtime = new ActionRuntime(def);
        var context = new ScriptedContext();
        runtime.beginEvaluation();
        if (triggered) {
            runtime.feed(context, List.of(), List.of(), value, 0.05f);
        }
        runtime.endEvaluation(context, 0.05f);
        STATES.put(actionId, runtime.instance());
        return runtime.instance();
    }

    /**
     * Drives one action across several ticks, so a test can reach an event that only exists as a transition:
     * {@code Completed} and {@code Canceled} happen on the tick a held action stops being held. The runtime is kept
     * between ticks and fed (or not) as the real one is, so the events come from the same state machine rather than
     * being hand-written into an instance.
     */
    private static final class Driver {
        private final ActionRuntime runtime;
        private final ScriptedContext context = new ScriptedContext();

        Driver(String actionId, InputValueType type) {
            runtime = new ActionRuntime(new InputActionDef().valueType(type));
            STATES.put(actionId, runtime.instance());
        }

        /**
         * One frame with the value held, or released when {@code value} is null. Handlers run on the frame an action does
         * something and {@code PlayerInputComponent} accumulates what reaches the simulation, so several frames inside
         * one simulation tick are several calls before {@code produceInput}.
         */
        void frame(@Nullable InputValue value, float deltaSeconds) {
            runtime.beginEvaluation();
            if (value != null) {
                runtime.feed(context, List.of(), List.of(), value, deltaSeconds);
            }
            runtime.endEvaluation(context, deltaSeconds);
        }

        /** A frame a simulation tick long, for a test that does not care how many frames there were. */
        void frame(@Nullable InputValue value) {
            frame(value, 0.05f);
        }
    }

    private record ScriptedContext() implements TriggerContext {
        @Override
        public TriggerState stateOf(String actionId) {
            return TriggerState.NONE;
        }

        @Override
        public float now() {
            return 0f;
        }

        @Override
        public int presses() {
            return 0;
        }

        @Override
        public int releases() {
            return 0;
        }
    }

    /**
     * Which perspective the scripted machine is looking through. A server has no camera, so production answers
     * {@link ViewPerspective#NONE} here; the node reads only the installed {@link ActionSource}, so dictating it
     * exercises the path a client fills in, as {@link #STATES} does for keys.
     */
    private static ViewPerspective perspective = ViewPerspective.NONE;

    private static void installSource() {
        ActionSource.Holder.install(new ActionSource() {

            @Override
            public ActionInstance state(String actionId) {
                return STATES.getOrDefault(actionId, ActionSource.SILENT);
            }

            @Override
            public ViewPerspective perspective() {
                return perspective;
            }
        });
    }

    /** Global state: every test that installs one has to take it away again. */
    private static void uninstallSource() {
        ActionSource.Holder.install(null);
        STATES.clear();
        perspective = ViewPerspective.NONE;
    }

    // ---- the script ----

    /**
     * The graph an author would draw: one event node per action, each wired to what that action means.
     *
     * <pre>
     *   [Move]  Triggered ─▶ Set Character Input (Move ← value)
     *   [Jump]  Triggered ─▶ Set Character Input (Jump)
     *   [Prone] Triggered ─▶ Set Character Input (Prone)
     * </pre>
     *
     * <p>No entry node, no Control Rotation and no release handlers, and that their absence works is most of what this
     * proves: the look is stated by the component every tick, and the request is rebuilt from nothing every tick, so not
     * firing is asking for nothing.
     */
    private static CompoundTag buildScript() {
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;

        NodeModel moveEvent = event(model, MOVE, 0);
        NodeModel setMove = GraphAuthoring.addMovementInput(model, new Vector2f(320, 0), CharacterIntentBlock.MOVE);
        GraphAuthoring.wire(model, moveEvent, "triggered", setMove, "trigger");
        GraphAuthoring.wire(
                model, moveEvent, "value", setMove, EsInputNodes.SetMovementInput.pinId(CharacterIntentBlock.MOVE));

        NodeModel jumpEvent = event(model, JUMP, 200);
        NodeModel setJump = GraphAuthoring.addMovementInput(model, new Vector2f(320, 200), CharacterIntentBlock.JUMP);
        GraphAuthoring.wire(model, jumpEvent, "triggered", setJump, "trigger");

        NodeModel proneEvent = event(model, PRONE, 400);
        NodeModel setProne = GraphAuthoring.addMovementInput(model, new Vector2f(320, 400), CharacterIntentBlock.PRONE);
        GraphAuthoring.wire(model, proneEvent, "triggered", setProne, "trigger");

        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * One action, two behaviours, chosen by the perspective:
     *
     * <pre>
     *   [Move] Triggered ─▶ Switch On View Perspective([Move].perspective)   // the EVENT node's pin
     *                          Third Person Back  ─┬▶ Set Character Input (Move ← value)
     *                          Third Person Front ─┘
     *                          First Person        ─▶ Switch On View Perspective(unwired)
     *                                                    First Person ─▶ Set Character Input (Jump)
     * </pre>
     *
     * <p>The shape for "the left button is my light attack behind the shoulder, and vanilla's inside the head". Asserted
     * as behaviour, not a pin value: a pin read but reaching no branch reads the same on a graph that ignores it.
     *
     * <p>One switch fed by the event's pin and one reading the machine itself, deliberately: the perspective is
     * published on the input event and by an unwired switch or the {@code View Perspective} reader (for a Tick, or a
     * second question inside one handler). Both read one measurement through one method; this says both are wired to it.
     */
    private static CompoundTag perspectiveScript() {
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;

        NodeModel moveEvent = event(model, MOVE, 0);

        // the event's own pin, which is the one an author reaches for
        NodeModel byEvent =
                GraphAuthoring.addNode(model, EsInputNodes.SwitchOnViewPerspective.class, new Vector2f(320, 0));
        GraphAuthoring.wire(model, moveEvent, "triggered", byEvent, "trigger");
        GraphAuthoring.wire(model, moveEvent, "perspective", byEvent, "perspective");
        NodeModel setMove = GraphAuthoring.addMovementInput(model, new Vector2f(640, 0), CharacterIntentBlock.MOVE);
        // both detached views into the same statement, which is how "third person" is said with a switch; the mirror
        // view counting as third person is the case that would otherwise be quietly dropped
        GraphAuthoring.wire(model, byEvent, "thirdPersonBack", setMove, "trigger");
        GraphAuthoring.wire(model, byEvent, "thirdPersonFront", setMove, "trigger");
        GraphAuthoring.wire(
                model, moveEvent, "value", setMove, EsInputNodes.SetMovementInput.pinId(CharacterIntentBlock.MOVE));

        // and a second switch with its pin UNWIRED, which reads the machine's own perspective: the two
        // publishers have to agree, and this is where that is asserted
        NodeModel byReader =
                GraphAuthoring.addNode(model, EsInputNodes.SwitchOnViewPerspective.class, new Vector2f(320, 400));
        GraphAuthoring.wire(model, byEvent, "firstPerson", byReader, "trigger");
        NodeModel setJump = GraphAuthoring.addMovementInput(model, new Vector2f(640, 400), CharacterIntentBlock.JUMP);
        GraphAuthoring.wire(model, byReader, "firstPerson", setJump, "trigger");

        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static NodeModel event(CustomGraphModelImpl model, String action, float y) {
        NodeModel node = GraphAuthoring.addNode(model, EsInputNodes.InputActionEvent.class, new Vector2f(0, y));
        GraphAuthoring.setOption(node, "action", action);
        return node;
    }

    // ---- tests ----

    /**
     * The whole chain is connected: an action worth (1, 0) becomes a body walking forward, through a graph, in one tick.
     * No link reports its own failure — an entry that never runs, a reader answering zero, a writer reaching a builder
     * nobody reads, a request gathered and not applied all look like a character standing still.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptTurnsAnActionIntoMovement(GameTestHelper helper) {
        installSource();
        try {
            // nothing asked for while the tree is built: the build runs a tick, and an action set beforehand would move
            // the body before the "standing still" assertion that gives the next one its meaning
            StudioEntity entity = scripted(helper);
            MovementComponent mover = ESEntityRuntime.mover(entity);
            if (mover == null) {
                helper.fail("the tree did not build");
                return;
            }
            assertEq(helper, "standing still to begin with", 0f, mover.horizontalSpeed(), 1e-4f);

            say(MOVE, InputValue.of(1f, 0f), true);
            ESGameTestHelpers.frameThenTick(entity);
            assertTrue(
                    helper,
                    "one tick after the action was worth something it is moving, got " + mover.horizontalSpeed(),
                    mover.horizontalSpeed() > 0.5f);
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /** Nothing pressed, nothing asked for — and the body does not drift. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptWithNothingPressedAsksForNothing(GameTestHelper helper) {
        installSource();
        try {
            StudioEntity entity = scripted(helper);
            MovementComponent mover = ESEntityRuntime.mover(entity);
            if (mover == null) {
                helper.fail("the tree did not build");
                return;
            }
            for (int i = 0; i < 5; i++) {
                ESGameTestHelpers.frameThenTick(entity);
            }
            assertEq(helper, "no action means no movement", 0f, mover.horizontalSpeed(), 1e-3f);
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * A button a script ticks reaches the solver — Prone, once claimed by name from a pool of spare bits, now a field
     * of the character block like Jump.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTickedFieldReachesTheSolver(GameTestHelper helper) {
        installSource();
        try {
            say(PRONE, InputValue.of(true), true);
            StudioEntity entity = scripted(helper);
            MovementComponent mover = ESEntityRuntime.mover(entity);
            if (mover == null) {
                helper.fail("the tree did not build");
                return;
            }
            ESGameTestHelpers.frameThenTick(entity);
            assertTrue(
                    helper,
                    "the request carries it, flags=" + Integer.toBinaryString(mover.consumedInput().flags),
                    MoveFlags.has(mover.consumedInput().flags, MoveFlags.PRONE));
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    // ---- a block another feature declares ----

    /**
     * What a third party's input block looks like: its own buttons and values, declared as fields — Unreal's
     * {@code FMoverExampleAbilityInputs}. Nothing in the mod knows it, which is the point.
     */
    public static final class DashInputs implements MoveIntentBlock {
        static final ESStateSchema<DashInputs> SCHEMA = ESStateSchema.<DashInputs>builder()
                .bool("dash", ESStateField.NET, b -> b.dash, (b, v) -> b.dash = v)
                .vec3f("aim", ESStateField.NET, b -> b.aim)
                .build();
        static final MoveIntentBlockType<DashInputs> TYPE =
                MoveIntentBlocks.register("estest:dash", DashInputs::new, SCHEMA);
        static final MoveInputField DASH = MoveInputField.button(TYPE, "dash", b -> b.dash, (b, v) -> b.dash = v);
        static final MoveInputField AIM = MoveInputField.value(
                TYPE,
                "aim",
                MoveInputField.ValueType.VECTOR3,
                new Vector3f(),
                b -> new Vector3f(b.aim),
                (b, v) -> b.aim.set(v));

        boolean dash;
        final Vector3f aim = new Vector3f();

        @Override
        public void copyFrom(MoveIntentBlock other) {
            DashInputs source = (DashInputs) other;
            dash = source.dash;
            aim.set(source.aim);
        }

        @Override
        public boolean matches(MoveIntentBlock other) {
            DashInputs source = (DashInputs) other;
            return dash == source.dash && aim.equals(source.aim);
        }

        @Override
        public void reset() {
            dash = false;
            aim.zero();
        }
    }

    /**
     * A block another feature declared goes from a script to the solver, with no node written for it and nothing in the
     * mod knowing its name — Unreal's {@code Add Data To Collection} with a project's own struct. Each field under its
     * own rule: a tap over before the tick is taken still presses the button (every frame's), while the value is the
     * last frame's, which once the key is up said nothing.
     *
     * <p>Guards the hand-copy this replaced: the frame cache reached the request by one hand-written line per character
     * field, so a block a script wrote never left the cache.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlockAnotherFeatureDeclaredReachesTheSolver(GameTestHelper helper) {
        installSource();
        try {
            DashInputs.TYPE.id(); // registered by now, before the script names it
            say(JUMP, InputValue.of(true), true);
            StudioEntity entity = scripted(helper, dashScript());
            MovementComponent mover = ESEntityRuntime.mover(entity);
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            if (mover == null || input == null) {
                helper.fail("the tree did not build");
                return;
            }
            ESGameTestHelpers.frameThenTick(entity);
            DashInputs arrived = mover.consumedInput().peekIntentBlock(DashInputs.TYPE);
            assertTrue(helper, "the request carries the block", arrived != null);
            assertTrue(helper, "its button", arrived.dash);
            assertTrue(helper, "and its value, got " + arrived.aim, arrived.aim.distance(1f, 2f, 3f) < 1e-5f);

            // a tap inside one tick: down, then up, before anything takes the request
            Driver driver = new Driver(JUMP, InputValueType.BOOL);
            float frame = 1f / 240f;
            driver.frame(InputValue.of(true), frame);
            input.updateFrame(frame);
            driver.frame(null, frame);
            input.updateFrame(frame);
            DashInputs tapped = taken(input).build(0).peek(DashInputs.TYPE);
            assertTrue(
                    helper,
                    "the tapped button still arrives — a button is every frame's",
                    tapped != null && tapped.dash);
            assertTrue(
                    helper,
                    "and the value is the last frame's, which said nothing, got " + tapped.aim,
                    tapped.aim.lengthSquared() == 0f);
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /** {@code [Jump] Triggered ─▶ Set Dash Inputs (Dash, Aim = (1, 2, 3))}. */
    private static CompoundTag dashScript() {
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;
        NodeModel jumpEvent = event(model, JUMP, 0);
        NodeModel set = GraphAuthoring.addMovementInput(model, new Vector2f(320, 0), DashInputs.DASH, DashInputs.AIM);
        GraphAuthoring.setInputConstant(
                set, EsInputNodes.SetMovementInput.pinId(DashInputs.AIM), new Vector3f(1f, 2f, 3f));
        GraphAuthoring.wire(model, jumpEvent, "triggered", set, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * An action that did not fire does not run its handler, asserted through the real component on a real entity — the
     * claim the event redesign was made for, at the layer that turns "what fired" into "what runs".
     *
     * <p>What enforces it is the event node, not the host's filter: deleting the filter and running every entry leaves
     * every assertion here green, because {@code InputActionEvent} flows no exec pin for an action that did not fire. The
     * filter only saves walking the entries. So a handler running when it should not is a bug in the node's dispatch,
     * not in the host's list.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anActionThatDidNotFireDoesNotRunItsHandler(GameTestHelper helper) {
        installSource();
        try {
            StudioEntity entity = scripted(helper);
            MovementComponent mover = ESEntityRuntime.mover(entity);
            if (mover == null) {
                helper.fail("the tree did not build");
                return;
            }
            int proneBit = MoveFlags.PRONE;

            // only Move is firing; Prone's handler would set a flag if it ran
            say(MOVE, InputValue.of(1f, 0f), true);
            ESGameTestHelpers.frameThenTick(entity);
            int flags = mover.consumedInput().flags;
            assertTrue(
                    helper,
                    "the request carries what did fire, flags=" + Integer.toBinaryString(flags),
                    mover.consumedInput().intent.length() > 0.5f);
            assertTrue(
                    helper,
                    "and nothing from the handler that did not, flags=" + Integer.toBinaryString(flags),
                    !MoveFlags.has(flags, proneBit));
            assertTrue(helper, "nor from that one", !MoveFlags.has(flags, MoveFlags.JUMP));

            // and the same graph carries it once that action fires, so the assertion above is about the handler not
            // running rather than prone being unreachable
            say(PRONE, InputValue.of(true), true);
            ESGameTestHelpers.frameThenTick(entity);
            assertTrue(
                    helper,
                    "and it arrives when its own action fires",
                    MoveFlags.has(mover.consumedInput().flags, proneBit));
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * The request that goes on the wire carries what the script asked for. Separate from the movement assertion because
     * they fail differently: a body can move because something else pushed it, and a request can be built and never
     * applied.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theScriptedRequestIsWhatGetsRecorded(GameTestHelper helper) {
        installSource();
        try {
            say(MOVE, InputValue.of(0.5f, 0f), true);
            say(JUMP, InputValue.of(true), true);
            StudioEntity entity = scripted(helper);
            MovementComponent mover = ESEntityRuntime.mover(entity);
            if (mover == null) {
                helper.fail("the tree did not build");
                return;
            }
            ESGameTestHelpers.frameThenTick(entity);

            assertTrue(helper, "jump is held", MoveFlags.has(mover.consumedInput().flags, MoveFlags.JUMP));
            assertTrue(
                    helper,
                    "and somebody is looking, which is what makes the leash apply",
                    mover.consumedInput().hasLook());
            assertTrue(
                    helper,
                    "and the push is half a stick, got "
                            + mover.consumedInput().intent.length(),
                    mover.consumedInput().intent.length() > 0.4f
                            && mover.consumedInput().intent.length() < 0.6f);
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * The graph alone, with no entity and no tree, so a failure here is about the graph and one above about the wiring.
     * Also the only place entry selection is visible on its own: the runner is handed the Move event only, and one that
     * ran everything regardless would set the jump flag too.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theScriptItselfWritesIntoARequest(GameTestHelper helper) {
        installSource();
        try {
            say(MOVE, InputValue.of(1f, 0f), true);
            say(JUMP, InputValue.of(true), true);
            var graph = new EsScriptGraph();
            graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), buildScript());
            var runner = EsScriptRunner.of(buildScript());
            if (runner == null) {
                helper.fail("the script did not deserialise into anything runnable");
                return;
            }
            var entries = runner.graph().entriesOf(EsInputNodes.InputActionEvent.class);
            assertEq(helper, "one entry per action in the graph", 3, entries.size());

            var builder = new MoveIntentBuilder();
            builder.reset(0f, 0f);
            var host = new StubHost(builder);

            // only the Move entry, though Jump is firing too: the host decides which entries are live
            runner.execute(host, 0.05f, entries.subList(0, 1));
            assertTrue(helper, "the runner did not throw", !runner.hasFailed());
            assertTrue(helper, "something wrote into the request", builder.touched());
            assertEq(helper, "and it was the move value", 1f, builder.forward(), 1e-4f);
            assertTrue(
                    helper,
                    "and nothing else ran: JUMP was firing and was not asked for",
                    !MoveFlags.has(builder.flags(), MoveFlags.JUMP));
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * Nothing pressed runs nothing at all: with no action firing there are no live entries, so the graph is not walked
     * (the shape this replaced ran every node twenty times a second to find that out). A runner that fell back to "run
     * everything" when handed an empty entry list would set all three.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void nothingPressedRunsNothing(GameTestHelper helper) {
        installSource();
        try {
            say(MOVE, InputValue.of(1f, 0f), true);
            say(JUMP, InputValue.of(true), true);
            var runner = EsScriptRunner.of(buildScript());
            if (runner == null) {
                helper.fail("the script did not deserialise into anything runnable");
                return;
            }
            var builder = new MoveIntentBuilder();
            builder.reset(0f, 0f);
            runner.execute(new StubHost(builder), 0.05f, List.of());

            assertTrue(helper, "no entry was live, so nothing wrote into the request", !builder.touched());
            assertEq(helper, "and the push is nothing", 0f, builder.forward(), 0f);
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /** A host with nothing behind it but the builder under test. */
    private record StubHost(MoveIntentBuilder builder) implements ScriptInputHost {
        @Override
        public ActionInstance action(String actionId) {
            return ActionSource.Holder.get().state(actionId);
        }

        @Override
        public MoveIntentBuilder intent() {
            return builder;
        }

        @Override
        public float controlYaw() {
            return 0f;
        }

        @Override
        public float controlPitch() {
            return 0f;
        }
    }

    /**
     * A frame handler turns the view, and accumulates before it does — as Unreal's {@code AddYawInput} adds into
     * {@code RotationInput} and {@code UpdateRotation} spends the total once, so two asks compose instead of the last
     * one winning.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFrameHandlerTurnsTheView(GameTestHelper helper) {
        installSource();
        try {
            StudioEntity entity = turning(helper);
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            if (input == null) {
                helper.fail("the tree did not build a player input component");
                return;
            }
            say(JUMP, InputValue.of(true), true);
            float before = entity.getYRot();

            input.updateFrame(1f / 240f);
            assertEq(
                    helper,
                    "the two asks in one frame composed rather than the last one winning",
                    TURN_BY * 2f * 0.15f,
                    entity.getYRot() - before,
                    1e-3f);

            input.updateFrame(1f / 240f);
            assertEq(
                    helper,
                    "and the accumulator is spent and reset, so a second frame adds the "
                            + "same again rather than twice as much",
                    TURN_BY * 4f * 0.15f,
                    entity.getYRot() - before,
                    1e-3f);
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * A camera component's pitch limits reach the turn. {@code CameraLagTest} proves the arithmetic; this proves anything
     * calls it — the wiring is one line in {@code ControllerComponent.turn}, and a version without it passes every
     * arithmetic test. Asked far past the limit, twice, so "clamped" is told apart from "went a bit less far".
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCamerasPitchLimitStopsTheTurn(GameTestHelper helper) {
        installSource();
        try {
            StudioEntity entity = scripted(helper, pitchScript());
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            var camera = ESEntityRuntime.find(entity, CameraComponent.class);
            if (input == null || camera == null) {
                helper.fail("the tree did not build both components");
                return;
            }
            camera.pitchMax = 30f;
            entity.setXRot(0f);
            say(JUMP, InputValue.of(true), true);

            input.updateFrame(1f / 240f);
            assertEq(
                    helper,
                    "the first frame stops at the limit rather than at what was asked",
                    30f,
                    entity.getXRot(),
                    1e-2f);

            input.updateFrame(1f / 240f);
            assertEq(helper, "and asking again does not push past it", 30f, entity.getXRot(), 1e-2f);
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * Add Control Rotation outside an input handler turns at once — an ability, a Tick, a custom event: the
     * frame it ran on is not one the controller's input is collecting, so nothing would spend a turn left for the end
     * of it. Inside a handler it is spent at the end of the frame ({@link #aFrameHandlerTurnsTheView}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTurnAskedOutsideAnInputHandlerIsMadeAtOnce(GameTestHelper helper) {
        installSource();
        try {
            StudioEntity entity = scripted(helper, eventTurnScript());
            var script = ESEntityRuntime.find(entity, ScriptComponent.class);
            if (script == null) {
                helper.fail("the tree did not build its script");
                return;
            }
            float before = entity.getYRot();
            assertTrue(helper, "the event ran", script.callCustomScriptEvent("turn"));
            assertEq(
                    helper,
                    "⭐ turned before the call returned, by vanilla's 0.15 a unit",
                    before + TURN_BY * 0.15f,
                    entity.getYRot(),
                    1e-3f);
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /** {@code Custom Script Event(turn) → Add Control Rotation(TURN_BY, 0)}. */
    private static CompoundTag eventTurnScript() {
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;
        NodeModel event = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 0));
        GraphAuthoring.setOption(event, "name", "turn");
        NodeModel turn = GraphAuthoring.addFunction(
                model, ControllerComponent.class, "addControlRotation", new Vector2f(320, 0));
        GraphAuthoring.setInputConstant(turn, "look", new Vector2f(TURN_BY, 0f));
        GraphAuthoring.wire(model, event, "next", turn, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * A handler reads how long another action has been going and firing — Get Action Elapsed / Triggered
     * Seconds, the Input Action event's own two pins for an action other than its own: Move's handler reads Jump's.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHandlerReadsHowLongAnotherActionHasBeenHeld(GameTestHelper helper) {
        installSource();
        try {
            StudioEntity entity = scripted(helper, heldForScript());
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            var script = ESEntityRuntime.find(entity, ScriptComponent.class);
            if (input == null || script == null) {
                helper.fail("the tree did not build its input and its script");
                return;
            }
            Driver jump = new Driver(JUMP, InputValueType.BOOL);
            for (int i = 0; i < 3; i++) {
                jump.frame(InputValue.of(true));
            }
            ActionInstance held = STATES.get(JUMP);
            assertTrue(helper, "the held jump has been going a while", held.elapsedSeconds() > 0f);
            assertTrue(helper, "and firing a while", held.triggeredSeconds() > 0f);
            say(MOVE, InputValue.of(1f, 0f), true);
            input.updateFrame(1f / 240f);
            assertEq(
                    helper,
                    "⭐ Move's handler read how long Jump has been going",
                    held.elapsedSeconds(),
                    script.runner().variable("elapsed"));
            assertEq(
                    helper,
                    "⭐ and how long it has been firing",
                    held.triggeredSeconds(),
                    script.runner().variable("triggered"));
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * …from a script on another object of the tree too: a handler's unwired input component is the one it runs
     * for, wherever the script is — not one at or below the script's own object, which here has none.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHandlerOnAChildObjectReadsTheInputItRunsFor(GameTestHelper helper) {
        installSource();
        try {
            ESGameTestHelpers.buildFloor(helper);
            StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
            installServer(new ScriptResolver(heldForScript(), null, root -> {
                root.removeComponent(root.getComponent(ScriptComponent.class));
                ESObject brain = new ESObject("brain");
                var script = new ScriptComponent();
                script.setScriptRef(ScriptResolver.SCRIPT_REF);
                brain.addComponent(script);
                root.addChild(brain);
            }));
            IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
            ESLevelRuntime.tick(entity);
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            var script = ESEntityRuntime.find(entity, ScriptComponent.class);
            if (input == null || script == null || script.owner() == input.owner()) {
                helper.fail("the tree did not build its input on the root and its script on a child");
                return;
            }
            Driver jump = new Driver(JUMP, InputValueType.BOOL);
            for (int i = 0; i < 3; i++) {
                jump.frame(InputValue.of(true));
            }
            say(MOVE, InputValue.of(1f, 0f), true);
            input.updateFrame(1f / 240f);
            assertEq(
                    helper,
                    "⭐ the child's handler read Jump through the input it ran for",
                    STATES.get(JUMP).elapsedSeconds(),
                    script.runner().variable("elapsed"));
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /** {@code [Move] Triggered → elapsed = Get Action Elapsed Seconds(Jump) → triggered = Get Action Triggered Seconds(Jump)}. */
    private static CompoundTag heldForScript() {
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;
        model.createVariable("elapsed", float.class, 0f, VariableKind.LOCAL);
        model.createVariable("triggered", float.class, 0f, VariableKind.LOCAL);
        NodeModel moveEvent = event(model, MOVE, 0);
        NodeModel elapsed = GraphAuthoring.addFunction(
                model, PlayerInputComponent.class, "getActionElapsedSeconds", new Vector2f(200, 200));
        GraphAuthoring.setInputConstant(elapsed, "action", JUMP);
        NodeModel triggered = GraphAuthoring.addFunction(
                model, PlayerInputComponent.class, "getActionTriggeredSeconds", new Vector2f(200, 320));
        GraphAuthoring.setInputConstant(triggered, "action", JUMP);
        NodeModel keepElapsed = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(420, 0));
        GraphAuthoring.setOption(keepElapsed, "varName", "elapsed");
        GraphAuthoring.wire(model, moveEvent, "triggered", keepElapsed, "trigger");
        GraphAuthoring.wire(model, elapsed, MemberNodes.RESULT, keepElapsed, "value");
        NodeModel keepTriggered = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(640, 0));
        GraphAuthoring.setOption(keepTriggered, "varName", "triggered");
        GraphAuthoring.wire(model, keepElapsed, "next", keepTriggered, "trigger");
        GraphAuthoring.wire(model, triggered, MemberNodes.RESULT, keepTriggered, "value");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** A prefab that pitches the view down hard whenever Jump fires, with a camera to limit it. */
    private static CompoundTag pitchScript() {
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;
        NodeModel entry = event(model, JUMP, 0);
        NodeModel turn = GraphAuthoring.addFunction(
                model, ControllerComponent.class, "addControlRotation", new Vector2f(320, 0));
        // 400 * 0.15 = 60 degrees of pitch asked for, against a 30 degree limit
        GraphAuthoring.setInputConstant(turn, "look", new Vector2f(0f, 400f));
        GraphAuthoring.wire(model, entry, "triggered", turn, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * …but only the copy that is deciding: a body this machine merely watches is not turned by this machine's mouse.
     * {@link PlayerInputComponent#produceInput} is pulled by a mover, which only pulls when predicting; but
     * {@code updateFrame} is pushed by the frame driver over every tree on every tracked entity, and {@code ActionSource}
     * is one instance because there is one keyboard. So a client watching four other players wearing this prefab once
     * turned all four with its mouse.
     *
     * <p>Invisible in single player and in every test that holds a key — it needs a second client and a mouse — so it
     * is asserted here by switching the one thing that tells the two copies apart, the role.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aProxyNobodyIsSteeringIsNotTurned(GameTestHelper helper) {
        installSource();
        try {
            StudioEntity entity = turning(helper);
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            var mover = ESEntityRuntime.drivingMover(entity);
            if (input == null || mover == null) {
                helper.fail("the tree did not build a player input component with a mover");
                return;
            }
            say(JUMP, InputValue.of(true), true);

            mover.assumeRole(MovementRole.SIMULATED);
            float before = entity.getYRot();
            input.updateFrame(1f / 240f);
            assertEq(
                    helper,
                    "a copy that is told where its body is was not turned by this keyboard",
                    before,
                    entity.getYRot(),
                    1e-4f);

            // the same call on a copy that is deciding does turn it, or the check above would pass against an
            // updateFrame that had stopped working altogether
            mover.assumeRole(MovementRole.AUTHORITY);
            input.updateFrame(1f / 240f);
            assertEq(
                    helper,
                    "while the copy that decides still is",
                    TURN_BY * 2f * 0.15f,
                    entity.getYRot() - before,
                    1e-3f);
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /** An entity whose script turns the view whenever Jump fires. */
    private static StudioEntity turning(GameTestHelper helper) {
        return scripted(helper, turnScript());
    }

    /**
     * An entity wearing a prefab that runs {@code script}, with a mover — so
     * {@code PlayerInputComponent.updateFrame} passes its "am I steering this" gate.
     */
    private static StudioEntity scripted(GameTestHelper helper, CompoundTag script) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new ScriptResolver(script));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        return entity;
    }

    /** The request a simulation tick would take from {@code input} right now. */
    private static MoveIntentBuilder taken(PlayerInputComponent input) {
        var builder = new MoveIntentBuilder();
        builder.reset(0f, 0f);
        input.produceInput(0, builder);
        return builder;
    }

    /**
     * A tap that begins and ends between two simulation ticks still reaches the request. Handlers run per frame, the
     * request is assembled per tick, so a press can start, trigger and complete inside one tick; by the time the mover
     * pulls, the action's instantaneous event is {@code NONE}.
     *
     * <p>What carries it is {@code IntentFrames}, the union of every button any frame since the last tick pressed. Every
     * other fixture here holds a key for whole ticks, so only this tells "reads the last frame" from "reads the union".
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTapInsideOneTickStillReachesTheRequest(GameTestHelper helper) {
        installSource();
        try {
            Driver driver = new Driver(JUMP, InputValueType.BOOL);
            StudioEntity entity = scripted(helper, pinScript());
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            if (input == null) {
                helper.fail("the tree did not build a player input component");
                return;
            }

            // four frames at 240 Hz, entirely inside one 50 ms tick: down, down, up, up
            float frame = 1f / 240f;
            for (InputValue value : new InputValue[] {InputValue.of(true), InputValue.of(true), null, null}) {
                driver.frame(value, frame);
                input.updateFrame(frame);
            }

            assertEq(
                    helper,
                    "the instant event is the last FRAME's, and it is nothing",
                    TriggerEvent.NONE,
                    STATES.get(JUMP).event());

            int flags = taken(input).flags();
            assertTrue(
                    helper,
                    "the press still reached the request, flags=" + Integer.toBinaryString(flags),
                    MoveFlags.has(flags, MoveFlags.JUMP));
            assertTrue(helper, "and so did the hold it passed through", MoveFlags.has(flags, MoveFlags.SPRINT));
            assertTrue(helper, "and the release", MoveFlags.has(flags, MoveFlags.SNEAK));
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * The union is taken once: a tick that already read a tap must not read it again. Without the clear in
     * {@code IntentFrames.drainInto}, one tap jumps for ever, which no test looking only at the tick after the press can
     * see. (A key still held in the last frame is handed on again by a tick no frame fell in —
     * {@link #aKeyHeldThroughATickWithNoFrameIsStillHeld}; this tap was let go.)
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theAccumulatedFlagsAreTakenOnlyOnce(GameTestHelper helper) {
        installSource();
        try {
            Driver driver = new Driver(JUMP, InputValueType.BOOL);
            StudioEntity entity = scripted(helper, pinScript());
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            if (input == null) {
                helper.fail("the tree did not build a player input component");
                return;
            }
            float frame = 1f / 240f;
            driver.frame(InputValue.of(true), frame);
            input.updateFrame(frame);
            driver.frame(null, frame);
            input.updateFrame(frame);

            assertTrue(
                    helper,
                    "the tap reached the first request",
                    MoveFlags.has(taken(input).flags(), MoveFlags.JUMP));

            // no further frames: nothing has happened since
            int second = taken(input).flags();
            assertTrue(
                    helper,
                    "and not the second, flags=" + Integer.toBinaryString(second),
                    !MoveFlags.has(second, MoveFlags.JUMP));
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * The push is a level: the last frame wins and frames do not add up. Two full pushes inside one tick are one full
     * push, or how far a character walks would depend on the frame rate — why the cache is reset per frame, not per tick.
     * Unreal's {@code OnMoveTriggered} assigns {@code CachedMoveInputIntent} rather than accumulating, for the same
     * reason.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void framesDoNotAddUpIntoOneTicksPush(GameTestHelper helper) {
        installSource();
        try {
            Driver driver = new Driver(MOVE, InputValueType.AXIS2);
            StudioEntity entity = scripted(helper, buildScript());
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            if (input == null) {
                helper.fail("the tree did not build a player input component");
                return;
            }
            float frame = 1f / 240f;
            driver.frame(InputValue.of(1f, 0f), frame);
            input.updateFrame(frame);
            driver.frame(InputValue.of(1f, 0f), frame);
            input.updateFrame(frame);

            assertEq(
                    helper,
                    "two frames of full stick are one full stick, not two",
                    1f,
                    taken(input).forward(),
                    1e-4f);
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * One key, two behaviours, chosen by the perspective. An author gates a binding on the perspective with a context
     * filtered to one ({@code InputContextDef.perspective}), and within a handler with this node; both read the installed
     * {@link ActionSource}, so they cannot disagree about which perspective a frame was in.
     *
     * <p>Three perspectives, because the mirror view is the one that would quietly not count as third person, and an
     * author who said "third person" means it too.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphBranchesOnThePerspectiveTheActionFiredIn(GameTestHelper helper) {
        installSource();
        try {
            Driver driver = new Driver(MOVE, InputValueType.AXIS2);
            StudioEntity entity = scripted(helper, perspectiveScript());
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            if (input == null) {
                helper.fail("the tree did not build a player input component");
                return;
            }
            float frame = 1f / 240f;

            perspective = ViewPerspective.FIRST_PERSON;
            driver.frame(InputValue.of(1f, 0f), frame);
            input.updateFrame(frame);
            var inside = taken(input);
            assertEq(helper, "first person: the third-person branch did not run", 0f, inside.forward(), 1e-4f);
            assertTrue(helper, "and the first-person one did", MoveFlags.has(inside.flags(), MoveFlags.JUMP));

            perspective = ViewPerspective.THIRD_PERSON_BACK;
            driver.frame(InputValue.of(1f, 0f), frame);
            input.updateFrame(frame);
            var behind = taken(input);
            assertEq(helper, "behind the shoulder: the same key walks", 1f, behind.forward(), 1e-4f);
            assertTrue(
                    helper,
                    "and the first-person branch is not also taken",
                    !MoveFlags.has(behind.flags(), MoveFlags.JUMP));

            perspective = ViewPerspective.THIRD_PERSON_FRONT;
            driver.frame(InputValue.of(1f, 0f), frame);
            input.updateFrame(frame);
            assertEq(
                    helper,
                    "and the mirror view is a third-person one too",
                    1f,
                    taken(input).forward(),
                    1e-4f);
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * Letting go empties the request, and no release handler wrote a zero. When the key comes up the handler does not
     * run, and the tick reads nothing because the frame cache was reset and nobody filled it. The property the "reset
     * per frame, above the isEmpty return" shape exists for; Unreal's example needs {@code OnMoveCompleted} to zero it by
     * hand.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void lettingGoStopsItWithoutAReleaseHandler(GameTestHelper helper) {
        installSource();
        try {
            Driver driver = new Driver(MOVE, InputValueType.AXIS2);
            StudioEntity entity = scripted(helper, buildScript());
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            if (input == null) {
                helper.fail("the tree did not build a player input component");
                return;
            }
            float frame = 1f / 240f;
            driver.frame(InputValue.of(1f, 0f), frame);
            input.updateFrame(frame);
            assertEq(helper, "it was walking", 1f, taken(input).forward(), 1e-4f);

            driver.frame(null, frame);
            input.updateFrame(frame);
            assertEq(
                    helper,
                    "and the frame after the key came up asks for nothing",
                    0f,
                    taken(input).forward(),
                    1e-4f);
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * A simulation tick that contained no frame keeps the last frame's push — real below about 20 fps. The cache is only
     * reset by a frame, so a held key stays held; clearing it per tick would drop input on the machines that can least
     * afford it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTickWithNoFrameKeepsTheLastOne(GameTestHelper helper) {
        installSource();
        try {
            Driver driver = new Driver(MOVE, InputValueType.AXIS2);
            StudioEntity entity = scripted(helper, buildScript());
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            if (input == null) {
                helper.fail("the tree did not build a player input component");
                return;
            }
            driver.frame(InputValue.of(1f, 0f), 1f / 15f);
            input.updateFrame(1f / 15f);

            assertEq(helper, "the tick that had the frame", 1f, taken(input).forward(), 1e-4f);
            assertEq(
                    helper,
                    "and the one that had none, with the key still held",
                    1f,
                    taken(input).forward(),
                    1e-4f);
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * …and so does a key: held in the last frame, it is held on a tick no frame fell in. Buttons once rode only the
     * union of the frames since the last tick, empty on a tick with none, so below 20 fps a held crouch stood up for a
     * tick.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aKeyHeldThroughATickWithNoFrameIsStillHeld(GameTestHelper helper) {
        installSource();
        try {
            Driver driver = new Driver(JUMP, InputValueType.BOOL);
            StudioEntity entity = scripted(helper, buildScript());
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            if (input == null) {
                helper.fail("the tree did not build a player input component");
                return;
            }
            driver.frame(InputValue.of(true), 1f / 15f);
            input.updateFrame(1f / 15f);

            assertTrue(
                    helper,
                    "the tick that had the frame",
                    MoveFlags.has(taken(input).flags(), MoveFlags.JUMP));
            assertTrue(
                    helper,
                    "and the one that had none, with the key still held",
                    MoveFlags.has(taken(input).flags(), MoveFlags.JUMP));
            driver.frame(null, 1f / 15f);
            input.updateFrame(1f / 15f);
            assertTrue(
                    helper,
                    "until a frame lets it go",
                    !MoveFlags.has(taken(input).flags(), MoveFlags.JUMP));
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * Every character field a script can tick reaches the request — through one node, pins set as
     * constants, the way an author sets them in the editor. Move and the buttons have tests of their own;
     * these are the rest, and Control Rotation is the one field whose value is two pins.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyFieldAScriptTicksReachesTheRequest(GameTestHelper helper) {
        installSource();
        try {
            say(JUMP, InputValue.of(true), true);
            StudioEntity entity = scripted(helper, everyFieldScript());
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            if (input == null) {
                helper.fail("the tree did not build a player input component");
                return;
            }
            input.updateFrame(0.05f);
            var gathered = taken(input);
            CharacterIntentBlock asked = gathered.peekCharacter();
            if (asked == null) {
                helper.fail("nothing character-shaped was asked for");
                return;
            }
            assertEq(helper, "a velocity instead of a push", MoveInputType.VELOCITY, asked.moveInputType);
            assertEq(helper, "the velocity itself", 3f, asked.velocity.x, 1e-5f);
            assertEq(helper, "a facing, normalised", 1f, asked.orientationIntent.z, 1e-5f);
            assertTrue(
                    helper,
                    "which is a decision the component's own policy leaves alone",
                    gathered.orientationDecided());
            assertEq(helper, "the control rotation's first pin", 30f, asked.yaw, 1e-4f);
            assertEq(helper, "and its second", -10f, asked.pitch, 1e-4f);
            assertTrue(helper, "a flight toggle", MoveFlags.has(asked.flags, MoveFlags.TOGGLE_FLY));
            assertEq(helper, "and a mode to be put into", MovementModes.FLYING, asked.suggestedMovementMode);
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * {@code Jump.Triggered -> Set Character Input (Velocity, Orientation Intent, Control Rotation, Toggle Flight,
     * Suggested Movement Mode)}.
     */
    private static CompoundTag everyFieldScript() {
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;
        NodeModel jump = event(model, JUMP, 0);
        NodeModel set = GraphAuthoring.addMovementInput(
                model,
                new Vector2f(320, 0),
                CharacterIntentBlock.VELOCITY,
                CharacterIntentBlock.ORIENTATION_INTENT,
                CharacterIntentBlock.CONTROL_ROTATION,
                CharacterIntentBlock.TOGGLE_FLIGHT,
                CharacterIntentBlock.SUGGESTED_MOVEMENT_MODE);
        GraphAuthoring.wire(model, jump, "triggered", set, "trigger");
        GraphAuthoring.setInputConstant(
                set, EsInputNodes.SetMovementInput.pinId(CharacterIntentBlock.VELOCITY), new Vector3f(3f, 0f, 0f));
        GraphAuthoring.setInputConstant(
                set,
                EsInputNodes.SetMovementInput.pinId(CharacterIntentBlock.ORIENTATION_INTENT),
                new Vector3f(0f, 0f, 2f));
        var rotation = CharacterIntentBlock.CONTROL_ROTATION;
        GraphAuthoring.setInputConstant(
                set,
                EsInputNodes.SetMovementInput.pinId(rotation, rotation.pins().get(0)),
                30f);
        GraphAuthoring.setInputConstant(
                set,
                EsInputNodes.SetMovementInput.pinId(rotation, rotation.pins().get(1)),
                -10f);
        GraphAuthoring.setInputConstant(
                set,
                EsInputNodes.SetMovementInput.pinId(CharacterIntentBlock.SUGGESTED_MOVEMENT_MODE),
                MovementModes.FLYING);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * A block the body's mover reads nothing of is said once; the character block, which every mover reads, is not. The
     * dash block is read by no mover here; a character mover's modes name the character block, and a mover that named
     * nothing would still read it, because the base class hands it to the simulation.
     *
     * <p>Said once per session, so a run where another test wrote the dash block first already has the key; what this
     * proves beyond the key is what the warning is decided by.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlockTheMoverDoesNotReadIsSaidAndTheCharacterBlockIsNot(GameTestHelper helper) {
        installSource();
        try {
            DashInputs.TYPE.id(); // registered by now, before the script names it
            say(JUMP, InputValue.of(true), true);
            StudioEntity entity = scripted(helper, dashScript());
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            if (input == null) {
                helper.fail("the tree did not build a player input component");
                return;
            }
            input.updateFrame(0.05f);
            var reads = input.inputBlocksRead();
            assertTrue(
                    helper,
                    "the mover reads the character block: " + reads,
                    reads != null && reads.contains(CharacterIntentBlock.TYPE));
            assertTrue(helper, "and not the dash block", !reads.contains(DashInputs.TYPE));
            assertTrue(
                    helper,
                    "writing the dash block said so",
                    WarnOnce.said(EsInputNodes.SetMovementInput.unreadKey(DashInputs.TYPE)));
            assertTrue(
                    helper,
                    "and nothing was said about the character block",
                    !WarnOnce.said(EsInputNodes.SetMovementInput.unreadKey(CharacterIntentBlock.TYPE)));
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * The exec pins fire on their own transitions and only on them — what the node exists for: the pure node with one
     * boolean output it replaced could not say "on release" at all. Exercised: Started, Triggered, Completed; a plain
     * button with no triggers never goes Ongoing, so Ongoing and Canceled are not reached here.
     *
     * <p>Each pin writes a different flag, so what ran is readable off the request; one flag for all would pass against
     * a node that fired every pin at once.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void eachEventPinFiresOnItsOwnTransition(GameTestHelper helper) {
        installSource();
        try {
            var runner = EsScriptRunner.of(pinScript());
            if (runner == null) {
                helper.fail("the script did not deserialise into anything runnable");
                return;
            }
            var entries = runner.graph().entriesOf(EsInputNodes.InputActionEvent.class);
            Driver driver = new Driver(JUMP, InputValueType.BOOL);

            // pressed: a plain button reaches Triggered on its first tick, so it Starts AND Triggers
            driver.frame(InputValue.of(true));
            int pressed = flagsAfter(runner, entries);
            assertTrue(
                    helper,
                    "a press fires Started, flags=" + Integer.toBinaryString(pressed),
                    MoveFlags.has(pressed, MoveFlags.JUMP));
            assertTrue(
                    helper,
                    "and Triggered on the same tick, which is what makes a button bound " + "to Started work at all",
                    MoveFlags.has(pressed, MoveFlags.SPRINT));
            assertTrue(helper, "and nothing else did", !MoveFlags.has(pressed, MoveFlags.SNEAK));

            // held: still triggering, no longer starting
            driver.frame(InputValue.of(true));
            int held = flagsAfter(runner, entries);
            assertTrue(
                    helper,
                    "holding keeps Triggered firing — which is what restates the request",
                    MoveFlags.has(held, MoveFlags.SPRINT));
            assertTrue(helper, "and does not start again", !MoveFlags.has(held, MoveFlags.JUMP));

            // released: Completed, and nothing else
            driver.frame(null);
            int released = flagsAfter(runner, entries);
            assertTrue(
                    helper,
                    "releasing fires Completed, flags=" + Integer.toBinaryString(released),
                    MoveFlags.has(released, MoveFlags.SNEAK));
            assertTrue(helper, "and stops triggering", !MoveFlags.has(released, MoveFlags.SPRINT));

            // idle: nothing at all
            driver.frame(null);
            assertEq(helper, "and an idle tick asks for nothing", MoveFlags.NONE, flagsAfter(runner, entries));
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /** Runs one tick of the script and hands back what the request ended up carrying. */
    private static int flagsAfter(EsScriptRunner runner, List<NodeModel> entries) {
        var builder = new MoveIntentBuilder();
        builder.reset(0f, 0f);
        runner.execute(new StubHost(builder), 0.05f, entries);
        return builder.flags();
    }

    /** One handler turning the view by a fixed amount whenever Jump fires. */
    private static CompoundTag turnScript() {
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;
        NodeModel entry = event(model, JUMP, 0);
        // two of them, in sequence: with one, "accumulates" and "assigns" give the same number (a first version of this
        // fixture survived exactly that mutation)
        NodeModel first = GraphAuthoring.addFunction(
                model, ControllerComponent.class, "addControlRotation", new Vector2f(320, 0));
        GraphAuthoring.setInputConstant(first, "look", new Vector2f(TURN_BY, 0f));
        NodeModel second = GraphAuthoring.addFunction(
                model, ControllerComponent.class, "addControlRotation", new Vector2f(520, 0));
        GraphAuthoring.setInputConstant(second, "look", new Vector2f(TURN_BY, 0f));
        GraphAuthoring.wire(model, entry, "triggered", first, "trigger");
        GraphAuthoring.wire(model, first, "next", second, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** In Entity#turn's units; it scales by 0.15, so this is 1.5 degrees. */
    private static final float TURN_BY = 10f;

    /** One event node, its pins wired to four distinguishable buttons. */
    private static CompoundTag pinScript() {
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;
        NodeModel jump = event(model, JUMP, 0);
        wireButton(model, jump, "started", CharacterIntentBlock.JUMP, 0);
        wireButton(model, jump, "triggered", CharacterIntentBlock.SPRINT, 120);
        wireButton(model, jump, "completed", CharacterIntentBlock.CROUCH, 240);
        wireButton(model, jump, "canceled", CharacterIntentBlock.DESCEND, 360);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static void wireButton(
            CustomGraphModelImpl model, NodeModel from, String pin, MoveInputField button, float y) {
        NodeModel set = GraphAuthoring.addMovementInput(model, new Vector2f(320, y), button);
        GraphAuthoring.wire(model, from, pin, set, "trigger");
    }

    // ---- fixture ----

    private static StudioEntity scripted(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new ScriptResolver(buildScript()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        return entity;
    }

    /**
     * Several scripts on one object (design doc 24 §12.3 item 4): one turns Move into movement, the
     * other turns Jump into the jump flag, and both hear their input on the same tick. Switch the
     * jump one off and it goes deaf while the other keeps steering; switch it back on and it hears
     * again. The switch is the component's own enable — there is no second list of scripts.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoScriptsOnOneObjectBothHearInputAndASwitchedOffOneDoesNot(GameTestHelper helper) {
        installSource();
        try {
            ESGameTestHelpers.buildFloor(helper);
            StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
            installServer(new ScriptResolver(moveOnlyScript(), jumpOnlyScript()));
            IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
            ESLevelRuntime.tick(entity);
            MovementComponent mover = ESEntityRuntime.mover(entity);
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            if (mover == null || input == null) {
                helper.fail("the tree did not build");
                return;
            }
            var scripts = input.owner().getComponentsInChildren(ScriptComponent.class, new ArrayList<>());
            assertEq(helper, "both script components are on the object", 2, scripts.size());
            var jumper = scripts.stream()
                    .filter(s -> ScriptResolver.SECOND_REF.equals(s.scriptRef()))
                    .findFirst()
                    .orElse(null);
            assertTrue(helper, "one of them is the jump script", jumper != null);

            say(MOVE, InputValue.of(1f, 0f), true);
            say(JUMP, InputValue.of(true), true);
            ESGameTestHelpers.frameThenTick(entity);
            assertTrue(
                    helper, "the move script heard Move: " + mover.horizontalSpeed(), mover.horizontalSpeed() > 0.5f);
            assertTrue(
                    helper,
                    "and the jump script heard Jump on the same tick, flags="
                            + Integer.toBinaryString(mover.consumedInput().flags),
                    MoveFlags.has(mover.consumedInput().flags, MoveFlags.JUMP));

            jumper.setEnabled(false);
            ESGameTestHelpers.frameThenTick(entity);
            assertTrue(
                    helper,
                    "switched off, the jump script hears nothing, flags="
                            + Integer.toBinaryString(mover.consumedInput().flags),
                    !MoveFlags.has(mover.consumedInput().flags, MoveFlags.JUMP));
            assertTrue(
                    helper,
                    "while the move script still steers: " + mover.horizontalSpeed(),
                    mover.horizontalSpeed() > 0.5f);

            jumper.setEnabled(true);
            // one frame and tick, not two: the switch is read on the spot, and a second would hide a tick of latency
            ESGameTestHelpers.frameThenTick(entity);
            assertTrue(
                    helper,
                    "switched back on, it hears again on the very next tick, flags="
                            + Integer.toBinaryString(mover.consumedInput().flags),
                    MoveFlags.has(mover.consumedInput().flags, MoveFlags.JUMP));
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * A script switched back on has begun again before the next input reaches it, and still hears that input on the
     * very next tick: {@code Begin Play} runs as it is switched on, not on its next tick, which comes after the frame
     * the input is handled on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptSwitchedBackOnHasBegunBeforeTheNextInput(GameTestHelper helper) {
        installSource();
        try {
            ESGameTestHelpers.buildFloor(helper);
            StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
            installServer(new ScriptResolver(generationScript()));
            IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
            ESLevelRuntime.tick(entity);
            var script = ESEntityRuntime.find(entity, ScriptComponent.class);
            if (script == null || script.runner() == null) {
                helper.fail("the tree did not build");
                return;
            }
            EsScriptRunner runner = script.runner();
            assertEq(helper, "it began once", 1f, floatOf(runner.variable("generation")), 1e-4f);

            script.setEnabled(false);
            script.setEnabled(true);
            say(JUMP, InputValue.of(true), true);
            ESGameTestHelpers.frameThenTick(entity);
            assertTrue(
                    helper,
                    "switched back on, it heard Jump on the very next tick",
                    floatOf(runner.variable("heard")) >= 1f);
            assertEq(
                    helper,
                    "and its Begin Play had run again before it did",
                    2f,
                    floatOf(runner.variable("seenGeneration")),
                    1e-4f);
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /** Begin Play → generation += 1; Jump → seenGeneration = generation → heard += 1. */
    private static CompoundTag generationScript() {
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;
        var generation =
                (VariableDeclarationModelBase) model.createVariable("generation", float.class, 0f, VariableKind.LOCAL);
        var heard = (VariableDeclarationModelBase) model.createVariable("heard", float.class, 0f, VariableKind.LOCAL);
        model.createVariable("seenGeneration", float.class, 0f, VariableKind.LOCAL);

        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        GraphAuthoring.wire(model, begin, "next", incremented(model, generation, "generation", 300, 0), "trigger");

        NodeModel jumpEvent = event(model, JUMP, 400);
        NodeModel seen = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(300, 400));
        GraphAuthoring.setOption(seen, "varName", "seenGeneration");
        model.createWire(
                GraphAuthoring.port(seen, "value", true),
                model.createVariableNode(generation, new Vector2f(150, 500), null, null)
                        .getOutputPort());
        GraphAuthoring.wire(model, jumpEvent, "triggered", seen, "trigger");
        GraphAuthoring.wire(model, seen, "next", incremented(model, heard, "heard", 600, 400), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code variable = variable + 1}, as a Set Var node to chain. */
    private static NodeModel incremented(
            CustomGraphModelImpl model, VariableDeclarationModelBase variable, String name, float x, float y) {
        NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(x - 100, y + 100));
        model.createWire(
                GraphAuthoring.port(add, PortIds.in(1), true),
                model.createVariableNode(variable, new Vector2f(x - 200, y + 100), null, null)
                        .getOutputPort());
        GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", name);
        GraphAuthoring.wire(model, add, "out", set, "value");
        return set;
    }

    private static float floatOf(@Nullable Object value) {
        return value instanceof Number number ? number.floatValue() : Float.NaN;
    }

    /**
     * A switched-off script does not claim the body either. The input component authors a request
     * only when some script listens — "no script, no opinion" — and a script that is off is not
     * listening: the request stays untouched, as for a prefab with no script, rather than becoming
     * "steering, asking for nothing", which is a stop.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSwitchedOffScriptDoesNotClaimTheBody(GameTestHelper helper) {
        installSource();
        try {
            StudioEntity entity = scripted(helper);
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            var script = ESEntityRuntime.find(entity, ScriptComponent.class);
            if (input == null || script == null) {
                helper.fail("the tree did not build");
                return;
            }
            assertTrue(
                    helper,
                    "with the script on, a tick's request is authored (the look is stated)",
                    taken(input).touched());
            script.setEnabled(false);
            assertTrue(
                    helper,
                    "with it off, the request is left alone",
                    !taken(input).touched());
            script.setEnabled(true);
            assertTrue(helper, "and back on, authored again", taken(input).touched());
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * The {@code target} pin on the writing nodes (design doc 24 §12.3). The input component sits
     * on a child object, {@code controls}, and a second one on {@code other}; the script on the
     * root has no input entries at all — it writes from {@code Tick}, where no handler of either
     * host is running. {@code Set Character Input (Jump)} aimed at {@code controls} lands in that host's
     * external cache and nowhere else; an unwired {@code Set Character Input (Sprint)} lands on the owner's
     * first input component, which is {@code controls} too. Both reach the body's request through
     * the tree's producers on the next tick.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTickHandlerReachesAnInputComponentThroughItsTarget(GameTestHelper helper) {
        installSource();
        try {
            ESGameTestHelpers.buildFloor(helper);
            StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
            installServer(new ScriptResolver(tickFlagScript(), null, root -> {
                root.removeComponent(root.getComponent(PlayerInputComponent.class));
                ESObject controls = new ESObject("controls");
                controls.addComponent(new PlayerInputComponent());
                controls.addComponent(new ControllerComponent());
                root.addChild(controls);
                ESObject other = new ESObject("other");
                other.addComponent(new PlayerInputComponent());
                root.addChild(other);
            }));
            IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
            ESLevelRuntime.tick(entity);
            MovementComponent mover = ESEntityRuntime.mover(entity);
            if (mover == null) {
                helper.fail("the tree did not build");
                return;
            }
            ESObject root = mover.owner();
            PlayerInputComponent controls = root.findByName("controls").getComponent(PlayerInputComponent.class);
            PlayerInputComponent other = root.findByName("other").getComponent(PlayerInputComponent.class);
            assertTrue(
                    helper,
                    "neither input component has a script of its own to listen with",
                    !taken(other).touched());

            // the first tick ran Begin Play and the first Tick; what Tick wrote is taken on the next
            ESLevelRuntime.tick(entity);
            int flags = mover.consumedInput().flags;
            assertTrue(
                    helper,
                    "the aimed JUMP and the unwired SPRINT both reached the request, flags="
                            + Integer.toBinaryString(flags),
                    MoveFlags.has(flags, MoveFlags.JUMP) && MoveFlags.has(flags, MoveFlags.SPRINT));
            // and through the right host: Tick wrote again this tick, so each cache shows its share
            var viaControls = taken(controls);
            var viaOther = taken(other);
            assertTrue(
                    helper,
                    "through 'controls' (aimed JUMP, owner-default SPRINT), flags="
                            + Integer.toBinaryString(viaControls.flags()),
                    MoveFlags.has(viaControls.flags(), MoveFlags.JUMP)
                            && MoveFlags.has(viaControls.flags(), MoveFlags.SPRINT));
            assertTrue(helper, "and not through 'other', which nothing aimed at", !viaOther.touched());
            // the external cache is emptied by the take, so a script that stops writing stops asking
            assertTrue(
                    helper,
                    "taken once, the cache is empty until Tick writes again",
                    !taken(controls).touched());
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /** Tick → Set Character Input (Jump, target = Find Object("controls")) → Set Character Input (Sprint) unwired. */
    private static CompoundTag tickFlagScript() {
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;
        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel controls = GraphAuthoring.addFunction(model, ESObject.class, "findObject", new Vector2f(0, 200));
        GraphAuthoring.setInputConstant(controls, "path", "controls");
        NodeModel jump = GraphAuthoring.addMovementInput(model, new Vector2f(320, 0), CharacterIntentBlock.JUMP);
        GraphAuthoring.wire(model, controls, MemberNodes.RESULT, jump, ScriptTargets.PORT);
        GraphAuthoring.wire(model, tick, "next", jump, "trigger");
        NodeModel sprint = GraphAuthoring.addMovementInput(model, new Vector2f(640, 0), CharacterIntentBlock.SPRINT);
        GraphAuthoring.wire(model, jump, "next", sprint, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Move → Set Character Input (Move), nothing else. */
    private static CompoundTag moveOnlyScript() {
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;
        NodeModel moveEvent = event(model, MOVE, 0);
        NodeModel setMove = GraphAuthoring.addMovementInput(model, new Vector2f(320, 0), CharacterIntentBlock.MOVE);
        GraphAuthoring.wire(model, moveEvent, "triggered", setMove, "trigger");
        GraphAuthoring.wire(
                model, moveEvent, "value", setMove, EsInputNodes.SetMovementInput.pinId(CharacterIntentBlock.MOVE));
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Jump → Set Character Input (Jump), nothing else. */
    private static CompoundTag jumpOnlyScript() {
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;
        NodeModel jumpEvent = event(model, JUMP, 0);
        NodeModel setJump = GraphAuthoring.addMovementInput(model, new Vector2f(320, 0), CharacterIntentBlock.JUMP);
        GraphAuthoring.wire(model, jumpEvent, "triggered", setJump, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static void installServer(AssetSource library) {
        ESAssets.installServer(ESAssets.of(library));
    }

    /** A library holding one prefab and one script — everything this test references. */
    private record ScriptResolver(
            CompoundTag script, @Nullable CompoundTag second, @Nullable Consumer<ESObject> reshape)
            implements AssetSource {

        private static final String SCRIPT_REF = "estest:player_script";
        /** A second script component on the same root, when {@code second} is given. */
        static final String SECOND_REF = "estest:player_script_2";

        ScriptResolver(CompoundTag script) {
            this(script, null, null);
        }

        ScriptResolver(CompoundTag script, @Nullable CompoundTag second) {
            this(script, second, null);
        }

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind == ESAssetKinds.PREFAB) {
                return kind.cast(PREFAB.toString().equals(ref) ? template() : null);
            }
            if (kind == ESAssetKinds.SCRIPT) {
                return kind.cast(SCRIPT_REF.equals(ref) ? script : SECOND_REF.equals(ref) ? second : null);
            }
            return null;
        }

        private ESObject template() {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new PlayerInputComponent());
            root.addComponent(new ControllerComponent());
            var script = new ScriptComponent();
            script.setScriptRef(SCRIPT_REF);
            root.addComponent(script);
            if (second != null) {
                var other = new ScriptComponent();
                other.setScriptRef(SECOND_REF);
                root.addComponent(other);
            }
            // a camera at its defaults, which are vanilla's, so tests that do not touch it are unaffected; here so
            // aCamerasPitchLimitStopsTheTurn has something to configure without a second prefab
            root.addComponent(new CameraComponent());
            if (reshape != null) {
                reshape.accept(root); // a test that wants the input component somewhere else
            }
            return root;
        }
    }
}
