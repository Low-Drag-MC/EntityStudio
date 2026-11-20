package com.lowdragmc.entitystudio.runtime.simulation;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A player as they were before a simulation, and what the simulation is (doc 63 §5.2). Saved with the player, so a
 * quit or a crash mid-simulation is undone at the next login.
 *
 * @param player             {@code saveWithoutId} of the player
 * @param transientModifiers the attribute modifiers the save leaves out (equipment's), by attribute — the only ones
 *                           kept on the way out besides the saved ones
 * @param scene              the scene a {@link SimulationStage#SCENE_FILE} stage is made of
 * @param serverWide         what the whole server shares and the simulation changed, as it was before, by
 *                           {@link ServerWideValues} key (doc 63 §11.20)
 */
public record SimulationSnapshot(
        CompoundTag player,
        Map<ResourceLocation, List<ResourceLocation>> transientModifiers,
        ResourceKey<Level> dimension,
        Vec3 position,
        float yRot,
        float xRot,
        ResourceLocation prefab,
        SimulationMode mode,
        SimulationStage stage,
        Optional<ResourceLocation> scene,
        ResourceKey<Level> sandbox,
        CompoundTag serverWide) {

    /** The attachment's default, never saved. */
    public static final SimulationSnapshot NONE = new SimulationSnapshot(
            new CompoundTag(),
            Map.of(),
            Level.OVERWORLD,
            Vec3.ZERO,
            0f,
            0f,
            ResourceLocation.withDefaultNamespace("none"),
            SimulationMode.PLAY,
            SimulationStage.FLAT,
            Optional.empty(),
            Level.OVERWORLD,
            new CompoundTag());

    public static final Codec<SimulationSnapshot> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    CompoundTag.CODEC.fieldOf("player").forGetter(SimulationSnapshot::player),
                    Codec.unboundedMap(ResourceLocation.CODEC, ResourceLocation.CODEC.listOf())
                            .fieldOf("transient_modifiers")
                            .forGetter(SimulationSnapshot::transientModifiers),
                    Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(SimulationSnapshot::dimension),
                    Vec3.CODEC.fieldOf("position").forGetter(SimulationSnapshot::position),
                    Codec.FLOAT.fieldOf("y_rot").forGetter(SimulationSnapshot::yRot),
                    Codec.FLOAT.fieldOf("x_rot").forGetter(SimulationSnapshot::xRot),
                    ResourceLocation.CODEC.fieldOf("prefab").forGetter(SimulationSnapshot::prefab),
                    SimulationMode.CODEC.fieldOf("mode").forGetter(SimulationSnapshot::mode),
                    SimulationStage.CODEC.fieldOf("stage").forGetter(SimulationSnapshot::stage),
                    ResourceLocation.CODEC.optionalFieldOf("scene").forGetter(SimulationSnapshot::scene),
                    Level.RESOURCE_KEY_CODEC.fieldOf("sandbox").forGetter(SimulationSnapshot::sandbox),
                    CompoundTag.CODEC
                            .optionalFieldOf("server_wide", new CompoundTag())
                            .forGetter(SimulationSnapshot::serverWide))
            .apply(instance, SimulationSnapshot::new));

    public boolean isNone() {
        return this == NONE;
    }

    /** This one, with {@code original} kept under {@code key} — unless one was kept already: the first is the one. */
    public SimulationSnapshot keeping(String key, Tag original) {
        if (serverWide.contains(key)) {
            return this;
        }
        CompoundTag kept = serverWide.copy();
        kept.put(key, original);
        return new SimulationSnapshot(
                player, transientModifiers, dimension, position, yRot, xRot, prefab, mode, stage, scene, sandbox, kept);
    }
}
