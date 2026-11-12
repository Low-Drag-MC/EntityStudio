package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * <b>The property functions every tree has</b> — Unreal's {@code StateTreeModule/Private/PropertyFunctions/}: logic on two
 * bools (And, Or, XOr) and Not; arithmetic on numbers and on whole numbers — Add, Subtract, Multiply, Divide (by 0 is 0),
 * Invert, Absolute; Make Interval; Make and Break Transform. Their inputs are Parameters, set in the editor or bound; what
 * they work out is their Output.
 */
public final class StateTreePropertyFunctions {

    private StateTreePropertyFunctions() {}

    // =====================================================================================================================
    // Logic — StateTreeBooleanAlgebraPropertyFunctions
    // =====================================================================================================================

    /** Unreal's {@code FStateTreeBooleanOperationPropertyFunctionInstanceData}. */
    public static class BoolOperationData {
        @Configurable(name = "es.state_tree.property.left")
        public boolean left;

        @Configurable(name = "es.state_tree.property.right")
        public boolean right;

        @Configurable(name = "es.state_tree.property.result")
        @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
        public boolean result;
    }

    /** And, Or and XOr: two bools in, one out. */
    abstract static class BoolOperation extends StateTreePropertyFunctionBase {
        @Override
        public Class<?> getInstanceDataType() {
            return BoolOperationData.class;
        }

        @Override
        public void execute(StateTreeExecutionContext context) {
            BoolOperationData data = context.getInstanceData(this, BoolOperationData.class);
            data.result = apply(data.left, data.right);
        }

        abstract boolean apply(boolean left, boolean right);

        /** The operation's word, as its description says it. */
        abstract String operationKey();

        /** {@code StateTreeBooleanAlgebraPropertyFunctions.cpp:14-29}: {@code (Left op Right)}. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            BoolOperationData data =
                    context.instanceData() instanceof BoolOperationData d ? d : new BoolOperationData();
            return StateTreeDescriptions.mathOperation(
                    StateTreeText.translatable(operationKey()),
                    StateTreeDescriptions.boundOr(context, "left", () -> StateTreeDescriptions.bool(data.left)),
                    StateTreeDescriptions.boundOr(context, "right", () -> StateTreeDescriptions.bool(data.right)));
        }
    }

    /** Unreal's {@code FStateTreeBooleanAndPropertyFunction}: "Performs 'And' operation on two booleans." */
    public static class And extends BoolOperation {
        @Override
        boolean apply(boolean left, boolean right) {
            return left && right;
        }

        @Override
        String operationKey() {
            return "es.state_tree.desc.and";
        }
    }

    /** Unreal's {@code FStateTreeBooleanOrPropertyFunction}. */
    public static class Or extends BoolOperation {
        @Override
        boolean apply(boolean left, boolean right) {
            return left || right;
        }

        @Override
        String operationKey() {
            return "es.state_tree.desc.or";
        }
    }

    /** Unreal's {@code FStateTreeBooleanXOrPropertyFunction}. */
    public static class XOr extends BoolOperation {
        @Override
        boolean apply(boolean left, boolean right) {
            return left ^ right;
        }

        @Override
        String operationKey() {
            return "es.state_tree.desc.xor";
        }
    }

    /** Unreal's {@code FStateTreeBooleanNotOperationPropertyFunctionInstanceData}. */
    public static class NotData {
        @Configurable(name = "es.state_tree.property.input")
        public boolean input;

        @Configurable(name = "es.state_tree.property.result")
        @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
        public boolean result;
    }

    /** Unreal's {@code FStateTreeBooleanNotPropertyFunction}. */
    public static class Not extends StateTreePropertyFunctionBase {
        @Override
        public Class<?> getInstanceDataType() {
            return NotData.class;
        }

        @Override
        public void execute(StateTreeExecutionContext context) {
            NotData data = context.getInstanceData(this, NotData.class);
            data.result = !data.input;
        }

        /** {@code StateTreeBooleanAlgebraPropertyFunctions.cpp:88-101}: {@code (Not Input)}, "Not" subdued. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            NotData data = context.instanceData() instanceof NotData d ? d : new NotData();
            return StateTreeText.join(
                    StateTreeText.literal("("),
                    StateTreeText.translatable("es.state_tree.desc.not").subdued(),
                    StateTreeText.literal(" "),
                    StateTreeDescriptions.boundOr(context, "input", () -> StateTreeDescriptions.bool(data.input)),
                    StateTreeText.literal(")"));
        }
    }

    // =====================================================================================================================
    // Math|Float — StateTreeFloatPropertyFunctions
    // =====================================================================================================================

    /** Unreal's {@code FStateTreeFloatCombinaisonPropertyFunctionInstanceData}. */
    public static class FloatOperationData {
        @Configurable(name = "es.state_tree.property.left")
        public float left;

        @Configurable(name = "es.state_tree.property.right")
        public float right;

        @Configurable(name = "es.state_tree.property.result")
        @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
        public float result;
    }

    /** Add, Subtract, Multiply and Divide on numbers. */
    abstract static class FloatOperation extends StateTreePropertyFunctionBase {
        @Override
        public Class<?> getInstanceDataType() {
            return FloatOperationData.class;
        }

        @Override
        public void execute(StateTreeExecutionContext context) {
            FloatOperationData data = context.getInstanceData(this, FloatOperationData.class);
            data.result = apply(data.left, data.right);
        }

        abstract float apply(float left, float right);

        /** The operation's sign, as its description says it. */
        abstract String sign();

        /** {@code StateTreeNodeDescriptionHelpers.h:77-94}: {@code (Left op Right)}. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            FloatOperationData data =
                    context.instanceData() instanceof FloatOperationData d ? d : new FloatOperationData();
            return StateTreeDescriptions.mathOperation(
                    StateTreeText.literal(sign()),
                    StateTreeDescriptions.boundOr(
                            context, "left", () -> StateTreeText.literal(StateTreeText.number(data.left))),
                    StateTreeDescriptions.boundOr(
                            context, "right", () -> StateTreeText.literal(StateTreeText.number(data.right))));
        }
    }

    /** Unreal's {@code FStateTreeAddFloatPropertyFunction}. */
    public static class AddFloat extends FloatOperation {
        @Override
        float apply(float left, float right) {
            return left + right;
        }

        @Override
        String sign() {
            return "+";
        }
    }

    /** Unreal's {@code FStateTreeSubtractFloatPropertyFunction}. */
    public static class SubtractFloat extends FloatOperation {
        @Override
        float apply(float left, float right) {
            return left - right;
        }

        @Override
        String sign() {
            return "-";
        }
    }

    /** Unreal's {@code FStateTreeMultiplyFloatPropertyFunction}. */
    public static class MultiplyFloat extends FloatOperation {
        @Override
        float apply(float left, float right) {
            return left * right;
        }

        @Override
        String sign() {
            return "*";
        }
    }

    /** Unreal's {@code FStateTreeDivideFloatPropertyFunction}: by 0 is 0 ({@code StateTreeFloatPropertyFunctions.cpp:30-41}). */
    public static class DivideFloat extends FloatOperation {
        @Override
        float apply(float left, float right) {
            return right != 0 ? left / right : 0;
        }

        @Override
        String sign() {
            return "/";
        }
    }

    /** Unreal's {@code FStateTreeSingleFloatPropertyFunctionInstanceData}. */
    public static class SingleFloatData {
        @Configurable(name = "es.state_tree.property.input")
        public float input;

        @Configurable(name = "es.state_tree.property.result")
        @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
        public float result;
    }

    /** Invert and Absolute on a number. */
    abstract static class SingleFloat extends StateTreePropertyFunctionBase {
        @Override
        public Class<?> getInstanceDataType() {
            return SingleFloatData.class;
        }

        @Override
        public void execute(StateTreeExecutionContext context) {
            SingleFloatData data = context.getInstanceData(this, SingleFloatData.class);
            data.result = apply(data.input);
        }

        abstract float apply(float input);

        /** What its description calls the function. */
        abstract StateTreeText function();

        /** {@code StateTreeNodeDescriptionHelpers.h:100-111}: {@code Function(Input)}. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            SingleFloatData data = context.instanceData() instanceof SingleFloatData d ? d : new SingleFloatData();
            return StateTreeDescriptions.singleParamFunction(
                    function(),
                    StateTreeDescriptions.boundOr(
                            context, "input", () -> StateTreeText.literal(StateTreeText.number(data.input))));
        }
    }

    /** Unreal's {@code FStateTreeInvertFloatPropertyFunction}. */
    public static class InvertFloat extends SingleFloat {
        @Override
        float apply(float input) {
            return -input;
        }

        @Override
        StateTreeText function() {
            return StateTreeText.literal("-");
        }
    }

    /** Unreal's {@code FStateTreeAbsoluteFloatPropertyFunction}. */
    public static class AbsoluteFloat extends SingleFloat {
        @Override
        float apply(float input) {
            return Math.abs(input);
        }

        @Override
        StateTreeText function() {
            return StateTreeText.translatable("es.state_tree.desc.abs");
        }
    }

    // =====================================================================================================================
    // Math|Integer — StateTreeIntPropertyFunctions
    // =====================================================================================================================

    /** Unreal's {@code FStateTreeIntCombinaisonPropertyFunctionInstanceData}. */
    public static class IntOperationData {
        @Configurable(name = "es.state_tree.property.left")
        public int left;

        @Configurable(name = "es.state_tree.property.right")
        public int right;

        @Configurable(name = "es.state_tree.property.result")
        @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
        public int result;
    }

    /** Add, Subtract, Multiply and Divide on whole numbers. */
    abstract static class IntOperation extends StateTreePropertyFunctionBase {
        @Override
        public Class<?> getInstanceDataType() {
            return IntOperationData.class;
        }

        @Override
        public void execute(StateTreeExecutionContext context) {
            IntOperationData data = context.getInstanceData(this, IntOperationData.class);
            data.result = apply(data.left, data.right);
        }

        abstract int apply(int left, int right);

        abstract String sign();

        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            IntOperationData data = context.instanceData() instanceof IntOperationData d ? d : new IntOperationData();
            return StateTreeDescriptions.mathOperation(
                    StateTreeText.literal(sign()),
                    StateTreeDescriptions.boundOr(
                            context, "left", () -> StateTreeText.literal(StateTreeText.number(data.left))),
                    StateTreeDescriptions.boundOr(
                            context, "right", () -> StateTreeText.literal(StateTreeText.number(data.right))));
        }
    }

    /** Unreal's {@code FStateTreeAddIntPropertyFunction}. */
    public static class AddInt extends IntOperation {
        @Override
        int apply(int left, int right) {
            return left + right;
        }

        @Override
        String sign() {
            return "+";
        }
    }

    /** Unreal's {@code FStateTreeSubtractIntPropertyFunction}. */
    public static class SubtractInt extends IntOperation {
        @Override
        int apply(int left, int right) {
            return left - right;
        }

        @Override
        String sign() {
            return "-";
        }
    }

    /** Unreal's {@code FStateTreeMultiplyIntPropertyFunction}. */
    public static class MultiplyInt extends IntOperation {
        @Override
        int apply(int left, int right) {
            return left * right;
        }

        @Override
        String sign() {
            return "*";
        }
    }

    /** Unreal's {@code FStateTreeDivideIntPropertyFunction}: by 0 is 0 ({@code StateTreeIntPropertyFunctions.cpp:30-41}). */
    public static class DivideInt extends IntOperation {
        @Override
        int apply(int left, int right) {
            return right != 0 ? left / right : 0;
        }

        @Override
        String sign() {
            return "/";
        }
    }

    /** Unreal's {@code FStateTreeSingleIntPropertyFunctionInstanceData}. */
    public static class SingleIntData {
        @Configurable(name = "es.state_tree.property.input")
        public int input;

        @Configurable(name = "es.state_tree.property.result")
        @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
        public int result;
    }

    /** Invert and Absolute on a whole number. */
    abstract static class SingleInt extends StateTreePropertyFunctionBase {
        @Override
        public Class<?> getInstanceDataType() {
            return SingleIntData.class;
        }

        @Override
        public void execute(StateTreeExecutionContext context) {
            SingleIntData data = context.getInstanceData(this, SingleIntData.class);
            data.result = apply(data.input);
        }

        abstract int apply(int input);

        abstract StateTreeText function();

        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            SingleIntData data = context.instanceData() instanceof SingleIntData d ? d : new SingleIntData();
            return StateTreeDescriptions.singleParamFunction(
                    function(),
                    StateTreeDescriptions.boundOr(
                            context, "input", () -> StateTreeText.literal(StateTreeText.number(data.input))));
        }
    }

    /** Unreal's {@code FStateTreeInvertIntPropertyFunction}. */
    public static class InvertInt extends SingleInt {
        @Override
        int apply(int input) {
            return -input;
        }

        @Override
        StateTreeText function() {
            return StateTreeText.literal("-");
        }
    }

    /** Unreal's {@code FStateTreeAbsoluteIntPropertyFunction}. */
    public static class AbsoluteInt extends SingleInt {
        @Override
        int apply(int input) {
            return Math.abs(input);
        }

        @Override
        StateTreeText function() {
            return StateTreeText.translatable("es.state_tree.desc.abs");
        }
    }

    // =====================================================================================================================
    // Make Interval — StateTreeIntervalPropertyFunctions
    // =====================================================================================================================

    /** Unreal's {@code FStateTreeMakeIntervalPropertyFunctionInstanceData}: 0 to 1. */
    public static class MakeIntervalData {
        @Configurable(name = "es.state_tree.property.min")
        public float min = 0.0f;

        @Configurable(name = "es.state_tree.property.max")
        public float max = 1.0f;

        @Configurable(name = "es.state_tree.property.result", subConfigurable = true)
        @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
        public StateTreeFloatInterval result = new StateTreeFloatInterval(0.0f, 1.0f);
    }

    /** Unreal's {@code FStateTreeMakeIntervalPropertyFunction}: "Make an Interval from two floats." */
    public static class MakeInterval extends StateTreePropertyFunctionBase {
        @Override
        public Class<?> getInstanceDataType() {
            return MakeIntervalData.class;
        }

        @Override
        public void execute(StateTreeExecutionContext context) {
            MakeIntervalData data = context.getInstanceData(this, MakeIntervalData.class);
            data.result.min = data.min;
            data.result.max = data.max;
        }

        /** {@code StateTreeIntervalPropertyFunctions.cpp:19-35}: {@code [Min, Max]}. */
        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            MakeIntervalData data = context.instanceData() instanceof MakeIntervalData d ? d : new MakeIntervalData();
            return StateTreeDescriptions.interval(
                    StateTreeDescriptions.boundOr(
                            context, "min", () -> StateTreeText.literal(StateTreeText.number(data.min))),
                    StateTreeDescriptions.boundOr(
                            context, "max", () -> StateTreeText.literal(StateTreeText.number(data.max))));
        }
    }

    // =====================================================================================================================
    // Make / Break Transform — StateTreeTransformPropertyFunctions
    // =====================================================================================================================

    /** Unreal's {@code FStateTreeMakeTransformPropertyFunctionInstanceData}. */
    public static class MakeTransformData {
        @Configurable(name = "es.state_tree.property.translation")
        public Vec3 translation = Vec3.ZERO;

        @Configurable(name = "es.state_tree.property.rotation")
        public Quaternionf rotation = new Quaternionf();

        @Configurable(name = "es.state_tree.property.transform", subConfigurable = true)
        @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
        public StateTreeTransform transform = new StateTreeTransform();
    }

    /** Unreal's {@code FStateTreeMakeTransformPropertyFunction}: "Make a transform from translation and rotation." */
    public static class MakeTransform extends StateTreePropertyFunctionBase {
        @Override
        public Class<?> getInstanceDataType() {
            return MakeTransformData.class;
        }

        @Override
        public void execute(StateTreeExecutionContext context) {
            MakeTransformData data = context.getInstanceData(this, MakeTransformData.class);
            // Unreal's FTransform(InRotation, InTranslation): the scale 1
            data.transform.rotation.set(data.rotation);
            data.transform.translation = data.translation;
            data.transform.scale3D = StateTreeTransform.ONE;
        }

        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            return StateTreeText.translatable("es.state_tree.desc.make_transform");
        }
    }

    /** Unreal's {@code FStateTreeBreakTransformPropertyFunctionInstanceData}: two Outputs. */
    public static class BreakTransformData {
        @Configurable(name = "es.state_tree.property.transform", subConfigurable = true)
        public StateTreeTransform transform = new StateTreeTransform();

        @Configurable(name = "es.state_tree.property.translation")
        @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
        public Vec3 translation = Vec3.ZERO;

        @Configurable(name = "es.state_tree.property.rotation")
        @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
        public Quaternionf rotation = new Quaternionf();
    }

    /** Unreal's {@code FStateTreeBreakTransformPropertyFunction}: "Break a transform into position and rotation." */
    public static class BreakTransform extends StateTreePropertyFunctionBase {
        @Override
        public Class<?> getInstanceDataType() {
            return BreakTransformData.class;
        }

        @Override
        public void execute(StateTreeExecutionContext context) {
            BreakTransformData data = context.getInstanceData(this, BreakTransformData.class);
            data.translation = data.transform.translation;
            data.rotation.set(data.transform.rotation);
        }

        @Override
        public StateTreeText getDescription(DescriptionContext context) {
            return StateTreeText.translatable("es.state_tree.desc.break_transform");
        }
    }
}
