package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The comparisons every tree has</b> — Unreal's {@code StateTreeCommonConditions}
 * ({@code Conditions/StateTreeCommonConditions.h}, {@code .cpp}) and {@code StateTreeConditionHelpers.h}: compare two ints,
 * two numbers, two bools, two enum values, a distance, two names, and a random roll. Left (Source) is an Input — it must be
 * bound — Right (Target) a value set in the editor; the result {@code ^ invert}.
 */
public final class StateTreeCommonConditions {

    private StateTreeCommonConditions() {}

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

        /** Unreal's plain-text operator ({@code StateTreeNodeDescriptionHelpers.cpp:36-58}). */
        public String symbol() {
            return switch (this) {
                case LESS -> "<";
                case LESS_OR_EQUAL -> "<=";
                case EQUAL -> "==";
                case NOT_EQUAL -> "!=";
                case GREATER_OR_EQUAL -> ">=";
                case GREATER -> ">";
            };
        }
    }

    /**
     * Unreal's plain-text "Not" a test's trace text starts with when it is inverted — {@code GetInvertText}
     * ({@code StateTreeNodeDescriptionHelpers.cpp:68-83}), two spaces after it as Unreal writes it.
     */
    static String notText(boolean invert) {
        return invert ? "Not  " : "";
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

        public CompareInt() {}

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
            if (context.isTracing()) {
                // Unreal's trace text (StateTreeCommonConditions.cpp:58-62)
                context.setNodeCustomTraceText(
                        true, notText(invert) + data.left + " " + operator.symbol() + " " + data.right);
            }
            return operator.compare(data.left, data.right) ^ invert;
        }

        /** Unreal's ({@code StateTreeCommonConditions.cpp:68-93}): {@code [Not] Left op Right}. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            Data data = context.instanceData() instanceof Data d ? d : new Data();
            return StateTreeText.join(
                    StateTreeDescriptions.invert(invert),
                    StateTreeDescriptions.boundOr(
                            context, "left", () -> StateTreeText.literal(StateTreeText.number(data.left))),
                    StateTreeText.literal(" "),
                    StateTreeDescriptions.operator(operator),
                    StateTreeText.literal(" "),
                    StateTreeDescriptions.boundOr(
                            context, "right", () -> StateTreeText.literal(StateTreeText.number(data.right))));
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

        public CompareFloat() {}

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
            if (context.isTracing()) {
                // Unreal's trace text (StateTreeCommonConditions.cpp:114-118)
                context.setNodeCustomTraceText(
                        true,
                        notText(invert) + StateTreeTraceText.number(data.left) + " " + operator.symbol() + " "
                                + StateTreeTraceText.number(data.right));
            }
            return operator.compare(data.left, data.right) ^ invert;
        }

        /** Unreal's ({@code StateTreeCommonConditions.cpp:124-153}): {@code [Not] Left op Right}, one to three decimals. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            Data data = context.instanceData() instanceof Data d ? d : new Data();
            return StateTreeText.join(
                    StateTreeDescriptions.invert(invert),
                    StateTreeDescriptions.boundOr(
                            context, "left", () -> StateTreeText.literal(StateTreeText.number(data.left, 1, 3))),
                    StateTreeText.literal(" "),
                    StateTreeDescriptions.operator(operator),
                    StateTreeText.literal(" "),
                    StateTreeDescriptions.boundOr(
                            context, "right", () -> StateTreeText.literal(StateTreeText.number(data.right, 1, 3))));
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

        public CompareBool() {}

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
            if (context.isTracing()) {
                // Unreal's trace text (StateTreeCommonConditions.cpp:164-167)
                context.setNodeCustomTraceText(
                        true,
                        notText(invert) + StateTreeTraceText.format(data.left) + " is "
                                + StateTreeTraceText.format(data.right));
            }
            return (data.left == data.right) ^ invert;
        }

        /** Unreal's ({@code StateTreeCommonConditions.cpp:173-200}): {@code [Not] Left is Right}. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            Data data = context.instanceData() instanceof Data d ? d : new Data();
            return isText(
                    invert,
                    StateTreeDescriptions.boundOr(context, "left", () -> StateTreeDescriptions.bool(data.left)),
                    StateTreeDescriptions.boundOr(context, "right", () -> StateTreeDescriptions.bool(data.right)));
        }
    }

    /** {@code [Not] left is right}, "is" subdued — the bool, enum and name comparisons' description. */
    static StateTreeText isText(boolean invert, StateTreeText left, StateTreeText right) {
        return StateTreeText.join(
                StateTreeDescriptions.invert(invert),
                left,
                StateTreeText.literal(" "),
                StateTreeText.translatable("es.state_tree.desc.is").subdued(),
                StateTreeText.literal(" "),
                right);
    }

    /**
     * Unreal's {@code FStateTreeCompareEnumCondition} ({@code StateTreeCommonConditions.cpp:207-217}): the same constant on
     * both sides ({@link StateTreeAnyEnum}). Left takes any enum; Right follows Left's enum ({@link #onBindingChanged}).
     */
    public static class CompareEnum extends StateTreeConditionBase {
        @Configurable(name = "es.state_tree.property.invert")
        public boolean invert;

        public static class Data {
            @Configurable(name = "es.state_tree.property.left")
            @StateTreeProperty(value = StateTreeProperty.Usage.INPUT, allowAnyBinding = true)
            public StateTreeAnyEnum left = new StateTreeAnyEnum();

            @Configurable(name = "es.state_tree.property.right")
            public StateTreeAnyEnum right = new StateTreeAnyEnum();
        }

        /**
         * Unreal's ({@code StateTreeCommonConditions.cpp:263-302}): Left bound to another enum is reset to that enum's first
         * constant, Left unbound (or bound to no enum) to none; Right is reset whenever its enum is no longer Left's.
         */
        @Override
        public void onBindingChanged(
                UUID id,
                @Nullable Object instanceData,
                PropertyBindingPath source,
                PropertyBindingPath target,
                BindingLookup lookup) {
            if (target.structId() == null
                    || target.isEmpty()
                    || !(instanceData instanceof Data data)
                    || !target.segments().getLast().name().equals("left")) {
                return;
            }
            StateTreePropertyType leaf = source.structId() == null ? null : lookup.leafType(source);
            Class<?> bound = leaf == null || leaf.isContainer() ? null : leaf.type();
            @SuppressWarnings("unchecked")
            Class<? extends Enum<?>> newEnum =
                    bound != null && bound.isEnum() ? (Class<? extends Enum<?>>) bound : null;
            if (data.left.enumType() != newEnum || newEnum == null) {
                data.left.initialize(newEnum);
            }
            if (data.right.enumType() != data.left.enumType()) {
                data.right.initialize(enumOf(data.left));
            }
        }

        @SuppressWarnings("unchecked")
        @Nullable
        private static Class<? extends Enum<?>> enumOf(StateTreeAnyEnum value) {
            return (Class<? extends Enum<?>>) value.enumType();
        }

        public CompareEnum() {}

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
            if (context.isTracing()) {
                // Unreal's trace text (StateTreeCommonConditions.cpp:211-214)
                context.setNodeCustomTraceText(
                        true, notText(invert) + enumName(data.left) + " is " + enumName(data.right));
            }
            return data.left.equals(data.right) ^ invert;
        }

        /**
         * Unreal's ({@code StateTreeCommonConditions.cpp:220-261}): {@code [Not] Left is Right}, each the constant's name or
         * "None".
         */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            Data data = context.instanceData() instanceof Data d ? d : new Data();
            return isText(
                    invert,
                    StateTreeDescriptions.boundOr(context, "left", () -> enumText(data.left)),
                    StateTreeDescriptions.boundOr(context, "right", () -> enumText(data.right)));
        }

        private static StateTreeText enumText(@Nullable StateTreeAnyEnum value) {
            return value == null || value.value == null
                    ? StateTreeText.translatable("es.state_tree.desc.none")
                    : StateTreeText.literal(value.value.name());
        }

        /** The constant's name, or Unreal's "None" — what the trace text says (Unreal's {@code GetNameStringByValue}). */
        private static String enumName(@Nullable StateTreeAnyEnum value) {
            return value == null || value.value == null ? "None" : value.value.name();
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

        public CompareDistance() {}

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
            if (context.isTracing()) {
                // Unreal's trace text (StateTreeCommonConditions.cpp:329-335)
                context.setNodeCustomTraceText(
                        true,
                        notText(invert) + "Distance "
                                + StateTreeTraceText.number(Math.sqrt(left)) + " " + operator.symbol() + " "
                                + StateTreeTraceText.number(data.distance) + " (from [" + data.source + "] to ["
                                + data.target
                                + "])");
            }
            return operator.compare(left, right) ^ invert;
        }

        /**
         * Unreal's ({@code StateTreeCommonConditions.cpp:341-381}): {@code [Not] Distance from Source to Target op Distance}, a
         * place as {@code X= Y= Z=}.
         */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            Data data = context.instanceData() instanceof Data d ? d : new Data();
            return StateTreeText.join(
                    StateTreeDescriptions.invert(invert),
                    StateTreeText.translatable("es.state_tree.desc.distance_from")
                            .subdued(),
                    StateTreeText.literal(" "),
                    StateTreeDescriptions.boundOr(context, "source", () -> vector(data.source)),
                    StateTreeText.literal(" "),
                    StateTreeText.translatable("es.state_tree.desc.to").subdued(),
                    StateTreeText.literal(" "),
                    StateTreeDescriptions.boundOr(context, "target", () -> vector(data.target)),
                    StateTreeText.literal(" "),
                    StateTreeDescriptions.operator(operator),
                    StateTreeText.literal(" "),
                    StateTreeDescriptions.boundOr(
                            context,
                            "distance",
                            () -> StateTreeText.literal(StateTreeText.number(data.distance, 1, 3))));
        }

        /** Unreal's {@code FVector::ToText}: {@code X=… Y=… Z=…}. */
        private static StateTreeText vector(@Nullable Vec3 v) {
            Vec3 at = v == null ? Vec3.ZERO : v;
            return StateTreeText.literal("X=" + StateTreeText.number(at.x) + " Y=" + StateTreeText.number(at.y) + " Z="
                    + StateTreeText.number(at.z));
        }
    }

    /**
     * Unreal's {@code FStateTreeCompareNameCondition} ({@code StateTreeCommonConditions.cpp:388-398}): two names, Unreal's way
     * ({@link #namesEqual}).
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

        public CompareName() {}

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
            if (context.isTracing()) {
                // Unreal's trace text (StateTreeCommonConditions.cpp:392-395)
                context.setNodeCustomTraceText(true, notText(invert) + asName(data.left) + " is " + asName(data.right));
            }
            return namesEqual(data.left, data.right) ^ invert;
        }

        /** Unreal's ({@code StateTreeCommonConditions.cpp:401-428}): {@code [Not] Left is Right}, no name being "None". */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            Data data = context.instanceData() instanceof Data d ? d : new Data();
            return isText(
                    invert,
                    StateTreeDescriptions.boundOr(context, "left", () -> StateTreeText.literal(asName(data.left))),
                    StateTreeDescriptions.boundOr(context, "right", () -> StateTreeText.literal(asName(data.right))));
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
     * Unreal's {@code FStateTreeRandomCondition}: a roll in [0, 1] under the threshold. As Unreal's, the global random — not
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
            float value = fRand();
            if (context.isTracing()) {
                // Unreal's trace text (StateTreeCommonConditions.cpp:440-442)
                context.setNodeCustomTraceText(
                        true,
                        "Random value " + StateTreeTraceText.number(value) + " < "
                                + StateTreeTraceText.number(data.threshold));
            }
            return value < data.threshold;
        }

        /**
         * Unreal's ({@code StateTreeCommonConditions.cpp:463-465}): {@code Random [0..1] < Threshold}. Unreal's plain text
         * says {@code &lt;} (an escape meant for its rich text); ours says {@code <} in both.
         */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            Data data = context.instanceData() instanceof Data d ? d : new Data();
            return StateTreeText.join(
                    StateTreeText.translatable("es.state_tree.desc.random").subdued(),
                    StateTreeText.literal(" "),
                    StateTreeDescriptions.boundOr(
                            context,
                            "threshold",
                            () -> StateTreeText.literal(StateTreeText.number(data.threshold, 1, 3))));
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
