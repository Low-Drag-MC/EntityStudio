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
 * Sounds at moments of the sequence: the blow's thud, a sting of music as the shot changes. What is heard and nothing
 * more, so every client near plays them for itself, as the sequence plays through each one's moment; a seek over one
 * starts nothing.
 *
 * <p>On a binding, a sound comes from where the binding's body is. On the sequence itself it is heard by the viewers
 * alone, from no direction: music, a narrator.
 *
 * @implNote Unreal's audio track, as moments rather than sections: a sound here is as long as it is.
 */
public record SoundTrack(List<Key> keys) implements SequenceTrack {

    /**
     * @param time     seconds into the sequence
     * @param sound    the sound event, {@code namespace:path}
     * @param at       an object of the body it comes from (a name or a path of names); empty for the body itself
     * @param attached follows the body while it plays, rather than staying where it began
     */
    public record Key(float time, String sound, String at, boolean attached, float volume, float pitch) {

        public static Key of(float time, String sound) {
            return new Key(time, sound, "", true, 1f, 1f);
        }

        public Key at(String at) {
            return new Key(time, sound, at, attached, volume, pitch);
        }

        /** Left where it began rather than following the body. */
        public Key detached() {
            return new Key(time, sound, at, false, volume, pitch);
        }

        public Key volume(float volume) {
            return new Key(time, sound, at, attached, volume, pitch);
        }

        public Key pitch(float pitch) {
            return new Key(time, sound, at, attached, volume, pitch);
        }
    }

    /** Played by a client alone: what plays it is set from the client's setup. */
    public static final SequenceTrackType<SoundTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:sound", SoundTrack.class, SoundTrack::write, SoundTrack::read));

    public SoundTrack {
        List<Key> sorted = new ArrayList<>(keys);
        sorted.sort(Comparator.comparingDouble(Key::time));
        keys = List.copyOf(sorted);
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    private static CompoundTag write(SoundTrack track) {
        CompoundTag tag = new CompoundTag();
        ListTag keys = new ListTag();
        for (Key key : track.keys) {
            CompoundTag each = new CompoundTag();
            each.putFloat("time", key.time);
            each.putString("sound", key.sound);
            if (!key.at.isEmpty()) {
                each.putString("at", key.at);
            }
            if (!key.attached) {
                each.putBoolean("detached", true);
            }
            if (key.volume != 1f) {
                each.putFloat("volume", key.volume);
            }
            if (key.pitch != 1f) {
                each.putFloat("pitch", key.pitch);
            }
            keys.add(each);
        }
        tag.put("keys", keys);
        return tag;
    }

    private static SoundTrack read(CompoundTag tag) {
        List<Key> keys = new ArrayList<>();
        ListTag list = tag.getList("keys", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag each = list.getCompound(i);
            keys.add(new Key(
                    each.getFloat("time"),
                    each.getString("sound"),
                    each.getString("at"),
                    !each.getBoolean("detached"),
                    each.contains("volume") ? each.getFloat("volume") : 1f,
                    each.contains("pitch") ? each.getFloat("pitch") : 1f));
        }
        return new SoundTrack(keys);
    }
}
