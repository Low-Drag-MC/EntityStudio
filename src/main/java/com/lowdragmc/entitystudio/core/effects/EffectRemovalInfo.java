package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import org.jetbrains.annotations.Nullable;

/**
 * <b>How an active effect came off</b> — Unreal's {@code FGameplayEffectRemovalInfo}, what every removal tells whoever
 * was listening for it.
 *
 * @implNote {@code GameplayEffectTypes.h:809-837}.
 *
 * @param prematureRemoval   whether something took it off before it ran out — a cure, a dispel, a removal by handle;
 *                           false when its clock ran out. ⚠️ On a client's copy it is always false, as Unreal's
 *                           effectively is: the copy is taken off when the authority's is, and never learns why
 * @param predictionRejected whether it was a client's prediction the server refused
 * @param stackCount         how many stacks it had when it came off
 * @param effectContext      where it came from
 * @param activeEffect       the effect itself, for Java — Unreal's {@code ActiveEffect}, which no Blueprint sees
 */
@ScriptStruct
@ScriptClass(threadSafe = true)
public record EffectRemovalInfo(@ScriptProperty boolean prematureRemoval,
                                @ScriptProperty boolean predictionRejected,
                                @ScriptProperty int stackCount,
                                @ScriptProperty EffectContext effectContext,
                                @Nullable ActiveEffect activeEffect) {

    /** What a removal that never happened reports — Unreal's default-constructed info, on an invalid handle. */
    public static final EffectRemovalInfo NONE = new EffectRemovalInfo(false, false, 0, EffectContext.NONE, null);

    public EffectRemovalInfo {
        effectContext = effectContext == null ? EffectContext.NONE : effectContext;
    }

    /** The info for {@code effect}, coming off now. */
    public static EffectRemovalInfo of(ActiveEffect effect, boolean prematureRemoval, boolean predictionRejected) {
        return new EffectRemovalInfo(prematureRemoval, predictionRejected, effect.stacks(),
                effect.spec().context(), effect);
    }
}
