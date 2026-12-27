package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.collision.CollisionMesh;
import com.lowdragmc.entitystudio.core.io.FloatPacking;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MeshLod;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/** NBT codec for {@link Mesh} — the {@code data} of an {@code es_mesh} asset (doc 03 §4). */
public final class MeshCodec {
    /** The asset file type of a mesh. */
    public static final String TYPE = "es_mesh";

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
            // only when there are any, so a mesh without morph targets is byte for byte the file it was before
            // they existed, as with the optional colour and skin channels above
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
        if (mesh.lodCount() > 0) {
            ListTag lods = new ListTag();
            for (int level = 1; level <= mesh.lodCount(); level++) {
                CompoundTag lodTag = new CompoundTag();
                lodTag.putFloat("error", mesh.lod(level).error());
                ListTag indices = new ListTag();
                for (int[] submesh : mesh.lod(level).indices()) {
                    indices.add(new IntArrayTag(submesh));
                }
                lodTag.put("indices", indices);
                lods.add(lodTag);
            }
            tag.put("lods", lods);
        }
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
        ListTag lodsTag = tag.getList("lods", Tag.TAG_COMPOUND);
        MeshLod[] lods = new MeshLod[lodsTag.size()];
        for (int level = 0; level < lods.length; level++) {
            CompoundTag lodTag = lodsTag.getCompound(level);
            ListTag indicesTag = lodTag.getList("indices", Tag.TAG_INT_ARRAY);
            int[][] indices = new int[indicesTag.size()][];
            for (int s = 0; s < indices.length; s++) {
                indices[s] = indicesTag.getIntArray(s);
            }
            // read as 0, it would be drawn from up close
            float error = lodTag.contains("error") ? lodTag.getFloat("error") : Float.POSITIVE_INFINITY;
            lods[level] = new MeshLod(indices, error);
        }
        return new Mesh(tag.getString("name"), skinJoints, invBind, submeshes, lods);
    }

    /**
     * Only the positions and triangles of every submesh, as one list: what a collider made of the mesh needs, and all a
     * dedicated server keeps of it. Null for a mesh with no whole triangle.
     */
    @Nullable
    public static CollisionMesh readCollision(CompoundTag tag) {
        if (tag.contains("lods")) {
            return CollisionMesh.of(read(tag)); // some of its vertices may be a coarser level's alone
        }
        ListTag submeshesTag = tag.getList("submeshes", Tag.TAG_COMPOUND);
        float[][] positions = new float[submeshesTag.size()][];
        int[][] indices = new int[submeshesTag.size()][];
        int vertexFloats = 0;
        int indexCount = 0;
        for (int i = 0; i < positions.length; i++) {
            CompoundTag subTag = submeshesTag.getCompound(i);
            positions[i] = FloatPacking.unpack(subTag.getIntArray("pos"));
            indices[i] = subTag.getIntArray("indices");
            vertexFloats += positions[i].length - positions[i].length % 3;
            indexCount += indices[i].length - indices[i].length % 3;
        }
        float[] allPositions = new float[vertexFloats];
        int[] allIndices = new int[indexCount];
        int p = 0;
        int k = 0;
        for (int i = 0; i < positions.length; i++) {
            int base = p / 3;
            int floats = positions[i].length - positions[i].length % 3;
            System.arraycopy(positions[i], 0, allPositions, p, floats);
            p += floats;
            int whole = indices[i].length - indices[i].length % 3;
            for (int t = 0; t < whole; t++) {
                allIndices[k++] = base + indices[i][t];
            }
        }
        return CollisionMesh.of(allPositions, allIndices);
    }
}
