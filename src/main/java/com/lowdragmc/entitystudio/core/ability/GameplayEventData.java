package com.lowdragmc.entitystudio.core.ability;

import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * What a gameplay event carries.
 *
 * <p>An event is the ability system's message: something happened, it is named by a tag, and whoever
 * listens for that tag hears it. The sender does not need to know who listens — the code that lands a
 * hit does not know which abilities react to a hit.
 *
 * @param tag             what happened
 * @param instigator      whoever caused it, or null
 * @param target          whoever it happened to, or null
 * @param magnitude       a number the event carries — how hard, how far, how many
 * @param instigatorTags  what the cause was — an attack's own tags ({@code attack.heavy})
 * @param targetTags      what the one it happened to was at that moment — its owned tags
 * @param context         where it came from, the hit included
 * @param targetData      who and where — for a hit, one entry holding the hit. Never null
 * @param optionalObject  anything else the sender wants to hand over, or null
 * @param optionalObject2 a second one
 * @implNote Unreal's {@code FGameplayEventData}, with every one of its fields under its names
 *           ({@code InstigatorTags}, {@code TargetTags}, {@code ContextHandle}, {@code TargetData},
 *           {@code OptionalObject}, {@code OptionalObject2}).
 */
@ScriptStruct
@ScriptClass(threadSafe = true)
public record GameplayEventData(
        @ScriptProperty(name = "eventTag") GameplayTag tag,
        @ScriptProperty @Nullable Entity instigator,
        @ScriptProperty @Nullable Entity target,
        @ScriptProperty(name = "eventMagnitude") float magnitude,
        @ScriptProperty GameplayTagContainer instigatorTags,
        @ScriptProperty GameplayTagContainer targetTags,
        @ScriptProperty(name = "contextHandle") EffectContext context,
        @ScriptProperty TargetDataHandle targetData,
        @ScriptProperty @Nullable Object optionalObject,
        @ScriptProperty @Nullable Object optionalObject2) {

    public GameplayEventData {
        if (tag == null) {
            tag = GameplayTag.NONE;
        }
        instigatorTags = instigatorTags == null ? GameplayTagContainer.EMPTY : instigatorTags;
        targetTags = targetTags == null ? GameplayTagContainer.EMPTY : targetTags;
        context = context == null ? EffectContext.NONE : context;
        targetData = targetData == null ? TargetDataHandle.EMPTY : targetData;
    }

    /** An event with nothing on it but its name. */
    public static GameplayEventData of(GameplayTag tag) {
        return of(tag, null, null, 0f);
    }

    public static GameplayEventData of(
            GameplayTag tag, @Nullable Entity instigator, @Nullable Entity target, float magnitude) {
        return new GameplayEventData(tag, instigator, target, magnitude, null, null, null, null, null, null);
    }

    /** The same event under another name — a death told to the killer as a kill. */
    public GameplayEventData withTag(GameplayTag other) {
        return new GameplayEventData(
                other,
                instigator,
                target,
                magnitude,
                instigatorTags,
                targetTags,
                context,
                targetData,
                optionalObject,
                optionalObject2);
    }
}
