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

/**
 * Effects and sounds at moments of the sequence: sparks where a blade lands, the blow's thud, a sting of music as the
 * shot changes. What is seen and heard and nothing more — nothing a server knows of — so every client near plays
 * them for itself, as the sequence plays through each one's moment; a seek over one starts nothing.
 *
 * <p>On a binding, a cue is played at what the binding stands for: an effect hung from one of its objects or bones, a
 * sound from where it is. On the sequence itself only a sound can be keyed, and it is heard by the viewers alone, from
 * no direction: music, a narrator.
 *
 * @implNote Unreal's audio track, and the effects it spawns from a Niagara component's life-cycle track; as moments
 *     rather than sections, as the notifies of a montage here are.
 */
public record CueTrack(List<Cue> cues) implements SequenceTrack {

    public enum Kind {
        /** A Photon FX, {@code namespace:path}. */
        FX,
        /** A sound event, {@code namespace:path}. */
        SOUND
    }

    /**
     * @param time     seconds into the sequence
     * @param what     the effect or the sound, {@code namespace:path}
     * @param at       an object of the target (a name or a path of names) or, for an effect, a bone of its body;
     *                 empty for the target itself
     * @param attached follows the target once begun, rather than staying where it began
     * @param scale    an effect's size; a sound's volume
     * @param pitch    a sound's pitch; not read for an effect
     */
    public record Cue(float time, Kind kind, String what, String at, boolean attached, float scale, float pitch) {

        public static Cue fx(float time, String fx) {
            return new Cue(time, Kind.FX, fx, "", true, 1f, 1f);
        }

        public static Cue sound(float time, String sound) {
            return new Cue(time, Kind.SOUND, sound, "", true, 1f, 1f);
        }

        /** At an object, or for an effect a bone, of the target. */
        public Cue at(String at) {
            return new Cue(time, kind, what, at, attached, scale, pitch);
        }

        /** Left where it began rather than following the target. */
        public Cue detached() {
            return new Cue(time, kind, what, at, false, scale, pitch);
        }

        /** An effect's size, a sound's volume. */
        public Cue scale(float scale) {
            return new Cue(time, kind, what, at, attached, scale, pitch);
        }

        public Cue pitch(float pitch) {
            return new Cue(time, kind, what, at, attached, scale, pitch);
        }
    }

    /** Played by a client alone: what plays it is set from the client's setup. */
    public static final SequenceTrackType<CueTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:cue", CueTrack.class, CueTrack::write, CueTrack::read));

    public CueTrack {
        List<Cue> sorted = new ArrayList<>(cues);
        sorted.sort(Comparator.comparingDouble(Cue::time));
        cues = List.copyOf(sorted);
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    private static CompoundTag write(CueTrack track) {
        CompoundTag tag = new CompoundTag();
        ListTag cues = new ListTag();
        for (Cue cue : track.cues) {
            CompoundTag each = new CompoundTag();
            each.putFloat("time", cue.time);
            each.putString("kind", cue.kind.name());
            each.putString("what", cue.what);
            if (!cue.at.isEmpty()) {
                each.putString("at", cue.at);
            }
            if (!cue.attached) {
                each.putBoolean("detached", true);
            }
            if (cue.scale != 1f) {
                each.putFloat("scale", cue.scale);
            }
            if (cue.pitch != 1f) {
                each.putFloat("pitch", cue.pitch);
            }
            cues.add(each);
        }
        tag.put("cues", cues);
        return tag;
    }

    private static CueTrack read(CompoundTag tag) {
        List<Cue> cues = new ArrayList<>();
        ListTag list = tag.getList("cues", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag each = list.getCompound(i);
            cues.add(new Cue(
                    each.getFloat("time"),
                    "SOUND".equals(each.getString("kind")) ? Kind.SOUND : Kind.FX,
                    each.getString("what"),
                    each.getString("at"),
                    !each.getBoolean("detached"),
                    each.contains("scale") ? each.getFloat("scale") : 1f,
                    each.contains("pitch") ? each.getFloat("pitch") : 1f));
        }
        return new CueTrack(cues);
    }
}
