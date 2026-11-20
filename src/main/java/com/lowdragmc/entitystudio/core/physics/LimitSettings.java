package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.Objects;

/** How a constraint's limit gives when reached — UE's {@code FConstraintBaseParams}. Hard by default (doc 56 §17.2). */
public final class LimitSettings {

    /** Pushed back by {@link #spring} once passed, rather than stopped there. */
    @Configurable(name = "es.physics.limit.soft", tips = "es.physics.limit.soft.tips")
    public boolean soft;

    /**
     * As firm as a hard limit until made softer, as UE's default soft limit is: 60 Hz rests a chain held past its limits
     * where a hard limit does, and a stiffer spring (UE's own default works out to some 350 Hz) shakes it (doc 56 §33)
     */
    public final SpringSetting spring = new SpringSetting(60, 1);
    /** How much of its speed a hard limit gives back when hit: 0 stops it, 1 bounces it back as fast. */
    @Configurable(name = "es.physics.limit.restitution", tips = "es.physics.limit.restitution.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float restitution;

    public LimitSettings set(LimitSettings other) {
        soft = other.soft;
        spring.set(other.spring);
        restitution = other.restitution;
        return this;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof LimitSettings l
                && soft == l.soft
                && spring.equals(l.spring)
                && Float.compare(restitution, l.restitution) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(soft, spring, restitution);
    }
}
