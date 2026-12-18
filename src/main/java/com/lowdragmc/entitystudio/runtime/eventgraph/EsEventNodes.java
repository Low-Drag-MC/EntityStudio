package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.Option;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2d;
import org.joml.Vector2f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector4d;
import org.joml.Vector4f;

/**
 * The nodes an Event Graph needs that a general-purpose blueprint library has no reason to have.
 *
 * <p>KilaGraph brings the arithmetic, comparison, logic, conversion, control-flow and vector nodes, plus strings,
 * lists, maps and read-only world access. What is left here is the part genuinely about animation: the entries,
 * damped tracking, previous-frame edges, and the blueprint's parameter block.
 *
 * <p>Everything reaches the host through {@link EsEvalEnvironment}, never through {@code VariableStore}. ABP variables
 * live in one place — {@link AnimGraphInstance}'s {@code float[]} — because that block is the ABI the pose graph and
 * the transition rules read (design doc README §4.1). Routing them through KilaGraph's {@code Map<String, Object>}
 * would box every value every frame and create a second place to declare a variable.
 *
 * <p>Every node tolerates a null instance: the editor evaluates pins to draw them long before an entity exists, so "no
 * host" is a normal state that yields the declared default, not an exception.
 */
public final class EsEventNodes {

    /** Group id shared by every node here, so they sort together in the node library. */
    private static final String GROUP = "es_anim";

    private EsEventNodes() {}

    /** Class-load trigger; the registry scan finds the nested classes by annotation. */
    public static void init() {}

    @Nullable
    private static AnimGraphInstance instanceOf(EvalContext ctx) {
        EsEvalEnvironment env = EsEvalEnvironment.of(ctx.getExecutor());
        return env == null ? null : env.instance();
    }

    @Nullable
    private static AnimGraphInstance instanceOf(ExecContext ctx) {
        EsEvalEnvironment env = EsEvalEnvironment.of(ctx.getExecutor());
        return env == null ? null : env.instance();
    }

    // ---- entry

    /**
     * Where an update starts — Unreal's {@code Event Blueprint Update Animation}.
     *
     * <p>Fixed and undeletable ({@link EsEventGraph#isFixedNode}): "where does this start" is not a question an author
     * should be able to answer with "nowhere". KilaGraph's own {@code EntryNode} would do for the exec pin alone, but
     * it publishes no data, and the delta has to come from somewhere an author can wire.
     */
    @NodeAttribute(name = "es_event_entry", group = GROUP, graphTypes = EsEventGraph.class)
    public static class Entry extends AnnotatedNode {

        @ExecOutputPort
        public ExecutionFlow next;
        /** Seconds owed to this run — see {@link EsEvalEnvironment#deltaSeconds()}. */
        @OutputPort
        public float deltaTime;

        @Override
        public void execute(ExecContext ctx) {
            EsEvalEnvironment env = EsEvalEnvironment.of(ctx.getExecutor());
            ctx.setOutput("deltaTime", env == null ? 0f : env.deltaSeconds());
            ctx.flow("next");
        }
    }

    /**
     * Runs once as the blueprint's instance is built, before its first update — Unreal's {@code Event Blueprint
     * Initialize Animation}. In an editor's preview too, as Unreal's.
     */
    @NodeAttribute(name = "es_event_initialize_animation", group = GROUP, graphTypes = EsEventGraph.class)
    public static class InitializeAnimation extends AnnotatedNode {

        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            ctx.flow("next");
        }
    }

    /**
     * Runs after each frame's pose was evaluated, on the game thread — Unreal's {@code Event Blueprint Post Evaluate
     * Animation}.
     */
    @NodeAttribute(name = "es_event_post_evaluate_animation", group = GROUP, graphTypes = EsEventGraph.class)
    public static class PostEvaluateAnimation extends AnnotatedNode {

        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            ctx.flow("next");
        }
    }

    /**
     * Runs once, after Initialize Animation, as its linked layers are first linked — Unreal's {@code Event Blueprint
     * Linked Animation Layers Initialized}, the place Unreal asks linked layer operations to be made from.
     */
    @NodeAttribute(name = "es_event_linked_layers_initialized", group = GROUP, graphTypes = EsEventGraph.class)
    public static class LinkedAnimationLayersInitialized extends AnnotatedNode {

        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            ctx.flow("next");
        }
    }

    /**
     * What the four notify entries have in common, for {@link EsEventGraph#notifyHandlers} to index them by: which name
     * they listen for and which moment they are entered on.
     */
    public interface NotifyEntry {
        /** Which notify name this reacts to; empty matches all of them. */
        String notifyFilter();

        NotifyPhase phase();
    }

    @Nullable
    private static NotifyFire fireOf(ExecContext ctx) {
        EsEvalEnvironment env = EsEvalEnvironment.of(ctx.getExecutor());
        return env == null ? null : env.currentFire();
    }

    /** The pin every notify entry publishes. Null is normal — see {@link OnAnimNotify}. */
    private static void publishNotify(ExecContext ctx, @Nullable NotifyFire fire) {
        ctx.setOutput("name", fire == null ? "" : fire.name());
    }

    /**
     * Runs when a point notify fires — Unreal's {@code AnimNotify_<Name>} event node.
     *
     * <p>The only thing that makes a named notify an author places in the clip editor do anything. Unreal dispatches a
     * named notify by looking for a function called {@code AnimNotify_<Name>} on the AnimInstance
     * ({@code UAnimInstance::TriggerSingleAnimNotify}); the same idea with the name in an option instead of in the
     * identifier, because a node's title is not something an author should have to spell twice.
     *
     * <p>Named notifies only ({@code es:notify}). A notify of another type — a sound, a script, a montage notify — runs
     * its own code and never reaches this graph, as in Unreal. A notify's settings are that type's fields, so there is
     * no arguments pin here: a footstep that wants a surface is a named notify per surface, or a script notify with a
     * field.
     *
     * <p>Not fixed and not unique: unlike {@link Entry}, the author places it as many times as there are notifies to
     * react to.
     *
     * <p>An empty {@code notify} matches every notify, which is what {@link #name} is for: one handler that switches on
     * the name. A non-empty one is compared exactly — no prefixes, no case folding — because a notify that fires for a
     * name the author did not write is worse than one that never fires.
     *
     * <p>On the game thread, after the frame's animation work has been joined, never from inside the pose walk. See
     * {@code AnimGraphInstance.dispatchNotifies}.
     */
    @NodeAttribute(name = "es_on_anim_notify", group = GROUP, graphTypes = EsEventGraph.class)
    public static class OnAnimNotify extends AnnotatedNode implements NotifyEntry {

        /** Which notify name this reacts to; empty matches all of them. */
        @Option(display = "es.option.notify")
        public String notify = "";

        @ExecOutputPort
        public ExecutionFlow next;
        /** The name that fired — the useful half when the filter is left empty. */
        @OutputPort
        public String name = "";

        @Override
        public String notifyFilter() {
            return optionValue("notify", String.class, "");
        }

        @Override
        public NotifyPhase phase() {
            return NotifyPhase.POINT;
        }

        @Override
        public void execute(ExecContext ctx) {
            // null is normal: the editor pulls these pins to draw them long before any entity exists
            publishNotify(ctx, fireOf(ctx));
            ctx.flow("next");
        }
    }

    /**
     * Runs when the playhead enters a state notify's window — Unreal's {@code UAnimNotifyState::NotifyBegin}, as a
     * named entry.
     *
     * <p>Unreal has no named form of a state (a window needs a {@code NotifyStateClass}); ours do, because the
     * commonest thing an Animation Blueprint wants from a window — "set a variable while this is true" — should not
     * need a script asset (doc 24 §3.4).
     */
    @NodeAttribute(name = "es_on_anim_notify_state_begin", group = GROUP, graphTypes = EsEventGraph.class)
    public static class OnAnimNotifyStateBegin extends AnnotatedNode implements NotifyEntry {

        @Option(display = "es.option.notify")
        public String notify = "";

        @ExecOutputPort
        public ExecutionFlow next;

        @OutputPort
        public String name = "";
        /** How long the window is, in the clip's seconds. */
        @OutputPort
        public float totalDuration;

        @Override
        public String notifyFilter() {
            return optionValue("notify", String.class, "");
        }

        @Override
        public NotifyPhase phase() {
            return NotifyPhase.BEGIN;
        }

        @Override
        public void execute(ExecContext ctx) {
            var fire = fireOf(ctx);
            publishNotify(ctx, fire);
            ctx.setOutput("totalDuration", fire == null ? 0f : fire.totalDuration());
            ctx.flow("next");
        }
    }

    /**
     * Runs every dispatch the playhead is inside a state notify's window — Unreal's {@code NotifyTick}. Once per frame
     * on a client; once per tick on a server.
     */
    @NodeAttribute(name = "es_on_anim_notify_state_tick", group = GROUP, graphTypes = EsEventGraph.class)
    public static class OnAnimNotifyStateTick extends AnnotatedNode implements NotifyEntry {

        @Option(display = "es.option.notify")
        public String notify = "";

        @ExecOutputPort
        public ExecutionFlow next;

        @OutputPort
        public String name = "";
        /** Seconds since the previous dispatch. */
        @OutputPort
        public float frameDelta;

        @Override
        public String notifyFilter() {
            return optionValue("notify", String.class, "");
        }

        @Override
        public NotifyPhase phase() {
            return NotifyPhase.TICK;
        }

        @Override
        public void execute(ExecContext ctx) {
            var fire = fireOf(ctx);
            publishNotify(ctx, fire);
            ctx.setOutput("frameDelta", fire == null ? 0f : fire.frameDelta());
            ctx.flow("next");
        }
    }

    /**
     * Runs when the playhead leaves a state notify's window, or the animation stops inside it — Unreal's
     * {@code NotifyEnd}. {@link #reachedEnd} tells the two apart.
     */
    @NodeAttribute(name = "es_on_anim_notify_state_end", group = GROUP, graphTypes = EsEventGraph.class)
    public static class OnAnimNotifyStateEnd extends AnnotatedNode implements NotifyEntry {

        @Option(display = "es.option.notify")
        public String notify = "";

        @ExecOutputPort
        public ExecutionFlow next;

        @OutputPort
        public String name = "";
        /** True when the window was played through; false when it was cut short. */
        @OutputPort
        public boolean reachedEnd;

        @Override
        public String notifyFilter() {
            return optionValue("notify", String.class, "");
        }

        @Override
        public NotifyPhase phase() {
            return NotifyPhase.END;
        }

        @Override
        public void execute(ExecContext ctx) {
            var fire = fireOf(ctx);
            publishNotify(ctx, fire);
            ctx.setOutput("reachedEnd", fire != null && fire.reachedEnd());
            ctx.flow("next");
        }
    }

    // ---- parameter block access

    /**
     * Reads an ABP variable. The output pin follows the variable's declared type — a vector pin for a Vector3, whatever
     * {@link EsTypeHandles} minted for a width-4 one — so a wider variable does not silently arrive as its first
     * component.
     */
    @NodeAttribute(name = "es_get_variable", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetVariable extends AnnotatedNode {

        @Option
        public String var = "";

        /** Which variable this reads. */
        public String variableName() {
            return optionValue("var", String.class, "");
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addOutputPort("out", pinTypeFor(this, optionValue("var", String.class, "")))
                    .withDisplayName(Component.translatable("kg.pin.out"));
        }

        @Override
        public void evaluate(EvalContext ctx) {
            String name = ctx.getOption("var", String.class, "");
            AnimGraphInstance instance = instanceOf(ctx);
            if (instance == null
                    || !publish(
                            ctx, instance, instance.binding().graph().params().indexOf(name))) {
                ctx.setOutput("out", 0f);
            }
        }
    }

    /**
     * Publishes a variable, by its index in the instance's table, on {@code out}, shaped as its pin carries it; false,
     * publishing nothing, for {@code -1}. A reference goes out of its own lane, having no parameter slot. A number goes
     * out as a primitive: this is read every frame, and boxing it is an allocation per read.
     */
    private static boolean publish(EvalContext ctx, AnimGraphInstance instance, int variable) {
        if (variable < 0) {
            return false;
        }
        ParameterTable params = instance.binding().graph().params();
        VarType type = params.type(variable);
        if (type.isReference()) {
            // null published as null: a reference pointing at nothing has to arrive downstream as nothing, or a reader
            // falls back to a default and the graph quietly reads the wrong object
            ctx.setOutput("out", instance.getRef(params.refIndexOf(variable)));
            return true;
        }
        int slot = params.slotOf(variable);
        // a boolean lives in the block as 0/1, but its pin is BOOL and every consumer downstream (KilaGraph's Branch
        // above all) asks for a real Boolean: a float would coerce to nothing and take the false arm
        if (type.widget() == VarType.Widget.BOOLEAN) {
            ctx.setOutput("out", (Object) (instance.getParam(slot) > 0.5f));
            return true;
        }
        switch (type.width()) {
            case 2 -> ctx.setOutput("out", (Object) new Vector2f(instance.getParam(slot), instance.getParam(slot + 1)));
            case 3 ->
                ctx.setOutput("out", (Object) new Vector3f(
                        instance.getParam(slot), instance.getParam(slot + 1), instance.getParam(slot + 2)));
            case 4 ->
                ctx.setOutput("out", (Object) new Vector4f(
                        instance.getParam(slot), instance.getParam(slot + 1),
                        instance.getParam(slot + 2), instance.getParam(slot + 3)));
            default -> ctx.setOutput("out", instance.getParam(slot));
        }
        return true;
    }

    /** What a pin of {@code type} carries when there is nothing to read: the type's zero, nothing for a reference. */
    @Nullable
    private static Object zeroOf(@Nullable VarType type) {
        if (type == null || type.isReference()) {
            return null;
        }
        if (type.widget() == VarType.Widget.BOOLEAN) {
            return false;
        }
        return switch (type.width()) {
            case 2 -> new Vector2f();
            case 3 -> new Vector3f();
            case 4 -> new Vector4f();
            default -> 0f;
        };
    }

    /**
     * Reads a variable of the main blueprint — the one this blueprint's layers are linked into, which worked it out
     * earlier in the same update. So a weapon's layers reuse what the body already knows (how fast it moves, which way
     * it looks) instead of working it out again. The {@code blueprint} option names the main blueprint, the
     * {@code var} option is then a list of its variables, and the pin takes the chosen one's type. {@code found} is
     * false, and the value its type's zero, when the blueprint it actually runs under has no such variable. Run on its
     * own (previewed in its editor) a blueprint is its own main.
     *
     * @implNote Unreal's {@code Get Main Anim Instance}, cast to the main blueprint's class, then that class's variable:
     *           the cast folded into the node, as {@code es_get_script_variable} folds {@code Cast To BP_X}. Matched
     *           by name at run time rather than refused for another class, so the same overlay works under a copy of
     *           the main blueprint.
     */
    @NodeAttribute(name = "es_get_main_variable", group = GROUP, graphTypes = EsEventGraph.class)
    public static class GetMainVariable extends AnnotatedNode {

        public static final String BLUEPRINT_OPTION = "blueprint";
        public static final String VARIABLE_OPTION = "var";

        @OutputPort
        public boolean found;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            ctx.addOption(BLUEPRINT_OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.translatable("es.node.option.main_blueprint"))
                    .withDefaultValue("")
                    .withConfigurable((value, type) ->
                            IConfigurable.create(group -> group.addConfigurator(InspectorFields.assetRef(
                                    "",
                                    ESAssetKinds.BLUEPRINT,
                                    () -> value.getValue() instanceof String ref ? ref : "",
                                    value::setValue))))
                    .build();
            ctx.addOption(VARIABLE_OPTION, TypeHandles.STRING)
                    .withDisplayName(Component.translatable("es.node.option.variable"))
                    .withDefaultValue("")
                    .withConfigurable((value, type) -> IConfigurable.create(group -> {
                        List<String> names = new ArrayList<>(
                                BlueprintVariables.declared(optionValue(BLUEPRINT_OPTION, String.class, ""))
                                        .keySet());
                        Supplier<String> current = () -> value.getValue() instanceof String s ? s : "";
                        // a free field while the blueprint cannot be read, so a node naming one not loaded here is
                        // not emptied
                        if (names.isEmpty()) {
                            group.addConfigurator(new StringConfigurator("", current, value::setValue, "", false));
                        } else {
                            group.addConfigurator(new SelectorConfigurator<>(
                                    "", current, value::setValue, "", false, names, Function.identity()));
                        }
                    }))
                    .build();
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            VarType type = declaredType();
            // redefined whenever an option changes: the type a missing variable is zero of has moved with it
            pinType = type;
            pinTypeKnown = true;
            mismatchWarned = false;
            ctx.addOutputPort("out", type == null ? TypeHandles.UNKNOWN : EsTypeHandles.forVarType(type))
                    .withDisplayName(Component.translatable("kg.pin.out"));
        }

        @Nullable
        private VarType declaredType() {
            return BlueprintVariables.typeOf(
                    optionValue(BLUEPRINT_OPTION, String.class, ""), optionValue(VARIABLE_OPTION, String.class, ""));
        }

        /**
         * The pin's type as last looked up — what a missing variable is the zero of, and what the main blueprint's
         * variable has to be: looking it up reads the asset library, which a node evaluated every frame must not do
         * every frame.
         */
        @Nullable
        private volatile VarType pinType;

        private volatile boolean pinTypeKnown;

        /** Kept on the node so a mismatch read every frame builds no message after the first. */
        private volatile boolean mismatchWarned;

        @Override
        public void evaluate(EvalContext ctx) {
            AnimGraphInstance instance = instanceOf(ctx);
            String name = ctx.getOption(VARIABLE_OPTION, String.class, "");
            if (!pinTypeKnown) {
                pinType = declaredType();
                pinTypeKnown = true;
            }
            AnimGraphInstance main = instance == null ? null : instance.mainInstance();
            boolean declared = main != null && publish(ctx, main, ofPinType(main, name));
            ctx.setOutput("found", declared);
            if (!declared) {
                ctx.setOutput("out", zeroOf(pinType));
            }
        }

        /**
         * The main blueprint's variable, {@code -1} when it has none of the type the pin was made for. One of another
         * type (an overlay written for a blueprint whose variable is a vector, run under one where the same name is a
         * number) is not found: its value is not what the pin's readers take. Any type while the pin's blueprint cannot
         * be read here.
         */
        private int ofPinType(AnimGraphInstance main, String name) {
            ParameterTable table = main.binding().graph().params();
            int variable = table.indexOf(name);
            VarType pin = pinType;
            if (variable < 0 || pin == null || pin.equals(table.type(variable))) {
                return variable;
            }
            if (!mismatchWarned) {
                mismatchWarned = true;
                WarnOnce.warn(
                        "main-variable-type-" + name + "/" + pin + "/" + table.type(variable),
                        "Get Main Variable reads '%s' as %s, but the main blueprint declares it %s; not found",
                        name,
                        pin,
                        table.type(variable));
            }
            return -1;
        }
    }

    /**
     * Writes an ABP variable — the statement the whole graph exists to produce.
     *
     * <p>A statement after it reads the write through any {@code Get} of the variable: a pure node is worked out again
     * for each exec node that reads it (KilaGraph, as Unreal). What still needs telling is the blackboard's copy
     * ({@link EsEventGraph#variableWritten}).
     */
    @NodeAttribute(name = "es_set_variable", group = GROUP, graphTypes = EsEventGraph.class)
    public static class SetVariable extends AnnotatedNode {

        @Option
        public String var = "";

        @ExecInputPort
        public ExecutionFlow trigger;

        @ExecOutputPort
        public ExecutionFlow next;

        /** Which variable this writes — the counterpart of {@link GetVariable#variableName()}. */
        public String variableName() {
            return optionValue("var", String.class, "");
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addInputPort("value", pinTypeFor(this, optionValue("var", String.class, "")))
                    .withDisplayName(Component.translatable("kg.pin.value"));
        }

        @Override
        public void execute(ExecContext ctx) {
            String name = ctx.getOption("var", String.class, "");
            AnimGraphInstance instance = instanceOf(ctx);
            if (instance != null && !name.isEmpty()) {
                int refIndex = instance.refIndex(name);
                if (refIndex >= 0) {
                    // a reference has no authored value, so this is how one gets set from inside a graph (pick a
                    // target, follow whoever hit me). Stored as handed over: the pin is typed from the variable's own
                    // value class and every reader casts, so a wrong object reads as nothing wherever it is used
                    instance.setRef(refIndex, ctx.getInputRaw("value"));
                    EsEventGraph.variableWritten(ctx.getExecutor(), name);
                    ctx.flow("next");
                    return;
                }
                int slot = instance.paramIndex(name);
                if (slot >= 0) {
                    var params = instance.binding().graph().params();
                    int variable = params.indexOf(name);
                    if (variable >= 0 && params.type(variable).widget() == VarType.Widget.BOOLEAN) {
                        // symmetric with GetVariable: the wire carries a Boolean, the block stores 0/1
                        instance.setParamRaw(slot, ctx.getBool("value", false) ? 1f : 0f);
                        EsEventGraph.variableWritten(ctx.getExecutor(), name);
                        ctx.flow("next");
                        return;
                    }
                    int width = params.widthOf(name);
                    if (width > 1) {
                        Object raw = ctx.getInputRaw("value");
                        for (int c = 0; c < width; c++) {
                            instance.setParamRaw(slot + c, componentOf(raw, c));
                        }
                    } else {
                        instance.setParamRaw(slot, ctx.getFloat("value", 0f));
                    }
                    EsEventGraph.variableWritten(ctx.getExecutor(), name);
                }
            }
            ctx.flow("next");
        }
    }

    // ---- cross-frame state

    /**
     * What a node that remembers keeps between runs, made once per node so a step allocates nothing.
     *
     * <p>It steps once per run, however many times it is read. A pure node is worked out again for each exec node that
     * reads it (KilaGraph, as Unreal), and the end-of-run sweep reads every one of these besides
     * ({@code EsEventGraph.statefulOutputs}); a memory stepped on every read would move twice in a frame that read it
     * twice — a curve that converges to the right value along the wrong path. So the first read of a run steps and
     * keeps its answer, and every later read in that run gets the same. Memory lives in the executor's node state: per
     * entity, and kept across {@code executeFrom} calls.
     */
    static final class Memory {
        float value;
        boolean seeded;
        float out;
        private long run = Long.MIN_VALUE;

        static Memory of(EvalContext ctx, AnnotatedNode node) {
            Map<String, Object> state =
                    ctx.getExecutor().nodeState(node.getNodeModel().getUid());
            if (state.get("memory") instanceof Memory memory) {
                return memory;
            }
            Memory memory = new Memory();
            state.put("memory", memory);
            return memory;
        }

        /** Whether this is the run's first read, the one that steps; outside a run every read is. */
        boolean firstReadOf(@Nullable EsEvalEnvironment env) {
            if (env == null) {
                return true;
            }
            long now = env.run();
            if (run == now) {
                return false;
            }
            run = now;
            return true;
        }
    }

    /**
     * Eases {@code current} toward {@code target} — Unreal's {@code FInterp To}. The alpha is {@code clamp(rate × dt)},
     * so the accumulated delta of a run skipped by Update Rate Optimization lands on the same curve as running every
     * frame. One step per run ({@link Memory}).
     */
    @NodeAttribute(name = "es_interp_to", group = GROUP, graphTypes = EsEventGraph.class)
    public static class InterpTo extends AnnotatedNode {

        @InputPort
        public float target;
        /** Named and defaulted to match the node this replaced — a graph's feel is in this number. */
        @InputPort
        public float rate = 10f;

        @OutputPort
        public float out;

        @Override
        public void evaluate(EvalContext ctx) {
            EsEvalEnvironment env = EsEvalEnvironment.of(ctx.getExecutor());
            Memory memory = Memory.of(ctx, this);
            if (memory.firstReadOf(env)) {
                float target = ctx.getFloat("target", 0f);
                float speed = ctx.getFloat("rate", 10f);
                float dt = env == null ? 0f : env.deltaSeconds();
                // seeded at zero, not at the target: seeding at the target lands the first update exactly on it and
                // every later one stays there — a node that eases nothing while every "it reached the target"
                // assertion passes. The state slot this replaced also started at zero and eased up
                float current = memory.seeded ? memory.value : 0f;
                float alpha = Math.min(1f, Math.max(0f, speed * dt));
                float next = current + (target - current) * alpha;
                // a NaN reaching the memory is permanent (every later frame computes from it), and a NaN target is one
                // divide by zero or one normalize of a zero vector upstream away. Holding the last good value degrades
                // to "stopped easing" instead of "this character is broken until it despawns"
                if (Float.isFinite(next)) {
                    memory.value = next;
                    memory.seeded = true;
                    memory.out = next;
                } else {
                    memory.out = current;
                }
            }
            ctx.setOutput("out", memory.out);
        }
    }

    /**
     * The value this pin had on the previous run — the edge detector every "did it just change" question is built
     * from. One step per run ({@link Memory}): a second read in the same run is not a later run, and must not hand out
     * what the first read just remembered.
     */
    @NodeAttribute(name = "es_previous_value", group = GROUP, graphTypes = EsEventGraph.class)
    public static class PreviousValue extends AnnotatedNode {

        @InputPort
        public float value;

        @OutputPort
        public float out;

        @Override
        public void evaluate(EvalContext ctx) {
            Memory memory = Memory.of(ctx, this);
            if (memory.firstReadOf(EsEvalEnvironment.of(ctx.getExecutor()))) {
                float value = ctx.getFloat("value", 0f);
                memory.out = memory.seeded ? memory.value : value;
                memory.value = value;
                memory.seeded = true;
            }
            ctx.setOutput("out", memory.out);
        }
    }

    // ---- not here
    //
    //      Vector arithmetic is KilaGraph's (com.lowdragmc.kilagraph.blueprint.nodes.vector): "add two vectors"
    //      belongs beside "add two floats", and a second set here would mean two pin types for the same three floats
    //      that look identical and refuse to connect.
    //
    //      The mover's state, Get Curve Value, Calculate Direction and the degree-based trigonometry are script
    //      members (doc 47 §12) — MovementComponent, AnimationBlueprintRun, AnimationLibrary, MathLibrary — so a mod's
    //      own component shows up in this graph the way ours do, without a node class. What is left here is what a
    //      member cannot be: entries, the parameter block, and nodes that remember across updates.

    // ---- shared helpers

    /**
     * Component {@code c} of what is behind a pin, whatever width it carries; 0 past its width.
     *
     * <p>Vector operations are width-polymorphic — the reason {@code VarType} is a registry rather than an enum — and a
     * mod's width-4 type has to work in the same nodes a Vector3 does. Reading components rather than casting to
     * {@code Vector3f} keeps that true: a cast would silently drop the fourth. One at a time, so a vector written every
     * frame allocates nothing.
     */
    private static float componentOf(Object raw, int c) {
        return switch (raw) {
            case Vector4f v -> c < 4 ? v.get(c) : 0f;
            case Vector3f v -> c < 3 ? v.get(c) : 0f;
            case Vector2f v -> c < 2 ? v.get(c) : 0f;
            // a double one narrows, as a double variable does (EsVarTypes)
            case Vector4d v -> c < 4 ? (float) v.get(c) : 0f;
            case Vector3d v -> c < 3 ? (float) v.get(c) : 0f;
            case Vector2d v -> c < 2 ? (float) v.get(c) : 0f;
            case Number n -> c == 0 ? n.floatValue() : 0f;
            case null, default -> 0f;
        };
    }

    /**
     * The pin type for whatever variable an option names, resolved through the graph's declared variable types.
     *
     * <p>Float when the graph cannot say — a node dropped into a bare preview, or an option naming a variable since
     * renamed. A wrong-but-connectable pin is better than a crash here: the author sees a type mismatch, not a missing
     * node.
     */
    private static TypeHandle pinTypeFor(AnnotatedNode node, String varName) {
        VarType type = EsEventGraph.declaredTypeOf(node, varName);
        return type == null ? TypeHandles.FLOAT : EsTypeHandles.forVarType(type);
    }

    static {
        // a class-load ordering note rather than a behaviour: the vector handle must be the one EntityStudio minted, or
        // KilaGraph's reflection would mint a second Vector3f handle whose identification string differs and whose
        // pins therefore refuse to connect to ours
        EntityStudio.LOGGER.debug("Event Graph node set loaded");
    }
}
