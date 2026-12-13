package com.lowdragmc.entitystudio.client.render.light;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The level's light as a mesh lit where its vertices are reads it (doc 82): {@link LightBricks} against what vanilla's
 * {@code getLightValue} answers for a section, and {@link LightWindow#sample}, the CPU's copy of the shader's lookup.
 */
class LightVolumeTest {

    private static int index(int x, int y, int z) {
        return y << 8 | z << 4 | x;
    }

    private static byte[] brick(int y, @Nullable DataLayer block, @Nullable DataLayer sky, int skyFrom) {
        byte[] out = new byte[LightBricks.BYTES];
        LightBricks.pack(out, 0, y, block, sky, skyFrom);
        return out;
    }

    @Test
    void eachBlockIsItsBlockLightOverItsSkyLightInTheLayersOrder() {
        DataLayer block = new DataLayer();
        block.set(1, 2, 3, 12);
        block.set(2, 2, 3, 7);
        DataLayer sky = new DataLayer();
        sky.set(1, 2, 3, 5);
        sky.set(2, 2, 3, 9);
        byte[] out = brick(4, block, sky, 4);
        assertEquals(12 << 4 | 5, out[index(1, 2, 3)] & 0xFF);
        // the odd x, the other half of a DataLayer's byte
        assertEquals(7 << 4 | 9, out[index(2, 2, 3)] & 0xFF);
        assertEquals(0, out[index(0, 0, 0)] & 0xFF, "dark on both counts where nothing was set");
    }

    @Test
    void aSectionTheEngineStoresNothingForHasNoBlockLight() {
        DataLayer sky = new DataLayer(11);
        byte[] out = brick(0, null, sky, 0);
        for (int i = 0; i < LightBricks.BYTES; i++) {
            assertEquals(11, out[i] & 0xFF);
        }
    }

    @Test
    void aWholeLayerOfOneValueFillsTheBrick() {
        byte[] out = brick(0, new DataLayer(9), new DataLayer(4), 0);
        for (int i = 0; i < LightBricks.BYTES; i++) {
            assertEquals(9 << 4 | 4, out[i] & 0xFF);
        }
    }

    /**
     * Vanilla's {@code SkyLightSectionStorage.getLightValue}: where a section stores no sky light, the nearest above that
     * does is read at its bottom layer, the same column. So every height in a column is that one value.
     */
    @Test
    void skyLightBorrowedFromAboveIsThatSectionsBottomLayerColumnByColumn() {
        DataLayer above = new DataLayer(15);
        above.set(4, 0, 9, 7);
        above.set(4, 5, 9, 3); // above the bottom layer: never read
        byte[] out = brick(2, null, above, 5);
        for (int y = 0; y < 16; y++) {
            assertEquals(7, out[index(4, y, 9)] & 0xFF, "the column under the bottom layer's 7, at y " + y);
            assertEquals(15, out[index(5, y, 9)] & 0xFF, "and its neighbour's 15");
        }
    }

    @Test
    void openSkyIsFifteenAndADimensionWithoutOneIsDark() {
        assertEquals(15, brick(0, null, null, LightBricks.SKY_FROM_TOP)[index(3, 3, 3)] & 0xFF);
        assertEquals(0, brick(0, null, null, LightBricks.SKY_NONE)[index(3, 3, 3)] & 0xFF);
    }

    @Test
    void skyLightComesFromTheNearestStoredSectionAtOrAbove() {
        Map<Integer, DataLayer> stored = new HashMap<>();
        Source source = new Source(stored, true, 8);
        stored.put(5, new DataLayer(15));
        assertEquals(5, LightBricks.skyFrom(source, 0, 2, 0));
        assertEquals(5, LightBricks.skyFrom(source, 0, 5, 0));
        assertEquals(LightBricks.SKY_FROM_TOP, LightBricks.skyFrom(source, 0, 6, 0));
        assertEquals(LightBricks.SKY_NONE, LightBricks.skyFrom(new Source(stored, false, 8), 0, 2, 0));
    }

    // ---- sampling

    /** A window of one section at the origin, every block 0 block light and 15 sky light, unless set. */
    private static LightWindow window() {
        LightWindow window = new LightWindow();
        window.place(0, 0, 0, 1, 1);
        window.bricks = brick(0, null, null, LightBricks.SKY_FROM_TOP);
        window.pages[0] = 1;
        return window;
    }

    private static void set(LightWindow window, int x, int y, int z, int block, int sky) {
        window.bricks[index(x, y, z)] = (byte) (block << 4 | sky);
    }

    private static int packed(int block16, int sky16) {
        return block16 | sky16 << 16;
    }

    @Test
    void theMiddleOfAFaceIsTheLightOfTheBlockItFaces() {
        LightWindow window = window();
        set(window, 5, 5, 5, 14, 15);
        // the top face of block (5, 4, 5), at its centre: half a block up is the centre of the block above
        assertEquals(packed(14 * 16, 15 * 16), window.sample(5.5, 5.0, 5.5, 0, 1, 0, -1));
    }

    @Test
    void betweenTwoBlocksTheLightIsBlended() {
        LightWindow window = window();
        set(window, 5, 5, 5, 14, 15);
        // on the line between the faces of (5, 4, 5) and (6, 4, 5): the two blocks above weigh the same
        assertEquals(packed(7 * 16, 15 * 16), window.sample(6.0, 5.0, 5.5, 0, 1, 0, -1));
        // and a quarter of the way along, three to one
        assertEquals(packed(Math.round(14 * 0.75f * 16), 15 * 16), window.sample(5.75, 5.0, 5.5, 0, 1, 0, -1));
    }

    @Test
    void aSolidBlockBesideTakesNoPartRatherThanDarkenTheFace() {
        LightWindow window = window();
        set(window, 5, 5, 5, 14, 15);
        set(window, 6, 5, 5, 0, 0); // what a solid block stores
        assertEquals(packed(14 * 16, 15 * 16), window.sample(6.0, 5.0, 5.5, 0, 1, 0, -1));
    }

    @Test
    void enclosedOnEverySideIsDark() {
        LightWindow window = window();
        for (int x = 4; x <= 6; x++) {
            for (int y = 4; y <= 6; y++) {
                for (int z = 4; z <= 6; z++) {
                    set(window, x, y, z, 0, 0);
                }
            }
        }
        assertEquals(0, window.sample(5.5, 5.0, 5.5, 0, 1, 0, -1));
    }

    @Test
    void whereNoBlockAroundIsKeptTheOnePlacesLightIsUsed() {
        LightWindow window = window();
        int fallback = packed(3 * 16, 10 * 16);
        assertEquals(fallback, window.sample(40.5, 5.0, 5.5, 0, 1, 0, fallback), "outside the window");
        window.pages[0] = 0;
        assertEquals(fallback, window.sample(5.5, 5.0, 5.5, 0, 1, 0, fallback), "a section not read yet");
    }

    @Test
    void aWholeLevelLandsOnItsOwnTexel() {
        LightWindow window = window();
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    set(window, x, y, z, 9, 12);
                }
            }
        }
        // anywhere inside an even region: exactly the level, so the light map is read as vanilla reads it
        assertEquals(packed(9 * 16, 12 * 16), window.sample(7.3, 8.9, 2.2, 0.6f, 0, 0.8f, -1));
    }

    private record Source(Map<Integer, DataLayer> sky, boolean hasSkyLight, int topSection)
            implements LightBricks.Source {
        @Nullable
        @Override
        public DataLayer layer(LightLayer layer, int x, int y, int z) {
            return layer == LightLayer.SKY ? sky.get(y) : null;
        }
    }
}
