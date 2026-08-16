package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.io.FloatPacking;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * NBT codec for {@link Skeleton} — the payload of an .esskel asset (03 §4).
 * File-level concerns (version stamp, DataFixer) live in the asset loader, not here.
 */
public final class SkeletonCodec {
    private SkeletonCodec() {
    }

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
            jointTag.putIntArray("t", FloatPacking.pack(new float[]{v.x, v.y, v.z}));
            bind.getRotation(i, q);
            jointTag.putIntArray("r", FloatPacking.pack(new float[]{q.x, q.y, q.z, q.w}));
            bind.getScale(i, v);
            jointTag.putIntArray("s", FloatPacking.pack(new float[]{v.x, v.y, v.z}));
            joints.add(jointTag);
        }
        tag.put("joints", joints);
        return tag;
    }

    public static Skeleton read(CompoundTag tag) {
        ListTag jointsTag = tag.getList("joints", Tag.TAG_COMPOUND);
        int count = jointsTag.size();
        Joint[] joints = new Joint[count];
        LocalPose bind = new LocalPose(count);
        for (int i = 0; i < count; i++) {
            CompoundTag jointTag = jointsTag.getCompound(i);
            joints[i] = new Joint(jointTag.getString("name"), jointTag.getInt("parent"));
            float[] t = FloatPacking.unpack(jointTag.getIntArray("t"));
            float[] r = FloatPacking.unpack(jointTag.getIntArray("r"));
            float[] s = FloatPacking.unpack(jointTag.getIntArray("s"));
            bind.setTranslation(i, t[0], t[1], t[2]);
            bind.setRotation(i, r[0], r[1], r[2], r[3]);
            bind.setScale(i, s[0], s[1], s[2]);
        }
        return new Skeleton(joints, bind);
    }
}
