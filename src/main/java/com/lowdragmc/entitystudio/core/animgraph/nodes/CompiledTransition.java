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

    public CompiledTransition(int target, ExprProgram rule, float duration, boolean hasExitTime, float exitTime) {
        this.target = target;
        this.rule = rule;
        this.duration = Math.max(0f, duration);
        this.hasExitTime = hasExitTime;
        this.exitTime = exitTime;
    }

    public int target() {
        return target;
    }

    public boolean hasRule() {
        return rule != null;
    }
}
