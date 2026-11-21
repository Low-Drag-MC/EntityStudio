package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.runtime.camera.CameraShake;
import com.lowdragmc.entitystudio.runtime.camera.ShakeValue;
import com.lowdragmc.entitystudio.runtime.camera.ViewOffset;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Camera shakes at moments of the sequence. Timed by the sequence, so a held sequence holds the view where the shake
 * has it.
 *
 * <p>Where it is put decides whose it is. Under a camera (a binding that is cut to) it is that camera's, seen by as
 * much as the view is that camera's ({@link CameraCutTrack#shareOf}). Among the sequence's own tracks it is laid over
 * whatever the viewers look through, the game's camera included: that is how a sequence with no shot shakes.
 *
 * <p>Played by a client and only for a viewer.
 *
 * @implNote Unreal's camera shake track ({@code UMovieSceneCameraShakeTrack}), which is added to a binding with a
 *     camera component and shakes that camera.
 */
public record ShakeTrack(List<Section> sections) implements SequenceTrack {

    /**
     * @param start    seconds into the sequence
     * @param duration seconds; 0 or less for the shake's own
     * @param scale    multiplies the shake's own amplitudes, over the section's length
     */
    public record Section(float start, float duration, CameraShake shake, ShakeValue scale) {

        public float length() {
            return duration > 0f ? duration : Math.max(0f, shake.duration());
        }
    }

    /** A section's scale among the values a seed picks for, after the shake's own ({@link CameraShake#chance}). */
    private static final int SCALE = 8;

    /** Played by a client alone, so its runtime is set from the client's setup. */
    public static final SequenceTrackType<ShakeTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:camera_shake", ShakeTrack.class, ShakeTrack::write, ShakeTrack::read));

    public ShakeTrack {
        sections = List.copyOf(sections);
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    public void sample(float time, ViewOffset dest) {
        sample(time, 1f, 0, dest);
    }

    /**
     * Adds the shakes' offset at {@code time} to {@code dest}.
     *
     * @param share how much of the view is the camera's they are under, 0..1; scales their strength
     * @param seed  tells one playing of the sequence from another: what random ranges are picked by, each section
     *              for itself
     */
    public void sample(float time, float share, int seed, ViewOffset dest) {
        if (share <= 0f) {
            return;
        }
        for (int i = 0; i < sections.size(); i++) {
            Section section = sections.get(i);
            float into = time - section.start;
            float length = section.length();
            if (into < 0f || into > length) {
                continue;
            }
            // the section's length replaces the shake's, so its blend out lands at the section's end
            CameraShake shake = section.duration > 0f ? section.shake.lasting(section.duration) : section.shake;
            int own = seed * 31 + i;
            float scale = section.scale.isConstant()
                    ? section.scale.constant()
                    : section.scale.at(length > 0f ? Math.min(1f, into / length) : 0f, CameraShake.chance(own, SCALE));
            shake.sample(into, scale * share, own, dest);
        }
    }

    private static CompoundTag write(ShakeTrack track) {
        CompoundTag tag = new CompoundTag();
        ListTag sections = new ListTag();
        for (Section section : track.sections) {
            CompoundTag each = new CompoundTag();
            each.putFloat("start", section.start);
            if (section.duration > 0f) {
                each.putFloat("duration", section.duration);
            }
            each.put("shake", section.shake.write());
            section.scale.write(each, "scale");
            sections.add(each);
        }
        tag.put("sections", sections);
        return tag;
    }

    private static ShakeTrack read(CompoundTag tag) {
        List<Section> sections = new ArrayList<>();
        ListTag list = tag.getList("sections", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag each = list.getCompound(i);
            sections.add(new Section(
                    each.getFloat("start"),
                    each.getFloat("duration"),
                    CameraShake.read(each.getCompound("shake")),
                    each.contains("scale") ? ShakeValue.read(each, "scale") : ShakeValue.of(1f)));
        }
        return new ShakeTrack(sections);
    }

    public static final class Builder {

        private final List<Section> sections = new ArrayList<>();

        public Builder shake(float time, CameraShake shake) {
            return shake(time, shake, 1f);
        }

        public Builder shake(float time, CameraShake shake, float scale) {
            return shake(time, 0f, shake, ShakeValue.of(scale));
        }

        public Builder shake(float time, float duration, CameraShake shake, float scale) {
            return shake(time, duration, shake, ShakeValue.of(scale));
        }

        /** With a scale over the section's length. */
        public Builder shake(float time, float duration, CameraShake shake, ShakeValue scale) {
            sections.add(new Section(time, duration, shake, scale));
            return this;
        }

        public ShakeTrack build() {
            return new ShakeTrack(sections);
        }
    }
}
