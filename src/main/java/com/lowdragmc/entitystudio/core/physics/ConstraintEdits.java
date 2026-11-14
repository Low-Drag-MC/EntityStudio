package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import java.util.Set;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What the physics asset editor does to a constraint — UE's physics asset editor's constraint commands, on the asset
 * alone so they can be tested without one: make one between two bodies, snap or reset its frames, turn its axes, lock and
 * free its angles, the presets, its settings onto another.
 *
 * <p>Frames are worked out at the rig's bind pose, where the editor shows the model.
 */
public final class ConstraintEdits {

    /** UE's {@code EConstraintTransformComponentFlags}: which parts of the frames a snap puts back */
    public enum Snap {
        CHILD_POSITION,
        CHILD_ROTATION,
        PARENT_POSITION,
        PARENT_ROTATION
    }

    public static final Set<Snap> SNAP_ALL = Set.of(Snap.values());

    /** UE's three angles, as its 1 / 2 / 3 keys name them */
    public enum Angle {
        SWING1,
        SWING2,
        TWIST
    }

    /**
     * UE's presets ({@code ConstraintUtils.cpp}, limits overwritten as its editor does) and two of ours: a joint locked
     * whole, and one that only keeps the two bodies within a distance.
     */
    public enum Preset {
        BALL_AND_SOCKET,
        HINGE,
        PRISMATIC,
        SKELETAL,
        FIXED,
        DISTANCE
    }

    /** The distance preset's reach, blocks: a short leash */
    public static final float DISTANCE_LIMIT = 0.25f;

    private ConstraintEdits() {}

    /**
     * UE's {@code MakeNewConstraint} ({@code FPhysicsAssetEditorSharedData::MakeNewConstraints} and
     * {@code InitConstraintSetup}): a new joint between two bodies, named {@code UserConstraint_N} — a name of no bone,
     * so generating bodies leaves it alone — its frames snapped to the child bone, the two bodies kept from colliding.
     * Null when the two are one body.
     */
    @Nullable
    public static PhysicsConstraint make(PhysicsAsset asset, @Nullable Skeleton skeleton, String child, String parent) {
        if (child.equals(parent)) {
            return null;
        }
        PhysicsConstraint constraint = new PhysicsConstraint(child, parent);
        constraint.name = userName(asset);
        if (skeleton != null) {
            snap(constraint, skeleton, SNAP_ALL);
        }
        // UE keeps the pair apart in its table; ours is the joint's own switch, as generated joints have it
        constraint.profile.disableCollision = true;
        asset.constraints.add(constraint);
        return constraint;
    }

    /** UE's {@code MakeUniqueNewConstraintName}: {@code UserConstraint}, then {@code UserConstraint_0}, {@code _1}… */
    public static String userName(PhysicsAsset asset) {
        String name = "UserConstraint";
        for (int i = 0; asset.constraint(name) != null; i++) {
            name = "UserConstraint_" + i;
        }
        return name;
    }

    /**
     * UE's {@code SnapTransformsToDefault}: the joint at the child bone's origin, its frames the child bone's axes — the child
     * frame the bone itself, the parent frame the child bone as the parent bone sees it at the bind pose. Each part on its
     * own, as UE's four snaps.
     */
    public static void snap(PhysicsConstraint constraint, Skeleton skeleton, Set<Snap> parts) {
        int child = skeleton.indexOf(constraint.childBone), parent = skeleton.indexOf(constraint.parentBone);
        if (parts.contains(Snap.CHILD_POSITION)) {
            constraint.childPosition.zero();
        }
        if (parts.contains(Snap.CHILD_ROTATION)) {
            constraint.childRotation.identity();
        }
        if (child < 0 || parent < 0) {
            return;
        }
        Matrix4f relative = AffineInverse.invert(bind(skeleton, parent)).mul(bind(skeleton, child));
        if (parts.contains(Snap.PARENT_POSITION)) {
            relative.getTranslation(constraint.parentPosition);
        }
        if (parts.contains(Snap.PARENT_ROTATION)) {
            constraint.parentRotation.set(Rotations.of(relative, new Quaternionf()));
        }
    }

    /**
     * UE's Reset ({@code SetConstraintRelTM} with nothing between the frames): the child frame put where the parent frame is,
     * so at the bind pose the joint is at rest — no swing, no twist, no gap.
     */
    public static void reset(PhysicsConstraint constraint, Skeleton skeleton) {
        int child = skeleton.indexOf(constraint.childBone), parent = skeleton.indexOf(constraint.parentBone);
        if (child < 0 || parent < 0) {
            return;
        }
        Matrix4f parentFrame =
                bind(skeleton, parent).translate(constraint.parentPosition).rotate(constraint.parentRotation);
        setChildFrame(constraint, skeleton, child, parentFrame);
    }

    /**
     * UE's Q ({@code CycleCurrentConstraintOrientation}): the parent frame's axes moved round — its x where its y was, y where
     * z was, z where x was — and the child frame with it, so the joint's angles stay what they are. Three presses bring it
     * back. How a twist meant for a bone's x is put along a limb that runs on its y.
     */
    public static void cycleOrientation(PhysicsConstraint constraint, Skeleton skeleton) {
        int child = skeleton.indexOf(constraint.childBone), parent = skeleton.indexOf(constraint.parentBone);
        if (child < 0 || parent < 0) {
            return;
        }
        Matrix4f parentBind = bind(skeleton, parent);
        Matrix4f parentFrame =
                new Matrix4f(parentBind).translate(constraint.parentPosition).rotate(constraint.parentRotation);
        Matrix4f childFrame =
                bind(skeleton, child).translate(constraint.childPosition).rotate(constraint.childRotation);
        Matrix4f relative = AffineInverse.of(parentFrame, new Matrix4f()).mul(childFrame);
        // the new axes as the old frame sees them: x = old y, y = old z, z = old x (UE's CycleMatrixRows)
        Quaternionf cycle = new Quaternionf().setFromNormalized(new Matrix3f(0, 1, 0, 0, 0, 1, 1, 0, 0));
        constraint.parentRotation.mul(cycle).normalize();
        Matrix4f turned =
                new Matrix4f(parentBind).translate(constraint.parentPosition).rotate(constraint.parentRotation);
        setChildFrame(constraint, skeleton, child, turned.mul(relative));
    }

    private static void setChildFrame(PhysicsConstraint constraint, Skeleton skeleton, int child, Matrix4f world) {
        Matrix4f local = AffineInverse.invert(bind(skeleton, child)).mul(world);
        local.getTranslation(constraint.childPosition);
        constraint.childRotation.set(Rotations.of(local, new Quaternionf()));
    }

    private static Matrix4f bind(Skeleton skeleton, int joint) {
        return skeleton.bindComponentTransform(joint, new Matrix4f(), new Matrix4f());
    }

    /** UE's 1 / 2 / 3 ({@code ToggleConstraint}): a limited angle locked, any other limited. */
    public static void toggleLock(ConstraintProfile profile, Angle angle) {
        switch (angle) {
            case SWING1 -> profile.swing1Motion = flipped(profile.swing1Motion);
            case SWING2 -> profile.swing2Motion = flipped(profile.swing2Motion);
            case TWIST -> profile.twistMotion = flipped(profile.twistMotion);
        }
    }

    private static JointMotion flipped(JointMotion motion) {
        return motion == JointMotion.LIMITED ? JointMotion.LOCKED : JointMotion.LIMITED;
    }

    /**
     * UE's 4 ({@code CycleCurrentConstraintActive}): one angle limited and the other two locked, moving on swing 1 → swing 2
     * → twist with each press.
     */
    public static void cycleActive(ConstraintProfile p) {
        if (p.swing1Motion != JointMotion.LIMITED && p.swing2Motion != JointMotion.LIMITED) {
            p.angularMotion(JointMotion.LOCKED, JointMotion.LIMITED, JointMotion.LOCKED);
        } else if (p.swing2Motion != JointMotion.LIMITED && p.twistMotion != JointMotion.LIMITED) {
            p.angularMotion(JointMotion.LOCKED, JointMotion.LOCKED, JointMotion.LIMITED);
        } else {
            p.angularMotion(JointMotion.LIMITED, JointMotion.LOCKED, JointMotion.LOCKED);
        }
    }

    /** The preset's motions and limits; everything else — drives, softness, behaviour — as it was (UE). */
    public static void apply(ConstraintProfile p, Preset preset) {
        switch (preset) {
            case BALL_AND_SOCKET -> {
                p.linearMotion(JointMotion.LOCKED);
                p.angularMotion(JointMotion.FREE, JointMotion.FREE, JointMotion.FREE);
                limits(p, 0, 0, 0);
            }
            case HINGE -> {
                p.linearMotion(JointMotion.LOCKED);
                p.angularMotion(JointMotion.FREE, JointMotion.LOCKED, JointMotion.LOCKED);
                limits(p, 0, 0, 45);
            }
            case PRISMATIC -> {
                p.linearMotion(JointMotion.LOCKED);
                p.linearXMotion = JointMotion.FREE;
                p.angularMotion(JointMotion.LOCKED, JointMotion.LOCKED, JointMotion.LOCKED);
                limits(p, 0, 0, 0);
            }
            case SKELETAL -> {
                p.linearMotion(JointMotion.LOCKED);
                p.angularMotion(JointMotion.LIMITED, JointMotion.LIMITED, JointMotion.LIMITED);
                limits(p, 45, 45, 15);
            }
            case FIXED -> {
                p.linearMotion(JointMotion.LOCKED);
                p.angularMotion(JointMotion.LOCKED, JointMotion.LOCKED, JointMotion.LOCKED);
            }
            case DISTANCE -> {
                p.linearMotion(JointMotion.LIMITED);
                p.linearLimit = DISTANCE_LIMIT;
                p.angularMotion(JointMotion.FREE, JointMotion.FREE, JointMotion.FREE);
            }
        }
    }

    /** UE's one twist angle is ours either way of zero. */
    private static void limits(ConstraintProfile p, float swing1, float swing2, float twist) {
        p.swing1Limit = swing1;
        p.swing2Limit = swing2;
        p.lowerTwistLimit = -twist;
        p.upperTwistLimit = twist;
    }

    /** Which preset the settings are as they stand, UE's {@code IsHinge} and the rest; null for none. */
    @Nullable
    public static Preset presetOf(ConstraintProfile p) {
        boolean linearLocked = p.linearXMotion == JointMotion.LOCKED
                && p.linearYMotion == JointMotion.LOCKED
                && p.linearZMotion == JointMotion.LOCKED;
        int angularFree = (p.swing1Motion != JointMotion.LOCKED ? 1 : 0)
                + (p.swing2Motion != JointMotion.LOCKED ? 1 : 0)
                + (p.twistMotion != JointMotion.LOCKED ? 1 : 0);
        if (linearLocked && angularFree == 0) {
            return Preset.FIXED;
        }
        if (linearLocked && angularFree == 1) {
            return Preset.HINGE;
        }
        if (linearLocked
                && p.swing1Motion == JointMotion.LIMITED
                && p.swing2Motion == JointMotion.LIMITED
                && p.twistMotion == JointMotion.LIMITED) {
            return Preset.SKELETAL;
        }
        if (linearLocked && angularFree > 1) {
            return Preset.BALL_AND_SOCKET;
        }
        if (!linearLocked && angularFree == 0) {
            return Preset.PRISMATIC;
        }
        if (p.linearXMotion == JointMotion.LIMITED
                && p.linearYMotion == JointMotion.LIMITED
                && p.linearZMotion == JointMotion.LIMITED
                && angularFree == 3) {
            return Preset.DISTANCE;
        }
        return null;
    }

    /**
     * UE's Paste Constraint Properties ({@code CopyConstraintProperties(…, bKeepOriginalRotation = true)}): what one joint
     * shows, into the settings another's are being edited in — UE's edit buffer, which goes into the current profile's slot.
     * Where the joint is, between which bodies, and its other profiles stay its own.
     */
    public static void copySettings(ConstraintProfile from, ConstraintProfile to) {
        to.set(from);
    }

    /**
     * A generated joint edited by hand: what of it now differs from {@code before} — its frames, and each of the three angles
     * of its default settings — is the author's, and generating again leaves it (doc 56 §17.2; a body's shapes are marked so
     * too). A profile's settings need no mark: generating writes only the default.
     */
    public static void edited(PhysicsConstraint constraint, PhysicsConstraint before) {
        if (!constraint.provenance.isGenerated()) {
            return;
        }
        if (!constraint.childPosition.equals(before.childPosition)
                || !constraint.childRotation.equals(before.childRotation)
                || !constraint.parentPosition.equals(before.parentPosition)
                || !constraint.parentRotation.equals(before.parentRotation)) {
            constraint.provenance.override(Provenance.FRAMES);
        }
        anglesEdited(constraint, before.profile);
    }

    /** {@link #edited} for the joint's default settings alone, {@code before} what they were. */
    public static void anglesEdited(PhysicsConstraint constraint, ConstraintProfile before) {
        Provenance provenance = constraint.provenance;
        if (!provenance.isGenerated()) {
            return;
        }
        ConstraintProfile now = constraint.profile;
        if (now.twistMotion != before.twistMotion
                || now.lowerTwistLimit != before.lowerTwistLimit
                || now.upperTwistLimit != before.upperTwistLimit) {
            provenance.override(Provenance.TWIST);
        }
        if (now.swing1Motion != before.swing1Motion || now.swing1Limit != before.swing1Limit) {
            provenance.override(Provenance.SWING1);
        }
        if (now.swing2Motion != before.swing2Motion || now.swing2Limit != before.swing2Limit) {
            provenance.override(Provenance.SWING2);
        }
        // a chain's pull back to the pose; the generator makes no drive
        if (Provenance.chainId(provenance.source) != null
                && (now.angularDriveMode != before.angularDriveMode
                        || !now.slerpDrive.equals(before.slerpDrive)
                        || !now.twistDrive.equals(before.twistDrive)
                        || !now.swingDrive.equals(before.swingDrive))) {
            provenance.override(Provenance.DRIVE);
        }
    }

    /** Takes these joints out — the bodies stay, and a pair a joint kept apart collides again unless a rule says otherwise. */
    public static void delete(PhysicsAsset asset, Set<String> names) {
        asset.constraints.removeIf(constraint -> names.contains(constraint.name));
    }

    /** At the bind pose, the child frame relative to the parent frame — what the joint's angles are measured from. */
    public static Quaternionf restTurn(PhysicsConstraint constraint, Skeleton skeleton) {
        int child = skeleton.indexOf(constraint.childBone), parent = skeleton.indexOf(constraint.parentBone);
        if (child < 0 || parent < 0) {
            return new Quaternionf();
        }
        Quaternionf parentFrame =
                Rotations.of(bind(skeleton, parent), new Quaternionf()).mul(constraint.parentRotation);
        Quaternionf childFrame =
                Rotations.of(bind(skeleton, child), new Quaternionf()).mul(constraint.childRotation);
        return parentFrame.invert().mul(childFrame).normalize();
    }

    /** At the bind pose, how far apart the joint's two frames are, blocks. */
    public static float restGap(PhysicsConstraint constraint, Skeleton skeleton) {
        int child = skeleton.indexOf(constraint.childBone), parent = skeleton.indexOf(constraint.parentBone);
        if (child < 0 || parent < 0) {
            return 0;
        }
        Vector3f a = bind(skeleton, parent).transformPosition(new Vector3f(constraint.parentPosition));
        Vector3f b = bind(skeleton, child).transformPosition(new Vector3f(constraint.childPosition));
        return a.distance(b);
    }
}
