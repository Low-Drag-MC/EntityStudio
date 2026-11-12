package com.lowdragmc.entitystudio.runtime.ability.async;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagCountChangedTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Says each time a tag's count changes on a body</b>, from any script — Unreal's
 * {@code UAbilityAsync_WaitGameplayTagCountChanged}: every change, up or down, with the new count, the tag's children
 * counted in. Nothing as it starts, and it never ends by itself.
 *
 * <p>⚠️ Not Unreal's: its {@code EndAction} unbinds from the wrong list ({@code AbilityAsync_WaitGameplayTagCountChanged.cpp:31},
 * the new-or-removed one), harmless there only because the ability system is forgotten with it; this one's listener goes
 * as the action ends.
 */
@ScriptClass(category = "es_ability_async")
public final class AbilityAsyncWaitGameplayTagCountChanged extends AbilityAsync {

    /** The tag's count changed. */
    @ScriptDelegate
    public final MulticastDelegate<WaitGameplayTagCountChangedTask.Count> tagCountChanged = new MulticastDelegate<>();

    private final GameplayTag tag;

    @Nullable
    private AbilitySystemComponent.TagRegistration registration;

    private AbilityAsyncWaitGameplayTagCountChanged(
            ScriptTaskHost host, @Nullable Entity targetActor, @Nullable GameplayTag tag) {
        super(host, targetActor);
        this.tag = tag == null ? GameplayTag.NONE : tag;
    }

    /**
     * Says each time a tag's count changes on a body — Unreal's {@code WaitGameplayTagCountChangedOnActor}.
     *
     * @param host        the run holding it
     * @param targetActor the body to watch; unwired, the script's own
     * @param tag         the tag
     * @return the action
     */
    @ScriptCallable(keywords = {"wait gameplay tag count", "tag count changed"})
    public static AbilityAsyncWaitGameplayTagCountChanged waitGameplayTagCountChangedOnActor(
            @ScriptPin(hidden = true) ScriptTaskHost host,
            @ScriptPin(defaultToSelf = true) @Nullable Entity targetActor,
            GameplayTag tag) {
        return new AbilityAsyncWaitGameplayTagCountChanged(host, targetActor, tag);
    }

    @Override
    public void activate() {
        AbilitySystemComponent system = getAbilitySystemComponent();
        if (system == null) {
            // Unreal logs a warning here (:22)
            WarnOnce.warn(
                    "ability-async-tag-count-no-system",
                    "[es] Wait Gameplay Tag Count Changed On Actor was given a "
                            + "body with no ability system, so it ends at once having waited for nothing");
            endAction();
            return;
        }
        registration = system.addTagListener(tag, EventType.ANY_COUNT_CHANGE, (changed, newCount, oldCount) -> {
            if (shouldBroadcastDelegates()) {
                tagCountChanged.broadcast(new WaitGameplayTagCountChangedTask.Count(newCount));
            } else {
                endAction();
            }
        });
    }

    @Override
    protected void unbind(AbilitySystemComponent system) {
        system.removeTagListener(registration);
        registration = null;
    }
}
