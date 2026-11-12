package com.lowdragmc.entitystudio.core.warp;

/**
 * Two conditions joined by AND or OR — Unreal's {@code UMotionWarpingSwitchOffCompositeCondition}
 * ({@code MotionWarpingSwitchOffCondition.h:238-290}). The children are judged against the same
 * context as the composite; their own effects are ignored, the composite's is what applies.
 */
public final class CompositeCondition extends SwitchOffCondition {

    public enum LogicOp {
        OR,
        AND;

        private static final LogicOp[] VALUES = values();

        public static LogicOp byOrdinal(int ordinal) {
            return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : OR;
        }
    }

    public final SwitchOffCondition a;
    public final LogicOp logic;
    public final SwitchOffCondition b;

    public CompositeCondition(SwitchOffEffect effect, SwitchOffCondition a, LogicOp logic, SwitchOffCondition b) {
        this(effect, a, logic, b, true, 0);
    }

    public CompositeCondition(
            SwitchOffEffect effect,
            SwitchOffCondition a,
            LogicOp logic,
            SwitchOffCondition b,
            boolean useWarpTargetAsLocation,
            int targetEntityId) {
        super(effect, useWarpTargetAsLocation, targetEntityId);
        if (a == null || b == null) {
            throw new IllegalArgumentException("a composite condition needs both sides");
        }
        this.a = a;
        this.logic = logic == null ? LogicOp.OR : logic;
        this.b = b;
    }

    /** Both sides have to be valid — {@code IsConditionValid} of the composite. */
    @Override
    public boolean isValid() {
        return super.isValid() && a.isValid() && b.isValid();
    }

    @Override
    public boolean check(ConditionContext ctx) {
        return logic == LogicOp.AND ? a.check(ctx) && b.check(ctx) : a.check(ctx) || b.check(ctx);
    }

    @Override
    public String describe() {
        return "(" + a.describe() + ") " + logic + " (" + b.describe() + ")";
    }
}
