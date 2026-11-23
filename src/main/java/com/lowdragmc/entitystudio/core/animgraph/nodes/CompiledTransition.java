package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import org.jetbrains.annotations.Nullable;

/**
 * One compiled transition. {@code rule} fires it when it reads above 0.5 — a transition-rule graph compiled to an
 * expression, a variable read, or a Java condition — or is null: then only the exit-time condition can fire it, and
 * with neither it never fires (the compiler warns).
 */
public final class CompiledTransition {
    final int target;

    @Nullable
    final ValuePin rule;

    final float duration;
    final boolean hasExitTime;
    final float exitTime;
    /**
     * Slot of the per-bone blend profile this transition crossfades with, or {@code -1} for the ordinary
     * whole-skeleton crossfade — Unreal's {@code FAnimationActiveTransitionEntry::BlendProfile} ("Specifying this will
     * make the transition evaluate per-bone"). An index rather than the profile because the table exists only once a
     * skeleton does; {@code AnimGraphBinding} expands every slot the graph declared.
     */
    final int profileIndex;
    /**
     * The shape of this crossfade's alpha over time — Unreal's transition {@code BlendMode}, applied to the linear
     * progress by {@code FAlphaBlend::AlphaToBlendOption}. Never null; {@link AlphaBlendOption#DEFAULT} is Unreal's own
     * default, so a transition that sets nothing eases as Unreal's does rather than staying linear.
     */
    final AlphaBlendOption blendMode;
    /**
     * The shape {@link AlphaBlendOption#CUSTOM} reads — Unreal's {@code CustomBlendCurve}, likewise passed beside the
     * mode; held here (doc 53), no keys being linear.
     *
     * <p>Never null, and carried whatever the mode is: the keys an author drew are part of the transition, so switching
     * the mode away from Custom and back finds them where they were left. Shared by every instance of the graph: read,
     * never changed.
     */
    final RichCurve blendCurve;
    /**
     * Seconds that must have passed since the target state was last entered before this transition may be taken
     * again, or a negative number for no such rule — Unreal's {@code MinTimeBeforeReentry}, which compares
     * {@code WorldTime - LastStateEntryTime[NextState]}.
     *
     * <p>About the target, not this transition: what it stops is two states whose rules are both true trading places
     * every frame, which is a fact about how recently you were there.
     */
    final float minTimeBeforeReentry;
    /** What this transition fires as it starts, finishes or is cut short — see {@link Notifies}. */
    final Notifies notifies;

    /**
     * The notifies a transition fires, baked once by the compiler the way Unreal bakes them into the generated class
     * ({@code FAnimationTransitionBetweenStates::StartNotify / EndNotify / InterruptNotify}).
     *
     * @param start     fired the moment the transition begins, or null when the author named none
     * @param end       fired when the crossfade completes — and only if no newer transition was
     *                  taken before it did, as completing the newer one retires this one unfinished
     * @param interrupt fired when a newer transition is taken while this crossfade is still the
     *                  newest one running
     */
    public record Notifies(@Nullable NotifyEvent start, @Nullable NotifyEvent end, @Nullable NotifyEvent interrupt) {

        public static final Notifies NONE = new Notifies(null, null, null);
    }

    public CompiledTransition(
            int target, @Nullable ValuePin rule, float duration, boolean hasExitTime, float exitTime) {
        this(target, rule, duration, hasExitTime, exitTime, -1);
    }

    public CompiledTransition(
            int target,
            @Nullable ValuePin rule,
            float duration,
            boolean hasExitTime,
            float exitTime,
            int profileIndex) {
        this(target, rule, duration, hasExitTime, exitTime, profileIndex, AlphaBlendOption.DEFAULT, -1f);
    }

    public CompiledTransition(
            int target,
            @Nullable ValuePin rule,
            float duration,
            boolean hasExitTime,
            float exitTime,
            int profileIndex,
            AlphaBlendOption blendMode,
            float minTimeBeforeReentry) {
        this(
                target,
                rule,
                duration,
                hasExitTime,
                exitTime,
                profileIndex,
                blendMode,
                minTimeBeforeReentry,
                new RichCurve(),
                Notifies.NONE);
    }

    public CompiledTransition(
            int target,
            @Nullable ValuePin rule,
            float duration,
            boolean hasExitTime,
            float exitTime,
            int profileIndex,
            AlphaBlendOption blendMode,
            float minTimeBeforeReentry,
            RichCurve blendCurve,
            Notifies notifies) {
        this.notifies = notifies == null ? Notifies.NONE : notifies;
        this.target = target;
        this.rule = rule;
        this.duration = Math.max(0f, duration);
        this.hasExitTime = hasExitTime;
        this.exitTime = exitTime;
        this.profileIndex = profileIndex;
        this.blendMode = blendMode == null ? AlphaBlendOption.DEFAULT : blendMode;
        this.minTimeBeforeReentry = minTimeBeforeReentry;
        this.blendCurve = blendCurve == null ? new RichCurve() : blendCurve;
    }

    /** Never null — see {@link #blendMode}. */
    public AlphaBlendOption blendMode() {
        return blendMode;
    }

    /** Never null — see {@link #blendCurve}. */
    public RichCurve blendCurve() {
        return blendCurve;
    }

    /** Never null — see {@link Notifies}. */
    public Notifies notifies() {
        return notifies;
    }

    public float minTimeBeforeReentry() {
        return minTimeBeforeReentry;
    }

    public int target() {
        return target;
    }

    public boolean hasRule() {
        return rule != null;
    }

    /** @return the graph slot of this transition's blend profile, or {@code -1} when it has none. */
    public int profileIndex() {
        return profileIndex;
    }
}
