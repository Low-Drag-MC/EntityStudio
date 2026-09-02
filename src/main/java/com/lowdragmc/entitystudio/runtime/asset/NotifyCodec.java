package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyHandler;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlerType;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlers;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;

/**
 * One {@link NotifyEvent} to and from NBT — shared by the clip codec and, later, the montage's.
 *
 * <p><b>Defaults are omitted, not written.</b> A point on track 0 with no handler and every switch
 * at its default is {@code {time, name}} on disk, which is what the previous shape was plus a
 * rename; every field that departs from its default is written under its own key. Absent reads
 * back as the default, so a file written before a field existed loads unchanged.
 *
 * <p><b>The handler is written as its kind's id beside its own settings.</b> A kind this build does
 * not have is dropped with one warning per id and the notify loads as a named one — the author's
 * time, name and arguments survive, the behaviour they attached does not, and the log says so.
 */
public final class NotifyCodec {

    private NotifyCodec() {
    }

    private static final Set<String> WARNED_KINDS = new HashSet<>();

    public static CompoundTag write(NotifyEvent notify) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("time", notify.time());
        tag.putString("name", notify.name());
        if (notify.duration() > 0f) {
            tag.putFloat("duration", notify.duration());
        }
        if (notify.track() != 0) {
            tag.putInt("track", notify.track());
        }
        CompoundTag args = notify.argsView();
        if (!args.isEmpty()) {
            tag.put("args", args);
        }
        NotifyHandler handler = notify.handler();
        if (handler != null) {
            CompoundTag handlerTag = new CompoundTag();
            handlerTag.putString("type", handler.type().id());
            CompoundTag data = handler.save();
            if (!data.isEmpty()) {
                handlerTag.put("data", data);
            }
            tag.put("handler", handlerTag);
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
        return tag;
    }

    public static NotifyEvent read(CompoundTag tag) {
        NotifyEvent notify = NotifyEvent.point(tag.getFloat("time"), tag.getString("name"));
        if (tag.contains("duration", Tag.TAG_FLOAT)) {
            notify = notify.withDuration(Math.max(0f, tag.getFloat("duration")));
        }
        if (tag.contains("track", Tag.TAG_INT)) {
            notify = notify.withTrack(Math.max(0, tag.getInt("track")));
        }
        if (tag.contains("args", Tag.TAG_COMPOUND)) {
            notify = notify.withArgs(tag.getCompound("args"));
        }
        if (tag.contains("handler", Tag.TAG_COMPOUND)) {
            notify = notify.withHandler(readHandler(tag.getCompound("handler")));
        }
        if (tag.contains("weightThreshold", Tag.TAG_FLOAT)) {
            notify = notify.withTriggerWeightThreshold(tag.getFloat("weightThreshold"));
        }
        if (tag.contains("chance", Tag.TAG_FLOAT)) {
            notify = notify.withTriggerChance(Math.max(0f, Math.min(1f, tag.getFloat("chance"))));
        }
        if (tag.contains("dedicatedServer", Tag.TAG_BYTE)) {
            notify = notify.withTriggerOnDedicatedServer(tag.getBoolean("dedicatedServer"));
        }
        if (tag.contains("follower", Tag.TAG_BYTE)) {
            notify = notify.withTriggerOnFollower(tag.getBoolean("follower"));
        }
        if (tag.contains("tickType", Tag.TAG_STRING)) {
            try {
                notify = notify.withTickType(NotifyTickType.valueOf(tag.getString("tickType")));
            } catch (IllegalArgumentException unknown) {
                // a tick type this build does not have: queued is the safe reading
            }
        }
        return notify;
    }

    @Nullable
    private static NotifyHandler readHandler(CompoundTag tag) {
        String id = tag.getString("type");
        NotifyHandlerType<?> type = NotifyHandlers.byId(id);
        if (type == null) {
            if (WARNED_KINDS.add(id)) {
                EntityStudio.LOGGER.warn("Notify handler kind '{}' is not registered in this build; "
                        + "notifies carrying it load as named notifies", id);
            }
            return null;
        }
        NotifyHandler handler = type.create();
        if (tag.contains("data", Tag.TAG_COMPOUND)) {
            handler.load(tag.getCompound("data"));
        }
        return handler;
    }

    /**
     * A notify written by the shape before this one: {@code {time, id, args}} under the clip's
     * {@code events} list, a point on track 0, {@code args} either a compound or — earlier still —
     * a plain string.
     *
     * <p>⚠️ Not a converter that runs once: an old file is read this way every time until it is
     * saved again, and it has to read to exactly what it meant. {@code getCompound} on a string tag
     * returns an empty compound, so the string shape is checked first and lands under
     * {@link #LEGACY_ARGS} — a name that says where it came from — rather than being dropped.
     */
    public static NotifyEvent readLegacyEvent(CompoundTag eventTag) {
        NotifyEvent notify = NotifyEvent.point(eventTag.getFloat("time"), eventTag.getString("id"));
        if (eventTag.contains("args", Tag.TAG_STRING)) {
            String legacy = eventTag.getString("args");
            CompoundTag args = new CompoundTag();
            if (!legacy.isEmpty()) {
                args.putString(LEGACY_ARGS, legacy);
            }
            return notify.withArgs(args);
        }
        if (eventTag.contains("args", Tag.TAG_COMPOUND)) {
            return notify.withArgs(eventTag.getCompound("args"));
        }
        return notify;
    }

    /** Where a pre-NBT notify argument string lands. See {@link #readLegacyEvent}. */
    public static final String LEGACY_ARGS = "value";
}
