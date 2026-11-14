package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import org.jetbrains.annotations.Nullable;

/**
 * How an active effect came off — Unreal's {@code FGameplayEffectRemovalInfo}, what every removal tells whoever
 * was listening for it.
 *
 * @param prematureRemoval   whether something took it off before it ran out — a cure, a dispel, a removal by handle;
 *                           false when its clock ran out. On a client it is always false for an effect the server
 *                           applied: the client's copy comes off when the server's does, and never learns why
 * @param predictionRejected whether it was a client's prediction the server refused
 * @param stackCount         how many stacks it had when it came off
 * @param effectContext      where it came from
 * @param activeEffect       the effect itself, for Java — Unreal's {@code ActiveEffect}, which no Blueprint sees
 * @implNote The always-false {@code prematureRemoval} on a client copy is what Unreal does in practice: its client
 *           copy ({@code FActiveGameplayEffect::PreReplicatedRemove}) only reports a premature removal when it holds a
 *           duration timer, and a copy received from the server never does.
 */
@ScriptStruct
@ScriptClass(threadSafe = true)
public record EffectRemovalInfo(
        @ScriptProperty boolean prematureRemoval,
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
        return new EffectRemovalInfo(
                prematureRemoval,
                predictionRejected,
                effect.stacks(),
                effect.spec().context(),
                effect);
    }
}
