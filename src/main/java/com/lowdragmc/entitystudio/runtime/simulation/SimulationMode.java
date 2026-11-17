package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.Locale;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.StringRepresentable;
import org.jetbrains.annotations.Nullable;

/**
 * How the simulated prefab goes into the sandbox (doc 63 §5.3): Unreal's Play, and its Simulate split in two the way
 * {@code /es spawn} and {@code /es spawn alive} are — a boss placed as a prop cannot be hurt, a prop placed alive can
 * be killed.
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

    /** Someone's controls are worn, a brain or an ability system wants a body that can be hurt, the rest are props. */
    public static SimulationMode recommend(@Nullable ESObject root) {
        if (root == null) {
            return PLACE_PROP;
        }
        if (root.getComponentInChildren(PlayerInputComponent.class) != null) {
            return PLAY;
        }
        if (root.getComponentInChildren(AIControllerComponent.class) != null
                || root.getComponentInChildren(AbilitySystemComponent.class) != null) {
            return PLACE_LIVING;
        }
        return PLACE_PROP;
    }

    @Override
    public String getSerializedName() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String translationKey() {
        return "es.simulation.mode." + getSerializedName();
    }
}
