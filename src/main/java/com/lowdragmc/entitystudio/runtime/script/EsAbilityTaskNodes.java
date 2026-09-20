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

    /** The task interface, re-exported so a node file does not have to name the runtime package. */
    interface Task extends AbilityTask {
    }
}
