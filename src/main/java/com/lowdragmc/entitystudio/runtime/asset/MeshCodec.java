package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.io.FloatPacking;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.joml.Matrix4f;

/** NBT codec for {@link Mesh} — the payload of an .esmesh asset (03 §4). */
public final class MeshCodec {
    private MeshCodec() {}

    public static CompoundTag write(Mesh mesh) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", mesh.name());

        ListTag skinJoints = new ListTag();
        float[] invBind = new float[16 * mesh.skinJointCount()];
        float[] matrix = new float[16];
        for (int i = 0; i < mesh.skinJointCount(); i++) {
            skinJoints.add(StringTag.valueOf(mesh.skinJointName(i)));
            mesh.inverseBind(i).get(matrix); // column-major
            System.arraycopy(matrix, 0, invBind, i * 16, 16);
        }
        tag.put("skinJoints", skinJoints);
        tag.putIntArray("invBind", FloatPacking.pack(invBind));

        ListTag submeshes = new ListTag();
        for (int i = 0; i < mesh.submeshCount(); i++) {
            SubMesh submesh = mesh.submesh(i);
            CompoundTag subTag = new CompoundTag();
            subTag.putInt("material", submesh.materialSlot());
            subTag.putIntArray("pos", FloatPacking.pack(submesh.positions()));
            subTag.putIntArray("normal", FloatPacking.pack(submesh.normals()));
            subTag.putIntArray("uv0", FloatPacking.pack(submesh.uv0()));
            if (submesh.colors() != null) subTag.putByteArray("color", submesh.colors());
            if (submesh.isSkinned()) {
                subTag.putByteArray("joints", submesh.joints());
                subTag.putIntArray("weights", FloatPacking.pack(submesh.weights()));
            }
            subTag.putIntArray("indices", submesh.indices());
            // Written only when there are any, so a mesh without morph targets is byte for byte the
            // file it was before they existed and needs no converter — the same shape the optional
            // colour and skin channels above use.
            if (submesh.morphTargetCount() > 0) {
                ListTag targets = new ListTag();
                for (int m = 0; m < submesh.morphTargetCount(); m++) {
                    MorphTarget target = submesh.morphTarget(m);
                    CompoundTag targetTag = new CompoundTag();
                    targetTag.putString("name", target.name());
                    targetTag.putIntArray("vertices", target.vertices());
                    targetTag.putIntArray("pos", FloatPacking.pack(target.positionDeltas()));
                    if (target.hasNormals()) {
                        targetTag.putIntArray("normal", FloatPacking.pack(target.normalDeltas()));
                    }
                    targets.add(targetTag);
                }
                subTag.put("morphTargets", targets);
            }
            submeshes.add(subTag);
        }
        tag.put("submeshes", submeshes);
        return tag;
    }

    public static Mesh read(CompoundTag tag) {
        ListTag skinJointsTag = tag.getList("skinJoints", Tag.TAG_STRING);
        String[] skinJoints = new String[skinJointsTag.size()];
        for (int i = 0; i < skinJoints.length; i++) {
            skinJoints[i] = skinJointsTag.getString(i);
        }
        float[] invBindData = FloatPacking.unpack(tag.getIntArray("invBind"));
        Matrix4f[] invBind = new Matrix4f[skinJoints.length];
        for (int i = 0; i < invBind.length; i++) {
            invBind[i] = new Matrix4f().set(invBindData, i * 16);
        }

        ListTag submeshesTag = tag.getList("submeshes", Tag.TAG_COMPOUND);
        SubMesh[] submeshes = new SubMesh[submeshesTag.size()];
        for (int i = 0; i < submeshes.length; i++) {
            CompoundTag subTag = submeshesTag.getCompound(i);
            byte[] colors = subTag.contains("color") ? subTag.getByteArray("color") : null;
            byte[] joints = subTag.contains("joints") ? subTag.getByteArray("joints") : null;
            float[] weights = subTag.contains("weights") ? FloatPacking.unpack(subTag.getIntArray("weights")) : null;
            ListTag targetsTag = subTag.getList("morphTargets", Tag.TAG_COMPOUND);
            MorphTarget[] targets = new MorphTarget[targetsTag.size()];
            for (int m = 0; m < targets.length; m++) {
                CompoundTag targetTag = targetsTag.getCompound(m);
                targets[m] = new MorphTarget(
                        targetTag.getString("name"),
                        targetTag.getIntArray("vertices"),
                        FloatPacking.unpack(targetTag.getIntArray("pos")),
                        targetTag.contains("normal") ? FloatPacking.unpack(targetTag.getIntArray("normal")) : null);
            }
            submeshes[i] = new SubMesh(
                    subTag.getInt("material"),
                    FloatPacking.unpack(subTag.getIntArray("pos")),
                    FloatPacking.unpack(subTag.getIntArray("normal")),
                    FloatPacking.unpack(subTag.getIntArray("uv0")),
                    colors,
                    joints,
                    weights,
                    subTag.getIntArray("indices"),
                    targets);
        }
        return new Mesh(tag.getString("name"), skinJoints, invBind, submeshes);
    }
}
