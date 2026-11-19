package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.joml.Vector3f;

/**
 * Photon effects on a binding, laid out along the sequence: sparks where a blade lands, a trail for the length of a
 * swing, an aura that is there while a shot is. Each is a section — which effect, where on the body, moved, turned and
 * scaled how — and what is seen and nothing more, so every client near plays it for itself.
 *
 * <p>A section with a length is there for its length: begun when the sequence comes into it, however it comes — played
 * or dragged to — and ended when it leaves, so a sequence held in the middle of one shows it. A section with no length
 * is a burst: begun as the sequence plays through its moment, and left to live out its own time.
 *
 * @implNote The two effect notifies of a montage as sections of a track: {@code PlayPhotonFxNotify} (Unreal's
 *     {@code AnimNotify_PlayNiagaraEffect}) for a burst, {@code TimedPhotonFxNotify}
 *     ({@code AnimNotifyState_TimedNiagaraEffect}) for one with a length; and Unreal's own way of laying a Niagara
 *     system along a Level Sequence, its life-cycle track.
 */
public record FxTrack(List<Section> sections) implements SequenceTrack {

    /**
     * @param start        seconds into the sequence
     * @param duration     seconds it is there for; 0 for a burst left to live out its own time
     * @param fx           the Photon effect, {@code namespace:path}
     * @param at           an object of the body (a name or a path of names) or a bone of it; empty for the body itself
     * @param offset       from there, in blocks
     * @param rotation     Euler degrees, XYZ
     * @param scale        how large
     * @param attached     follows the body once begun, rather than staying where it began
     * @param playRate     how fast the effect runs: 1 as made
     * @param destroyAtEnd at the end of its length, taken away at once rather than left to fade out
     * @param drives       what the section does to the effect's own properties over its length: a size that grows, a
     *                     colour that fades. As a client keeps them ({@code FxDrive.saveAll}) and carried untouched by
     *                     a server, which has no effects to know them by; nothing on a burst, which has no length
     */
    public record Section(
            float start,
            float duration,
            String fx,
            String at,
            Vector3f offset,
            Vector3f rotation,
            Vector3f scale,
            boolean attached,
            float playRate,
            boolean destroyAtEnd,
            ListTag drives) {

        public Section {
            duration = Math.max(0f, duration);
            offset = new Vector3f(offset);
            rotation = new Vector3f(rotation);
            scale = new Vector3f(scale);
            drives = drives.copy();
        }

        /** A burst of {@code fx} at {@code time}. */
        public static Section burst(float time, String fx) {
            return new Section(
                    time, 0f, fx, "", new Vector3f(), new Vector3f(), new Vector3f(1f), true, 1f, false, new ListTag());
        }

        /** {@code fx} from {@code start} for {@code duration} seconds. */
        public static Section of(float start, float duration, String fx) {
            return new Section(
                    start,
                    duration,
                    fx,
                    "",
                    new Vector3f(),
                    new Vector3f(),
                    new Vector3f(1f),
                    true,
                    1f,
                    false,
                    new ListTag());
        }

        /** How far through its length {@code time} is, from 0 to 1. */
        public float progressAt(float time) {
            return duration <= 0f ? 0f : Math.max(0f, Math.min(1f, (time - start) / duration));
        }

        /**
         * What the section does to the effect's own properties over its length, as a client keeps them:
         * {@code FxDrive.saveAll}.
         */
        public Section drives(ListTag drives) {
            return new Section(
                    start, duration, fx, at, offset, rotation, scale, attached, playRate, destroyAtEnd, drives);
        }

        public boolean isBurst() {
            return duration <= 0f;
        }

        /** Whether a section with a length is there at {@code time}. */
        public boolean covers(float time) {
            return duration > 0f && start <= time && time < start + duration;
        }

        /** At an object, or a bone, of the body. */
        public Section at(String at) {
            return new Section(
                    start, duration, fx, at, offset, rotation, scale, attached, playRate, destroyAtEnd, drives);
        }

        public Section offset(float x, float y, float z) {
            return new Section(
                    start,
                    duration,
                    fx,
                    at,
                    new Vector3f(x, y, z),
                    rotation,
                    scale,
                    attached,
                    playRate,
                    destroyAtEnd,
                    drives);
        }

        /** Euler degrees, XYZ. */
        public Section rotation(float x, float y, float z) {
            return new Section(
                    start,
                    duration,
                    fx,
                    at,
                    offset,
                    new Vector3f(x, y, z),
                    scale,
                    attached,
                    playRate,
                    destroyAtEnd,
                    drives);
        }

        public Section scale(float scale) {
            return new Section(
                    start,
                    duration,
                    fx,
                    at,
                    offset,
                    rotation,
                    new Vector3f(scale),
                    attached,
                    playRate,
                    destroyAtEnd,
                    drives);
        }

        /** Left where it began rather than following the body. */
        public Section detached() {
            return new Section(start, duration, fx, at, offset, rotation, scale, false, playRate, destroyAtEnd, drives);
        }

        public Section playRate(float playRate) {
            return new Section(
                    start, duration, fx, at, offset, rotation, scale, attached, playRate, destroyAtEnd, drives);
        }

        /** Taken away at once at the end of its length, rather than left to fade out. */
        public Section destroyedAtEnd() {
            return new Section(start, duration, fx, at, offset, rotation, scale, attached, playRate, true, drives);
        }
    }

    /** Played by a client alone: what plays it is set from the client's setup. */
    public static final SequenceTrackType<FxTrack> TYPE =
            SequenceTrackTypes.register(new SequenceTrackType<>("es:fx", FxTrack.class, FxTrack::write, FxTrack::read));

    public FxTrack {
        List<Section> sorted = new ArrayList<>(sections);
        sorted.sort(Comparator.comparingDouble(Section::start));
        sections = List.copyOf(sorted);
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    private static CompoundTag write(FxTrack track) {
        CompoundTag tag = new CompoundTag();
        ListTag sections = new ListTag();
        for (Section section : track.sections) {
            CompoundTag each = new CompoundTag();
            each.putFloat("start", section.start);
            if (section.duration > 0f) {
                each.putFloat("duration", section.duration);
            }
            each.putString("fx", section.fx);
            if (!section.at.isEmpty()) {
                each.putString("at", section.at);
            }
            putVector(each, "offset", section.offset, 0f);
            putVector(each, "rotation", section.rotation, 0f);
            putVector(each, "scale", section.scale, 1f);
            if (!section.attached) {
                each.putBoolean("detached", true);
            }
            if (section.playRate != 1f) {
                each.putFloat("playRate", section.playRate);
            }
            if (section.destroyAtEnd) {
                each.putBoolean("destroyAtEnd", true);
            }
            if (!section.drives.isEmpty()) {
                each.put("drives", section.drives.copy());
            }
            sections.add(each);
        }
        tag.put("sections", sections);
        return tag;
    }

    private static void putVector(CompoundTag tag, String key, Vector3f value, float unset) {
        if (value.x != unset || value.y != unset || value.z != unset) {
            ListTag list = new ListTag();
            list.add(net.minecraft.nbt.FloatTag.valueOf(value.x));
            list.add(net.minecraft.nbt.FloatTag.valueOf(value.y));
            list.add(net.minecraft.nbt.FloatTag.valueOf(value.z));
            tag.put(key, list);
        }
    }

    private static Vector3f getVector(CompoundTag tag, String key, float unset) {
        ListTag list = tag.getList(key, Tag.TAG_FLOAT);
        return list.size() == 3
                ? new Vector3f(list.getFloat(0), list.getFloat(1), list.getFloat(2))
                : new Vector3f(unset);
    }

    private static FxTrack read(CompoundTag tag) {
        List<Section> sections = new ArrayList<>();
        ListTag list = tag.getList("sections", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag each = list.getCompound(i);
            sections.add(new Section(
                    each.getFloat("start"),
                    each.getFloat("duration"),
                    each.getString("fx"),
                    each.getString("at"),
                    getVector(each, "offset", 0f),
                    getVector(each, "rotation", 0f),
                    getVector(each, "scale", 1f),
                    !each.getBoolean("detached"),
                    each.contains("playRate") ? each.getFloat("playRate") : 1f,
                    each.getBoolean("destroyAtEnd"),
                    each.getList("drives", Tag.TAG_COMPOUND)));
        }
        return new FxTrack(sections);
    }
}
