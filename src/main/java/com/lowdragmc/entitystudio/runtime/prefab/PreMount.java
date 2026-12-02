package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/**
 * A prefab a simulation puts on a body before the prefab it simulates, and how: one of a prefab's Pre-mounts
 * ({@link ESObject#preMounts()}). What a weapon needs under it to be tried — the built-in player it is held by.
 *
 * <p>Kept as typed, an empty reference or an id that is not one included: what holds is only decided where it is used
 * ({@code PreMounts.resolve}), against the prefabs there are then.
 *
 * @param id     the mount it is worn under
 * @param prefab the prefab's id, as typed
 * @param flags  how it is worn — {@link ESMountFlags}
 */
public record PreMount(String id, String prefab, int flags) {

    public PreMount {
        id = id == null ? "" : id;
        prefab = prefab == null ? "" : prefab;
    }

    /** Flags by name, as a mount's are saved ({@code ESMount.CODEC}): a file a person can read. */
    public CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        tag.putString("prefab", prefab);
        ListTag names = new ListTag();
        for (String name : ESMountFlags.toNames(flags)) {
            names.add(StringTag.valueOf(name));
        }
        if (!names.isEmpty()) {
            tag.put("flags", names);
        }
        return tag;
    }

    public static PreMount read(CompoundTag tag) {
        List<String> names = new ArrayList<>();
        ListTag list = tag.getList("flags", Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            names.add(list.getString(i));
        }
        return new PreMount(tag.getString("id"), tag.getString("prefab"), ESMountFlags.fromNames(names));
    }

    /**
     * The own-property key a prefab keeps its Pre-mounts and its own mount id under: one key, so a variant marks,
     * reverts and applies them together, as the dialog sets them.
     */
    public static final String KEY = "preMounts";

    public static CompoundTag writeAll(List<PreMount> mounts, String ownId) {
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (PreMount mount : mounts) {
            list.add(mount.write());
        }
        if (!list.isEmpty()) {
            tag.put("mounts", list);
        }
        if (!ownId.isEmpty()) {
            tag.putString("as", ownId);
        }
        return tag;
    }

    public static String readOwnId(CompoundTag tag) {
        return tag.getString("as");
    }

    public static List<PreMount> readAll(CompoundTag tag) {
        ListTag list = tag.getList("mounts", Tag.TAG_COMPOUND);
        List<PreMount> mounts = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            mounts.add(read(list.getCompound(i)));
        }
        return List.copyOf(mounts);
    }
}
