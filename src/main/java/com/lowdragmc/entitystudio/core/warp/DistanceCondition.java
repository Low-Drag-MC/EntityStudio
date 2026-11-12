package com.lowdragmc.entitystudio.core.warp;

import java.util.Locale;

/**
 * "The body is closer than / further than this" — Unreal's
 * {@code UMotionWarpingSwitchOffDistanceCondition} ({@code MotionWarpingSwitchOffCondition.h:121-182}).
 */
public final class DistanceCondition extends SwitchOffCondition {

    public enum Op {
        LESS_THAN,
        GREATER_THAN;

        private static final Op[] VALUES = values();

        public static Op byOrdinal(int ordinal) {
            return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : LESS_THAN;
        }
    }

    /** {@code ESwitchOffConditionDistanceAxesType}, with the vertical named for what it is here. */
    public enum Axes {
        ALL,
        IGNORE_VERTICAL,
        ONLY_VERTICAL;

        private static final Axes[] VALUES = values();

        public static Axes byOrdinal(int ordinal) {
            return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : ALL;
        }
    }

    public final Op op;
    public final Axes axes;
    /** Blocks. */
    public final float distance;

    public DistanceCondition(SwitchOffEffect effect, Op op, Axes axes, float distance) {
        this(effect, op, axes, distance, true, 0);
    }

    public DistanceCondition(
            SwitchOffEffect effect,
            Op op,
            Axes axes,
            float distance,
            boolean useWarpTargetAsLocation,
            int targetEntityId) {
        super(effect, useWarpTargetAsLocation, targetEntityId);
        this.op = op == null ? Op.LESS_THAN : op;
        this.axes = axes == null ? Axes.ALL : axes;
        this.distance = Math.max(0f, distance);
    }

    @Override
    public boolean check(ConditionContext ctx) {
        float measured = measure(ctx);
        return op == Op.LESS_THAN ? measured < distance : measured > distance;
    }

    /** The distance the axes select, blocks. */
    public float measure(ConditionContext ctx) {
        float dx = ctx.dx();
        float dy = ctx.dy();
        float dz = ctx.dz();
        return switch (axes) {
            case ALL -> (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            case IGNORE_VERTICAL -> (float) Math.sqrt(dx * dx + dz * dz);
            case ONLY_VERTICAL -> Math.abs(dy);
        };
    }

    @Override
    public String describe() {
        return "distance " + (op == Op.LESS_THAN ? "<" : ">") + " " + distance
                + (axes == Axes.ALL ? "" : " (" + axes.name().toLowerCase(Locale.ROOT) + ")");
    }
}
