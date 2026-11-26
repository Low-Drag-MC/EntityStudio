package com.lowdragmc.entitystudio.core.cloth;

import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.util.Rotations;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;

/**
 * A physics asset's shapes as cloth colliders — UE's {@code ExtractPhysicsAssetCollision} plus the per-frame placement of
 * {@code FClothingSimulationCollider}: each shape where its bone is now, carried into simulation space,
 * {@code modelToSim × bone × T(center) × R(rotation)} (the same placement as {@code SkinBounds.addBodies}). Sizes take
 * the frame's scale, read off its X axis as UE does.
 *
 * <p>As UE, a body's or shape's collision switch is not consulted: the physics asset is the cloth's collision proxy.
 * Unlike UE, a body whose bone the rig has not got is left out rather than fixed at the model's origin (UE's
 * {@code bSkipMissingBones = false} on the skeletal mesh path; its second generation skips them).
 */
public final class ClothColliderSource {

    private final PhysicsAsset asset;
    private final PhysicsShape[] shapes;
    private final String[] bones;
    private final ClothConvex[] hulls;
    private int[] boneOf = new int[0];
    private ClothBones bound;

    private final Matrix4f frame = new Matrix4f();
    private final Quaternionf turn = new Quaternionf();

    public ClothColliderSource(PhysicsAsset asset) {
        this(asset, false);
    }

    /**
     * @param roundOnly only the spheres, capsules and tapered capsules, as UE takes another component's physics asset
     *                  for its cloth ({@code FClothCollisionSource::ExtractCollisions},
     *                  {@code SkeletalMeshComponentPhysics.cpp:173-292}): no boxes, no hulls
     */
    public ClothColliderSource(PhysicsAsset asset, boolean roundOnly) {
        this.asset = asset;
        int count = 0;
        for (PhysicsBody body : asset.bodies) {
            for (PhysicsShape shape : body.shapes) {
                count += !roundOnly || round(shape) ? 1 : 0;
            }
        }
        shapes = new PhysicsShape[count];
        bones = new String[count];
        hulls = new ClothConvex[count];
        int i = 0;
        for (PhysicsBody body : asset.bodies) {
            for (PhysicsShape shape : body.shapes) {
                if (roundOnly && !round(shape)) {
                    continue;
                }
                shapes[i] = shape;
                bones[i] = body.bone;
                if (shape.kind == PhysicsShape.Kind.CONVEX) {
                    hulls[i] = ClothConvex.of(shape.convexPoints, shape.convexTriangles);
                }
                i++;
            }
        }
    }

    private static boolean round(PhysicsShape shape) {
        return shape.kind == PhysicsShape.Kind.SPHERE
                || shape.kind == PhysicsShape.Kind.CAPSULE
                || shape.kind == PhysicsShape.Kind.TAPERED_CAPSULE;
    }

    public PhysicsAsset asset() {
        return asset;
    }

    /** How many places it fills each frame: one a shape. */
    public int shapeCount() {
        return shapes.length;
    }

    /** Looks the bodies' bones up; again only when the bones themselves are another set. */
    public void bind(ClothBones bones) {
        if (bones == bound && boneOf.length == shapes.length) {
            return;
        }
        bound = bones;
        boneOf = new int[shapes.length];
        for (int i = 0; i < shapes.length; i++) {
            boneOf[i] = bones.indexOf(this.bones[i]);
        }
    }

    /**
     * Adds every shape, where its bone is now, to {@code out}: one place each, every frame, so a collider is the same
     * shape from frame to frame. A shape that is not there this frame — its bone scaled away to hide the part, or a bone
     * the rig has not got — keeps its place empty.
     */
    public void place(ClothBones bones, Matrix4fc modelToSim, ClothColliders out) {
        bind(bones);
        for (int i = 0; i < shapes.length; i++) {
            int bone = boneOf[i];
            PhysicsShape shape = shapes[i];
            if (bone < 0 || (shape.kind == PhysicsShape.Kind.CONVEX && hulls[i] == null)) {
                out.skip();
                continue;
            }
            modelToSim.mul(bones.matrix(bone), frame).translate(shape.center).rotate(shape.rotation);
            // before the rotation is read: a frame that no longer spans space has none, and working one out allocates
            if (!Rotations.whole(frame)) {
                out.skip(); // scaled away: a hidden part has no shape
                continue;
            }
            Rotations.of(frame, turn);
            float scale = (float)
                    Math.sqrt(frame.m00() * frame.m00() + frame.m01() * frame.m01() + frame.m02() * frame.m02());
            if (!Float.isFinite(scale)) {
                out.skip();
                continue;
            }
            float px = frame.m30(), py = frame.m31(), pz = frame.m32();
            switch (shape.kind) {
                case SPHERE -> out.addSphere(px, py, pz, turn.x, turn.y, turn.z, turn.w, shape.radius * scale);
                case CAPSULE ->
                    out.addCapsule(
                            px, py, pz, turn.x, turn.y, turn.z, turn.w, shape.radius * scale, shape.halfHeight * scale);
                case BOX ->
                    out.addBox(
                            px,
                            py,
                            pz,
                            turn.x,
                            turn.y,
                            turn.z,
                            turn.w,
                            shape.halfExtents.x * scale,
                            shape.halfExtents.y * scale,
                            shape.halfExtents.z * scale);
                case CONVEX -> out.addConvex(px, py, pz, turn.x, turn.y, turn.z, turn.w, hulls[i], scale);
                case TAPERED_CAPSULE -> addTapered(shape, scale, px, py, pz, out);
            }
        }
    }

    /**
     * UE's two steps for a tapered capsule: {@code ExtractPhysicsAssetCollision} ({@code
     * ChaosClothingSimulationCollider.cpp:623-669}) — extruded, else a sphere of the larger radius when it has no length
     * and pushes both ways, else two spheres and a connection — then the connection made geometry ({@code :146-207}): no
     * length and both ways a sphere, the same radius at both ends and both ways a capsule, anything else a tapered capsule.
     * The thresholds are UE's in centimetres, in blocks.
     */
    private void addTapered(PhysicsShape shape, float scale, float px, float py, float pz, ClothColliders out) {
        float top = shape.radius * scale, bottom = shape.bottomRadius * scale, h = shape.halfHeight * scale;
        if (shape.extruded()) {
            out.addExtrudedTaperedCapsule(
                    px, py, pz, turn.x, turn.y, turn.z, turn.w, top, bottom, h, shape.halfWidth * scale);
            return;
        }
        boolean oneSided = shape.pushesOneSide();
        float largest = Math.max(top, bottom);
        // Length == 0, then the connection's half axis squared under SMALL_NUMBER cm²
        if (!oneSided && (shape.halfHeight == 0 || h * h < 1.0e-12f)) {
            out.addSphere(px, py, pz, turn.x, turn.y, turn.z, turn.w, largest);
        } else if (!oneSided && largest - Math.min(top, bottom) < 1.0e-6f) {
            out.addCapsule(px, py, pz, turn.x, turn.y, turn.z, turn.w, largest, h);
        } else {
            out.addTaperedCapsule(px, py, pz, turn.x, turn.y, turn.z, turn.w, top, bottom, h, oneSided);
        }
    }
}
