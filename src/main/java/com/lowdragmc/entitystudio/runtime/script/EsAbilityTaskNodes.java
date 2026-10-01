package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;

/**
 * <b>Ability tasks still written as nodes</b> — Unreal's {@code UAbilityTask} family is otherwise script members
 * (doc 47 §13): each task's Java class declares its factory and delegates, and is placed as a task node
 * ({@code MemberNodes.CallTask}). {@code Play Montage And Wait} follows them there with {@code Play Montage} (§13.4).
 *
 * <p>⚠️ Declared against {@link EsAbilityGraph} only: a wait that has to end with an ability has no meaning in a
 * character script, where nothing would ever take it away.
 */
public final class EsAbilityTaskNodes {

    public static final String GROUP = "es_ability_task";

    private EsAbilityTaskNodes() {
    }

    /** Class-load trigger — {@link EsAbilityGraph}'s constructor calls it. */
    public static void init() {
    }

    // ---- montages ------------------------------------------------------------------------

    /**
     * <b>Plays a montage and waits for it</b> — Unreal's {@code UAbilityTask_PlayMontageAndWait},
     * the task most abilities are built out of.
     *
     * <p>What it is over the plain {@code Play Montage}, which an ability graph could already use:
     *
     * <ul>
     *   <li><b>{@code stopWhenAbilityEnds}</b>, Unreal's {@code bStopWhenAbilityEnds} and on by
     *       default. The montage is the ability's; a cast that is interrupted should not leave its
     *       animation playing. Hand-wired, this is the line every author forgets, and the symptom —
     *       a character finishing a swing it was staggered out of — reads as an animation fault.</li>
     *   <li><b>The play is the activation's.</b> Its callbacks come back through the activation
     *       rather than through a script component, so an ability's montage pins fire inside the
     *       ability rather than on the character's script.</li>
     * </ul>
     *
     * <p>⚠️ It does not carry the prediction key yet — Unreal's
     * {@code FGameplayAbilityRepAnimMontage} needs ability activation itself to be predicted, which
     * this layer does not do (doc 33 §26.3).
     *
     * <p>⚠️ <b>No {@code OnCancelled} pin</b>, which Unreal has: {@code AbilityActivation.end}
     * clears its waits <i>before</i> the {@code On End Ability} entries run, so such a pin could
     * never fire. That flag lives on {@code On End Ability}.
     */
    @NodeAttribute(name = "es_task_play_montage_and_wait", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class PlayMontageAndWait extends AnnotatedNode {

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            EsMontageNodes.defineMontagePin(ctx);
        }

        @ExecInputPort
        public ExecutionFlow trigger;
        /**
         * Whose montage player to play on. Unwired is this ability's own body, which is Unreal's
         * avatar and the only thing its task can mean.
         */
        @InputPort
        public ESTarget target;
        @InputPort
        public float playRate = 1f;
        @InputPort
        public float startAt = 0f;
        @InputPort
        public String startingSection = "";
        /** Stop whatever else is playing in the montage's group first — {@code Play Montage}'s. */
        @InputPort
        public boolean stopAllMontages = true;
        /** Unreal's {@code bStopWhenAbilityEnds}: stop the montage if the ability ends first. */
        @InputPort
        public boolean stopWhenAbilityEnds = true;
        /** The key this play is made under — see {@code Play Montage}, which explains the pair. */
        @InputPort
        public int predictionKey = 0;
        /** How this play's root motion combines with the movement mode's — {@code Play Montage}'s. */
        @InputPort
        public MoveMixMode rootMotionMixMode = MoveMixMode.OVERRIDE_ALL;
        /** Whether the movement may still turn the body while this play carries it — {@code Play Montage}'s. */
        @InputPort
        public RootMotionTurn turnDuringRootMotion = RootMotionTurn.MOVER_SETTING;

        /** The blend-in finished — Unreal's {@code OnBlendedIn}. */
        @ExecOutputPort
        public ExecutionFlow onBlendedIn;
        /** It played to its end. */
        @ExecOutputPort
        public ExecutionFlow onCompleted;
        /** It began blending out, by reaching its end or by being stopped. */
        @ExecOutputPort
        public ExecutionFlow onBlendOut;
        /** Something cut it short. */
        @ExecOutputPort
        public ExecutionFlow onInterrupted;
        /**
         * A notify window of this play opened; {@code notifyName} says which. ⚠️ Unreal's
         * {@code PlayMontageAndWaitForEvent} is a separate sample-content task; ours hands the
         * notify over directly.
         */
        @ExecOutputPort
        public ExecutionFlow onNotifyBegin;
        /** A notify window of this play closed; {@code notifyName} says which. */
        @ExecOutputPort
        public ExecutionFlow onNotifyEnd;

        /** On the two notify pins: the notify's name. Empty on the others. */
        @OutputPort
        public String notifyName = "";
        @OutputPort
        public int instanceId = -1;
        @OutputPort
        public float length;
        /** The prediction key the play was made under — what to send with the request. */
        @OutputPort
        public int key;

        @Override
        public void execute(ExecContext ctx) {
            // resumed for an event of the play this node made — the same road Play Montage travels
            if (EsMontageNodes.resumedByCallback(ctx)) {
                return;
            }
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            if (!(context != null && context.latent() instanceof AbilityActivation activation && !activation.hasEnded())) {
                // an ability's graph run by something that is not an ability — a wire that looks connected and is not
                WarnOnce.warn("ability-task-no-activation:play-montage-and-wait",
                        "[es] Play Montage and Wait only works inside an ability that is running; it does nothing here");
                return;
            }
            EsMontageNodes.Played played = EsMontageNodes.play(ctx, "Play Montage and Wait");
            ctx.setOutput("instanceId", played.instanceId());
            ctx.setOutput("length", played.length());
            ctx.setOutput("key", played.key());
            if (played.instanceId() <= 0) {
                return;   // nothing played; the play helper has already said why
            }
            Boolean stop = ctx.getInput("stopWhenAbilityEnds", Boolean.class, true);
            if (stop == null || stop) {
                var player = played.player();
                int id = played.instanceId();
                activation.beginTask(() -> player.stopInstance(id, -1f));
            }
        }
    }
}
