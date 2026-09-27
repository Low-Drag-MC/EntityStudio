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
import java.util.function.BiConsumer;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.script.BoundEventEntry;
import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsScriptEnv;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.ScriptHostedEntry;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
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
            // into the frame cache — see PlayerInputComponent.drainInto.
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
     * Adds to the request's analogue push, in the frame the look direction defines.
     *
     * <p>Forward is the direction the control rotation faces; strafe is to its left, which is
     * vanilla's sign. Added rather than assigned, so two statements in one script compose the same
     * way two producers on one tree do.
     */
    @NodeAttribute(name = "es_set_move_input", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetMoveInput extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose request: an object with an input component under it; unwired, the script's owner. */
        @InputPort
        public ESTarget target;

        /**
         * X is forward, Y is strafe — <b>one pin, so a 2D Move action wires straight in</b>.
         *
         * <p>It was two floats, which made the primary path (an {@code Axis2D} action's value pin
         * into this) need a break node between them for no reason. A producer that genuinely has
         * two separate scalars uses {@code vector_make2}, which is the rarer case and the one that
         * should carry the extra node.
         */
        @InputPort
        public Vector2f move;

        @Override
        public void execute(ExecContext ctx) {
            MoveIntentBuilder intent = intentOf(ctx, "Set Move Input");
            if (intent != null) {
                Vector2f value = ctx.getInput("move", Vector2f.class, ZERO_2);
                intent.move(value.x, value.y);
            }
            ctx.flow("next");
        }
    }

    /**
     * Asks for a <b>velocity</b> this tick rather than a direction — Unreal's
     * {@code SetVelocityInput} ({@code UMoverDataModelBlueprintLibrary}). A thin wrapper over
     * {@link MoveIntentBuilder#moveVelocity}; see there for how it combines with Set Move Input
     * (it wins) and what a zero means (stop).
     */
    @NodeAttribute(name = "es_set_velocity_input", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetVelocityInput extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        @InputPort
        public ESTarget target;

        /** World space, blocks per second. */
        @InputPort
        public Vector3f velocity;

        @Override
        public void execute(ExecContext ctx) {
            MoveIntentBuilder intent = intentOf(ctx, "Set Velocity Input");
            if (intent != null) {
                Vector3f value = ctx.getInput("velocity", Vector3f.class, null);
                if (value == null) {
                    intent.moveVelocity(0f, 0f, 0f);
                } else {
                    intent.moveVelocity(value.x, value.y, value.z);
                }
            }
            ctx.flow("next");
        }
    }

    /**
     * Asks for the body to be put into a movement mode — Unreal's {@code SuggestedMovementMode}. A
     * thin wrapper over {@link MoveIntentBuilder#suggestMode}.
     */
    @NodeAttribute(name = "es_suggest_movement_mode", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SuggestMovementMode extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        @InputPort
        public ESTarget target;

        @InputPort
        public String mode;

        @Override
        public void execute(ExecContext ctx) {
            MoveIntentBuilder intent = intentOf(ctx, "Suggest Movement Mode");
            if (intent != null) {
                intent.suggestMode(ctx.getInput("mode", String.class, ""));
            }
            ctx.flow("next");
        }
    }

    /** The cache a writing node's {@code target} means, or null when there is none to write. */
    @Nullable
    private static MoveIntentBuilder intentOf(ExecContext ctx, String node) {
        Aim aim = aimOf(ctx, node);
        return aim == null ? null : aim.intent();
    }

    /** Handed out when a {@code move} pin is unwired. Never mutated — {@code move()} only reads. */
    private static final Vector2f ZERO_2 = new Vector2f();

    /**
     * <b>Overrides the frame this tick's {@code forward}/{@code strafe} are measured in.</b>
     *
     * <p>A request carries a stick deflection, not a direction: {@code forward = 1} means "push
     * along <i>some</i> yaw", and this is that yaw. It defaults to the camera —
     * {@code PlayerInputComponent.produceInput} states it every tick from the host's own angles —
     * so a graph only needs this when <b>forward should not mean "where I am looking"</b>: a
     * vehicle whose forward is the nose, a fixed-camera level whose forward is up the screen, an AI
     * with no camera at all.
     *
     * <p>⚠️ <b>It does not move the camera.</b> That is {@link AddControlRotation}. This writes a
     * number into the request; the view stays exactly where it was, and the character walks
     * somewhere else.
     *
     * <p>⚠️ <b>Chain it off the same event as Set Move Input.</b> The reference frame is only read
     * when there is a push to rotate ({@code MoveIntent} calls {@code worldPush} only when
     * {@code forward}/{@code strafe} are non-zero), and this node — like every node — runs only on
     * the tick its own event fired. Hung off an unrelated event it overrides the frame on that tick
     * alone, silently.
     *
     * <p>⚠️ <b>It also raises {@code MoveFlags.LOOK}</b>, which is what tells everything downstream
     * "somebody is aiming at this" from "this is just where the body happens to face" — the
     * body-to-look leash and the aim offset are both gated on it. So overriding the frame also
     * moves what the body is leashed to.
     *
     * <p>⚠️ <b>Called Set Look for one round.</b> Three unrelated things were one word apart: this
     * (an absolute angle), the {@code es_look} action (a delta), and the {@code look.*} axes (also
     * a delta, now {@code view.turned_*}).
     */
    @NodeAttribute(name = "es_set_move_reference", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetMoveReference extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        @InputPort
        public ESTarget target;
        @InputPort
        public float yaw;
        @InputPort
        public float pitch;

        @Override
        public void execute(ExecContext ctx) {
            MoveIntentBuilder intent = intentOf(ctx, "Set Move Reference");
            if (intent != null) {
                intent.look(ctx.getInput("yaw", Float.class, 0f),
                        ctx.getInput("pitch", Float.class, 0f));
            }
            ctx.flow("next");
        }
    }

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
         * <p>The same decision {@link SetMoveInput#move} records: two floats would make the primary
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

    /**
     * Sets this tick's orientation intent — Unreal's {@code FCharacterDefaultInputs::OrientationIntent},
     * written by a script, overriding the input component's orientation flags for this tick.
     *
     * <p>A <b>direction</b>, as Unreal's is, and a <b>zero direction is "deliberately do not turn"</b>
     * — the same zero the request uses. There was an {@code enabled} pin for that, beside a yaw,
     * because a yaw has no zero; a direction does, so the pin said nothing the value could not.
     *
     * <p>Most scripts should not need this: the input component already turns the body toward its
     * movement or its camera. It is for the cases that are genuinely different — an AI turning to
     * watch something, a strafing lock-on.
     */
    @NodeAttribute(name = "es_orient_to", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OrientTo extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        @InputPort
        public ESTarget target;
        @InputPort
        public Vector3f direction;

        @Override
        public void execute(ExecContext ctx) {
            MoveIntentBuilder intent = intentOf(ctx, "Orient To");
            if (intent != null) {
                Vector3f direction = ctx.getInput("direction", Vector3f.class, null);
                if (direction == null) {
                    intent.orientToNothing();
                } else {
                    intent.orientTo(direction.x, direction.y, direction.z);
                }
            }
            ctx.flow("next");
        }
    }

    /**
     * Sets one of the request's built-in flags.
     *
     * <p>⚠️ <b>Never clears.</b> The combination rule across everything that contributes to one
     * request is OR, so "I do not want to jump" is said by not saying anything — a producer that
     * could veto would be able to silence another one it has never heard of.
     *
     * <p><b>And nothing needs to clear it</b>, which is what makes the event model work: the request
     * is rebuilt from nothing every tick, so a flag that is not set this tick is simply absent. An
     * author wires this to {@code Triggered} and writes no release handler at all.
     */
    @NodeAttribute(name = "es_set_flag", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetFlag extends AnnotatedNode {

        /**
         * {@code JUMP}, {@code SPRINT}, {@code SNEAK}, {@code DESCEND}, {@code TOGGLE_FLY}.
         *
         * <p>⚠️ The last one is the odd one: every other name states what is <b>held</b> this tick,
         * while {@code TOGGLE_FLY} asks the mover to <b>flip</b> its flight. Wire it to a
         * {@code Triggered} pin of an action that fires once (the built-in {@code es_toggle_fly} is
         * a double tap); a key held down would set it every tick and the mover would flip once — the
         * edge is detected in {@code CharacterMoveBlock} — but the intent would be a lie.
         */
        @InputPort
        public String flag = "JUMP";

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        /** Whose request: an object with an input component under it; unwired, the script's owner. */
        @InputPort
        public ESTarget target;

        /**
         * ⚠️ Defaults to <b>true</b>, because reaching this node at all means the event fired.
         * Defaulting to false made an unwired node a silent no-op — the author drew "on Triggered,
         * set JUMP" and got nothing, with the graph looking exactly right.
         */
        @InputPort
        public boolean value = true;

        @Override
        public void execute(ExecContext ctx) {
            MoveIntentBuilder intent = intentOf(ctx, "Set Flag");
            if (intent != null) {
                int bit = builtInFlag(ctx.getInput("flag", String.class, ""));
                if (bit != 0) {
                    intent.flag(bit, ctx.getInput("value", Boolean.class, true));
                }
            }
            ctx.flow("next");
        }
    }

    /**
     * Sets a flag this prefab declared — the data-only half of extending a request.
     *
     * <p>The name is looked up in {@link MoveFlags}, where a feature claimed a bit above
     * {@link MoveFlags#CUSTOM_0} by calling {@code register} from a static initialiser. Both ends of
     * a connection agree because both registered the same set of names and the bits are handed out
     * {@linkplain MoveFlags#register in id order} rather than in the order anybody happened to load.
     *
     * <p>⚠️ <b>Not a list on this component, which is what the first draft had.</b> That version
     * numbered the names by their position in a prefab's field, so inserting one in the middle
     * renumbered every name after it and a world already running decoded a crouch as somebody's aim
     * flag — and worse, {@code core} could not read it at all, which is the half that has to.
     *
     * <p>⚠️ An unregistered name is a no-op rather than an error: renaming a flag should stop the
     * node doing anything, visibly, and not take the character's movement down with it.
     */
    @NodeAttribute(name = "es_set_custom_flag", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetCustomFlag extends AnnotatedNode {

        @InputPort
        public String flag = "";

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        @InputPort
        public ESTarget target;

        /** True by default — see {@link SetFlag#value}. */
        @InputPort
        public boolean value = true;

        @Override
        public void execute(ExecContext ctx) {
            Aim aim = aimOf(ctx, "Set Custom Flag");
            MoveIntentBuilder intent = aim == null ? null : aim.intent();
            if (intent != null) {
                // the name is the target's declaration, not this script's: the bit is claimed by
                // whoever registered it, and the host answering is the one being written
                int bit = aim.host().customFlagBit(ctx.getInput("flag", String.class, ""));
                if (bit != 0) {
                    intent.flag(bit, ctx.getInput("value", Boolean.class, true));
                }
            }
            ctx.flow("next");
        }
    }

    // ---- helpers ----

    private static int builtInFlag(String name) {
        return switch (name) {
            case "JUMP" -> MoveFlags.JUMP;
            case "SPRINT" -> MoveFlags.SPRINT;
            case "SNEAK" -> MoveFlags.SNEAK;
            case "DESCEND" -> MoveFlags.DESCEND;
            // an edge rather than a level: it asks the mover to FLIP its flight state, which is why
            // an author wires it to a Triggered pin and not to a key being held
            case "TOGGLE_FLY" -> MoveFlags.TOGGLE_FLY;
            default -> 0;
        };
    }
}
