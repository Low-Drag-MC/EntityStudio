package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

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
            @Configurable(name = "es.state_tree.property.constant")
            @ConfigNumber(range = {0, 1})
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

        /** Unreal's ({@code StateTreeCommonConsiderations.cpp:63-80}): the constant, one or two decimals. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            Data data = context.instanceData() instanceof Data d ? d : new Data();
            return StateTreeDescriptions.boundOr(context, "constant",
                    () -> StateTreeText.literal(StateTreeText.number(data.constant, 1, 2)));
        }
    }
}
