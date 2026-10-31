package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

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

    private PhysicsAssetEdits() {
    }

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
        PhysicsShape shape = switch (kind) {
            case SPHERE -> PhysicsShape.sphere(NEW_SHAPE_SIZE);
            case CAPSULE -> PhysicsShape.capsule(NEW_SHAPE_SIZE, NEW_SHAPE_SIZE / 2);
            case BOX -> PhysicsShape.box(NEW_SHAPE_SIZE / 4, NEW_SHAPE_SIZE / 4, NEW_SHAPE_SIZE / 4);
            case CONVEX -> throw new IllegalArgumentException("a convex hull is generated or duplicated, not added");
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
    public static void deleteShapes(PhysicsAsset asset, @Nullable Skeleton skeleton, String bone, Collection<Integer> indices) {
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
                if (constraint.parentBone.equals(bone) && asset.body(constraint.childBone) != null
                        && asset.constraintBetween(constraint.childBone, above) == null) {
                    rejoined.add(rejoin(constraint, above, skeleton));
                }
            }
        }
        asset.bodies.remove(body);
        asset.constraints.removeIf(constraint -> constraint.childBone.equals(bone) || constraint.parentBone.equals(bone));
        asset.constraints.addAll(rejoined);
        for (CollisionGroup group : asset.collisionGroups) {
            group.bones.remove(bone);
        }
        asset.pairRules.removeIf(rule -> rule.boneA().equals(bone) || rule.boneB().equals(bone));
    }

    /**
     * A copy of the joint with its parent end moved to {@code parent}, the joint staying where it is on the child. ⚠️ It keeps
     * the old joint's name and where it came from: generating everything again finds the generator's joint by name and puts
     * its end back where the generator would, rather than skipping a stranger and leaving the chain forked.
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
            Matrix4f inParent = parentBind.invertAffine().mul(joint);
            inParent.getTranslation(copy.parentPosition);
            copy.parentRotation.set(inParent.getUnnormalizedRotation(new Quaternionf()).normalize());
        }
        return copy;
    }

    /** The nearest bone above {@code bone} in the rig that has a body, or null. */
    @Nullable
    public static String bodyAbove(PhysicsAsset asset, Skeleton skeleton, String bone) {
        int joint = skeleton.indexOf(bone);
        for (int j = joint < 0 ? -1 : skeleton.joint(joint).parent(); j >= 0; j = skeleton.joint(j).parent()) {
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
    public static List<PhysicsBody> bodies(PhysicsAsset asset, Collection<String> bones, @Nullable Skeleton skeleton, boolean below) {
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

    /** A body's shapes were edited by hand: generating again leaves them as they are now (doc 56 §17.2). */
    public static void shapesEdited(PhysicsBody body) {
        if (body.provenance.isGenerated()) {
            body.provenance.override(Provenance.SHAPES);
        }
    }
}
