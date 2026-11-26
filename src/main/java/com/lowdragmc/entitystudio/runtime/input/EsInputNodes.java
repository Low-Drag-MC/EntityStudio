package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.core.movement.MoveInputField;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.debug.DebugText;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.script.BoundEventEntry;
import com.lowdragmc.entitystudio.runtime.script.EsMovementTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsScriptEnv;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.MoveInputDocs;
import com.lowdragmc.entitystudio.runtime.script.ScriptHostedEntry;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.kilagraph.graph.util.NodeDescriptionUI;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * The nodes that turn input into a movement request.
 *
 * <ul>
 *   <li>Readers ask what an action is worth: pure, no exec pin, safe anywhere.
 *   <li>Writers put something into the request: exec pins, and everything ends up in the {@link MoveIntentBuilder},
 *       the only output of a script that crosses the wire and survives a rollback.
 * </ul>
 *
 * <p>Deliberately no node here does anything — no "jump", "play montage" or "set velocity". A script runs on the
 * driving client alone and is never re-run during a replay, so anything it did rather than asked for would happen on
 * one machine only. The author's wish is a field of the request, read on both ends by a movement mode, a transition, a
 * graph. Unreal's {@code OnProduceInput} is the same: it fills an input struct, and does not run on the server or
 * during reconcile.
 */
public final class EsInputNodes {

    /** Group id shared by every node here, so they sort together in the node library. */
    private static final String GROUP = "es_input";

    /**
     * The pin type a perspective travels on — Unreal's enum pin, which {@link SwitchOnViewPerspective} switches on.
     *
     * <p>Minted here, in the class whose nodes declare it: a custom-typed port resolves its handle the first time a
     * node is defined, so registration must come first. {@link #init()}, called by {@code EsScriptGraph}'s
     * constructor, runs the static block below. It has to be a call into this class: initialising a nested node class
     * does not initialise the enclosing one.
     */
    public static final TypeHandle VIEW_PERSPECTIVE;

    static {
        VIEW_PERSPECTIVE = TypeHandleHelpers.customType(ViewPerspective.class, "ES_VIEW_PERSPECTIVE", "Perspective");
        // colour and default must be set right after minting: LDLib2 caches them per handle lazily, so a property
        // attached after something asked is silently dropped (as EsTypeHandles warns too)
        TypeHandleHelpers.setCustomColor(VIEW_PERSPECTIVE, 0xFF7FD1FF);
        TypeHandleHelpers.setCustomDefaultValue(VIEW_PERSPECTIVE, () -> ViewPerspective.NONE);
    }

    private EsInputNodes() {}

    /** Class-load trigger; the registry scan finds the nested classes by annotation. */
    public static void init() {}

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
     * Where a node's request lands: the host it writes through, and whether that host is running this node's handlers
     * right now ({@code own}) or is written to from outside.
     *
     * <p>That picks the cache. Inside one of the host's own frame handlers, the frame cache (reset every frame, taken
     * every tick; see {@code PlayerInputComponent.updateFrame}). Anything else — another object's script, this
     * script's {@code Tick} or {@code Begin Play}, a server-side script steering an unridden entity — writes the
     * {@linkplain ScriptInputHost#externalIntent() external cache}, which only a tick empties, so a frame running in
     * the wrong order cannot lose the write.
     */
    record Aim(ScriptInputHost host, boolean own) {

        @Nullable
        MoveIntentBuilder intent() {
            return own ? host.intent() : host.externalIntent();
        }
    }

    /**
     * Resolves a node's {@code target} pin to its input host. Unwired, the script's owner ({@link ScriptTargets}):
     * the host whose handlers are running, else the owner object's input component. Wired, the arriving object's
     * input component, its own or else the first below it; a null arrival, or none found, does nothing (said once).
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
     * The host a wired pin arrived at, and whether it is the one whose handlers are running. Shared by both overloads
     * above so "is this our own host" has one answer.
     */
    @Nullable
    private static Aim aim(@Nullable ScriptInputHost running, @Nullable ScriptInputHost host) {
        return host == null ? null : new Aim(host, host == running);
    }

    // ---- the entry: one node per action, five events ----

    /**
     * An input action happened — Unreal's {@code K2Node_EnhancedInputAction}, an entry point: the graph runs from here
     * when the action fires, and not otherwise.
     *
     * <p>Five exec outputs, one per {@link TriggerEvent}, plus the action's value typed by the asset. It replaced a
     * per-tick entry and a pure node returning a boolean: a poll under an event's name, which ran the whole graph
     * whether or not anything was pressed and could not tell a press from a release from a hold reaching its time.
     *
     * <ul>
     *   <li>Started: the action began being evaluated. A press.
     *   <li>Triggered: the condition is met. Fires every evaluation while it stays met, so "hold W to walk" restates
     *       the request without any per-tick machinery.
     *   <li>Ongoing: being evaluated, not yet met. A hold on its way.
     *   <li>Canceled: given up before it was met. A hold released too early.
     *   <li>Completed: was met, and has stopped.
     * </ul>
     *
     * <p>A press that starts and triggers at once fires both pins, in that order, each chain run to completion before
     * the next ({@link TriggerEvent.Internal}).
     */
    @NodeAttribute(name = "es_input_action", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class InputActionEvent extends AnnotatedNode implements ScriptHostedEntry, BoundEventEntry {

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
         * Which perspective the action fired in, for {@link SwitchOnViewPerspective}. Here as well as on the
         * {@code View Perspective} reader because "a skill from behind the shoulder, vanilla's click in first person"
         * is one handler with a switch at the top. The value is the frame's, which is the frame the action fired in.
         *
         * <p>One value rather than three booleans, which could disagree and cost three pins on the busiest node.
         *
         * <p>To gate a whole binding on the perspective, filter the context instead ({@code InputContextDef}'s
         * perspective): a context that is not live does not bind the key, so vanilla keeps it. This pin is for a
         * handler that does different things, not one that should not run.
         */
        @OutputPort
        public ViewPerspective perspective;

        /** Which action this waits on — what the host indexes to know whether to run it. */
        public String actionId() {
            return optionValue(ACTION_OPTION, String.class, "");
        }

        /**
         * The value pin follows the referenced asset's declared type, as Unreal's follows
         * {@code UInputAction::ValueType}: a 2D Move publishes a vector that wires straight into a vector input, a
         * button a bool.
         */
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addOutputPort("value", valuePinFor(actionId()))
                    .withDisplayName(Component.translatable("kg.pin.value"))
                    .build();
            // the model takes a node's name once, before any option is set — hand it over again
            var model = getNodeModel();
            if (model != null) {
                model.setTitle(getDisplayName());
            }
        }

        /**
         * "Input Action: Jump" — the action in the title, as Unreal titles this entry by its asset. The option row
         * below it is as narrow as the node, and cut a short name like {@code my_dash} to {@code my_d…}.
         */
        @Override
        public Component getDisplayName() {
            String ref = actionId();
            return ref.isEmpty()
                    ? super.getDisplayName()
                    : Component.translatable("es.node.input_action.title", actionName(ref));
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptInputHost host = hostOf(ctx);
            ActionInstance instance =
                    host == null ? ActionSource.SILENT : host.action(ctx.getOption(ACTION_OPTION, String.class, ""));
            publishValue(ctx::setOutput, instance);
            ctx.setOutput("elapsedSeconds", instance.elapsedSeconds());
            ctx.setOutput("triggeredSeconds", instance.triggeredSeconds());
            publishPerspective(ctx::setOutput);

            // this frame's transition: the handler runs on the frame the action does something. What survives to the
            // simulation tick is decided by what the handler wrote into the frame cache (IntentFrames)
            List<String> fired = new ArrayList<>(2);
            // Unreal's order: whatever a press sets up runs before whatever the held state does with it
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

    /** The exec pins, in the order to run them when several fire at once. */
    private static final List<TriggerEvent> PIN_ORDER = List.of(
            TriggerEvent.STARTED,
            TriggerEvent.TRIGGERED,
            TriggerEvent.ONGOING,
            TriggerEvent.CANCELED,
            TriggerEvent.COMPLETED);

    private static final Map<TriggerEvent, String> PIN_NAMES = Map.of(
            TriggerEvent.STARTED, "started",
            TriggerEvent.TRIGGERED, "triggered",
            TriggerEvent.ONGOING, "ongoing",
            TriggerEvent.CANCELED, "canceled",
            TriggerEvent.COMPLETED, "completed");

    /**
     * The perspective pin. The event node, {@link SwitchOnViewPerspective}'s unwired case and
     * {@link ActionSource#viewPerspective} all read the same measurement, so a graph cannot disagree with itself.
     */
    private static void publishPerspective(BiConsumer<String, Object> sink) {
        sink.accept("perspective", ActionSource.Holder.get().perspective());
    }

    /**
     * Publishes an action's value on the {@code value} pin in the shape the pin was defined with. Takes the sink as a
     * function because the two callers sit on opposite sides of KilaGraph's exec/eval split ({@code ExecContext} and
     * {@code EvalContext} share no supertype); two copies could drift, publishing a bool as a float on one path.
     */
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

    /** Option id, spelled once for every node and host that reads it. */
    public static final String ACTION_OPTION = "action";

    /**
     * The "which Input Action" row: {@code InspectorFields.assetRef}, the same picker as a component's
     * {@code @ESAssetRef} field (selector dialog, preview, drag from the Resources panel). It stores the asset's
     * library path, not a typed-in id, where a typo was indistinguishable from an action that never fires.
     *
     * <p>Defined in code because an annotation cannot carry a custom configurator — KilaGraph's convention
     * ("annotations are sugar, code is the API"), and the hook {@code CastNode} uses for its type picker.
     *
     * <p>The name on the option and none on the picker: the node draws the option's name beside the row, and the
     * graph's Inspector panel labels the row with it — with the name on the picker instead, the panel showed a bare
     * value.
     */
    static void defineActionOption(IOptionDefinitionContext ctx) {
        ctx.addOption(ACTION_OPTION, TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.node.option.action"))
                .withDefaultValue("")
                .withConfigurable(
                        (value, type) -> IConfigurable.create(group -> group.addConfigurator(InspectorFields.assetRef(
                                "",
                                ESAssetKinds.INPUT_ACTION,
                                () -> value.getValue() instanceof String ref ? ref : "",
                                value::setValue))))
                .build();
    }

    /**
     * An action as a title names it: a registered one by its name in the language ({@code es_jump} reads "Jump"),
     * a file by its name without the folders and extension.
     */
    static Component actionName(String ref) {
        String key = "es.registered."
                + RegistryRefs.bareId(ref).toLowerCase(Locale.ROOT).replace(':', '.');
        return Language.getInstance().has(key)
                ? Component.translatable(key)
                : Component.literal(DebugText.shortId(RegistryRefs.bareId(ref)));
    }

    /**
     * The pin type an action's value arrives on, read from the asset. {@code FLOAT} for a reference this side cannot
     * resolve (a dedicated server, an unassigned asset); the pin is redefined when the option changes.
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
     * What another action is worth right now — Unreal's {@code GetInputActionValue}. For asking about a different
     * action from inside a handler ("on Jump triggered, if Sprint is held, jump further"); a pull, because that
     * question has no event of its own. Typed from the asset ({@link #valuePinFor}).
     *
     * <p>Reported whatever the action is doing: a hold halfway through has a value. Whether it fired is which exec pin
     * ran.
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
            ctx.addOutputPort("value", valuePinFor(optionValue(ACTION_OPTION, String.class, "")))
                    .withDisplayName(Component.translatable("kg.pin.value"))
                    .build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            Aim aim = aimOf(ctx, "Get Action Value");
            String id = ctx.getOption(ACTION_OPTION, String.class, "");
            ActionInstance instance =
                    aim == null ? ActionSource.SILENT : aim.host().action(id);
            publishValue(ctx::setOutput, instance);
            ctx.setOutput("magnitude", instance.value().magnitude());
        }
    }

    // Elsewhere, as script functions: Get / Add Control Rotation on ControllerComponent (doc 47), as Unreal's
    // GetControlRotation / AddYawInput are on the controller; Get Action Elapsed / Triggered Seconds for another action
    // on the input component; Get View Perspective on ActionSource (doc 47), with no target pin because the perspective
    // is the machine's, not a body's

    /**
     * One exec output per perspective — Unreal's {@code Switch on Enum}. A switch rather than a boolean and a Branch:
     * the answers are exhaustive and named, and "either detached view" is two outputs into one chain, as Unreal's
     * graphs say it.
     *
     * <p>Unwired, it reads the perspective itself (the event node's measurement), so a Tick handler needs one node.
     *
     * <p>{@code none} is not padding: a server-side graph, a fixture and an editor document have no camera, and taking
     * the first branch there would put first-person behaviour on a dedicated server.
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
            ctx.flow(
                    switch (value) {
                        case FIRST_PERSON -> "firstPerson";
                        case THIRD_PERSON_BACK -> "thirdPersonBack";
                        case THIRD_PERSON_FRONT -> "thirdPersonFront";
                        case NONE -> "none";
                    });
        }
    }

    // ---- writers ----

    /**
     * Set Movement Input — writes fields of one input block into the request. Unreal's
     * {@code Set Members in <input struct>} then {@code Add Data To Collection}, inside a pawn's
     * {@code OnProduceInputInBlueprint}.
     *
     * <p>Two options, because both decide which pins there are:
     *
     * <ul>
     *   <li>{@code input}: which block ({@link MoveIntentBlockType}) — the character's, or one another feature
     *       declared, from a list the movers' declarations narrow ({@link MoveInputDocs#blockPicker}).
     *   <li>{@code fields}: which of its fields ({@link MoveInputField}), ticked in the Inspector as in Unreal's Set
     *       Members and kept by qualified id ({@link MoveIntentBlockType#fieldsNamed}). Each ticked field is a typed
     *       pin ({@link #pinId}); ticked is written, zero included, unticked is left alone.
     * </ul>
     *
     * <p>Nothing about any one input is written here: pins, names, meaning and how two writes combine are the block's
     * declaration, so a block another mod registers is on this node with no node written for it. It replaced seven
     * nodes, three of which took a name as a string ({@code "JUMP"}, {@code "es:prone"}, {@code "es:flying"}) where a
     * typo silently did nothing.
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
         * What {@code fields} ticks of {@code type} — {@link MoveIntentBlockType#fieldsNamed}. By qualified id, so
         * after the input changes, the old block's fields are left out rather than ticking same-named fields of the
         * new one; a field the block no longer declares drops off rather than breaking the node.
         */
        static List<MoveInputField> fieldsOf(@Nullable MoveIntentBlockType<?> type, String fields) {
            return type == null ? List.of() : type.fieldsNamed(fields);
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            ctx.addOption(INPUT_OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.empty())
                    .withDefaultValue(DEFAULT_INPUT)
                    .withConfigurable((value, type) ->
                            IConfigurable.create(group -> group.addConfigurator(MoveInputDocs.blockPicker(
                                    () -> value.getValue() instanceof String id ? id : "", value::setValue))))
                    .build();
            // the checklist reads the block live and rebuilds itself: picking another block changes a value, not the
            // set of options, so the Inspector would keep the old rows. Named, because the Inspector labels an
            // option's rows with its name, and an empty one erased the checklist's
            ctx.addOption(FIELDS_OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.translatable("es.move_input.picker.fields"))
                    .withDefaultValue("")
                    .withConfigurable((value, type) ->
                            IConfigurable.create(group -> group.addConfigurator(MoveInputDocs.fieldChecklist(
                                    () -> optionValue(INPUT_OPTION, String.class, DEFAULT_INPUT),
                                    () -> value.getValue() instanceof String ids ? ids : "",
                                    value::setValue))))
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
                        port.withDefaultValue(
                                declared instanceof Vector2f vector
                                        ? new Vector2f(vector)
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

        /**
         * "Set Movement Input (Character Input: Jump, Crouch)" — the node's own name, as Add Node lists it, then the
         * block and what this node sets of it.
         */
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
            return Component.translatable("es.move_input.title.fields", Component.translatable(type.labelKey()), names);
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
                throw new IllegalArgumentException(
                        field + " has " + field.pins().size() + " pins — name the one");
            }
            return pinId(field, field.pins().get(0));
        }

        /**
         * Says once that the saved node names a block nothing registers, or a field its block no longer declares — a
         * graph saved against another mod set or version. Either writes nothing; silence would look like the input was
         * read and ignored.
         */
        private static void warnIfUnknown(
                String input, @Nullable MoveIntentBlockType<?> type, String ticked, List<MoveInputField> picked) {
            if (type == null) {
                WarnOnce.warn(
                        "move-input-block:" + input,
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
                    WarnOnce.warn(
                            "move-input-field:" + id,
                            "Set Movement Input writes '{}', which {} no longer "
                                    + "declares — that field writes nothing.",
                            id,
                            type.id());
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
         * request, but nothing there acts on it. Not in Unreal, whose modes declare nothing, so it cannot tell.
         */
        private static void warnIfUnread(ScriptInputHost host, MoveIntentBlockType<?> type) {
            String key = unreadKey(type);
            if (WarnOnce.said(key)) {
                return;
            }
            Set<MoveIntentBlockType<?>> reads = host.inputBlocksRead();
            if (reads != null && !reads.contains(type)) {
                WarnOnce.warn(
                        key,
                        "Set Movement Input wrote '{}', and the mover it steers reads nothing from it "
                                + "(it reads {}) — the request carries it and nothing acts on it.",
                        type.id(),
                        reads.stream().map(MoveIntentBlockType::id).toList());
            }
        }

        /** The {@link WarnOnce} key {@link #warnIfUnread} says a block under — public so that it can be asserted. */
        public static String unreadKey(MoveIntentBlockType<?> type) {
            return "move-input-unread:" + type.id();
        }
    }
}
