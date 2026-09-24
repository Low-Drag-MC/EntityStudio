package com.lowdragmc.entitystudio.core.ability;

import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What a gameplay event carries</b> — Unreal's {@code FGameplayEventData} (doc 33 §27,
 * {@code GameplayAbilityTypes.h:214–268}).
 *
 * <p>An event is the ability system's own message bus: something happened, it is named by a tag,
 * and whoever cares was registered against that tag rather than against whoever sent it. Unreal
 * ships it because the alternative — the code that lands a hit knowing which abilities want to hear
 * about a hit — is the coupling that makes abilities stop being assets.
 *
 * @param tag            what happened
 * @param instigator     whoever caused it, or null
 * @param target         whoever it happened to, or null
 * @param magnitude      a number the event carries — how hard, how far, how many
 * @param instigatorTags what the cause was — an attack's own tags ({@code attack.heavy}); Unreal's
 *                       {@code InstigatorTags}
 * @param targetTags     what the one it happened to was at that moment — its owned tags; Unreal's
 *                       {@code TargetTags}
 * @param context        where it came from, the hit included — Unreal's {@code ContextHandle}
 * @param targetData     who and where — for a hit, the body it struck with the hit itself; Unreal's
 *                       {@code TargetData}
 *
 * <p>⚠️ <b>Unreal's {@code OptionalObject} / {@code OptionalObject2} are not here</b>, and are named
 * rather than quietly dropped: they need a variant type this layer does not have.
 */
public record GameplayEventData(GameplayTag tag,
                                @Nullable Entity instigator,
                                @Nullable Entity target,
                                float magnitude,
                                GameplayTagContainer instigatorTags,
                                GameplayTagContainer targetTags,
                                EffectContext context,
                                @Nullable TargetData targetData) {

    public GameplayEventData {
        if (tag == null) {
            tag = GameplayTag.NONE;
        }
        instigatorTags = instigatorTags == null ? GameplayTagContainer.EMPTY : instigatorTags;
        targetTags = targetTags == null ? GameplayTagContainer.EMPTY : targetTags;
        context = context == null ? EffectContext.NONE : context;
    }

    /** An event with nothing on it but its name. */
    public static GameplayEventData of(GameplayTag tag) {
        return of(tag, null, null, 0f);
    }

    public static GameplayEventData of(GameplayTag tag, @Nullable Entity instigator,
                                       @Nullable Entity target, float magnitude) {
        return new GameplayEventData(tag, instigator, target, magnitude, null, null, null, null);
    }
}
