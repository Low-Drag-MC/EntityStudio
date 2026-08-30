package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;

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

    public CompiledTransition(int target, ExprProgram rule, float duration, boolean hasExitTime,
                              float exitTime) {
        this(target, rule, duration, hasExitTime, exitTime, -1);
    }

    public CompiledTransition(int target, ExprProgram rule, float duration, boolean hasExitTime,
                              float exitTime, int profileIndex) {
        this.target = target;
        this.rule = rule;
        this.duration = Math.max(0f, duration);
        this.hasExitTime = hasExitTime;
        this.exitTime = exitTime;
        this.profileIndex = profileIndex;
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
