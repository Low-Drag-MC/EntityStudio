package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import com.lowdragmc.entitystudio.runtime.ai.perception.AISenseConfig;

/** <b>A listener's damage sense</b> — Unreal's {@code UAISenseConfig_Damage}: nothing of its own beyond max age. */
public class DamageSenseConfig extends AISenseConfig {

    @Override
    public String senseId() {
        return DamageSense.ID;
    }

    @Override
    public int debugColor() {
        return 0xFFFF0000;
    }
}
