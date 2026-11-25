package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.Rotations;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Left and right (doc 56 §17.14.3): which bone is across the model from which, and a body, a joint or a part of one
 * made over on the other side — UE's Mirror. The other side is found by name as UE's mirror table names it
 * ({@code UAnimationSettings}' {@code MirrorFindReplaceExpressions}, the first rule that matches decides); a bone whose
 * name says no side, by where it stands mirrored across the model's x = 0 (beyond UE: a block model's bones are often
 * bone1, bone2…). Made over through model space, not in the bone's own frame as UE flips shapes (negated centre, a half
 * turn about x): that assumes left and right bones rigged as each other's mirror image, which a block model's are not.
 *
 * <p>A joint's frame made over is the reflection's, one of two ways round: as reflected, its twist axis turned to point the
 * same way as the original's would across the body — what the generator's humanoid joints do, their twist a bend across it
 * — or turned half round its z as well, the axis then pointing along the other side's bone the way the original points
 * along its own — the generator's other joints, twisting along the limb. The same joint either way, written two ways (the
 * second runs its twist the other way: its limits swap and change sign): made over onto a joint that is there it keeps
 * that one's way of writing it ({@link #turned}).
 */
public final class Mirror {

    private Mirror() {}

    // ------------------------------------------------------------------ names: UE's table, in its order

    private static final String[][] PREFIXES = {{"r_", "l_"}, {"l_", "r_"}, {"R_", "L_"}, {"L_", "R_"}};
    private static final String[][] SUFFIXES = {{"_l", "_r"}, {"_r", "_l"}, {"_R", "_L"}, {"_L", "_R"}};
    private static final String[][] WORDS = {{"right", "left"}, {"left", "right"}, {"Right", "Left"}, {"Left", "Right"}
    };
    private static final String[][] INFIXES = {
        {"_l_", "_r_"},
        {"_r_", "_l_"},
        {"_L_", "_R_"},
        {"_R_", "_L_"},
        {"_left_", "_right_"},
        {"_right_", "_left_"},
        {"_Left_", "_Right_"},
        {"_Right_", "_Left_"}
    };
    /** UE's last rule: these are their own other side */
    private static final Pattern MIDDLE =
            Pattern.compile("^(?:[sS]pine|[rR]oot|[pP]elvis|[nN]eck|[hH]ead|ik_hand_gun)");

    /** The name across from {@code name} by UE's rules — itself for one of the middle — or null when no rule matches. */
    @Nullable
    public static String mirrorName(String name) {
        for (String[] rule : PREFIXES) {
            if (name.startsWith(rule[0])) {
                return rule[1] + name.substring(rule[0].length());
            }
        }
        for (String[] rule : SUFFIXES) {
            if (name.endsWith(rule[0])) {
                return name.substring(0, name.length() - rule[0].length()) + rule[1];
            }
        }
        for (String[] rule : WORDS) {
            if (name.startsWith(rule[0])) {
                return rule[1] + name.substring(rule[0].length());
            }
        }
        for (String[] rule : WORDS) {
            if (name.endsWith(rule[0])) {
                return name.substring(0, name.length() - rule[0].length()) + rule[1];
            }
        }
        for (String[] rule : INFIXES) {
            // UE's ([^}]*)_l_([^}]*) is greedy: the last one
            int at = name.lastIndexOf(rule[0]);
            if (at >= 0) {
                return name.substring(0, at) + rule[1] + name.substring(at + rule[0].length());
            }
        }
        return MIDDLE.matcher(name).find() ? name : null;
    }

    // ------------------------------------------------------------------ the other side of each bone

    /** Each bone's other side in one rig, found once: one on the middle its own; one whose other side is not there, none. */
    public static final class Opposites {
        /** How near a bone's mirror image another must stand to be its other side, of the rig's size */
        private static final float NEAR = 0.02f;

        private final Skeleton skeleton;
        private final Map<String, String> other = new HashMap<>();
        private final Matrix4f[] modelFromBone;

        private Opposites(Skeleton skeleton) {
            this.skeleton = skeleton;
            int count = skeleton.jointCount();
            modelFromBone = new Matrix4f[count];
            Vector3f[] at = new Vector3f[count];
            Vector3f min = new Vector3f(Float.MAX_VALUE), max = new Vector3f(-Float.MAX_VALUE);
            Matrix4f scratch = new Matrix4f();
            for (int j = 0; j < count; j++) {
                modelFromBone[j] = skeleton.bindComponentTransform(j, new Matrix4f(), scratch);
                at[j] = modelFromBone[j].getTranslation(new Vector3f());
                min.min(at[j]);
                max.max(at[j]);
            }
            float near = Math.max(1.0e-4f, count < 2 ? 0 : max.distance(min) * NEAR);
            boolean[] named = new boolean[count];
            for (int j = 0; j < count; j++) {
                String name = skeleton.joint(j).name();
                String mirrored = mirrorName(name);
                if (mirrored != null) {
                    // the name says which side: the other is that name, or there is none (one side's skirt panel)
                    named[j] = true;
                    if (skeleton.indexOf(mirrored) >= 0) {
                        other.put(name, mirrored);
                    }
                }
            }
            for (int j = 0; j < count; j++) {
                if (named[j]) {
                    continue;
                }
                String name = skeleton.joint(j).name();
                if (Math.abs(at[j].x) <= near) {
                    other.put(name, name);
                    continue;
                }
                int k = nearestMirror(j, at, named, near);
                if (k >= 0 && nearestMirror(k, at, named, near) == j) {
                    other.put(name, skeleton.joint(k).name());
                }
            }
        }

        /** The unnamed bone standing nearest where {@code j}'s mirror image does, within {@code near}; -1 when none does. */
        private static int nearestMirror(int j, Vector3f[] at, boolean[] named, float near) {
            Vector3f image = new Vector3f(-at[j].x, at[j].y, at[j].z);
            int nearest = -1;
            float best = near;
            for (int k = 0; k < at.length; k++) {
                float distance = at[k].distance(image);
                if (k != j && !named[k] && Math.abs(at[k].x) > near && distance <= best) {
                    nearest = k;
                    best = distance;
                }
            }
            return nearest;
        }

        public static Opposites of(Skeleton skeleton) {
            return new Opposites(skeleton);
        }

        /** Whether these were found in that rig: the same object, which a rig reloaded is not. */
        public boolean isOf(Skeleton skeleton) {
            return this.skeleton == skeleton;
        }

        public Skeleton skeleton() {
            return skeleton;
        }

        /** The bone across from {@code bone}: itself on the middle, null when there is none. */
        @Nullable
        public String of(String bone) {
            return other.get(bone);
        }

        /** The bone's bind transform in model space, or null for a bone not in the rig. */
        @Nullable
        Matrix4f modelFromBone(String bone) {
            int joint = skeleton.indexOf(bone);
            return joint < 0 ? null : modelFromBone[joint];
        }
    }

    // ------------------------------------------------------------------ made over through model space

    /** The half turn about z a frame made over may take after the reflection: its x the reflection's, not reversed */
    private static final Quaternionf HALF_TURN_Z = new Quaternionf(0, 0, 1, 0);

    /**
     * A pose in {@code from}'s frame made over across the model into {@code to}'s, in place: the reflection conjugated onto
     * the frame (its x reversed from the reflection's), then — {@code turned} — half round its z.
     */
    static void across(Vector3f position, Quaternionf rotation, Matrix4f from, Matrix4f to, boolean turned) {
        Quaternionf fromTurn = Rotations.of(from, new Quaternionf());
        Vector3f at = fromTurn.transform(position, new Vector3f()).add(from.m30(), from.m31(), from.m32());
        Quaternionf turn = fromTurn.mul(rotation, new Quaternionf());
        at.x = -at.x;
        turn.set(turn.x, -turn.y, -turn.z, turn.w);
        if (turned) {
            turn.mul(HALF_TURN_Z);
        }
        Quaternionf toTurn = Rotations.of(to, new Quaternionf()).conjugate();
        toTurn.transform(at.sub(to.m30(), to.m31(), to.m32()), position);
        toTurn.mul(turn, rotation).normalize();
    }

    /** The frame's x in model space: a joint's twist axis, a pose of {@code bone}'s. */
    private static Vector3f axisX(Quaternionf rotation, Matrix4f bone) {
        return Rotations.of(bone, new Quaternionf()).mul(rotation).transform(new Vector3f(1, 0, 0));
    }

    /**
     * Whether {@code from} made over onto {@code to} turns half round its z: when {@code to}'s twist axis points the
     * reflection's way, so it keeps its own way of writing the joint; for a joint with no frames yet (null), when that keeps
     * the twist axis nearer the way the original's points.
     */
    public static boolean turned(PhysicsConstraint from, @Nullable PhysicsConstraint to, Opposites opposites) {
        Matrix4f fromBone = opposites.modelFromBone(from.childBone);
        if (fromBone == null) {
            return false;
        }
        Vector3f axis = axisX(from.childRotation, fromBone);
        Vector3f reflected = new Vector3f(-axis.x, axis.y, axis.z);
        Matrix4f toBone = to == null ? null : opposites.modelFromBone(to.childBone);
        if (toBone == null) {
            return reflected.dot(axis) >= 0;
        }
        return reflected.dot(axisX(to.childRotation, toBone)) >= 0;
    }

    /** A direction in {@code from}'s frame made over into {@code to}'s, in place. */
    static void acrossDirection(Vector3f direction, Matrix4f from, Matrix4f to) {
        Rotations.of(from, new Quaternionf()).transform(direction);
        direction.x = -direction.x;
        Rotations.of(to, new Quaternionf()).conjugate().transform(direction);
    }

    /** {@code shape} on {@code from}'s bone made over onto {@code to}'s: a copy, its name the other side's when it says one. */
    public static PhysicsShape across(PhysicsShape shape, Matrix4f from, Matrix4f to) {
        PhysicsShape made = shape.copy();
        across(made.center, made.rotation, from, to, false);
        if (made.kind == PhysicsShape.Kind.CONVEX) {
            // in its own frame the reflection is x's to flip; turned inside out, wound back
            float[] points = made.convexPoints.clone();
            for (int i = 0; i < points.length; i += 3) {
                points[i] = -points[i];
            }
            int[] triangles = made.convexTriangles.clone();
            for (int i = 0; i + 2 < triangles.length; i += 3) {
                int b = triangles[i + 1];
                triangles[i + 1] = triangles[i + 2];
                triangles[i + 2] = b;
            }
            made.convexPoints = points;
            made.convexTriangles = triangles;
        }
        if (made.kind == PhysicsShape.Kind.TAPERED_CAPSULE && made.oneSided) {
            // the side it pushes cloth to is its +X, which the reflection makes -X: half a turn about its own Y brings
            // that round to +X again and leaves the rest of it, symmetric across X and Z, as it was
            made.rotation.rotateY((float) Math.PI);
        }
        String name = mirrorName(shape.name);
        if (name != null) {
            made.name = name;
        }
        return made;
    }

    /**
     * A joint's settings made over to the other side, its frames made over {@code turned} or not: its targets the
     * reflection's in that frame — and, turned, its twist the other way round, the limits swapped and changing sign. The
     * swing limits are cones, the same either way.
     */
    public static void across(ConstraintProfile from, ConstraintProfile to, boolean turned) {
        to.set(from);
        Quaternionf target = from.orientationTarget;
        Vector3f spin = from.angularVelocityTarget;
        if (turned) {
            to.lowerTwistLimit = -from.upperTwistLimit;
            to.upperTwistLimit = -from.lowerTwistLimit;
            to.linearPositionTarget.y = -from.linearPositionTarget.y;
            to.linearVelocityTarget.y = -from.linearVelocityTarget.y;
            to.orientationTarget.set(-target.x, target.y, -target.z, target.w);
            to.angularVelocityTarget.set(-spin.x, spin.y, -spin.z);
        } else {
            to.linearPositionTarget.x = -from.linearPositionTarget.x;
            to.linearVelocityTarget.x = -from.linearVelocityTarget.x;
            to.orientationTarget.set(target.x, -target.y, -target.z, target.w);
            to.angularVelocityTarget.set(spin.x, -spin.y, -spin.z);
        }
    }

    // ------------------------------------------------------------------ parts

    /** A body's parts, each made over whole: what changed of one goes over, the rest of the other side stays its own */
    public enum BodyPart {
        SHAPES,
        TYPE,
        /** Mass, its scale and override, the centre of mass nudge and the inertia's */
        MASS,
        DAMPING,
        /** The gravity scale: a chain writes it */
        GRAVITY,
        /** Collision, gravity on or off and its falloff, sleep, material, physical animation… */
        OTHER
    }

    /** A joint's parts */
    public enum JointPart {
        /** Its frames — and which body is its parent, the caller's to say on the other side */
        FRAMES,
        /** Its settings, the default ones and each profile's */
        SETTINGS
    }

    public static EnumSet<BodyPart> changed(PhysicsBody before, PhysicsBody after) {
        EnumSet<BodyPart> parts = EnumSet.noneOf(BodyPart.class);
        PhysicsBody probe = after.copy();
        for (BodyPart part : BodyPart.values()) {
            copy(part, before, probe);
            if (!probe.equals(after)) {
                parts.add(part);
            }
            copy(part, after, probe);
        }
        return parts;
    }

    public static EnumSet<JointPart> changed(PhysicsConstraint before, PhysicsConstraint after) {
        EnumSet<JointPart> parts = EnumSet.noneOf(JointPart.class);
        if (!before.parentBone.equals(after.parentBone)
                || !before.childPosition.equals(after.childPosition)
                || !before.childRotation.equals(after.childRotation)
                || !before.parentPosition.equals(after.parentPosition)
                || !before.parentRotation.equals(after.parentRotation)) {
            parts.add(JointPart.FRAMES);
        }
        if (!before.profile.equals(after.profile)
                || !before.profiles.equals(after.profiles)
                || before.scaleLinearLimits != after.scaleLinearLimits) {
            parts.add(JointPart.SETTINGS);
        }
        return parts;
    }

    /** The part as it is in {@code from}, unmade over (one side's onto the same side) — what {@link #changed} compares. */
    private static void copy(BodyPart part, PhysicsBody from, PhysicsBody to) {
        switch (part) {
            case SHAPES -> {
                to.shapes.clear();
                from.shapes.forEach(shape -> to.shapes.add(shape.copy()));
            }
            case TYPE -> to.physicsType = from.physicsType;
            case MASS -> {
                to.overrideMass = from.overrideMass;
                to.massKg = from.massKg;
                to.massScale = from.massScale;
                to.centerOfMassNudge.set(from.centerOfMassNudge);
                to.inertiaScale.set(from.inertiaScale);
                to.inertiaConditioning = from.inertiaConditioning;
            }
            case DAMPING -> {
                to.linearDamping = from.linearDamping;
                to.angularDamping = from.angularDamping;
            }
            case GRAVITY -> to.gravityScale = from.gravityScale;
            case OTHER -> copyOther(from, to);
        }
    }

    private static void copyOther(PhysicsBody from, PhysicsBody to) {
        to.collisionEnabled = from.collisionEnabled;
        to.considerForBounds = from.considerForBounds;
        to.physicalMaterial = from.physicalMaterial;
        to.enableGravity = from.enableGravity;
        to.gravityFalloff = from.gravityFalloff;
        to.useCcd = from.useCcd;
        to.collideBlocks = from.collideBlocks;
        to.collideRigidBodies = from.collideRigidBodies;
        to.collideEntities = from.collideEntities;
        to.sleepFamily = from.sleepFamily;
        to.sleepThresholdMultiplier = from.sleepThresholdMultiplier;
        to.skipScaleFromAnimation = from.skipScaleFromAnimation;
        to.physicalAnimation.clear();
        from.physicalAnimation.forEach((profile, settings) -> to.physicalAnimation.put(profile, settings.copy()));
    }

    /**
     * {@code part} of {@code from} made over onto {@code to}, the body across from it; false when a bone is not in the rig. A
     * body the generator or a chain made keeps what changed as edited by hand (its provenance overridden).
     */
    public static boolean across(BodyPart part, PhysicsBody from, PhysicsBody to, Opposites opposites) {
        Matrix4f fromBone = opposites.modelFromBone(from.bone), toBone = opposites.modelFromBone(to.bone);
        if (fromBone == null || toBone == null) {
            return false;
        }
        PhysicsBody before = to.copy();
        switch (part) {
            case SHAPES -> {
                to.shapes.clear();
                from.shapes.forEach(shape -> to.shapes.add(across(shape, fromBone, toBone)));
            }
            case MASS -> {
                copy(part, from, to);
                acrossDirection(to.centerOfMassNudge, fromBone, toBone);
            }
            default -> copy(part, from, to);
        }
        PhysicsAssetEdits.bodyEdited(to, before);
        return true;
    }

    /**
     * {@code part} of {@code from} made over onto {@code to}, the joint across from it — its frames into its own two bones,
     * whichever its parent is — one way round or the other ({@link #turned}, asked before either part changes {@code to});
     * false when a bone is not in the rig. A generated joint keeps it as edited by hand.
     */
    public static boolean across(
            JointPart part, PhysicsConstraint from, PhysicsConstraint to, Opposites opposites, boolean turned) {
        PhysicsConstraint before = to.copy();
        if (part == JointPart.SETTINGS) {
            across(from.profile, to.profile, turned);
            to.scaleLinearLimits = from.scaleLinearLimits;
            to.profiles.clear();
            from.profiles.forEach((name, profile) -> {
                ConstraintProfile made = new ConstraintProfile();
                across(profile, made, turned);
                to.profiles.put(name, made);
            });
        } else {
            Matrix4f fromChild = opposites.modelFromBone(from.childBone),
                    toChild = opposites.modelFromBone(to.childBone);
            Matrix4f fromParent = opposites.modelFromBone(from.parentBone),
                    toParent = opposites.modelFromBone(to.parentBone);
            if (fromChild == null || toChild == null || fromParent == null || toParent == null) {
                return false;
            }
            to.childPosition.set(from.childPosition);
            to.childRotation.set(from.childRotation);
            across(to.childPosition, to.childRotation, fromChild, toChild, turned);
            to.parentPosition.set(from.parentPosition);
            to.parentRotation.set(from.parentRotation);
            across(to.parentPosition, to.parentRotation, fromParent, toParent, turned);
        }
        ConstraintEdits.edited(to, before);
        return true;
    }

    /**
     * Every bone of {@code bones} across: null when one has none, or when they are their own across as a set — on the
     * middle, or both sides already (a chain starting at both sleeves is its own mirror image).
     */
    @Nullable
    public static List<String> across(List<String> bones, Opposites opposites) {
        List<String> made = new ArrayList<>(bones.size());
        for (String bone : bones) {
            String other = opposites.of(bone);
            if (other == null) {
                return null;
            }
            made.add(other);
        }
        return new HashSet<>(made).equals(new HashSet<>(bones)) ? null : made;
    }

    /** Whether {@code bones} across are themselves: a chain on the middle, or on both sides already. */
    public static boolean ownMirror(List<String> bones, Opposites opposites) {
        List<String> made = new ArrayList<>(bones.size());
        for (String bone : bones) {
            String other = opposites.of(bone);
            if (other == null) {
                return false;
            }
            made.add(other);
        }
        return new HashSet<>(made).equals(new HashSet<>(bones));
    }

    /** The joint whose child is {@code bone}, or null. */
    @Nullable
    public static PhysicsConstraint jointOf(PhysicsAsset asset, String bone) {
        for (PhysicsConstraint constraint : asset.constraints) {
            if (constraint.childBone.equals(bone)) {
                return constraint;
            }
        }
        return null;
    }
}
