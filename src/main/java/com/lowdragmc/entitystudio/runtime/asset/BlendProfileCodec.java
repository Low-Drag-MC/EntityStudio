package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.animgraph.BlendProfile;
import com.lowdragmc.entitystudio.core.animgraph.BlendProfileMode;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/** NBT codec for {@link BlendProfile} assets ({@code .es_blendprofile}), mirroring {@code BlendSpaceCodec}. */
public final class BlendProfileCodec {

    private BlendProfileCodec() {
    }

    public static CompoundTag write(BlendProfile profile) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", profile.name());
        // the enum's own name, not its ordinal: reordering the enum must not silently reinterpret
        // every profile on disk, and the mode decides what an unlisted bone is worth
        tag.putString("mode", profile.mode().name());
        tag.putString("previewSource", profile.previewSource());
        ListTag entries = new ListTag();
        for (BlendProfile.Entry entry : profile.entries()) {
            CompoundTag entryTag = new CompoundTag();
            entryTag.putString("bone", entry.bone());
            entryTag.putFloat("scale", entry.scale());
            entryTag.putBoolean("children", entry.includeChildren());
            entries.add(entryTag);
        }
        // ⚠️ A ListTag preserves order and the expansion depends on it: "the arm at 1, the hand back
        // at 0" is two overlapping entries where the later one has to win. A map keyed by bone name
        // would round-trip the same values and lose the answer.
        tag.put("entries", entries);
        return tag;
    }

    public static BlendProfile read(CompoundTag tag) {
        BlendProfileMode mode = BlendProfileMode.parse(tag.getString("mode"), BlendProfileMode.BLEND_MASK);
        List<BlendProfile.Entry> entries = new ArrayList<>();
        ListTag entriesTag = tag.getList("entries", Tag.TAG_COMPOUND);
        for (int i = 0; i < entriesTag.size(); i++) {
            CompoundTag entryTag = entriesTag.getCompound(i);
            String bone = entryTag.getString("bone");
            if (bone.isEmpty()) {
                continue;   // an unnamed entry can never resolve; keeping it only produces a warning
            }
            entries.add(new BlendProfile.Entry(bone, entryTag.getFloat("scale"),
                    entryTag.getBoolean("children")));
        }
        return new BlendProfile(tag.getString("name"), mode, entries, tag.getString("previewSource"));
    }
}
