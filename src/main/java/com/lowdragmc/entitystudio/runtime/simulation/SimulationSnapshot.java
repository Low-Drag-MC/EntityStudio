package com.lowdragmc.entitystudio.runtime.simulation;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;

/**
 * A player as they were before a simulation, and what the simulation is (doc 63 §5.2). Saved with the player, so a
 * quit or a crash mid-simulation is undone at the next login.
 *
 * @param player             {@code saveWithoutId} of the player
 * @param transientModifiers the attribute modifiers the save leaves out (equipment's), by attribute — the only ones
 *                           kept on the way out besides the saved ones
 */
public record SimulationSnapshot(CompoundTag player, Map<ResourceLocation, List<ResourceLocation>> transientModifiers,
                                 ResourceKey<Level> dimension, Vec3 position, float yRot, float xRot,
                                 ResourceLocation prefab, SimulationMode mode, SimulationStage stage,
                                 ResourceKey<Level> sandbox) {

    /** The attachment's default, never saved. */
    public static final SimulationSnapshot NONE = new SimulationSnapshot(new CompoundTag(), Map.of(), Level.OVERWORLD,
            Vec3.ZERO, 0f, 0f, ResourceLocation.withDefaultNamespace("none"), SimulationMode.PLAY, SimulationStage.FLAT,
            Level.OVERWORLD);

    public static final Codec<SimulationSnapshot> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            CompoundTag.CODEC.fieldOf("player").forGetter(SimulationSnapshot::player),
            Codec.unboundedMap(ResourceLocation.CODEC, ResourceLocation.CODEC.listOf())
                    .fieldOf("transient_modifiers").forGetter(SimulationSnapshot::transientModifiers),
            Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(SimulationSnapshot::dimension),
            Vec3.CODEC.fieldOf("position").forGetter(SimulationSnapshot::position),
            Codec.FLOAT.fieldOf("y_rot").forGetter(SimulationSnapshot::yRot),
            Codec.FLOAT.fieldOf("x_rot").forGetter(SimulationSnapshot::xRot),
            ResourceLocation.CODEC.fieldOf("prefab").forGetter(SimulationSnapshot::prefab),
            SimulationMode.CODEC.fieldOf("mode").forGetter(SimulationSnapshot::mode),
            SimulationStage.CODEC.fieldOf("stage").forGetter(SimulationSnapshot::stage),
            Level.RESOURCE_KEY_CODEC.fieldOf("sandbox").forGetter(SimulationSnapshot::sandbox)
    ).apply(instance, SimulationSnapshot::new));

    public boolean isNone() {
        return this == NONE;
    }
}
