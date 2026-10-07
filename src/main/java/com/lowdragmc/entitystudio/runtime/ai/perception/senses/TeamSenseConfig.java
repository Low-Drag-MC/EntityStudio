package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import com.lowdragmc.entitystudio.runtime.ai.perception.AISenseConfig;

/** <b>A listener's team sense</b> — Unreal's {@code UAISenseConfig_Team}: nothing of its own beyond max age. */
public class TeamSenseConfig extends AISenseConfig {

    @Override
    public String senseId() {
        return TeamSense.ID;
    }

    @Override
    public int debugColor() {
        return 0xFF0000FF;
    }
}
