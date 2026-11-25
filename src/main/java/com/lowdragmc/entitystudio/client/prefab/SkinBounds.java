package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import java.util.Map;
import java.util.WeakHashMap;
import org.joml.Matrix4f;

/**
 * Where a skinned mesh draws ({@link SkinnedMeshDrawer#bounds}): Unreal's two answers for one, the physics asset's
 * bodies where their bones are, or the mesh's own box moved with its root. On the render thread.
 */
final class SkinBounds {

    /** Which of a mesh's joints each body of a physics asset hangs on, -1 for none: made again for another asset. */
    private record Joints(PhysicsAsset asset, int bodies, int[] ofBody) {}

    private static final Map<Mesh, Joints> JOINTS = new WeakHashMap<>();
    private static final Matrix4f SHAPE = new Matrix4f();

    private SkinBounds() {}

    /**
     * Unreal's {@code UPhysicsAsset::CalcAABB}: every body set to Consider for Bounds — every body, with {@code all}
     * ({@code bConsiderAllBodiesForBounds}) — whose bone is one of the mesh's joints, each shape where the bone is now.
     * False when none is.
     */
    static boolean addBodies(Mesh mesh, PhysicsAsset asset, Matrix4f[] bones, boolean all, RenderBox out) {
        int[] ofBody = jointsOf(mesh, asset);
        boolean any = false;
        for (int i = 0; i < ofBody.length && i < asset.bodies.size(); i++) {
            PhysicsBody body = asset.bodies.get(i);
            int joint = ofBody[i];
            if (joint < 0 || joint >= bones.length || !(all || body.considerForBounds)) {
                continue;
            }
            for (PhysicsShape shape : body.shapes) {
                SHAPE.set(bones[joint]).translate(shape.center).rotate(shape.rotation);
                switch (shape.kind) {
                    case SPHERE -> out.addBall(SHAPE, 0, 0, 0, shape.radius);
                    case BOX ->
                        out.add(
                                SHAPE,
                                -shape.halfExtents.x,
                                -shape.halfExtents.y,
                                -shape.halfExtents.z,
                                shape.halfExtents.x,
                                shape.halfExtents.y,
                                shape.halfExtents.z);
                    // along its own Y (EsShape)
                    case CAPSULE ->
                        out.add(
                                SHAPE,
                                -shape.radius,
                                -shape.halfHeight - shape.radius,
                                -shape.radius,
                                shape.radius,
                                shape.halfHeight + shape.radius,
                                shape.radius);
                    case CONVEX -> addPoints(shape.convexPoints, out);
                    // UE's FKTaperedCapsuleElem::CalcAABB counts it too; this box is the shape's own, each end's
                    // radius on its end and the width across X, where UE's adds both radii to opposite corners
                    case TAPERED_CAPSULE -> {
                        float across = Math.max(shape.radius, shape.bottomRadius);
                        out.add(
                                SHAPE,
                                -across - shape.halfWidth,
                                -shape.halfHeight - shape.bottomRadius,
                                -across,
                                across + shape.halfWidth,
                                shape.halfHeight + shape.radius,
                                across);
                    }
                }
                any = true;
            }
        }
        return any;
    }

    private static void addPoints(float[] points, RenderBox out) {
        if (points.length < 3) {
            return;
        }
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (int i = 0; i + 2 < points.length; i += 3) {
            minX = Math.min(minX, points[i]);
            minY = Math.min(minY, points[i + 1]);
            minZ = Math.min(minZ, points[i + 2]);
            maxX = Math.max(maxX, points[i]);
            maxY = Math.max(maxY, points[i + 1]);
            maxZ = Math.max(maxZ, points[i + 2]);
        }
        out.add(SHAPE, minX, minY, minZ, maxX, maxY, maxZ);
    }

    private static int[] jointsOf(Mesh mesh, PhysicsAsset asset) {
        Joints known = JOINTS.get(mesh);
        if (known != null && known.asset() == asset && known.bodies() == asset.bodies.size()) {
            return known.ofBody();
        }
        int[] ofBody = new int[asset.bodies.size()];
        for (int i = 0; i < ofBody.length; i++) {
            ofBody[i] = jointOf(mesh, asset.bodies.get(i).bone);
        }
        JOINTS.put(mesh, new Joints(asset, ofBody.length, ofBody));
        return ofBody;
    }

    private static int jointOf(Mesh mesh, String name) {
        for (int j = 0; j < mesh.skinJointCount(); j++) {
            if (mesh.skinJointName(j).equals(name)) {
                return j;
            }
        }
        return -1;
    }

    /**
     * Unreal's fallback: the mesh's box as imported (its bind pose), carried as its root joint carries the bind pose
     * now ({@code RootOffset}, and the whole of {@code TransformBy(LocalToWorld)}: a turned or scaled rig turns and
     * scales it), as a ball round it — a body turned on its side, swimming or lying, leaves its standing box, and a
     * ball turned is still itself. The root is the component's Root Bone when it is one of the joints, else the first
     * joint, as Unreal's is the reference skeleton's first bone.
     */
    static void addMoved(SkinnedMeshRendererComponent component, Mesh mesh, Matrix4f[] bones, RenderBox out) {
        float[] box = mesh.bounds();
        int joint = rootJoint(component, mesh);
        float cx = (box[0] + box[3]) / 2, cy = (box[1] + box[4]) / 2, cz = (box[2] + box[5]) / 2;
        float radius = (float) Math.sqrt((box[3] - box[0]) * (box[3] - box[0])
                        + (box[4] - box[1]) * (box[4] - box[1])
                        + (box[5] - box[2]) * (box[5] - box[2]))
                / 2;
        if (joint < bones.length && joint < mesh.skinJointCount()) {
            out.addBall(PALETTE.set(bones[joint]).mul(mesh.inverseBind(joint)), cx, cy, cz, radius);
        } else {
            out.addBall(IDENTITY, cx, cy, cz, radius);
        }
    }

    /** The joint a mesh's bind box is carried by, kept per mesh for the root it was asked with. */
    private record Root(String name, int joint) {}

    private static final Map<Mesh, Root> ROOTS = new WeakHashMap<>();
    private static final Matrix4f PALETTE = new Matrix4f();
    private static final Matrix4f IDENTITY = new Matrix4f();

    /** The joint a mesh's bind box — and a box of its own (RenderBounds) — is carried by. */
    static int rootJoint(SkinnedMeshRendererComponent component, Mesh mesh) {
        ESObject owner = component.owner();
        ESObject root = owner == null ? null : component.rootBone().resolve(owner.root());
        String name = root == null ? "" : root.name();
        Root known = ROOTS.get(mesh);
        if (known == null || !known.name().equals(name)) {
            int joint = name.isEmpty() ? -1 : jointOf(mesh, name);
            known = new Root(name, Math.max(joint, 0));
            ROOTS.put(mesh, known);
        }
        return known.joint();
    }
}
