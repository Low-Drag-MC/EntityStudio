package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits for an event sent to a body</b> — Unreal's {@code UAbilityTask_WaitGameplayEvent}
 * ({@code AbilityTask_WaitGameplayEvent.cpp}): the counterpart of {@code Send Gameplay Event}, so whoever sends it need
 * not know which abilities care. A parry waits on {@code event.blocked}; a swing that pays for itself when it lands
 * waits on its own hit event and commits the cost there.
 *
 * <p>Unreal's defaults: every event until the ability ends — a swing that hits three bodies is three events — and only
 * the tag itself, not one under it, unless {@code onlyMatchExact} is off.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitGameplayEventTask implements AbilityTask {

    /**
     * What {@link #eventReceived} hands over — Unreal's {@code FWaitGameplayEventDelegate}.
     *
     * @param payload everything the event carried — {@code Break Gameplay Event Data} reads it
     */
    @ScriptStruct
    @ScriptClass(category = "es_ability_task")
    public record Received(@ScriptProperty GameplayEventData payload) {}

    /** An event arrived. */
    @ScriptDelegate
    public final MulticastDelegate<Received> eventReceived = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final GameplayTag tag;

    @Nullable
    private final AbilitySystemComponent watched;

    private final boolean onlyTriggerOnce;
    private final boolean onlyMatchExact;

    @Nullable
    private AbilitySystemComponent.EventRegistration registration;

    private boolean answered;

    private WaitGameplayEventTask(
            AbilityActivation run,
            @Nullable GameplayTag tag,
            @Nullable Entity external,
            boolean onlyTriggerOnce,
            boolean onlyMatchExact) {
        this.run = run;
        this.tag = tag == null ? GameplayTag.NONE : tag;
        this.watched = external != null ? AbilitySystems.of(external) : run.system();
        this.onlyTriggerOnce = onlyTriggerOnce;
        this.onlyMatchExact = onlyMatchExact;
    }

    /**
     * Waits for an event sent to this body — Unreal's {@code WaitGameplayEvent}.
     *
     * @param owningAbility          the ability it waits in
     * @param eventTag               the event
     * @param optionalExternalTarget another body's events instead; unwired, this ability's own
     * @param onlyTriggerOnce        stop after the first
     * @param onlyMatchExact         only the tag itself — off, a tag under it as well
     * @return the task
     */
    @ScriptCallable
    public static WaitGameplayEventTask waitGameplayEvent(
            @ScriptPin(hidden = true) AbilityActivation owningAbility,
            GameplayTag eventTag,
            @Nullable Entity optionalExternalTarget,
            boolean onlyTriggerOnce,
            @ScriptPin(defaultValue = "true") boolean onlyMatchExact) {
        return new WaitGameplayEventTask(
                owningAbility, eventTag, optionalExternalTarget, onlyTriggerOnce, onlyMatchExact);
    }

    @Override
    public void activate() {
        if (tag.isNone()) {
            // Unreal says nothing, and does what this does: a filter of no tag is an empty one, which hears every event
            // (AbilityTask_WaitGameplayEvent.cpp:39, AbilitySystemComponent_Abilities.cpp:2598), and an exact wait on
            // no
            // tag hears only one sent with none (:2587) — an author who forgot the tag hears it here
            String ability = run.spec().def().id();
            WarnOnce.warn(
                    (onlyMatchExact ? "ability-task-no-event-tag-exact-" : "ability-task-no-event-tag-") + ability,
                    onlyMatchExact
                            ? "a Wait Gameplay Event of '{}' was given no event tag, so it hears only an event sent "
                                    + "with none"
                            : "a Wait Gameplay Event of '{}' was given no event tag, so it hears every event",
                    ability);
        }
        if (watched != null) {
            registration = watched.addEventListener(tag, onlyMatchExact, this::received);
        }
    }

    /**
     * Unreal's {@code GameplayEventContainerCallback}: broadcast, then {@code EndTask} when only once — and once is
     * once: a chain that sends the same event inside the broadcast reaches a task already answered.
     */
    private void received(GameplayEventData event) {
        if (answered && onlyTriggerOnce) {
            return;
        }
        answered = true;
        if (run.shouldBroadcastTaskDelegates()) {
            eventReceived.broadcast(new Received(event));
        }
        if (onlyTriggerOnce) {
            run.endTask(this);
        }
    }

    @Override
    public void cancel() {
        if (watched != null && registration != null) {
            watched.removeEventListener(registration);
            registration = null;
        }
    }
}
