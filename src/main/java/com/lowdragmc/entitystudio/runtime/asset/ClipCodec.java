package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.ClipEvent;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SyncMarker;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.io.FloatPacking;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * NBT codec for {@link Clip} — the payload of an .esanim asset (03 §4).
 * File-level concerns (version stamp, DataFixer) live in the asset loader, not here.
 */
public final class ClipCodec {
    private ClipCodec() {
    }

    public static CompoundTag write(Clip clip) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", clip.name());
        tag.putFloat("duration", clip.duration());
        tag.putBoolean("loop", clip.loop());

        ListTag events = new ListTag();
        for (int i = 0; i < clip.eventCount(); i++) {
            ClipEvent event = clip.event(i);
            CompoundTag eventTag = new CompoundTag();
            eventTag.putFloat("time", event.time());
            eventTag.putString("id", event.id());
            CompoundTag args = event.argsView();
            if (!args.isEmpty()) {
                eventTag.put("args", args);
            }
            events.add(eventTag);
        }
        tag.put("events", events);

        ListTag tracks = new ListTag();
        for (int i = 0; i < clip.trackCount(); i++) {
            tracks.add(writeTrack(clip.track(i)));
        }
        tag.put("tracks", tracks);

        // Written only when there are any. An absent key reads back as "no curves", so every file
        // saved before curves existed loads unchanged and needs no converter — the same shape the
        // optional rootMotion segment below already uses.
        if (clip.curveCount() > 0) {
            ListTag curves = new ListTag();
            for (int i = 0; i < clip.curveCount(); i++) {
                curves.add(writeCurve(clip.curve(i)));
            }
            tag.put("curves", curves);
        }
        // Same shape and the same reason as curves above: absent reads back as "no markers", so
        // every clip written before markers existed loads unchanged with no converter.
        if (clip.syncMarkerCount() > 0) {
            ListTag markers = new ListTag();
            for (int i = 0; i < clip.syncMarkerCount(); i++) {
                CompoundTag markerTag = new CompoundTag();
                markerTag.putFloat("time", clip.syncMarker(i).time());
                markerTag.putString("name", clip.syncMarker(i).name());
                markers.add(markerTag);
            }
            tag.put("syncMarkers", markers);
        }

        if (clip.rootMotion() != null) {
            CompoundTag rootTag = new CompoundTag();
            rootTag.put("position", writeTrack(clip.rootMotion().position()));
            if (clip.rootMotion().rotation() != null) {
                // absent for a clip that travels without turning — and for anything written
                // before yaw extraction existed, which reads back as translation-only
                rootTag.put("rotation", writeTrack(clip.rootMotion().rotation()));
            }
            tag.put("rootMotion", rootTag);
        }
        return tag;
    }

    public static Clip read(CompoundTag tag) {
        String name = tag.getString("name");
        float duration = tag.getFloat("duration");
        boolean loop = tag.getBoolean("loop");

        ListTag eventsTag = tag.getList("events", Tag.TAG_COMPOUND);
        ClipEvent[] events = new ClipEvent[eventsTag.size()];
        for (int i = 0; i < events.length; i++) {
            CompoundTag eventTag = eventsTag.getCompound(i);
            events[i] = new ClipEvent(eventTag.getFloat("time"), eventTag.getString("id"),
                    readEventArgs(eventTag));
        }

        ListTag tracksTag = tag.getList("tracks", Tag.TAG_COMPOUND);
        Track[] tracks = new Track[tracksTag.size()];
        for (int i = 0; i < tracks.length; i++) {
            tracks[i] = readTrack(tracksTag.getCompound(i));
        }

        ListTag curvesTag = tag.getList("curves", Tag.TAG_COMPOUND);
        ClipCurve[] curves = new ClipCurve[curvesTag.size()];
        for (int i = 0; i < curves.length; i++) {
            curves[i] = readCurve(curvesTag.getCompound(i));
        }

        RootMotionTrack rootMotion = null;
        if (tag.contains("rootMotion", Tag.TAG_COMPOUND)) {
            CompoundTag rootTag = tag.getCompound("rootMotion");
            rootMotion = new RootMotionTrack(readTrack(rootTag.getCompound("position")),
                    rootTag.contains("rotation", Tag.TAG_COMPOUND)
                            ? readTrack(rootTag.getCompound("rotation")) : null,
                    duration);
        }
        ListTag markersTag = tag.getList("syncMarkers", Tag.TAG_COMPOUND);
        SyncMarker[] syncMarkers = new SyncMarker[markersTag.size()];
        for (int i = 0; i < syncMarkers.length; i++) {
            CompoundTag markerTag = markersTag.getCompound(i);
            syncMarkers[i] = new SyncMarker(markerTag.getFloat("time"), markerTag.getString("name"));
        }
        return new Clip(name, duration, loop, tracks, events, curves, syncMarkers, rootMotion);
    }

    private static CompoundTag writeCurve(ClipCurve curve) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", curve.name());
        tag.putByte("interp", (byte) curve.interp().ordinal());
        tag.putIntArray("times", FloatPacking.pack(curve.copyTimes()));
        tag.putIntArray("values", FloatPacking.pack(curve.copyValues()));
        return tag;
    }

    private static ClipCurve readCurve(CompoundTag tag) {
        return new ClipCurve(
                tag.getString("name"),
                Interpolation.values()[tag.getByte("interp")],
                FloatPacking.unpack(tag.getIntArray("times")),
                FloatPacking.unpack(tag.getIntArray("values")));
    }

    private static CompoundTag writeTrack(Track track) {
        CompoundTag tag = new CompoundTag();
        tag.putString("joint", track.jointName());
        tag.putByte("path", (byte) track.path().ordinal());
        tag.putByte("interp", (byte) track.interp().ordinal());
        tag.putIntArray("times", FloatPacking.pack(track.copyTimes()));
        tag.putIntArray("values", FloatPacking.pack(track.copyValues()));
        return tag;
    }

    /**
     * A notify's arguments, from either shape this key has had.
     *
     * <p>⚠️ {@code args} used to be a plain string. {@code getCompound} on one returns an empty
     * compound, so reading the new way alone would drop an old author's arguments without a word.
     * They come back under {@link #LEGACY_ARGS} instead — a name that says where they came from, so
     * a graph reading it is reading something stated rather than guessing what the string meant.
     */
    private static CompoundTag readEventArgs(CompoundTag eventTag) {
        if (eventTag.contains("args", Tag.TAG_STRING)) {
            String legacy = eventTag.getString("args");
            CompoundTag args = new CompoundTag();
            if (!legacy.isEmpty()) {
                args.putString(LEGACY_ARGS, legacy);
            }
            return args;
        }
        return eventTag.getCompound("args");
    }

    /** Where a pre-NBT notify argument string lands. See {@link #readEventArgs}. */
    public static final String LEGACY_ARGS = "value";

    private static Track readTrack(CompoundTag tag) {
        return new Track(
                tag.getString("joint"),
                TrackPath.values()[tag.getByte("path")],
                Interpolation.values()[tag.getByte("interp")],
                FloatPacking.unpack(tag.getIntArray("times")),
                FloatPacking.unpack(tag.getIntArray("values")));
    }
}
