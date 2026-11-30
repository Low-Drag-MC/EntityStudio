package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.io.FloatPacking;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.skeleton.TranslationRetarget;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * NBT codec for {@link Skeleton} — the {@code data} of an {@code es_skeleton} asset (doc 03 §4). The
 * {@code {type, data}} wrapper around it is the library's ({@link AssetFile}); there is no version stamp.
 */
public final class SkeletonCodec {
    private SkeletonCodec() {}

    public static CompoundTag write(Skeleton skeleton) {
        CompoundTag tag = new CompoundTag();
        ListTag joints = new ListTag();
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        Vector3f v = new Vector3f();
        Quaternionf q = new Quaternionf();
        for (int i = 0; i < skeleton.jointCount(); i++) {
            Joint joint = skeleton.joint(i);
            CompoundTag jointTag = new CompoundTag();
            jointTag.putString("name", joint.name());
            jointTag.putInt("parent", joint.parent());
            bind.getTranslation(i, v);
            jointTag.putIntArray("t", FloatPacking.pack(new float[] {v.x, v.y, v.z}));
            bind.getRotation(i, q);
            jointTag.putIntArray("r", FloatPacking.pack(new float[] {q.x, q.y, q.z, q.w}));
            bind.getScale(i, v);
            jointTag.putIntArray("s", FloatPacking.pack(new float[] {v.x, v.y, v.z}));
            TranslationRetarget mode = skeleton.translationRetarget(i);
            if (mode != TranslationRetarget.ANIMATION) {
                jointTag.putString("retarget", mode.name());
            }
            joints.add(jointTag);
        }
        tag.put("joints", joints);
        writeProfiles(skeleton, tag);
        if (!skeleton.compatibleWith().isEmpty()) {
            ListTag compat = new ListTag();
            for (String ref : skeleton.compatibleWith()) {
                compat.add(StringTag.valueOf(ref));
            }
            tag.put("compatibleWith", compat);
        }
        return tag;
    }

    /**
     * The rig's per-bone tables — Unreal's {@code USkeleton::BlendProfiles}.
     *
     * <p>Each table's entries are a {@link ListTag} because the order is load-bearing: {@link BlendProfile#expand}
     * applies them in order and later ones win, which is what "the whole arm, except the hand" is made of. A map keyed
     * by bone name would round-trip every number and lose the answer.
     *
     * <p>Absent when there are none, so a skeleton with none costs no bytes and one written before tables existed
     * reads back unchanged.
     */
    private static void writeProfiles(Skeleton skeleton, CompoundTag tag) {
        if (skeleton.profiles().isEmpty()) {
            return;
        }
        ListTag profiles = new ListTag();
        for (var entry : skeleton.profiles().entrySet()) {
            BlendProfile profile = entry.getValue();
            CompoundTag profileTag = new CompoundTag();
            profileTag.putString("name", entry.getKey());
            // by name, not ordinal: reordering the enum must not silently reinterpret every table on disk, and
            // the mode decides what an unlisted bone is worth
            profileTag.putString("mode", profile.mode().name());
            ListTag entries = new ListTag();
            for (BlendProfile.Entry boneEntry : profile.entries()) {
                CompoundTag entryTag = new CompoundTag();
                entryTag.putString("bone", boneEntry.bone());
                entryTag.putFloat("scale", boneEntry.scale());
                entryTag.putBoolean("children", boneEntry.includeChildren());
                entries.add(entryTag);
            }
            profileTag.put("entries", entries);
            profiles.add(profileTag);
        }
        tag.put("profiles", profiles);
    }

    private static Map<String, BlendProfile> readProfiles(CompoundTag tag) {
        if (!tag.contains("profiles", Tag.TAG_LIST)) {
            return Map.of();
        }
        Map<String, BlendProfile> profiles = new LinkedHashMap<>();
        ListTag profilesTag = tag.getList("profiles", Tag.TAG_COMPOUND);
        for (int i = 0; i < profilesTag.size(); i++) {
            CompoundTag profileTag = profilesTag.getCompound(i);
            String name = profileTag.getString("name");
            if (name.isEmpty()) {
                continue; // an unnamed table can never be referenced; keeping it only confuses
            }
            BlendProfileMode mode = BlendProfileMode.parse(profileTag.getString("mode"), BlendProfileMode.BLEND_MASK);
            List<BlendProfile.Entry> entries = new ArrayList<>();
            ListTag entriesTag = profileTag.getList("entries", Tag.TAG_COMPOUND);
            for (int e = 0; e < entriesTag.size(); e++) {
                CompoundTag entryTag = entriesTag.getCompound(e);
                String bone = entryTag.getString("bone");
                if (bone.isEmpty()) {
                    continue; // an unnamed entry can never resolve; it would only produce a warning
                }
                entries.add(new BlendProfile.Entry(bone, entryTag.getFloat("scale"), entryTag.getBoolean("children")));
            }
            profiles.put(name, new BlendProfile(name, mode, entries));
        }
        return profiles;
    }

    public static Skeleton read(CompoundTag tag) {
        ListTag jointsTag = tag.getList("joints", Tag.TAG_COMPOUND);
        int count = jointsTag.size();
        Joint[] joints = new Joint[count];
        LocalPose bind = new LocalPose(count);
        TranslationRetarget[] modes = new TranslationRetarget[count];
        for (int i = 0; i < count; i++) {
            CompoundTag jointTag = jointsTag.getCompound(i);
            joints[i] = new Joint(jointTag.getString("name"), jointTag.getInt("parent"));
            float[] t = FloatPacking.unpack(jointTag.getIntArray("t"));
            float[] r = FloatPacking.unpack(jointTag.getIntArray("r"));
            float[] s = FloatPacking.unpack(jointTag.getIntArray("s"));
            bind.setTranslation(i, t[0], t[1], t[2]);
            bind.setRotation(i, r[0], r[1], r[2], r[3]);
            bind.setScale(i, s[0], s[1], s[2]);
            modes[i] = TranslationRetarget.parse(jointTag.getString("retarget"), TranslationRetarget.ANIMATION);
        }
        List<String> compatibleWith = List.of();
        if (tag.contains("compatibleWith", Tag.TAG_LIST)) {
            ListTag compatTag = tag.getList("compatibleWith", Tag.TAG_STRING);
            List<String> list = new ArrayList<>(compatTag.size());
            for (int i = 0; i < compatTag.size(); i++) {
                String ref = compatTag.getString(i);
                if (!ref.isEmpty()) {
                    list.add(ref);
                }
            }
            compatibleWith = list;
        }
        return new Skeleton(joints, bind, readProfiles(tag), compatibleWith, modes);
    }
}
