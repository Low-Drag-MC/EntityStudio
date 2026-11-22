package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * NBT codec for {@link Sequence}: the payload of an {@code .es_sequence} asset, and what a server sends a client for a
 * sequence played without a name ({@code Sequences.play(ServerLevel, Sequence)}), which the client could not look up
 * (doc 69).
 *
 * <p>A track is {@code {type, data}}; one of an unregistered type is dropped with a warning and the rest still plays.
 */
public final class SequenceCodec {

    /** The asset type of a sequence file. */
    public static final String TYPE = "es_sequence";

    private SequenceCodec() {}

    public static CompoundTag write(Sequence sequence) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("duration", sequence.duration());
        if (sequence.frameRate() != Sequence.DEFAULT_FRAME_RATE) {
            tag.putFloat("frameRate", sequence.frameRate());
        }
        ListTag bindings = new ListTag();
        for (SequenceBinding binding : sequence.bindings()) {
            CompoundTag each = new CompoundTag();
            each.putUUID("id", binding.id());
            each.putString("name", binding.name());
            each.putString("kind", binding.kind().name());
            if (!binding.prefab().isEmpty()) {
                each.putString("prefab", binding.prefab());
            }
            if (binding.clientOnly()) {
                each.putBoolean("clientOnly", true);
            }
            if (binding.keep()) {
                each.putBoolean("keep", true);
            }
            if (binding.disabled()) {
                each.putBoolean("disabled", true);
            }
            if (!binding.settings().isEmpty()) {
                each.put("settings", binding.settings().copy());
            }
            each.put("tracks", writeTracks(binding.tracks()));
            bindings.add(each);
        }
        tag.put("bindings", bindings);
        if (!sequence.tracks().isEmpty()) {
            tag.put("tracks", writeTracks(sequence.tracks()));
        }
        if (!sequence.director().isEmpty()) {
            tag.putString("director", sequence.director());
        }
        if (!sequence.preview().isNone()) {
            tag.put("preview", sequence.preview().write());
        }
        return tag;
    }

    public static Sequence read(CompoundTag tag) {
        List<SequenceBinding> bindings = new ArrayList<>();
        ListTag list = tag.getList("bindings", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag each = list.getCompound(i);
            String name = each.getString("name");
            bindings.add(new SequenceBinding(
                    each.hasUUID("id") ? each.getUUID("id") : SequenceBinding.idOf(name),
                    name,
                    SequenceBinding.Kind.parse(each.getString("kind")),
                    each.getString("prefab"),
                    each.getBoolean("clientOnly"),
                    each.getBoolean("keep"),
                    each.getBoolean("disabled"),
                    each.getCompound("settings"),
                    readTracks(each.getList("tracks", Tag.TAG_COMPOUND))));
        }
        return new Sequence(
                tag.getFloat("duration"),
                tag.contains("frameRate") ? tag.getFloat("frameRate") : Sequence.DEFAULT_FRAME_RATE,
                bindings,
                readTracks(tag.getList("tracks", Tag.TAG_COMPOUND)),
                tag.getString("director"),
                SequencePreviewScene.read(tag.getCompound("preview")));
    }

    private static ListTag writeTracks(List<SequenceTrack> tracks) {
        ListTag list = new ListTag();
        for (SequenceTrack track : tracks) {
            CompoundTag each = new CompoundTag();
            each.putString("type", track.type().id());
            each.put("data", track.type().write(track));
            list.add(each);
        }
        return list;
    }

    private static List<SequenceTrack> readTracks(ListTag list) {
        List<SequenceTrack> tracks = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag each = list.getCompound(i);
            String id = each.getString("type");
            SequenceTrackType<?> type = SequenceTrackTypes.byId(id);
            if (type == null) {
                WarnOnce.warn(
                        "sequence-track-type:" + id,
                        "[es] a sequence has a track of type '{}', which nothing here registered — it is left out",
                        id);
                continue;
            }
            tracks.add(type.read(each.getCompound("data")));
        }
        return tracks;
    }
}
