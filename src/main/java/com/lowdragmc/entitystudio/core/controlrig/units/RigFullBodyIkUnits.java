package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigDrawInterface;
import com.lowdragmc.entitystudio.core.controlrig.RigSelectedDrawing;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.ik.pbik.PbikBoneSettings;
import com.lowdragmc.entitystudio.core.ik.pbik.PbikEffectorSettings;
import com.lowdragmc.entitystudio.core.ik.pbik.PbikLimitType;
import com.lowdragmc.entitystudio.core.ik.pbik.PbikSolver;
import com.lowdragmc.entitystudio.core.ik.pbik.PbikSolverSettings;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3fc;

/**
 * Full Body IK: one solve that reaches any number of goals at once by bending every bone between them and a root,
 * each within its limits, and three nodes that make what it is given.
 *
 * @implNote Unreal's {@code RigUnit_PBIK} (Plugins/Experimental/FullBodyIK/Source/PBIK/Private/RigUnit_PBIK.cpp) over
 *     a port of its solver ({@link PbikSolver}). Where this departs from it:
 *     <ul>
 *       <li>Joint limits are measured from the rig's initial pose: the frame a joint's angles are measured in is the
 *           parent bone's rotation now times the child's initial rotation relative to it. Unreal measures from the
 *           pose coming in, with the initial pose's axes (PBIKConstraint.cpp:244-285), which is the same only when
 *           the pose coming in is the initial pose. A locked axis keeps the initial pose's angle. An excluded bone
 *           between the two is taken where the pose coming in has it, as it is carried and not solved.
 *       <li>A single locked axis, and a limited range narrower than 2 degrees, are enforced; Unreal ignores the
 *           first and locks the second at 0 (PBIKConstraint.cpp:129-176).
 *       <li>Three locked axes keep the initial local rotation exactly; Unreal's comparison of {@code A * B^-1}
 *           (PBIKConstraint.cpp:137-139) keeps it only when it commutes with the error.
 *       <li>The angle about y is the right-hand turn, as the other two and this project's Euler angles are; Unreal
 *           negates it (PBIKConstraint.cpp:283), to match its rotator's pitch.
 *       <li>The solver is set up again when the rig, its elements, the root, the goals' bones (in order) or the
 *           excluded bones change. Unreal hashes the goals' and the bone settings' bone names only
 *           (RigUnit_PBIK.cpp:25-35): it misses a new root, new excluded bones and a changed hierarchy, and sets
 *           everything up again for a changed bone setting, which here is only looked up again. The initial pose a
 *           limited joint is measured from is read each frame, so a changed initial pose is followed without one.
 *       <li>Only the bones it moves are written back, root first, their children carried along; Unreal writes every
 *           bone of the rig (:197-203), which comes to the same pose.
 *       <li>The skeleton handed to the solver is the root and the bones under it, which are all the solve reads;
 *           Unreal hands it every bone. A goal on a bone that does not hang under the root is left out with a
 *           warning, where Unreal's solver refuses to start at all.
 *       <li>Preferred angles are this project's Euler angles; lengths and masses are blocks
 *           ({@link PbikSolver}).
 *       <li>No debug pin: Unreal's draws one box at the origin. {@link Work#drawLimits} draws the limits.
 *     </ul>
 */
public final class RigFullBodyIkUnits {

    private RigFullBodyIkUnits() {}

    private static final String CATEGORY = "IK";

    /**
     * What {@link #fullBodyIk} remembers: the solver set up for the rig's skeleton, which of the rig's bones each of
     * its bones is, and which of its goals and bone settings each one handed in is. Selected in a rig editor, the node
     * draws its limits ({@link #drawLimits}).
     */
    public static final class Work implements RigSelectedDrawing {
        final PbikSolver solver = new PbikSolver();
        final PbikSolverSettings solverSettings = new PbikSolverSettings();
        final PbikEffectorSettings goal = new PbikEffectorSettings();

        @Nullable
        private RigHierarchy hierarchy;

        private int topology = -1;

        @Nullable
        private RigElementKey rootKey;

        private final RigArray excluded = new RigArray(RigElementKey.TYPE);
        private RigElementKey[] effectorKeys = new RigElementKey[0];
        /** For each goal handed in, its goal in the solver, or -1 for one that is left out. */
        private int[] effectorIndex = new int[0];

        private int effectorCount;
        /** The solver's bones, the rig's bone for each. */
        private RigTransformElement[] elements = new RigTransformElement[0];

        /** For each of the solver's bones, its parent among them, or -1. */
        private int[] parents = new int[0];
        /** For each of the solver's bones, the excluded bone it hangs from directly, or null for none. */
        private RigTransformElement[] carriedBy = new RigTransformElement[0];
        /**
         * For each of the solver's bones, the turn its reference rotation is its initial rotation turned by: the turn
         * of the excluded bones above it from their initial pose to the pose coming in. Identity for every bone with
         * no excluded bone above it.
         */
        private Quaternionf[] referenceTurns = new Quaternionf[0];

        private boolean anyCarried;
        private int boneCount;
        /** For each of the rig's elements by index, its bone in the solver, or -1. */
        private int[] solverBoneOf = new int[0];

        private RigElementKey[] settingKeys = new RigElementKey[0];
        /** For each bone setting handed in, the solver's settings it is copied into, or null for a bone not solved. */
        private PbikBoneSettings[] settingTargets = new PbikBoneSettings[0];
        /** -1 until the bone settings handed in have been looked up. */
        private int settingCount = -1;

        /** How many times the solver has been set up: for a test to see that a frame does not. */
        int rebuilds;

        private final Trs scratch = new Trs();
        private final Vector3d origin = new Vector3d();
        private final Quaterniond frame = new Quaterniond();
        private final Vector3d angles = new Vector3d();
        private final Vector3d axisX = new Vector3d();
        private final Vector3d axisY = new Vector3d();
        private final Vector3d axisZ = new Vector3d();
        private final Vector3d direction = new Vector3d();

        /** The solver, as set up for the rig last solved: for a debugger or a test to look into. */
        public PbikSolver solver() {
            return solver;
        }

        private boolean builtFor(RigHierarchy h, RigElementKey root, RigArray effectors, RigArray excludedBones) {
            if (hierarchy != h
                    || topology != h.topologyVersion()
                    || !root.equals(rootKey)
                    || effectorCount != effectors.size()
                    || !excluded.sameAs(excludedBones)) {
                return false;
            }
            for (int e = 0; e < effectorCount; e++) {
                if (!effectorKeys[e].equals(effectors.<FullBodyIkEffector>get(e).bone)) {
                    return false;
                }
            }
            return true;
        }

        private void build(
                RigHierarchy h, RigElementKey root, RigArray effectors, RigArray excludedBones, RigContext context) {
            rebuilds++;
            hierarchy = h;
            topology = h.topologyVersion();
            rootKey = root;
            excluded.set(excludedBones);
            effectorCount = effectors.size();
            if (effectorKeys.length < effectorCount) {
                effectorKeys = new RigElementKey[effectorCount];
                effectorIndex = new int[effectorCount];
            }
            for (int e = 0; e < effectorCount; e++) {
                effectorKeys[e] = effectors.<FullBodyIkEffector>get(e).bone;
                effectorIndex[e] = -1;
            }
            settingCount = -1;
            solver.reset();
            boneCount = 0;
            anyCarried = false;
            if (solverBoneOf.length < h.size()) {
                solverBoneOf = new int[h.size()];
            }
            Arrays.fill(solverBoneOf, -1);
            if (!(h.find(root) instanceof RigBoneElement rootBone)) {
                if (root.isValid()) {
                    context.report(RigContext.Severity.WARNING, "Full Body IK: the rig has no bone " + root);
                }
                return;
            }
            // the root and every bone under it, each after its parent; an excluded bone's children hang from the
            // first bone above it that is not excluded
            for (RigElement element : h.traversed()) {
                if (!(element instanceof RigBoneElement bone)) {
                    continue;
                }
                int parent = -1;
                RigTransformElement carrier = null;
                if (bone != rootBone) {
                    RigTransformElement above = bone.firstParent();
                    while (above != null && isExcluded(above.key())) {
                        above = above.firstParent();
                    }
                    parent = above == null ? -1 : solverBoneOf[above.index()];
                    if (parent < 0) {
                        continue;
                    }
                    if (above != bone.firstParent()) {
                        carrier = bone.firstParent();
                    }
                }
                h.getInitialGlobalTransform(bone, scratch);
                if (boneCount == elements.length) {
                    int grown = Math.max(16, boneCount * 2);
                    elements = Arrays.copyOf(elements, grown);
                    parents = Arrays.copyOf(parents, grown);
                    carriedBy = Arrays.copyOf(carriedBy, grown);
                    referenceTurns = Arrays.copyOf(referenceTurns, grown);
                }
                elements[boneCount] = bone;
                parents[boneCount] = parent;
                carriedBy[boneCount] = carrier;
                if (referenceTurns[boneCount] == null) {
                    referenceTurns[boneCount] = new Quaternionf();
                }
                referenceTurns[boneCount].identity();
                anyCarried |= carrier != null;
                solverBoneOf[bone.index()] = boneCount;
                solver.addBone(parent, scratch.translation, scratch.rotation, bone == rootBone);
                boneCount++;
            }
            int goals = 0;
            for (int e = 0; e < effectorCount; e++) {
                RigElementKey key = effectorKeys[e];
                RigElement element = h.find(key);
                int bone = element instanceof RigBoneElement ? solverBoneOf[element.index()] : -1;
                if (bone >= 0) {
                    effectorIndex[e] = solver.addEffector(bone);
                    goals++;
                } else if (key.isValid()) {
                    context.report(
                            RigContext.Severity.WARNING,
                            element instanceof RigBoneElement
                                    ? "Full Body IK: " + key + " does not hang under " + root + ", and has no goal"
                                    : "Full Body IK: the rig has no bone " + key + " for a goal");
                }
            }
            if (goals > 0 && !solver.initialize()) {
                context.report(RigContext.Severity.WARNING, "Full Body IK: could not set up the solve under " + root);
            }
        }

        private boolean isExcluded(RigElementKey key) {
            for (int i = 0, n = excluded.size(); i < n; i++) {
                if (key.equals(excluded.get(i))) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Hands the solver the rig's initial rotations of the bones either side of each joint that has a limit, which
         * the limit is measured from: read each frame, since the initial pose may change with nothing else changing
         * (the rig's construction run again, its initial pose taken from another skeleton).
         *
         * <p>An excluded bone between the two is not solved, only carried, so the child's limit is measured from it
         * where the pose coming in has it: each bone under one has its initial rotation turned by how far the excluded
         * bone has turned from its initial pose, relative to the bone carrying it. Read off the bones as they come in,
         * before the solve moves any.
         */
        private void readReferencePose(RigHierarchy h) {
            if (anyCarried) {
                for (int i = 0; i < boneCount; i++) {
                    Quaternionf turn = referenceTurns[i];
                    int parent = parents[i];
                    if (parent < 0) {
                        turn.identity();
                        continue;
                    }
                    turn.set(referenceTurns[parent]);
                    RigTransformElement carrier = carriedBy[i];
                    if (carrier != null) {
                        // initial(parent) * inputLocal(parent -> carrier) * initial(carrier)^-1
                        turn.mul(h.getInitialGlobalTransform(elements[parent], scratch).rotation)
                                .mul(h.getGlobalTransform(elements[parent], scratch)
                                        .rotation
                                        .conjugate())
                                .mul(h.getGlobalTransform(carrier, scratch).rotation)
                                .mul(h.getInitialGlobalTransform(carrier, scratch)
                                        .rotation
                                        .conjugate());
                    }
                }
            }
            for (int j = 0, n = solver.jointCount(); j < n; j++) {
                if (!solver.jointSettings(j).isFree()) {
                    int parent = solver.jointParentBone(j);
                    int child = solver.jointBone(j);
                    solver.setBoneReferenceRotation(parent, referenceRotation(h, parent));
                    solver.setBoneReferenceRotation(child, referenceRotation(h, child));
                }
            }
        }

        private Quaternionf referenceRotation(RigHierarchy h, int bone) {
            Quaternionf initial = h.getInitialGlobalTransform(elements[bone], scratch).rotation;
            return anyCarried ? initial.premul(referenceTurns[bone]) : initial;
        }

        /** Looks the bone settings up again when their bones have changed, and copies their numbers in. */
        private void applyBoneSettings(RigArray boneSettings) {
            int count = boneSettings.size();
            boolean changed = count != settingCount;
            for (int i = 0; i < count && !changed; i++) {
                changed = !settingKeys[i].equals(boneSettings.<FullBodyIkBoneSetting>get(i).bone);
            }
            if (changed) {
                // a bone whose setting was taken away goes back to the defaults
                solver.resetBoneSettings();
                if (settingKeys.length < count) {
                    settingKeys = new RigElementKey[count];
                    settingTargets = new PbikBoneSettings[count];
                }
                for (int i = 0; i < count; i++) {
                    RigElementKey key = boneSettings.<FullBodyIkBoneSetting>get(i).bone;
                    settingKeys[i] = key;
                    RigElement element = hierarchy.find(key);
                    int bone = element instanceof RigBoneElement ? solverBoneOf[element.index()] : -1;
                    settingTargets[i] = bone < 0 ? null : solver.boneSettings(bone);
                }
                settingCount = count;
            }
            for (int i = 0; i < count; i++) {
                if (settingTargets[i] != null) {
                    boneSettings.<FullBodyIkBoneSetting>get(i).copyTo(settingTargets[i]);
                }
            }
        }

        // ---------------------------------------------------------------------------------------- drawing

        @Override
        public void drawSelected(RigDrawInterface draw) {
            drawLimits(draw);
        }

        private static final int COLOR_X = 0xFFFF5050;
        private static final int COLOR_Y = 0xFF50E050;
        private static final int COLOR_Z = 0xFF5080FF;
        private static final int COLOR_PREFERRED = 0xFFFFE040;
        /** How big a joint's drawing is, against the bone above it. */
        private static final double RADIUS = 0.35;

        /**
         * Draws, in the rig's space, how far each limited joint may turn, as the last solve left it: at each joint, for
         * each limited axis a fan from its least angle to its most (red, green and blue for x, y and z) with the
         * angle it is at as a line, for each locked axis a short tick where it is held, and with preferred angles on,
         * a yellow line at each. Each angle is measured as the solve measures it. Draws nothing before a solve.
         */
        public void drawLimits(RigDrawInterface draw) {
            if (!solver.isReadyToSimulate() || !draw.isEnabled()) {
                return;
            }
            for (int j = 0, n = solver.jointCount(); j < n; j++) {
                PbikBoneSettings limits = solver.jointSettings(j);
                if (limits.isFree()) {
                    continue;
                }
                int bone = solver.jointBone(j);
                double radius = RADIUS * solver.boneLength(bone);
                if (radius <= 1e-6) {
                    continue;
                }
                solver.bonePosition(bone, origin);
                solver.jointLimitFrame(j, frame);
                solver.jointAngles(j, angles);
                frame.transform(1.0, 0.0, 0.0, axisX);
                frame.transform(0.0, 1.0, 0.0, axisY);
                frame.transform(0.0, 0.0, 1.0, axisZ);
                boolean preferred = limits.usePreferredAngles;
                // about each axis, from the axis the solve measures from: z for x and y, y for z
                drawAxis(
                        draw,
                        limits.x,
                        limits.minX,
                        limits.maxX,
                        angles.x,
                        preferred,
                        limits.preferredX,
                        axisX,
                        axisZ,
                        COLOR_X,
                        radius);
                drawAxis(
                        draw,
                        limits.y,
                        limits.minY,
                        limits.maxY,
                        angles.y,
                        preferred,
                        limits.preferredY,
                        axisY,
                        axisZ,
                        COLOR_Y,
                        radius);
                drawAxis(
                        draw,
                        limits.z,
                        limits.minZ,
                        limits.maxZ,
                        angles.z,
                        preferred,
                        limits.preferredZ,
                        axisZ,
                        axisY,
                        COLOR_Z,
                        radius);
            }
        }

        private void drawAxis(
                RigDrawInterface draw,
                PbikLimitType type,
                float min,
                float max,
                double angle,
                boolean preferred,
                float preferredAngle,
                Vector3d axis,
                Vector3d from,
                int color,
                double radius) {
            if (type == PbikLimitType.FREE) {
                return;
            }
            if (type == PbikLimitType.LOCKED) {
                at(axis, from, 0.0);
                draw.begin(RigDrawInterface.Primitive.LINES, color, 3f);
                vertex(draw, 0.75 * radius);
                vertex(draw, 1.1 * radius);
            } else {
                int segments = (int) Math.max(1, Math.min(48, Math.ceil((max - min) / 7.5)));
                draw.begin(RigDrawInterface.Primitive.LINE_STRIP, color, 1.5f);
                draw.vertex((float) origin.x, (float) origin.y, (float) origin.z);
                for (int k = 0; k <= segments; k++) {
                    at(axis, from, min + (max - min) * (double) k / segments);
                    vertex(draw, radius);
                }
                draw.vertex((float) origin.x, (float) origin.y, (float) origin.z);
                at(axis, from, angle);
                draw.begin(RigDrawInterface.Primitive.LINES, color, 3f);
                draw.vertex((float) origin.x, (float) origin.y, (float) origin.z);
                vertex(draw, radius);
            }
            if (preferred && Math.abs(preferredAngle) > 1e-6f) {
                at(axis, from, preferredAngle);
                draw.begin(RigDrawInterface.Primitive.LINES, COLOR_PREFERRED, 2f);
                draw.vertex((float) origin.x, (float) origin.y, (float) origin.z);
                vertex(draw, radius);
            }
        }

        /** {@code from} turned by {@code degrees} about {@code axis}, into {@link #direction}. */
        private void at(Vector3d axis, Vector3d from, double degrees) {
            from.rotateAxis(Math.toRadians(degrees), axis.x, axis.y, axis.z, direction);
        }

        private void vertex(RigDrawInterface draw, double distance) {
            draw.vertex(
                    (float) (origin.x + direction.x * distance), (float) (origin.y + direction.y * distance), (float)
                            (origin.z + direction.z * distance));
        }
    }

    /**
     * Reaches any number of goals at once by bending every bone between them and the root: a body reaching both
     * hands for a ledge while its feet stay planted, a creature whose every foot is somewhere else. Each joint keeps
     * within the limits its bone settings give it, which are measured from how it is in the rig's initial pose.
     *
     * <p>The bones between a goal and the root are moved; a goal's bone takes on the goal's rotation; whatever hangs
     * under the moved bones is carried along. A goal on a bone that does not hang under the root is left out.
     *
     * @param root          the bone the solve works up to, often the pelvis or the hips; bones above it are left
     *                      alone
     * @param effectors     the goals: for each, a bone, where it should be in the rig's space, and how it pulls
     * @param boneSettings  for the bones that need them: how stiff each is, how far it may turn about each of its
     *                      axes, and which way it prefers to bend
     * @param excludedBones bones the solve does not bend: each is carried rigidly by the bone above it
     * @param settings      settings for the whole solve
     */
    @RigUnit(
            id = "ik.full_body",
            name = "Full Body IK",
            category = CATEGORY,
            keywords = "fbik,pbik,ik,reach,whole body,limits,several,goals,effectors")
    public static void fullBodyIk(
            RigElementKey root,
            @RigUnit.Pin(elements = FullBodyIkEffector.class) RigArray effectors,
            @RigUnit.Pin(elements = FullBodyIkBoneSetting.class) RigArray boneSettings,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray excludedBones,
            FullBodyIkSettings settings,
            @RigUnit.State Work work,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (!work.builtFor(h, root, effectors, excludedBones)) {
            work.build(h, root, effectors, excludedBones, context);
        }
        PbikSolver solver = work.solver;
        if (!solver.isReadyToSimulate()) {
            return;
        }
        Trs scratch = work.scratch;
        RigTransformElement[] elements = work.elements;
        int bones = work.boneCount;
        for (int i = 0; i < bones; i++) {
            solver.setBoneTransform(i, h.getGlobalTransform(elements[i], scratch));
        }
        work.applyBoneSettings(boneSettings);
        work.readReferencePose(h);
        for (int e = 0, n = work.effectorCount; e < n; e++) {
            int index = work.effectorIndex[e];
            if (index < 0) {
                continue;
            }
            FullBodyIkEffector effector = effectors.get(e);
            effector.copyTo(work.goal);
            solver.setEffectorGoal(index, effector.transform.translation, effector.transform.rotation, work.goal);
        }
        settings.copyTo(work.solverSettings);
        solver.solve(work.solverSettings);
        // root first, so that what hangs under a bone moves with it before it is put where it was solved to
        for (int i = 0; i < bones; i++) {
            if (solver.isBoneSolved(i)) {
                h.setGlobalTransform(elements[i], solver.boneGlobalTransform(i, scratch), true);
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ makers

    /**
     * A goal for Full Body IK: a bone, where it should be, and how it pulls.
     *
     * @param bone           the bone the goal pulls on
     * @param transform      where the bone should be and how it should be turned, in the rig's space
     * @param positionAlpha  0 to 1: from where the bone is in the pose coming in (0) to the goal (1)
     * @param rotationAlpha  0 to 1: from how the bone is turned in the pose coming in (0) to how the goal is (1)
     * @param strengthAlpha  0 to 1: how hard the goal pulls; at 0 the bones up to the root only steady themselves
     *                       against other goals
     * @param chainDepth     how many bones up from this one its chain is, for the preferred angles, the pull-chain
     *                       alpha and the sub-iterations; 0 ends it at the nearest bone that branches or has a goal
     * @param pullChainAlpha 0 to 1: how much the chain is turned and moved as a whole towards the goal before the
     *                       solve. Helps long chains; may not suit tightly limited ones, like a robot's arm
     * @param pinRotation    0 to 1: how much the bone takes on the goal's rotation (1) rather than keeping its own (0)
     * @param effector       the goal
     */
    @RigUnit(
            id = "ik.full_body_effector",
            name = "Make Full Body IK Effector",
            category = CATEGORY,
            keywords = "fbik,goal,target",
            pure = true)
    public static void makeEffector(
            RigElementKey bone,
            Trs transform,
            @RigUnit.Pin(value = "1") float positionAlpha,
            @RigUnit.Pin(value = "1") float rotationAlpha,
            @RigUnit.Pin(value = "1") float strengthAlpha,
            int chainDepth,
            @RigUnit.Pin(value = "1") float pullChainAlpha,
            @RigUnit.Pin(value = "1") float pinRotation,
            @RigUnit.Out FullBodyIkEffector effector) {
        effector.bone = bone;
        effector.transform.set(transform);
        effector.positionAlpha = positionAlpha;
        effector.rotationAlpha = rotationAlpha;
        effector.strengthAlpha = strengthAlpha;
        effector.chainDepth = chainDepth;
        effector.pullChainAlpha = pullChainAlpha;
        effector.pinRotation = pinRotation;
    }

    /**
     * How one bone behaves in Full Body IK. Angles are in degrees, each the right-hand turn about one of the bone's
     * own axes as they are in the rig's initial pose, measured from how the joint is there.
     *
     * @param bone               the bone these settings are for
     * @param rotationStiffness  0 to 1: at higher values the bone resists turning, and others turn for it
     * @param positionStiffness  0 to 1: at higher values the bone resists being moved
     * @param x                  how far the bone may turn about its x axis: freely, between the two angles below, or
     *                           not at all
     * @param minX               with x limited, the least angle, -180 to 0
     * @param maxX               with x limited, the most angle, 0 to 180
     * @param y                  the same about its y axis
     * @param minY               with y limited, the least angle
     * @param maxY               with y limited, the most angle
     * @param z                  the same about its z axis
     * @param minZ               with z limited, the least angle
     * @param maxZ               with z limited, the most angle
     * @param usePreferredAngles whether the bone turns towards the preferred angles when its chain is squashed: the
     *                           first thing to try for a knee or an elbow that bends the wrong way
     * @param preferredAngles    the turn, as Euler angles in degrees, the bone prefers when its chain is squashed
     * @param setting            the settings
     */
    @RigUnit(
            id = "ik.full_body_bone_setting",
            name = "Make Full Body IK Bone Setting",
            category = CATEGORY,
            keywords = "fbik,limits,stiffness,preferred angles,joint",
            pure = true)
    public static void makeBoneSetting(
            RigElementKey bone,
            float rotationStiffness,
            float positionStiffness,
            FullBodyIkLimitType x,
            float minX,
            float maxX,
            FullBodyIkLimitType y,
            float minY,
            float maxY,
            FullBodyIkLimitType z,
            float minZ,
            float maxZ,
            boolean usePreferredAngles,
            Vector3fc preferredAngles,
            @RigUnit.Out FullBodyIkBoneSetting setting) {
        setting.bone = bone;
        setting.rotationStiffness = rotationStiffness;
        setting.positionStiffness = positionStiffness;
        setting.x = x;
        setting.minX = minX;
        setting.maxX = maxX;
        setting.y = y;
        setting.minY = minY;
        setting.maxY = maxY;
        setting.z = z;
        setting.minZ = minZ;
        setting.maxZ = maxZ;
        setting.usePreferredAngles = usePreferredAngles;
        setting.preferredAngles.set(preferredAngles);
    }

    /**
     * Settings for a whole Full Body IK solve.
     *
     * @param iterations            how many times every constraint is solved; more reaches tangled poses better and
     *                              costs more
     * @param subIterations         iterations of the goals' chains alone, everything else held still, before the
     *                              main ones
     * @param massMultiplier        makes every bone heavier: stiffer joints that need more iterations
     * @param allowStretch          whether bones may lengthen to reach their goals, for a cartoon stretch
     * @param rootBehavior          what the root does: moved with the body towards the goals first, kept where the
     *                              pose coming in has it, or solved like any other bone
     * @param prePullRotationAlpha  0 to 1: how much of the turn the goals make together the whole body is given first
     * @param prePullRotationAlphaX how much of that turn about the rig's x axis is kept
     * @param prePullRotationAlphaY about its y axis
     * @param prePullRotationAlphaZ about its z axis
     * @param prePullPositionAlpha  0 to 1: how much of the move the goals make together the whole body is given first
     * @param prePullPositionAlphaX how much of that move along the rig's x axis is kept
     * @param prePullPositionAlphaY along its y axis
     * @param prePullPositionAlphaZ along its z axis
     * @param globalPullChainAlpha  0 to 1: multiplies every goal's pull-chain alpha
     * @param maxAngle              the most, in degrees, one constraint turns a bone in one iteration; lower it if
     *                              the solve shakes apart
     * @param overRelaxation        1 to 2: pushes each correction further than it asks, to converge sooner at some
     *                              cost to stability
     * @param settings              the settings
     */
    @RigUnit(
            id = "ik.full_body_settings",
            name = "Make Full Body IK Settings",
            category = CATEGORY,
            keywords = "fbik,iterations,root,pre pull",
            pure = true)
    public static void makeSettings(
            @RigUnit.Pin(value = "20") int iterations,
            int subIterations,
            @RigUnit.Pin(value = "1") float massMultiplier,
            boolean allowStretch,
            FullBodyIkRootBehavior rootBehavior,
            float prePullRotationAlpha,
            @RigUnit.Pin(value = "1") float prePullRotationAlphaX,
            @RigUnit.Pin(value = "1") float prePullRotationAlphaY,
            @RigUnit.Pin(value = "1") float prePullRotationAlphaZ,
            @RigUnit.Pin(value = "1") float prePullPositionAlpha,
            @RigUnit.Pin(value = "1") float prePullPositionAlphaX,
            @RigUnit.Pin(value = "1") float prePullPositionAlphaY,
            @RigUnit.Pin(value = "1") float prePullPositionAlphaZ,
            @RigUnit.Pin(value = "1") float globalPullChainAlpha,
            @RigUnit.Pin(value = "30") float maxAngle,
            @RigUnit.Pin(value = "1.3") float overRelaxation,
            @RigUnit.Out FullBodyIkSettings settings) {
        settings.iterations = iterations;
        settings.subIterations = subIterations;
        settings.massMultiplier = massMultiplier;
        settings.allowStretch = allowStretch;
        settings.rootBehavior = rootBehavior;
        settings.prePullRotationAlpha = prePullRotationAlpha;
        settings.prePullRotationAlphaX = prePullRotationAlphaX;
        settings.prePullRotationAlphaY = prePullRotationAlphaY;
        settings.prePullRotationAlphaZ = prePullRotationAlphaZ;
        settings.prePullPositionAlpha = prePullPositionAlpha;
        settings.prePullPositionAlphaX = prePullPositionAlphaX;
        settings.prePullPositionAlphaY = prePullPositionAlphaY;
        settings.prePullPositionAlphaZ = prePullPositionAlphaZ;
        settings.globalPullChainAlpha = globalPullChainAlpha;
        settings.maxAngle = maxAngle;
        settings.overRelaxation = overRelaxation;
    }
}
