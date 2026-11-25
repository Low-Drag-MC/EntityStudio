package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.cloth.ClothBlockBoxes;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * How a cloth that collides with blocks ({@link SkinnedMeshRendererComponent#clothCollidesWithBlocks}) learns which are
 * round it (doc 72 §4.8). The client installs the one that reads its level at client setup; a cloth only runs on the
 * client, on the render thread, where that level may be read. Without one installed, no cloth meets a block.
 */
public final class ClothBlocks {

    /** Reads the level's blocks into a cloth's boxes. */
    @FunctionalInterface
    public interface Gatherer {

        /**
         * The collision boxes of {@code level}'s blocks that overlap {@code region} ({@code [minX, minY, minZ, maxX,
         * maxY, maxZ]}, level coordinates) into {@code out}, in the space whose origin is {@code (originX, originY,
         * originZ)} in the level; at most what {@code out} holds. Must allocate nothing once warmed up: it runs per cloth
         * per frame.
         */
        void gather(Level level, double[] region, double originX, double originY, double originZ, ClothBlockBoxes out);
    }

    @Nullable
    private static volatile Gatherer current;

    private ClothBlocks() {}

    @Nullable
    public static Gatherer current() {
        return current;
    }

    public static void install(@Nullable Gatherer gatherer) {
        current = gatherer;
    }
}
