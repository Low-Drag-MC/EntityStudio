package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.notify.Notify;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifySource;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.notify.UnknownNotify;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * {@link NotifyEvent}s and {@link NotifyTrack}s to and from NBT — shared by the clip codec and the
 * montage codec.
 *
 * <p>The shape, defaults omitted:
 * <pre>
 *   notifies:     [{id:I, time:F, type:S, [duration:F], [track:I], [data:{…}],
 *                   [weightThreshold:F], [chance:F], [dedicatedServer:0b], [follower:1b],
 *                   [tickType:S], [fireInEditor:0b]}]
 *   notifyTracks: [{name:S}]
 * </pre>
 *
 * <p><b>A type this build does not have loads as an {@link UnknownNotify}</b> that carries the id
 * and the data untouched, so the file writes back byte-identical and the author sees a red bar
 * rather than losing the notify. A dedicated server reads every sound and effect notify this way,
 * which is the point: it never has the class, so it never runs it.
 *
 * <p>Ids are made unique on the way in ({@link #readAll}): a hand-edited file that repeats one,
 * or an older one without any, gets fresh ids rather than two windows the dispatcher cannot tell
 * apart.
 */
public final class NotifyCodec {

    private NotifyCodec() {}

    public static CompoundTag write(NotifyEvent notify) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("id", notify.id());
        tag.putFloat("time", notify.time());
        tag.putString("type", notify.type().id());
        if (notify.duration() > 0f) {
            tag.putFloat("duration", notify.duration());
        }
        if (notify.track() != 0) {
            tag.putInt("track", notify.track());
        }
        CompoundTag data = notify.instance().save();
        if (data != null && !data.isEmpty()) {
            tag.put("data", data);
        }
        if (notify.triggerWeightThreshold() != NotifyEvent.DEFAULT_WEIGHT_THRESHOLD) {
            tag.putFloat("weightThreshold", notify.triggerWeightThreshold());
        }
        if (notify.triggerChance() != 1f) {
            tag.putFloat("chance", notify.triggerChance());
        }
        if (!notify.triggerOnDedicatedServer()) {
            tag.putBoolean("dedicatedServer", false);
        }
        if (notify.triggerOnFollower()) {
            tag.putBoolean("follower", true);
        }
        if (notify.tickType() != NotifyTickType.QUEUED) {
            tag.putString("tickType", notify.tickType().name());
        }
        if (!notify.fireInEditor()) {
            tag.putBoolean("fireInEditor", false);
        }
        if (notify.color() != 0) {
            tag.putInt("color", notify.color());
        }
        return tag;
    }

    /**
     * One event. {@code source} is what the file is, so a montage-only type found on a clip can be
     * said out loud — it still loads, and fires into nothing.
     */
    public static NotifyEvent read(CompoundTag tag, NotifySource source) {
        float duration = tag.contains("duration", Tag.TAG_FLOAT) ? Math.max(0f, tag.getFloat("duration")) : 0f;
        Notify notify = readNotify(
                tag.getString("type"),
                tag.contains("data", Tag.TAG_COMPOUND) ? tag.getCompound("data") : new CompoundTag(),
                duration,
                source);
        NotifyEvent event = NotifyEvent.of(
                Math.max(0, tag.getInt("id")),
                Math.max(0f, tag.getFloat("time")),
                duration,
                Math.max(0, tag.getInt("track")),
                notify);
        if (tag.contains("weightThreshold", Tag.TAG_FLOAT)) {
            event = event.withTriggerWeightThreshold(tag.getFloat("weightThreshold"));
        }
        if (tag.contains("chance", Tag.TAG_FLOAT)) {
            event = event.withTriggerChance(Math.max(0f, Math.min(1f, tag.getFloat("chance"))));
        }
        if (tag.contains("dedicatedServer", Tag.TAG_BYTE)) {
            event = event.withTriggerOnDedicatedServer(tag.getBoolean("dedicatedServer"));
        }
        if (tag.contains("follower", Tag.TAG_BYTE)) {
            event = event.withTriggerOnFollower(tag.getBoolean("follower"));
        }
        if (tag.contains("tickType", Tag.TAG_STRING)) {
            try {
                event = event.withTickType(NotifyTickType.valueOf(tag.getString("tickType")));
            } catch (IllegalArgumentException unknown) {
                // a tick type this build does not have: queued is the safe reading
            }
        }
        if (tag.contains("fireInEditor", Tag.TAG_BYTE)) {
            event = event.withFireInEditor(tag.getBoolean("fireInEditor"));
        }
        if (tag.contains("color", Tag.TAG_INT)) {
            event = event.withColor(tag.getInt("color"));
        }
        return event;
    }

    /** The whole list, ids made unique. */
    public static NotifyEvent[] readAll(ListTag list, NotifySource source) {
        NotifyEvent[] events = new NotifyEvent[list.size()];
        Set<Integer> seen = new HashSet<>();
        int next = 1;
        for (int i = 0; i < events.length; i++) {
            NotifyEvent event = read(list.getCompound(i), source);
            if (event.id() == 0 || !seen.add(event.id())) {
                while (seen.contains(next)) {
                    next++;
                }
                event = event.withId(next);
                seen.add(next);
            }
            events[i] = event;
        }
        return events;
    }

    private static Notify readNotify(String typeId, CompoundTag data, float duration, NotifySource source) {
        NotifyKind kindByDuration = duration > 0f ? NotifyKind.STATE : NotifyKind.INSTANT;
        if (typeId.isEmpty()) {
            WarnOnce.warn("notify-type:", "a notify with no type; kept as unknown");
            UnknownNotify unknown = new UnknownNotify("", kindByDuration);
            unknown.load(data);
            return unknown;
        }
        NotifyType<?> type = NotifyTypes.byId(typeId);
        if (type == null) {
            // one line per id per session: a server reading a montage full of effect notifies
            // says so once, not once per notify per load
            WarnOnce.warn(
                    "notify-type:" + typeId,
                    "notify type '{}' is not registered on this side; "
                            + "notifies of that type are kept but never fire",
                    typeId);
            UnknownNotify unknown = new UnknownNotify(typeId, kindByDuration);
            unknown.load(data);
            return unknown;
        }
        if (!type.canBePlaced(source)) {
            WarnOnce.warn(
                    "notify-placement:" + typeId + ":" + source,
                    "notify type '{}' cannot be placed on a {}; " + "it loads but has nothing to reach",
                    typeId,
                    source);
        }
        Notify notify = type.create();
        notify.load(data);
        return notify;
    }

    public static ListTag writeTracks(NotifyTrack[] tracks) {
        ListTag list = new ListTag();
        for (NotifyTrack track : tracks) {
            CompoundTag tag = new CompoundTag();
            tag.putString("name", track.name());
            list.add(tag);
        }
        return list;
    }

    public static NotifyTrack[] readTracks(ListTag list) {
        NotifyTrack[] tracks = new NotifyTrack[list.size()];
        for (int i = 0; i < tracks.length; i++) {
            tracks[i] = new NotifyTrack(list.getCompound(i).getString("name"));
        }
        return tracks;
    }
}
