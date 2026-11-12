package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>How one listener has one sense</b> — Unreal's {@code UAISenseConfig} ({@code AISenseConfig.h:17-63}): an entry in
 * an {@code ai_perception}'s list, of the sense's own kind ({@link AISenses}), with the sense's own dials.
 *
 * <p>Its {@code @Configurable} fields are both what the Inspector draws and what is saved ({@link AISenseConfigs}), so a
 * sense another mod adds needs no code here to be edited and kept.
 */
public abstract class AISenseConfig {

    /**
     * Seconds a stimulus of this sense is remembered after it was sensed — Unreal's {@code MaxAge}; 0 never expires, as
     * Unreal's. Past it, an event sense's stimulus is told again as no longer sensed, and with forgetting on
     * ({@code perception.forgetStaleActors}) a body nothing perceives any more is forgotten.
     */
    @Configurable(name = "es.perception.max_age", tips = "es.perception.max_age.tips")
    @ConfigNumber(
            range = {0f, 3600f},
            wheel = 1f)
    public float maxAge = 0f;

    /** Whether the listener has the sense on when it comes — Unreal's {@code bStartsEnabled}; Set Sense Enabled turns it. */
    @Configurable(name = "es.perception.starts_enabled", tips = "es.perception.starts_enabled.tips")
    public boolean startsEnabled = true;

    /** The sense this configures, by id. */
    public abstract String senseId();

    /**
     * What kind of config it is, by the id it is declared under in {@link AISenses} — the sense's own id, but for a
     * config whose sense is named by a field ({@link ScriptSenseConfig}: every sense asset is its own sense).
     */
    public String configType() {
        return senseId();
    }

    /** The age its stimuli expire at — {@link AIStimulus#NEVER_HAPPENED} for a max age of 0, as Unreal's {@code GetMaxAge}. */
    public final float expirationAge() {
        return maxAge > 0f ? maxAge : AIStimulus.NEVER_HAPPENED;
    }

    /** The colour the debugger draws its stimuli in, ARGB — Unreal's {@code DebugColor}. */
    public int debugColor() {
        return 0xFFFFFFFF;
    }

    /** A copy with the same dials — through what it saves, so a sense's own fields come along. */
    public AISenseConfig copy() {
        return AISenseConfigs.read(AISenseConfigs.write(this));
    }
}
