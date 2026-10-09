package com.lowdragmc.entitystudio.core.statetree;

import java.util.concurrent.ThreadLocalRandom;

/**
 * <b>The comparisons every tree has</b> — Unreal's {@code StateTreeCommonConditions} ({@code Conditions/StateTreeCommonConditions.h},
 * {@code .cpp}) and {@code StateTreeConditionHelpers.h}: compare two ints, two numbers, two bools, and a random roll. Left is an
 * Input (it must be bound), Right a value set in the editor; the result {@code ^ invert}.
 */
public final class StateTreeCommonConditions {

    private StateTreeCommonConditions() {
    }

    /** Unreal's {@code UE::StateTree::EComparisonOperator}. */
    public enum ComparisonOperator {
        LESS,
        LESS_OR_EQUAL,
        EQUAL,
        NOT_EQUAL,
        GREATER_OR_EQUAL,
        GREATER;

        /** Unreal's {@code CompareNumbers}. */
        public boolean compare(double left, double right) {
            return switch (this) {
                case LESS -> left < right;
                case LESS_OR_EQUAL -> left <= right;
                case EQUAL -> left == right;
                case NOT_EQUAL -> left != right;
                case GREATER_OR_EQUAL -> left >= right;
                case GREATER -> left > right;
            };
        }

        public boolean compare(int left, int right) {
            return switch (this) {
                case LESS -> left < right;
                case LESS_OR_EQUAL -> left <= right;
                case EQUAL -> left == right;
                case NOT_EQUAL -> left != right;
                case GREATER_OR_EQUAL -> left >= right;
                case GREATER -> left > right;
            };
        }
    }

    /** Unreal's {@code FStateTreeCompareIntCondition}. */
    public static class CompareInt extends StateTreeConditionBase {
        public ComparisonOperator operator = ComparisonOperator.EQUAL;
        public boolean invert;

        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public int left;
            public int right;
        }

        public CompareInt() {
        }

        public CompareInt(ComparisonOperator operator, boolean invert) {
            this.operator = operator;
            this.invert = invert;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            Data data = context.getInstanceData(this, Data.class);
            return operator.compare(data.left, data.right) ^ invert;
        }
    }

    /** Unreal's {@code FStateTreeCompareFloatCondition}: doubles. */
    public static class CompareFloat extends StateTreeConditionBase {
        public ComparisonOperator operator = ComparisonOperator.EQUAL;
        public boolean invert;

        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public double left;
            public double right;
        }

        public CompareFloat() {
        }

        public CompareFloat(ComparisonOperator operator, boolean invert) {
            this.operator = operator;
            this.invert = invert;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            Data data = context.getInstanceData(this, Data.class);
            return operator.compare(data.left, data.right) ^ invert;
        }
    }

    /** Unreal's {@code FStateTreeCompareBoolCondition}. */
    public static class CompareBool extends StateTreeConditionBase {
        public boolean invert;

        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public boolean left;
            public boolean right;
        }

        public CompareBool() {
        }

        public CompareBool(boolean invert) {
            this.invert = invert;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            Data data = context.getInstanceData(this, Data.class);
            return (data.left == data.right) ^ invert;
        }
    }

    /**
     * Unreal's {@code FStateTreeRandomCondition}: a roll in [0, 1] under the threshold. ⚠️ As Unreal's, the global random — not
     * the tree's seeded stream ({@code StateTreeCommonConditions.cpp:435-445}).
     */
    public static class Random extends StateTreeConditionBase {
        public static class Data {
            public float threshold = 0.5f;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            Data data = context.getInstanceData(this, Data.class);
            return fRand() < data.threshold;
        }

        /**
         * Unreal's {@code FMath::FRand} ({@code GenericPlatformMath.h:612-617}): 24 random bits over 2²⁴ − 1, so 1 itself can
         * come up — a threshold of 1 fails once in about sixteen million.
         */
        static float fRand() {
            int randMax = 0x00FFFFFF;
            return ThreadLocalRandom.current().nextInt(randMax + 1) / (float) randMax;
        }
    }
}
