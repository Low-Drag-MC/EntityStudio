package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** NBT round-trip for {@code .es_blendspace} assets (design doc 06 §5.7). */
class BlendSpaceCodecTest {
    private static final float EPS = 1e-6f;

    @Test
    void twoDimensionalRoundTrip() {
        BlendSpace space = new BlendSpace("Locomotion",
                new BlendSpace.Axis("Speed", 0f, 600f, 0.25f, 6, true),
                new BlendSpace.Axis("Direction", -180f, 180f, 0.1f, 8, false),
                List.of(new BlendSpace.Sample("idle", 0f, 0f),
                        new BlendSpace.Sample("walk_fwd", 150f, 0f),
                        new BlendSpace.Sample("run_left", 600f, -90f)));

        BlendSpace back = BlendSpaceCodec.read(BlendSpaceCodec.write(space));

        assertEquals("Locomotion", back.name());
        assertTrue(back.isTwoDimensional());
        assertEquals("Speed", back.axisX().name());
        assertEquals(600f, back.axisX().max(), EPS);
        assertEquals(0.25f, back.axisX().smoothing(), EPS);
        assertNotNull(back.axisY());
        assertEquals(-180f, back.axisY().min(), EPS);
        assertEquals(6, back.axisX().gridDivisions());
        assertTrue(back.axisX().snapToGrid());
        assertEquals(8, back.axisY().gridDivisions());
        assertFalse(back.axisY().snapToGrid());
        assertEquals(3, back.sampleCount());
        assertEquals("run_left", back.sample(2).clipName());
        assertEquals(600f, back.sample(2).x(), EPS);
        assertEquals(-90f, back.sample(2).y(), EPS);
    }

    @Test
    void oneDimensionalKeepsMissingYAxis() {
        BlendSpace space = new BlendSpace("Speed1D",
                new BlendSpace.Axis("Speed", 0f, 600f, 0f), null,
                List.of(new BlendSpace.Sample("walk", 150f, 0f)));

        BlendSpace back = BlendSpaceCodec.read(BlendSpaceCodec.write(space));

        // the dimension is derived from the absence of axisY, so there is no flag to desync
        assertNull(back.axisY());
        assertFalse(back.isTwoDimensional());
        assertEquals(1, back.sampleCount());
    }

    /**
     * The preview model left the asset for the editor's sidecar. The codec writes no trace of it,
     * and a file from before — which carries one — still opens; the editor reads that key once for
     * migration ({@code PreviewSubjects.legacySourceOf}), not this codec.
     */
    @Test
    void thePreviewModelIsNoLongerPartOfTheAssetAndAnOldFileStillOpens() {
        CompoundTag written = BlendSpaceCodec.write(BlendSpace.empty("Fresh"));
        assertFalse(written.contains("previewSource"), "nothing editor-only is written");

        CompoundTag old = BlendSpaceCodec.write(BlendSpace.empty("Old"));
        old.putString("previewSource", "models/amy.es_source");
        BlendSpace back = BlendSpaceCodec.read(old);
        assertEquals("Old", back.name());
        assertFalse(BlendSpaceCodec.write(back).contains("previewSource"), "and it is not carried forward");
    }

    @Test
    void gridSettingsDefaultForAssetsWrittenBeforeThemExisted() {
        CompoundTag tag = BlendSpaceCodec.write(BlendSpace.empty("Old"));
        tag.getCompound("axisX").remove("gridDivisions");
        tag.getCompound("axisX").remove("snapToGrid");

        BlendSpace.Axis axis = BlendSpaceCodec.read(tag).axisX();
        assertEquals(4, axis.gridDivisions());
        assertTrue(axis.snapToGrid());
    }

    @Test
    void snapLandsOnGridLines() {
        BlendSpace.Axis axis = new BlendSpace.Axis("Speed", 0f, 600f, 0f, 4, true);
        assertEquals(150f, axis.snap(160f), EPS);
        assertEquals(600f, axis.snap(9999f), EPS);      // snapping still clamps
        assertEquals(0f, axis.snap(-5f), EPS);
        // with snapping off the value only clamps
        assertEquals(160f, new BlendSpace.Axis("Speed", 0f, 600f, 0f, 4, false).snap(160f), EPS);
    }

    @Test
    void emptySpaceSurvivesAndCorruptRangeIsRepaired() {
        BlendSpace back = BlendSpaceCodec.read(BlendSpaceCodec.write(BlendSpace.empty("Fresh")));
        assertEquals("Fresh", back.name());
        assertEquals(0, back.sampleCount());

        // a hand-edited or half-written asset must still open rather than throw out of Axis
        CompoundTag broken = BlendSpaceCodec.write(BlendSpace.empty("Broken"));
        broken.getCompound("axisX").putFloat("max", -5f);
        BlendSpace repaired = BlendSpaceCodec.read(broken);
        assertTrue(repaired.axisX().max() > repaired.axisX().min());
    }
}
