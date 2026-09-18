package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The nodes only an ability has</b> — the entries an activation is run from, and the calls that
 * act on the activation itself (doc 33 §4.4).
 *
 * <p>Every one of them is declared against {@link EsAbilityGraph} rather than {@link EsScriptGraph},
 * which is the whole reason that type exists: {@code End Ability} in a character's {@code On Tick}
 * has no activation to end, and a node that compiles, runs and does nothing is the failure this
 * layer is least able to afford.
 *
 * <p>⚠️ Everything <i>else</i> an ability graph can do — apply an effect, read an attribute, ask
 * about a tag, play a montage, branch, do arithmetic — is the script library, which
 * {@link EsAbilityGraph#getSupportNodes()} includes whole. An ability is not a different language.
 */
public final class EsAbilityGraphNodes {

    public static final String GROUP = "es_ability_graph";

    private EsAbilityGraphNodes() {
    }

    /** Class-load trigger — {@link EsAbilityGraph}'s constructor calls it. */
    public static void init() {
    }

    /**
     * The activation this run belongs to, or null when the graph is being run by something else —
     * the editor drawing a pin, a test driving the graph directly.
     *
     * <p>⚠️ Read off the run's <b>latent host</b> rather than its {@code extra}. The extra is taken:
     * it carries the resume marker for a waiting node and the arguments for a custom event, so an
     * ability's nodes would stop finding their activation the moment the run came back from a wait
     * — which is precisely the run in which they most need it.
     */
    @Nullable
    static AbilityActivation activationOf(ExecContext ctx) {
        return activationOf(EsScriptEnv.contextOf(ctx));
    }

    @Nullable
    static AbilityActivation activationOf(EvalContext ctx) {
        return activationOf(EsScriptEnv.contextOf(ctx));
    }

    @Nullable
    private static AbilityActivation activationOf(@Nullable ScriptContext context) {
        return context != null && context.latent() instanceof AbilityActivation activation
                ? activation : null;
    }

    /**
     * <b>Event Activate Ability</b> — where an ability begins. Unreal's {@code Event
     * ActivateAbility}, and the node a new {@code es_ability} is created holding.
     *
     * <p>⚠️⚠️ <b>Reaching this pin does not commit the ability and returning from it does not end
     * it.</b> Both are Unreal's contract and both are the point: an ability that ended when its flow
     * returned could not wait for anything, and waiting — for a montage, for a target, for the key
     * to come back up — is what most abilities do. An activation that never reaches
     * {@code End Ability} stays running and goes on blocking whatever it blocks, which is a sharp
     * edge Unreal also leaves sharp.
     */
    @NodeAttribute(name = "es_ability_activate", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class OnActivate extends AnnotatedNode {
        /** Option ids — also what {@link #settingsOf} and {@link #applySettings} read and write. */
        public static final String ASSET_TAGS = "assetTags";
        public static final String REQUIRE_TAGS = "requireTags";
        public static final String IGNORE_TAGS = "ignoreTags";
        public static final String OWNED_TAGS = "ownedTags";
        public static final String CANCEL_TAGS = "cancelTags";
        public static final String BLOCK_TAGS = "blockTags";
        public static final String COST = "cost";
        public static final String COOLDOWN = "cooldown";

        @ExecOutputPort
        public ExecutionFlow next;
        /** What it was granted at — the same number every scalable magnitude in an effect reads. */
        @OutputPort
        public int level;

        /**
         * ⚠️⚠️ <b>The ability's gates are edited here and stored on the asset.</b>
         *
         * <p>Unreal puts them on the ability's class defaults, reached from the Blueprint editor's
         * Details panel; this node is the same thing one click cheaper — select the node that <i>is</i>
         * the ability's entry and its details are the ability's details.
         *
         * <p>⚠️ The node is a <b>view</b>, not the storage: {@code AbilityResource} lifts these into
         * the asset's payload on save and pushes them back on load. That is what LDLib2's
         * {@code serializeGraphResource} pair exists for ("resources that wrap the model in extra
         * data — settings, fixed-node metadata"), and it means an ability whose entry node was
         * deleted still has its gates, still enforces them, and says out loud that it has no way in.
         */
        @Override
        protected void onDefineExtraOptions(
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext ctx) {
            ctx.addOption(ASSET_TAGS, EsTagTypeHandles.TAG_CONTAINER).withDefaultValue("").build();
            ctx.addOption(REQUIRE_TAGS, EsTagTypeHandles.TAG_CONTAINER).withDefaultValue("").build();
            ctx.addOption(IGNORE_TAGS, EsTagTypeHandles.TAG_CONTAINER).withDefaultValue("").build();
            ctx.addOption(OWNED_TAGS, EsTagTypeHandles.TAG_CONTAINER).withDefaultValue("").build();
            ctx.addOption(CANCEL_TAGS, EsTagTypeHandles.TAG_CONTAINER).withDefaultValue("").build();
            ctx.addOption(BLOCK_TAGS, EsTagTypeHandles.TAG_CONTAINER).withDefaultValue("").build();
            ctx.addOption(COST, EsAssetTypeHandles
                    .of(com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.EFFECT))
                    .withDefaultValue("").build();
            ctx.addOption(COOLDOWN, EsAssetTypeHandles
                    .of(com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.EFFECT))
                    .withDefaultValue("").build();
        }

        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            ctx.setOutput("level", activation == null ? 1 : activation.level());
            ctx.flow("next");
        }

        private String option(String id) {
            return optionValue(id, String.class, "");
        }

        /** What the author has typed on this node, as the record the runtime enforces. */
        public AbilitySettings settings() {
            return new AbilitySettings(
                    GameplayTagContainer.parse(option(ASSET_TAGS)),
                    new GameplayTagRequirements(GameplayTagContainer.parse(option(REQUIRE_TAGS)),
                            GameplayTagContainer.parse(option(IGNORE_TAGS)), null),
                    GameplayTagContainer.parse(option(OWNED_TAGS)),
                    GameplayTagContainer.parse(option(CANCEL_TAGS)),
                    GameplayTagContainer.parse(option(BLOCK_TAGS)),
                    option(COST), option(COOLDOWN));
        }

        /**
         * The gates of {@code graph}'s entry node, or {@link AbilitySettings#NONE} when it has none.
         *
         * <p>⚠️ The <b>first</b> entry when a graph somehow has two. A second {@code Activate
         * Ability} is already a graph that runs its ability twice, which is a different complaint;
         * what must not also happen is that which set of gates applies depends on save order.
         */
        public static AbilitySettings settingsOf(EsAbilityGraph graph) {
            for (NodeModel node : graph.entriesOf(OnActivate.class)) {
                if (node instanceof ICustomNodeModel custom && custom.getNode() instanceof OnActivate entry) {
                    return entry.settings();
                }
            }
            return AbilitySettings.NONE;
        }

        /** Puts stored gates back on the entry node, so the editor shows what the asset enforces. */
        public static void applySettings(EsAbilityGraph graph, AbilitySettings settings) {
            for (NodeModel node : graph.entriesOf(OnActivate.class)) {
                GraphAuthoring.setOption(node, ASSET_TAGS, settings.assetTags().write());
                GraphAuthoring.setOption(node, REQUIRE_TAGS, settings.activationRequirements().require().write());
                GraphAuthoring.setOption(node, IGNORE_TAGS, settings.activationRequirements().ignore().write());
                GraphAuthoring.setOption(node, OWNED_TAGS, settings.activationOwnedTags().write());
                GraphAuthoring.setOption(node, CANCEL_TAGS, settings.cancelAbilitiesWithTag().write());
                GraphAuthoring.setOption(node, BLOCK_TAGS, settings.blockAbilitiesWithTag().write());
                GraphAuthoring.setOption(node, COST, settings.costEffect());
                GraphAuthoring.setOption(node, COOLDOWN, settings.cooldownEffect());
                return;
            }
        }
    }

    /**
     * <b>Event On End Ability</b> — Unreal's {@code Event OnEndAbility}, run once when the
     * activation finishes however it finished.
     *
     * <p>⚠️ <b>One entry with a flag, not two entries.</b> Unreal folds cancellation into this node
     * as {@code WasCancelled}, and the reason is that almost everything an ability has to undo — a
     * tag it took, a camera it moved, a mover it owns — has to be undone <b>both</b> ways. Two
     * separate entries make "undo it whatever happened" the thing an author has to remember to write
     * twice, and the half they forget is always the interrupted one.
     */
    @NodeAttribute(name = "es_ability_ended", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class OnEnd extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** True when something took it away rather than the ability finishing of its own accord. */
        @OutputPort
        public boolean wasCancelled;

        @Override
        public void execute(ExecContext ctx) {
            // ⚠️ Read off the run's extra rather than a pin, because an end has no caller inside
            // the graph: the activation sets it before entering here.
            AbilityActivation activation = activationOf(ctx);
            ctx.setOutput("wasCancelled", activation != null && activation.wasCancelled());
            ctx.flow("next");
        }
    }

    /**
     * <b>Commit Ability</b> — spend the cost, start the cooldown. Unreal's {@code CommitAbility}.
     *
     * <p>⚠️⚠️ <b>Why this is a node an author places rather than something activation does.</b> An
     * ability is allowed to begin, look around, and decide not to happen — a targeted spell whose
     * target walked away, a combo step whose window closed. Committing at activation would charge
     * for all of those. So the gates are <b>checked</b> before the graph runs and <b>paid</b> when
     * the graph says so, and an ability that never commits never pays. It is Unreal's split and it
     * is the one thing about ability cost that surprises people.
     *
     * <p>⚠️ {@code committed} is false when the check failed between activation and here — the body
     * spent its stamina on something else in the meantime. <b>Nothing is applied</b> in that case,
     * and the ability is expected to end itself down the false branch, as Unreal's is.
     */
    @NodeAttribute(name = "es_ability_commit", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class Commit extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** Whether it went through; false means the cost was not paid and the cooldown did not start. */
        @OutputPort
        public boolean committed;

        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            boolean committed = activation != null
                    && activation.system().commitAbility(activation.spec().handle());
            ctx.setOutput("committed", committed);
            ctx.flow("next");
        }
    }

    /**
     * <b>End Ability</b> — the ability says it is finished. Unreal's {@code EndAbility}.
     *
     * <p>⚠️ Not the same node as the script's {@code End Ability}, which ends an ability <i>named</i>
     * on another body. This one ends the activation it is inside and takes no argument, because
     * inside an ability there is exactly one thing "this ability" can mean.
     */
    @NodeAttribute(name = "es_ability_end_self", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class EndSelf extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            if (activation != null) {
                activation.end(false);
            }
            // ⚠️ The flow continues. Unreal's EndAbility does not stop the node chain either — the
            // ability is over, but the statements after the call still run, and an author relying on
            // that is relying on Unreal's behaviour.
            ctx.flow("next");
        }
    }

    /**
     * <b>Cancel Ability</b> — the ability gives up. The same end as {@link EndSelf} with
     * {@code wasCancelled} set, which is what {@link OnEnd} reads.
     */
    @NodeAttribute(name = "es_ability_cancel_self", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class CancelSelf extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            if (activation != null) {
                activation.end(true);
            }
            ctx.flow("next");
        }
    }

    /**
     * <b>Get Ability Level</b> — Unreal's {@code GetAbilityLevel}. Pure, so a magnitude or a branch
     * can read it without an exec wire.
     *
     * <p>Reads {@code 1} outside an activation, which is what the editor's pin preview is and what a
     * spec granted without a level would say.
     */
    @NodeAttribute(name = "es_ability_get_level", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class GetLevel extends AnnotatedNode {
        @OutputPort
        public int level;

        @Override
        public void evaluate(EvalContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            ctx.setOutput("level", activation == null ? 1 : activation.level());
        }
    }

    /**
     * <b>Is Ability Ending</b> — true once something has ended this activation.
     *
     * <p>The reading a chain that is still unwinding needs: a wait that resumes after the ability was
     * cancelled finds this true, and an author who wants "do nothing more if it is over" has a pin
     * to branch on rather than a symptom to guess at.
     */
    @NodeAttribute(name = "es_ability_is_ending", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class IsEnding extends AnnotatedNode {
        @OutputPort
        public boolean ending;

        @Override
        public void evaluate(EvalContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            ctx.setOutput("ending", activation != null && activation.hasEnded());
        }
    }
}
