package com.lowdragmc.entitystudio.runtime.ability.async;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * What the two tag waits share — Unreal's {@code UAbilityAsync_WaitGameplayTag} ({@code AbilityAsync_WaitGameplayTag.cpp}):
 * the tag's count crossing zero on a body.
 *
 * <p>In Unreal's order: the listener first, then the body already in the state asked about answers at once
 * ({@code :16-27}) — "wait until stunned" on a body already stunned — before the node goes on; and then, unless
 * {@code onlyTriggerOnce}, every later crossing answers again until the action is ended.
 *
 * <p>The tag is matched as Unreal matches it: waiting on {@code state.stunned} is answered by {@code state.stunned.heavy}.
 * ⚠️ A count that crosses zero by more than one at once (two of the tag on in one go) still answers: Unreal's asks for the
 * new count to be exactly 1 or 0 ({@code :38}), as {@code Wait Gameplay Tag Add / Remove} here do not either. Once is once:
 * a chain that puts the tag back on inside the broadcast reaches an action already answered.
 */
public abstract sealed class AbilityAsyncWaitGameplayTag extends AbilityAsync
        permits AbilityAsyncWaitGameplayTagAdded, AbilityAsyncWaitGameplayTagRemoved {

    private final GameplayTag tag;
    private final boolean onlyTriggerOnce;

    @Nullable
    private AbilitySystemComponent.TagRegistration registration;

    private boolean answered;

    AbilityAsyncWaitGameplayTag(
            ScriptTaskHost host, @Nullable Entity targetActor, @Nullable GameplayTag tag, boolean onlyTriggerOnce) {
        super(host, targetActor);
        this.tag = tag == null ? GameplayTag.NONE : tag;
        this.onlyTriggerOnce = onlyTriggerOnce;
    }

    /** Whether the state waited for is a count above zero. */
    abstract boolean waitsForPresent();

    /** Tells whoever listens, as Unreal's {@code Added} / {@code Removed} broadcast. */
    abstract void broadcast();

    @Override
    public void activate() {
        AbilitySystemComponent system = getAbilitySystemComponent();
        if (system == null) {
            // Unreal logs a warning here (:29-33)
            WarnOnce.warn(
                    "ability-async-tag-no-system",
                    "[es] {} was given a body with no ability system, so it ends at "
                            + "once having waited for nothing",
                    getClass().getSimpleName());
            endAction();
            return;
        }
        registration = system.addTagListener(tag, EventType.NEW_OR_REMOVED, (changed, newCount, oldCount) -> {
            if ((newCount > 0) == waitsForPresent()) {
                answer();
            }
        });
        if ((system.tagCount(tag) > 0) == waitsForPresent()) {
            answer();
        }
    }

    /** Unreal's broadcast, then {@code EndAction} when only once; ended instead once its ability system is gone. */
    private void answer() {
        if (!shouldBroadcastDelegates()) {
            endAction();
            return;
        }
        if (answered && onlyTriggerOnce) {
            return;
        }
        answered = true;
        broadcast();
        if (onlyTriggerOnce) {
            endAction();
        }
    }

    @Override
    protected void unbind(AbilitySystemComponent system) {
        system.removeTagListener(registration);
        registration = null;
    }
}
