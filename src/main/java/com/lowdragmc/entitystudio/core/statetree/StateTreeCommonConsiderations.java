package com.lowdragmc.entitystudio.core.statetree;

/**
 * <b>The scores every tree has</b> — Unreal's {@code StateTreeCommonConsiderations} ({@code Considerations/StateTreeCommonConsiderations.h},
 * {@code .cpp}).
 */
public final class StateTreeCommonConsiderations {

    private StateTreeCommonConsiderations() {
    }

    /** Unreal's {@code FStateTreeConstantConsideration}: a fixed score (clamped to 0..1 by the base). */
    public static class Constant extends StateTreeConsiderationBase {
        public static class Data {
            public float constant;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public float getScore(StateTreeExecutionContext context) {
            return context.getInstanceData(this, Data.class).constant;
        }
    }
}
