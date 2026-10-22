package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeConsiderationBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDescriptions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeFloatInterval;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreeText;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A number scored through a curve</b> — Unreal's {@code FStateTreeFloatInputConsideration}
 * ({@code StateTreeCommonConsiderations.h:72-109}, {@code .cpp:12-60}): the input placed in its range (0 at the lower bound, 1
 * at the upper, clamped), read through the {@link #responseCurve}. What a distance, a health fraction or a cooldown worked out
 * elsewhere is bound into.
 *
 * <p>Here and not beside Constant and Enum Input as in Unreal: the curve may name an asset, which only the runtime can look up.
 * The asset is read from the library the tree was compiled from, each time the score is asked — what Unreal's object pointer
 * reads.
 */
public class StateTreeFloatInputConsideration extends StateTreeConsiderationBase {

    /** Unreal's {@code FStateTreeFloatInputConsiderationInstanceData}. */
    public static class Data {
        @Configurable(name = "es.state_tree.property.input")
        @StateTreeProperty(StateTreeProperty.Usage.INPUT)
        public float input;
        /** Unreal's {@code Interval}, shown as "InputRange": 0 to 1. */
        @Configurable(name = "es.state_tree.property.input_range", subConfigurable = true)
        public StateTreeFloatInterval interval = new StateTreeFloatInterval(0.0f, 1.0f);
    }

    /** Unreal's {@code ResponseCurve}. */
    @Configurable(name = "es.state_tree.property.response_curve", subConfigurable = true)
    public StateTreeConsiderationResponseCurve responseCurve = new StateTreeConsiderationResponseCurve();

    /** The library compiling the tree — where the curve's asset is read; none outside a library's compile. */
    @Nullable
    private transient ESAssets assets;

    @Override
    public Class<?> getInstanceDataType() {
        return Data.class;
    }

    @Override
    public ValidationResult compile(CompileContext context) {
        assets = ESAssets.deriving();
        return super.compile(context);
    }

    /** {@code StateTreeCommonConsiderations.cpp:52-60}. */
    @Override
    public float getScore(StateTreeExecutionContext context) {
        Data data = context.getInstanceData(this, Data.class);
        // FMath::Clamp: not a number becomes 1
        float pct = data.interval.getRangePct(data.input);
        float normalizedInput = pct < 0.0f ? 0.0f : (pct < 1.0f ? pct : 1.0f);
        return responseCurve.evaluate(normalizedInput, assets);
    }

    /**
     * Unreal's ({@code StateTreeCommonConsiderations.cpp:13-49}): {@code Input in Interval}, "in" subdued — each where it is
     * bound from, else the input with one or two decimals and the range as {@code [Min, Max]}.
     */
    @Override
    public StateTreeText getDescription(DescriptionContext context) {
        Data data = context.instanceData() instanceof Data d ? d : new Data();
        StateTreeText input = StateTreeDescriptions.boundOr(context, "input",
                () -> StateTreeText.literal(StateTreeText.number(data.input, 1, 2)));
        StateTreeText interval = StateTreeDescriptions.boundOr(context, "interval",
                () -> StateTreeDescriptions.interval(StateTreeText.literal(StateTreeText.number(data.interval.min, 1, 2)),
                        StateTreeText.literal(StateTreeText.number(data.interval.max, 1, 2))));
        return StateTreeText.join(input, StateTreeText.literal(" "),
                StateTreeText.translatable("es.state_tree.desc.in").subdued(), StateTreeText.literal(" "), interval);
    }
}
