package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.state.ESStateValues;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.joml.Vector3f;

/**
 * {@link ESStateValues} over a {@link CompoundTag} — the only place the save format touches NBT.
 *
 * <p>What this buys over the bytes the wire uses is not compactness, which a save does not need, but
 * two things it does: <b>a rename or a reorder costs one field instead of the whole component</b>,
 * because the key is the name; and {@code /data get entity} shows the state, which is the difference
 * between diagnosing "why did this boss come back stuck in a roll" and guessing.
 *
 * <p>Absent keys are answered with the fallback the caller passed, which every field kind supplies
 * as its own current value — so a field added since the save keeps its default rather than being
 * zeroed by a tag that never mentioned it.
 */
final class ESStateNbt implements ESStateValues {

    private final CompoundTag tag;

    ESStateNbt(CompoundTag tag) {
        this.tag = tag;
    }

    @Override
    public void putBool(String name, boolean value) {
        tag.putBoolean(name, value);
    }

    @Override
    public boolean getBool(String name, boolean fallback) {
        return tag.contains(name) ? tag.getBoolean(name) : fallback;
    }

    @Override
    public void putInt(String name, int value) {
        tag.putInt(name, value);
    }

    @Override
    public int getInt(String name, int fallback) {
        return tag.contains(name) ? tag.getInt(name) : fallback;
    }

    @Override
    public void putFloat(String name, float value) {
        tag.putFloat(name, value);
    }

    @Override
    public float getFloat(String name, float fallback) {
        return tag.contains(name) ? tag.getFloat(name) : fallback;
    }

    @Override
    public void putString(String name, String value) {
        tag.putString(name, value == null ? "" : value);
    }

    @Override
    public String getString(String name, String fallback) {
        return tag.contains(name) ? tag.getString(name) : fallback;
    }

    @Override
    public void putVec3(String name, float x, float y, float z) {
        ListTag list = new ListTag();
        list.add(FloatTag.valueOf(x));
        list.add(FloatTag.valueOf(y));
        list.add(FloatTag.valueOf(z));
        tag.put(name, list);
    }

    @Override
    public boolean getVec3(String name, Vector3f dest) {
        if (!tag.contains(name, Tag.TAG_LIST)) {
            return false;
        }
        ListTag list = tag.getList(name, Tag.TAG_FLOAT);
        if (list.size() != 3) {
            return false;
        }
        dest.set(list.getFloat(0), list.getFloat(1), list.getFloat(2));
        return true;
    }

    @Override
    public void putBytes(String name, byte[] value) {
        tag.putByteArray(name, value);
    }

    @Override
    public byte[] getBytes(String name) {
        return tag.contains(name, Tag.TAG_BYTE_ARRAY) ? tag.getByteArray(name) : null;
    }
}
