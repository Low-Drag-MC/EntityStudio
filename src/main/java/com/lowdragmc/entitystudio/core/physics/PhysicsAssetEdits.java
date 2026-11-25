package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * The physics asset editor's edits that are more than one field — UE's {@code FPhysicsAssetUtils} and its editor's shared
 * data: adding, duplicating and deleting shapes and bodies, a physics type from a bone down. On the asset alone, and the rig
 * where an edit needs one, so each is tested without an editor.
 */
public final class PhysicsAssetEdits {

    /** UE's {@code DefaultPrimSize}, blocks: a new sphere's radius, a capsule's radius and straight length, twice a box's side */
    public static final float NEW_SHAPE_SIZE = 0.15f;
    /** How far along its bone's X a duplicate is put from what it copies (UE's {@code DuplicateXOffset}) */
    public static final float DUPLICATE_OFFSET = 0.1f;

    private PhysicsAssetEdits() {}

    /**
     * The body on {@code bone}, made when there is none — UE's {@code CreateNewBody}: default type and settings, and when
     * generated bodies start not colliding, kept out of collision with every body already there — it joins the generator's
     * group, and a pair rule keeps it off each body outside that group.
     */
    public static PhysicsBody bodyFor(PhysicsAsset asset, String bone, boolean disableCollisions) {
        PhysicsBody body = asset.body(bone);
        if (body != null) {
            return body;
        }
        body = new PhysicsBody(bone);
        if (disableCollisions && asset.groupOf(bone) == null) {
            CollisionGroup group = null;
            for (CollisionGroup existing : asset.collisionGroups) {
                if (existing.name.equals(PhysicsAssetGenerator.GROUP)) {
                    group = existing;
                }
            }
            if (group == null) {
                group = new CollisionGroup();
                group.name = PhysicsAssetGenerator.GROUP;
                asset.collisionGroups.add(group);
            }
            for (PhysicsBody other : asset.bodies) {
                if (!group.bones.contains(other.bone)) {
                    asset.setPairRule(bone, other.bone, false);
                }
            }
            group.bones.add(bone);
        }
        asset.bodies.add(body);
        return body;
    }

    /**
     * A new shape of {@code kind} at the bone's origin, in UE's default size and named as UE names it ({@code <bone>_capsule});
     * the body is made first when the bone has none. A hull cannot be made from nothing: duplicate one instead.
     *
     * @return the new shape's place in the body's list
     */
    public static int addShape(PhysicsAsset asset, String bone, PhysicsShape.Kind kind, boolean disableCollisions) {
        PhysicsShape shape =
                switch (kind) {
                    case SPHERE -> PhysicsShape.sphere(NEW_SHAPE_SIZE);
                    case CAPSULE -> PhysicsShape.capsule(NEW_SHAPE_SIZE, NEW_SHAPE_SIZE / 2);
                    case BOX -> PhysicsShape.box(NEW_SHAPE_SIZE / 4, NEW_SHAPE_SIZE / 4, NEW_SHAPE_SIZE / 4);
                    // UE's AddNewPrimitive: both radii and the length the default size
                    case TAPERED_CAPSULE ->
                        PhysicsShape.taperedCapsule(NEW_SHAPE_SIZE, NEW_SHAPE_SIZE, NEW_SHAPE_SIZE / 2);
                    case CONVEX ->
                        throw new IllegalArgumentException("a convex hull is generated or duplicated, not added");
                };
        PhysicsBody body = bodyFor(asset, bone, disableCollisions);
        shape.name = name(bone, kind);
        body.shapes.add(shape);
        shapesEdited(body);
        return body.shapes.size() - 1;
    }

    /** UE's {@code AutoNamePrimitive}: the bone and the kind. */
    public static String name(String bone, PhysicsShape.Kind kind) {
        return bone + "_" + kind.name().toLowerCase(Locale.ROOT);
    }

    /** A copy of the shape beside it in the same body, moved along the bone's X (UE). @return the copy's place */
    public static int duplicateShape(PhysicsAsset asset, String bone, int index) {
        PhysicsBody body = asset.body(bone);
        if (body == null || index < 0 || index >= body.shapes.size()) {
            return -1;
        }
        PhysicsShape copy = body.shapes.get(index).copy();
        copy.center.x += DUPLICATE_OFFSET;
        copy.name = name(bone, copy.kind);
        body.shapes.add(copy);
        shapesEdited(body);
        return body.shapes.size() - 1;
    }

    /**
     * Takes shapes out of their bodies — several of one body at once, the higher places first so the lower ones still mean
     * what they meant. A body left with none goes with its last (UE), the way {@link #deleteBody} takes it.
     */
    public static void deleteShapes(
            PhysicsAsset asset, @Nullable Skeleton skeleton, String bone, Collection<Integer> indices) {
        PhysicsBody body = asset.body(bone);
        if (body == null) {
            return;
        }
        List<Integer> sorted = new ArrayList<>(indices);
        sorted.sort((a, b) -> Integer.compare(b, a));
        for (int index : sorted) {
            if (index >= 0 && index < body.shapes.size()) {
                body.shapes.remove(index);
            }
        }
        shapesEdited(body);
        if (body.shapes.isEmpty()) {
            deleteBody(asset, skeleton, bone);
        }
    }

    /**
     * Takes a body out with its joints, its group membership and its pair rules — UE's {@code DeleteBody}: each body joined
     * to it is joined to what it hung from instead (with the old joint's settings, where its own frame was), so deleting a
     * spine joint does not drop the chest off the hips. What it hung from is its own joint's other end — on a block model
     * the torso its limbs hang from, which is no bone above them — or, with no joint, the nearest body above (UE's).
     */
    public static void deleteBody(PhysicsAsset asset, @Nullable Skeleton skeleton, String bone) {
        PhysicsBody body = asset.body(bone);
        if (body == null) {
            return;
        }
        String above = null;
        for (PhysicsConstraint constraint : asset.constraints) {
            if (constraint.childBone.equals(bone) && asset.body(constraint.parentBone) != null) {
                above = constraint.parentBone;
                break;
            }
        }
        if (above == null && skeleton != null) {
            above = bodyAbove(asset, skeleton, bone);
        }
        List<PhysicsConstraint> rejoined = new ArrayList<>();
        if (above != null && skeleton != null) {
            for (PhysicsConstraint constraint : asset.constraints) {
                if (constraint.parentBone.equals(bone)
                        && asset.body(constraint.childBone) != null
                        && asset.constraintBetween(constraint.childBone, above) == null) {
                    rejoined.add(rejoin(constraint, above, skeleton));
                }
            }
        }
        asset.bodies.remove(body);
        asset.constraints.removeIf(
                constraint -> constraint.childBone.equals(bone) || constraint.parentBone.equals(bone));
        asset.constraints.addAll(rejoined);
        for (CollisionGroup group : asset.collisionGroups) {
            group.bones.remove(bone);
        }
        asset.pairRules.removeIf(
                rule -> rule.boneA().equals(bone) || rule.boneB().equals(bone));
    }

    /**
     * A copy of the joint with its parent end moved to {@code parent}, the joint staying where it is on the child. It
     * keeps the old joint's name and where it came from: generating everything again finds the generator's joint by
     * name and puts its end back where the generator would, rather than skipping a stranger and leaving the chain
     * forked.
     */
    private static PhysicsConstraint rejoin(PhysicsConstraint old, String parent, Skeleton skeleton) {
        PhysicsConstraint copy = old.copy();
        copy.parentBone = parent;
        int child = skeleton.indexOf(old.childBone), above = skeleton.indexOf(parent);
        if (child >= 0 && above >= 0) {
            Matrix4f scratch = new Matrix4f();
            Matrix4f childBind = skeleton.bindComponentTransform(child, new Matrix4f(), scratch);
            Matrix4f parentBind = skeleton.bindComponentTransform(above, new Matrix4f(), scratch);
            Matrix4f joint = childBind.translate(old.childPosition).rotate(old.childRotation);
            Matrix4f inParent = AffineInverse.invert(parentBind).mul(joint);
            inParent.getTranslation(copy.parentPosition);
            copy.parentRotation.set(Rotations.of(inParent, new Quaternionf()).normalize());
        }
        return copy;
    }

    /** The nearest bone above {@code bone} in the rig that has a body, or null. */
    @Nullable
    public static String bodyAbove(PhysicsAsset asset, Skeleton skeleton, String bone) {
        int joint = skeleton.indexOf(bone);
        for (int j = joint < 0 ? -1 : skeleton.joint(joint).parent();
                j >= 0;
                j = skeleton.joint(j).parent()) {
            if (asset.body(skeleton.joint(j).name()) != null) {
                return skeleton.joint(j).name();
            }
        }
        return null;
    }

    /** Whether {@code bone} is {@code root} or under it in the rig. */
    public static boolean isAtOrBelow(Skeleton skeleton, String bone, String root) {
        int top = skeleton.indexOf(root);
        for (int j = skeleton.indexOf(bone); j >= 0; j = skeleton.joint(j).parent()) {
            if (j == top) {
                return true;
            }
        }
        return false;
    }

    /** The bodies on these bones, or with {@code below} also every body under them in the rig (UE's "all bodies below"). */
    public static List<PhysicsBody> bodies(
            PhysicsAsset asset, Collection<String> bones, @Nullable Skeleton skeleton, boolean below) {
        List<PhysicsBody> out = new ArrayList<>();
        for (PhysicsBody body : asset.bodies) {
            boolean picked = bones.contains(body.bone);
            if (!picked && below && skeleton != null) {
                for (String root : bones) {
                    if (isAtOrBelow(skeleton, body.bone, root)) {
                        picked = true;
                        break;
                    }
                }
            }
            if (picked) {
                out.add(body);
            }
        }
        return out;
    }

    // ---- collision -------------------------------------------------------------------------------------------------

    /**
     * UE's Enable / Disable Collision ({@code [} / {@code ]}, {@code SetCollisionBetween}): the selected bodies pair by
     * pair, or with {@code withAll} each of them with every other body of the asset — a pair rule each, which says it
     * outright over their groups.
     */
    public static void setCollision(PhysicsAsset asset, Collection<String> bones, boolean collide, boolean withAll) {
        List<String> picked = new ArrayList<>(bones);
        for (int i = 0; i < picked.size(); i++) {
            if (withAll) {
                for (PhysicsBody other : asset.bodies) {
                    if (!other.bone.equals(picked.get(i))) {
                        asset.setPairRule(picked.get(i), other.bone, collide);
                    }
                }
            } else {
                for (int j = i + 1; j < picked.size(); j++) {
                    asset.setPairRule(picked.get(i), picked.get(j), collide);
                }
            }
        }
    }

    /** Colours a new group takes in turn, far enough apart to tell groups apart at a glance */
    private static final int[] GROUP_COLORS = {0x5B8DEF, 0xEF5B8D, 0x5BCF7A, 0xEFC75B, 0xA36BEF, 0x4FD0E8, 0xEF8D5B};

    /**
     * A new collision group of these bodies (doc 56 §17.2, beyond UE): taken out of the group each was in — a body is in
     * one at most — the group's members not colliding with each other, as a group starts.
     */
    public static CollisionGroup newGroup(PhysicsAsset asset, Collection<String> bones) {
        List<String> taken = new ArrayList<>();
        asset.collisionGroups.forEach(group -> taken.add(group.name));
        CollisionGroup group = new CollisionGroup();
        group.name = ProfileEdits.unique(taken, "Group");
        group.color = GROUP_COLORS[asset.collisionGroups.size() % GROUP_COLORS.length];
        asset.collisionGroups.add(group);
        moveToGroup(asset, bones, group.name);
        return group;
    }

    /** These bodies into the named group, out of any other; null takes them out of every group. */
    public static void moveToGroup(PhysicsAsset asset, Collection<String> bones, @Nullable String name) {
        for (CollisionGroup group : asset.collisionGroups) {
            group.bones.removeAll(bones);
        }
        CollisionGroup into = group(asset, name);
        if (into != null) {
            for (String bone : bones) {
                if (asset.body(bone) != null && !into.bones.contains(bone)) {
                    into.bones.add(bone);
                }
            }
        }
    }

    /** The group goes; its bodies are in none after. */
    public static void deleteGroup(PhysicsAsset asset, String name) {
        asset.collisionGroups.removeIf(group -> group.name.equals(name));
    }

    /** Every body of {@code from} into {@code into}, and {@code from} gone. */
    public static void mergeGroup(PhysicsAsset asset, String from, String into) {
        CollisionGroup source = group(asset, from), target = group(asset, into);
        if (source == null || target == null || source == target) {
            return;
        }
        for (String bone : source.bones) {
            if (!target.bones.contains(bone)) {
                target.bones.add(bone);
            }
        }
        asset.collisionGroups.remove(source);
    }

    @Nullable
    public static CollisionGroup group(PhysicsAsset asset, @Nullable String name) {
        for (CollisionGroup group : asset.collisionGroups) {
            if (group.name.equals(name)) {
                return group;
            }
        }
        return null;
    }

    /** A body's shapes were edited by hand: generating again leaves them as they are now (doc 56 §17.2). */
    public static void shapesEdited(PhysicsBody body) {
        if (body.provenance.isGenerated()) {
            body.provenance.override(Provenance.SHAPES);
        }
    }

    /**
     * A body edited by hand, {@code before} as it was: what of what made it now differs is the author's, and making it again
     * leaves that — its shapes; for a chain's, its type, mass, damping and gravity scale too (doc 56 §17.14).
     */
    public static void bodyEdited(PhysicsBody body, PhysicsBody before) {
        Provenance provenance = body.provenance;
        if (!provenance.isGenerated()) {
            return;
        }
        if (!body.shapes.equals(before.shapes)) {
            provenance.override(Provenance.SHAPES);
        }
        if (Provenance.chainId(provenance.source) == null) {
            return;
        }
        if (body.physicsType != before.physicsType) {
            provenance.override(Provenance.TYPE);
        }
        if (body.overrideMass != before.overrideMass
                || body.massKg != before.massKg
                || body.massScale != before.massScale) {
            provenance.override(Provenance.MASS);
        }
        if (body.linearDamping != before.linearDamping || body.angularDamping != before.angularDamping) {
            provenance.override(Provenance.DAMPING);
        }
        if (body.gravityScale != before.gravityScale) {
            provenance.override(Provenance.GRAVITY);
        }
    }
}
