package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import net.minecraft.world.entity.Entity;

/**
 * <b>A request to foresee where a body will be</b> — Unreal's {@code FAIPredictionEvent} ({@code AISense_Prediction.h:
 * 13-34}).
 *
 * @param requestor      the body asking — whose perception is told
 * @param predictedActor the body foreseen — the stimulus's source
 * @param timeToPredict  how far ahead, seconds
 */
public record PredictionEvent(Entity requestor, Entity predictedActor, float timeToPredict) {
}
