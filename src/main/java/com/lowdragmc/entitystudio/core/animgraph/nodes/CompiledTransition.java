package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;
import com.lowdragmc.entitystudio.core.montage.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.BlendCurve;

/**
 * One compiled transition. {@code rule} is the compiled transition-rule graph (nullable:
 * no rule → only the exit-time condition can fire it; with neither it never fires — the
 * compiler warns).
 */
public final class CompiledTransition {
    final int target;
    final ExprProgram rule; // nullable
    final float duration;
    final boolean hasExitTime;
    final float exitTime;
    /**
     * Slot of the per-bone blend profile this transition crossfades with, or {@code -1} for the
     * ordinary whole-skeleton crossfade — Unreal's {@code FAnimationActiveTransitionEntry::BlendProfile}
     * ({@code AnimNode_StateMachine.h:68-69}), whose comment is the whole feature: <i>"Blend profile
     * to use for this transition. Specifying this will make the transition evaluate per-bone"</i>.
     *
     * <p>An index rather than the profile itself because the table only exists once a skeleton does;
     * {@code AnimGraphBinding} expands every slot the graph declared.
     */
    final int profileIndex;
    /**
     * The shape of this crossfade's alpha over time — Unreal's {@code BlendMode}
     * ({@code AnimStateTransitionNode.h:45-46}), applied to the linear progress by
     * {@code FAlphaBlend::AlphaToBlendOption} ({@code AnimNode_StateMachine.cpp:137}).
     *
     * <p>Never null; {@link AlphaBlendOption#DEFAULT} is Unreal's own default, which is why a
     * transition authored before this existed now eases the way Unreal's always did rather than
     * staying linear.
     */
    final AlphaBlendOption blendMode;
    /**
     * The shape {@link AlphaBlendOption#CUSTOM} reads — Unreal's {@code CustomBlendCurve}
     * ({@code AnimStateTransitionNode.h:48-49}), which it likewise passes beside the mode.
     *
     * <p>Never null, and carried whatever the mode is: the handles an author dragged are part of
     * the transition, so switching the mode away from Custom and back has to find them where they
     * were left rather than reset them.
     */
    final BlendCurve blendCurve;
    /**
     * Seconds that must have passed since the <b>target</b> state was last entered before this
     * transition may be taken again, or a negative number for "no such rule" — Unreal's
     * {@code MinTimeBeforeReentry} ({@code AnimNode_StateMachine.cpp:798}, which compares
     * {@code WorldTime - LastStateEntryTime[NextState]}).
     *
     * <p>⚠️ It is about the <b>target</b>, not about this transition: what it stops is two states
     * whose rules are both true trading places every frame, and that is a fact about how recently
     * you were <i>there</i>.
     */
    final float minTimeBeforeReentry;

    public CompiledTransition(int target, ExprProgram rule, float duration, boolean hasExitTime,
                              float exitTime) {
        this(target, rule, duration, hasExitTime, exitTime, -1);
    }

    public CompiledTransition(int target, ExprProgram rule, float duration, boolean hasExitTime,
                              float exitTime, int profileIndex) {
        this(target, rule, duration, hasExitTime, exitTime, profileIndex, AlphaBlendOption.DEFAULT, -1f);
    }

    public CompiledTransition(int target, ExprProgram rule, float duration, boolean hasExitTime,
                              float exitTime, int profileIndex, AlphaBlendOption blendMode,
                              float minTimeBeforeReentry) {
        this(target, rule, duration, hasExitTime, exitTime, profileIndex, blendMode,
                minTimeBeforeReentry, BlendCurve.LINEAR);
    }

    public CompiledTransition(int target, ExprProgram rule, float duration, boolean hasExitTime,
                              float exitTime, int profileIndex, AlphaBlendOption blendMode,
                              float minTimeBeforeReentry, BlendCurve blendCurve) {
        this.target = target;
        this.rule = rule;
        this.duration = Math.max(0f, duration);
        this.hasExitTime = hasExitTime;
        this.exitTime = exitTime;
        this.profileIndex = profileIndex;
        this.blendMode = blendMode == null ? AlphaBlendOption.DEFAULT : blendMode;
        this.minTimeBeforeReentry = minTimeBeforeReentry;
        this.blendCurve = blendCurve == null ? BlendCurve.LINEAR : blendCurve;
    }

    /** Never null — see {@link #blendMode}. */
    public AlphaBlendOption blendMode() {
        return blendMode;
    }

    /** Never null — see {@link #blendCurve}. */
    public BlendCurve blendCurve() {
        return blendCurve;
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
