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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * Named events fired at moments of the sequence: a finisher's kill, a door told to open. Each fires once, when the
 * playback plays through its moment; never on a seek or while paused, so scrubbing a finisher in an editor kills
 * nobody.
 *
 * <p>Fired where the sequence is the authority: on the server, or for a {@code cosmetic} track on each client playing
 * it. On a binding it is about that binding's target; on the sequence itself, about nobody.
 *
 * @implNote Unreal's event track with trigger keys: fired only for time played through, forwards. Its events call
 *     Sequence Director blueprint functions; ours are named, and heard by the playback's listeners and the target's
 *     own scripts.
 */
public record EventTrack(List<Key> keys, boolean cosmetic) implements SequenceTrack {

    /**
     * @param time    seconds into the sequence
     * @param payload never null; what a script event's value parameters take, by name
     * @param objects which of the sequence's objects a script event's body or prefab parameter takes, by the
     *                parameter's name — {@link #NOBODY} for none. A parameter not named here takes the object of its own
     *                name, else the object the event is under (see {@code SequencePlayer.arguments})
     * @param inPreview fired in an editor's preview too; off, a preview plays through it and nobody hears it — what an
     *                  event does to the level (a kill, a door) is not done while the sequence is being edited
     */
    public record Key(float time, String name, CompoundTag payload, Map<String, UUID> objects, boolean inPreview) {

        public Key {
            name = name == null ? "" : name;
            payload = payload == null ? new CompoundTag() : payload;
            objects = objects == null ? Map.of() : Map.copyOf(objects);
        }

        public Key(float time, String name, CompoundTag payload, Map<String, UUID> objects) {
            this(time, name, payload, objects, false);
        }

        public Key(float time, String name, CompoundTag payload) {
            this(time, name, payload, Map.of());
        }
    }

    /** A parameter given no object at all, rather than left to the defaults. */
    public static final UUID NOBODY = new UUID(0L, 0L);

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
            if (!key.objects.isEmpty()) {
                CompoundTag objects = new CompoundTag();
                // sorted: the same key writes the same bytes, so an untouched sequence saves unchanged
                new TreeMap<>(key.objects).forEach((param, id) -> objects.putString(param, id.toString()));
                each.put("objects", objects);
            }
            if (key.inPreview) {
                each.putBoolean("inPreview", true);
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
            Map<String, UUID> objects = new LinkedHashMap<>();
            CompoundTag named = each.getCompound("objects");
            for (String param : named.getAllKeys()) {
                try {
                    objects.put(param, UUID.fromString(named.getString(param)));
                } catch (IllegalArgumentException ignored) {
                    // not an id: the parameter is left to the defaults
                }
            }
            keys.add(new Key(
                    each.getFloat("time"),
                    each.getString("name"),
                    each.getCompound("payload"),
                    objects,
                    each.getBoolean("inPreview")));
        }
        return new EventTrack(keys, tag.getBoolean("cosmetic"));
    }

    private static final class Runtime implements TrackRuntime {

        private final EventTrack track;
        private final TrackContext context;

        /**
         * Its own mark rather than the last evaluated time: otherwise a client put back in step with its server would
         * refire what it steps back over and skip what it steps forward over.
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
                // a target only this client has: the server has nobody to fire it about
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
                    // a listener stopped the playback: later keys in the same step are not fired
                    break;
                }
                // a preview plays through what changes the level unheard, unless the key is for the preview too
                if (begun.reaches(key.time, time)
                        && (key.inPreview || track.cosmetic || !context.player().isPreview())) {
                    // copied: the payload is the asset's, shared by every playback and in single player by both sides
                    context.fire(key.name, key.payload.copy(), key.objects);
                }
            }
            begun.playedTo(time);
        }
    }
}
