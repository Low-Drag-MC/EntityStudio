package com.lowdragmc.entitystudio.core.ability;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What a gameplay event carries</b> — Unreal's {@code FGameplayEventData} (doc 33 §27).
 *
 * <p>An event is the ability system's own message bus: something happened, it is named by a tag,
 * and whoever cares was registered against that tag rather than against whoever sent it. Unreal
 * ships it because the alternative — the code that lands a hit knowing which abilities want to hear
 * about a hit — is the coupling that makes abilities stop being assets.
 *
 * @param tag        what happened
 * @param instigator whoever caused it, or null
 * @param target     whoever it happened to, or null
 * @param magnitude  a number the event carries — how hard, how far, how many
 *
 * <p>⚠️ <b>Unreal's {@code OptionalObject}, {@code ContextHandle} and {@code TargetData} are not
 * here yet</b>, and are named rather than quietly dropped: the first two need a variant type this
 * layer does not have, and {@code TargetData} is its own piece of work (doc 33 §28). A magnitude
 * and two actors is what every event in Unreal's own sample content actually uses.
 */
public record GameplayEventData(GameplayTag tag,
                                @Nullable Entity instigator,
                                @Nullable Entity target,
                                float magnitude) {

    public GameplayEventData {
        if (tag == null) {
            tag = GameplayTag.NONE;
        }
    }

    /** An event with nothing on it but its name. */
    public static GameplayEventData of(GameplayTag tag) {
        return new GameplayEventData(tag, null, null, 0f);
    }

    public static GameplayEventData of(GameplayTag tag, @Nullable Entity instigator,
                                       @Nullable Entity target, float magnitude) {
        return new GameplayEventData(tag, instigator, target, magnitude);
    }
}
