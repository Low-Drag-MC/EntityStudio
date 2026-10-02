package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.clip.AdditiveBasePose;
import com.lowdragmc.entitystudio.core.clip.AdditiveSettings;
import com.lowdragmc.entitystudio.core.clip.AdditiveType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SyncMarker;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.io.FloatPacking;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifySource;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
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
        // absent reads back as off, which is what every clip written before the switch existed means
        if (clip.enableRootMotion()) {
            tag.putBoolean("enableRootMotion", true);
        }
        if (clip.forceRootLock()) {
            tag.putBoolean("forceRootLock", true);
        }

        ListTag notifies = new ListTag();
        for (int i = 0; i < clip.notifyCount(); i++) {
            notifies.add(NotifyCodec.write(clip.notify(i)));
        }
        tag.put("notifies", notifies);
        // only when the tracks say something the notifies do not: a spare row, or a name
        if (!NotifyTrack.isImplied(clip.notifyTracks(),
                NotifyTrack.tracksInUse(clip.notifyCount(), clip::notify))) {
            tag.put("notifyTracks", NotifyCodec.writeTracks(clip.notifyTracks()));
        }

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

        // Same shape and the same reason as the two above: an ordinary clip writes nothing, so every
        // file saved before additive existed reads back as AdditiveSettings.NONE with no converter.
        if (clip.additive().isAdditive()) {
            CompoundTag additive = new CompoundTag();
            additive.putString("type", clip.additive().type().name());
            additive.putString("basePose", clip.additive().basePose().name());
            if (!clip.additive().baseClipRef().isEmpty()) {
                additive.putString("baseClip", clip.additive().baseClipRef());
            }
            if (clip.additive().baseFrame() != 0) {
                additive.putInt("baseFrame", clip.additive().baseFrame());
            }
            tag.put("additive", additive);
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

        NotifyEvent[] notifies = NotifyCodec.readAll(tag.getList("notifies", Tag.TAG_COMPOUND), NotifySource.CLIP);
        NotifyTrack[] notifyTracks = NotifyCodec.readTracks(tag.getList("notifyTracks", Tag.TAG_COMPOUND));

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
        return new Clip(name, duration, loop, tracks, notifies, notifyTracks, curves, syncMarkers, rootMotion)
                .withRootMotionEnabled(tag.getBoolean("enableRootMotion"))
                .withForceRootLock(tag.getBoolean("forceRootLock"))
                .withAdditive(readAdditive(tag));
    }

    /**
     * An unknown enum name reads back as an ordinary clip rather than throwing: a file written by a
     * newer build (or hand-edited) should load as "not additive", which is the same rule the notify
     * codec applies to a type it does not know.
     */
    private static AdditiveSettings readAdditive(CompoundTag tag) {
        if (!tag.contains("additive", Tag.TAG_COMPOUND)) {
            return AdditiveSettings.NONE;
        }
        CompoundTag additive = tag.getCompound("additive");
        AdditiveType type = enumOf(AdditiveType.class, additive.getString("type"), AdditiveType.NONE);
        if (!type.isAdditive()) {
            return AdditiveSettings.NONE;
        }
        AdditiveBasePose basePose = enumOf(AdditiveBasePose.class, additive.getString("basePose"),
                AdditiveBasePose.REF_POSE);
        return new AdditiveSettings(type, basePose, additive.getString("baseClip"),
                Math.max(0, additive.getInt("baseFrame")));
    }

    private static <E extends Enum<E>> E enumOf(Class<E> type, String name, E fallback) {
        for (E candidate : type.getEnumConstants()) {
            if (candidate.name().equals(name)) {
                return candidate;
            }
        }
        return fallback;
    }

    /**
     * ⚠️ Public rather than private: {@code MontageCodec} writes a montage's own curves with it, and
     * so does an FX notify's property drive ({@code FxPropertyDrive}, which carries curves of its
     * own). One spelling of the format, so a curve reads back the same whichever asset carries it.
     */
    public static CompoundTag writeCurve(ClipCurve curve) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", curve.name());
        tag.putByte("interp", (byte) curve.interp().ordinal());
        tag.putIntArray("times", FloatPacking.pack(curve.copyTimes()));
        tag.putIntArray("values", FloatPacking.pack(curve.copyValues()));
        return tag;
    }

    public static ClipCurve readCurve(CompoundTag tag) {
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

    private static Track readTrack(CompoundTag tag) {
        return new Track(
                tag.getString("joint"),
                TrackPath.values()[tag.getByte("path")],
                Interpolation.values()[tag.getByte("interp")],
                FloatPacking.unpack(tag.getIntArray("times")),
                FloatPacking.unpack(tag.getIntArray("values")));
    }
}
