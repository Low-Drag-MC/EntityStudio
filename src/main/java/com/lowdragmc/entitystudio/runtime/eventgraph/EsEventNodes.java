package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.expr.NativeFunction;
import com.lowdragmc.entitystudio.core.animgraph.expr.NativeFunctions;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.Option;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import org.joml.Vector3f;

import java.util.Map;
import net.minecraft.nbt.CompoundTag;

/**
 * The nodes an Event Graph needs that a general-purpose blueprint library has no reason to have.
 *
 * <p>KilaGraph brings the arithmetic, comparison, logic, conversion, control-flow and <b>vector</b>
 * nodes — vectors moved there because "add two vectors" belongs beside "add two floats" — plus
 * strings, lists, maps and read-only world access. What is left for here is the part that is
 * genuinely about animation: <b>damped tracking</b>, <b>previous-frame edges</b>, degrees-based
 * trigonometry, and any notion of the blueprint's <b>parameter block</b>.
 *
 * <p><b>Everything reaches the host through {@link EsEvalEnvironment}, never through
 * {@code VariableStore}.</b> ABP variables live in one place — {@link AnimGraphInstance}'s
 * {@code float[]} — because that block is the ABI the pose graph and the transition rules read
 * (design doc README §4.1). Routing them through KilaGraph's {@code Map<String, Object>} would both
 * box every value every frame and create a second place to declare a variable.
 *
 * <p><b>Every node tolerates a null instance.</b> The editor evaluates pins to draw them long
 * before an entity exists, so "no host" is a normal state that yields the declared default — not
 * an exception.
 */
public final class EsEventNodes {

    /** Group id shared by every node here, so they sort together in the node library. */
    private static final String GROUP = "es_anim";

    private EsEventNodes() {
    }

    /** Class-load trigger; the registry scan finds the nested classes by annotation. */
    public static void init() {
    }

    @org.jetbrains.annotations.Nullable
    private static AnimGraphInstance instanceOf(EvalContext ctx) {
        EsEvalEnvironment env = EsEvalEnvironment.of(ctx.getExecutor());
        return env == null ? null : env.instance();
    }

    @org.jetbrains.annotations.Nullable
    private static AnimGraphInstance instanceOf(ExecContext ctx) {
        EsEvalEnvironment env = EsEvalEnvironment.of(ctx.getExecutor());
        return env == null ? null : env.instance();
    }

    // ---- entry

    /**
     * Where an update starts — Unreal's {@code Event Blueprint Update Animation}.
     *
     * <p>Fixed and undeletable ({@link EsEventGraph#isFixedNode}) because "where does this start" is
     * not a question an author should be able to answer with "nowhere". KilaGraph's own
     * {@code EntryNode} would have done for the exec pin alone, but it publishes no data, and the
     * delta has to come from somewhere an author can wire.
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
     * What the four notify entries have in common, for {@link EsEventGraph#notifyHandlers} to index
     * them by: which name they listen for and which moment they are entered on.
     */
    public interface NotifyEntry {
        /** Which notify name this reacts to; empty matches all of them. */
        String notifyFilter();

        com.lowdragmc.entitystudio.core.notify.NotifyPhase phase();
    }

    @org.jetbrains.annotations.Nullable
    private static com.lowdragmc.entitystudio.core.notify.NotifyFire fireOf(ExecContext ctx) {
        EsEvalEnvironment env = EsEvalEnvironment.of(ctx.getExecutor());
        return env == null ? null : env.currentFire();
    }

    /** The pin every notify entry publishes. Null is normal — see {@link OnAnimNotify}. */
    private static void publishNotify(ExecContext ctx,
                                      @org.jetbrains.annotations.Nullable com.lowdragmc.entitystudio.core.notify.NotifyFire fire) {
        ctx.setOutput("name", fire == null ? "" : fire.name());
    }

    /**
     * Runs when a <b>point</b> notify fires — Unreal's {@code AnimNotify_<Name>} event node.
     *
     * <p>The <b>second</b> way this graph gets entered, and the only thing that makes a named notify
     * an author places in the clip editor do anything. Unreal dispatches a named notify by looking
     * for a function called {@code AnimNotify_<Name>} on the AnimInstance
     * ({@code AnimInstance.cpp:2071-2124}); the same idea with the name in an option instead of in
     * the identifier, because a node's title is not something an author should have to spell twice.
     *
     * <p><b>Named notifies only</b> ({@code es:notify}). A notify of another type — a sound, a
     * script, a montage notify — runs its own code and never reaches this graph, as in Unreal.
     * A notify's settings are that type's fields, so there is no arguments pin here: a footstep
     * that wants a surface is a named notify per surface, or a script notify with a field.
     *
     * <p><b>Not fixed and not unique.</b> Unlike {@link Entry} this is placed by the author, as many
     * times as there are notifies to react to; a graph with none simply never enters here.
     *
     * <p>An empty {@code notify} matches <b>every</b> notify, which is what {@link #name} is for:
     * one handler that switches on the name, for authors who would rather not place ten nodes. A
     * non-empty one is compared exactly — no prefixes, no case folding, because a notify that fires
     * for a name the author did not write is worse than one that never fires.
     *
     * <p><b>On the game thread, after the frame's animation work has been joined</b> — never from
     * inside the pose walk. See {@code AnimGraphInstance.dispatchNotifies}.
     */
    @NodeAttribute(name = "es_on_anim_notify", group = GROUP, graphTypes = EsEventGraph.class)
    public static class OnAnimNotify extends AnnotatedNode implements NotifyEntry {

        /** Which notify name this reacts to; empty matches all of them. */
        @Option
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
        public com.lowdragmc.entitystudio.core.notify.NotifyPhase phase() {
            return com.lowdragmc.entitystudio.core.notify.NotifyPhase.POINT;
        }

        @Override
        public void execute(ExecContext ctx) {
            // Null is normal, not a failure: the editor pulls these pins to draw them long before
            // any entity exists, and every node here has to answer its declared default instead.
            publishNotify(ctx, fireOf(ctx));
            ctx.flow("next");
        }
    }

    /**
     * Runs when the playhead <b>enters</b> a state notify's window — Unreal's
     * {@code UAnimNotifyState::NotifyBegin}, as a named entry.
     *
     * <p>Unreal has no named form of a state (a window needs a {@code NotifyStateClass}); ours do,
     * because the commonest thing an Animation Blueprint wants from a window — "set a variable
     * while this is true" — should not need a script asset (doc 24 §3.4).
     */
    @NodeAttribute(name = "es_on_anim_notify_state_begin", group = GROUP, graphTypes = EsEventGraph.class)
    public static class OnAnimNotifyStateBegin extends AnnotatedNode implements NotifyEntry {

        @Option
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
        public com.lowdragmc.entitystudio.core.notify.NotifyPhase phase() {
            return com.lowdragmc.entitystudio.core.notify.NotifyPhase.BEGIN;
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
     * Runs every dispatch the playhead is <b>inside</b> a state notify's window — Unreal's
     * {@code NotifyTick}. Once per frame on a client; once per tick on a server.
     */
    @NodeAttribute(name = "es_on_anim_notify_state_tick", group = GROUP, graphTypes = EsEventGraph.class)
    public static class OnAnimNotifyStateTick extends AnnotatedNode implements NotifyEntry {

        @Option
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
        public com.lowdragmc.entitystudio.core.notify.NotifyPhase phase() {
            return com.lowdragmc.entitystudio.core.notify.NotifyPhase.TICK;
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
     * Runs when the playhead <b>leaves</b> a state notify's window, or the animation stops inside
     * it — Unreal's {@code NotifyEnd}. {@link #reachedEnd} tells the two apart.
     */
    @NodeAttribute(name = "es_on_anim_notify_state_end", group = GROUP, graphTypes = EsEventGraph.class)
    public static class OnAnimNotifyStateEnd extends AnnotatedNode implements NotifyEntry {

        @Option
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
        public com.lowdragmc.entitystudio.core.notify.NotifyPhase phase() {
            return com.lowdragmc.entitystudio.core.notify.NotifyPhase.END;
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
     * Reads an ABP variable.
     *
     * <p>The output pin follows the variable's declared type, so a Vector3 variable yields a vector
     * pin and a width-4 one yields whatever {@link EsTypeHandles} minted for that width. Typing it
     * from the option rather than fixing it at Float is what stops a wider variable from silently
     * arriving as its first component.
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
                    .withDisplayName(net.minecraft.network.chat.Component.translatable("kg.pin.out"));
        }

        @Override
        public void evaluate(EvalContext ctx) {
            String name = ctx.getOption("var", String.class, "");
            AnimGraphInstance instance = instanceOf(ctx);
            if (instance == null || name.isEmpty()) {
                ctx.setOutput("out", 0f);
                return;
            }
            // The reference lane first: a reference has no parameter slot, so asking for one would
            // fall through to "unknown variable" and publish a float where an object was declared.
            int refIndex = instance.refIndex(name);
            if (refIndex >= 0) {
                // null is published as null rather than swapped for something: a reference pointing
                // at nothing has to arrive downstream AS nothing, or a reader falls back to a
                // default and the graph quietly reads the wrong object.
                ctx.setOutput("out", instance.getRef(refIndex));
                return;
            }
            int slot = instance.paramIndex(name);
            if (slot < 0) {
                ctx.setOutput("out", 0f);
                return;
            }
            var params = instance.binding().graph().params();
            int variable = params.indexOf(name);
            // A boolean lives in the parameter block as 0/1, but its pin is BOOL and every consumer
            // downstream — KilaGraph's Branch above all — asks for a real Boolean. Publishing the
            // float would coerce to nothing and silently take the false arm.
            if (variable >= 0 && params.type(variable).widget() == VarType.Widget.BOOLEAN) {
                ctx.setOutput("out", (Object) (instance.getParam(slot) > 0.5f));
                return;
            }
            int width = params.widthOf(name);
            switch (width) {
                case 2 -> ctx.setOutput("out", (Object) new org.joml.Vector2f(
                        instance.getParam(slot), instance.getParam(slot + 1)));
                case 3 -> ctx.setOutput("out", (Object) new Vector3f(
                        instance.getParam(slot), instance.getParam(slot + 1), instance.getParam(slot + 2)));
                case 4 -> ctx.setOutput("out", (Object) new org.joml.Vector4f(
                        instance.getParam(slot), instance.getParam(slot + 1),
                        instance.getParam(slot + 2), instance.getParam(slot + 3)));
                default -> ctx.setOutput("out", instance.getParam(slot));
            }
        }
    }

    /**
     * Writes an ABP variable — the statement the whole graph exists to produce.
     *
     * <p>A statement after it reads the write, through any {@code Get} of the variable: a pure node is worked out
     * again for each exec node that reads it (KilaGraph, as Unreal). The compiled Event Graph guarantees a statement
     * sees the statements before it, and that guarantee has a test with its name on it. What still needs telling is
     * the blackboard's copy ({@link EsEventGraph#variableWritten}).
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
                    .withDisplayName(net.minecraft.network.chat.Component.translatable("kg.pin.value"));
        }

        @Override
        public void execute(ExecContext ctx) {
            String name = ctx.getOption("var", String.class, "");
            AnimGraphInstance instance = instanceOf(ctx);
            if (instance != null && !name.isEmpty()) {
                int refIndex = instance.refIndex(name);
                if (refIndex >= 0) {
                    // A reference has no authored value, so this IS how one gets set from inside
                    // a graph — pick a target, follow whoever hit me. Stored as handed over: the
                    // pin is typed from the variable's own value class, and every reader casts, so
                    // a wrong object reads as nothing wherever it is used without a check here.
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
     * <p>⚠️ <b>It steps once per run, however many times it is read.</b> A pure node is worked out again
     * for each exec node that reads it (KilaGraph, as Unreal), and the end-of-run sweep reads every one of
     * these besides ({@code EsEventGraph.statefulOutputs}); a memory stepped on every read would move twice
     * in a frame that read it twice — a curve that converges to the right value along the wrong path. So
     * the first read of a run steps and keeps its answer, and every later read in that run gets the same.
     * Memory lives in the executor's node state: per entity, and kept across {@code executeFrom} calls.
     */
    static final class Memory {
        float value;
        boolean seeded;
        float out;
        private long run = Long.MIN_VALUE;

        static Memory of(EvalContext ctx, AnnotatedNode node) {
            Map<String, Object> state = ctx.getExecutor().nodeState(node.getNodeModel().getUid());
            if (state.get("memory") instanceof Memory memory) {
                return memory;
            }
            Memory memory = new Memory();
            state.put("memory", memory);
            return memory;
        }

        /** Whether this is the run's first read, the one that steps; outside a run every read is. */
        boolean firstReadOf(@org.jetbrains.annotations.Nullable EsEvalEnvironment env) {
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
     * Eases {@code current} toward {@code target} — Unreal's {@code FInterp To}.
     *
     * <p>The alpha is {@code clamp(rate × dt)}, so the accumulated delta of a run skipped by Update
     * Rate Optimization lands on the same curve as running every frame. One step per run ({@link Memory}).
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
                // Seeded at zero, not at the target. Seeding at the target makes the very first update
                // land exactly on it and every later one stay there — a node that eases nothing, while
                // every assertion of the form "it reached the target" passes. That is what the state
                // slot did before this was a blueprint: it started at zero and eased up.
                float current = memory.seeded ? memory.value : 0f;
                float alpha = Math.min(1f, Math.max(0f, speed * dt));
                float next = current + (target - current) * alpha;
                // A NaN reaching the memory is permanent: every later frame computes from it and stays
                // NaN, for this entity, forever — and a NaN target is one Divide-by-zero or one
                // normalize of a zero vector upstream away. Holding the last good value degrades to
                // "stopped easing" instead of "this character is broken until it despawns".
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
     * The value this pin had on the previous run — the edge detector every "did it just change"
     * question is built from. One step per run ({@link Memory}): a second read in the same run is not a
     * later run, and must not hand out what the first read just remembered.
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

    // ---- vector arithmetic lives in KilaGraph now
    //
    //      Make / Break / Add / Subtract / Scale / Dot / Length / Normalize / Distance / Lerp /
    //      Cross / Flatten / Yaw Between are blueprint nodes in com.lowdragmc.kilagraph.blueprint
    //      .nodes.vector. "Add two vectors" belongs beside "add two floats", not in an animation
    //      mod — and a second set here would mean two pin types for the same three floats that
    //      look identical and refuse to connect.

    // ---- what the character is doing, the curves it plays and the degree arithmetic are members.
    //
    //      The mover's state, Get Curve Value, Calculate Direction and the degree-based trigonometry
    //      used to be nodes here. They are script members now (doc 47 §12) — MovementComponent,
    //      AnimationBlueprintRun, AnimationLibrary, MathLibrary — so a mod's own component shows up
    //      in this graph the way ours do, without a node class. What is left here is what a member
    //      cannot be: entries, the parameter block, and nodes that remember across updates.

    // ---- shared helpers

    /**
     * Component {@code c} of what is behind a pin, whatever width it carries — 0 past its width.
     *
     * <p>Vector operations are width-polymorphic — that is the whole reason {@code VarType} is a
     * registry rather than an enum, and a mod's width-4 type has to work in the same nodes a
     * Vector3 does. Reading components rather than casting to {@code Vector3f} is what keeps that
     * true: casting would silently drop the fourth one. One at a time, so a vector written every
     * frame allocates nothing.
     */
    private static float componentOf(Object raw, int c) {
        return switch (raw) {
            case org.joml.Vector4f v -> c < 4 ? v.get(c) : 0f;
            case Vector3f v -> c < 3 ? v.get(c) : 0f;
            case org.joml.Vector2f v -> c < 2 ? v.get(c) : 0f;
            case Number n -> c == 0 ? n.floatValue() : 0f;
            case null, default -> 0f;
        };
    }

    /**
     * The pin type for whatever variable an option names, resolved through the graph's declared
     * variable types.
     *
     * <p>Falls back to Float when the graph cannot say — a node dropped into a bare preview, or an
     * option naming a variable that was since renamed. A wrong-but-connectable pin is better than a
     * crash here: the author sees a type mismatch, not a missing node.
     */
    private static TypeHandle pinTypeFor(AnnotatedNode node, String varName) {
        VarType type = EsEventGraph.declaredTypeOf(node, varName);
        return type == null ? TypeHandles.FLOAT : EsTypeHandles.forVarType(type);
    }

    static {
        // A class-load ordering note rather than a behaviour: the vector handle must be the one
        // EntityStudio minted, or KilaGraph's reflection would mint a second Vector3f handle whose
        // identification string differs and whose pins therefore refuse to connect to ours.
        EntityStudio.LOGGER.debug("Event Graph node set loaded");
    }
}
