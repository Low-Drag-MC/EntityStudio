package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * Has a binding follow another for stretches of the sequence: inside a section, what its transform track keys is
 * measured from the other binding (or an object on it) as that stands at the moment, instead of from where the
 * sequence is laid out. A camera keyed a little behind and above a character is then behind and above them wherever
 * they go. With no transform keys it sits on what it follows.
 *
 * <p>It moves nothing itself: the transform track does, asking {@link TrackContext#frameAt} what its keys are measured
 * from. A binding that follows is played after what it follows ({@code SequencePlayer.begin}).
 *
 * @implNote Unreal's {@code UMovieScene3DAttachTrack}: sections naming a binding and a socket, during which the
 *     object's transform keys are relative to it, with no blending between sections. Two deviations. Unreal attaches
 *     for real and so inherits rotation always; {@link Section#followRotation} off follows the place only, the keys
 *     staying along the sequence's own axes (Unreal's Translation constraint, Cinemachine's World Space binding). And
 *     there are no attach / detach rules: outside a section the same keys are measured from the sequence's origin
 *     again (Unreal's default, {@code KeepRelative}), and nothing stays attached once a section is left.
 */
public record AttachTrack(List<Section> sections) implements SequenceTrack {

    public static final SequenceTrackType<AttachTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:attach", AttachTrack.class, AttachTrack::write, AttachTrack::read)
                    .playedBy(AttachTrack::start));

    /**
     * @param start          seconds
     * @param duration       seconds
     * @param target         the binding followed
     * @param object         the object on it followed, a name or a path of names; empty for the body itself (an
     *                       entity's feet, a prefab's own place)
     * @param followRotation whether it turns with what it follows; off, only its place is followed
     */
    public record Section(float start, float duration, UUID target, String object, boolean followRotation) {

        public Section {
            object = object == null ? "" : object;
        }

        public static Section of(float start, float duration, String target) {
            return new Section(start, duration, SequenceBinding.idOf(target), "", true);
        }

        public Section on(String object) {
            return new Section(start, duration, target, object, followRotation);
        }

        public Section placeOnly() {
            return new Section(start, duration, target, object, false);
        }

        public float end() {
            return start + duration;
        }
    }

    public AttachTrack {
        List<Section> sorted = new ArrayList<>(sections);
        sorted.sort(Comparator.comparingDouble(Section::start));
        sections = List.copyOf(sorted);
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    /** The section the sequence is inside at {@code time}: the later of two that overlap. Null between sections. */
    @Nullable
    public Section sectionAt(float time) {
        Section found = null;
        for (Section section : sections) {
            if (section.start <= time && time < section.end()) {
                found = section;
            }
        }
        return found;
    }

    /** The attach track of {@code binding}, or null. */
    @Nullable
    public static AttachTrack of(@Nullable SequenceBinding binding) {
        if (binding != null) {
            for (SequenceTrack track : binding.tracks()) {
                if (track instanceof AttachTrack attach) {
                    return attach;
                }
            }
        }
        return null;
    }

    /** The section naming something {@code binding} could follow at {@code time}, circles aside. */
    @Nullable
    private static Section linkAt(Sequence sequence, SequenceBinding binding, float time) {
        AttachTrack attach = of(binding);
        Section section = attach == null ? null : attach.sectionAt(sequence.within(time));
        SequenceBinding followed = section == null ? null : sequence.binding(section.target());
        return followed == null
                        || followed.disabled()
                        || followed.id().equals(binding.id())
                        || followed.isLocal() && !binding.isLocal()
                ? null
                : section;
    }

    /**
     * The section that has {@code binding} follow another at {@code time}. Null between sections, and inside one that
     * can have it follow nothing:
     *
     * <ul>
     *   <li>one naming the binding itself, or a binding the sequence has not got or has disabled (asked of a sequence
     *       as an editor holds it; as it is played, a disabled binding is not in it);
     *   <li>a body the server moves named to follow what each client makes for itself (a camera, a light): the server
     *       has nothing there to measure from;
     *   <li>one of a circle, two bindings following each other at the same moment: each would be put from where the
     *       other was last, further off every tick. None of a circle follows while it is one.
     * </ul>
     *
     * @implNote Unreal refuses an attachment that would close a loop when it is made; here a circle depends on the
     *     time (two bindings may follow each other in turn), so it is told as it is played.
     */
    @Nullable
    public static Section followedAt(Sequence sequence, SequenceBinding binding, float time) {
        Section section = linkAt(sequence, binding, time);
        Section next = section;
        // round the chain from what it follows: back at the binding is a circle
        for (int steps = 0; next != null && steps < sequence.bindings().size(); steps++) {
            SequenceBinding at = sequence.binding(next.target());
            if (at == null) {
                break;
            }
            if (at.id().equals(binding.id())) {
                return null;
            }
            next = linkAt(sequence, at, time);
        }
        return section;
    }

    /** A binding with no transform track still follows: placed on what it follows, as a transform with no keys. */
    @Nullable
    private static TrackRuntime start(AttachTrack track, TrackContext context) {
        SequenceBinding binding = context.binding();
        if (binding == null || track.sections.isEmpty()) {
            return null;
        }
        for (SequenceTrack other : binding.tracks()) {
            if (other instanceof TransformTrack) {
                return null;
            }
        }
        return TransformTrack.unkeyed(context);
    }

    private static CompoundTag write(AttachTrack track) {
        CompoundTag tag = new CompoundTag();
        ListTag sections = new ListTag();
        for (Section section : track.sections) {
            CompoundTag each = new CompoundTag();
            each.putFloat("start", section.start);
            each.putFloat("duration", section.duration);
            each.putUUID("target", section.target);
            if (!section.object.isEmpty()) {
                each.putString("object", section.object);
            }
            if (!section.followRotation) {
                each.putBoolean("placeOnly", true);
            }
            sections.add(each);
        }
        tag.put("sections", sections);
        return tag;
    }

    private static AttachTrack read(CompoundTag tag) {
        List<Section> sections = new ArrayList<>();
        ListTag list = tag.getList("sections", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag each = list.getCompound(i);
            sections.add(new Section(
                    each.getFloat("start"),
                    each.getFloat("duration"),
                    each.hasUUID("target") ? each.getUUID("target") : new UUID(0L, 0L),
                    each.getString("object"),
                    !each.getBoolean("placeOnly")));
        }
        return new AttachTrack(sections);
    }
}
