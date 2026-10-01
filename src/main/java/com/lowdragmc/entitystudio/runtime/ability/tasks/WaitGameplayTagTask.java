package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What the two tag waits share</b> — Unreal's {@code UAbilityTask_WaitGameplayTag}
 * ({@code AbilityTask_WaitGameplayTagBase.cpp}): the body it watches, and the tag's count crossing zero.
 *
 * <p>⚠️ Answers at once when the body is <b>already</b> in the state asked about, as Unreal's {@code Activate} does
 * ({@code AbilityTask_WaitGameplayTag.cpp:26-43}) — "wait until stunned" on a body already stunned — and then, unless
 * {@code onlyTriggerOnce}, keeps listening: every later arrival answers again until the ability ends.
 *
 * <p>The tag is matched as Unreal matches it ({@code HasMatchingGameplayTag}): waiting on {@code state.stunned} is
 * answered by {@code state.stunned.heavy}.
 */
public abstract sealed class WaitGameplayTagTask implements AbilityTask
        permits WaitGameplayTagAddedTask, WaitGameplayTagRemovedTask {

    protected final AbilityActivation run;
    private final GameplayTag tag;
    @Nullable
    private final AbilitySystemComponent watched;
    private final boolean onlyTriggerOnce;
    @Nullable
    private AbilitySystemComponent.TagRegistration registration;

    /** {@code external} is Unreal's {@code SetExternalTarget}: another body's, which may have no ability system. */
    WaitGameplayTagTask(AbilityActivation run, @Nullable GameplayTag tag, @Nullable Entity external,
                        boolean onlyTriggerOnce) {
        this.run = run;
        this.tag = tag == null ? GameplayTag.NONE : tag;
        this.watched = external != null ? AbilitySystems.of(external) : run.system();
        this.onlyTriggerOnce = onlyTriggerOnce;
    }

    /** Whether the state waited for is a count above zero. */
    abstract boolean waitsForPresent();

    /** Tells whoever listens, as Unreal's {@code Added} / {@code Removed} broadcast. */
    abstract void broadcast();

    @Override
    public void activate() {
        if (tag.isNone()) {
            // Unreal says nothing — an author who forgot the tag hears it here; what follows is still Unreal's
            WarnOnce.warn("ability-task-no-tag:" + getClass().getSimpleName(),
                    "[es] {} was given no tag, so it watches nothing", getClass().getSimpleName());
        }
        if (watched != null && watched.hasTag(tag) == waitsForPresent()) {
            answer();
            if (onlyTriggerOnce) {
                return;
            }
        }
        if (watched != null) {
            registration = watched.addTagListener(tag, EventType.NEW_OR_REMOVED, (changed, newCount, oldCount) -> {
                if ((newCount > 0) == waitsForPresent()) {
                    answer();
                }
            });
        }
    }

    private void answer() {
        if (run.shouldBroadcastTaskDelegates()) {
            broadcast();
        }
        if (onlyTriggerOnce) {
            run.endTask(this);
        }
    }

    @Override
    public void cancel() {
        if (watched != null && registration != null) {
            watched.removeTagListener(registration);
            registration = null;
        }
    }
}
