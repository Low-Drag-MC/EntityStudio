package com.lowdragmc.entitystudio.runtime.wind;

import com.lowdragmc.entitystudio.core.wind.WindSample;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Something that blows every cloth and every physics chain in a level: a {@link WindSourceComponent}, or a mod's own
 * that blows another way (a whirlwind). Put into its level's {@link WindSources} as it begins to blow and taken out as
 * it stops.
 */
public interface WindSource {

    boolean blowsIn(@Nullable Level level);

    /**
     * Adds what it blows at a point of the level into {@code out}; nothing where it does not reach. Asked for each point
     * of each frame, so it is to allocate nothing.
     */
    void addTo(WindSample out, double x, double y, double z, float partialTicks);
}
