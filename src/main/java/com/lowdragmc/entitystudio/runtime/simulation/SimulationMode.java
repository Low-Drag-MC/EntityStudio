package com.lowdragmc.entitystudio.runtime.simulation;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.Locale;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.StringRepresentable;

/**
 * How the simulated prefab goes into the sandbox (doc 63 §5.3): Unreal's Play, and its Simulate split in two the way
 * {@code /es spawn} and {@code /es spawn alive} are — a boss placed as a prop cannot be hurt, a prop placed alive can
 * be killed. {@link #PLAY} until the author picks another for the prefab: nothing is guessed from its components (doc
 * 76 §9.21).
 */
public enum SimulationMode implements StringRepresentable {

    /** Worn by the player, who plays it. */
    PLAY,
    /** A {@code studio_living} in front of the start, watched in spectator. */
    PLACE_LIVING,
    /** A {@code studio_entity} in front of the start, watched in spectator. */
    PLACE_PROP,
    /** Watched in spectator, nothing put in: what a scene has is what runs (doc 65 §8.1). */
    WATCH;

    public static final Codec<SimulationMode> CODEC = StringRepresentable.fromEnum(SimulationMode::values);
    public static final StreamCodec<ByteBuf, SimulationMode> STREAM_CODEC =
            ByteBufCodecs.idMapper(i -> values()[i], Enum::ordinal);

    @Override
    public String getSerializedName() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String translationKey() {
        return "es.simulation.mode." + getSerializedName();
    }
}
