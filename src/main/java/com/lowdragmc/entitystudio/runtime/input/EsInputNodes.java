package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import org.joml.Vector2f;
import org.joml.Vector3f;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import com.lowdragmc.entitystudio.core.movement.MoveInputField;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.script.BoundEventEntry;
import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsMovementTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsScriptEnv;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.MoveInputDocs;
import com.lowdragmc.entitystudio.runtime.script.ScriptHostedEntry;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.kilagraph.graph.util.NodeDescriptionUI;
import net.minecraft.network.chat.Component;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The nodes that turn input into a movement request.</b>
 *
 * <p>Two families, and the split is structural rather than a naming convention:
 *
 * <ul>
 *   <li><b>Readers</b> ask what an action is worth. Pure, no exec pin, safe anywhere.</li>
 *   <li><b>Writers</b> put something into the request. Exec pins, and every one of them ends up in
 *       the {@link MoveIntentBuilder} — which is the only output of a script that crosses the wire
 *       and survives a rollback.</li>
 * </ul>
 *
 * <p>There is deliberately no node here that <i>does</i> anything: no "jump", no "play montage", no
 * "set velocity". A script runs on the driving client alone and is never re-run during a replay, so
 * anything it did rather than asked for would happen on one machine and nowhere else. What the
 * author wants is expressed as a field of the request, and something on both ends reads it — a
 * movement mode, a transition, a blueprint. That is Unreal's arrangement too: {@code OnProduceInput}
 * fills in an input struct and the comment above it says, in as many words, that the code does not
 * run on the server and is not re-run during reconcile.
 */
public final class EsInputNodes {

    /** Group id shared by every node here, so they sort together in the node library. */
    private static final String GROUP = "es_input";

    /**
     * <b>The pin type a perspective travels on</b> — one output instead of a handful of booleans.
     *
     * <p>⚠️ <b>Minted here, in the class whose nodes declare it</b>, and that is not decoration: a
     * port of a custom type resolves its handle from the class the first time a node is <i>defined</i>,
     * so the registration has to have happened by then. What makes "before" true is {@link #init()} —
     * a <i>call into this class</i>, which is what runs the static block below, made by
     * {@code EsScriptGraph}'s constructor before the graph it is building can define a node. Loading one
     * of the nested node classes would not do it: initialising a member class does not initialise the
     * class enclosing it, so the trigger has to be a call rather than a mention.
     *
     * <p>Unreal's equivalent is an enum pin with a Switch on it, which is exactly the pair here:
     * {@link SwitchOnViewPerspective} is what an author wires this into.
     */
    public static final TypeHandle VIEW_PERSPECTIVE;

    static {
        VIEW_PERSPECTIVE = TypeHandleHelpers.customType(ViewPerspective.class, "ES_VIEW_PERSPECTIVE",
                "Perspective");
        // ⚠️ Everything about a handle has to be registered in the same breath as minting it: LDLib2
        // caches colour and default per handle instance, lazily, so a property attached after
        // something has already asked is silently dropped (EsTypeHandles carries the same warning).
        TypeHandleHelpers.setCustomColor(VIEW_PERSPECTIVE, 0xFF7FD1FF);
        TypeHandleHelpers.setCustomDefaultValue(VIEW_PERSPECTIVE, () -> ViewPerspective.NONE);
    }

    private EsInputNodes() {
    }

    /** Class-load trigger; the registry scan finds the nested classes by annotation. */
    public static void init() {
    }

    @Nullable
    private static ScriptInputHost hostOf(EvalContext ctx) {
        EsScriptEnv env = EsScriptEnv.of(ctx.getExecutor());
        return env == null ? null : env.host(ScriptInputHost.class);
    }

    @Nullable
    private static ScriptInputHost hostOf(ExecContext ctx) {
        EsScriptEnv env = EsScriptEnv.of(ctx.getExecutor());
        return env == null ? null : env.host(ScriptInputHost.class);
    }

    // ---- the target pin: whose input this node reads or writes (doc 24 §12.3) ----

    /**
     * <b>Where a node's request lands</b>: the host it writes through, and whether that host is
     * running this node's handlers right now ({@code own}) or is being written to from outside.
     *
     * <p>The distinction picks the cache. A node inside one of the host's own frame handlers
     * writes the frame cache, which the host resets every frame and takes every tick — the
     * arrangement {@code PlayerInputComponent.updateFrame} describes. Anything else — another
     * object's script, this script's own {@code Tick} or {@code Begin Play}, a server-side script
     * steering an entity nobody rides — writes the {@linkplain ScriptInputHost#externalIntent()
     * external cache}, which only a tick empties, so the write cannot be lost to a frame that ran
     * in the wrong order.
     */
    record Aim(ScriptInputHost host, boolean own) {

        @Nullable
        MoveIntentBuilder intent() {
            return own ? host.intent() : host.externalIntent();
        }

        void addControlRotation(float yaw, float pitch) {
            if (own) {
                host.addControlRotation(yaw, pitch);
            } else {
                host.addExternalControlRotation(yaw, pitch);
            }
        }
    }

    /**
     * Resolves a node's {@code target} pin to the input host it means. Unwired, the pin is the
     * script's owner ({@link ScriptTargets}): the host whose handlers are running when there is
     * one, else the owner object's own input component. Wired, it is the input component of the
     * object that arrived — its own, else the first below it — and a null arrival, or an object
     * with no input component under it, means nothing happens (said once).
     */
    @Nullable
    private static Aim aimOf(ExecContext ctx, String node) {
        ScriptInputHost running = hostOf(ctx);
        if (!ScriptTargets.wired(ctx.getNode()) && running != null) {
            return new Aim(running, true);
        }
        return aim(running, ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx), node, ScriptInputHost.class));
    }

    @Nullable
    private static Aim aimOf(EvalContext ctx, String node) {
        ScriptInputHost running = hostOf(ctx);
        if (!ScriptTargets.wired(ctx.getNode()) && running != null) {
            return new Aim(running, true);
        }
        return aim(running, ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx), node, ScriptInputHost.class));
    }

    /**
     * The host a wired pin arrived at, and whether it is the one whose handlers are running.
     *
     * <p>⚠️ One line, shared, because the two overloads above differ only in the context type they
     * resolve through — and the answer to "is this our own host" is the whole meaning of the second
     * field. Written out twice it is two places for that answer to drift, and one of them would go
     * on being right while the other stopped.
     */
    @Nullable
    private static Aim aim(@Nullable ScriptInputHost running, @Nullable ScriptInputHost host) {
        return host == null ? null : new Aim(host, host == running);
    }

    // ---- the entry: one node per action, five events ----

    /**
     * <b>An input action happened.</b> Unreal's {@code K2Node_EnhancedInputAction}, which is an
     * <i>entry point</i> — the graph runs <b>from</b> here when the action fires, and not otherwise.
     *
     * <p>Five exec outputs, one per {@link TriggerEvent}, plus the action's value typed by the
     * asset. That is the whole difference from what this replaced: there was a
     * {@code ProduceInputEntry} that ran every tick regardless, and beside it a pure node called
     * {@code es_action_event} that returned a <i>boolean</i>. A node with no exec pin cannot be an
     * event — it is a value being pulled — so "the blueprint responds to input" was a poll wearing
     * an event's name, the whole graph ran twenty times a second whether or not anything was
     * pressed, and there was no way to tell a press from a release from a hold reaching its time.
     *
     * <h2>Which pins fire</h2>
     *
     * <ul>
     *   <li><b>Started</b> — the action began being evaluated. A press.</li>
     *   <li><b>Triggered</b> — the condition is met. <b>Fires every tick while it stays met</b>,
     *       which is what makes "hold W to walk" a request that is restated every tick without any
     *       per-tick machinery.</li>
     *   <li><b>Ongoing</b> — being evaluated, not yet met. A hold on its way.</li>
     *   <li><b>Canceled</b> — given up before it was met. Released a hold too early.</li>
     *   <li><b>Completed</b> — was met, and has stopped.</li>
     * </ul>
     *
     * <p>⚠️ A press that both starts and triggers on the same tick fires <b>both</b> pins, in that
     * order, each chain run to completion before the next — see {@link TriggerEvent.Internal}.
     * Without it, a plain button bound to {@code Started} would never fire at all.
     */
    @NodeAttribute(name = "es_input_action", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class InputActionEvent extends AnnotatedNode
            implements ScriptHostedEntry, BoundEventEntry {

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineActionOption(ctx);
        }

        /**
         * {@link PlayerInputComponent#ON_INPUT_ACTION}, narrowed to this
         * node's action — Unreal gives this entry a node type of its own too ({@code K2Node_EnhancedInputAction}).
         * None while no action is picked: an entry naming no action would be asked about the empty id every frame,
         * and a silent action never fires.
         */
        @Override
        @Nullable
        public ESEvent<?, ?> event() {
            return actionId().isEmpty() ? null : PlayerInputComponent.ON_INPUT_ACTION;
        }

        @Override
        public String objectName() {
            return "";
        }

        @Override
        public Map<String, String> filterOptions() {
            return Map.of(ACTION_OPTION, actionId());
        }

        @ExecOutputPort
        public ExecutionFlow started;
        @ExecOutputPort
        public ExecutionFlow triggered;
        @ExecOutputPort
        public ExecutionFlow ongoing;
        @ExecOutputPort
        public ExecutionFlow canceled;
        @ExecOutputPort
        public ExecutionFlow completed;

        /** Ongoing plus triggered — the whole attempt. What a charge bar reads. */
        @OutputPort
        public float elapsedSeconds;
        /** Triggered only. */
        @OutputPort
        public float triggeredSeconds;

        /**
         * <b>Which perspective the action fired in</b> — one pin carrying the perspective itself, which
         * {@link SwitchOnViewPerspective} branches on.
         *
         * <p>Here as well as on the {@code View Perspective} reader because this is where an author is
         * standing when the question comes up: "this key is a skill from behind the shoulder and
         * vanilla's click inside the head" is one handler with a switch at the top of it, and having to
         * drag a second node in to ask made the common case the longer one. The value is the frame's,
         * which is the frame the action fired in — there is no second clock between the two.
         *
         * <p>⚠️ <b>Three booleans for one round</b>, and one value is better: the three could disagree
         * with each other in a way the perspective cannot, they cost three pins on the busiest node in
         * the library, and "what is it" is a different question from "is it this". A switch answers both.
         *
         * <p>⚠️ <b>Gating a whole binding on the perspective is better said on the context</b>
         * ({@code InputContextDef}'s Live In): a context that is not live does not bind the key at all,
         * so vanilla keeps it. This pin is for a handler that has to do <i>different</i> things, not for
         * one that should not run.
         */
        @OutputPort
        public ViewPerspective perspective;

        /** Which action this waits on — what the host indexes to know whether to run it. */
        public String actionId() {
            return optionValue(ACTION_OPTION, String.class, "");
        }

        /**
         * The value pin follows the <b>referenced asset's</b> declared type, exactly as Unreal's does
         * ({@code UInputAction::ValueType} → {@code K2Node_EnhancedInputAction}'s value pin).
         *
         * <p>So a 2D Move action publishes a vector an author can wire straight into a vector input,
         * and a button publishes a bool. Fixing the pin at one type is what forced the node this
         * replaced to hand out a boolean and made a second "get the value" node necessary beside it.
         */
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addOutputPort("value", valuePinFor(actionId())).build();
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptInputHost host = hostOf(ctx);
            ActionInstance instance = host == null ? ActionSource.SILENT
                    : host.action(ctx.getOption(ACTION_OPTION, String.class, ""));
            publishValue(ctx::setOutput, instance);
            ctx.setOutput("elapsedSeconds", instance.elapsedSeconds());
            ctx.setOutput("triggeredSeconds", instance.triggeredSeconds());
            publishPerspective(ctx::setOutput);

            // This frame's transition, and there is no other question to ask: the handler runs on
            // the frame the action does something, so there is no gap for it to summarise. What
            // survives to the simulation tick is decided one layer up, by what the handler wrote
            // into the frame cache — see IntentFrames.
            List<String> fired = new ArrayList<>(2);
            // Unreal's order, and it is the useful one: whatever a press sets up runs before
            // whatever the held state does with it
            for (TriggerEvent event : PIN_ORDER) {
                if (instance.fires(event)) {
                    fired.add(PIN_NAMES.get(event));
                }
            }
            if (fired.size() == 1) {
                ctx.flow(fired.get(0));
            } else if (!fired.isEmpty()) {
                // run to completion in order rather than interleaved: two chains sharing a pure node
                // must not see each other's half-finished statements
                ctx.pushSequence(fired);
            }
        }

    }

    /** The exec pins, in the order a tick that saw several transitions should run them. */
    private static final List<TriggerEvent> PIN_ORDER = List.of(TriggerEvent.STARTED,
            TriggerEvent.TRIGGERED, TriggerEvent.ONGOING, TriggerEvent.CANCELED,
            TriggerEvent.COMPLETED);

    private static final Map<TriggerEvent, String> PIN_NAMES = Map.of(
            TriggerEvent.STARTED, "started",
            TriggerEvent.TRIGGERED, "triggered",
            TriggerEvent.ONGOING, "ongoing",
            TriggerEvent.CANCELED, "canceled",
            TriggerEvent.COMPLETED, "completed");

    /**
     * Publishes an action's value on the {@code value} pin in the shape the pin was defined with.
     *
     * <p>Takes the sink as a function because the two nodes that do this sit on opposite sides of
     * KilaGraph's exec/eval split ({@code ExecContext} and {@code EvalContext} share no supertype),
     * and the alternative is the same five lines twice — which is where a bool published as a float
     * comes from, on one of the two paths only.
     */
    /**
     * The perspective pin, on whichever node asked for it.
     *
     * <p>⚠️ One place, because two would be two answers: the event node, the
     * {@link GetViewPerspective} reader and {@link SwitchOnViewPerspective}'s unwired case all publish
     * the same measurement, so a graph that reads one and branches on another cannot disagree with
     * itself.
     */
    private static void publishPerspective(BiConsumer<String, Object> sink) {
        sink.accept("perspective", ActionSource.Holder.get().perspective());
    }

    private static void publishValue(BiConsumer<String, Object> sink, ActionInstance instance) {
        InputValue value = instance.value();
        switch (value.type()) {
            case BOOL -> sink.accept("value", value.x() != 0f);
            case AXIS1 -> sink.accept("value", value.x());
            case AXIS2 -> sink.accept("value", new Vector2f(value.x(), value.y()));
            case AXIS3 -> sink.accept("value", new Vector3f(value.x(), value.y(), value.z()));
        }
    }

    // ---- the action reference, shared by every node that names one ----

    /** Option id. One constant, because three nodes and one host all have to spell it the same. */
    public static final String ACTION_OPTION = "action";

    /**
     * <b>The "which Input Action" row: an asset reference, drawn by the same picker as every other
     * reference in the project.</b>
     *
     * <p>Selector dialog, preview, and a tile dragged out of the Resources panel drops onto it —
     * because it is literally {@code InspectorFields.assetRef}, the row a component's
     * {@code @ESAssetRef} field gets. The stored value is the asset's library path, which is what
     * makes it survive a rename and what makes two actions with the same display name distinct.
     *
     * <p>⚠️ <b>It was a bare {@code @Option String} — a text box.</b> An author had to know an
     * action's id and type it correctly, a typo was indistinguishable from an action that never
     * fires, and the "how does the node know the value type" question had no visible answer because
     * there was nothing on screen connecting the node to an asset. There is now: the row shows the
     * asset, and the value pin is that asset's declared type.
     *
     * <p>Declared here rather than as an annotation because an annotation cannot carry a custom
     * configurator — KilaGraph's own convention (§1: "annotations are sugar, code is the API"), and
     * the same hook {@code CastNode} uses for its type picker.
     */
    static void defineActionOption(IOptionDefinitionContext ctx) {
        ctx.addOption(ACTION_OPTION, TypeHandles.STRING)
                .withDisplayName(net.minecraft.network.chat.Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group ->
                        group.addConfigurator(InspectorFields.assetRef("es.node.option.action",
                                ESAssetKinds.INPUT_ACTION,
                                () -> value.getValue() instanceof String ref ? ref : "",
                                value::setValue))))
                .build();
    }

    /**
     * The pin type an action's value arrives on, read from the asset.
     *
     * <p>Answers {@code FLOAT} for a reference this side cannot resolve — a dedicated server, or an
     * asset an author has not assigned yet. The pin is redefined when the option changes, so picking
     * the action is what gives it its real type.
     */
    private static TypeHandle valuePinFor(String actionRef) {
        InputValueType type = actionValueType(actionRef);
        return switch (type) {
            case BOOL -> TypeHandles.BOOL;
            case AXIS1 -> TypeHandles.FLOAT;
            case AXIS2 -> KGTypeHandles.VEC2;
            case AXIS3 -> KGTypeHandles.VEC3;
        };
    }

    private static InputValueType actionValueType(String actionRef) {
        if (actionRef == null || actionRef.isEmpty()) {
            return InputValueType.AXIS1;
        }
        InputActionDef action = ESAssets.client().get(ESAssetKinds.INPUT_ACTION, actionRef);
        return action == null ? InputValueType.AXIS1 : action.valueType();
    }

    // ---- readers ----

    /**
     * What <b>another</b> action is worth right now — Unreal's {@code GetInputActionValue}.
     *
     * <p>The event node already publishes its own action's value, so this is for asking about a
     * <i>different</i> one from inside a handler: "on Jump triggered, if Sprint is held, jump
     * further". A pull, deliberately, because that question has no event of its own.
     *
     * <p>Typed from the asset, exactly as the event node's value pin is — see {@link #valuePinFor}.
     *
     * <p>⚠️ <b>The value is reported whatever the action is doing</b>: a hold that is halfway
     * through has a value. Whether it <i>fired</i> is which exec pin ran.
     */
    @NodeAttribute(name = "es_get_action_value", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetActionValue extends AnnotatedNode {

        /** Whose input: an object with an input component under it; unwired, the script's owner. */
        @InputPort
        public ESTarget target;
        @OutputPort
        public float magnitude;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineActionOption(ctx);
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addOutputPort("value",
                    valuePinFor(optionValue(ACTION_OPTION, String.class, ""))).build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            Aim aim = aimOf(ctx, "Get Action Value");
            String id = ctx.getOption(ACTION_OPTION, String.class, "");
            ActionInstance instance = aim == null ? ActionSource.SILENT : aim.host().action(id);
            publishValue(ctx::setOutput, instance);
            ctx.setOutput("magnitude", instance.value().magnitude());
        }
    }

    /**
     * How long the action has been going, and how long it has been firing.
     *
     * <p>What a charge bar reads, and what a "hold longer for a bigger jump" rule reads. Kept by the
     * action rather than by the script, so it survives the script being reloaded and so two scripts
     * asking get the same answer.
     */
    @NodeAttribute(name = "es_action_time", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetActionTime extends AnnotatedNode {

        @InputPort
        public ESTarget target;
        /** Ongoing plus triggered — the whole attempt. */
        @OutputPort
        public float elapsed;
        /** Triggered only. */
        @OutputPort
        public float triggered;

        /** Which action — a pin, since no pin here depends on it, unlike the value readers whose pin is typed by it. */
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addInputPort(ACTION_OPTION, EsAssetTypeHandles.of(ESAssetKinds.INPUT_ACTION))
                    .withDisplayName(net.minecraft.network.chat.Component.translatable("es.node.option.action"))
                    .build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            Aim aim = aimOf(ctx, "Action Time");
            Object picked = ctx.getInputRaw(ACTION_OPTION);
            String id = picked == null ? "" : picked.toString();
            ActionInstance instance = aim == null ? ActionSource.SILENT : aim.host().action(id);
            ctx.setOutput("elapsed", instance.elapsedSeconds());
            ctx.setOutput("triggered", instance.triggeredSeconds());
        }
    }

    /**
     * Where the controller is looking.
     *
     * <p>Not an action, because it is not a thing that was pressed: it is the frame everything else
     * is measured in. A script that wants "how much did the view move" binds an action to the
     * {@code view.turned_yaw}/{@code view.turned_pitch} axes instead; one that wants to <i>be</i>
     * the camera binds {@code mouse.x}/{@code mouse.y} and drives {@link AddControlRotation} — see
     * {@code KeyCatalogue}.
     */
    @NodeAttribute(name = "es_control_rotation", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetControlRotation extends AnnotatedNode {

        @InputPort
        public ESTarget target;
        @OutputPort
        public float yaw;
        @OutputPort
        public float pitch;

        @Override
        public void evaluate(EvalContext ctx) {
            Aim aim = aimOf(ctx, "Control Rotation");
            ctx.setOutput("yaw", aim == null ? 0f : aim.host().controlYaw());
            ctx.setOutput("pitch", aim == null ? 0f : aim.host().controlPitch());
        }
    }

    /**
     * <b>Which perspective the player is looking through.</b>
     *
     * <p>The graph half of {@link InputContextDef#perspective}: an author who wants "this ability only
     * from behind the shoulder" says so on the <i>context</i> and needs no node at all, and this is for
     * the case that is genuinely one handler with two behaviours — "left click: a light attack in third
     * person, and nothing of ours in first".
     *
     * <p><b>One pin carrying the perspective</b>, which {@link SwitchOnViewPerspective} branches on —
     * Unreal's enum pin plus Switch on Enum, which is the pair this is. It was three booleans for one
     * round; one value cannot disagree with itself, and "what is it" and "is it this" are different
     * questions that a switch answers both of.
     *
     * <p><b>Read inside an input handler it is the perspective the action fired in</b>, because the
     * handler runs on the frame the action fired and this is that frame's camera. There is no second
     * clock involved and therefore no window in which the two could disagree.
     *
     * <p>⚠️ <b>This machine's camera.</b> There is one camera, exactly as there is one keyboard
     * ({@link ActionSource}), so every answer is false on a server and on a dedicated-server script —
     * which is the honest answer there, and the reason a graph should not branch on it to decide
     * anything the server also has to agree with.
     */
    @NodeAttribute(name = "es_view_perspective", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetViewPerspective extends AnnotatedNode {

        @OutputPort
        public ViewPerspective perspective;

        @Override
        public void evaluate(EvalContext ctx) {
            // ⚠️ Straight from the machine's answerer rather than through a host: the perspective is
            // not a property of a body, and a target pin here would promise a per-object answer that
            // cannot exist. It is also why this reads correctly from a Tick handler, where the input
            // host of a frame is not installed at all.
            publishPerspective(ctx::setOutput);
        }
    }

    /**
     * <b>One exec output per perspective</b> — Unreal's {@code Switch on Enum}, and the thing an author
     * wires a perspective into.
     *
     * <p>Why a switch rather than a boolean and a Branch: the question is "which of these", the answers
     * are exhaustive and named, and a switch cannot be wired up to test two of them at once by mistake.
     * "Either detached view" is two outputs into one chain, which is how Unreal's own graphs say it and
     * is visibly the thing it says.
     *
     * <p>⚠️ <b>The pin may be left unwired</b>, and then this reads the perspective itself — the same
     * measurement the event node publishes. So a Tick handler needs one node rather than two, and a
     * handler that has the event's pin right there can wire it and see where the value came from.
     *
     * <p>⚠️ {@code none} is not padding: a server-side graph, a fixture and a document open in the
     * editor all have no camera, and a switch that quietly took the first branch there would put
     * first-person behaviour on a dedicated server.
     */
    @NodeAttribute(name = "es_switch_view_perspective", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SwitchOnViewPerspective extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;

        /** Unwired: this machine's current perspective. */
        @InputPort
        public ViewPerspective perspective;

        @ExecOutputPort
        public ExecutionFlow firstPerson;
        @ExecOutputPort
        public ExecutionFlow thirdPersonBack;
        @ExecOutputPort
        public ExecutionFlow thirdPersonFront;
        /** No camera on this side — see the class note. */
        @ExecOutputPort
        public ExecutionFlow none;

        @Override
        public void execute(ExecContext ctx) {
            ViewPerspective value = ctx.getInput("perspective", ViewPerspective.class, null);
            if (value == null) {
                value = ActionSource.Holder.get().perspective();
            }
            ctx.flow(switch (value) {
                case FIRST_PERSON -> "firstPerson";
                case THIRD_PERSON_BACK -> "thirdPersonBack";
                case THIRD_PERSON_FRONT -> "thirdPersonFront";
                case NONE -> "none";
            });
        }
    }

    // ---- writers ----

    /**
     * <b>Set Movement Input</b> — writes fields of one input block into this tick's request. Unreal's
     * {@code Set Members in <input struct>} followed by {@code Add Data To Collection}
     * ({@code MoverTypes.h:485-486}), inside a pawn's {@code OnProduceInputInBlueprint}.
     *
     * <p>Two choices, both options because both decide which pins there are:
     * <ul>
     *   <li><b>{@code input}</b> — which block ({@link MoveIntentBlockType}): the character's, or one another
     *       feature declared. Picked from a list the movers' own declarations narrow — see
     *       {@link MoveInputDocs#blockPicker}.</li>
     *   <li><b>{@code fields}</b> — which of its fields ({@link MoveInputField}), ticked in the Inspector as
     *       Unreal's Set Members is, and kept by qualified id ({@link MoveIntentBlockType#fieldsNamed}). Each
     *       ticked field is a typed pin ({@link #pinId}); ticked is written, zero included, and unticked is left
     *       alone.</li>
     * </ul>
     *
     * <p>⭐ <b>Nothing about any one input is written here.</b> The pins, their names, what they mean and how two
     * writes of them combine are the block's declaration — so a block another mod registers with its fields
     * declared is on this node with no node written for it, the way an event is on the Event node.
     *
     * <p>This replaced seven nodes, three of which took a name an author had to know: {@code Set Flag}
     * ({@code "JUMP"}), {@code Set Custom Flag} ({@code "es:prone"}) and {@code Suggest Movement Mode}
     * ({@code "es:flying"}) — a typo in any of them did nothing, silently. The other four ({@code Set Move
     * Input}, {@code Set Velocity Input}, {@code Orient To}, {@code Set Move Reference}) are the character
     * block's Move, Velocity, Orientation Intent and Control Rotation fields, each writing through the builder
     * call it always wrote through.
     */
    @NodeAttribute(name = "es_set_movement_input", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetMovementInput extends AnnotatedNode {

        public static final String INPUT_OPTION = "input";
        public static final String FIELDS_OPTION = "fields";
        /** The block a new node starts on — the one every character has. */
        public static final String DEFAULT_INPUT = "es:character";
        /** What a field's pin id begins with, so that no block's field can take the name of this node's own pins. */
        public static final String PIN_PREFIX = "field_";

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose request: an object with an input component under it; unwired, the script's owner. */
        @InputPort
        public ESTarget target;

        /** The block this node writes, or null for an id nothing registers. */
        @Nullable
        public MoveIntentBlockType<?> block() {
            return MoveIntentBlocks.byId(optionValue(INPUT_OPTION, String.class, DEFAULT_INPUT));
        }

        /** The fields it writes, in the block's order — what is ticked, and still declared. */
        public List<MoveInputField> fields() {
            return fieldsOf(block(), optionValue(FIELDS_OPTION, String.class, ""));
        }

        /**
         * What {@code fields} ticks of {@code type} — {@link MoveIntentBlockType#fieldsNamed}. Kept by qualified id, so
         * after the input is changed a field of the block it wrote before is left out rather than ticking a field of
         * the new one that shares its name; a field the block no longer declares drops off rather than breaking the node.
         */
        static List<MoveInputField> fieldsOf(@Nullable MoveIntentBlockType<?> type, String fields) {
            return type == null ? List.of() : type.fieldsNamed(fields);
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            ctx.addOption(INPUT_OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.empty())
                    .withDefaultValue(DEFAULT_INPUT)
                    .withConfigurable((value, type) -> IConfigurable.create(group -> group.addConfigurator(
                            MoveInputDocs.blockPicker(() -> value.getValue() instanceof String id ? id : "",
                                    value::setValue))))
                    .build();
            // the checklist reads the block live and rebuilds itself when it changes: picking another block
            // changes a value, not the set of options, so the Inspector would keep the old rows. ⚠️ Named: the
            // Inspector labels an option's rows with the option's name, and an empty one erased the checklist's
            ctx.addOption(FIELDS_OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.translatable("es.move_input.picker.fields"))
                    .withDefaultValue("")
                    .withConfigurable((value, type) -> IConfigurable.create(group -> group.addConfigurator(
                            MoveInputDocs.fieldChecklist(() -> optionValue(INPUT_OPTION, String.class, DEFAULT_INPUT),
                                    () -> value.getValue() instanceof String ids ? ids : "", value::setValue))))
                    .showInInspectorOnly()
                    .build();
        }

        /** One pin per value of each ticked field, typed by the declaration, defaulted by it. */
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            for (MoveInputField field : fields()) {
                for (MoveInputField.Pin pin : field.pins()) {
                    var port = ctx.addInputPort(pinId(field, pin), handleOf(pin.type()))
                            .withDisplayName(Component.translatable(field.pinLabelKey(pin)));
                    Object declared = pin.defaultValue();
                    if (declared != null) {
                        port.withDefaultValue(declared instanceof Vector2f vector ? new Vector2f(vector)
                                : declared instanceof Vector3f vector ? new Vector3f(vector) : declared);
                    }
                    port.build();
                }
            }
            // the model takes a node's name once, before any option is set — hand it over again
            var model = getNodeModel();
            if (model != null) {
                model.setTitle(getDisplayName());
            }
        }

        /** "Set Character Input (Jump, Crouch)" — the block, and what this node sets of it. */
        @Override
        public Component getDisplayName() {
            MoveIntentBlockType<?> type = block();
            if (type == null) {
                return super.getDisplayName();
            }
            List<MoveInputField> picked = fields();
            if (picked.isEmpty()) {
                return Component.translatable("es.move_input.title", Component.translatable(type.labelKey()));
            }
            var names = Component.empty();
            for (int i = 0; i < picked.size(); i++) {
                if (i > 0) {
                    names.append(", ");
                }
                names.append(Component.translatable(picked.get(i).labelKey()));
            }
            return Component.translatable("es.move_input.title.fields", Component.translatable(type.labelKey()),
                    names);
        }

        /** After the node's own documentation, the block's: what it is for, who reads it, what each field means. */
        @Override
        public void appendDescription(NodeDescriptionUI ui) {
            MoveIntentBlockType<?> type = block();
            if (type != null) {
                List<MoveInputField> picked = fields();
                MoveInputDocs.write(type, picked.isEmpty() ? type.fields() : picked, ui);
            }
        }

        @Override
        public void execute(ExecContext ctx) {
            String input = ctx.getOption(INPUT_OPTION, String.class, DEFAULT_INPUT);
            String ticked = ctx.getOption(FIELDS_OPTION, String.class, "");
            MoveIntentBlockType<?> type = MoveIntentBlocks.byId(input);
            List<MoveInputField> picked = fieldsOf(type, ticked);
            warnIfUnknown(input, type, ticked, picked);
            Aim aim = picked.isEmpty() ? null : aimOf(ctx, "Set Movement Input");
            MoveIntentBuilder intent = aim == null ? null : aim.intent();
            if (intent != null) {
                for (MoveInputField field : picked) {
                    Object[] values = new Object[field.pins().size()];
                    for (int i = 0; i < values.length; i++) {
                        values[i] = ctx.getInputRaw(pinId(field, field.pins().get(i)));
                    }
                    intent.set(field, values);
                }
                warnIfUnread(aim.host(), type);
            }
            ctx.flow("next");
        }

        /**
         * A field's pin: {@link #PIN_PREFIX} and the name the pin goes by outside its field
         * ({@link MoveInputField#pinKey}) — {@code field_jump}, {@code field_control_rotation_yaw}.
         */
        public static String pinId(MoveInputField field, MoveInputField.Pin pin) {
            return PIN_PREFIX + field.pinKey(pin);
        }

        /** The pin of a field that has one — what a value is wired into. */
        public static String pinId(MoveInputField field) {
            if (field.pins().size() != 1) {
                throw new IllegalArgumentException(field + " has " + field.pins().size() + " pins — name the one");
            }
            return pinId(field, field.pins().get(0));
        }

        /**
         * Says once that the saved node names a block nothing here registers, or a field of its block the block no
         * longer declares — a graph saved against a mod or a version this is not. Either writes nothing, and silence
         * would make it look like the input was read and ignored.
         */
        private static void warnIfUnknown(String input, @Nullable MoveIntentBlockType<?> type, String ticked,
                                          List<MoveInputField> picked) {
            if (type == null) {
                WarnOnce.warn("move-input-block:" + input,
                        "Set Movement Input writes the input '{}', which nothing here registers — it writes nothing.",
                        input);
                return;
            }
            String prefix = type.id() + "/";
            int named = 0;
            for (String id : ticked.split(",")) {
                if (id.startsWith(prefix)) {
                    named++;
                }
            }
            if (named == picked.size()) {
                return;
            }
            for (String id : ticked.split(",")) {
                if (id.startsWith(prefix) && MoveIntentBlocks.field(id) == null) {
                    WarnOnce.warn("move-input-field:" + id, "Set Movement Input writes '{}', which {} no longer "
                            + "declares — that field writes nothing.", id, type.id());
                }
            }
        }

        private static TypeHandle handleOf(MoveInputField.ValueType type) {
            return switch (type) {
                case BOOL -> TypeHandles.BOOL;
                case FLOAT -> TypeHandles.FLOAT;
                case INT -> TypeHandles.INT;
                case VECTOR2 -> KGTypeHandles.VEC2;
                case VECTOR3 -> KGTypeHandles.VEC3;
                case MOVEMENT_MODE -> EsMovementTypeHandles.MOVEMENT_MODE;
            };
        }

        /**
         * Says once that the body this wrote to has no mover that reads the block — the write still goes into the
         * request, but nothing there acts on it. ⚠️ Ours: Unreal's modes declare nothing, so it cannot tell.
         */
        private static void warnIfUnread(ScriptInputHost host, MoveIntentBlockType<?> type) {
            String key = unreadKey(type);
            if (WarnOnce.said(key)) {
                return;
            }
            Set<MoveIntentBlockType<?>> reads = host.inputBlocksRead();
            if (reads != null && !reads.contains(type)) {
                WarnOnce.warn(key, "Set Movement Input wrote '{}', and the mover it steers reads nothing from it "
                                + "(it reads {}) — the request carries it and nothing acts on it.",
                        type.id(), reads.stream().map(MoveIntentBlockType::id).toList());
            }
        }

        /** The {@link WarnOnce} key {@link #warnIfUnread} says a block under — public so that it can be asserted. */
        public static String unreadKey(MoveIntentBlockType<?> type) {
            return "move-input-unread:" + type.id();
        }
    }

    /** Handed out when a {@code look} pin is unwired. Never mutated — the node only reads it. */
    private static final Vector2f ZERO_2 = new Vector2f();

    /**
     * <b>Turns the view.</b> Unreal's {@code AddYawInput} / {@code AddPitchInput}.
     *
     * <p>Wire a Look action's value straight in and the camera behaves exactly as vanilla's does —
     * the value arrived through Minecraft's own sensitivity curve, smoothing, spyglass factor and
     * inverted-Y, and the units are the ones {@code Entity.turn} takes. Everything an author adds on
     * top of that is a modifier on the binding: a Scalar is sensitivity, a Response Curve is
     * acceleration, a Dead Zone is a threshold.
     *
     * <p>Wire it like anything else — same entry node, same Triggered pin. It takes effect on the
     * frame it runs, because that is the only clock a handler has; the view is turned once at the
     * end of that frame with everything asked for during it, which is Unreal's arrangement for
     * {@code CachedLookInput} exactly ({@code MoverExamplesCharacter.cpp:69}).
     *
     * <p>⚠️ <b>It does not go through the movement request, and does not need to.</b> Where the view
     * ends up is stated by the tick's {@code look}, which the component says on its own from the
     * host's angles — so a turn made here is already in the next request without this node knowing
     * anything about one.
     *
     * <p>⚠️ <b>Nothing happens unless an active context binds a mouse axis.</b> That is what stops
     * vanilla turning the player as well ({@code MouseHandlerMixin}), and it is deliberately about
     * the <i>binding</i> rather than about this node: a prefab that never mentions the mouse must
     * keep the camera it always had.
     */
    @NodeAttribute(name = "es_add_control_rotation", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AddControlRotation extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose view: an object with an input component under it; unwired, the script's owner. */
        @InputPort
        public ESTarget target;

        /**
         * X turns left and right, Y up and down — <b>one pin, so a Look action wires straight in</b>.
         *
         * <p>The same decision the character block's Move field makes: two floats would make the primary
         * path — an {@code Axis2D} action's value pin into this — need a break node between them for
         * no reason, and the rarer case of two genuinely separate scalars can use
         * {@code vector_make2}.
         *
         * <p>Y is already through the player's inverted-Y setting, because the value came from the
         * game's own filtering; see {@code ClientMouse}.
         */
        @InputPort
        public Vector2f look;

        @Override
        public void execute(ExecContext ctx) {
            Vector2f value = ctx.getInput("look", Vector2f.class, ZERO_2);
            Aim aim = aimOf(ctx, "Add Control Rotation");
            if (aim != null) {
                aim.addControlRotation(value.x, value.y);
                ctx.flow("next");
                return;
            }
            // ⚠️⚠️ No input component on that object — but the view belongs to the CONTROLLER, and a
            // graph that is not an input handler is entitled to turn it. Without this fallback the
            // camera was reachable only from a prefab carrying Player Input, which made "aim the
            // view" a thing only a keyboard could do: an ability, a cutscene or a mob's script had
            // no way in at all. Unreal puts AddYawInput on the controller for the same reason.
            //
            // Applied at once rather than batched to the end of a frame, which is what the external
            // path does too: the frame this ran on is not a frame that host is collecting.
            com.lowdragmc.entitystudio.runtime.control.ControllerComponent controller =
                    ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx), "Add Control Rotation",
                            com.lowdragmc.entitystudio.runtime.control.ControllerComponent.class);
            if (controller != null) {
                controller.addYawInput(value.x);
                controller.addPitchInput(value.y);
                controller.updateRotation();
            }
            ctx.flow("next");
        }
    }

}
