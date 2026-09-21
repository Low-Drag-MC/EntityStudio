package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;

/**
 * <b>Ability tasks</b> — Unreal's {@code UAbilityTask} family, the verbs an ability waits on
 * (doc 33 §26).
 *
 * <p>An ability graph could already branch, apply effects, read attributes and play montages: what
 * it had no way to say was <b>"and then wait until…"</b> other than the clock. That is what these
 * are. Every one of them shares {@link EsAbilityTasks}'s three-line shape — resumed, already
 * waiting, or start — and every one of them is given back when the ability ends, which is the half
 * a hand-written listener always forgets.
 *
 * <p>⚠️ Declared against {@link EsAbilityGraph} only, like everything in
 * {@link EsAbilityGraphNodes}: a wait that has to end with an ability has no meaning in a character
 * script, where nothing would ever take it away.
 *
 * <p><b>Unreal's list, and where we are in it.</b> Done here: {@code WaitGameplayTagAdd},
 * {@code WaitGameplayTagRemove}, {@code WaitAttributeChange}, {@code PlayMontageAndWait}.
 * {@code WaitDelay} needs no node — a {@code Delay} inside an ability is already cleared by the
 * activation, which is exactly what Unreal's task adds over a plain timer. The rest are listed in
 * doc 33 §26 with what each is blocked on.
 */
public final class EsAbilityTaskNodes {

    public static final String GROUP = "es_ability_task";

    private EsAbilityTaskNodes() {
    }

    /** Class-load trigger — {@link EsAbilityGraph}'s constructor calls it. */
    public static void init() {
    }

    // ---- tags ----------------------------------------------------------------------------

    /**
     * <b>Waits until a tag is on the body</b> — Unreal's {@code UAbilityTask_WaitGameplayTagAdded}.
     *
     * <p>⚠️ Fires immediately when the tag is <b>already</b> there, which is Unreal's
     * {@code bTriggerOnce}/{@code OnlyTriggerOnce} behaviour for this task and the thing an author
     * means by "wait until stunned" — not "wait until it is applied again". A task that waited for
     * a change would hang for ever on a body that was already in the state being asked about.
     */
    @NodeAttribute(name = "es_task_wait_tag_added", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class WaitTagAdded extends AnnotatedNode {
        public static final String TAG_OPTION = "tag";

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow added;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            ctx.addOption(TAG_OPTION, EsTagTypeHandles.TAG).withDefaultValue("").build();
        }

        @Override
        public void execute(ExecContext ctx) {
            awaitTag(ctx, optionValue(TAG_OPTION, String.class, ""), "added", true,
                    "Wait Gameplay Tag Added");
        }
    }

    /**
     * <b>Waits until a tag leaves the body</b> — Unreal's
     * {@code UAbilityTask_WaitGameplayTagRemoved}. Fires immediately when it is not there already,
     * for the reason {@link WaitTagAdded} gives.
     */
    @NodeAttribute(name = "es_task_wait_tag_removed", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class WaitTagRemoved extends AnnotatedNode {
        public static final String TAG_OPTION = "tag";

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow removed;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            ctx.addOption(TAG_OPTION, EsTagTypeHandles.TAG).withDefaultValue("").build();
        }

        @Override
        public void execute(ExecContext ctx) {
            awaitTag(ctx, optionValue(TAG_OPTION, String.class, ""), "removed", false,
                    "Wait Gameplay Tag Removed");
        }
    }

    /**
     * The shared half of the two tag tasks: subscribe to the tag's combined count and fire when it
     * crosses zero the way this node wants.
     *
     * <p>⚠️ {@code NEW_OR_REMOVED} rather than every count change: a second application of a stacking
     * effect is not the body becoming stunned, and a task that fired on it would hand an author a
     * "wait until stunned" that goes off while already stunned.
     */
    private static void awaitTag(ExecContext ctx, String written, String pin,
                                 boolean wantPresent, String what) {
        if (EsAbilityTasks.resumed(ctx, null)) {
            return;
        }
        AbilitySystemComponent system = EsAbilityTasks.systemOf(ctx);
        GameplayTag tag = written == null || written.isEmpty() ? GameplayTag.NONE : GameplayTag.of(written);
        if (system == null || tag.isNone()) {
            EsAbilityTasks.await(ctx, what, resumer -> null);   // says why, registers nothing
            return;
        }
        // already in the state being waited for: answer now rather than never
        if (system.hasTag(tag) == wantPresent) {
            ctx.flow(pin);
            return;
        }
        EsAbilityTasks.await(ctx, what, resumer -> {
            var registration = system.addTagListener(tag, EventType.NEW_OR_REMOVED,
                    (changed, newCount, oldCount) -> {
                        if ((newCount > 0) == wantPresent) {
                            resumer.fire(pin, null);
                        }
                    });
            return () -> system.removeTagListener(registration);
        });
    }

    // ---- attributes ----------------------------------------------------------------------

    /**
     * <b>Waits until an attribute moves</b> — Unreal's {@code UAbilityTask_WaitAttributeChange}.
     *
     * <p>Hands out what it moved to and what it moved from, so "wait until health drops" is a
     * branch on the two rather than a second read that may already have moved again.
     *
     * <p>⚠️ On the <b>current</b> value, not the base: an author asking "did my armour change"
     * means the number the game uses, and a buff that raises it without touching the base is
     * exactly the case they are waiting for. Unreal's task listens to the same
     * ({@code GetGameplayAttributeValueChangeDelegate}).
     */
    @NodeAttribute(name = "es_task_wait_attribute_change", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class WaitAttributeChange extends AnnotatedNode {

        @ExecInputPort
        public ExecutionFlow trigger;
        /** The attribute's id, {@code namespace:path} — the same spelling {@code Get Attribute} takes. */
        @InputPort
        public String attribute = "";
        @ExecOutputPort
        public ExecutionFlow changed;
        /** What it is now. */
        @OutputPort
        public float value;

        @Override
        public void execute(ExecContext ctx) {
            if (EsAbilityTasks.resumed(ctx, "value")) {
                return;
            }
            AbilitySystemComponent system = EsAbilityTasks.systemOf(ctx);
            String id = ctx.getInput("attribute", String.class, "");
            if (system == null || id == null || id.isEmpty()) {
                EsAbilityTasks.await(ctx, "Wait Attribute Change", resumer -> null);
                return;
            }
            AttributeContainer attributes = system.attributes();
            EsAbilityTasks.await(ctx, "Wait Attribute Change", resumer -> {
                AttributeContainer.Listener listener = (owner, def, oldValue, newValue) -> {
                    if (matches(def, id)) {
                        resumer.fire("changed", newValue);
                    }
                };
                attributes.addListener(listener);
                return () -> attributes.removeListener(listener);
            });
        }

        private static boolean matches(AttributeDef def, String id) {
            return def != null && id.equals(def.id());
        }
    }

    // ---- gameplay events -------------------------------------------------------------------

    /**
     * <b>Waits for an event sent to this body</b> — Unreal's {@code UAbilityTask_WaitGameplayEvent}.
     *
     * <p>The counterpart of {@code Send Gameplay Event}, and the reason that node is worth having:
     * whoever sends the event does not have to know which abilities care. A parry that waits on
     * {@code event.blocked} is installed by granting it.
     *
     * <p>⚠️ <b>Hierarchical</b>: waiting on {@code event.hit} hears {@code event.hit.critical}. The
     * payload's own tag is handed out, so a graph can still tell which arrived.
     */
    @NodeAttribute(name = "es_task_wait_gameplay_event", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class WaitGameplayEvent extends AnnotatedNode {
        public static final String TAG_OPTION = "tag";

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow received;
        /** The number the event carried — how hard, how far, how many. */
        @OutputPort
        public float magnitude;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            ctx.addOption(TAG_OPTION, EsTagTypeHandles.TAG).withDefaultValue("").build();
        }

        @Override
        public void execute(ExecContext ctx) {
            if (EsAbilityTasks.resumed(ctx, "magnitude")) {
                return;
            }
            AbilitySystemComponent system = EsAbilityTasks.systemOf(ctx);
            String written = optionValue(TAG_OPTION, String.class, "");
            GameplayTag tag = written == null || written.isEmpty()
                    ? GameplayTag.NONE : GameplayTag.of(written);
            if (system == null || tag.isNone()) {
                EsAbilityTasks.await(ctx, "Wait Gameplay Event", resumer -> null);
                return;
            }
            EsAbilityTasks.await(ctx, "Wait Gameplay Event", resumer -> {
                var registration = system.addEventListener(tag,
                        event -> resumer.fire("received", event.magnitude()));
                return () -> system.removeEventListener(registration);
            });
        }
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
     * <p>⚠️⚠️ <b>What it does NOT do yet, said plainly rather than left to look finished:</b> it does
     * not carry the prediction key for you. Unreal's task hands the montage to the ability system,
     * which replicates it as {@code FGameplayAbilityRepAnimMontage} under the activation's own
     * prediction key — and that needs ability activation itself to be predicted, which this layer
     * does not do yet (doc 33 §26.3). Until then a predicted play threads the key through an RPC by
     * hand exactly as {@code Play Montage} does, and this node is the authority-side and
     * single-player half.
     *
     * <p>⚠️ <b>No {@code OnCancelled} pin</b>, which Unreal has. An activation clears what it is
     * waiting on <i>before</i> its {@code On End Ability} entries run, deliberately, so that a wait
     * cannot fire into a graph that is already unwinding ({@code AbilityActivation.end}). A pin here
     * would therefore be one that never fires, which is worse than not having it — "was cancelled"
     * is {@code On End Ability}'s flag, where the rest of an ability's teardown already lives.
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
        public com.lowdragmc.entitystudio.runtime.prefab.ESTarget target;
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
         * A notify window of this play opened; {@code notifyName} says which.
         *
         * <p>⚠️ Unreal's task has no such pin — its {@code PlayMontageAndWaitForEvent} is a separate
         * task in its sample content, because a notify there reaches an ability only as a gameplay
         * event. Ours travels the same road as the other four and costs nothing to hand over, and an
         * ability that has to act on the frame the blade is live is the ordinary case rather than an
         * advanced one.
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
            var activation = EsAbilityTasks.activationOf(ctx);
            if (activation == null) {
                EsAbilityTasks.await(ctx, "Play Montage and Wait", resumer -> null);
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
                activation.beginTask(ctx.getNode().getUid(), () -> player.stopInstance(id, -1f));
            }
        }
    }
}
