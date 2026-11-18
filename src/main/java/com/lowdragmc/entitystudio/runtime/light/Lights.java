package com.lowdragmc.entitystudio.runtime.light;

import org.jetbrains.annotations.Nullable;

/**
 * What draws a {@link LightComponent} on a client: installed by the client's setup, absent on a dedicated server, where
 * a light is data and nothing more. The same arrangement as {@code FxPlaybacks} and for its reason — the component is
 * common code, and what lights the level is not.
 */
public final class Lights {

    private Lights() {}

    /** What the client installs. */
    public interface Backend {
        /** A light, dark until it is {@linkplain Light#set set}. */
        Light add();
    }

    /** One light being drawn. */
    public interface Light {
        /** As {@code component} is now, at a place, shining (a spot) along a direction of any length. */
        void set(LightComponent component, double x, double y, double z, float dirX, float dirY, float dirZ);

        /** Not drawn any more. */
        void remove();
    }

    @Nullable
    private static volatile Backend current;

    /** Installed once by the client; null clears it. */
    public static void install(@Nullable Backend backend) {
        current = backend;
    }

    /** What draws lights on this side, or null where nothing does. */
    @Nullable
    public static Backend current() {
        return current;
    }
}
