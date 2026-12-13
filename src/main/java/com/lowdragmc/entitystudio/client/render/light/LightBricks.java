package com.lowdragmc.entitystudio.client.render.light;

import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import org.jetbrains.annotations.Nullable;

/**
 * One section of the level's light as {@link LevelLightVolume} keeps it, a brick: 4096 bytes, one a block, block light
 * in the high four bits and sky light in the low four, in a {@link DataLayer}'s order ({@code y << 8 | z << 4 | x}), so
 * it is read and uploaded without reordering.
 *
 * <p>What a section's light is, as vanilla's {@code getLightValue} has it (1.21.1, design doc 82 §2): block light is 0
 * where the engine stores nothing; sky light where it stores nothing is the bottom layer of the nearest section above
 * that it stores, column by column, and 15 with none above (and 0 in a dimension without a sky).
 */
public final class LightBricks {

    public static final int SIZE = 16;
    public static final int BYTES = SIZE * SIZE * SIZE;
    /** No section above stores sky light: the open sky, 15. */
    public static final int SKY_FROM_TOP = Integer.MAX_VALUE;
    /** A dimension without a sky: 0 throughout. */
    public static final int SKY_NONE = Integer.MIN_VALUE;

    private LightBricks() {}

    /** The level's light layers, section by section: what the engine stores, null where it stores nothing. */
    public interface Source {
        @Nullable
        DataLayer layer(LightLayer layer, int x, int y, int z);

        boolean hasSkyLight();

        /** The first section y past the top of the light engine's range. */
        int topSection();
    }

    /**
     * The section a section's sky light is read from: its own y, the nearest above that stores some, {@link #SKY_FROM_TOP}
     * or {@link #SKY_NONE}.
     */
    public static int skyFrom(Source source, int x, int y, int z) {
        if (!source.hasSkyLight()) {
            return SKY_NONE;
        }
        for (int at = y, top = source.topSection(); at < top; at++) {
            if (source.layer(LightLayer.SKY, x, at, z) != null) {
                return at;
            }
        }
        return SKY_FROM_TOP;
    }

    /**
     * Writes a section's brick into {@code out} at {@code at}.
     *
     * @param block   its block light layer, null for none
     * @param sky     the layer its sky light comes from: its own when {@code skyFrom} is its y, the one above whose bottom
     *                layer it takes otherwise; null for none
     * @param skyFrom what {@link #skyFrom} answered
     */
    public static void pack(
            byte[] out, int at, int y, @Nullable DataLayer block, @Nullable DataLayer sky, int skyFrom) {
        byte[] blockBytes = block != null && !block.isDefinitelyHomogenous() ? block.getData() : null;
        int blockFill = block == null ? 0 : block.get(0, 0, 0);
        byte[] skyBytes = null;
        // the whole layer, or only its bottom row of 256 columns, 128 bytes: the same index masked
        int skyMask = DataLayer.SIZE - 1;
        int skyFill;
        if (skyFrom == SKY_NONE) {
            skyFill = 0;
        } else if (skyFrom == SKY_FROM_TOP || sky == null) {
            skyFill = 15;
        } else {
            skyFill = sky.get(0, 0, 0);
            if (!sky.isDefinitelyHomogenous()) {
                skyBytes = sky.getData();
                if (skyFrom != y) {
                    skyMask = DataLayer.LAYER_SIZE - 1;
                }
            }
        }
        int blockPair = blockFill | blockFill << 4;
        int skyPair = skyFill | skyFill << 4;
        for (int i = 0; i < DataLayer.SIZE; i++) {
            int b = blockBytes != null ? blockBytes[i] : blockPair;
            int s = skyBytes != null ? skyBytes[i & skyMask] : skyPair;
            out[at + 2 * i] = (byte) ((b & 15) << 4 | s & 15);
            out[at + 2 * i + 1] = (byte) ((b >> 4 & 15) << 4 | s >> 4 & 15);
        }
    }

    /** The block light of a packed block. */
    public static int block(int packed) {
        return packed >> 4 & 15;
    }

    /** The sky light of a packed block. */
    public static int sky(int packed) {
        return packed & 15;
    }
}
