package com.lowdragmc.entitystudio.core.physics.gen;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.AngularDriveMode;
import com.lowdragmc.entitystudio.core.physics.BodyPairRule;
import com.lowdragmc.entitystudio.core.physics.CollisionGroup;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.DriveSettings;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetEdits;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.Provenance;
import com.lowdragmc.entitystudio.core.physics.ShapeOverlap;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Makes a {@link PhysicsChain}'s bodies and joints (doc 56 §17.14): a body on every bone of it, fitted as generating fits one
 * and set from the chain's settings at where the bone is along it; each joined to the nearest body above — the root to what
 * it hangs off; its bodies in its collision group, the one chains share unless it is given another. Made again whenever a
 * setting changes: what was edited by hand stays ({@link Provenance}), what has left the chain goes — or, edited by hand,
 * stays as the author's.
 */
public final class ChainGenerator {

    private ChainGenerator() {}

    /**
     * What fitting found, kept for one model between makes: a chain made again for a new angle fits nothing again. By shape
     * type and the bones a body's shapes are fitted around (its own and those below without a body).
     */
    public static final class Fits {
        final Skeleton skeleton;
        private final List<Mesh> meshes;

        @Nullable
        private SkinnedGeometry geometry;

        private final Map<String, Optional<List<PhysicsShape>>> shapes = new HashMap<>();

        public Fits(Skeleton skeleton, List<Mesh> meshes) {
            this.skeleton = skeleton;
            this.meshes = List.copyOf(meshes);
        }

        /** Whether these are of that model: the same objects, which a model reloaded is not. */
        public boolean isOf(Skeleton skeleton, List<Mesh> meshes) {
            if (this.skeleton != skeleton || this.meshes.size() != meshes.size()) {
                return false;
            }
            for (int i = 0; i < meshes.size(); i++) {
                if (this.meshes.get(i) != meshes.get(i)) {
                    return false;
                }
            }
            return true;
        }

        public Skeleton skeleton() {
            return skeleton;
        }

        SkinnedGeometry geometry() {
            if (geometry == null) {
                geometry = new SkinnedGeometry(skeleton, meshes);
            }
            return geometry;
        }

        @Nullable
        List<PhysicsShape> shapes(int joint, GeneratorSettings settings, BitSet bodies) {
            BitSet around = new BitSet();
            around.set(joint);
            for (int j = joint + 1; j < skeleton.jointCount(); j++) {
                int parent = skeleton.joint(j).parent();
                if (parent >= 0 && around.get(parent) && !bodies.get(j)) {
                    around.set(j);
                }
            }
            String key = settings.shapeType + "|" + around;
            return shapes.computeIfAbsent(
                            key,
                            k -> Optional.ofNullable(
                                    PhysicsAssetGenerator.fitBone(geometry(), settings, joint, bodies)))
                    .orElse(null);
        }
    }

    /** The bones a chain covers, parents first: its roots and what is below them, but what is left out and below that. */
    public static List<Integer> joints(PhysicsChain chain, Skeleton skeleton) {
        BitSet roots = new BitSet(), out = new BitSet();
        chain.roots.forEach(bone -> mark(roots, skeleton.indexOf(bone)));
        chain.excluded.forEach(bone -> mark(out, skeleton.indexOf(bone)));
        List<Integer> joints = new ArrayList<>();
        for (int j = 0; j < skeleton.jointCount(); j++) {
            boolean in = false;
            for (int k = j; k >= 0; k = skeleton.joint(k).parent()) {
                if (out.get(k)) {
                    break;
                }
                if (roots.get(k)) {
                    in = true;
                    break;
                }
            }
            if (in) {
                joints.add(j);
            }
        }
        return joints;
    }

    private static void mark(BitSet set, int joint) {
        if (joint >= 0) {
            set.set(joint);
        }
    }

    /**
     * Where each of its bones is along the chain, 0 at the root to 1 at the tip: the links above it over those and the
     * longest run of links below it (the example's reckoning, §17.13.5). Only {@code links} count, the bones that get a body:
     * one with nothing to fit to — an end bone, mc_man's {@code Tool_L} under the hand — does not move, and counted, the
     * last body would never be the tip. A chain of one link is all tip.
     *
     * @param joints the chain's bones, parents first
     */
    public static Map<Integer, Float> along(Skeleton skeleton, List<Integer> joints, BitSet links) {
        BitSet in = new BitSet();
        joints.forEach(in::set);
        int[] below = new int[skeleton.jointCount()], above = new int[skeleton.jointCount()];
        for (int i = joints.size() - 1; i >= 0; i--) {
            int j = joints.get(i), parent = skeleton.joint(j).parent();
            if (parent >= 0 && in.get(parent)) {
                below[parent] = Math.max(below[parent], below[j] + (links.get(j) ? 1 : 0));
            }
        }
        Map<Integer, Float> along = new HashMap<>();
        for (int j : joints) {
            int parent = skeleton.joint(j).parent();
            above[j] = parent >= 0 && in.get(parent) ? above[parent] + (links.get(parent) ? 1 : 0) : 0;
            along.put(j, above[j] + below[j] == 0 ? 1 : above[j] / (float) (above[j] + below[j]));
        }
        return along;
    }

    /** How a chain's bones are fitted: as generating fits them, every bone getting its body however small. */
    static GeneratorSettings settings(PhysicsChain chain) {
        GeneratorSettings settings = new GeneratorSettings();
        settings.shapeType = chain.shapeType;
        settings.minBoneSize = 0;
        settings.angularLimits = GeneratorSettings.AngularLimits.LIMITED;
        return settings;
    }

    /**
     * Makes {@code chain}'s bodies and joints in {@code asset} as its settings say now — after a change to its settings alone:
     * one to which bones it covers is {@link #makeAll}'s.
     */
    public static void make(PhysicsAsset asset, PhysicsChain chain, Fits fits) {
        build(asset, chain, fits);
        writeRules(asset, chain, fits);
        PhysicsAssetGenerator.sortBySkeleton(asset, fits.skeleton);
    }

    /**
     * Every chain made again, each after the chains it hangs inside — made first, one would hang off the body above the other
     * and be wrapped in it — and the bodies they hang off fitted again without them; then their pair rules, against those
     * bodies as they are now. A ring of chains, each inside another, is made in the list's order.
     */
    public static void makeAll(PhysicsAsset asset, Fits fits) {
        List<PhysicsChain> order = hangingOrder(asset, fits.skeleton);
        for (PhysicsChain chain : order) {
            build(asset, chain, fits);
        }
        for (PhysicsChain chain : order) {
            refitAnchors(asset, chain, fits);
        }
        for (PhysicsChain chain : order) {
            writeRules(asset, chain, fits);
        }
        PhysicsAssetGenerator.sortBySkeleton(asset, fits.skeleton);
    }

    /** Its bodies, joints and group, its pair rules taken back. */
    private static void build(PhysicsAsset asset, PhysicsChain chain, Fits fits) {
        Skeleton skeleton = fits.skeleton;
        String source = Provenance.chain(chain.id);
        List<Integer> joints = joints(chain, skeleton);
        BitSet inChain = new BitSet();
        joints.forEach(inChain::set);

        // what it made that has left it: gone, or the author's when edited by hand
        for (PhysicsBody body : List.copyOf(asset.bodies)) {
            int joint = skeleton.indexOf(body.bone);
            if (source.equals(body.provenance.source) && (joint < 0 || !inChain.get(joint))) {
                if (body.provenance.overrides().isEmpty()) {
                    PhysicsAssetEdits.deleteBody(asset, skeleton, body.bone);
                } else {
                    body.provenance.source = null;
                }
            }
        }
        for (PhysicsConstraint constraint : List.copyOf(asset.constraints)) {
            int joint = skeleton.indexOf(constraint.childBone);
            if (source.equals(constraint.provenance.source) && (joint < 0 || !inChain.get(joint))) {
                // a body kept as the author's keeps what holds it on — the joint deleting its parent just moved up
                if (constraint.provenance.overrides().isEmpty() && asset.body(constraint.childBone) == null) {
                    asset.constraints.remove(constraint);
                } else {
                    constraint.provenance.source = null;
                }
            }
        }
        takeBackRules(asset, chain);

        GeneratorSettings settings = settings(chain);
        BitSet bodies = bodied(asset, skeleton);
        bodies.or(inChain);
        // its links first, the bones it gives a body: where each is along the chain is counted in them
        Map<Integer, List<PhysicsShape>> fitted = new HashMap<>();
        BitSet links = new BitSet();
        for (int joint : joints) {
            PhysicsBody body = asset.body(skeleton.joint(joint).name());
            String owner = body == null ? null : Provenance.chainId(body.provenance.source);
            if (owner != null && !owner.equals(chain.id) && asset.chain(owner) != null) {
                // another chain's: left to it, its joint too
                continue;
            }
            List<PhysicsShape> shapes = fits.shapes(joint, settings, bodies);
            if (body == null && shapes == null) {
                // nothing of its own to fit to (UE makes no body there): what is below hangs from the body above
                continue;
            }
            fitted.put(joint, shapes);
            links.set(joint);
        }
        Map<Integer, Float> along = along(skeleton, joints, links);
        for (int joint : joints) {
            if (!links.get(joint)) {
                continue;
            }
            String bone = skeleton.joint(joint).name();
            PhysicsBody body = asset.body(bone);
            List<PhysicsShape> shapes = fitted.get(joint);
            if (body == null) {
                body = PhysicsAssetEdits.bodyFor(asset, bone, false);
            }
            Provenance provenance = body.provenance;
            provenance.source = source;
            float t = along.get(joint);
            if (shapes != null && !provenance.isOverridden(Provenance.SHAPES)) {
                body.shapes.clear();
                float thickness = PhysicsChain.at(chain.thickness, chain.thicknessAlong, t);
                for (PhysicsShape shape : shapes) {
                    body.shapes.add(thicken(shape.copy(), thickness));
                }
            }
            if (!provenance.isOverridden(Provenance.TYPE)) {
                body.physicsType = PhysicsType.SIMULATED;
            }
            if (!provenance.isOverridden(Provenance.MASS)) {
                body.overrideMass = true;
                body.massKg = Math.max(0.001f, PhysicsChain.at(chain.mass, chain.massAlong, t));
                body.massScale = 1;
            }
            if (!provenance.isOverridden(Provenance.DAMPING)) {
                body.linearDamping = chain.linearDamping;
                body.angularDamping = chain.angularDamping;
            }
            if (!provenance.isOverridden(Provenance.GRAVITY)) {
                body.gravityScale = chain.gravityScale;
            }
        }

        for (int joint : joints) {
            String bone = skeleton.joint(joint).name();
            PhysicsBody body = asset.body(bone);
            if (body == null || !source.equals(body.provenance.source)) {
                continue;
            }
            String above = PhysicsAssetEdits.bodyAbove(asset, skeleton, bone);
            if (above == null) {
                continue;
            }
            PhysicsConstraint made = PhysicsAssetGenerator.chainJoint(
                    fits.geometry(), joint, skeleton.indexOf(above), body.shapes, settings);
            PhysicsConstraint constraint = jointOf(asset, bone, source);
            if (constraint == null) {
                constraint = made;
                constraint.name = freeName(asset, bone);
                asset.constraints.add(constraint);
            }
            Provenance provenance = constraint.provenance;
            boolean taken = !source.equals(provenance.source);
            provenance.source = source;
            boolean moved = !constraint.parentBone.equals(above) || !constraint.childBone.equals(bone);
            constraint.childBone = bone;
            constraint.parentBone = above;
            if (moved || !provenance.isOverridden(Provenance.FRAMES)) {
                constraint.childPosition.set(made.childPosition);
                constraint.childRotation.set(made.childRotation);
                constraint.parentPosition.set(made.parentPosition);
                constraint.parentRotation.set(made.parentRotation);
            }
            limit(chain, constraint, along.get(joint));
            if (taken) {
                // the chain's own once, when it takes the joint: no chain setting says otherwise, so a hand edit of
                // either is kept when the chain is made again
                constraint.profile.disableCollision = true;
                // Box3D's joints are soft: a head yanked down on landing or up on getting up stretched a braid's limits
                // by 50° and more, and it flipped over the head. What is past a limit is put back each step (UE's
                // ProjectionAngularAlpha, 0 by default there) — doc 56 §23
                constraint.profile.projectionAngularAlpha = 1;
            }
        }
        keepInGroup(asset, chain, source);
    }

    /**
     * The bodies it hangs off fitted again without it, each the way it is fitted (its one shape's kind): generated around the
     * chain's part of the mesh too, a head would sit inside the bangs and meet none of them (the example's lesson, §17.13.5).
     * Only one the generator made, and nobody shaped by hand; only when which bones are chains' changes — a setting changed
     * leaves them as they are.
     */
    private static void refitAnchors(PhysicsAsset asset, PhysicsChain chain, Fits fits) {
        Skeleton skeleton = fits.skeleton;
        Set<String> anchors = new HashSet<>();
        for (String root : chain.roots) {
            String above = PhysicsAssetEdits.bodyAbove(asset, skeleton, root);
            if (above != null) {
                anchors.add(above);
            }
        }
        BitSet bodies = bodied(asset, skeleton);
        for (String bone : anchors) {
            PhysicsBody body = asset.body(bone);
            String source = body == null ? null : body.provenance.source;
            if (body == null
                    || body.shapes.size() != 1
                    || body.provenance.isOverridden(Provenance.SHAPES)
                    || !(Provenance.ASSET.equals(source) || Provenance.BONE.equals(source))) {
                continue;
            }
            GeneratorSettings settings = new GeneratorSettings();
            settings.minBoneSize = 0;
            settings.shapeType = switch (body.shapes.getFirst().kind) {
                case CAPSULE -> GeneratorSettings.ShapeType.CAPSULE;
                case SPHERE -> GeneratorSettings.ShapeType.SPHERE;
                case BOX -> GeneratorSettings.ShapeType.BOX;
                case TAPERED_CAPSULE -> GeneratorSettings.ShapeType.TAPERED_CAPSULE;
                default -> null;
            };
            List<PhysicsShape> fitted =
                    settings.shapeType == null ? null : fits.shapes(skeleton.indexOf(bone), settings, bodies);
            if (fitted != null) {
                body.shapes.clear();
                fitted.forEach(shape -> body.shapes.add(shape.copy()));
            }
        }
    }

    /**
     * The bones with a body, or to have one: every chain's too, made yet or not — a body is fitted around none of them,
     * whichever chain was made first.
     */
    private static BitSet bodied(PhysicsAsset asset, Skeleton skeleton) {
        BitSet bodies = new BitSet();
        for (PhysicsBody body : asset.bodies) {
            mark(bodies, skeleton.indexOf(body.bone));
        }
        for (PhysicsChain chain : asset.chains) {
            joints(chain, skeleton).forEach(bodies::set);
        }
        return bodies;
    }

    static List<PhysicsChain> hangingOrder(PhysicsAsset asset, Skeleton skeleton) {
        Map<PhysicsChain, BitSet> covers = new HashMap<>();
        for (PhysicsChain chain : asset.chains) {
            BitSet bones = new BitSet();
            joints(chain, skeleton).forEach(bones::set);
            covers.put(chain, bones);
        }
        List<PhysicsChain> left = new ArrayList<>(asset.chains), order = new ArrayList<>();
        while (!left.isEmpty()) {
            PhysicsChain next = left.getFirst();
            for (PhysicsChain chain : left) {
                if (left.stream()
                        .noneMatch(other -> other != chain && hangsInside(chain, covers.get(other), skeleton))) {
                    next = chain;
                    break;
                }
            }
            left.remove(next);
            order.add(next);
        }
        return order;
    }

    /** Whether a root of {@code chain} is below a bone of {@code bones}. */
    private static boolean hangsInside(PhysicsChain chain, BitSet bones, Skeleton skeleton) {
        for (String root : chain.roots) {
            int joint = skeleton.indexOf(root);
            for (int k = joint < 0 ? -1 : skeleton.joint(joint).parent();
                    k >= 0;
                    k = skeleton.joint(k).parent()) {
                if (bones.get(k)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Takes {@code chain} out, with everything it made: its bodies, their joints, its pair rules — its group, left empty. */
    public static void remove(PhysicsAsset asset, PhysicsChain chain, @Nullable Skeleton skeleton) {
        String source = Provenance.chain(chain.id);
        takeBackRules(asset, chain);
        List<PhysicsBody> made = new ArrayList<>();
        for (PhysicsBody body : asset.bodies) {
            if (source.equals(body.provenance.source)) {
                made.add(body);
            }
        }
        // the deepest first: none is joined again to a body that is going too
        for (int i = made.size() - 1; i >= 0; i--) {
            PhysicsAssetEdits.deleteBody(asset, skeleton, made.get(i).bone);
        }
        asset.constraints.removeIf(constraint -> source.equals(constraint.provenance.source));
        CollisionGroup group = PhysicsAssetEdits.group(asset, chain.group);
        if (group != null && group.bones.isEmpty()) {
            asset.collisionGroups.remove(group);
        }
        asset.chains.remove(chain);
    }

    /** A new chain's id: one no chain of the asset has. */
    public static String newId(PhysicsAsset asset) {
        for (int n = asset.chains.size() + 1; ; n++) {
            String id = "c" + n;
            if (asset.chain(id) == null) {
                return id;
            }
        }
    }

    /** Its joint at {@code bone}: its own, else the joint named after the bone that ends there (generating's) — taken over. */
    @Nullable
    private static PhysicsConstraint jointOf(PhysicsAsset asset, String bone, String source) {
        for (PhysicsConstraint constraint : asset.constraints) {
            if (constraint.childBone.equals(bone) && source.equals(constraint.provenance.source)) {
                return constraint;
            }
        }
        PhysicsConstraint named = asset.constraint(bone);
        return named != null && named.childBone.equals(bone) ? named : null;
    }

    private static String freeName(PhysicsAsset asset, String bone) {
        if (asset.constraint(bone) == null) {
            return bone;
        }
        for (int n = 1; ; n++) {
            if (asset.constraint(bone + "_" + n) == null) {
                return bone + "_" + n;
            }
        }
    }

    /** The joint's angles and its pull as the chain says at {@code t}, but what was edited by hand. */
    private static void limit(PhysicsChain chain, PhysicsConstraint constraint, float t) {
        Provenance provenance = constraint.provenance;
        ConstraintProfile profile = constraint.profile;
        if (!provenance.isOverridden(Provenance.TWIST)) {
            float twist = angle(PhysicsChain.at(chain.twist, chain.twistAlong, t));
            profile.twistMotion = motion(twist);
            profile.lowerTwistLimit = -twist;
            profile.upperTwistLimit = twist;
        }
        float swing = angle(PhysicsChain.at(chain.swing, chain.swingAlong, t));
        if (!provenance.isOverridden(Provenance.SWING1)) {
            profile.swing1Motion = motion(swing);
            profile.swing1Limit = swing;
        }
        if (!provenance.isOverridden(Provenance.SWING2)) {
            float second =
                    switch (chain.limitShape) {
                        case CONE -> swing;
                        case HINGE -> 0;
                        case ELLIPSE -> angle(PhysicsChain.at(chain.swing2, chain.swingAlong, t));
                    };
            profile.swing2Motion = motion(second);
            profile.swing2Limit = second;
        }
        if (!provenance.isOverridden(Provenance.DRIVE)) {
            float hertz = Math.max(0, PhysicsChain.at(chain.stiffness, chain.stiffnessAlong, t));
            // a SLERP drive drives nothing while any angle is locked (UE: "locking any angular limit will turn off the
            // drive"): a hinge chain, or one with no twist, hung limp whatever its stiffness
            boolean anyLocked = profile.twistMotion == JointMotion.LOCKED
                    || profile.swing1Motion == JointMotion.LOCKED
                    || profile.swing2Motion == JointMotion.LOCKED;
            profile.angularDriveMode = anyLocked ? AngularDriveMode.TWIST_AND_SWING : AngularDriveMode.SLERP;
            for (DriveSettings drive : List.of(profile.slerpDrive, profile.twistDrive, profile.swingDrive)) {
                boolean used = anyLocked ? drive != profile.slerpDrive : drive == profile.slerpDrive;
                drive.positionDrive = used && hertz > 0;
                drive.velocityDrive = used && hertz > 0;
                drive.spring.mode = SpringSetting.Mode.FREQUENCY;
                drive.spring.frequency = hertz;
                drive.spring.dampingRatio = chain.stiffnessDamping;
            }
        }
    }

    private static float angle(float degrees) {
        return Math.max(0, Math.min(180, degrees));
    }

    /** 0 locks, 180 frees, anything between limits. */
    private static JointMotion motion(float degrees) {
        return degrees <= 0 ? JointMotion.LOCKED : degrees >= 180 ? JointMotion.FREE : JointMotion.LIMITED;
    }

    /** Wider or narrower across: a capsule's or sphere's radius, a box's two shorter sides; a hull as it is. */
    private static PhysicsShape thicken(PhysicsShape shape, float by) {
        float scale = Math.max(0.01f, by);
        switch (shape.kind) {
            case SPHERE, CAPSULE -> shape.radius = Math.max((float) PhysicsShape.MIN_SIZE, shape.radius * scale);
            case TAPERED_CAPSULE -> {
                shape.radius = Math.max((float) PhysicsShape.MIN_SIZE, shape.radius * scale);
                shape.bottomRadius = Math.max((float) PhysicsShape.MIN_SIZE, shape.bottomRadius * scale);
            }
            case BOX -> {
                int longest = shape.halfExtents.maxComponent();
                for (int axis = 0; axis < 3; axis++) {
                    if (axis != longest) {
                        shape.halfExtents.setComponent(
                                axis, Math.max((float) PhysicsShape.MIN_SIZE, shape.halfExtents.get(axis) * scale));
                    }
                }
            }
            default -> {}
        }
        return shape;
    }

    /**
     * Its bodies in the group it names, made when there is none — the one chains share, unless it was given another; a body
     * moved to another group by hand stays there.
     */
    private static void keepInGroup(PhysicsAsset asset, PhysicsChain chain, String source) {
        List<String> bones = new ArrayList<>();
        for (PhysicsBody body : asset.bodies) {
            if (source.equals(body.provenance.source) && !body.provenance.isOverridden(Provenance.GROUP)) {
                bones.add(body.bone);
            }
        }
        if (chain.group.isBlank()) {
            chain.group = PhysicsChain.DEFAULT_GROUP;
        }
        CollisionGroup group = PhysicsAssetEdits.group(asset, chain.group);
        if (group == null) {
            group = PhysicsAssetEdits.newGroup(asset, List.of());
            group.name = chain.group;
        }
        PhysicsAssetEdits.moveToGroup(asset, bones, group.name);
    }

    private static String pair(String a, String b) {
        return a.compareTo(b) <= 0 ? a + "|" + b : b + "|" + a;
    }

    /** The pair rules other chains wrote, by pair: shared with them, not this one's alone to take back. */
    private static Set<String> othersRules(PhysicsAsset asset, PhysicsChain chain) {
        Set<String> others = new HashSet<>();
        for (PhysicsChain other : asset.chains) {
            if (other != chain) {
                others.addAll(other.rules);
            }
        }
        return others;
    }

    /** By pair: the asset's rules as they are now. */
    private static Map<String, BodyPairRule> rulesByPair(PhysicsAsset asset) {
        Map<String, BodyPairRule> rules = new HashMap<>();
        for (BodyPairRule rule : asset.pairRules) {
            rules.putIfAbsent(pair(rule.boneA(), rule.boneB()), rule);
        }
        return rules;
    }

    /**
     * The pair rules it wrote, taken back — but one another chain wrote too, which is that chain's as well, and one the author
     * turned to collide since, which is the author's now.
     */
    private static void takeBackRules(PhysicsAsset asset, PhysicsChain chain) {
        Set<String> others = othersRules(asset, chain);
        Map<String, BodyPairRule> rules = rulesByPair(asset);
        Set<BodyPairRule> taken = new HashSet<>();
        for (String pair : chain.rules) {
            BodyPairRule rule = rules.get(pair);
            if (rule != null && !rule.collide() && !others.contains(pair)) {
                taken.add(rule);
            }
        }
        asset.pairRules.removeIf(taken::contains);
        chain.rules.clear();
    }

    /**
     * Its bodies against every body not of it: apart when it says so, and always where they touch as modelled — they would
     * only push each other off (the example's lesson, §17.13.5). A pair the author has a rule for keeps it.
     */
    private static void writeRules(PhysicsAsset asset, PhysicsChain chain, Fits fits) {
        String source = Provenance.chain(chain.id);
        SkinnedGeometry g = fits.geometry();
        Matrix4f[] modelFromBone = new Matrix4f[fits.skeleton.jointCount()];
        Set<String> others = othersRules(asset, chain);
        Map<String, BodyPairRule> rules = rulesByPair(asset);
        // what shares its group passes through it anyway, unless the group's members meet
        CollisionGroup own = PhysicsAssetEdits.group(asset, chain.group);
        Set<String> passing = own == null || own.selfCollide ? Set.of() : new HashSet<>(own.bones);
        for (PhysicsBody body : asset.bodies) {
            if (!source.equals(body.provenance.source)) {
                continue;
            }
            for (PhysicsBody other : asset.bodies) {
                if (source.equals(other.provenance.source) || passing.contains(other.bone)) {
                    continue;
                }
                String key = pair(body.bone, other.bone);
                BodyPairRule existing = rules.get(key);
                if (existing != null && !(others.contains(key) && !existing.collide())) {
                    continue;
                }
                if (!chain.collidesWithOthers || touching(body, other, fits.skeleton, g, modelFromBone)) {
                    if (existing == null) {
                        BodyPairRule apart = BodyPairRule.of(body.bone, other.bone, false);
                        asset.pairRules.add(apart);
                        rules.put(key, apart);
                    }
                    chain.rules.add(key);
                }
            }
        }
    }

    private static boolean touching(
            PhysicsBody a, PhysicsBody b, Skeleton skeleton, SkinnedGeometry g, Matrix4f[] cache) {
        Matrix4f aToModel = modelFromBone(skeleton.indexOf(a.bone), g, cache);
        Matrix4f bToModel = modelFromBone(skeleton.indexOf(b.bone), g, cache);
        if (aToModel == null || bToModel == null) {
            return false;
        }
        for (PhysicsShape sa : a.shapes) {
            for (PhysicsShape sb : b.shapes) {
                if (ShapeOverlap.overlaps(sa, aToModel, sb, bToModel)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Nullable
    private static Matrix4f modelFromBone(int joint, SkinnedGeometry g, Matrix4f[] cache) {
        if (joint < 0) {
            return null;
        }
        if (cache[joint] == null) {
            cache[joint] = AffineInverse.of(g.boneFromModel[joint], new Matrix4f());
        }
        return cache[joint];
    }
}
