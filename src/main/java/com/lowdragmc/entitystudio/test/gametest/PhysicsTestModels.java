package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

/**
 * Models built in code for the physics asset tests (doc 56 §17.8, 2a): a block humanoid the way Blockbench exports one —
 * limbs as siblings under a root with no mesh, each a cuboid of its own vertices per face — and a braid of small cuboids
 * hanging from a head. Pixels of a sixteenth of a block; the humanoid faces +Z, its right toward -X.
 */
public final class PhysicsTestModels {

    private static final float PX = 1 / 16f;

    /** A skeleton and its one skinned mesh. */
    public record Model(Skeleton skeleton, Mesh mesh) {
        public List<Mesh> meshes() {
            return List.of(mesh);
        }
    }

    private PhysicsTestModels() {}

    /** Steve's proportions: torso, head, arms hanging at the sides, legs, all under a bare root. */
    public static Model blockHumanoid() {
        Builder b = new Builder();
        int root = b.joint("root", -1, 0, 0, 0);
        int body = b.joint("body", root, 0, 12, 0);
        int head = b.joint("head", root, 0, 24, 0);
        int rightArm = b.joint("rightArm", root, -6, 22, 0);
        int leftArm = b.joint("leftArm", root, 6, 22, 0);
        int rightLeg = b.joint("rightLeg", root, -2, 12, 0);
        int leftLeg = b.joint("leftLeg", root, 2, 12, 0);
        b.cuboid(body, -4, 12, -2, 4, 24, 2);
        b.cuboid(head, -4, 24, -4, 4, 32, 4);
        b.cuboid(rightArm, -8, 12, -2, -4, 24, 2);
        b.cuboid(leftArm, 4, 12, -2, 8, 24, 2);
        b.cuboid(rightLeg, -4, 0, -2, 0, 12, 2);
        b.cuboid(leftLeg, 0, 0, -2, 4, 12, 2);
        return b.build("block_humanoid");
    }

    /** A head with a braid of five 2×3×2 cuboids hanging from its back, each on a bone of its own. */
    public static Model braid() {
        Builder b = new Builder();
        int head = b.joint("head", -1, 0, 24, 0);
        b.cuboid(head, -4, 24, -4, 4, 32, 4);
        int parent = head;
        float top = 26;
        for (int i = 1; i <= 5; i++) {
            parent = b.joint("braid_" + i, parent, 0, top, -5);
            b.cuboid(parent, -1, top - 3, -6, 1, top, -4);
            top -= 3;
        }
        return b.build("braid");
    }

    /**
     * The braid's head on a torso with a cape of three plates hanging off its back, between it and the braid: the torso
     * fitted around the cape too reaches back to the braid; around itself alone, it is clear of it.
     */
    public static Model braidAndCape() {
        Builder b = new Builder();
        int root = b.joint("root", -1, 0, 0, 0);
        int body = b.joint("body", root, 0, 12, 0);
        b.cuboid(body, -4, 12, -2, 4, 24, 2);
        int head = b.joint("head", root, 0, 24, 0);
        b.cuboid(head, -4, 24, -4, 4, 32, 4);
        int parent = head;
        float top = 26;
        for (int i = 1; i <= 5; i++) {
            parent = b.joint("braid_" + i, parent, 0, top, -9);
            b.cuboid(parent, -1, top - 3, -10, 1, top, -8);
            top -= 3;
        }
        parent = body;
        top = 24;
        for (int i = 1; i <= 3; i++) {
            parent = b.joint("cape_" + i, parent, 0, top, -6);
            b.cuboid(parent, -4, top - 4, -9, 4, top, -3);
            top -= 4;
        }
        return b.build("braid_and_cape");
    }

    /**
     * {@code plain} as a Mixamo export has it: every bone under an {@code Armature} turned by {@code turn} and scaled by
     * {@code scale}, its translation in the armature's units — each bone where it was, its frame turned and scaled with the
     * armature, the mesh the same. {@code plain}'s bones must be unturned, as this class builds them.
     */
    public static Model underArmature(Model plain, Quaternionfc turn, float scale) {
        return rebuilt(plain, turn, scale, null, 1);
    }

    /** {@link #underArmature}, with {@code bone} scaled in its own bind pose too: a joint between two scales. */
    public static Model underArmature(Model plain, Quaternionfc turn, float scale, String bone, float boneScale) {
        return rebuilt(plain, turn, scale, bone, boneScale);
    }

    /** {@code plain} with {@code bone} scaled in its own bind pose and its children with it, each where it was. */
    public static Model withBoneScaled(Model plain, String bone, float scale) {
        return rebuilt(plain, null, 1, bone, scale);
    }

    private static Model rebuilt(
            Model plain,
            @Nullable Quaternionfc armatureTurn,
            float armatureScale,
            @Nullable String scaledBone,
            float boneScale) {
        Skeleton source = plain.skeleton();
        int offset = armatureTurn != null ? 1 : 0;
        int n = source.jointCount() + offset;
        Joint[] joints = new Joint[n];
        Matrix4f[] world = new Matrix4f[n];
        LocalPose bind = new LocalPose(n);
        bind.identity();
        if (armatureTurn != null) {
            joints[0] = new Joint("Armature", -1);
            world[0] = new Matrix4f().rotation(armatureTurn).scale(armatureScale);
            bind.setRotation(0, armatureTurn.x(), armatureTurn.y(), armatureTurn.z(), armatureTurn.w());
            bind.setScale(0, armatureScale, armatureScale, armatureScale);
        }
        Matrix4f scratch = new Matrix4f();
        for (int j = 0; j < source.jointCount(); j++) {
            int parent = source.joint(j).parent();
            int at = j + offset;
            int newParent = parent >= 0 ? parent + offset : offset - 1;
            joints[at] = new Joint(source.joint(j).name(), newParent);
            Vector3f pivot =
                    source.bindComponentTransform(j, new Matrix4f(), scratch).getTranslation(new Vector3f());
            Matrix4f parentWorld = newParent < 0 ? new Matrix4f() : world[newParent];
            Vector3f local = parentWorld.invertAffine(new Matrix4f()).transformPosition(pivot, new Vector3f());
            float k = source.joint(j).name().equals(scaledBone) ? boneScale : 1;
            bind.setTranslation(at, local.x, local.y, local.z);
            bind.setScale(at, k, k, k);
            world[at] = new Matrix4f(parentWorld).translate(local).scale(k);
        }
        Skeleton skeleton = new Skeleton(joints, bind);
        Mesh mesh = plain.mesh();
        String[] names = new String[mesh.skinJointCount()];
        Matrix4f[] inverseBinds = new Matrix4f[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = mesh.skinJointName(i);
            inverseBinds[i] = world[skeleton.indexOf(names[i])].invertAffine(new Matrix4f());
        }
        SubMesh[] submeshes = new SubMesh[mesh.submeshCount()];
        for (int i = 0; i < submeshes.length; i++) {
            submeshes[i] = mesh.submesh(i);
        }
        return new Model(skeleton, new Mesh(mesh.name(), names, inverseBinds, submeshes));
    }

    /** Joints at model-space pivots in pixels, unturned (as Blockbench's), and cuboids weighted wholly to one each. */
    private static final class Builder {
        private final List<Joint> joints = new ArrayList<>();
        private final List<float[]> pivots = new ArrayList<>();
        private final FloatArrayList positions = new FloatArrayList();
        private final FloatArrayList normals = new FloatArrayList();
        private final IntArrayList owners = new IntArrayList();
        private final IntArrayList indices = new IntArrayList();

        int joint(String name, int parent, float x, float y, float z) {
            joints.add(new Joint(name, parent));
            pivots.add(new float[] {x * PX, y * PX, z * PX});
            return joints.size() - 1;
        }

        /** Six faces of four vertices each, their own normals, as an exporter writes a cube. */
        void cuboid(int joint, float x0, float y0, float z0, float x1, float y1, float z1) {
            float[] lo = {x0 * PX, y0 * PX, z0 * PX}, hi = {x1 * PX, y1 * PX, z1 * PX};
            for (int axis = 0; axis < 3; axis++) {
                for (int side = 0; side < 2; side++) {
                    int u = (axis + 1) % 3, v = (axis + 2) % 3;
                    int base = positions.size() / 3;
                    float[][] corners = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};
                    for (float[] corner : corners) {
                        float[] p = new float[3];
                        p[axis] = side == 0 ? lo[axis] : hi[axis];
                        p[u] = corner[0] == 0 ? lo[u] : hi[u];
                        p[v] = corner[1] == 0 ? lo[v] : hi[v];
                        positions.add(p[0]);
                        positions.add(p[1]);
                        positions.add(p[2]);
                        float[] n = new float[3];
                        n[axis] = side == 0 ? -1 : 1;
                        normals.add(n[0]);
                        normals.add(n[1]);
                        normals.add(n[2]);
                        owners.add(joint);
                    }
                    // wound outward: counter-clockwise seen from the side the normal points to
                    if (side == 1) {
                        indices.addAll(IntArrayList.of(base, base + 1, base + 2, base, base + 2, base + 3));
                    } else {
                        indices.addAll(IntArrayList.of(base, base + 2, base + 1, base, base + 3, base + 2));
                    }
                }
            }
        }

        Model build(String name) {
            int n = joints.size();
            LocalPose bind = new LocalPose(n);
            bind.identity();
            for (int j = 0; j < n; j++) {
                float[] p = pivots.get(j);
                int parent = joints.get(j).parent();
                float[] q = parent < 0 ? new float[3] : pivots.get(parent);
                bind.setTranslation(j, p[0] - q[0], p[1] - q[1], p[2] - q[2]);
            }
            Skeleton skeleton = new Skeleton(joints.toArray(Joint[]::new), bind);

            String[] names = new String[n];
            Matrix4f[] inverseBinds = new Matrix4f[n];
            for (int j = 0; j < n; j++) {
                names[j] = joints.get(j).name();
                float[] p = pivots.get(j);
                inverseBinds[j] = new Matrix4f().translation(-p[0], -p[1], -p[2]);
            }
            int vertices = positions.size() / 3;
            byte[] skin = new byte[4 * vertices];
            float[] weights = new float[4 * vertices];
            for (int i = 0; i < vertices; i++) {
                skin[4 * i] = (byte) owners.getInt(i);
                weights[4 * i] = 1;
            }
            SubMesh sub = new SubMesh(
                    0,
                    positions.toFloatArray(),
                    normals.toFloatArray(),
                    new float[2 * vertices],
                    null,
                    skin,
                    weights,
                    indices.toIntArray());
            return new Model(skeleton, new Mesh(name, names, inverseBinds, new SubMesh[] {sub}));
        }
    }
}
