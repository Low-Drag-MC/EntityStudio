package com.lowdragmc.entitystudio.core.physics.gen;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.CollisionGroup;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.Provenance;
import com.lowdragmc.entitystudio.core.physics.ShapeOverlap;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * <b>A physics asset generated from a model</b> (doc 56 §17.5) — UE's {@code FPhysicsAssetUtils::CreateFromSkeletalMesh}:
 * bones too small merged into their parents leaf to root, a body on each bone big enough fitted to the triangles its
 * vertices touch, a constraint from each to its nearest ancestor with a body at the child bone, the bodies kept from
 * colliding with each other or, short of that, the ones overlapping in the bind pose.
 *
 * <p>Ours on top of UE's:
 * <ul>
 *   <li>a constraint's twist axis runs along its child bone, where UE's runs along the bone's own x — a UE rig's bones point
 *       down x, a Blockbench model's keep the model's axes, and a cone about the wrong axis is no cone;</li>
 *   <li>a humanoid's joints come from {@link HumanoidRig}, not three times 45°;</li>
 *   <li>a block model's limbs are siblings under a root with no mesh: where UE makes that root a tiny body for them all to
 *       hang from, they hang from the torso;</li>
 *   <li>{@link GeneratorSettings.ShapeType#BLOCK_PARTS}; boxes boxed in their tightest frame ({@link ShapeFitter});</li>
 *   <li>generating again keeps what was edited by hand ({@link #regenerate}).</li>
 * </ul>
 */
public final class PhysicsAssetGenerator {

    /** The collision group every body starts in when they start not colliding with each other */
    public static final String GROUP = "Generated";

    private PhysicsAssetGenerator() {
    }

    public static PhysicsAsset generate(Skeleton skeleton, List<Mesh> meshes, GeneratorSettings settings) {
        SkinnedGeometry geometry = new SkinnedGeometry(skeleton, meshes);
        PhysicsAsset asset = build(geometry, settings);
        if (asset.bodies.isEmpty() && settings.minBoneSize > 0.01f) {
            // UE tries once more with its MinBoneSize at 1 cm
            GeneratorSettings smaller = settings.copy();
            smaller.minBoneSize = 0.01f;
            asset = build(geometry, smaller);
        }
        return asset;
    }

    /**
     * Generates again over {@code existing}: the generator's bodies and constraints take what it makes now but for the parts
     * edited by hand ({@link Provenance}); bodies and constraints made by hand or by a chain are kept as they are, and the
     * generator's own that it no longer makes go unless edited — a body kept for its edits keeps its joint. The collision
     * groups are the author's: a new body joins the generator's group, the rest stay where they were put.
     */
    public static PhysicsAsset regenerate(PhysicsAsset existing, Skeleton skeleton, List<Mesh> meshes, GeneratorSettings settings) {
        PhysicsAsset fresh = generate(skeleton, meshes, settings);
        PhysicsAsset result = existing.copy();

        List<String> added = new ArrayList<>();
        for (PhysicsBody made : fresh.bodies) {
            PhysicsBody old = result.body(made.bone);
            if (old == null) {
                result.bodies.add(made);
                added.add(made.bone);
            } else if (Provenance.ASSET.equals(old.provenance.source) && !old.provenance.isOverridden(Provenance.SHAPES)) {
                old.shapes.clear();
                made.shapes.forEach(shape -> old.shapes.add(shape.copy()));
            }
        }
        result.bodies.removeIf(old -> Provenance.ASSET.equals(old.provenance.source) && fresh.body(old.bone) == null
                && old.provenance.overrides().isEmpty());

        for (PhysicsConstraint made : fresh.constraints) {
            PhysicsConstraint old = result.constraint(made.name);
            if (old == null) {
                if (result.constraintBetween(made.childBone, made.parentBone) == null) {
                    result.constraints.add(made);
                }
                continue;
            }
            if (!Provenance.ASSET.equals(old.provenance.source)) {
                continue;
            }
            boolean moved = !old.parentBone.equals(made.parentBone) || !old.childBone.equals(made.childBone);
            old.childBone = made.childBone;
            old.parentBone = made.parentBone;
            if (moved || !old.provenance.isOverridden(Provenance.FRAMES)) {
                old.childPosition.set(made.childPosition);
                old.childRotation.set(made.childRotation);
                old.parentPosition.set(made.parentPosition);
                old.parentRotation.set(made.parentRotation);
            }
            copyAngles(made.profile, old.profile, old.provenance);
        }
        // a joint the generator no longer makes goes with its child, unless that child is a body kept for its edits
        result.constraints.removeIf(old -> result.body(old.childBone) == null || result.body(old.parentBone) == null
                || Provenance.ASSET.equals(old.provenance.source) && fresh.constraint(old.name) == null
                && old.provenance.overrides().isEmpty() && fresh.body(old.childBone) != null);

        for (CollisionGroup group : result.collisionGroups) {
            group.bones.removeIf(bone -> result.body(bone) == null);
        }
        if (!fresh.collisionGroups.isEmpty()) {
            CollisionGroup generated = null;
            for (CollisionGroup group : result.collisionGroups) {
                if (group.name.equals(GROUP)) {
                    generated = group;
                }
            }
            if (generated == null) {
                generated = fresh.collisionGroups.get(0).copy();
                generated.bones.clear();
                result.collisionGroups.add(generated);
            }
            for (String bone : added) {
                if (result.groupOf(bone) == null) {
                    generated.bones.add(bone);
                }
            }
        }
        for (var rule : fresh.pairRules) {
            if (result.pairRule(rule.boneA(), rule.boneB()) == null) {
                result.pairRules.add(rule);
            }
        }
        result.pairRules.removeIf(rule -> result.body(rule.boneA()) == null || result.body(rule.boneB()) == null);
        sortBySkeleton(result, skeleton);
        return result;
    }

    private static void copyAngles(ConstraintProfile from, ConstraintProfile to, Provenance provenance) {
        if (!provenance.isOverridden(Provenance.TWIST)) {
            to.twistMotion = from.twistMotion;
            to.lowerTwistLimit = from.lowerTwistLimit;
            to.upperTwistLimit = from.upperTwistLimit;
        }
        if (!provenance.isOverridden(Provenance.SWING1)) {
            to.swing1Motion = from.swing1Motion;
            to.swing1Limit = from.swing1Limit;
        }
        if (!provenance.isOverridden(Provenance.SWING2)) {
            to.swing2Motion = from.swing2Motion;
            to.swing2Limit = from.swing2Limit;
        }
    }

    private static void sortBySkeleton(PhysicsAsset asset, Skeleton skeleton) {
        Comparator<String> byJoint = Comparator.comparingInt(bone -> {
            int index = skeleton.indexOf(bone);
            return index < 0 ? Integer.MAX_VALUE : index;
        });
        asset.bodies.sort(Comparator.comparing(body -> body.bone, byJoint));
        asset.constraints.sort(Comparator.comparing(constraint -> constraint.childBone, byJoint));
    }

    // ---- one pass ---------------------------------------------------------------------------------------------

    private static PhysicsAsset build(SkinnedGeometry g, GeneratorSettings settings) {
        Skeleton skeleton = g.skeleton;
        int n = skeleton.jointCount();

        // UE's leaf-to-root merge: a bone's size is its vertices' half diagonal plus the sizes merged into it
        float[] merged = ownSizes(g, settings.vertexWeighting);
        int[] mergedInto = new int[n];
        Arrays.fill(mergedInto, -1);
        for (int j = n - 1; j >= 0; j--) {
            int parent = skeleton.joint(j).parent();
            if (merged[j] < settings.minBoneSize && merged[j] >= settings.minWeldSize && parent >= 0) {
                merged[parent] += merged[j];
                mergedInto[j] = parent;
            }
        }
        int[] target = new int[n];
        for (int j = 0; j < n; j++) {
            target[j] = mergedInto[j] < 0 ? j : target[mergedInto[j]];
        }

        // UE: two big bodies under one parent make that parent a body however small
        int forcedRoot = -1, firstParent = -1;
        for (int j = 0; j < n; j++) {
            if (merged[j] > settings.minBoneSize) {
                int parent = skeleton.joint(j).parent();
                if (parent < 0) {
                    break;
                }
                if (firstParent < 0) {
                    firstParent = parent;
                } else if (parent == firstParent) {
                    forcedRoot = parent;
                    break;
                }
            }
        }
        BitSet bodies = new BitSet();
        for (int j = 0; j < n; j++) {
            if (settings.bodyForAll || merged[j] > settings.minBoneSize || j == forcedRoot) {
                bodies.set(j);
            }
        }

        Map<Integer, List<PhysicsShape>> fitted = new TreeMap<>();
        for (int j = bodies.nextSetBit(0); j >= 0; j = bodies.nextSetBit(j + 1)) {
            Fitted fit = fit(g, settings, j, bodies, target);
            // a root forced only to hang the rest from, with nothing of its own, is left out: the torso takes its place
            if (fit != null && !(j == forcedRoot && !fit.fromPoints && !settings.bodyForAll)) {
                fitted.put(j, fit.shapes);
            }
        }
        BitSet made = new BitSet();
        fitted.keySet().forEach(made::set);

        PhysicsAsset asset = new PhysicsAsset();
        Matrix4f[] modelFromBone = new Matrix4f[n];
        for (Map.Entry<Integer, List<PhysicsShape>> entry : fitted.entrySet()) {
            PhysicsBody body = new PhysicsBody(skeleton.joint(entry.getKey()).name());
            body.shapes.addAll(entry.getValue());
            body.provenance.source = Provenance.ASSET;
            asset.bodies.add(body);
            modelFromBone[entry.getKey()] = g.boneFromModel[entry.getKey()].invertAffine(new Matrix4f());
        }
        if (asset.bodies.isEmpty()) {
            return asset;
        }

        if (settings.createConstraints) {
            HumanoidRig rig = settings.angularLimits == GeneratorSettings.AngularLimits.HUMANOID
                    ? HumanoidRig.recognise(skeleton) : null;
            int hub = hub(skeleton, made, merged, rig);
            int spineJoints = 0;
            boolean hasNeck = false;
            if (rig != null) {
                for (int j = made.nextSetBit(0); j >= 0; j = made.nextSetBit(j + 1)) {
                    HumanoidRig.Slot slot = rig.slot(j);
                    if (slot != null && slot.part() == HumanoidRig.Part.SPINE && j != hub) {
                        spineJoints++;
                    }
                    hasNeck |= slot != null && slot.part() == HumanoidRig.Part.NECK;
                }
            }
            for (int j = made.nextSetBit(0); j >= 0; j = made.nextSetBit(j + 1)) {
                int parent = bodyAbove(skeleton, made, j);
                if (parent < 0) {
                    if (j == hub || hub < 0) {
                        continue;
                    }
                    parent = hub;
                }
                asset.constraints.add(constraint(skeleton, j, parent, fitted.get(j), modelFromBone[j], rig, spineJoints,
                        hasNeck, settings));
            }
        }

        if (settings.disableCollisionsByDefault) {
            CollisionGroup group = new CollisionGroup();
            group.name = GROUP;
            asset.bodies.forEach(body -> group.bones.add(body.bone));
            asset.collisionGroups.add(group);
        } else {
            keepOverlappingApart(asset, skeleton, modelFromBone);
        }
        return asset;
    }

    /** Each bone's vertices' half diagonal in its own space — UE's {@code CalcBoneInfoLength}. */
    private static float[] ownSizes(SkinnedGeometry g, GeneratorSettings.VertexWeighting weighting) {
        int n = g.skeleton.jointCount();
        float[] min = new float[3 * n], max = new float[3 * n];
        Arrays.fill(min, Float.POSITIVE_INFINITY);
        Arrays.fill(max, Float.NEGATIVE_INFINITY);
        boolean[] any = new boolean[n];
        IntArrayList owners = new IntArrayList();
        Vector3f p = new Vector3f();
        for (int vertex = 0; vertex < g.vertexCount(); vertex++) {
            g.sizedFor(vertex, weighting, owners);
            for (int k = 0; k < owners.size(); k++) {
                int joint = owners.getInt(k);
                g.inBone(vertex, joint, p);
                any[joint] = true;
                for (int c = 0; c < 3; c++) {
                    min[3 * joint + c] = Math.min(min[3 * joint + c], p.get(c));
                    max[3 * joint + c] = Math.max(max[3 * joint + c], p.get(c));
                }
            }
        }
        float[] sizes = new float[n];
        for (int j = 0; j < n; j++) {
            if (any[j]) {
                float x = (max[3 * j] - min[3 * j]) / 2, y = (max[3 * j + 1] - min[3 * j + 1]) / 2, z = (max[3 * j + 2] - min[3 * j + 2]) / 2;
                sizes[j] = (float) Math.sqrt(x * x + y * y + z * z);
            }
        }
        return sizes;
    }

    private record Fitted(List<PhysicsShape> shapes, boolean fromPoints) {
    }

    /** A body's shapes in its bone's space; null when there is nothing to fit a hull to (UE then makes no body). */
    @Nullable
    private static Fitted fit(SkinnedGeometry g, GeneratorSettings settings, int bone, BitSet bodies, int[] target) {
        Skeleton skeleton = g.skeleton;
        BitSet relevant = new BitSet();
        relevant.set(bone);
        if (settings.includeChildBones) {
            // UE: the bone and the bones under it that make no body, stopping at those that do
            for (int j = bone + 1; j < skeleton.jointCount(); j++) {
                int parent = skeleton.joint(j).parent();
                if (parent >= 0 && relevant.get(parent) && !bodies.get(j)) {
                    relevant.set(j);
                }
            }
        }
        GeneratorSettings.ShapeType type = settings.shapeType;
        boolean hulls = type == GeneratorSettings.ShapeType.CONVEX || type == GeneratorSettings.ShapeType.MULTI_CONVEX;
        SkinnedGeometry.Points points = null;
        if (settings.useTriangles || hulls) {
            points = g.trianglesOf(relevant, bone, settings.vertexWeighting);
        }
        if (points == null || points.count() == 0) {
            BitSet own = new BitSet();
            for (int j = 0; j < skeleton.jointCount(); j++) {
                if (target[j] == bone) {
                    own.set(j);
                }
            }
            points = g.verticesOf(own, bone, settings.vertexWeighting);
        }
        int count = points.count();
        ShapeFitter.Box box = ShapeFitter.box(points.points(), count, points.triangles(), settings.orientToVertices);
        List<PhysicsShape> shapes = switch (type) {
            case BOX, CAPSULE, SPHERE -> List.of(ShapeFitter.primitive(type, box));
            case CONVEX -> count == 0 ? null : List.of(ShapeFitter.convex(points.points(), count, settings.maxHullVertices, box));
            case MULTI_CONVEX -> count == 0 ? null
                    : ShapeFitter.multiConvex(points.points(), count, settings.hullCount, settings.maxHullVertices, box);
            case BLOCK_PARTS -> blockParts(g, bone, relevant, box);
        };
        if (shapes == null) {
            return null;
        }
        if (shapes.size() > 1) {
            for (int i = 0; i < shapes.size(); i++) {
                shapes.get(i).name = (type == GeneratorSettings.ShapeType.BLOCK_PARTS ? "part " : "hull ") + (i + 1);
            }
        }
        return new Fitted(shapes, count > 0);
    }

    /** A box per connected piece the body's bones weigh on most; none such, the body's one box. */
    private static List<PhysicsShape> blockParts(SkinnedGeometry g, int bone, BitSet relevant, ShapeFitter.Box whole) {
        List<PhysicsShape> shapes = new ArrayList<>();
        for (int piece = 0; piece < g.pieceCount; piece++) {
            int owner = g.pieceOwner(piece);
            if (owner >= 0 && relevant.get(owner)) {
                SkinnedGeometry.Points points = g.piece(piece, bone);
                ShapeFitter.Box box = ShapeFitter.box(points.points(), points.count(), points.triangles(), true);
                shapes.add(ShapeFitter.primitive(GeneratorSettings.ShapeType.BOX, box));
            }
        }
        if (shapes.isEmpty()) {
            shapes.add(ShapeFitter.primitive(GeneratorSettings.ShapeType.BOX, whole));
        }
        return shapes;
    }

    private static int bodyAbove(Skeleton skeleton, BitSet bodies, int joint) {
        for (int at = skeleton.joint(joint).parent(); at >= 0; at = skeleton.joint(at).parent()) {
            if (bodies.get(at)) {
                return at;
            }
        }
        return -1;
    }

    /**
     * What the top-level bodies hang from when there is more than one: a humanoid's torso, otherwise the biggest. -1 for
     * one top-level body, which is the root.
     */
    private static int hub(Skeleton skeleton, BitSet bodies, float[] sizes, @Nullable HumanoidRig rig) {
        List<Integer> top = new ArrayList<>();
        for (int j = bodies.nextSetBit(0); j >= 0; j = bodies.nextSetBit(j + 1)) {
            if (bodyAbove(skeleton, bodies, j) < 0) {
                top.add(j);
            }
        }
        if (top.size() < 2) {
            return -1;
        }
        if (rig != null) {
            for (int j : top) {
                HumanoidRig.Slot slot = rig.slot(j);
                if (slot != null && (slot.part() == HumanoidRig.Part.HIPS || slot.part() == HumanoidRig.Part.SPINE)) {
                    return j;
                }
            }
        }
        int best = top.get(0);
        for (int j : top) {
            if (sizes[j] > sizes[best]) {
                best = j;
            }
        }
        return best;
    }

    private static PhysicsConstraint constraint(Skeleton skeleton, int child, int parent, List<PhysicsShape> childShapes,
                                                Matrix4f childModelFromBone, @Nullable HumanoidRig rig, int spineJoints,
                                                boolean hasNeck, GeneratorSettings settings) {
        Matrix4f scratch = new Matrix4f();
        Matrix4f childBind = skeleton.bindComponentTransform(child, new Matrix4f(), scratch);
        Matrix4f parentBind = skeleton.bindComponentTransform(parent, new Matrix4f(), scratch);
        Vector3f origin = childBind.getTranslation(new Vector3f());
        Vector3f along = direction(skeleton, child, parent, origin, childShapes, childModelFromBone);

        HumanoidRig.JointSpec spec = rig != null ? rig.joint(child, along, spineJoints, hasNeck) : null;
        Vector3f x, z;
        if (spec != null) {
            x = new Vector3f(spec.twistAxis()).normalize();
            z = new Vector3f(spec.swing1Axis());
        } else {
            x = new Vector3f(along).normalize();
            Vector3f reference = Math.abs(x.y) < 0.9f ? new Vector3f(0, 1, 0) : new Vector3f(0, 0, 1);
            z = x.cross(reference, new Vector3f());
        }
        Vector3f y = z.cross(x, new Vector3f()).normalize();
        z = x.cross(y, new Vector3f()).normalize();
        Quaternionf frame = new Quaternionf().setFromNormalized(new Matrix3f(x, y, z));

        PhysicsConstraint constraint = new PhysicsConstraint(skeleton.joint(child).name(), skeleton.joint(parent).name());
        childBind.getNormalizedRotation(constraint.childRotation).conjugate().mul(frame).normalize();
        parentBind.getNormalizedRotation(constraint.parentRotation).conjugate().mul(frame).normalize();
        parentBind.invertAffine(scratch).transformPosition(origin, constraint.parentPosition);

        ConstraintProfile profile = constraint.profile;
        if (spec != null) {
            profile.twistMotion = spec.twist();
            profile.lowerTwistLimit = spec.lowerTwist();
            profile.upperTwistLimit = spec.upperTwist();
            profile.swing1Motion = spec.swing1();
            profile.swing1Limit = spec.swing1Limit();
            profile.swing2Motion = spec.swing2();
            profile.swing2Limit = spec.swing2Limit();
        } else {
            JointMotion motion = GeneratorSettings.motionOf(settings.angularLimits);
            profile.angularMotion(motion, motion, motion);
            profile.lowerTwistLimit = -settings.defaultLimit;
            profile.upperTwistLimit = settings.defaultLimit;
            profile.swing1Limit = settings.defaultLimit;
            profile.swing2Limit = settings.defaultLimit;
        }
        // UE disables the pair in its table; here it is the constraint's own switch, which shows where it comes from
        profile.disableCollision = true;
        constraint.provenance.source = Provenance.ASSET;
        return constraint;
    }

    /**
     * Which way the child body runs from its joint, model space: to its shapes' middle, else to its bone's child, else on
     * from its parent body, else up.
     */
    private static Vector3f direction(Skeleton skeleton, int child, int parent, Vector3f origin, List<PhysicsShape> shapes,
                                      Matrix4f modelFromBone) {
        Vector3f middle = new Vector3f();
        float total = 0;
        for (PhysicsShape shape : shapes) {
            float weight = Math.max(shape.volume(), 1.0e-9f);
            middle.fma(weight, modelFromBone.transformPosition(shape.center, new Vector3f()));
            total += weight;
        }
        Vector3f along = middle.div(total).sub(origin);
        if (along.length() > 1.0e-4f) {
            return along;
        }
        Matrix4f m = new Matrix4f(), scratch = new Matrix4f();
        for (int j = child + 1; j < skeleton.jointCount(); j++) {
            if (skeleton.joint(j).parent() == child) {
                along = skeleton.bindComponentTransform(j, m, scratch).getTranslation(new Vector3f()).sub(origin);
                if (along.length() > 1.0e-4f) {
                    return along;
                }
            }
        }
        along = origin.sub(skeleton.bindComponentTransform(parent, m, scratch).getTranslation(new Vector3f()), new Vector3f());
        return along.length() > 1.0e-4f ? along : new Vector3f(0, 1, 0);
    }

    /** UE's last pass: every pair of bodies overlapping in the bind pose stops colliding. */
    private static void keepOverlappingApart(PhysicsAsset asset, Skeleton skeleton, Matrix4f[] modelFromBone) {
        List<PhysicsBody> bodies = asset.bodies;
        for (int i = 0; i < bodies.size(); i++) {
            Matrix4f a = modelFromBone[skeleton.indexOf(bodies.get(i).bone)];
            for (int k = i + 1; k < bodies.size(); k++) {
                Matrix4f b = modelFromBone[skeleton.indexOf(bodies.get(k).bone)];
                if (overlap(bodies.get(i), a, bodies.get(k), b)) {
                    asset.setPairRule(bodies.get(i).bone, bodies.get(k).bone, false);
                }
            }
        }
    }

    private static boolean overlap(PhysicsBody a, Matrix4f aToModel, PhysicsBody b, Matrix4f bToModel) {
        for (PhysicsShape sa : a.shapes) {
            for (PhysicsShape sb : b.shapes) {
                if (ShapeOverlap.overlaps(sa, aToModel, sb, bToModel)) {
                    return true;
                }
            }
        }
        return false;
    }
}
