package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.input.ActionInstance;
import com.lowdragmc.entitystudio.runtime.input.ActionSource;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.TriggerEvent;
import com.lowdragmc.entitystudio.runtime.input.ViewPerspective;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>A graph an author drew turning key presses into a movement request.</b>
 *
 * <p>This is the end-to-end assertion for the input refactor, and it is deliberately not a test of
 * any one class: it builds a script the way the editor would, hangs it on a
 * {@link PlayerInputComponent}, hands the runtime a scripted set of action states, and looks at
 * whether the body moved. Everything between — the entry node, the readers, the writers, the
 * builder, the request, the wire shape, the solver — is only visible through whether that works.
 *
 * <p>⚠️ <b>No keyboard, and none is needed.</b> The keys are the one part that cannot exist on a
 * server, so the test installs an {@link ActionSource} and dictates what each action is worth. That
 * is exactly the seam the design put there for the client to fill in, used the other way round.
 * What it does <i>not</i> cover is a real key reaching a real action — that needs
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
        // through the same evaluator a real action goes through, so the instance a node reads is
        // built the way one is built in the world — not a hand-filled struct that could disagree
        var def = new InputActionDef().valueType(value.type());
        var runtime = new com.lowdragmc.entitystudio.runtime.input.ActionRuntime(def);
        var context = new ScriptedContext();
        runtime.beginEvaluation();
        if (triggered) {
            runtime.feed(context, java.util.List.of(), java.util.List.of(), value, 0.05f);
        }
        runtime.endEvaluation(context, 0.05f);
        STATES.put(actionId, runtime.instance());
        return runtime.instance();
    }

    /**
     * Drives one action across several ticks, so a test can reach an event that only exists as a
     * <b>transition</b>.
     *
     * <p>{@code Completed} and {@code Canceled} are not states a value can be set to: they happen on
     * the tick a held action stops being held. So the runtime is kept between ticks and fed — or not
     * fed — exactly as the real one is, and the events fall out of the same state machine rather
     * than being hand-written into an instance, which is the only way this can disagree with what
     * the world does.
     */
    private static final class Driver {
        private final com.lowdragmc.entitystudio.runtime.input.ActionRuntime runtime;
        private final ScriptedContext context = new ScriptedContext();

        Driver(String actionId, InputValueType type) {
            runtime = new com.lowdragmc.entitystudio.runtime.input.ActionRuntime(new InputActionDef().valueType(type));
            STATES.put(actionId, runtime.instance());
        }

        /**
         * One frame with the value held, or released when {@code value} is null.
         *
         * <p>⚠️ There was a {@code tick()} beside this that drained a per-action latch first. The
         * latch is gone: handlers run on the frame an action does something, and what has to reach
         * the simulation is accumulated by {@code PlayerInputComponent} instead. A test that wants
         * several frames inside one simulation tick simply calls this several times before calling
         * {@code produceInput}.
         */
        void frame(@Nullable InputValue value, float deltaSeconds) {
            runtime.beginEvaluation();
            if (value != null) {
                runtime.feed(context, java.util.List.of(), java.util.List.of(), value, deltaSeconds);
            }
            runtime.endEvaluation(context, deltaSeconds);
        }

        /** A frame a simulation tick long, for a test that does not care how many frames there were. */
        void frame(@Nullable InputValue value) {
            frame(value, 0.05f);
        }
    }

    private record ScriptedContext() implements com.lowdragmc.entitystudio.runtime.input.TriggerContext {
        @Override
        public com.lowdragmc.entitystudio.runtime.input.TriggerState stateOf(String actionId) {
            return com.lowdragmc.entitystudio.runtime.input.TriggerState.NONE;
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
     * Which perspective the scripted machine is looking through.
     *
     * <p>⚠️ A server has no camera, so the honest production answer here is
     * {@link ViewPerspective#NONE} — which is exactly why a test has to be able to say otherwise. The
     * node under test reads the installed {@link ActionSource} and nothing else, so dictating it here
     * exercises the same path a client fills in, the same way {@link #STATES} does for keys.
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

    /** ⚠️ Global state; every test that installs one has to take it away again. */
    private static void uninstallSource() {
        ActionSource.Holder.install(null);
        STATES.clear();
        perspective = ViewPerspective.NONE;
    }

    // ---- the script ----

    /**
     * The graph an author would draw: <b>one event node per action</b>, each wired to what that
     * action means.
     *
     * <pre>
     *   [Move]  Triggered ─▶ Set Character Input (Move ← value)
     *   [Jump]  Triggered ─▶ Set Character Input (Jump)
     *   [Prone] Triggered ─▶ Set Character Input (Prone)
     * </pre>
     *
     * <p>⚠️ <b>No entry node, no Control Rotation, and no release handlers</b> — and their absence is
     * what this test is mostly here to prove works. The look is stated by the component every tick; the
     * request is rebuilt from nothing every tick, so not firing <i>is</i> asking for nothing.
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
     * <p>The shape an author draws for "the left button is my light attack from behind the shoulder,
     * and vanilla's from inside the head". Asserted as behaviour rather than as a pin value: a node
     * whose output is read but reaches no branch would read exactly the same on a graph that does
     * nothing with it.
     *
     * <p>⚠️ <b>One switch fed by the event's pin and one reading the machine itself</b>, deliberately:
     * the perspective is published on the input event (where an author is standing when the question
     * comes up) and by an unwired switch or the {@code View Perspective} reader (for a Tick, or for a
     * second question inside one handler). They read the same measurement through one method, and this
     * is what says both are wired to it.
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
        // ⚠️ BOTH detached views into the same statement, which is how "third person" is said with a
        // switch — and the mirror view being a third-person one is the case that would otherwise be
        // quietly dropped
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

    private static NodeModel event(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl model, String action, float y) {
        NodeModel node = GraphAuthoring.addNode(model, EsInputNodes.InputActionEvent.class, new Vector2f(0, y));
        GraphAuthoring.setOption(node, "action", action);
        return node;
    }

    // ---- tests ----

    /**
     * ⚠️ <b>The one that says the whole chain is connected.</b>
     *
     * <p>An action worth (1, 0) becomes a body walking forward, through a graph, in one tick. Every
     * link is load-bearing and none of them reports its own failure: an entry that never runs, a
     * reader that answers zero, a writer that reaches a builder nobody reads, a request that is
     * gathered and not applied — all of them present as a character standing still.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptTurnsAnActionIntoMovement(GameTestHelper helper) {
        installSource();
        try {
            // ⚠️ Nothing asked for while the tree is built. The fixture's build runs a tick, so
            // an action set beforehand would already have moved the body by the time the "standing
            // still" assertion below runs — and that assertion is the one that makes the next line
            // mean anything.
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
     * ⚠️ <b>A button a script ticks reaches the solver</b> — Prone, the one that used to be claimed by name from
     * a pool of spare bits and is now a field of the character block like Jump.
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
    public static final class DashInputs implements com.lowdragmc.entitystudio.core.movement.MoveIntentBlock {
        static final com.lowdragmc.entitystudio.core.state.ESStateSchema<DashInputs> SCHEMA =
                com.lowdragmc.entitystudio.core.state.ESStateSchema.<DashInputs>builder()
                        .bool(
                                "dash",
                                com.lowdragmc.entitystudio.core.state.ESStateField.NET,
                                b -> b.dash,
                                (b, v) -> b.dash = v)
                        .vec3f("aim", com.lowdragmc.entitystudio.core.state.ESStateField.NET, b -> b.aim)
                        .build();
        static final com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType<DashInputs> TYPE =
                com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks.register(
                        "estest:dash", DashInputs::new, SCHEMA);
        static final com.lowdragmc.entitystudio.core.movement.MoveInputField DASH =
                com.lowdragmc.entitystudio.core.movement.MoveInputField.button(
                        TYPE, "dash", b -> b.dash, (b, v) -> b.dash = v);
        static final com.lowdragmc.entitystudio.core.movement.MoveInputField AIM =
                com.lowdragmc.entitystudio.core.movement.MoveInputField.value(
                        TYPE,
                        "aim",
                        com.lowdragmc.entitystudio.core.movement.MoveInputField.ValueType.VECTOR3,
                        new org.joml.Vector3f(),
                        b -> new org.joml.Vector3f(b.aim),
                        (b, v) -> b.aim.set(v));

        boolean dash;
        final org.joml.Vector3f aim = new org.joml.Vector3f();

        @Override
        public void copyFrom(com.lowdragmc.entitystudio.core.movement.MoveIntentBlock other) {
            DashInputs source = (DashInputs) other;
            dash = source.dash;
            aim.set(source.aim);
        }

        @Override
        public boolean matches(com.lowdragmc.entitystudio.core.movement.MoveIntentBlock other) {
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
     * ⭐⭐ <b>A block another feature declared goes from a script to the solver</b>, with no node written for it
     * and nothing in the mod knowing its name — Unreal's {@code Add Data To Collection} with a project's own
     * struct. And under each field's own rule: a tap that is over before the tick is taken still presses the
     * button (every frame's), while the value is the last frame's — which, once the key is up, said nothing.
     *
     * <p>⚠️ This could not have passed before the fields existed: the frame cache was handed to the request by
     * one hand-written line per character field, so a block a script wrote never left the cache.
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
                set, EsInputNodes.SetMovementInput.pinId(DashInputs.AIM), new org.joml.Vector3f(1f, 2f, 3f));
        GraphAuthoring.wire(model, jumpEvent, "triggered", set, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⚠️⚠️ <b>An action that did not fire does not run its handler — asserted through the real
     * component, on a real entity.</b>
     *
     * <p>The claim the whole event redesign was made for, at the layer that decides it. Everything
     * else here hands the runner an entry list; this makes {@code PlayerInputComponent} build one,
     * which is the code that turns "what fired" into "what runs".
     *
     * <p>⚠️ <b>What actually enforces it is the event node, not the host's filter</b> — and finding
     * that out is why this test exists. Deleting the filter and running every entry unconditionally
     * leaves every assertion here green, because {@code InputActionEvent} flows no exec pin at all
     * for an action that did not fire. The filter is pruning: it saves walking the entries, and
     * removing it changes nothing observable. This is the assertion that says so.
     *
     * <p>The distinction matters because the two failures look identical from a distance and are
     * repaired in different files: a handler running when it should not is a bug in the node's
     * dispatch, and the host's list is only ever a question of how much work was avoided.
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

            // only Move is firing. Prone's event node is in the graph and its handler would set a
            // flag if it ran — so the flag's absence is the filter doing its job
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

            // and the same graph does carry it the moment that action fires, so the assertion above
            // is about the filter rather than about prone being unreachable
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
     * The request that goes on the wire carries what the script asked for.
     *
     * <p>Separate from the movement assertion above because they fail differently: a body can move
     * because something else pushed it, and a request can be built and never applied. This reads the
     * recorded request itself.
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
     * The graph alone, with no entity and no tree — so a failure here is about the graph and a
     * failure above is about the wiring.
     *
     * <p>Also the only place the <b>entry selection</b> is visible on its own: the runner is handed
     * the entry nodes to start from, and this hands it the Move event only. A runner that ran
     * everything regardless would set the jump flag too, and the assertion below says it does not.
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
            var runner = com.lowdragmc.entitystudio.runtime.script.EsScriptRunner.of(buildScript());
            if (runner == null) {
                helper.fail("the script did not deserialise into anything runnable");
                return;
            }
            var entries = runner.graph().entriesOf(EsInputNodes.InputActionEvent.class);
            assertEq(helper, "one entry per action in the graph", 3, entries.size());

            var builder = new com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder();
            builder.reset(0f, 0f);
            var host = new StubHost(builder);

            // ⚠️ Only the Move entry, though Jump is firing too. The host decides which entries are
            // live; if the runner ran every entry it was given plus the rest, JUMP would be set.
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
     * ⚠️⚠️ <b>Nothing pressed runs nothing at all.</b>
     *
     * <p>The claim the whole event redesign was made for, and the one that cannot be seen from
     * anywhere else: with no action firing there are no live entries, so the graph is not walked.
     * The shape this replaced ran every node in the graph twenty times a second to discover that.
     *
     * <p>Asserted by handing the runner an empty entry list and proving the request stayed empty —
     * a runner that fell back to "run everything" when given nothing would set all three.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void nothingPressedRunsNothing(GameTestHelper helper) {
        installSource();
        try {
            say(MOVE, InputValue.of(1f, 0f), true);
            say(JUMP, InputValue.of(true), true);
            var runner = com.lowdragmc.entitystudio.runtime.script.EsScriptRunner.of(buildScript());
            if (runner == null) {
                helper.fail("the script did not deserialise into anything runnable");
                return;
            }
            var builder = new com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder();
            builder.reset(0f, 0f);
            runner.execute(new StubHost(builder), 0.05f, java.util.List.of());

            assertTrue(helper, "no entry was live, so nothing wrote into the request", !builder.touched());
            assertEq(helper, "and the push is nothing", 0f, builder.forward(), 0f);
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /** A host with nothing behind it but the builder under test. */
    private record StubHost(com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder builder)
            implements com.lowdragmc.entitystudio.runtime.input.ScriptInputHost {
        @Override
        public ActionInstance action(String actionId) {
            return ActionSource.Holder.get().state(actionId);
        }

        @Override
        public com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder intent() {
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
     * <b>A frame handler turns the view, and accumulates before it does.</b>
     *
     * <p>Unreal's arrangement: {@code AddYawInput} adds into {@code RotationInput} and
     * {@code UpdateRotation} spends the total once, so two handlers that both want to turn compose
     * instead of the last one winning. Three frames here must therefore turn three times as far as
     * one, not the same distance.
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
     * ⚠️ <b>A camera component's pitch limits actually reach the turn.</b>
     *
     * <p>{@code CameraLagTest} proves the arithmetic; this proves anything calls it. The two are
     * worth separating because the wiring is one line in {@code ControllerComponent.turn} and a version
     * without it passes every arithmetic test there is.
     *
     * <p>The script asks to pitch down far past the limit, twice, so that "clamped" is told apart
     * from "went a bit less far".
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
     * ⭐ <b>Add Control Rotation outside an input handler turns at once</b> — an ability, a Tick, a custom event: the
     * frame it ran on is not one the controller's input is collecting, so nothing would spend a turn left for the end
     * of it. Inside a handler it is spent at the end of the frame ({@link #aFrameHandlerTurnsTheView}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTurnAskedOutsideAnInputHandlerIsMadeAtOnce(GameTestHelper helper) {
        installSource();
        try {
            StudioEntity entity = scripted(helper, eventTurnScript());
            var script = ESEntityRuntime.find(entity, com.lowdragmc.entitystudio.runtime.script.ScriptComponent.class);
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
        NodeModel event = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new Vector2f(0, 0));
        GraphAuthoring.setOption(event, "name", "turn");
        NodeModel turn = GraphAuthoring.addFunction(
                model, ControllerComponent.class, "addControlRotation", new Vector2f(320, 0));
        GraphAuthoring.setInputConstant(turn, "look", new Vector2f(TURN_BY, 0f));
        GraphAuthoring.wire(model, event, "next", turn, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐ <b>A handler reads how long another action has been going and firing</b> — Get Action Elapsed / Triggered
     * Seconds, the Input Action event's own two pins for an action other than its own: Move's handler reads Jump's.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHandlerReadsHowLongAnotherActionHasBeenHeld(GameTestHelper helper) {
        installSource();
        try {
            StudioEntity entity = scripted(helper, heldForScript());
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            var script = ESEntityRuntime.find(entity, com.lowdragmc.entitystudio.runtime.script.ScriptComponent.class);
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
     * ⭐ <b>…from a script on another object of the tree too</b>: a handler's unwired input component is the one it runs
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
                root.removeComponent(
                        root.getComponent(com.lowdragmc.entitystudio.runtime.script.ScriptComponent.class));
                ESObject brain = new ESObject("brain");
                var script = new com.lowdragmc.entitystudio.runtime.script.ScriptComponent();
                script.setScriptRef(ScriptResolver.SCRIPT_REF);
                brain.addComponent(script);
                root.addChild(brain);
            }));
            IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
            com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(entity);
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            var script = ESEntityRuntime.find(entity, com.lowdragmc.entitystudio.runtime.script.ScriptComponent.class);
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
     * ⚠️⚠️ <b>…but only the copy that is deciding. A body this machine merely watches is not turned
     * by this machine's mouse.</b>
     *
     * <p>The asymmetry that made this necessary: {@link PlayerInputComponent#produceInput} is
     * <i>pulled</i> by a mover and a mover only pulls when it is predicting, so a component riding
     * somebody else's player is never asked. {@code updateFrame} is <i>pushed</i>, by the frame
     * driver, over every tree on every tracked entity — and {@code ActionSource} has one instance
     * because there is one keyboard. So on a client watching four other players wearing this prefab,
     * moving the mouse turned all four of them.
     *
     * <p>Invisible in single player, invisible in every test that holds a key, and it needs a second
     * client <i>and</i> a mouse to see. So it is asserted here instead, by taking the one thing that
     * distinguishes the two copies — the role — and putting it back afterwards.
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

            mover.assumeRole(com.lowdragmc.entitystudio.runtime.movement.MovementRole.SIMULATED);
            float before = entity.getYRot();
            input.updateFrame(1f / 240f);
            assertEq(
                    helper,
                    "a copy that is told where its body is was not turned by this keyboard",
                    before,
                    entity.getYRot(),
                    1e-4f);

            // …and the same call on a copy that IS deciding does turn it, or the check above would
            // pass just as well against an updateFrame that had stopped working altogether
            mover.assumeRole(com.lowdragmc.entitystudio.runtime.movement.MovementRole.AUTHORITY);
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
        com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(entity);
        return entity;
    }

    /** The request a simulation tick would take from {@code input} right now. */
    private static com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder taken(PlayerInputComponent input) {
        var builder = new com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder();
        builder.reset(0f, 0f);
        input.produceInput(0, builder);
        return builder;
    }

    /**
     * ⚠️⚠️ <b>A tap that begins and ends between two simulation ticks still reaches the request.</b>
     *
     * <p>Handlers run on the frame an action does something; the request is assembled once a tick.
     * A press can therefore start, trigger and complete across frames that all fall inside one tick,
     * and by the time the mover pulls, the action's instantaneous event is {@code NONE} - a consumer
     * reading it sees a player who pressed nothing.
     *
     * <p>What carries it across is {@code IntentFrames}: the union of every button any frame since the
     * last tick pressed. This is the assertion that union exists, and it is the reason the per-action
     * latch that used to do the same job one layer down could be deleted.
     *
     * <p>⚠️ Every other fixture here holds a key for whole ticks, so nothing else in the suite can
     * tell "reads the last frame" from "reads the union".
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
     * ⚠️⚠️ <b>The union is taken once. A tick that already read a tap must not read it again.</b>
     *
     * <p>Without the clear in {@code IntentFrames.drainInto}, one press would set {@code JUMP} on every
     * request for the rest of the session - a character that jumps for ever from one tap, which no test
     * that only looks at the tick after the press can see. (A key still held in the last frame is
     * handed on again by a tick no frame fell in — {@link #aKeyHeldThroughATickWithNoFrameIsStillHeld};
     * this tap was let go.)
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
     * ⚠️⚠️ <b>The push is a level: the last frame wins, and frames do not add up.</b>
     *
     * <p>Two frames inside one tick, each asking for a full push. The tick must see <b>one</b> full
     * push, not two - otherwise how far a character walks would depend on the frame rate, which is
     * the whole reason the cache is reset per frame rather than per tick.
     *
     * <p>Unreal assigns for the same reason ({@code CachedMoveInputIntent.X = Clamp(...)},
     * {@code MoverExamplesCharacter.cpp:307}) rather than accumulating.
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
     * ⚠️ <b>One key, two behaviours, chosen by which perspective the player is looking through.</b>
     *
     * <p>The graph half of the vanilla-interaction work: an author gates a binding on the perspective
     * by putting it in a context filtered to one ({@code InputContextDef.perspective}), and gates
     * <i>within</i> a handler with this node. Both halves read the same measurement — the installed
     * {@link ActionSource} — so they cannot disagree about which perspective a frame was in.
     *
     * <p>Three perspectives, because the third is the one that would quietly not be third person: the
     * mirror view is a detached camera and an author who said "third person" means it too.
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
     * ⚠️⚠️ <b>Letting go empties the request, and no release handler wrote a zero.</b>
     *
     * <p>The script has one wire: {@code Move triggered -> Set Character Input (Move)}. When the key comes up the
     * action stops triggering, so that handler does not run - and the tick reads nothing because the
     * frame cache was reset and nobody filled it, not because anything cleared it.
     *
     * <p>This is the property the whole "reset per frame, above the isEmpty return" shape exists for,
     * and it is what Unreal needs {@code OnMoveCompleted} to do by hand
     * ({@code MoverExamplesCharacter.cpp:314}).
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
     * ⚠️⚠️ <b>A simulation tick that contained no frame at all keeps the last frame's push.</b>
     *
     * <p>Below about 20 fps this happens for real. The cache is a level and is only reset by a frame,
     * so a tick that saw none reads the last one - a held key stays held. Clearing it per tick
     * instead would drop input on exactly the machines that can least afford it.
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
     * ⚠️⚠️ <b>…and so does a key: held in the last frame, it is held on a tick no frame fell in.</b>
     *
     * <p>The level case above always worked; the buttons did not — what carried them was a union of
     * the frames since the last tick, and a tick that had no frames had an empty one. Below 20 fps a
     * held crouch stood up for a tick and went down again.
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
     * ⭐ <b>Every character field a script can tick reaches the request</b> — through one node, pins set as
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
            assertEq(
                    helper,
                    "a velocity instead of a push",
                    com.lowdragmc.entitystudio.core.movement.MoveInputType.VELOCITY,
                    asked.moveInputType);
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
                set,
                EsInputNodes.SetMovementInput.pinId(CharacterIntentBlock.VELOCITY),
                new org.joml.Vector3f(3f, 0f, 0f));
        GraphAuthoring.setInputConstant(
                set,
                EsInputNodes.SetMovementInput.pinId(CharacterIntentBlock.ORIENTATION_INTENT),
                new org.joml.Vector3f(0f, 0f, 2f));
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
     * <b>A block the body's mover reads nothing of is said once; the character block, which every mover reads, is
     * not.</b> The dash block is read by no mover here; a character mover's modes name the character block, and a
     * mover that named nothing would still read it, because the base class hands it to the simulation.
     *
     * <p>⚠️ Said once per session, so a run where another test wrote the dash block first already has the key;
     * what this proves beyond the key is what the warning is decided by.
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
                    com.lowdragmc.entitystudio.core.util.WarnOnce.said(
                            EsInputNodes.SetMovementInput.unreadKey(DashInputs.TYPE)));
            assertTrue(
                    helper,
                    "and nothing was said about the character block",
                    !com.lowdragmc.entitystudio.core.util.WarnOnce.said(
                            EsInputNodes.SetMovementInput.unreadKey(CharacterIntentBlock.TYPE)));
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /**
     * ⚠️⚠️ <b>The five exec pins fire on the five transitions, and only on their own.</b>
     *
     * <p>This is the assertion the node exists for. What it replaced was a pure node with one
     * boolean output, so "the key went down" and "the key came up" and "the hold reached its time"
     * were the same fact seen through a value — an author could not express "on release" at all, and
     * the graph ran every tick to discover which of them had happened.
     *
     * <p>Each pin writes a <b>different flag</b>, so what ran is readable off the request. Wiring
     * them all to one flag would pass against a node that fired every pin at once, which is the
     * likeliest way to get this wrong.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void eachEventPinFiresOnItsOwnTransition(GameTestHelper helper) {
        installSource();
        try {
            var runner = com.lowdragmc.entitystudio.runtime.script.EsScriptRunner.of(pinScript());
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

            // idle: nothing at all, which is the tick that used to cost a whole graph walk
            driver.frame(null);
            assertEq(helper, "and an idle tick asks for nothing", MoveFlags.NONE, flagsAfter(runner, entries));
            helper.succeed();
        } finally {
            uninstallSource();
        }
    }

    /** Runs one tick of the script and hands back what the request ended up carrying. */
    private static int flagsAfter(
            com.lowdragmc.entitystudio.runtime.script.EsScriptRunner runner, java.util.List<NodeModel> entries) {
        var builder = new com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder();
        builder.reset(0f, 0f);
        runner.execute(new StubHost(builder), 0.05f, entries);
        return builder.flags();
    }

    /** One handler turning the view by a fixed amount whenever Jump fires. */
    private static CompoundTag turnScript() {
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;
        NodeModel entry = event(model, JUMP, 0);
        // ⚠️ TWO of them, in sequence. With one, "accumulates" and "assigns" produce the same
        // number and a mutation between them changes nothing — which is what a first version of
        // this fixture proved by surviving exactly that mutation.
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
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl model,
            NodeModel from,
            String pin,
            com.lowdragmc.entitystudio.core.movement.MoveInputField button,
            float y) {
        NodeModel set = GraphAuthoring.addMovementInput(model, new Vector2f(320, y), button);
        GraphAuthoring.wire(model, from, pin, set, "trigger");
    }

    // ---- fixture ----

    private static StudioEntity scripted(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new ScriptResolver(buildScript()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(entity);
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
            com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(entity);
            MovementComponent mover = ESEntityRuntime.mover(entity);
            PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
            if (mover == null || input == null) {
                helper.fail("the tree did not build");
                return;
            }
            var scripts = input.owner()
                    .getComponentsInChildren(
                            com.lowdragmc.entitystudio.runtime.script.ScriptComponent.class,
                            new java.util.ArrayList<>());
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
            // one frame and tick, not two: the switch is read on the spot, a second would hide a
            // tick of latency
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
            var script = ESEntityRuntime.find(entity, com.lowdragmc.entitystudio.runtime.script.ScriptComponent.class);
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
                controls.addComponent(new com.lowdragmc.entitystudio.runtime.control.ControllerComponent());
                root.addChild(controls);
                ESObject other = new ESObject("other");
                other.addComponent(new PlayerInputComponent());
                root.addChild(other);
            }));
            IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
            com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(entity);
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
            com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(entity);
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
        NodeModel tick = GraphAuthoring.addNode(
                model, com.lowdragmc.entitystudio.runtime.script.EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel controls = GraphAuthoring.addFunction(
                model, com.lowdragmc.entitystudio.runtime.prefab.ESObject.class, "findObject", new Vector2f(0, 200));
        GraphAuthoring.setInputConstant(controls, "path", "controls");
        NodeModel jump = GraphAuthoring.addMovementInput(model, new Vector2f(320, 0), CharacterIntentBlock.JUMP);
        GraphAuthoring.wire(
                model,
                controls,
                com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.RESULT,
                jump,
                com.lowdragmc.entitystudio.runtime.script.ScriptTargets.PORT);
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
            CompoundTag script, @Nullable CompoundTag second, @Nullable java.util.function.Consumer<ESObject> reshape)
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
            root.addComponent(new com.lowdragmc.entitystudio.runtime.control.ControllerComponent());
            var script = new com.lowdragmc.entitystudio.runtime.script.ScriptComponent();
            script.setScriptRef(SCRIPT_REF);
            root.addComponent(script);
            if (second != null) {
                var other = new com.lowdragmc.entitystudio.runtime.script.ScriptComponent();
                other.setScriptRef(SECOND_REF);
                root.addComponent(other);
            }
            // A camera too, at its defaults — which are vanilla's, so every test that does not
            // touch it is unaffected. It is here so that the one that DOES touch it
            // (aCamerasPitchLimitStopsTheTurn) has something to configure without a second prefab.
            root.addComponent(new CameraComponent());
            if (reshape != null) {
                reshape.accept(root); // a test that wants the input component somewhere else
            }
            return root;
        }
    }
}
