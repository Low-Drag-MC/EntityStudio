package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * When a binding is there: inside one of the sections and at no other time. Outside them, what the sequence brings
 * itself (a spawned prefab, a camera, a light) is taken away and made again on the way back in; a role's body is let go,
 * its tracks put back what they put as at the end. A binding without this track is there the whole sequence; with it
 * and no sections, never.
 *
 * <p>Read by the player, not played as a track: it decides whether the binding's other tracks play at all.
 *
 * @implNote Unreal's Binding Lifetime track ({@code UMovieSceneBindingLifetimeTrack}): its sections are when the binding
 *     is active, the rest of the time it is deactivated (a spawnable despawned, a possessable unbound, its tracks
 *     unlinked and their state restored). Also what Unreal's older Spawn track does for a spawnable.
 */
public record LifetimeTrack(List<Section> sections) implements SequenceTrack {

    public static final SequenceTrackType<LifetimeTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:lifetime", LifetimeTrack.class, LifetimeTrack::write, LifetimeTrack::read));

    /** From {@code start} for {@code duration} seconds, the end not included. */
    public record Section(float start, float duration) {

        public Section {
            duration = Math.max(0f, duration);
        }

        public float end() {
            return start + duration;
        }
    }

    public LifetimeTrack {
        List<Section> sorted = new ArrayList<>(sections);
        sorted.sort(Comparator.comparingDouble(Section::start));
        sections = List.copyOf(sorted);
    }

    public static LifetimeTrack of(Section... sections) {
        return new LifetimeTrack(List.of(sections));
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    /** @param time a moment to look sections up at ({@code Sequence.within}) */
    public boolean isThereAt(float time) {
        for (Section section : sections) {
            if (section.start <= time && time < section.end()) {
                return true;
            }
        }
        return false;
    }

    /**
     * When the binding came in, being there at {@code time}: the start of the stretch of sections, one running into the
     * next, that {@code time} is in. {@code time} itself when it is in none.
     */
    public float cameAt(float time) {
        float from = time;
        boolean moved = true;
        while (moved) {
            moved = false;
            for (Section section : sections) {
                if (section.start < from && section.end() >= from) {
                    from = section.start;
                    moved = true;
                }
            }
        }
        return from;
    }

    /** The lifetime track of {@code binding}, or null for one there the whole sequence. */
    @Nullable
    public static LifetimeTrack of(@Nullable SequenceBinding binding) {
        if (binding != null) {
            for (SequenceTrack track : binding.tracks()) {
                if (track instanceof LifetimeTrack lifetime) {
                    return lifetime;
                }
            }
        }
        return null;
    }

    private static CompoundTag write(LifetimeTrack track) {
        ListTag sections = new ListTag();
        for (Section section : track.sections) {
            CompoundTag each = new CompoundTag();
            each.putFloat("start", section.start);
            each.putFloat("duration", section.duration);
            sections.add(each);
        }
        CompoundTag tag = new CompoundTag();
        tag.put("sections", sections);
        return tag;
    }

    private static LifetimeTrack read(CompoundTag tag) {
        List<Section> sections = new ArrayList<>();
        for (Tag each : tag.getList("sections", Tag.TAG_COMPOUND)) {
            CompoundTag section = (CompoundTag) each;
            sections.add(new Section(section.getFloat("start"), section.getFloat("duration")));
        }
        return new LifetimeTrack(sections);
    }
}
