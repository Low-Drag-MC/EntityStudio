package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>Delay</b> — Unreal's {@code FStateTreeDelayTask} ({@code Tasks/StateTreeDelayTask.h/.cpp}): waits Duration seconds,
 * give or take Random Deviation, then succeeds — or for ever. It does not keep the tree ticking: it asks for a tick when its
 * time is up ({@code AddScheduledTickRequest}), so the tree sleeps in between. The wait is drawn when the state is entered,
 * from the global random, not the tree's seeded stream ({@link #fRandRange}).
 */
public class StateTreeDelayTask extends StateTreeTaskBase {

    public static class Data {
        @Configurable(name = "es.state_tree.property.duration", tips = "es.state_tree.property.duration.tips")
        @ConfigNumber(range = {0, Float.MAX_VALUE})
        public float duration = 1.0f;

        @Configurable(
                name = "es.state_tree.property.random_deviation",
                tips = "es.state_tree.property.random_deviation.tips")
        @ConfigNumber(range = {0, Float.MAX_VALUE})
        public float randomDeviation;

        @Configurable(name = "es.state_tree.property.run_forever", tips = "es.state_tree.property.run_forever.tips")
        public boolean runForever;
        /** What is left of the wait — Unreal's {@code RemainingTime}, not a property. */
        float remainingTime;
        /** Unreal's {@code ScheduledTickHandle}; 0 is none. */
        int scheduledTickHandle;
    }

    /** {@code StateTreeDelayTask.cpp:10-15}: does not ask for every-frame ticks, reads its inputs once, as it enters. */
    public StateTreeDelayTask() {
        consideredForScheduling = false;
        shouldCopyBoundPropertiesOnTick = false;
        shouldCopyBoundPropertiesOnExitState = false;
    }

    @Override
    public Class<?> getInstanceDataType() {
        return Data.class;
    }

    /** {@code StateTreeDelayTask.cpp:17-30}. */
    @Override
    public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
        Data data = context.getInstanceData(this, Data.class);
        if (!data.runForever) {
            data.remainingTime = fRandRange(
                    Math.max(0.0f, data.duration - data.randomDeviation), data.duration + data.randomDeviation);
            data.scheduledTickHandle = context.addScheduledTickRequest(customTickRate(data.remainingTime));
        }
        return StateTreeRunStatus.RUNNING;
    }

    /** {@code StateTreeDelayTask.cpp:32-49}. */
    @Override
    public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
        Data data = context.getInstanceData(this, Data.class);
        if (!data.runForever) {
            data.remainingTime -= deltaTime;
            if (data.remainingTime <= 0.0f) {
                context.removeScheduledTickRequest(data.scheduledTickHandle);
                return StateTreeRunStatus.SUCCEEDED;
            }
            context.updateScheduledTickRequest(data.scheduledTickHandle, customTickRate(data.remainingTime));
        }
        return StateTreeRunStatus.RUNNING;
    }

    /** {@code StateTreeDelayTask.cpp:51-55}: the request given back, waiting or not. */
    @Override
    public void exitState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
        Data data = context.getInstanceData(this, Data.class);
        context.removeScheduledTickRequest(data.scheduledTickHandle);
    }

    /**
     * Unreal's ({@code StateTreeDelayTask.cpp:58-120}): {@code Delay 1.0}, {@code Delay 2.5 ±0.5} (the deviation only when not
     * nearly zero), {@code Delay Forever} — a bound value as where it is bound from.
     */
    @Override
    public StateTreeText getDescription(DescriptionContext context) {
        Data data = context.instanceData() instanceof Data d ? d : new Data();
        StateTreeText value;
        StateTreeText foreverBound = context.boundTo("runForever");
        if (foreverBound != null) {
            value = StateTreeText.translatable("es.state_tree.desc.delay.forever_bound", foreverBound);
        } else if (data.runForever) {
            value = StateTreeText.translatable("es.state_tree.desc.delay.forever");
        } else {
            StateTreeText duration = StateTreeDescriptions.boundOr(
                    context, "duration", () -> StateTreeText.literal(StateTreeText.number(data.duration, 1, 3)));
            StateTreeText deviation = context.boundTo("randomDeviation");
            if (deviation == null && Math.abs(data.randomDeviation) > 1.0e-8f) {
                deviation = StateTreeText.literal(StateTreeText.number(data.randomDeviation, 1, 3));
            }
            value = deviation == null
                    ? duration
                    : StateTreeText.join(
                            duration,
                            StateTreeText.literal(" "),
                            StateTreeText.join(StateTreeText.literal("±"), deviation)
                                    .subdued());
        }
        return StateTreeText.join(
                StateTreeText.translatable("es.state_tree.desc.delay").bold(), StateTreeText.literal(" "), value);
    }

    @Override
    public String getIconName() {
        return ICON_TIME;
    }

    /** Unreal's {@code MakeCustomTickRate}: the rate, or every frame for none ({@code StateTreeExecutionTypes.cpp:229-237}). */
    private static StateTreeScheduledTick customTickRate(float seconds) {
        return StateTreeScheduledTick.customTickRate(seconds, StateTreeScheduledTick.Reason.SCHEDULED_TICK_REQUEST);
    }

    /** Unreal's {@code FMath::FRandRange}: {@code min + (max - min) · FRand()}, both ends possible. */
    static float fRandRange(float min, float max) {
        return min + (max - min) * StateTreeCommonConditions.Random.fRand();
    }
}
