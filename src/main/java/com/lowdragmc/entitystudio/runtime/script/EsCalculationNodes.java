package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.ExecutionContext;
import com.lowdragmc.entitystudio.core.effects.ExecutionOutput;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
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
 * <b>The nodes only a damage formula has</b> — read the two bodies, write the answer (doc 33 §4.3).
 *
 * <p>Each one is the graph face of something {@link ExecutionContext} or {@link ExecutionOutput}
 * already does, and that is the point: the Java executions that ship
 * ({@code es:damage_execution}, {@code es:vanilla_armor_execution}) and an authored one are the
 * same interface seen from two sides, so the built-ins stay readable as worked examples of what a
 * graph is allowed to do.
 *
 * <p>⚠️ Declared against {@link EsCalculationGraph} only. {@code Add Output Modifier} in a character
 * script has no execution to write to, and a node that compiles, runs and does nothing is the
 * failure this layer is least able to afford.
 */
public final class EsCalculationNodes {

    public static final String GROUP = "es_calculation_graph";

    private EsCalculationNodes() {
    }

    /** Class-load trigger — {@link EsCalculationGraph}'s constructor calls it. */
    public static void init() {
    }

    /**
     * <b>What one run of a calculation is handed.</b> Put on the run as its {@code extra}, because a
     * calculation has no owner, no component and no body — {@link ScriptContext#standalone} is the
     * whole of its world.
     */
    public record Run(ExecutionContext context, ExecutionOutput output) {
    }

    @Nullable
    static Run runOf(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.extra(Run.class);
    }

    @Nullable
    static Run runOf(EvalContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.extra(Run.class);
    }

    /**
     * <b>Event Calculate</b> — where a formula begins. Unreal's {@code Event Execute}.
     *
     * <p>⚠️ It runs <b>to completion, now</b>. There is no waiting in a calculation: the engine is
     * part-way through applying a gameplay effect and is going to read the answer as soon as this
     * returns. A {@code Delay} dropped in here would return control with nothing written, and the
     * hit would land for zero.
     */
    @NodeAttribute(name = "es_calculate", group = GROUP, graphTypes = EsCalculationGraph.class)
    public static class OnCalculate extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** The effect's level — the same number every scalable magnitude in it reads. */
        @OutputPort(display = "es.pin.level")
        public int level;
        /** How many stacks are on the body. ⚠️ The engine scales the output by this unless you say not to. */
        @OutputPort
        public int stacks;

        @Override
        public void execute(ExecContext ctx) {
            Run run = runOf(ctx);
            ctx.setOutput("level", run == null ? 1 : run.context().level());
            ctx.setOutput("stacks", run == null ? 1 : run.context().stacks());
            ctx.flow("next");
        }
    }

    /**
     * <b>Get Effect Context</b> — where the effect being calculated came from: Unreal's
     * {@code ExecutionParams.GetOwningSpec().GetContext()}. {@code Break Effect Context} reads the hit off it
     * — which part, which point, which way — so a headshot is a branch in the formula (doc 41 §10.2).
     */
    @NodeAttribute(name = "es_execution_effect_context", group = GROUP, graphTypes = EsCalculationGraph.class)
    public static class GetEffectContext extends AnnotatedNode {
        @OutputPort
        public com.lowdragmc.entitystudio.core.effects.EffectContext context;

        @Override
        public void evaluate(EvalContext ctx) {
            Run run = runOf(ctx);
            ctx.setOutput("context", run == null ? com.lowdragmc.entitystudio.core.effects.EffectContext.NONE
                    : run.context().spec().context());
        }
    }

    /**
     * <b>Capture Attribute</b> — one number off one of the two bodies. Unreal's
     * {@code FGameplayEffectAttributeCaptureDefinition}.
     *
     * <p>⚠️⚠️ <b>Which side is the whole question.</b> A formula that read armour off the attacker
     * is right by accident on any single body and wrong in every fight, which is why the engine's
     * own tests for this use two pigs.
     *
     * <p>⚠️ {@code snapshot} means "as it was when the effect was made" rather than "now" — a hit is
     * as strong as the swing that threw it, so a buff that expires while the arrow is in the air
     * must not weaken the arrow. It only means anything on the source side; a target capture is
     * always read live, because the target is only decided when it lands.
     */
    @NodeAttribute(name = "es_capture_attribute", group = GROUP, graphTypes = EsCalculationGraph.class)
    public static class Capture extends AnnotatedNode {
        /** {@code es:armor} style. */
        @InputPort
        public String attribute = "";
        /** {@code SOURCE} (the attacker) or {@code TARGET} (whoever is being hit). */
        @InputPort(display = "es.pin.side")
        public AttributeCapture.Side side = AttributeCapture.Side.TARGET;
        /** {@code MAGNITUDE} (current), {@code BASE_VALUE}, or {@code BONUS_MAGNITUDE} (the buffs alone). */
        @InputPort
        public AttributeCapture.Calculation calculation = AttributeCapture.Calculation.MAGNITUDE;
        @InputPort
        public boolean snapshot = true;
        @OutputPort
        public float value;

        @Override
        public void evaluate(EvalContext ctx) {
            Run run = runOf(ctx);
            String id = ctx.getInput("attribute", String.class, "");
            if (run == null || id == null || id.isEmpty()) {
                ctx.setOutput("value", 0f);
                return;
            }
            AttributeCapture.Side side = ctx.getInput("side", AttributeCapture.Side.class, AttributeCapture.Side.TARGET);
            AttributeCapture.Calculation calculation = ctx.getInput("calculation", AttributeCapture.Calculation.class,
                    AttributeCapture.Calculation.MAGNITUDE);
            ctx.setOutput("value", run.context().capture(new AttributeCapture(
                    AttributeRef.of(id),
                    side == null ? AttributeCapture.Side.TARGET : side,
                    calculation == null ? AttributeCapture.Calculation.MAGNITUDE : calculation,
                    Boolean.TRUE.equals(ctx.getInput("snapshot", Boolean.class, true)))));
        }
    }

    /**
     * <b>Set By Caller</b> — a number the ability that applied this effect worked out itself.
     *
     * <p>⚠️ With a fallback, because "the caller said nothing" is ordinary rather than an error: the
     * shipped damage formula falls back to the attacker's attack power, and an incoming vanilla hit
     * arrives through this pin under the name {@code damage}.
     */
    @NodeAttribute(name = "es_execution_set_by_caller", group = GROUP, graphTypes = EsCalculationGraph.class)
    public static class SetByCaller extends AnnotatedNode {
        @InputPort
        public String name = "";
        @InputPort
        public float fallback;
        @OutputPort
        public float value;

        @Override
        public void evaluate(EvalContext ctx) {
            Run run = runOf(ctx);
            float fallback = ctx.getInput("fallback", Float.class, 0f);
            String key = ctx.getInput("name", String.class, "");
            ctx.setOutput("value", run == null ? fallback : run.context().setByCaller(key, fallback));
        }
    }

    /**
     * <b>Scoped Value</b> — a number the effect's row set for this run only.
     *
     * <p>Unreal's transient scoped modifier: how a head shot, a crit or a combo finisher gets its
     * multiplier without every one of them needing its own effect asset.
     */
    @NodeAttribute(name = "es_execution_scoped_value", group = GROUP, graphTypes = EsCalculationGraph.class)
    public static class ScopedValue extends AnnotatedNode {
        @InputPort
        public String name = "";
        @InputPort
        public float fallback;
        @OutputPort
        public float value;
        /** Whether the row set one at all, so "unset" and "set to zero" are different questions. */
        @OutputPort
        public boolean present;

        @Override
        public void evaluate(EvalContext ctx) {
            Run run = runOf(ctx);
            float fallback = ctx.getInput("fallback", Float.class, 0f);
            String key = ctx.getInput("name", String.class, "");
            ctx.setOutput("value", run == null ? fallback : run.context().transientValue(key, fallback));
            ctx.setOutput("present", run != null && run.context().hasTransient(key));
        }
    }

    /**
     * <b>Has Tag</b> — whether one of the two bodies holds a tag, for a formula that cares.
     *
     * <p>⚠️ Its own node rather than the script library's, which asks a <i>body</i>: a calculation
     * has no body, only the two tag sets the engine captured for it, and the script node would
     * silently answer false.
     */
    @NodeAttribute(name = "es_execution_has_tag", group = GROUP, graphTypes = EsCalculationGraph.class)
    public static class HasTag extends AnnotatedNode {
        public static final String TAG_PIN = "tag";

        /** {@code SOURCE}, {@code TARGET}, or {@code PASSED_IN} for the tags the effect's row carries. */
        @InputPort(display = "es.pin.side")
        public TagSet side = TagSet.TARGET;
        @OutputPort
        public boolean has;

        @Override
        protected void onDefineDynamicPorts(com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext ctx) {
            ctx.addInputPort(TAG_PIN, EsTagTypeHandles.TAG)
                    .withDisplayName(net.minecraft.network.chat.Component.translatable("es.event.param.tag"))
                    .build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            Run run = runOf(ctx);
            String name = ctx.getInput(TAG_PIN, String.class, "");
            if (run == null || name == null || name.isEmpty()) {
                ctx.setOutput("has", false);
                return;
            }
            GameplayTag wanted = GameplayTag.of(name);
            TagSet where = ctx.getInput("side", TagSet.class, TagSet.TARGET);
            var tags = switch (where == null ? TagSet.TARGET : where) {
                case SOURCE -> run.context().sourceTags();
                case PASSED_IN -> run.context().passedInTags();
                case TARGET -> run.context().targetTags();
            };
            ctx.setOutput("has", tags.hasTag(wanted));
        }
    }

    /** Which of a calculation's three tag sets {@code Has Tag} asks. */
    public enum TagSet {
        /** The attacker's — what the engine captured off the source. */
        SOURCE,
        /** Whoever is being hit. */
        TARGET,
        /** The tags the effect's row carries. */
        PASSED_IN
    }

    /**
     * <b>Add Output Modifier</b> — the answer.
     *
     * <p>⚠️⚠️ Almost always onto {@code es:damage} rather than onto {@code es:health}: the meta
     * attribute is what lets "how much damage" and "what damage does to this body" be two separate
     * decisions, and it is what carries the number out to Minecraft's health bar. A formula that
     * wrote health directly would move a number and not a health bar (doc 33 §17).
     *
     * <p>⚠️ Called several times, the amounts add up — Unreal's output is a list too, so a formula
     * that deals damage and drains stamina is one node each rather than one node with two meanings.
     */
    @NodeAttribute(name = "es_add_output_modifier", group = GROUP, graphTypes = EsCalculationGraph.class)
    public static class AddOutput extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** {@code es:damage} style. */
        @InputPort
        public String attribute = "";
        /** How it combines: {@code ADD_BASE} and the rest of the six. */
        @InputPort
        public ModOp op = ModOp.ADD_BASE;
        @InputPort
        public float magnitude;

        @Override
        public void execute(ExecContext ctx) {
            Run run = runOf(ctx);
            String id = ctx.getInput("attribute", String.class, "");
            if (run != null && id != null && !id.isEmpty()) {
                ModOp op = ctx.getInput("op", ModOp.class, ModOp.ADD_BASE);
                run.output().addOutputModifier(id, op == null ? ModOp.ADD_BASE : op,
                        ctx.getInput("magnitude", Float.class, 0f));
            }
            ctx.flow("next");
        }
    }

    /**
     * <b>Set Trigger Conditional Effects</b> — whether the row's "and also apply these" happens.
     *
     * <p>⚠️⚠️ The thing a blocked hit has to turn <b>off</b>. Armour at or above the damage produces
     * nothing, and "and also set them on fire" firing off a hit that did nothing is the bug that
     * makes players say the armour is not working.
     */
    @NodeAttribute(name = "es_set_trigger_conditionals", group = GROUP, graphTypes = EsCalculationGraph.class)
    public static class SetTriggerConditionals extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public boolean should = true;

        @Override
        public void execute(ExecContext ctx) {
            Run run = runOf(ctx);
            if (run != null) {
                run.output().setTriggerConditionalEffects(
                        Boolean.TRUE.equals(ctx.getInput("should", Boolean.class, true)));
            }
            ctx.flow("next");
        }
    }

    /**
     * <b>Handle Stacks Myself</b> — stop the engine multiplying the answer by the stack count.
     *
     * <p>⚠️ Unreal's {@code SetIgnoresStackCount}. The default is right for almost everything —
     * three stacks of a poison hurt three times as much — and wrong for anything with a curve, where
     * the formula wants to read {@code stacks} off the entry node and decide for itself.
     */
    @NodeAttribute(name = "es_handle_stacks_manually", group = GROUP, graphTypes = EsCalculationGraph.class)
    public static class HandleStacksManually extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            Run run = runOf(ctx);
            if (run != null) {
                run.output().markStackCountHandledManually();
            }
            ctx.flow("next");
        }
    }
}
