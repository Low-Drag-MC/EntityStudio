package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/** NBT round-trip for {@code .es_blendspace} assets (design doc 06 §5.7). */
class BlendSpaceCodecTest {
    private static final float EPS = 1e-6f;

    @Test
    void twoDimensionalRoundTrip() {
        BlendSpace space = new BlendSpace(
                "Locomotion",
                new BlendSpace.Axis(
                        "Speed",
                        0f,
                        600f,
                        6,
                        true,
                        false,
                        BlendSpace.Smoothing.of(0.25f, BlendSpace.SmoothingType.LINEAR)),
                new BlendSpace.Axis(
                        "Direction",
                        -180f,
                        180f,
                        8,
                        false,
                        true,
                        new BlendSpace.Smoothing(0.1f, BlendSpace.SmoothingType.SPRING_DAMPER, 0.6f, 90f)),
                List.of(
                        new BlendSpace.Sample("idle", 0f, 0f),
                        new BlendSpace.Sample("walk_fwd", 150f, 0f),
                        new BlendSpace.Sample("run_left", 600f, -90f)));

        BlendSpace back = BlendSpaceCodec.read(BlendSpaceCodec.write(space));

        assertEquals("Locomotion", back.name());
        assertTrue(back.isTwoDimensional());
        assertEquals("Speed", back.axisX().name());
        assertEquals(600f, back.axisX().max(), EPS);
        assertEquals(space.axisX().smoothing(), back.axisX().smoothing());
        assertNotNull(back.axisY());
        assertEquals(-180f, back.axisY().min(), EPS);
        assertEquals(6, back.axisX().gridDivisions());
        assertTrue(back.axisX().snapToGrid());
        assertEquals(8, back.axisY().gridDivisions());
        assertFalse(back.axisY().snapToGrid());
        assertFalse(back.axisX().wrapInput());
        assertTrue(back.axisY().wrapInput());
        assertEquals(
                space.axisY().smoothing(),
                back.axisY().smoothing(),
                "type, damping ratio and speed limit all come back");
        assertEquals(3, back.sampleCount());
        assertEquals("run_left", back.sample(2).clipName());
        assertEquals(600f, back.sample(2).x(), EPS);
        assertEquals(-90f, back.sample(2).y(), EPS);
    }

    /**
     * ⚠️ A file from before smoothing had a type stored the time constant of an exponential. Read as
     * Unreal's Smoothing Time it would be e times snappier; it is converted instead, so the blend
     * space that was saved responds exactly as it did.
     */
    @Test
    void anOldSmoothingIsReadAsTheExponentialItWas() {
        CompoundTag tag = BlendSpaceCodec.write(BlendSpace.empty("Old"));
        CompoundTag axis = tag.getCompound("axisX");
        axis.remove("smoothingType");
        axis.remove("dampingRatio");
        axis.remove("maxSpeed");
        axis.remove("wrapInput");
        axis.putFloat("smoothing", 0.15f);

        BlendSpace.Axis read = BlendSpaceCodec.read(tag).axisX();
        assertEquals(BlendSpace.SmoothingType.EXPONENTIAL, read.smoothing().type());
        assertEquals(0.15f * (float) Math.E, read.smoothing().time(), 1e-5f);
        assertFalse(read.wrapInput(), "nothing wrapped before there was a way to say so");

        axis.putFloat("smoothing", 0f);
        assertEquals(
                BlendSpace.Smoothing.NONE,
                BlendSpaceCodec.read(tag).axisX().smoothing(),
                "and no smoothing stays none");
    }

    /** A type this build does not know — a newer file — falls back to Unreal's default rather than failing. */
    @Test
    void anUnknownSmoothingTypeReadsAsTheDefault() {
        CompoundTag tag = BlendSpaceCodec.write(new BlendSpace(
                "Newer",
                new BlendSpace.Axis("Speed", 0f, 600f, BlendSpace.Smoothing.of(0.3f, BlendSpace.SmoothingType.CUBIC)),
                null,
                List.of()));
        tag.getCompound("axisX").putString("smoothingType", "SOMETHING_NEWER");
        BlendSpace.Smoothing read = BlendSpaceCodec.read(tag).axisX().smoothing();
        assertEquals(BlendSpace.SmoothingType.SPRING_DAMPER, read.type());
        assertEquals(0.3f, read.time(), EPS, "the time is still the time");
    }

    @Test
    void oneDimensionalKeepsMissingYAxis() {
        BlendSpace space = new BlendSpace(
                "Speed1D",
                new BlendSpace.Axis("Speed", 0f, 600f),
                null,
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
        BlendSpace.Axis axis = new BlendSpace.Axis("Speed", 0f, 600f, 4, true, false, BlendSpace.Smoothing.NONE);
        assertEquals(150f, axis.snap(160f), EPS);
        assertEquals(600f, axis.snap(9999f), EPS); // snapping still clamps
        assertEquals(0f, axis.snap(-5f), EPS);
        // with snapping off the value only clamps
        assertEquals(
                160f,
                new BlendSpace.Axis("Speed", 0f, 600f, 4, false, false, BlendSpace.Smoothing.NONE).snap(160f),
                EPS);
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
