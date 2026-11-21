package com.lowdragmc.entitystudio.runtime.scene;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A player as they were before going into a scene's edit level, or a preview of it (doc 65 §10.25), and which level
 * that is (doc 65 §10.3). Saved with the player, so a quit or a crash while editing is undone at the next login.
 *
 * @param player             {@code saveWithoutId} of the player
 * @param transientModifiers the attribute modifiers the save leaves out, by attribute
 * @param scene              the scene's id, empty for one never saved
 */
public record SceneEditSnapshot(
        CompoundTag player,
        Map<ResourceLocation, List<ResourceLocation>> transientModifiers,
        ResourceKey<Level> dimension,
        Vec3 position,
        float yRot,
        float xRot,
        Optional<ResourceLocation> scene,
        ResourceKey<Level> level) {

    /** The attachment's default, never saved. */
    public static final SceneEditSnapshot NONE = new SceneEditSnapshot(
            new CompoundTag(), Map.of(), Level.OVERWORLD, Vec3.ZERO, 0f, 0f, Optional.empty(), Level.OVERWORLD);

    public static final Codec<SceneEditSnapshot> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    CompoundTag.CODEC.fieldOf("player").forGetter(SceneEditSnapshot::player),
                    Codec.unboundedMap(ResourceLocation.CODEC, ResourceLocation.CODEC.listOf())
                            .fieldOf("transient_modifiers")
                            .forGetter(SceneEditSnapshot::transientModifiers),
                    Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(SceneEditSnapshot::dimension),
                    Vec3.CODEC.fieldOf("position").forGetter(SceneEditSnapshot::position),
                    Codec.FLOAT.fieldOf("y_rot").forGetter(SceneEditSnapshot::yRot),
                    Codec.FLOAT.fieldOf("x_rot").forGetter(SceneEditSnapshot::xRot),
                    ResourceLocation.CODEC.optionalFieldOf("scene").forGetter(SceneEditSnapshot::scene),
                    Level.RESOURCE_KEY_CODEC.fieldOf("level").forGetter(SceneEditSnapshot::level))
            .apply(instance, SceneEditSnapshot::new));

    public boolean isNone() {
        return this == NONE;
    }

    /** The same player going home as they were, now editing {@code scene} in {@code level}. */
    public SceneEditSnapshot in(Optional<ResourceLocation> scene, ResourceKey<Level> level) {
        return new SceneEditSnapshot(player, transientModifiers, dimension, position, yRot, xRot, scene, level);
    }
}
