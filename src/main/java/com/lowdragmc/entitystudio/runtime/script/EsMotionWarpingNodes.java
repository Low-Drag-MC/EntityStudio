package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.warp.AngleToTargetCondition;
import com.lowdragmc.entitystudio.core.warp.CompositeCondition;
import com.lowdragmc.entitystudio.core.warp.ConditionContext;
import com.lowdragmc.entitystudio.core.warp.DistanceCondition;
import com.lowdragmc.entitystudio.core.warp.OffsetDirection;
import com.lowdragmc.entitystudio.core.warp.ScriptCondition;
import com.lowdragmc.entitystudio.core.warp.SwitchOffCondition;
import com.lowdragmc.entitystudio.core.warp.SwitchOffEffect;
import com.lowdragmc.entitystudio.core.warp.WarpContext;
import com.lowdragmc.entitystudio.core.warp.WarpModifier;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import com.lowdragmc.entitystudio.core.warp.WarpWindow;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpings;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.Locale;

/**
 * <b>Motion warping in a script</b> — Unreal's {@code UMotionWarpingComponent} Blueprint functions
 * ({@code AddOrUpdateWarpTargetFrom*}, {@code RemoveWarpTarget(s)}, {@code FindWarpTarget},
 * {@code AddSwitchOffCondition}), the switch-off condition factories
 * ({@code CreateSwitchOff*Condition}), the notify's three events ({@code OnWarpBegin/Update/End})
 * and the two Blueprint-implementable hooks ({@code BP_ProcessRootMotion}, {@code BP_Check}), as
 * nodes. Doc 34 §3.8.
 *
 * <p>Every node acting on a body takes a {@code target} pin resolved to its
 * {@link MotionWarpingComponent} ({@link MotionWarpings#of}); unwired, the script's owner. A body
 * with no such component answers with a warning, once.
 *
 * <p>Choices Unreal offers as enums — the offset direction, the effect, the operators — are string
 * pins here naming the value ({@code TARGET_TO_OWNER}, {@code PAUSE_ROOT_MOTION}, …), case and
 * separators forgiven; a name that is none of them takes the default and says so once.
 *
 * <p>The two hooks are entries with a sink: {@code On Root Motion} runs the graph with the tick's
 * travel on its pins and {@code Set Root Motion} writes the answer back; {@code On Warp Condition}
 * likewise with {@code Set Warp Condition}. A graph that runs the entry and never reaches the sink
 * leaves the travel as it was, and the condition not holding.
 */
public final class EsMotionWarpingNodes {

    public static final String GROUP = "es_motion_warping";

    public static final String NAME_PIN = "name";
    public static final String CONDITION_PIN = "condition";

    private EsMotionWarpingNodes() {
    }

    public static void init() {
    }

    // ---- what the entries carry ----

    public enum WarpEventKind {
        BEGIN, UPDATE, END
    }

    /** What {@code On Warp Begin/Update/End} carries into its run. */
    public record WarpEvent(WarpEventKind kind, WarpWindow window) {

        /** The window's target name when it has one, so an entry can be narrowed to it. */
        public String targetName() {
            return window.modifier() instanceof WarpModifier warp ? warp.warpTargetName : "";
        }
    }

    /** What every warp event entry answers, so the component can index and filter it. */
    public interface WarpEntry extends ScriptHostedEntry {
        WarpEventKind kind();

        /** The warp target name this entry is limited to; empty hears every window. */
        String filter();
    }

    /** {@code BP_ProcessRootMotion}'s call: the travel in, the answer out. */
    public static final class RootMotionCall {
        public final String event;
        public final Vector3f delta;
        public final float yawDeltaDeg;
        public final float dt;
        public final Vector3f body;
        public final float bodyYaw;
        public boolean answered;
        public final Vector3f result = new Vector3f();
        public float resultYawDeg;

        public RootMotionCall(String event, WarpContext ctx, float[] delta) {
            this.event = event;
            this.delta = new Vector3f(delta[0], delta[1], delta[2]);
            this.yawDeltaDeg = ctx.yawDeltaDeg;
            this.dt = ctx.dt;
            this.body = new Vector3f((float) ctx.body.x, (float) ctx.body.y, (float) ctx.body.z);
            this.bodyYaw = ctx.bodyYaw;
            this.result.set(this.delta);
            this.resultYawDeg = ctx.yawDeltaDeg;
        }
    }

    /** {@code BP_Check}'s call. */
    public static final class ConditionCall {
        public final String event;
        public final ConditionContext ctx;
        public boolean answered;
        public boolean holds;

        public ConditionCall(String event, ConditionContext ctx) {
            this.event = event;
            this.ctx = ctx;
        }
    }

    /** What an entry with an event name answers. */
    public interface EventEntry extends ScriptHostedEntry {
        String event();
    }

    // ---- helpers ----

    @Nullable
    private static MotionWarpingComponent warpingOf(ExecContext ctx, String node) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        ESTarget target = ScriptTargets.aimedAt(ctx, context, node);
        MotionWarpingComponent warping = MotionWarpings.of(target);
        if (warping == null) {
            warnNoWarping(node, target);
        }
        return warping;
    }

    @Nullable
    private static MotionWarpingComponent warpingOf(EvalContext ctx, String node) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        ESTarget target = ScriptTargets.aimedAt(ctx, context, node);
        MotionWarpingComponent warping = MotionWarpings.of(target);
        if (warping == null) {
            warnNoWarping(node, target);
        }
        return warping;
    }

    private static void warnNoWarping(String node, @Nullable ESTarget target) {
        Object object = target == null ? null : target.targetObject();
        ESRpc.warnOnce("warp-node-no-component:" + node + ":" + System.identityHashCode(object),
                "{} asked a body with no Motion Warping component; it has no warp targets — "
                        + "add the component to the prefab", node);
    }

    /** A choice by name, forgiving case and separators; the default, said once, for anything else. */
    static <E extends Enum<E>> E choice(String text, Class<E> type, E fallback, String node) {
        if (text == null || text.isBlank()) {
            return fallback;
        }
        String key = text.trim().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        try {
            return Enum.valueOf(type, key);
        } catch (IllegalArgumentException e) {
            ESRpc.warnOnce("warp-node-choice:" + node + ":" + text,
                    "{}: '{}' is not one of {}; using {}", node, text, java.util.Arrays.toString(type.getEnumConstants()),
                    fallback);
            return fallback;
        }
    }

    private static Vector3f vec(EvalContext ctx, String pin) {
        Vector3f value = ctx.getInput(pin, Vector3f.class, null);
        return value == null ? new Vector3f() : value;
    }

    private static Vector3f vec(ExecContext ctx, String pin) {
        Vector3f value = ctx.getInput(pin, Vector3f.class, null);
        return value == null ? new Vector3f() : value;
    }

    // ---- targets ----

    /** {@code AddOrUpdateWarpTargetFromLocationAndRotation}: a fixed place, and the facing to match there. */
    @NodeAttribute(name = "es_add_warp_target_location", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AddWarpTargetFromLocation extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public String name = "target";
        @InputPort
        public Vector3f location;
        /** Body yaw degrees the body ends up facing, for a Default rotation warp. */
        @InputPort
        public float yaw;
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            MotionWarpingComponent warping = warpingOf(ctx, "Add Or Update Warp Target From Location");
            Vector3f at = vec(ctx, "location");
            boolean done = warping != null && warping.addOrUpdateWarpTargetFromLocationAndYaw(
                    ctx.getInput(NAME_PIN, String.class, ""), at.x, at.y, at.z, ctx.getInput("yaw", Float.class, 0f));
            ctx.setOutput("ok", done);
            ctx.flow("next");
        }
    }

    /**
     * {@code AddOrUpdateWarpTargetFromComponent}: an entity, or a bone of it, followed while the warp
     * runs. {@code offset} is {@code x} forward, {@code y} up, {@code z} right — or world axes —
     * read per {@code direction} ({@code TARGET_FORWARD}, {@code TARGET_TO_OWNER}, {@code WORLD}).
     */
    @NodeAttribute(name = "es_add_warp_target_entity", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AddWarpTargetFromEntity extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public String name = "target";
        @InputPort
        public Entity entity;
        @InputPort
        public String bone = "";
        @InputPort
        public boolean follow = true;
        @InputPort
        public String direction = "TARGET_FORWARD";
        @InputPort
        public Vector3f offset;
        @InputPort
        public float rotationOffset;
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            MotionWarpingComponent warping = warpingOf(ctx, "Add Or Update Warp Target From Entity");
            boolean done = false;
            if (warping != null) {
                Entity followed = ctx.getInput("entity", Entity.class, null);
                OffsetDirection direction = choice(ctx.getInput("direction", String.class, ""),
                        OffsetDirection.class, OffsetDirection.TARGET_FORWARD, "Add Or Update Warp Target From Entity");
                done = warping.addOrUpdateWarpTargetFromEntity(ctx.getInput(NAME_PIN, String.class, ""), followed,
                        ctx.getInput("bone", String.class, ""), ctx.getInput("follow", Boolean.class, true),
                        direction, vec(ctx, "offset"), ctx.getInput("rotationOffset", Float.class, 0f));
            }
            ctx.setOutput("ok", done);
            ctx.flow("next");
        }
    }

    @NodeAttribute(name = "es_remove_warp_target", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class RemoveWarpTarget extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public String name = "target";
        @OutputPort
        public boolean removed;

        @Override
        public void execute(ExecContext ctx) {
            MotionWarpingComponent warping = warpingOf(ctx, "Remove Warp Target");
            ctx.setOutput("removed", warping != null && warping.removeWarpTarget(ctx.getInput(NAME_PIN, String.class, "")));
            ctx.flow("next");
        }
    }

    @NodeAttribute(name = "es_remove_all_warp_targets", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class RemoveAllWarpTargets extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @OutputPort
        public int removed;

        @Override
        public void execute(ExecContext ctx) {
            MotionWarpingComponent warping = warpingOf(ctx, "Remove All Warp Targets");
            ctx.setOutput("removed", warping == null ? 0 : warping.removeAllWarpTargets());
            ctx.flow("next");
        }
    }

    /** {@code FindWarpTarget}: where a named target is right now. */
    @NodeAttribute(name = "es_find_warp_target", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class FindWarpTarget extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @InputPort
        public String name = "target";
        @OutputPort
        public boolean found;
        @OutputPort
        public Vector3f location;
        @OutputPort
        public float yaw;
        @OutputPort
        public boolean following;

        @Override
        public void evaluate(EvalContext ctx) {
            MotionWarpingComponent warping = warpingOf(ctx, "Find Warp Target");
            WarpTarget target = warping == null ? null : warping.findWarpTarget(ctx.getInput(NAME_PIN, String.class, ""));
            ctx.setOutput("found", target != null);
            ctx.setOutput("location", target == null ? new Vector3f()
                    : new Vector3f((float) target.x(), (float) target.y(), (float) target.z()));
            ctx.setOutput("yaw", target == null ? 0f : target.yaw());
            ctx.setOutput("following", target != null && target.isFollowing());
        }
    }

    // ---- switch-off conditions ----

    /**
     * {@code CreateSwitchOffDistanceCondition}. {@code effect}: {@code CANCEL_FOLLOW}, {@code CANCEL_WARPING},
     * {@code PAUSE_WARPING}, {@code PAUSE_ROOT_MOTION}; {@code op}: {@code LESS_THAN} / {@code GREATER_THAN};
     * {@code axes}: {@code ALL} / {@code IGNORE_VERTICAL} / {@code ONLY_VERTICAL}.
     */
    @NodeAttribute(name = "es_switch_off_distance", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class DistanceConditionNode extends AnnotatedNode {
        @InputPort
        public String effect = "CANCEL_WARPING";
        @InputPort
        public String op = "LESS_THAN";
        @InputPort
        public String axes = "ALL";
        @InputPort
        public float distance = 1f;
        /** Measure against the warp target this sits on (true) or against {@code entity}. */
        @InputPort
        public boolean useWarpTarget = true;
        @InputPort
        public Entity entity;
        @OutputPort
        public SwitchOffCondition condition;

        @Override
        public void evaluate(EvalContext ctx) {
            String node = "Switch Off Distance Condition";
            Entity other = ctx.getInput("entity", Entity.class, null);
            ctx.setOutput(CONDITION_PIN, new DistanceCondition(
                    choice(ctx.getInput("effect", String.class, ""), SwitchOffEffect.class, SwitchOffEffect.CANCEL_WARPING, node),
                    choice(ctx.getInput("op", String.class, ""), DistanceCondition.Op.class, DistanceCondition.Op.LESS_THAN, node),
                    choice(ctx.getInput("axes", String.class, ""), DistanceCondition.Axes.class, DistanceCondition.Axes.ALL, node),
                    ctx.getInput("distance", Float.class, 1f),
                    ctx.getInput("useWarpTarget", Boolean.class, true),
                    other == null ? 0 : other.getId()));
        }
    }

    /** {@code CreateSwitchOffAngleToTargetCondition}. */
    @NodeAttribute(name = "es_switch_off_angle", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AngleConditionNode extends AnnotatedNode {
        @InputPort
        public String effect = "CANCEL_WARPING";
        @InputPort
        public String op = "GREATER_THAN";
        @InputPort
        public float angle = 90f;
        @InputPort
        public boolean ignoreVertical = true;
        @InputPort
        public boolean useWarpTarget = true;
        @InputPort
        public Entity entity;
        @OutputPort
        public SwitchOffCondition condition;

        @Override
        public void evaluate(EvalContext ctx) {
            String node = "Switch Off Angle Condition";
            Entity other = ctx.getInput("entity", Entity.class, null);
            ctx.setOutput(CONDITION_PIN, new AngleToTargetCondition(
                    choice(ctx.getInput("effect", String.class, ""), SwitchOffEffect.class, SwitchOffEffect.CANCEL_WARPING, node),
                    choice(ctx.getInput("op", String.class, ""), AngleToTargetCondition.Op.class,
                            AngleToTargetCondition.Op.GREATER_THAN, node),
                    ctx.getInput("angle", Float.class, 90f),
                    ctx.getInput("ignoreVertical", Boolean.class, true),
                    ctx.getInput("useWarpTarget", Boolean.class, true),
                    other == null ? 0 : other.getId()));
        }
    }

    /** {@code CreateSwitchOffCompositeCondition}: {@code logic} is {@code OR} or {@code AND}. */
    @NodeAttribute(name = "es_switch_off_composite", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class CompositeConditionNode extends AnnotatedNode {
        @InputPort
        public String effect = "CANCEL_WARPING";
        @InputPort
        public SwitchOffCondition a;
        @InputPort
        public String logic = "OR";
        @InputPort
        public SwitchOffCondition b;
        @OutputPort
        public SwitchOffCondition condition;

        @Override
        public void evaluate(EvalContext ctx) {
            String node = "Switch Off Composite Condition";
            SwitchOffCondition a = ctx.getInput("a", SwitchOffCondition.class, null);
            SwitchOffCondition b = ctx.getInput("b", SwitchOffCondition.class, null);
            if (a == null || b == null) {
                ESRpc.warnOnce("warp-composite-missing-side:" + ctx.getNode().hashCode(),
                        "{} needs both sides wired; it made no condition", node);
                ctx.setOutput(CONDITION_PIN, null);
                return;
            }
            ctx.setOutput(CONDITION_PIN, new CompositeCondition(
                    choice(ctx.getInput("effect", String.class, ""), SwitchOffEffect.class, SwitchOffEffect.CANCEL_WARPING, node),
                    a, choice(ctx.getInput("logic", String.class, ""), CompositeCondition.LogicOp.class,
                    CompositeCondition.LogicOp.OR, node), b));
        }
    }

    /** {@code CreateSwitchOffBlueprintableCondition}: answered by an {@code On Warp Condition} entry of this event. */
    @NodeAttribute(name = "es_switch_off_script", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ScriptConditionNode extends AnnotatedNode {
        @InputPort
        public String effect = "CANCEL_WARPING";
        @InputPort
        public String event = "";
        @InputPort
        public boolean useWarpTarget = true;
        @InputPort
        public Entity entity;
        @OutputPort
        public SwitchOffCondition condition;

        @Override
        public void evaluate(EvalContext ctx) {
            Entity other = ctx.getInput("entity", Entity.class, null);
            ctx.setOutput(CONDITION_PIN, new ScriptCondition(
                    choice(ctx.getInput("effect", String.class, ""), SwitchOffEffect.class, SwitchOffEffect.CANCEL_WARPING,
                            "Switch Off Script Condition"),
                    ctx.getInput("event", String.class, ""),
                    ctx.getInput("useWarpTarget", Boolean.class, true),
                    other == null ? 0 : other.getId()));
        }
    }

    @NodeAttribute(name = "es_add_switch_off_condition", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AddSwitchOffCondition extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public String name = "target";
        @InputPort
        public SwitchOffCondition condition;

        @Override
        public void execute(ExecContext ctx) {
            MotionWarpingComponent warping = warpingOf(ctx, "Add Switch Off Condition");
            if (warping != null) {
                warping.addSwitchOffCondition(ctx.getInput(NAME_PIN, String.class, ""),
                        ctx.getInput(CONDITION_PIN, SwitchOffCondition.class, null));
            }
            ctx.flow("next");
        }
    }

    @NodeAttribute(name = "es_remove_switch_off_conditions", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class RemoveSwitchOffConditions extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public String name = "target";
        @OutputPort
        public boolean removed;

        @Override
        public void execute(ExecContext ctx) {
            MotionWarpingComponent warping = warpingOf(ctx, "Remove Switch Off Conditions");
            ctx.setOutput("removed", warping != null
                    && warping.removeSwitchOffConditions(ctx.getInput(NAME_PIN, String.class, "")));
            ctx.flow("next");
        }
    }

    // ---- the window's events ----

    private static void defineFilter(IOptionDefinitionContext ctx) {
        ctx.addOption(NAME_PIN, TypeHandles.STRING).withDefaultValue("").build();
    }

    private static void answerWarpEvent(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        WarpEvent event = context == null ? null : context.extra(WarpEvent.class);
        // Null is normal: the editor pulls the pins to draw them before anything moved.
        ctx.setOutput("target", event == null ? "" : event.targetName());
        ctx.setOutput("source", event == null ? "" : event.window().source());
        ctx.setOutput("start", event == null ? 0f : event.window().start());
        ctx.setOutput("end", event == null ? 0f : event.window().end());
        ctx.setOutput("index", event == null ? -1 : event.window().index());
        ctx.flow("next");
    }

    /** {@code OnWarpBegin}: a window the playhead entered started affecting the body's travel. */
    @NodeAttribute(name = "es_on_warp_begin", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnWarpBegin extends AnnotatedNode implements WarpEntry {
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @OutputPort
        public String target;
        @OutputPort
        public String source;
        @OutputPort
        public float start;
        @OutputPort
        public float end;
        @OutputPort
        public int index;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineFilter(ctx);
        }

        @Override
        public WarpEventKind kind() {
            return WarpEventKind.BEGIN;
        }

        @Override
        public String filter() {
            return optionValue(NAME_PIN, String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            answerWarpEvent(ctx);
        }
    }

    /** {@code OnWarpUpdate}: once per tick while a window affects the travel. */
    @NodeAttribute(name = "es_on_warp_update", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnWarpUpdate extends AnnotatedNode implements WarpEntry {
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @OutputPort
        public String target;
        @OutputPort
        public String source;
        @OutputPort
        public float start;
        @OutputPort
        public float end;
        @OutputPort
        public int index;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineFilter(ctx);
        }

        @Override
        public WarpEventKind kind() {
            return WarpEventKind.UPDATE;
        }

        @Override
        public String filter() {
            return optionValue(NAME_PIN, String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            answerWarpEvent(ctx);
        }
    }

    /** {@code OnWarpEnd}: the window stopped affecting the travel — passed, or went quiet for want of a target. */
    @NodeAttribute(name = "es_on_warp_end", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnWarpEnd extends AnnotatedNode implements WarpEntry {
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @OutputPort
        public String target;
        @OutputPort
        public String source;
        @OutputPort
        public float start;
        @OutputPort
        public float end;
        @OutputPort
        public int index;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineFilter(ctx);
        }

        @Override
        public WarpEventKind kind() {
            return WarpEventKind.END;
        }

        @Override
        public String filter() {
            return optionValue(NAME_PIN, String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            answerWarpEvent(ctx);
        }
    }

    // ---- the two hooks ----

    private static void defineEvent(IOptionDefinitionContext ctx) {
        ctx.addOption("event", TypeHandles.STRING).withDefaultValue("").build();
    }

    /**
     * {@code BP_ProcessRootMotion}: runs for each tick of a {@code Script Root Motion} window of this
     * event, with the tick's travel on its pins — model space, the animation's own units — and the
     * turn in body degrees. {@code Set Root Motion} downstream is what changes them.
     */
    @NodeAttribute(name = "es_on_root_motion", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnRootMotion extends AnnotatedNode implements EventEntry {
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @OutputPort
        public Vector3f delta;
        @OutputPort
        public float yaw;
        @OutputPort
        public float dt;
        @OutputPort
        public Vector3f body;
        @OutputPort
        public float bodyYaw;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineEvent(ctx);
        }

        @Override
        public String event() {
            return optionValue("event", String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            RootMotionCall call = context == null ? null : context.extra(RootMotionCall.class);
            ctx.setOutput("delta", call == null ? new Vector3f() : new Vector3f(call.delta));
            ctx.setOutput("yaw", call == null ? 0f : call.yawDeltaDeg);
            ctx.setOutput("dt", call == null ? 0f : call.dt);
            ctx.setOutput("body", call == null ? new Vector3f() : new Vector3f(call.body));
            ctx.setOutput("bodyYaw", call == null ? 0f : call.bodyYaw);
            ctx.flow("next");
        }
    }

    /** The answer to {@code On Root Motion}: this tick's travel and turn, replaced. */
    @NodeAttribute(name = "es_set_root_motion", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetRootMotion extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public Vector3f delta;
        @InputPort
        public float yaw;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            RootMotionCall call = context == null ? null : context.extra(RootMotionCall.class);
            if (call == null) {
                ESRpc.warnOnce("set-root-motion-outside:" + ctx.getNode().hashCode(),
                        "Set Root Motion ran outside an On Root Motion entry; there is no travel to set");
            } else {
                call.result.set(vec(ctx, "delta"));
                call.resultYawDeg = ctx.getInput("yaw", Float.class, 0f);
                call.answered = true;
            }
            ctx.flow("next");
        }
    }

    /**
     * {@code BP_Check}: runs when a {@code Switch Off Script Condition} of this event is judged, with
     * the body and the location it measures against on its pins. {@code Set Warp Condition}
     * downstream says whether it holds; not reaching it means it does not.
     */
    @NodeAttribute(name = "es_on_warp_condition", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnWarpCondition extends AnnotatedNode implements EventEntry {
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @OutputPort
        public Vector3f owner;
        @OutputPort
        public float ownerYaw;
        @OutputPort
        public Vector3f location;
        @OutputPort
        public float locationYaw;
        @OutputPort
        public float distance;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineEvent(ctx);
        }

        @Override
        public String event() {
            return optionValue("event", String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ConditionCall call = context == null ? null : context.extra(ConditionCall.class);
            ConditionContext judged = call == null ? null : call.ctx;
            ctx.setOutput("owner", judged == null ? new Vector3f()
                    : new Vector3f((float) judged.owner().x, (float) judged.owner().y, (float) judged.owner().z));
            ctx.setOutput("ownerYaw", judged == null ? 0f : judged.ownerYaw());
            ctx.setOutput("location", judged == null ? new Vector3f()
                    : new Vector3f((float) judged.location().x, (float) judged.location().y, (float) judged.location().z));
            ctx.setOutput("locationYaw", judged == null ? 0f : judged.locationYaw());
            ctx.setOutput("distance", judged == null ? 0f
                    : (float) Math.sqrt(judged.dx() * judged.dx() + judged.dy() * judged.dy() + judged.dz() * judged.dz()));
            ctx.flow("next");
        }
    }

    /** The answer to {@code On Warp Condition}. */
    @NodeAttribute(name = "es_set_warp_condition", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetWarpCondition extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public boolean holds = true;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ConditionCall call = context == null ? null : context.extra(ConditionCall.class);
            if (call == null) {
                ESRpc.warnOnce("set-warp-condition-outside:" + ctx.getNode().hashCode(),
                        "Set Warp Condition ran outside an On Warp Condition entry; there is nothing to answer");
            } else {
                call.holds = ctx.getInput("holds", Boolean.class, true);
                call.answered = true;
            }
            ctx.flow("next");
        }
    }
}
