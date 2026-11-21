package com.lowdragmc.entitystudio.runtime.sequence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.camera.CameraShake;
import com.lowdragmc.entitystudio.runtime.camera.ShakeValue;
import com.lowdragmc.entitystudio.runtime.camera.ViewOffset;
import com.lowdragmc.entitystudio.runtime.sequence.track.ShakeTrack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A shake section's scale over the section, and what each section of a playing picks by. Photon's functions cannot be
 * made without a game, so a stand-in works them out: a line from one number to another, or a range picked by chance.
 */
class ShakeTrackTest {

    @BeforeEach
    void workedOut() {
        ShakeValue.install((function, progress, chance) -> function.contains("from")
                ? function.getFloat("from") + (function.getFloat("to") - function.getFloat("from")) * progress
                : function.getFloat("low") + (function.getFloat("high") - function.getFloat("low")) * chance);
    }

    @AfterEach
    void nobodyToAsk() {
        ShakeValue.install(null);
    }

    private static ShakeValue line(float from, float to) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("from", from);
        tag.putFloat("to", to);
        return ShakeValue.function(tag);
    }

    private static ShakeValue range(float low, float high) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("low", low);
        tag.putFloat("high", high);
        return ShakeValue.function(tag);
    }

    /** One swing a second, a block sideways, with no length of its own: a section gives it one. */
    private static final CameraShake SWING = CameraShake.builder()
            .duration(0f)
            .blend(0f, 0f)
            .frequency(1f)
            .pattern(CameraShake.Pattern.WAVE)
            .position(1f, 0f, 0f)
            .build();

    private static float sideways(ShakeTrack track, float time, int seed) {
        ViewOffset offset = new ViewOffset();
        track.sample(time, 1f, seed, offset);
        return offset.position.x;
    }

    @Test
    void aSectionsScaleIsDrawnOverTheSection() {
        ShakeTrack track =
                new ShakeTrack.Builder().shake(1f, 2f, SWING, line(0f, 1f)).build();
        // a quarter of a second into each swing the wave is at its top
        assertEquals(0.125f, sideways(track, 1.25f, 0), 1e-4f, "an eighth of the way through the section");
        assertEquals(0.625f, sideways(track, 2.25f, 0), 1e-4f);
        assertEquals(0f, sideways(track, 0.75f, 0), "nothing before the section");
    }

    @Test
    void aScaleDrawnIsSavedWithItsSectionAndAPlainOneAsItAlwaysWas() {
        ShakeTrack track = new ShakeTrack.Builder()
                .shake(1f, 2f, SWING, line(0f, 1f))
                .shake(4f, 1f, SWING, 0.5f)
                .build();
        CompoundTag saved = ShakeTrack.TYPE.write(track);
        assertEquals(track, ShakeTrack.TYPE.read(saved));
        CompoundTag plain = saved.getList("sections", Tag.TAG_COMPOUND).getCompound(1);
        assertTrue(plain.contains("scale", Tag.TAG_FLOAT), "a number, as files have it already");
        plain.remove("scale");
        assertEquals(
                ShakeValue.of(1f),
                ShakeTrack.TYPE.read(saved).sections().get(1).scale(),
                "and a file with none is as hard as authored");
    }

    /** Two sections with the same range each pick their own; and the next playing of the sequence picks again. */
    @Test
    void eachSectionOfEachPlayingPicksItsRandomRangesForItself() {
        ShakeTrack track = new ShakeTrack.Builder()
                .shake(0f, 2f, SWING, range(1f, 3f))
                .shake(4f, 2f, SWING, range(1f, 3f))
                .build();
        float first = sideways(track, 0.25f, 7);
        assertTrue(first >= 1f && first <= 3f, "within the range: " + first);
        assertEquals(first, sideways(track, 1.25f, 7), 1e-4f, "the same all through the section");
        assertNotEquals(first, sideways(track, 4.25f, 7), "⭐ the other section picks for itself");
        assertNotEquals(first, sideways(track, 0.25f, 8), "⭐ and the next playing picks again");
    }
}
