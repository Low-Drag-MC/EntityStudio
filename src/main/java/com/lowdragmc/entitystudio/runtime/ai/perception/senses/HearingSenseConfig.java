package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import com.lowdragmc.entitystudio.runtime.ai.perception.AISenseConfig;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>How a listener hears</b> — Unreal's {@code UAISenseConfig_Hearing} ({@code AISenseConfig_Hearing.h:17-45}). Its
 * range defaults to the 3000 cm Unreal's constructor sets ({@code AISense.cpp:252}) — the 768 in {@code BaseGame.ini} is
 * never read, the property not being {@code config} — and to enemies only.
 */
public class HearingSenseConfig extends AISenseConfig {

    /** How far a noise of loudness 1 is heard, blocks — Unreal's {@code HearingRange}; a louder one farther, in step. */
    @Configurable(name = "es.perception.hearing.range", tips = "es.perception.hearing.range.tips")
    @ConfigNumber(
            range = {0f, 256f},
            wheel = 1f)
    public float hearingRange = 30f;

    @Configurable(name = "es.perception.detect_enemies", tips = "es.perception.detect_enemies.tips")
    public boolean detectEnemies = true;

    @Configurable(name = "es.perception.detect_neutrals", tips = "es.perception.detect_neutrals.tips")
    public boolean detectNeutrals = false;

    @Configurable(name = "es.perception.detect_friendlies", tips = "es.perception.detect_friendlies.tips")
    public boolean detectFriendlies = false;

    @Override
    public String senseId() {
        return HearingSense.ID;
    }

    @Override
    public int debugColor() {
        return 0xFFFFFF00;
    }
}
