package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The scores every tree has</b> — Unreal's {@code StateTreeCommonConsiderations}
 * ({@code Considerations/StateTreeCommonConsiderations.h}, {@code .cpp}).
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

    /**
     * Unreal's {@code FStateTreeEnumInputConsideration} ({@code StateTreeCommonConsiderations.cpp:90-186}): the score of the
     * first pair holding the input's value, 0 when none does. The input takes any enum; the pairs follow its enum
     * ({@link #onBindingChanged}) — bound to another enum, or unbound, they are emptied.
     */
    public static class EnumInput extends StateTreeConsiderationBase {
        public static class Data {
            @Configurable(name = "es.state_tree.property.input")
            @StateTreeProperty(value = StateTreeProperty.Usage.INPUT, allowAnyBinding = true)
            public StateTreeAnyEnum input = new StateTreeAnyEnum();
        }

        /** Unreal's {@code EnumValueScorePairs}. */
        @Configurable(name = "es.state_tree.property.enum_value_score_pairs")
        public StateTreeEnumValueScorePairs enumValueScorePairs = new StateTreeEnumValueScorePairs();

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public float getScore(StateTreeExecutionContext context) {
            StateTreeAnyEnum input = context.getInstanceData(this, Data.class).input;
            for (StateTreeEnumValueScorePairs.Pair pair : enumValueScorePairs.data) {
                if (input.value == pair.enumValue.value) {
                    return pair.score;
                }
            }
            return 0.0f;
        }

        /**
         * Unreal's ({@code StateTreeCommonConsiderations.cpp:109-132}), where Unreal asserts that the pairs are of the input's
         * enum — an error here — and then refuses two pairs of one value.
         */
        @Override
        public ValidationResult compile(CompileContext context) {
            if (context.getInstanceData() instanceof Data data
                    && data.input.enumType() != enumValueScorePairs.enumType()) {
                context.addValidationError("The scores are for another enum than the Input's.");
                return ValidationResult.INVALID;
            }
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (StateTreeEnumValueScorePairs.Pair pair : enumValueScorePairs.data) {
                if (!seen.add(pair.enumValue.write())) {
                    context.addValidationError("Duplicate Enum Values found.");
                    return ValidationResult.INVALID;
                }
            }
            return ValidationResult.VALID;
        }

        /**
         * Unreal's ({@code StateTreeCommonConsiderations.cpp:134-175}): Input bound to another enum is reset to its first
         * constant, unbound to none; the pairs are emptied whenever their enum is no longer the input's.
         */
        @Override
        public void onBindingChanged(java.util.UUID id, @Nullable Object instanceData, PropertyBindingPath source,
                                     PropertyBindingPath target, BindingLookup lookup) {
            if (target.structId() == null || !(instanceData instanceof Data data)) {
                return;
            }
            if (!target.isEmpty() && target.segments().getLast().name().equals("input")) {
                StateTreePropertyType leaf = source.structId() == null ? null : lookup.leafType(source);
                if (leaf != null) {
                    Class<?> bound = leaf.isContainer() ? null : leaf.type();
                    @SuppressWarnings("unchecked")
                    Class<? extends Enum<?>> newEnum = bound != null && bound.isEnum() ? (Class<? extends Enum<?>>) bound
                            : null;
                    if (data.input.enumType() != newEnum) {
                        data.input.initialize(newEnum);
                    }
                } else {
                    data.input.initialize(null);
                }
                if (enumValueScorePairs.enumType() != data.input.enumType()) {
                    enumValueScorePairs.initialize(enumOf(data.input));
                }
            }
        }

        @SuppressWarnings("unchecked")
        @Nullable
        private static Class<? extends Enum<?>> enumOf(StateTreeAnyEnum value) {
            return (Class<? extends Enum<?>>) value.enumType();
        }

        /** Unreal's ({@code StateTreeCommonConsiderations.cpp:177-186}): where the input is bound from, else nothing. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            StateTreeText input = context.boundTo("input");
            return input != null ? input : StateTreeText.EMPTY;
        }
    }
}
