package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;

/**
 * <b>What happens to one active effect</b> — Unreal's {@code FActiveGameplayEffectEvents}
 * ({@code GameplayEffectTypes.h:996-1002}), one set per effect: it came off, its stacks moved, its clock moved, it
 * went dormant or woke. Reached through {@link ActiveEffect#events()}; what happens to <i>any</i> effect on a body is
 * the ability system's to tell ({@link ActiveEffects.Listener}).
 *
 * <p>⚠️ Told on every copy that holds the effect — the authority's, a predicting client's and a client's copy of the
 * authority's — each from what that copy saw happen: a client's copy hears its stacks and its clock move when the
 * authority's numbers arrive.
 */
public final class ActiveEffectEvents {

    /** It came off — Unreal's {@code OnEffectRemoved}. */
    public final MulticastDelegate<EffectRemovalInfo> onEffectRemoved = new MulticastDelegate<>();
    /** Its stack count moved — Unreal's {@code OnStackChanged}. */
    public final MulticastDelegate<StackChange> onStackChanged = new MulticastDelegate<>();
    /** Its duration clock started over or was lengthened — Unreal's {@code OnTimeChanged}. */
    public final MulticastDelegate<TimeChange> onTimeChanged = new MulticastDelegate<>();
    /** It went dormant, or woke — Unreal's {@code OnInhibitionChanged}. */
    public final MulticastDelegate<InhibitionChange> onInhibitionChanged = new MulticastDelegate<>();

    /**
     * An effect's stack count moved — Unreal's {@code FOnActiveGameplayEffectStackChange}.
     *
     * @param activeHandle       which effect
     * @param newStackCount      how many stacks it has now
     * @param previousStackCount how many it had
     */
    @ScriptStruct
    @ScriptClass(threadSafe = true)
    public record StackChange(@ScriptProperty int activeHandle, @ScriptProperty int newStackCount,
                              @ScriptProperty int previousStackCount) {
    }

    /**
     * An effect's duration clock moved — Unreal's {@code FOnActiveGameplayEffectTimeChange}, whose start time is the
     * world's seconds; ours is the game tick the clock started on.
     *
     * @param activeHandle    which effect
     * @param startTick       the game tick its clock now counts from
     * @param durationSeconds how long it now lasts from there
     */
    public record TimeChange(int activeHandle, long startTick, float durationSeconds) {
    }

    /**
     * An effect went dormant or woke — Unreal's {@code FOnActiveGameplayEffectInhibitionChanged}.
     *
     * @param activeHandle which effect
     * @param inhibited    whether it is dormant now
     */
    public record InhibitionChange(int activeHandle, boolean inhibited) {
    }
}
