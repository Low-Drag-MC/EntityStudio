package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.runtime.camera.CameraShake;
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
 * Camera shakes at moments of the sequence. A shake is timed by the sequence, so one held in the middle of it holds the
 * view where the shake has it.
 *
 * <p>Whose it is, is where it is put. Under a camera (a binding that is cut to) it is that camera's: seen by as much
 * as the view is that camera's ({@link CameraCutTrack#shareOf}) — all of it through a shot of the camera, part of it
 * while the view blends to or from it, none of it through another. Among the sequence's own tracks it is laid over
 * whatever the viewers are looking through, the game's own camera included: what a sequence with no shot shakes.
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
     * @param scale    how hard, on top of the shake's own amplitudes
     */
    public record Section(float start, float duration, CameraShake shake, float scale) {

        /** How long it goes on for: its own length, or the shake's. */
        public float length() {
            return duration > 0f ? duration : Math.max(0f, shake.duration());
        }
    }

    /** Played by a client alone: what plays it is set from the client's setup. */
    public static final SequenceTrackType<ShakeTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:camera_shake", ShakeTrack.class, ShakeTrack::write, ShakeTrack::read));

    public ShakeTrack {
        sections = List.copyOf(sections);
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    /** Adds where the shakes have the view at {@code time} to {@code dest}. */
    public void sample(float time, ViewOffset dest) {
        sample(time, 1f, dest);
    }

    /**
     * Adds where the shakes have the view at {@code time} to {@code dest}, by {@code share} of their strength: how
     * much of the view is the camera's they are under.
     */
    public void sample(float time, float share, ViewOffset dest) {
        if (share <= 0f) {
            return;
        }
        for (Section section : sections) {
            float into = time - section.start;
            float length = section.length();
            if (into < 0f || into > length) {
                continue;
            }
            CameraShake shake = section.shake;
            if (section.duration > 0f && section.duration != shake.duration()) {
                // the section's length is the shake's: its blend out is at the section's end
                shake = new CameraShake(
                        section.duration,
                        shake.blendIn(),
                        shake.blendOut(),
                        shake.frequency(),
                        shake.pattern(),
                        shake.right(),
                        shake.up(),
                        shake.forward(),
                        shake.pitch(),
                        shake.yaw(),
                        shake.roll(),
                        shake.fov());
            }
            shake.sample(into, section.scale * share, dest);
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
            each.putFloat("scale", section.scale);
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
                    each.contains("scale") ? each.getFloat("scale") : 1f));
        }
        return new ShakeTrack(sections);
    }

    /** Shakes written out in code. */
    public static final class Builder {

        private final List<Section> sections = new ArrayList<>();

        /** {@code shake}, as long as it is, from {@code time}. */
        public Builder shake(float time, CameraShake shake) {
            return shake(time, shake, 1f);
        }

        public Builder shake(float time, CameraShake shake, float scale) {
            sections.add(new Section(time, 0f, shake, scale));
            return this;
        }

        /** {@code shake} held for {@code duration} seconds from {@code time}, whatever its own length. */
        public Builder shake(float time, float duration, CameraShake shake, float scale) {
            sections.add(new Section(time, duration, shake, scale));
            return this;
        }

        public ShakeTrack build() {
            return new ShakeTrack(sections);
        }
    }
}
