package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.ThreadLocalRandom;

/**
 * <b>The comparisons every tree has</b> — Unreal's {@code StateTreeCommonConditions} ({@code Conditions/StateTreeCommonConditions.h},
 * {@code .cpp}) and {@code StateTreeConditionHelpers.h}: compare two ints, two numbers, two bools, two enum values, a distance,
 * two names, and a random roll. Left (Source) is an Input — it must be bound — Right (Target) a value set in the editor; the
 * result {@code ^ invert}.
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
        @Configurable(name = "es.state_tree.property.operator")
        public ComparisonOperator operator = ComparisonOperator.EQUAL;
        @Configurable(name = "es.state_tree.property.invert")
        public boolean invert;

        public static class Data {
            @Configurable(name = "es.state_tree.property.left")
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public int left;
            @Configurable(name = "es.state_tree.property.right")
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
        @Configurable(name = "es.state_tree.property.operator")
        public ComparisonOperator operator = ComparisonOperator.EQUAL;
        @Configurable(name = "es.state_tree.property.invert")
        public boolean invert;

        public static class Data {
            @Configurable(name = "es.state_tree.property.left")
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public double left;
            @Configurable(name = "es.state_tree.property.right")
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
        @Configurable(name = "es.state_tree.property.invert")
        public boolean invert;

        public static class Data {
            @Configurable(name = "es.state_tree.property.left")
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public boolean left;
            @Configurable(name = "es.state_tree.property.right")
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
     * Unreal's {@code FStateTreeCompareEnumCondition} ({@code StateTreeCommonConditions.cpp:207-217}): the same constant of the
     * same enum on both sides ({@link StateTreeAnyEnum}), {@code ^ invert}. Left takes any enum; Right is set to one of
     * Left's (the editor follows Left's type, Unreal's {@code OnBindingChanged}).
     */
    public static class CompareEnum extends StateTreeConditionBase {
        @Configurable(name = "es.state_tree.property.invert")
        public boolean invert;

        public static class Data {
            @Configurable(name = "es.state_tree.property.left")
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public StateTreeAnyEnum left = new StateTreeAnyEnum();
            @Configurable(name = "es.state_tree.property.right")
            public StateTreeAnyEnum right = new StateTreeAnyEnum();
        }

        public CompareEnum() {
        }

        public CompareEnum(boolean invert) {
            this.invert = invert;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            Data data = context.getInstanceData(this, Data.class);
            return data.left.equals(data.right) ^ invert;
        }
    }

    /**
     * Unreal's {@code FStateTreeCompareDistanceCondition} ({@code StateTreeCommonConditions.cpp:321-338}): the distance from
     * Source to Target against Distance — compared squared, so a negative Distance counts as its size, and Equal is exact.
     */
    public static class CompareDistance extends StateTreeConditionBase {
        @Configurable(name = "es.state_tree.property.operator")
        public ComparisonOperator operator = ComparisonOperator.EQUAL;
        @Configurable(name = "es.state_tree.property.invert")
        public boolean invert;

        public static class Data {
            @Configurable(name = "es.state_tree.property.source")
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public Vec3 source = Vec3.ZERO;
            @Configurable(name = "es.state_tree.property.target")
            public Vec3 target = Vec3.ZERO;
            @Configurable(name = "es.state_tree.property.distance")
            public double distance;
        }

        public CompareDistance() {
        }

        public CompareDistance(ComparisonOperator operator, boolean invert) {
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
            double left = data.source.distanceToSqr(data.target);
            double right = data.distance * data.distance;
            return operator.compare(left, right) ^ invert;
        }
    }

    /**
     * Unreal's {@code FStateTreeCompareNameCondition} ({@code StateTreeCommonConditions.cpp:388-398}): two names, Unreal's way —
     * case not minded, and nothing the same as "None".
     */
    public static class CompareName extends StateTreeConditionBase {
        @Configurable(name = "es.state_tree.property.invert")
        public boolean invert;

        public static class Data {
            @Configurable(name = "es.state_tree.property.left")
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public String left = "";
            @Configurable(name = "es.state_tree.property.right")
            public String right = "";
        }

        public CompareName() {
        }

        public CompareName(boolean invert) {
            this.invert = invert;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            Data data = context.getInstanceData(this, Data.class);
            return namesEqual(data.left, data.right) ^ invert;
        }

        /** Unreal's {@code FName::IsEqual} as far as a string goes: case not minded; empty and "None" are the same name. */
        static boolean namesEqual(@Nullable String left, @Nullable String right) {
            return asName(left).equalsIgnoreCase(asName(right));
        }

        private static String asName(@Nullable String name) {
            return name == null || name.isEmpty() ? "None" : name;
        }
    }

    /**
     * Unreal's {@code FStateTreeRandomCondition}: a roll in [0, 1] under the threshold. ⚠️ As Unreal's, the global random — not
     * the tree's seeded stream ({@code StateTreeCommonConditions.cpp:435-445}).
     */
    public static class Random extends StateTreeConditionBase {
        public static class Data {
            @Configurable(name = "es.state_tree.property.threshold")
            @ConfigNumber(range = {0, 1})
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
