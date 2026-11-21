package com.lowdragmc.entitystudio.runtime.scene;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * What a scene is besides its blocks and objects (doc 65 §5.4).
 *
 * @param bounds  the scene's extent in edit space: what is inside is the scene, what is outside is {@link #background}
 * @param dayTime the time of day the frozen edit level shows
 * @param spawn   the anchor a player simulating it starts at, by its object id; none to start where they stand
 * @param player  the prefab a player simulating it plays as — a game's default pawn; none for the vanilla player
 */
public record SceneSettings(
        SceneBackground background,
        BoundingBox bounds,
        long dayTime,
        Optional<UUID> spawn,
        Optional<ResourceLocation> player) {

    /** On the superflat floor, the grass included, at noon. */
    public static final SceneSettings DEFAULT = new SceneSettings(
            SceneBackground.FLAT,
            new BoundingBox(-16, SceneBackground.FLAT_SURFACE_Y, -16, 15, SceneBackground.FLAT_SURFACE_Y + 31, 15),
            6000,
            Optional.empty(),
            Optional.empty());

    /**
     * The widest the bounds may be across, in blocks: saving reads — and so loads or generates — every chunk inside
     * them, on the server's thread, so a mistyped corner thousands of blocks out would stall it for minutes. 32 chunks a
     * side reads in a few seconds.
     */
    public static final int MAX_WIDTH = 512;

    public static final Codec<SceneSettings> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    SceneBackground.CODEC
                            .optionalFieldOf("background", SceneBackground.FLAT)
                            .forGetter(SceneSettings::background),
                    BoundingBox.CODEC.fieldOf("bounds").forGetter(SceneSettings::bounds),
                    Codec.LONG.optionalFieldOf("day_time", 6000L).forGetter(SceneSettings::dayTime),
                    UUIDUtil.CODEC.optionalFieldOf("spawn").forGetter(SceneSettings::spawn),
                    ResourceLocation.CODEC.optionalFieldOf("player").forGetter(SceneSettings::player))
            .apply(instance, SceneSettings::new));

    /** With no spawn anchor, played as the vanilla player. */
    public SceneSettings(SceneBackground background, BoundingBox bounds, long dayTime) {
        this(background, bounds, dayTime, Optional.empty(), Optional.empty());
    }

    /** In longs: a box's span can be past an int, and {@code getXSpan} wraps one from corner to corner round to none. */
    public static boolean fitsWidth(BoundingBox bounds) {
        return (long) bounds.maxX() - bounds.minX() + 1 <= MAX_WIDTH
                && (long) bounds.maxZ() - bounds.minZ() + 1 <= MAX_WIDTH;
    }

    public SceneSettings withBounds(BoundingBox bounds) {
        return new SceneSettings(background, bounds, dayTime, spawn, player);
    }

    public SceneSettings withBackground(SceneBackground background) {
        return new SceneSettings(background, bounds, dayTime, spawn, player);
    }

    public SceneSettings withSpawn(Optional<UUID> spawn) {
        return new SceneSettings(background, bounds, dayTime, spawn, player);
    }

    public SceneSettings withPlayer(Optional<ResourceLocation> player) {
        return new SceneSettings(background, bounds, dayTime, spawn, player);
    }

    public CompoundTag write() {
        return (CompoundTag) CODEC.encodeStart(NbtOps.INSTANCE, this).getOrThrow();
    }

    /** What {@link #write} wrote; {@link #DEFAULT} for what cannot be read. */
    public static SceneSettings read(CompoundTag tag) {
        return CODEC.parse(NbtOps.INSTANCE, tag).result().orElse(DEFAULT);
    }
}
