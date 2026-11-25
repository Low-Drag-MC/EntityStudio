package com.lowdragmc.entitystudio.core.physics.gen;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.CollisionGroup;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetEdits;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.Provenance;
import com.lowdragmc.entitystudio.core.physics.ShapeOverlap;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A physics asset generated from a model (doc 56 §17.5) — UE's {@code FPhysicsAssetUtils::CreateFromSkeletalMesh}:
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

    private PhysicsAssetGenerator() {}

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
    public static PhysicsAsset regenerate(
            PhysicsAsset existing, Skeleton skeleton, List<Mesh> meshes, GeneratorSettings settings) {
        PhysicsAsset fresh = generate(skeleton, meshes, settings);
        PhysicsAsset result = existing.copy();

        List<String> added = new ArrayList<>();
        for (PhysicsBody made : fresh.bodies) {
            PhysicsBody old = result.body(made.bone);
            if (old == null) {
                result.bodies.add(made);
                added.add(made.bone);
            } else if ((Provenance.ASSET.equals(old.provenance.source) || Provenance.BONE.equals(old.provenance.source))
                    && !old.provenance.isOverridden(Provenance.SHAPES)) {
                old.shapes.clear();
                made.shapes.forEach(shape -> old.shapes.add(shape.copy()));
            }
        }
        // a body asked for by name (BONE) stays whether or not this pass would make one
        result.bodies.removeIf(old -> Provenance.ASSET.equals(old.provenance.source)
                && fresh.body(old.bone) == null
                && old.provenance.overrides().isEmpty());

        // the generator's joints this pass makes again, by name — or, renamed by hand, by the bodies they join
        Set<PhysicsConstraint> remade = Collections.newSetFromMap(new IdentityHashMap<>());
        for (PhysicsConstraint made : fresh.constraints) {
            PhysicsConstraint old = result.constraint(made.name);
            if (old == null) {
                PhysicsConstraint between = result.constraintBetween(made.childBone, made.parentBone);
                if (between == null) {
                    result.constraints.add(made);
                    remade.add(made);
                    continue;
                }
                if (fresh.constraint(between.name) != null) {
                    continue;
                }
                old = between;
            }
            if (!Provenance.ASSET.equals(old.provenance.source)) {
                continue;
            }
            remade.add(old);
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
        result.constraints.removeIf(old -> result.body(old.childBone) == null
                || result.body(old.parentBone) == null
                || Provenance.ASSET.equals(old.provenance.source)
                        && !remade.contains(old)
                        && old.provenance.overrides().isEmpty()
                        && fresh.body(old.childBone) != null);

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

    /**
     * UE's {@code CreateCollisionsFromBones} — the editor's Add Bodies and Re-generate Bodies: bodies fitted on exactly these
     * bones, however small, in the rig's order. A bone with no body gets one, kept out of collision with the rest as generated
     * bodies start, and joined when the settings make joints ({@link #join}). A bone with a body has its shapes fitted again
     * — asked for by name, so even shapes edited by hand: that is what generating it again means. A bone with nothing of its
     * own to fit to is left as it was: no new body, an existing body's shapes kept (UE).
     *
     * <p>What it fits is the author's choice of bone ({@link Provenance#BONE}): generating the whole asset again refits it
     * but never takes it away, though that pass would make no body there (it is smaller than the smallest).
     */
    public static PhysicsAsset generateBones(
            PhysicsAsset existing,
            Skeleton skeleton,
            List<Mesh> meshes,
            GeneratorSettings settings,
            Collection<String> bones) {
        SkinnedGeometry g = new SkinnedGeometry(skeleton, meshes);
        PhysicsAsset result = existing.copy();
        int n = skeleton.jointCount();
        BitSet bodies = new BitSet();
        for (PhysicsBody body : result.bodies) {
            int joint = skeleton.indexOf(body.bone);
            if (joint >= 0) {
                bodies.set(joint);
            }
        }
        // the rig's order: a parent is fitted and joined before what hangs from it
        TreeSet<Integer> asked = new TreeSet<>();
        for (String bone : bones) {
            int joint = skeleton.indexOf(bone);
            if (joint >= 0) {
                asked.add(joint);
            }
        }
        BitSet stops = (BitSet) bodies.clone();
        asked.forEach(stops::set);
        int[] own = new int[n];
        for (int j = 0; j < n; j++) {
            own[j] = j;
        }
        BitSet made = new BitSet();
        for (int joint : asked) {
            Fitted fit = fit(g, settings, joint, stops, own);
            if (fit == null || !fit.fromPoints) {
                continue;
            }
            String bone = skeleton.joint(joint).name();
            PhysicsBody body = result.body(bone);
            if (body == null) {
                body = PhysicsAssetEdits.bodyFor(result, bone, settings.disableCollisionsByDefault);
                made.set(joint);
            }
            // a chain's stays its own, its shapes refitted as the author asked: theirs, which the chain leaves
            boolean chains = Provenance.chainId(body.provenance.source) != null;
            if (!chains && !Provenance.ASSET.equals(body.provenance.source)) {
                body.provenance.source = Provenance.BONE;
            }
            body.shapes.clear();
            body.shapes.addAll(fit.shapes);
            if (chains) {
                body.provenance.override(Provenance.SHAPES);
            } else {
                body.provenance.revert(Provenance.SHAPES);
            }
            bodies.set(joint);
        }
        if (settings.createConstraints && !made.isEmpty()) {
            HumanoidRig rig = settings.angularLimits == GeneratorSettings.AngularLimits.HUMANOID
                    ? HumanoidRig.recognise(skeleton)
                    : null;
            int hub = hub(skeleton, bodies, ownSizes(g, settings.vertexWeighting), rig);
            Spine spine = Spine.of(rig, bodies, hub);
            for (int joint = made.nextSetBit(0); joint >= 0; joint = made.nextSetBit(joint + 1)) {
                join(result, skeleton, g, settings, rig, spine, joint, bodies, hub);
            }
        }
        sortBySkeleton(result, skeleton);
        return result;
    }

    /**
     * A new body's joints, UE's {@code MakeNewBody}: a body's own joint (named after it) that ran past it — from a body below
     * to one above — now ends on it; a body below with no joint whose nearest body above is now this one gets one; and it is
     * joined to the nearest body above, or, with none, to the hub the top-level bodies hang from (as generating the whole
     * asset does). What this makes or moves is the author's ({@link Provenance#BONE}): generating everything again leaves it
     * be. A joint made by hand between other bodies (Ctrl+Y) is not a body's own and stays as it was made (UE).
     */
    private static void join(
            PhysicsAsset asset,
            Skeleton skeleton,
            SkinnedGeometry g,
            GeneratorSettings settings,
            @Nullable HumanoidRig rig,
            Spine spine,
            int joint,
            BitSet bodies,
            int hub) {
        String bone = skeleton.joint(joint).name();
        for (PhysicsConstraint constraint : asset.constraints) {
            int child = skeleton.indexOf(constraint.childBone), parent = skeleton.indexOf(constraint.parentBone);
            if (constraint.name.equals(constraint.childBone)
                    && child >= 0
                    && parent >= 0
                    && isBelow(skeleton, child, joint)
                    && isBelow(skeleton, joint, parent)) {
                // the joint stays where it is on the child; the parent frame is now the new body's
                Matrix4f scratch = new Matrix4f();
                Matrix4f childBind = skeleton.bindComponentTransform(child, new Matrix4f(), scratch);
                Matrix4f newParent = skeleton.bindComponentTransform(joint, new Matrix4f(), scratch);
                Matrix4f at = childBind.translate(constraint.childPosition).rotate(constraint.childRotation);
                Matrix4f inParent = AffineInverse.invert(newParent).mul(at);
                inParent.getTranslation(constraint.parentPosition);
                constraint.parentRotation.set(
                        Rotations.of(inParent, new Quaternionf()).normalize());
                constraint.parentBone = bone;
                constraint.provenance.source = Provenance.BONE;
            }
        }
        for (int below = bodies.nextSetBit(0); below >= 0; below = bodies.nextSetBit(below + 1)) {
            if (below != joint
                    && isBelow(skeleton, below, joint)
                    && bodyAbove(skeleton, bodies, below) == joint
                    && !hasParentJoint(asset, skeleton.joint(below).name())) {
                addJoint(asset, skeleton, g, settings, rig, spine, below, joint);
            }
        }
        int parent = bodyAbove(skeleton, bodies, joint);
        if (parent < 0 && hub >= 0 && hub != joint) {
            parent = hub;
        }
        if (parent >= 0
                && !hasParentJoint(asset, bone)
                && asset.constraintBetween(bone, skeleton.joint(parent).name()) == null) {
            addJoint(asset, skeleton, g, settings, rig, spine, joint, parent);
        }
    }

    private static void addJoint(
            PhysicsAsset asset,
            Skeleton skeleton,
            SkinnedGeometry g,
            GeneratorSettings settings,
            @Nullable HumanoidRig rig,
            Spine spine,
            int child,
            int parent) {
        Matrix4f modelFromBone = AffineInverse.of(g.boneFromModel[child], new Matrix4f());
        PhysicsConstraint made = constraint(
                skeleton,
                child,
                parent,
                asset.body(skeleton.joint(child).name()).shapes,
                modelFromBone,
                rig,
                spine.joints,
                spine.neck,
                settings);
        made.provenance.source = Provenance.BONE;
        asset.constraints.add(made);
    }

    private static boolean hasParentJoint(PhysicsAsset asset, String bone) {
        for (PhysicsConstraint constraint : asset.constraints) {
            if (constraint.childBone.equals(bone)) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code joint} is strictly under {@code above} in the rig. */
    private static boolean isBelow(Skeleton skeleton, int joint, int above) {
        for (int j = skeleton.joint(joint).parent();
                j >= 0;
                j = skeleton.joint(j).parent()) {
            if (j == above) {
                return true;
            }
        }
        return false;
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

    /** A chain's bone fitted as generating fits one ({@link ChainGenerator}); null with nothing of its own to fit to. */
    @Nullable
    static List<PhysicsShape> fitBone(SkinnedGeometry g, GeneratorSettings settings, int joint, BitSet bodies) {
        int[] own = new int[g.skeleton.jointCount()];
        for (int j = 0; j < own.length; j++) {
            own[j] = j;
        }
        Fitted fit = fit(g, settings, joint, bodies, own);
        return fit == null || !fit.fromPoints ? null : fit.shapes;
    }

    /** A chain's joint, made where generating would make it on a rig with no humanoid table: its twist along the child body. */
    static PhysicsConstraint chainJoint(
            SkinnedGeometry g, int child, int parent, List<PhysicsShape> childShapes, GeneratorSettings settings) {
        Matrix4f modelFromBone = AffineInverse.of(g.boneFromModel[child], new Matrix4f());
        return constraint(g.skeleton, child, parent, childShapes, modelFromBone, null, 0, false, settings);
    }

    static void sortBySkeleton(PhysicsAsset asset, Skeleton skeleton) {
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
            modelFromBone[entry.getKey()] = AffineInverse.of(g.boneFromModel[entry.getKey()], new Matrix4f());
        }
        if (asset.bodies.isEmpty()) {
            return asset;
        }

        if (settings.createConstraints) {
            HumanoidRig rig = settings.angularLimits == GeneratorSettings.AngularLimits.HUMANOID
                    ? HumanoidRig.recognise(skeleton)
                    : null;
            int hub = hub(skeleton, made, merged, rig);
            Spine spine = Spine.of(rig, made, hub);
            for (int j = made.nextSetBit(0); j >= 0; j = made.nextSetBit(j + 1)) {
                int parent = bodyAbove(skeleton, made, j);
                if (parent < 0) {
                    if (j == hub || hub < 0) {
                        continue;
                    }
                    parent = hub;
                }
                asset.constraints.add(constraint(
                        skeleton, j, parent, fitted.get(j), modelFromBone[j], rig, spine.joints, spine.neck, settings));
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
                float x = (max[3 * j] - min[3 * j]) / 2,
                        y = (max[3 * j + 1] - min[3 * j + 1]) / 2,
                        z = (max[3 * j + 2] - min[3 * j + 2]) / 2;
                sizes[j] = (float) Math.sqrt(x * x + y * y + z * z);
            }
        }
        return sizes;
    }

    private record Fitted(List<PhysicsShape> shapes, boolean fromPoints) {}

    /** How a humanoid's spine range is shared out: the spine joints with bodies (the hub not one of them), and a neck or not */
    private record Spine(int joints, boolean neck) {

        static Spine of(@Nullable HumanoidRig rig, BitSet bodies, int hub) {
            int joints = 0;
            boolean neck = false;
            if (rig != null) {
                for (int j = bodies.nextSetBit(0); j >= 0; j = bodies.nextSetBit(j + 1)) {
                    HumanoidRig.Slot slot = rig.slot(j);
                    if (slot != null && slot.part() == HumanoidRig.Part.SPINE && j != hub) {
                        joints++;
                    }
                    neck |= slot != null && slot.part() == HumanoidRig.Part.NECK;
                }
            }
            return new Spine(joints, neck);
        }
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
        List<PhysicsShape> shapes =
                switch (type) {
                    case BOX, CAPSULE, SPHERE -> List.of(ShapeFitter.primitive(type, box));
                    case CONVEX ->
                        count == 0
                                ? null
                                : List.of(ShapeFitter.convex(points.points(), count, settings.maxHullVertices, box));
                    case MULTI_CONVEX ->
                        count == 0
                                ? null
                                : ShapeFitter.multiConvex(
                                        points.points(), count, settings.hullCount, settings.maxHullVertices, box);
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
        for (int at = skeleton.joint(joint).parent();
                at >= 0;
                at = skeleton.joint(at).parent()) {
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

    private static PhysicsConstraint constraint(
            Skeleton skeleton,
            int child,
            int parent,
            List<PhysicsShape> childShapes,
            Matrix4f childModelFromBone,
            @Nullable HumanoidRig rig,
            int spineJoints,
            boolean hasNeck,
            GeneratorSettings settings) {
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

        PhysicsConstraint constraint = new PhysicsConstraint(
                skeleton.joint(child).name(), skeleton.joint(parent).name());
        Rotations.of(childBind, constraint.childRotation).conjugate().mul(frame).normalize();
        Rotations.of(parentBind, constraint.parentRotation)
                .conjugate()
                .mul(frame)
                .normalize();
        AffineInverse.of(parentBind, scratch).transformPosition(origin, constraint.parentPosition);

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
    private static Vector3f direction(
            Skeleton skeleton,
            int child,
            int parent,
            Vector3f origin,
            List<PhysicsShape> shapes,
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
                along = skeleton.bindComponentTransform(j, m, scratch)
                        .getTranslation(new Vector3f())
                        .sub(origin);
                if (along.length() > 1.0e-4f) {
                    return along;
                }
            }
        }
        along = origin.sub(
                skeleton.bindComponentTransform(parent, m, scratch).getTranslation(new Vector3f()), new Vector3f());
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
                // a shape only cloth collides with is not between two rigid bodies
                if (!sa.clothOnly() && !sb.clothOnly() && ShapeOverlap.overlaps(sa, aToModel, sb, bToModel)) {
                    return true;
                }
            }
        }
        return false;
    }
}
