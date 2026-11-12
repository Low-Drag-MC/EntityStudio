package com.lowdragmc.entitystudio.runtime.ability.async;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits on a body's ability system from any script</b> — Unreal's {@code UAbilityAsync}
 * ({@code Abilities/Async/AbilityAsync.h}): what an ability task waits on, for a graph that is no ability — a body's own
 * script, a state tree node's graph. Unreal's say "if used in an ability graph, this async action will wait even after
 * activation ends"; here the run holding it is its host (Unreal's graph frame keeping it alive), so it lasts as long as
 * that run lets it — in an ability's graph, the activation.
 *
 * <p>It goes quiet once the body's ability system is gone, as Unreal's broadcast only while its weakly held component is
 * valid ({@code AbilityAsync.cpp:24-33}), and ends itself when it then hears anything. {@link #endAction} is Unreal's
 * {@code EndAction}: no more delegates, and the run lets go of it.
 *
 * <p>A body with no ability system is no target: the action ends as it starts, nothing told, and the node goes on — as
 * Unreal's factories hand back an action whose {@code Activate} ends it.
 */
@ScriptClass(category = "es_ability_async")
public abstract class AbilityAsync implements ScriptTask {

    protected final ScriptTaskHost host;

    @Nullable
    private AbilitySystemComponent abilitySystem;

    protected AbilityAsync(ScriptTaskHost host, @Nullable Entity targetActor) {
        this.host = host;
        setAbilityActor(targetActor);
    }

    /** The ability system of {@code actor}, or none — Unreal's {@code SetAbilityActor}. */
    public final void setAbilityActor(@Nullable Entity actor) {
        abilitySystem = actor == null ? null : AbilitySystems.of(actor);
    }

    /** Unreal's {@code SetAbilitySystemComponent}. */
    public final void setAbilitySystemComponent(@Nullable AbilitySystemComponent system) {
        abilitySystem = system;
    }

    /** The ability system it waits on while there is one — Unreal's weak pointer, which reads null once it is gone. */
    @Nullable
    public final AbilitySystemComponent getAbilitySystemComponent() {
        AbilitySystemComponent system = abilitySystem;
        return system == null || system.isDestroyed() ? null : system;
    }

    /** Whether what it heard is told — Unreal's {@code ShouldBroadcastDelegates}: while its ability system is there. */
    public boolean shouldBroadcastDelegates() {
        return getAbilitySystemComponent() != null;
    }

    /**
     * Ends the action: nothing more is told, and the run lets go of it — Unreal's {@code EndAction}, which a one-time
     * wait calls once answered and a longer one may be ended with.
     */
    @ScriptCallable(keywords = "stop waiting")
    public final void endAction() {
        if (host.hasTask(this)) {
            // the host cancels it as it lets go
            host.endTask(this);
        } else {
            cancel();
        }
    }

    /** Ends the action — Unreal's {@code Cancel}, which on these is {@link #endAction} ({@code AbilityAsync.cpp:9-13}). */
    @ScriptCallable(name = "cancel", keywords = "stop waiting")
    public final void cancelAction() {
        endAction();
    }

    /** Whether it still waits — Unreal's {@code IsActive}: while it would tell what it hears. */
    @ScriptCallable(pure = true)
    public final boolean isActive() {
        return shouldBroadcastDelegates();
    }

    /** Unreal's {@code EndAction} body, as its host lets go: the listeners taken back, and the ability system forgotten. */
    @Override
    public final void cancel() {
        AbilitySystemComponent system = abilitySystem;
        if (system != null) {
            unbind(system);
        }
        abilitySystem = null;
    }

    /** Takes back whatever {@link #activate} added on {@code system}; safe when nothing was. */
    protected abstract void unbind(AbilitySystemComponent system);
}
