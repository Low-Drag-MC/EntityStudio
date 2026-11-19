package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.runtime.sequence.Begun;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * Things said at moments of the sequence: a finisher's kill, a door told to open. Each is said once, when the
 * playback plays through its moment — never by a seek, and never by the evaluation of a paused playback, so scrubbing a
 * finisher in an editor kills nobody.
 *
 * <p>Said where the sequence is the authority: on the server, or, for a track marked {@code cosmetic}, on each client
 * playing it instead. On a binding it is said about that binding's target; on the sequence itself, about nobody.
 *
 * @implNote Unreal's event track with trigger keys: fired only for time played through, forwards. Its events call
 *     functions of a Sequence Director blueprint; ours are named, and heard by whoever listens to the playback and by
 *     the target's own scripts.
 */
public record EventTrack(List<Key> keys, boolean cosmetic) implements SequenceTrack {

    /**
     * @param time    seconds into the sequence
     * @param name    what is said
     * @param payload what is said with it; never null
     */
    public record Key(float time, String name, CompoundTag payload) {}

    public static final SequenceTrackType<EventTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:event", EventTrack.class, EventTrack::write, EventTrack::read)
                    .playedBy(Runtime::start));

    public EventTrack {
        List<Key> sorted = new ArrayList<>(keys);
        sorted.sort(Comparator.comparingDouble(Key::time));
        keys = List.copyOf(sorted);
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    private static CompoundTag write(EventTrack track) {
        CompoundTag tag = new CompoundTag();
        ListTag keys = new ListTag();
        for (Key key : track.keys) {
            CompoundTag each = new CompoundTag();
            each.putFloat("time", key.time);
            each.putString("name", key.name);
            if (!key.payload.isEmpty()) {
                each.put("payload", key.payload);
            }
            keys.add(each);
        }
        tag.put("keys", keys);
        if (track.cosmetic) {
            tag.putBoolean("cosmetic", true);
        }
        return tag;
    }

    private static EventTrack read(CompoundTag tag) {
        List<Key> keys = new ArrayList<>();
        ListTag list = tag.getList("keys", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag each = list.getCompound(i);
            keys.add(new Key(each.getFloat("time"), each.getString("name"), each.getCompound("payload")));
        }
        return new EventTrack(keys, tag.getBoolean("cosmetic"));
    }

    private static final class Runtime implements TrackRuntime {

        private final EventTrack track;
        private final TrackContext context;

        /**
         * By a mark of its own and not by where the last evaluation was: a client put back in step with its server
         * would say again what it steps back over, and never say what it steps forward over.
         */
        private final Begun begun = new Begun();

        private Runtime(EventTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
        }

        @Override
        public void sought(float time) {
            begun.sought(time);
        }

        @Nullable
        static TrackRuntime start(EventTrack track, TrackContext context) {
            if (track.keys.isEmpty() || track.cosmetic != context.isClient()) {
                return null;
            }
            if (context.binding() != null && !track.cosmetic) {
                // about a target only this client has: nobody on the server to say it about
                SequenceTarget target = context.target();
                if (target != null && target.local() != null) {
                    return null;
                }
            }
            return new Runtime(track, context);
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            if (!played) {
                begun.arrivedAt(time);
                return;
            }
            for (Key key : track.keys) {
                if (key.time > time) {
                    break;
                }
                if (context.player().isFinished()) {
                    // a listener stopped the playback: what came after in the same step is not said
                    break;
                }
                if (begun.reaches(key.time, time)) {
                    // a copy: the key's own is the asset's, shared by every playback and, in single player, both sides
                    context.fire(key.name, key.payload.copy());
                }
            }
            begun.playedTo(time);
        }
    }
}
