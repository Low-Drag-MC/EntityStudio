package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import com.lowdragmc.entitystudio.runtime.ai.perception.AISenseConfig;

/** A listener's prediction sense — Unreal's {@code UAISenseConfig_Prediction}: nothing of its own beyond max age. */
public class PredictionSenseConfig extends AISenseConfig {

    @Override
    public String senseId() {
        return PredictionSense.ID;
    }

    @Override
    public int debugColor() {
        return 0xFFC0C0C0;
    }
}
