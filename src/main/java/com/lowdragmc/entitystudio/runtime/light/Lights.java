package com.lowdragmc.entitystudio.runtime.light;

import org.jetbrains.annotations.Nullable;

/**
 * What draws a {@link LightComponent} on a client: installed by the client's setup, absent on a dedicated server,
 * where a light is only data. Same arrangement as {@code FxPlaybacks}, for the same reason: the component is common
 * code, and what lights the level is not.
 */
public final class Lights {

    private Lights() {}

    public interface Backend {
        /** Dark until it is {@linkplain Light#set set}. */
        Light add();
    }

    public interface Light {
        /** The direction is used by a spot only and may be of any length. */
        void set(LightComponent component, double x, double y, double z, float dirX, float dirY, float dirZ);

        void remove();
    }

    @Nullable
    private static volatile Backend current;

    public static void install(@Nullable Backend backend) {
        current = backend;
    }

    @Nullable
    public static Backend current() {
        return current;
    }
}
