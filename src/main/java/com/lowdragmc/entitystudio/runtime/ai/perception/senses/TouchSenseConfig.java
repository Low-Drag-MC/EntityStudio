package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import com.lowdragmc.entitystudio.runtime.ai.perception.AISenseConfig;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>How a listener feels a touch</b> — Unreal's {@code UAISenseConfig_Touch} ({@code AISenseConfig_Touch.h:13-23}):
 * whoever touches it, enemy, neutral or friend, unless switched off.
 */
public class TouchSenseConfig extends AISenseConfig {

    @Configurable(name = "es.perception.detect_enemies", tips = "es.perception.detect_enemies.tips")
    public boolean detectEnemies = true;

    @Configurable(name = "es.perception.detect_neutrals", tips = "es.perception.detect_neutrals.tips")
    public boolean detectNeutrals = true;

    @Configurable(name = "es.perception.detect_friendlies", tips = "es.perception.detect_friendlies.tips")
    public boolean detectFriendlies = true;

    @Override
    public String senseId() {
        return TouchSense.ID;
    }

    @Override
    public int debugColor() {
        return 0xFF00FFFF;
    }
}
