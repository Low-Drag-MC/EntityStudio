package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.target.GameplayAbilityTargetActor;
import com.lowdragmc.entitystudio.runtime.ability.target.TargetActorClasses;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitCancelTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitConfirmCancelTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitConfirmTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitInputPressTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitInputReleaseTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitNetSyncTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitTargetDataTask;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.Overlap;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnParameters;
import com.lowdragmc.entitystudio.runtime.targeting.Targeting;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingSourceContext;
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
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Consumer;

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
     * <p>⚠️ Fires immediately when the tag is <b>already</b> there, as Unreal's {@code Activate} does,
     * and the thing an author means by "wait until stunned" — not "wait until it is applied again". A
     * task that waited for a change would hang for ever on a body that was already in the state being
     * asked about.
     *
     * <p>⚠️ And then <b>keeps listening</b> unless {@code onlyTriggerOnce}: every later arrival fires
     * {@code added} again until the ability ends. Unreal's default ({@code OnlyTriggerOnce = false},
     * {@code AbilityTask_WaitGameplayTag.h:27}), as {@link WaitGameplayEvent}'s is. It used to stop
     * after the first answer with no way to say otherwise — and "go on only once the tag is really
     * gone" needs a wait that is still there when a second waiter's move has put the tag back.
     *
     * <p>The tag is matched as Unreal matches it ({@code HasMatchingGameplayTag}): waiting on
     * {@code state.stunned} is answered by {@code state.stunned.heavy}.
     */
    @NodeAttribute(name = "es_task_wait_tag_added", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class WaitTagAdded extends AnnotatedNode {
        public static final String TAG_PIN = "tag";

        @ExecInputPort
        public ExecutionFlow trigger;
        /** Stop after the first answer — Unreal's {@code OnlyTriggerOnce}, off as Unreal's is. */
        @InputPort
        public boolean onlyTriggerOnce = false;
        @ExecOutputPort
        public ExecutionFlow added;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineTagPin(ctx, TAG_PIN);
        }

        @Override
        public void execute(ExecContext ctx) {
            awaitTag(ctx, ctx.getInput(TAG_PIN, String.class, ""), "added", true,
                    "Wait Gameplay Tag Added");
        }
    }

    /** The tag a task waits on — Unreal's {@code Tag} / {@code EventTag} pin. */
    static void defineTagPin(IPortDefinitionContext ctx, String id) {
        ctx.addInputPort(id, EsTagTypeHandles.TAG)
                .withDisplayName(Component.translatable("es.event.param.tag"))
                .build();
    }

    /**
     * <b>Waits until a tag leaves the body</b> — Unreal's
     * {@code UAbilityTask_WaitGameplayTagRemoved}. Fires immediately when it is not there already,
     * and keeps listening unless {@code onlyTriggerOnce}, for the reasons {@link WaitTagAdded} gives.
     *
     * <p>⚠️ An answer can be <b>stale</b>, as Unreal's can: one removal tells every waiter in turn with
     * the count it had when it happened ({@code GatherTagChangeDelegates} captures it,
     * {@code GameplayEffectTypes.cpp:875}), so a waiter told after another waiter has put the tag back
     * is still told it is gone. A graph that must not act on that asks {@code Has Tag} again behind
     * the pin — and a wait that keeps listening is still there for the removal that is real.
     */
    @NodeAttribute(name = "es_task_wait_tag_removed", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class WaitTagRemoved extends AnnotatedNode {
        public static final String TAG_PIN = "tag";

        @ExecInputPort
        public ExecutionFlow trigger;
        /** Stop after the first answer — Unreal's {@code OnlyTriggerOnce}, off as Unreal's is. */
        @InputPort
        public boolean onlyTriggerOnce = false;
        @ExecOutputPort
        public ExecutionFlow removed;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineTagPin(ctx, TAG_PIN);
        }

        @Override
        public void execute(ExecContext ctx) {
            awaitTag(ctx, ctx.getInput(TAG_PIN, String.class, ""), "removed", false,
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
        Boolean onlyOnce = ctx.getInput("onlyTriggerOnce", Boolean.class, false);
        boolean once = onlyOnce != null && onlyOnce;
        // already in the state being waited for: answer now rather than never — and, unless once, go
        // on listening, as Unreal's Activate does (AbilityTask_WaitGameplayTag.cpp:26-40). The flow is
        // queued, so the listener below is in place before anything behind the pin runs
        if (system.hasTag(tag) == wantPresent) {
            ctx.flow(pin);
            if (once) {
                return;
            }
        }
        EsAbilityTasks.await(ctx, what, once, resumer -> {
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
        @ExecOutputPort
        public ExecutionFlow changed;
        /** What it is now. */
        @OutputPort
        public float value;

        /** The attribute, picked as Get Float Attribute's is — the same id either way. */
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addInputPort("attribute", EsScriptTypeHandles.ATTRIBUTE)
                    .withDisplayName(Component.translatable("kg.pin.attribute"))
                    .withDefaultValue("")
                    .build();
        }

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
     * <b>Waits for an event sent to this body</b> — Unreal's {@code UAbilityTask_WaitGameplayEvent}
     * ({@code AbilityTask_WaitGameplayEvent.cpp}), with its four settings and its defaults.
     *
     * <p>The counterpart of {@code Send Gameplay Event}, and the reason that node is worth having:
     * whoever sends the event does not have to know which abilities care. A parry that waits on
     * {@code event.blocked} is installed by granting it; a swing that pays for itself when it lands
     * waits on its own hit event and commits the cost there.
     *
     * <ul>
     *   <li>{@code onlyTriggerOnce} — false by default, as Unreal's: a swing that hits three bodies is
     *       three events, and the wait answers every one until the ability ends. It used to stop after
     *       the first while its tooltip said otherwise.</li>
     *   <li>{@code onlyMatchExact} — <b>true</b> by default, as Unreal's: {@code event.hit} does not hear
     *       {@code event.hit.critical} unless this is off. It used to be hierarchical only.</li>
     *   <li>{@code externalTarget} — another body's events instead of this one's.</li>
     * </ul>
     */
    @NodeAttribute(name = "es_task_wait_gameplay_event", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class WaitGameplayEvent extends AnnotatedNode {
        public static final String TAG_PIN = "tag";

        @ExecInputPort
        public ExecutionFlow trigger;
        /** Another body to listen to — Unreal's {@code OptionalExternalTarget}. Unwired is this ability's own. */
        @InputPort
        public Entity externalTarget;
        @InputPort
        public boolean onlyTriggerOnce = false;
        @InputPort
        public boolean onlyMatchExact = true;
        @ExecOutputPort
        public ExecutionFlow received;
        /** Everything the event carried — {@code Break Gameplay Event Data} reads it. */
        @OutputPort
        public GameplayEventData payload;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineTagPin(ctx, TAG_PIN);
        }

        @Override
        public void execute(ExecContext ctx) {
            if (EsAbilityTasks.resumed(ctx, "payload")) {
                return;
            }
            AbilitySystemComponent system = EsAbilityTasks.systemOf(ctx);
            var external = ctx.getInput("externalTarget", Entity.class, null);
            if (external != null) {
                system = AbilitySystems.of(external);
            }
            String written = ctx.getInput(TAG_PIN, String.class, "");
            GameplayTag tag = written == null || written.isEmpty()
                    ? GameplayTag.NONE : GameplayTag.of(written);
            if (system == null || tag.isNone()) {
                EsAbilityTasks.await(ctx, "Wait Gameplay Event", resumer -> null);
                return;
            }
            Boolean once = ctx.getInput("onlyTriggerOnce", Boolean.class, false);
            Boolean exact = ctx.getInput("onlyMatchExact", Boolean.class, true);
            AbilitySystemComponent listened = system;
            EsAbilityTasks.await(ctx, "Wait Gameplay Event", once != null && once, resumer -> {
                var registration = listened.addEventListener(tag, exact == null || exact,
                        event -> resumer.fire("received", event));
                return () -> listened.removeEventListener(registration);
            });
        }
    }

    // ---- overlaps -------------------------------------------------------------------------

    /**
     * <b>Waits for this body to start overlapping something</b> — Unreal's
     * {@code UAbilityTask_WaitOverlap}, <b>with the meaning its name has</b> (doc 41 §10.7).
     *
     * <p>⚠️ A deliberate difference. Unreal's binds its root component's {@code OnComponentHit} —
     * <i>blocking</i> hits — and its header says so: "Fixme: this is still incomplete … Only actually
     * activates on Blocking hits" ({@code AbilityTask_WaitOverlap.h:16–20}). This waits for an overlap to
     * begin: the body's first pair with another ({@code On Actor Begin Overlap}), or one volume's when
     * {@code volume} is wired. What stays Unreal's: it fires once, ends, and hands the other body over as
     * one {@code SingleTargetHit}.
     */
    @NodeAttribute(name = "es_task_wait_overlap", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class WaitOverlap extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        /** One volume of this body to watch — a Get Component. Unwired is the whole body. */
        @InputPort
        public ESComponent volume;
        @ExecOutputPort
        public ExecutionFlow onOverlap;
        /** The body it began overlapping, as one entry — its volume, when it was one of its volumes. */
        @OutputPort
        public TargetDataHandle targetData;

        @Override
        public void execute(ExecContext ctx) {
            if (EsAbilityTasks.resumed(ctx, "targetData")) {
                return;
            }
            AbilitySystemComponent system = EsAbilityTasks.systemOf(ctx);
            var avatar = system == null ? null : system.hostEntity();
            var watched = ctx.getInput("volume", ESComponent.class, null);
            if (watched != null && !(watched instanceof ColliderComponent)) {
                // a component that is not a volume would otherwise quietly widen the wait to the whole body
                WarnOnce.warn("wait-overlap-not-volume:" + ctx.getNode().getUid(),
                        "[es] Wait Overlap was handed a {}, which is not a Collider — it waits on nothing",
                        watched.getClass().getSimpleName());
                return;
            }
            if (avatar == null) {
                EsAbilityTasks.await(ctx, "Wait Overlap", resumer -> null);
                return;
            }
            EsAbilityTasks.await(ctx, "Wait Overlap", resumer -> {
                Consumer<Overlap> heard = overlap -> {
                    var mine = overlap.volume();
                    var from = mine != null ? mine.worldPositionAbsolute() : avatar.position();
                    resumer.fire("onOverlap", TargetDataHandle.fromHitResult(
                            HitResult.found(overlap.other(),
                                    overlap.otherVolume(), from, mine, false)));
                };
                var subscription = watched instanceof ColliderComponent one
                        ? one.onBeginOverlap(heard)
                        : Body.of(avatar).onBeginOverlap(heard);
                return subscription::close;
            });
        }
    }

    // ---- targeting -----------------------------------------------------------------------

    /**
     * <b>Runs a targeting preset from this ability's body</b> — Unreal's {@code UAbilityTask_PerformTargeting}
     * ({@code AbilityTask_PerformTargeting.cpp}): {@code PerformTargetingRequest}, and with
     * {@code initialTargets} wired {@code PerformFilteringRequest}.
     *
     * <p>Now, {@code On Target Ready} fires at once and the task is over; with {@code allowAsync} it fires from
     * the server tick that finishes the search, once, and the ability ending first takes the search out of
     * the queue.
     *
     * <p>⚠️ The body is both source <b>and instigator</b>. Unreal's task never sets the instigator, so a preset's
     * "ignore the instigator" does nothing there; here it leaves this body out, as its name says.
     */
    @NodeAttribute(name = "es_task_perform_targeting", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class PerformTargeting extends AnnotatedNode {

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            EsTargetDataNodes.definePresetPin(ctx);
        }

        /** Read by reflection for the pin's constant — the pin itself is defined above. */
        public String preset = "";
        @ExecInputPort
        public ExecutionFlow trigger;
        /** Unreal's {@code bAllowAsync}: spread over server ticks, answering later. */
        @InputPort
        public boolean allowAsync = false;
        /** Bodies to start from — Unreal's {@code PerformFilteringRequest}'s {@code InTargets}. */
        @InputPort
        public List<Entity> initialTargets;
        @ExecOutputPort
        public ExecutionFlow onTargetReady;
        @OutputPort
        public List<Entity> targets;
        @OutputPort
        public List<HitResult> hitResults;
        @OutputPort
        public TargetDataHandle targetData;

        @Override
        @SuppressWarnings("unchecked")
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            var resume = context == null ? null : context.extra(EsAbilityTasks.TaskResume.class);
            if (resume != null && resume.take(ctx.getNode())) {
                EsTargetDataNodes.writeResults(ctx,
                        resume.value() instanceof TargetingRequest done
                                ? done : null);
                ctx.flow(resume.pin());
                return;
            }
            AbilitySystemComponent system = EsAbilityTasks.systemOf(ctx);
            var avatar = system == null ? null : system.hostEntity();
            if (avatar == null) {
                EsAbilityTasks.await(ctx, "Perform Targeting", resumer -> null);
                return;
            }
            var searching = TargetingSourceContext.of(avatar)
                    .withInstigator(avatar);
            List<Entity> initial =
                    ctx.getInput("initialTargets", List.class, null);
            var found = EsTargetDataNodes.presetOf(context, ctx.getInput(EsTargetDataNodes.PRESET_PIN, String.class, ""),
                    "Perform Targeting");
            Boolean async = ctx.getInput("allowAsync", Boolean.class, false);
            if (async == null || !async) {
                EsTargetDataNodes.writeResults(ctx, Targeting.execute(
                        found, searching, initial == null ? List.of() : initial));
                ctx.flow("onTargetReady");
                return;
            }
            EsAbilityTasks.await(ctx, "Perform Targeting", resumer -> {
                var request = Targeting.startAsync(found, searching,
                        initial == null ? List.of() : initial, done -> resumer.fire("onTargetReady", done));
                return () -> Targeting.remove(request);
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

    // ---- the player's confirm and cancel (doc 41 §17.10) ----------------------------------------

    /**
     * <b>Wait Confirm Cancel</b> — Unreal's {@code WaitConfirmCancel} ({@link WaitConfirmCancelTask}): on
     * the player's copy it
     * hears {@code Input Confirm} / {@code Input Cancel} and tells the server; on the server's copy it hears
     * what the player's copy told it. The first of the two ends it.
     */
    @NodeAttribute(name = "es_task_wait_confirm_cancel", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class WaitConfirmCancel extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow onConfirm;
        @ExecOutputPort
        public ExecutionFlow onCancel;

        @Override
        public void execute(ExecContext ctx) {
            if (EsAbilityTasks.resumed(ctx, null)) {
                return;
            }
            var run = EsAbilityTasks.activationOf(ctx);
            EsAbilityTasks.await(ctx, "Wait Confirm Cancel", resumer -> run == null ? null
                    : new WaitConfirmCancelTask(run, () -> resumer.fire("onConfirm", null),
                    () -> resumer.fire("onCancel", null)));
        }
    }

    /**
     * <b>Wait Confirm</b> — Unreal's {@code WaitConfirm} ({@link WaitConfirmTask}): until the server confirms
     * this predicted run; at once anywhere it is not predicting.
     */
    @NodeAttribute(name = "es_task_wait_confirm", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class WaitConfirm extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow onConfirm;

        @Override
        public void execute(ExecContext ctx) {
            if (EsAbilityTasks.resumed(ctx, null)) {
                return;
            }
            var run = EsAbilityTasks.activationOf(ctx);
            EsAbilityTasks.await(ctx, "Wait Confirm", resumer -> run == null ? null
                    : new WaitConfirmTask(run, () -> resumer.fire("onConfirm", null)));
        }
    }

    /**
     * <b>Wait Cancel</b> — Unreal's {@code WaitCancel} ({@link WaitCancelTask}): the cancel half of
     * {@link WaitConfirmCancel} alone.
     */
    @NodeAttribute(name = "es_task_wait_cancel", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class WaitCancel extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow onCancel;

        @Override
        public void execute(ExecContext ctx) {
            if (EsAbilityTasks.resumed(ctx, null)) {
                return;
            }
            var run = EsAbilityTasks.activationOf(ctx);
            EsAbilityTasks.await(ctx, "Wait Cancel", resumer -> run == null ? null
                    : new WaitCancelTask(run, () -> resumer.fire("onCancel", null)));
        }
    }

    /**
     * <b>Wait Net Sync</b> — Unreal's {@code WaitNetSync} ({@link WaitNetSyncTask}): goes on once the client's run
     * and the server's have both reached it, as the sync type says who waits; at once where nobody is on the other
     * side.
     */
    @NodeAttribute(name = "es_task_wait_net_sync", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class WaitNetSync extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @InputPort
        public WaitNetSyncTask.SyncType syncType = WaitNetSyncTask.SyncType.BOTH_WAIT;
        @ExecOutputPort
        public ExecutionFlow onSync;

        @Override
        public void execute(ExecContext ctx) {
            if (EsAbilityTasks.resumed(ctx, null)) {
                return;
            }
            var run = EsAbilityTasks.activationOf(ctx);
            var type = ctx.getInput("syncType", WaitNetSyncTask.SyncType.class, WaitNetSyncTask.SyncType.BOTH_WAIT);
            EsAbilityTasks.await(ctx, "Wait Net Sync", resumer -> run == null ? null
                    : new WaitNetSyncTask(run, type, () -> resumer.fire("onSync", null)));
        }
    }

    /**
     * <b>Wait Input Press</b> — Unreal's {@code WaitInputPress} ({@link WaitInputPressTask}): the input this grant
     * answers to going down. The owner's client hears its own press and tells the server; the server's run of a
     * player's body waits for that.
     */
    @NodeAttribute(name = "es_task_wait_input_press", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class WaitInputPress extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        /** Fire at once if the input is already held — Unreal's {@code bTestAlreadyPressed}. */
        @InputPort
        public boolean testAlreadyPressed;
        @ExecOutputPort
        public ExecutionFlow onPress;
        /** How long it waited, in seconds, by this side's own clock. */
        @OutputPort
        public float timeWaited;

        @Override
        public void execute(ExecContext ctx) {
            if (EsAbilityTasks.resumed(ctx, "timeWaited")) {
                return;
            }
            var run = EsAbilityTasks.activationOf(ctx);
            boolean test = Boolean.TRUE.equals(ctx.getInput("testAlreadyPressed", Boolean.class, false));
            EsAbilityTasks.await(ctx, "Wait Input Press", resumer -> run == null ? null
                    : new WaitInputPressTask(run, test, waited -> resumer.fire("onPress", (float) waited)));
        }
    }

    /**
     * <b>Wait Input Release</b> — Unreal's {@code WaitInputRelease} ({@link WaitInputReleaseTask}): the input this
     * grant answers to coming up — what a charge-and-release attack waits on.
     */
    @NodeAttribute(name = "es_task_wait_input_release", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class WaitInputRelease extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        /** Fire at once if the input is not held — Unreal's {@code bTestAlreadyReleased}. */
        @InputPort
        public boolean testAlreadyReleased;
        @ExecOutputPort
        public ExecutionFlow onRelease;
        /** Seconds since the wait began — Unreal's {@code TimeHeld}, which is that too. */
        @OutputPort
        public float timeHeld;

        @Override
        public void execute(ExecContext ctx) {
            if (EsAbilityTasks.resumed(ctx, "timeHeld")) {
                return;
            }
            var run = EsAbilityTasks.activationOf(ctx);
            boolean test = Boolean.TRUE.equals(ctx.getInput("testAlreadyReleased", Boolean.class, false));
            EsAbilityTasks.await(ctx, "Wait Input Release", resumer -> run == null ? null
                    : new WaitInputReleaseTask(run, test, held -> resumer.fire("onRelease", (float) held)));
        }
    }

    // ---- target actors (doc 41 §17.10) ------------------------------------------------------

    /**
     * The task, with its two pins wired to the node: a wait's last answer takes the wait off before the node runs
     * on (so the node may start it anew), any other keeps it.
     */
    private static WaitTargetDataTask answering(EsAbilityTasks.Resumer resumer,
                                                BiFunction<Consumer<TargetDataHandle>, Consumer<TargetDataHandle>, WaitTargetDataTask> make) {
        WaitTargetDataTask[] task = new WaitTargetDataTask[1];
        task[0] = make.apply(data -> answer(resumer, task[0], "validData", data),
                data -> answer(resumer, task[0], "cancelled", data));
        return task[0];
    }

    private static void answer(EsAbilityTasks.Resumer resumer, WaitTargetDataTask task, String pin, TargetDataHandle data) {
        if (task.isLastAnswer()) {
            resumer.finish(pin, data);
        } else {
            resumer.fire(pin, data);
        }
    }

    /**
     * <b>Wait Target Data</b> — Unreal's {@code WaitTargetData} ({@link WaitTargetDataTask}): puts up a target
     * actor of the chosen class — a prefab with one at its root; its {@code ExposeOnSpawn} parameters are the
     * pins below the class — and waits for what it hands back.
     *
     * <p>⚠️ With no class picked it waits on nothing and says so; Unreal's asserts.
     */
    @NodeAttribute(name = "es_task_wait_target_data", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class WaitTargetData extends AnnotatedNode implements SpawnClassPins.Spawner {
        @ExecInputPort
        public ExecutionFlow trigger;
        @InputPort
        public WaitTargetDataTask.ConfirmationType confirmationType = WaitTargetDataTask.ConfirmationType.INSTANT;
        @ExecOutputPort
        public ExecutionFlow validData;
        @ExecOutputPort
        public ExecutionFlow cancelled;
        @OutputPort
        public TargetDataHandle data;

        private static final Set<String> TAKEN = Set.of("trigger", "confirmationType", "validData", "cancelled", "data");

        @Override
        public String classRef() {
            return optionValue(SpawnClassPins.CLASS_OPTION, String.class, "");
        }

        @Override
        public String mirror() {
            return optionValue(SpawnClassPins.MIRROR_OPTION, String.class, "");
        }

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            SpawnClassPins.defineOptions(ctx, "es.node.option.target_actor_class", TargetActorClasses::isTargetActorClass);
        }

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            SpawnClassPins.definePins(ctx, SpawnClassPins.parameters(classRef(), mirror()), TAKEN);
        }

        @Override
        public void execute(ExecContext ctx) {
            if (EsAbilityTasks.resumed(ctx, "data")) {
                return;
            }
            var run = EsAbilityTasks.activationOf(ctx);
            ResourceLocation targetClass = SpawnClassPins.classOf(
                    ctx.getOption(SpawnClassPins.CLASS_OPTION, String.class, ""));
            var confirmation = confirmationOf(ctx);
            Entity avatar = run == null ? null : run.system().hostEntity();
            Map<String, Object> values = targetClass == null || avatar == null ? Map.of()
                    : SpawnClassPins.read(ctx, SpawnParameters.of(targetClass,
                    ESAssets.installed(avatar.level().isClientSide())), TAKEN);
            EsAbilityTasks.await(ctx, "Wait Target Data", confirmation != WaitTargetDataTask.ConfirmationType.CUSTOM_MULTI,
                    resumer -> run == null || targetClass == null ? null
                            : answering(resumer, (valid, cancel) -> WaitTargetDataTask.waitTargetData(run, confirmation,
                            targetClass, values, valid, cancel)));
        }
    }

    /**
     * <b>Wait Target Data Using Actor</b> — Unreal's {@code WaitTargetDataUsingActor}: the same wait with an actor
     * spawned beforehand ({@code Spawn Prefab}) — taken down again on a copy that should not have one up.
     * {@code targetActor} takes the actor, or the object it is on.
     */
    @NodeAttribute(name = "es_task_wait_target_data_using_actor", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class WaitTargetDataUsingActor extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @InputPort
        public WaitTargetDataTask.ConfirmationType confirmationType = WaitTargetDataTask.ConfirmationType.INSTANT;
        @InputPort
        public ESTarget targetActor;
        @ExecOutputPort
        public ExecutionFlow validData;
        @ExecOutputPort
        public ExecutionFlow cancelled;
        @OutputPort
        public TargetDataHandle data;

        @Override
        public void execute(ExecContext ctx) {
            if (EsAbilityTasks.resumed(ctx, "data")) {
                return;
            }
            var run = EsAbilityTasks.activationOf(ctx);
            var actor = switch (ctx.getInput("targetActor", ESTarget.class, null)) {
                case GameplayAbilityTargetActor component -> component;
                case ESObject object -> object.getComponent(GameplayAbilityTargetActor.class);
                case null, default -> null;
            };
            var confirmation = confirmationOf(ctx);
            EsAbilityTasks.await(ctx, "Wait Target Data Using Actor",
                    confirmation != WaitTargetDataTask.ConfirmationType.CUSTOM_MULTI,
                    resumer -> run == null || actor == null ? null
                            : answering(resumer, (valid, cancel) -> WaitTargetDataTask.usingActor(run, confirmation,
                            actor, valid, cancel)));
        }
    }

    private static WaitTargetDataTask.ConfirmationType confirmationOf(ExecContext ctx) {
        var confirmation = ctx.getInput("confirmationType", WaitTargetDataTask.ConfirmationType.class,
                WaitTargetDataTask.ConfirmationType.INSTANT);
        return confirmation == null ? WaitTargetDataTask.ConfirmationType.INSTANT : confirmation;
    }

}
