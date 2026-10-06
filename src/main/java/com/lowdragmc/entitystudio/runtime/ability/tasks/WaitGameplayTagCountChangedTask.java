package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Says each time a tag's count changes</b> — Unreal's {@code UAbilityTask_WaitGameplayTagCountChanged}
 * ({@code AbilityTask_WaitGameplayTagCountChanged.cpp:12-64}): every change, up or down, with the new count — the
 * tag's own and its children's, as Unreal counts them. Nothing as it starts, and it never ends by itself: it lasts until
 * the ability ends or the task is ended by name.
 *
 * <p>Another body with no ability system is said once, and this ability's own is watched instead, as Unreal's warns and
 * falls back ({@code :14-21}).
 *
 * <p>⚠️ Not Unreal's: its {@code OnDestroy} unbinds from the wrong list ({@code :60}, the new-or-removed one), so its
 * listener stays for good. This one's goes as the task does.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitGameplayTagCountChangedTask implements AbilityTask {

    /**
     * What {@link #tagCountChanged} hands over — Unreal's {@code FWaitGameplayTagCountDelegate}.
     *
     * @param tagCount the tag's count now, its children's included
     */
    @ScriptStruct
    @ScriptClass(category = "es_ability_task")
    public record Count(@ScriptProperty int tagCount) {
    }

    /** The tag's count changed. */
    @ScriptDelegate
    public final MulticastDelegate<Count> tagCountChanged = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final GameplayTag tag;
    @Nullable
    private final AbilitySystemComponent watched;
    @Nullable
    private AbilitySystemComponent.TagRegistration registration;

    private WaitGameplayTagCountChangedTask(AbilityActivation run, @Nullable GameplayTag tag, @Nullable Entity external) {
        this.run = run;
        this.tag = tag == null ? GameplayTag.NONE : tag;
        AbilitySystemComponent theirs = external == null ? null : AbilitySystems.of(external);
        if (external != null && theirs == null) {
            WarnOnce.warn("ability-task-tag-count-no-target",
                    "[es] Wait Gameplay Tag Count Change was given a body with no ability system to watch; it watches "
                            + "its own ability's instead");
        }
        this.watched = theirs != null ? theirs : run.system();
    }

    /**
     * Says each time a tag's count changes — Unreal's {@code WaitGameplayTagCountChange}.
     *
     * @param owningAbility             the ability it waits in
     * @param tag                       the tag
     * @param inOptionalExternalTarget  another body to watch; unwired, this ability's own
     * @return the task
     */
    @ScriptCallable
    public static WaitGameplayTagCountChangedTask waitGameplayTagCountChange(
            @ScriptPin(hidden = true) AbilityActivation owningAbility, GameplayTag tag,
            @Nullable Entity inOptionalExternalTarget) {
        return new WaitGameplayTagCountChangedTask(owningAbility, tag, inOptionalExternalTarget);
    }

    @Override
    public void activate() {
        if (watched != null) {
            registration = watched.addTagListener(tag, EventType.ANY_COUNT_CHANGE, (changed, newCount, oldCount) -> {
                if (run.shouldBroadcastTaskDelegates()) {
                    tagCountChanged.broadcast(new Count(newCount));
                }
            });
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
