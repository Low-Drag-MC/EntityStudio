package com.lowdragmc.entitystudio.runtime.ability.async;

import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEventTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits for an event sent to a body</b>, from any script — Unreal's {@code UAbilityAsync_WaitGameplayEvent}
 * ({@code AbilityAsync_WaitGameplayEvent.cpp}): {@code Wait Gameplay Event}'s counterpart outside an ability. Every event
 * until it is ended, or the first with {@code onlyTriggerOnce}; only the tag itself unless {@code onlyMatchExact} is off.
 * Nothing as it starts — an event is heard as it is sent.
 *
 * <p>⚠️ Once is once: a chain that sends the same event inside the broadcast reaches an action already answered, as the
 * ability task's does.
 */
@ScriptClass(category = "es_ability_async")
public final class AbilityAsyncWaitGameplayEvent extends AbilityAsync {

    /** An event arrived. */
    @ScriptDelegate
    public final MulticastDelegate<WaitGameplayEventTask.Received> eventReceived = new MulticastDelegate<>();

    private final GameplayTag tag;
    private final boolean onlyTriggerOnce;
    private final boolean onlyMatchExact;

    @Nullable
    private AbilitySystemComponent.EventRegistration registration;

    private boolean answered;

    private AbilityAsyncWaitGameplayEvent(
            ScriptTaskHost host,
            @Nullable Entity targetActor,
            @Nullable GameplayTag tag,
            boolean onlyTriggerOnce,
            boolean onlyMatchExact) {
        super(host, targetActor);
        this.tag = tag == null ? GameplayTag.NONE : tag;
        this.onlyTriggerOnce = onlyTriggerOnce;
        this.onlyMatchExact = onlyMatchExact;
    }

    /**
     * Waits until an event is sent to a body — Unreal's {@code WaitGameplayEventToActor}.
     *
     * @param host            the run holding it
     * @param targetActor     the body whose events it waits for; unwired, the script's own
     * @param eventTag        the event
     * @param onlyTriggerOnce stop after the first
     * @param onlyMatchExact  only the tag itself — off, a tag under it as well
     * @return the action
     */
    @ScriptCallable(keywords = {"wait gameplay event", "gameplay event"})
    public static AbilityAsyncWaitGameplayEvent waitGameplayEventToActor(
            @ScriptPin(hidden = true) ScriptTaskHost host,
            @ScriptPin(defaultToSelf = true) @Nullable Entity targetActor,
            GameplayTag eventTag,
            boolean onlyTriggerOnce,
            @ScriptPin(defaultValue = "true") boolean onlyMatchExact) {
        return new AbilityAsyncWaitGameplayEvent(host, targetActor, eventTag, onlyTriggerOnce, onlyMatchExact);
    }

    @Override
    public void activate() {
        AbilitySystemComponent system = getAbilitySystemComponent();
        if (system == null) {
            endAction();
            return;
        }
        registration = system.addEventListener(tag, onlyMatchExact, this::received);
    }

    /** Unreal's {@code GameplayEventContainerCallback} ({@code :46-62}). */
    private void received(GameplayEventData event) {
        if (!shouldBroadcastDelegates()) {
            endAction();
            return;
        }
        if (answered && onlyTriggerOnce) {
            return;
        }
        answered = true;
        eventReceived.broadcast(new WaitGameplayEventTask.Received(event));
        if (onlyTriggerOnce) {
            endAction();
        }
    }

    @Override
    protected void unbind(AbilitySystemComponent system) {
        system.removeEventListener(registration);
        registration = null;
    }
}
