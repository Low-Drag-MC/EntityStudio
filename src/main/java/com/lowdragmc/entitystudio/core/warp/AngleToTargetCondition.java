package com.lowdragmc.entitystudio.core.warp;

import org.joml.Vector3f;

/**
 * "The location is more than / less than this many degrees off where the body faces" — Unreal's
 * {@code UMotionWarpingSwitchOffAngleToTargetCondition}
 * ({@code MotionWarpingSwitchOffCondition.h:185-236}).
 */
public final class AngleToTargetCondition extends SwitchOffCondition {

    public enum Op {
        LESS_THAN,
        GREATER_THAN;

        private static final Op[] VALUES = values();

        public static Op byOrdinal(int ordinal) {
            return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : LESS_THAN;
        }
    }

    public final Op op;
    /** Degrees, {@code [0, 180]}. */
    public final float angle;
    /** Measure in the horizontal plane only. */
    public final boolean ignoreVertical;

    public AngleToTargetCondition(SwitchOffEffect effect, Op op, float angle, boolean ignoreVertical) {
        this(effect, op, angle, ignoreVertical, true, 0);
    }

    public AngleToTargetCondition(
            SwitchOffEffect effect,
            Op op,
            float angle,
            boolean ignoreVertical,
            boolean useWarpTargetAsLocation,
            int targetEntityId) {
        super(effect, useWarpTargetAsLocation, targetEntityId);
        this.op = op == null ? Op.LESS_THAN : op;
        this.angle = Math.max(0f, Math.min(180f, angle));
        this.ignoreVertical = ignoreVertical;
    }

    @Override
    public boolean check(ConditionContext ctx) {
        float measured = measure(ctx);
        return op == Op.LESS_THAN ? measured < angle : measured > angle;
    }

    /** The unsigned angle between the body's facing and the direction to the location, degrees. */
    public float measure(ConditionContext ctx) {
        Vector3f to = new Vector3f(ctx.dx(), ignoreVertical ? 0f : ctx.dy(), ctx.dz());
        if (to.lengthSquared() < 1e-12f) {
            return 0f;
        }
        Vector3f forward = WarpMath.forward(ctx.ownerYaw(), new Vector3f());
        float cos = forward.dot(to.normalize());
        return (float) Math.toDegrees(Math.acos(Math.max(-1f, Math.min(1f, cos))));
    }

    @Override
    public String describe() {
        return "angle " + (op == Op.LESS_THAN ? "<" : ">") + " " + angle + "°"
                + (ignoreVertical ? " (horizontal)" : "");
    }
}
