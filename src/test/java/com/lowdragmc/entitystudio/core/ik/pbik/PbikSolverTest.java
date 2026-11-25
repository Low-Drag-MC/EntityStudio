package com.lowdragmc.entitystudio.core.ik.pbik;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.ik.Trs;
import java.lang.management.ManagementFactory;
import java.util.Random;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * The full body solver on its own, on legs hanging down from a root: a root at the origin, a thigh a little below
 * it, a shin (the knee) one block below that, and the end of the leg one more block down; and a longer leg with a
 * foot. The bones are turned in their reference pose, so a joint's frame is not the rig's axes, and joint angles are
 * measured here with dot products in the frame the reference pose gives, not with the solver's own measuring.
 */
class PbikSolverTest {

    private static final Vector3f X = new Vector3f(1f, 0f, 0f);
    private static final Vector3f Y = new Vector3f(0f, 1f, 0f);
    private static final Vector3f Z = new Vector3f(0f, 0f, 1f);

    private static Quaternionf euler(float x, float y, float z) {
        return new Quaternionf()
                .rotationXYZ((float) Math.toRadians(x), (float) Math.toRadians(y), (float) Math.toRadians(z));
    }

    /** A skeleton in its reference pose: each bone's parent, and its place and turn in the rig's space. */
    private static final class Skeleton {
        final int[] parents;
        final Trs[] reference;

        /** Bone {@code i} is offset by {@code offsets[i]} in its parent's frame and turned by {@code turns[i]}. */
        Skeleton(int[] parents, Vector3f[] offsets, Quaternionf[] turns) {
            this.parents = parents;
            reference = new Trs[parents.length];
            for (int i = 0; i < parents.length; i++) {
                Trs t = new Trs();
                if (parents[i] < 0) {
                    t.translation.set(offsets[i]);
                    t.rotation.set(turns[i]);
                } else {
                    Trs p = reference[parents[i]];
                    p.rotation.transform(offsets[i], t.translation).add(p.translation);
                    p.rotation.mul(turns[i], t.rotation);
                }
                reference[i] = t;
            }
        }

        PbikSolver solver(int root, int... goals) {
            PbikSolver solver = new PbikSolver();
            for (int i = 0; i < parents.length; i++) {
                assertEquals(i, solver.addBone(parents[i], reference[i].translation, reference[i].rotation, i == root));
            }
            for (int goal : goals) {
                solver.addEffector(goal);
            }
            assertTrue(solver.initialize());
            return solver;
        }

        void input(PbikSolver solver, Trs[] pose) {
            for (int i = 0; i < pose.length; i++) {
                solver.setBoneTransform(i, pose[i]);
            }
        }

        Trs[] copy() {
            Trs[] out = new Trs[reference.length];
            for (int i = 0; i < out.length; i++) {
                out[i] = new Trs().set(reference[i]);
            }
            return out;
        }
    }

    /** Root, thigh, shin (the knee), end. */
    private static Skeleton leg() {
        return new Skeleton(
                new int[] {-1, 0, 1, 2},
                new Vector3f[] {
                    new Vector3f(), new Vector3f(0f, -0.2f, 0f), new Vector3f(0f, -1f, 0f), new Vector3f(0f, -1f, 0f)
                },
                new Quaternionf[] {new Quaternionf(), euler(10f, 25f, -5f), euler(5f, -15f, 20f), new Quaternionf()});
    }

    /**
     * Root, thigh, shin (the knee), foot (the ankle), the foot's end: a leg of three bones, its knee and its ankle each
     * bent 15 degrees about their x in the reference pose, as a rig's legs are made so that pulling their end in bends
     * them the way they bend.
     */
    private static Skeleton longLeg() {
        return new Skeleton(
                new int[] {-1, 0, 1, 2, 3},
                new Vector3f[] {
                    new Vector3f(),
                    new Vector3f(0f, -0.2f, 0f),
                    new Vector3f(0f, -1f, 0f),
                    new Vector3f(0f, -1f, 0f),
                    new Vector3f(0f, -0.6f, 0f)
                },
                new Quaternionf[] {
                    new Quaternionf(), euler(10f, 25f, -5f), euler(15f, 0f, 0f), euler(15f, 0f, 0f), new Quaternionf()
                });
    }

    private static Trs[] pose(PbikSolver solver, int count) {
        Trs[] out = new Trs[count];
        for (int i = 0; i < count; i++) {
            out[i] = solver.boneGlobalTransform(i, new Trs());
        }
        return out;
    }

    /**
     * How far {@code child} is turned about the x axis of its joint's frame (the parent's rotation now times the
     * child's reference rotation relative to it), the right-hand way: from the dot products of the child's z with the
     * frame's y and z.
     */
    private static double angleAboutX(Skeleton s, Trs[] now, int parent, int child) {
        Quaternionf frame = frame(s, now, parent, child);
        Vector3f fy = frame.transform(new Vector3f(Y));
        Vector3f fz = frame.transform(new Vector3f(Z));
        Vector3f cz = now[child].rotation.transform(new Vector3f(Z));
        return Math.toDegrees(Math.atan2(-cz.dot(fy), cz.dot(fz)));
    }

    /** How nearly the child's x axis lies along its joint frame's x: 1 for a joint that only turns about x. */
    private static double hingeAlignment(Skeleton s, Trs[] now, int parent, int child) {
        Vector3f fx = frame(s, now, parent, child).transform(new Vector3f(X));
        return now[child].rotation.transform(new Vector3f(X)).dot(fx);
    }

    private static Quaternionf frame(Skeleton s, Trs[] now, int parent, int child) {
        Quaternionf referenceLocal =
                new Quaternionf(s.reference[parent].rotation).conjugate().mul(s.reference[child].rotation);
        return new Quaternionf(now[parent].rotation).mul(referenceLocal);
    }

    /**
     * Puts bone {@code i} of a pose where its parent now has it, turned about its joint's x by {@code degrees} from
     * the reference; NaN for a bone with no joint of its own, which keeps its reference rotation relative to its
     * parent.
     */
    private static void place(Skeleton s, Trs[] pose, int i, float degrees) {
        int parent = s.parents[i];
        Quaternionf referenceLocal =
                new Quaternionf(s.reference[parent].rotation).conjugate().mul(s.reference[i].rotation);
        Quaternionf frame = new Quaternionf(pose[parent].rotation).mul(referenceLocal);
        if (Float.isNaN(degrees)) {
            pose[i].rotation.set(frame);
        } else {
            frame.rotateX((float) Math.toRadians(degrees), pose[i].rotation);
        }
        Vector3f offset = new Vector3f(s.reference[i].translation).sub(s.reference[parent].translation);
        new Quaternionf(s.reference[parent].rotation).conjugate().transform(offset);
        pose[parent].rotation.transform(offset, pose[i].translation).add(pose[parent].translation);
    }

    private static PbikSolverSettings pinned() {
        PbikSolverSettings settings = new PbikSolverSettings();
        settings.rootBehavior = PbikRootBehavior.PIN_TO_INPUT;
        return settings;
    }

    private static void hinge(PbikBoneSettings bone, float min, float max) {
        bone.x = PbikLimitType.LIMITED;
        bone.minX = min;
        bone.maxX = max;
        bone.y = PbikLimitType.LOCKED;
        bone.z = PbikLimitType.LOCKED;
    }

    private static void goal(PbikSolver solver, int effector, Vector3f at, Quaternionf turn) {
        solver.setEffectorGoal(effector, at, turn, new PbikEffectorSettings());
    }

    private static Vector3f anywhere(Random random, float size, float below) {
        return new Vector3f(
                random.nextFloat() * size - size / 2f,
                random.nextFloat() * size - size / 2f - below,
                random.nextFloat() * size - size / 2f);
    }

    // ----------------------------------------------------------------------------------------------- limits

    @Test
    void aLimitedKneeStaysInItsRangeWhereverTheGoalIsWrongSideIncluded() {
        Skeleton s = leg();
        PbikSolver solver = s.solver(0, 3);
        hinge(solver.boneSettings(2), 0f, 150f);
        PbikSolverSettings settings = pinned();
        Random random = new Random(70);
        double least = Double.MAX_VALUE;
        double most = -Double.MAX_VALUE;
        for (int target = 0; target < 200; target++) {
            Vector3f at = anywhere(random, 5f, 1f);
            s.input(solver, s.reference);
            goal(solver, 0, at, s.reference[3].rotation);
            solver.solve(settings);
            Trs[] now = pose(solver, 4);
            double angle = angleAboutX(s, now, 1, 2);
            least = Math.min(least, angle);
            most = Math.max(most, angle);
            assertTrue(angle >= -1e-3 && angle <= 150.0 + 1e-3, "target " + at + ": the knee at " + angle);
            assertEquals(1.0, hingeAlignment(s, now, 1, 2), 1e-5, "target " + at + ": the knee turned off its hinge");
            // the hip is where the pose has it: the root is pinned and the thigh hangs from it
            assertTrue(now[1].translation.distance(s.reference[1].translation) < 1e-4, "target " + at);
        }
        // and the targets did drive the knee across its range and against both ends
        assertTrue(least < 1e-3, "least " + least);
        assertTrue(most > 100.0, "most " + most);
    }

    @Test
    void aKneeBentPastItsLimitByThePoseComingInIsBentBack() {
        // the reference pose is what the limit is measured from: a pose that bends the knee to 60 against a limit
        // of 30 has it bent back, though the goal asks for nothing but where the leg already is
        Skeleton s = leg();
        PbikSolver solver = s.solver(0, 3);
        hinge(solver.boneSettings(2), 0f, 30f);
        Trs[] bent = s.copy();
        place(s, bent, 2, 60f);
        place(s, bent, 3, Float.NaN);
        assertEquals(60.0, angleAboutX(s, bent, 1, 2), 1e-3, "the pose coming in");

        s.input(solver, bent);
        goal(solver, 0, bent[3].translation, bent[3].rotation);
        solver.solve(pinned());
        double angle = angleAboutX(s, pose(solver, 4), 1, 2);
        assertTrue(angle <= 30.0 + 1e-3 && angle > 20.0, "the knee at " + angle);
    }

    @Test
    void aThreeBoneLegNeverFoldsTheWrongWayAndReachesWhatItCan() {
        Skeleton s = longLeg();
        PbikSolver solver = s.solver(0, 4);
        // straight is 15 degrees back from the reference pose
        hinge(solver.boneSettings(2), -15f, 135f);
        hinge(solver.boneSettings(3), -15f, 105f);
        solver.boneSettings(2).usePreferredAngles = true;
        solver.boneSettings(2).preferredX = 40f;
        solver.boneSettings(3).usePreferredAngles = true;
        solver.boneSettings(3).preferredX = 40f;
        PbikSolverSettings settings = pinned();
        settings.iterations = 40;
        Random random = new Random(71);
        double worst = 0.0;
        for (int target = 0; target < 400; target++) {
            boolean reachable = target % 2 == 0;
            Vector3f at;
            if (reachable) {
                // where the leg's end is with a turned hip, and a knee and an ankle each somewhere in its range
                Trs[] fk = s.copy();
                Vector3f axis = new Vector3f(
                                random.nextFloat() - 0.5f, random.nextFloat() - 0.5f, random.nextFloat() - 0.5f)
                        .normalize();
                new Quaternionf()
                        .rotationAxis((float) Math.toRadians(random.nextFloat() * 70f), axis)
                        .mul(s.reference[1].rotation, fk[1].rotation);
                place(s, fk, 2, -10f + random.nextFloat() * 130f);
                place(s, fk, 3, -10f + random.nextFloat() * 105f);
                place(s, fk, 4, Float.NaN);
                at = new Vector3f(fk[4].translation);
            } else {
                at = anywhere(random, 6f, 1f);
            }
            s.input(solver, s.reference);
            goal(solver, 0, at, s.reference[4].rotation);
            solver.solve(settings);
            Trs[] now = pose(solver, 5);
            double knee = angleAboutX(s, now, 1, 2);
            double ankle = angleAboutX(s, now, 2, 3);
            assertTrue(knee >= -15.0 - 1e-3 && knee <= 135.0 + 1e-3, "target " + target + ": the knee at " + knee);
            assertTrue(ankle >= -15.0 - 1e-3 && ankle <= 105.0 + 1e-3, "target " + target + ": the ankle at " + ankle);
            assertEquals(1.0, hingeAlignment(s, now, 1, 2), 1e-5, "target " + target);
            assertEquals(1.0, hingeAlignment(s, now, 2, 3), 1e-5, "target " + target);
            if (reachable) {
                worst = Math.max(worst, now[4].translation.distance(at));
            }
        }
        // a third of a model pixel: the solve is iterative, and near both limits at once it is not quite there
        assertTrue(worst < 0.02, "a target the leg can reach missed by " + worst);
    }

    @Test
    void threeLockedAxesKeepTheReferenceLocalRotationAndAHingeTurnsOnlyAboutItsAxis() {
        Skeleton s = leg();
        PbikSolver solver = s.solver(0, 3);
        PbikBoneSettings knee = solver.boneSettings(2);
        knee.x = PbikLimitType.LOCKED;
        knee.y = PbikLimitType.LOCKED;
        knee.z = PbikLimitType.LOCKED;
        Quaternionf referenceLocal =
                new Quaternionf(s.reference[1].rotation).conjugate().mul(s.reference[2].rotation);
        // a pose coming in with the knee bent: locked, it goes back to the reference pose's
        Trs[] bent = s.copy();
        place(s, bent, 2, 50f);
        place(s, bent, 3, Float.NaN);
        Random random = new Random(72);
        for (int target = 0; target < 50; target++) {
            Vector3f at = anywhere(random, 3f, 1f);
            s.input(solver, target % 2 == 0 ? s.reference : bent);
            goal(solver, 0, at, s.reference[3].rotation);
            solver.solve(pinned());
            Trs[] now = pose(solver, 4);
            Quaternionf local = new Quaternionf(now[1].rotation).conjugate().mul(now[2].rotation);
            float sign = local.dot(referenceLocal) < 0f ? -1f : 1f;
            assertEquals(referenceLocal.x, local.x * sign, 1e-4, "target " + at);
            assertEquals(referenceLocal.y, local.y * sign, 1e-4, "target " + at);
            assertEquals(referenceLocal.z, local.z * sign, 1e-4, "target " + at);
            assertEquals(referenceLocal.w, local.w * sign, 1e-4, "target " + at);
        }

        // free about x, locked about the other two: it bends, and only about x
        knee.x = PbikLimitType.FREE;
        double most = 0.0;
        for (int target = 0; target < 50; target++) {
            Vector3f at = anywhere(random, 3f, 1f);
            s.input(solver, s.reference);
            goal(solver, 0, at, s.reference[3].rotation);
            solver.solve(pinned());
            Trs[] now = pose(solver, 4);
            assertEquals(1.0, hingeAlignment(s, now, 1, 2), 1e-5, "target " + at);
            most = Math.max(most, Math.abs(angleAboutX(s, now, 1, 2)));
        }
        assertTrue(most > 45.0, "the hinge bent at most " + most);
    }

    @Test
    void aSingleLockedAxisAndANarrowRangeAreHeld() {
        Skeleton s = leg();
        PbikSolver solver = s.solver(0, 3);
        PbikBoneSettings knee = solver.boneSettings(2);
        // only x locked: the knee may twist and swing about y and z, never about x
        knee.x = PbikLimitType.LOCKED;
        Random random = new Random(73);
        for (int target = 0; target < 50; target++) {
            Vector3f at = anywhere(random, 3f, 1f);
            s.input(solver, s.reference);
            goal(solver, 0, at, s.reference[3].rotation);
            solver.solve(pinned());
            assertEquals(0.0, solverAngles(solver).x, 1e-3, "target " + at);
        }
        // a range of one degree about x, the other two free
        knee.x = PbikLimitType.LIMITED;
        knee.minX = 20f;
        knee.maxX = 21f;
        double mostY = 0.0;
        for (int target = 0; target < 50; target++) {
            Vector3f at = anywhere(random, 3f, 1f);
            s.input(solver, s.reference);
            goal(solver, 0, at, s.reference[3].rotation);
            solver.solve(pinned());
            Vector3d angles = solverAngles(solver);
            assertTrue(angles.x >= 20.0 - 1e-3 && angles.x <= 21.0 + 1e-3, "target " + at + ": " + angles.x);
            mostY = Math.max(mostY, Math.abs(angles.y));
        }
        assertTrue(mostY > 5.0, "the free axes turned " + mostY);
    }

    /** The knee's angles as the solver measures them: with y and z free, the dot products above do not apply. */
    private static Vector3d solverAngles(PbikSolver solver) {
        for (int j = 0; j < solver.jointCount(); j++) {
            if (solver.jointBone(j) == 2) {
                return solver.jointAngles(j, new Vector3d());
            }
        }
        throw new AssertionError("no knee");
    }

    // ------------------------------------------------------------------------------------- preferred angles

    @Test
    void preferredAnglesPickWhichWayASquashedStraightLegBends() {
        Skeleton straight = new Skeleton(
                new int[] {-1, 0, 1, 2},
                new Vector3f[] {
                    new Vector3f(), new Vector3f(0f, -0.2f, 0f), new Vector3f(0f, -1f, 0f), new Vector3f(0f, -1f, 0f)
                },
                new Quaternionf[] {new Quaternionf(), euler(0f, 30f, 0f), new Quaternionf(), new Quaternionf()});
        for (float preferred : new float[] {40f, -40f}) {
            PbikSolver solver = straight.solver(0, 3);
            PbikBoneSettings knee = solver.boneSettings(2);
            knee.usePreferredAngles = true;
            knee.preferredX = preferred;
            straight.input(solver, straight.reference);
            // the end brought straight up towards the hip, to just over half the leg's length from it
            Vector3f hip = straight.reference[1].translation;
            goal(solver, 0, new Vector3f(hip).add(0f, -1.1f, 0f), straight.reference[3].rotation);
            solver.solve(pinned());
            double angle = angleAboutX(straight, pose(solver, 4), 1, 2);
            assertEquals(Math.signum(preferred), Math.signum(angle), "preferred " + preferred + ", bent " + angle);
            assertTrue(Math.abs(angle) > 30.0, "preferred " + preferred + ", bent " + angle);
        }
    }

    // ----------------------------------------------------------------------------------------- the root

    /** A root with two legs, left (bones 1 to 3) and right (4 to 6), each foot a goal. */
    private static Skeleton twoLegs() {
        return new Skeleton(
                new int[] {-1, 0, 1, 2, 0, 4, 5},
                new Vector3f[] {
                    new Vector3f(0f, 2f, 0f),
                    new Vector3f(0.2f, -0.1f, 0f),
                    new Vector3f(0f, -0.9f, 0.05f),
                    new Vector3f(0f, -0.9f, -0.05f),
                    new Vector3f(-0.2f, -0.1f, 0f),
                    new Vector3f(0f, -0.9f, 0.05f),
                    new Vector3f(0f, -0.9f, -0.05f)
                },
                new Quaternionf[] {
                    euler(0f, 20f, 0f),
                    new Quaternionf(),
                    new Quaternionf(),
                    new Quaternionf(),
                    new Quaternionf(),
                    new Quaternionf(),
                    new Quaternionf()
                });
    }

    @Test
    void pinnedTheRootStaysWhereThePoseHasIt() {
        Skeleton s = leg();
        PbikSolver solver = s.solver(0, 3);
        s.input(solver, s.reference);
        goal(solver, 0, new Vector3f(3f, 1f, -2f), s.reference[3].rotation);
        solver.solve(pinned());
        Trs root = solver.boneGlobalTransform(0, new Trs());
        assertEquals(s.reference[0].translation, root.translation);
        assertEquals(s.reference[0].rotation, root.rotation);
    }

    @Test
    void prePullMovesTheRootByTheGoalsAverageAndFreeLetsTheSolveMoveIt() {
        Skeleton s = twoLegs();
        PbikSolver solver = s.solver(0, 3, 6);
        PbikSolverSettings settings = new PbikSolverSettings();
        // no iterations: what the pre-pull did, and the chains pulled after their goals, which leaves the root alone
        settings.iterations = 0;
        s.input(solver, s.reference);
        Vector3f left = new Vector3f(s.reference[3].translation).add(0.4f, 0.2f, 0f);
        Vector3f right = new Vector3f(s.reference[6].translation).add(0f, -0.2f, 0.6f);
        goal(solver, 0, left, s.reference[3].rotation);
        goal(solver, 1, right, s.reference[6].rotation);
        solver.solve(settings);
        Vector3f moved = solver.boneGlobalTransform(0, new Trs()).translation.sub(s.reference[0].translation);
        assertTrue(moved.distance(0.2f, 0f, 0.3f) < 1e-5f, "the root moved by " + moved);

        // both feet moved alike: everything goes with them, and nothing is left for the joints to do
        settings.iterations = 20;
        s.input(solver, s.reference);
        Vector3f by = new Vector3f(0.3f, -0.1f, 0.25f);
        goal(solver, 0, new Vector3f(s.reference[3].translation).add(by), s.reference[3].rotation);
        goal(solver, 1, new Vector3f(s.reference[6].translation).add(by), s.reference[6].rotation);
        solver.solve(settings);
        for (int i = 0; i < 7; i++) {
            Vector3f at = solver.boneGlobalTransform(i, new Trs()).translation;
            assertTrue(
                    at.distance(new Vector3f(s.reference[i].translation).add(by)) < 1e-4f, "bone " + i + " at " + at);
        }

        // a goal too far for the leg: free, the solve moves the root after it
        Skeleton one = leg();
        PbikSolverSettings free = new PbikSolverSettings();
        free.rootBehavior = PbikRootBehavior.FREE;
        PbikSolver loose = one.solver(0, 3);
        one.input(loose, one.reference);
        goal(loose, 0, new Vector3f(4f, -1f, 0f), one.reference[3].rotation);
        loose.solve(free);
        Vector3f rootMoved = loose.boneGlobalTransform(0, new Trs()).translation.sub(one.reference[0].translation);
        assertTrue(rootMoved.length() > 0.3f, "free, the root moved by " + rootMoved);
        assertTrue(rootMoved.x > 0f, "towards the goal: " + rootMoved);
    }

    // ------------------------------------------------------------------------------------------ stiffness

    @Test
    void aBoneAsStiffAsCanBeIsNotTurned() {
        Skeleton s = leg();
        PbikSolver solver = s.solver(0, 3);
        solver.boneSettings(1).rotationStiffness = 1f;
        s.input(solver, s.reference);
        goal(solver, 0, new Vector3f(0.8f, -1.2f, 0.6f), s.reference[3].rotation);
        solver.solve(pinned());
        Trs[] now = pose(solver, 4);
        assertTrue(now[1].rotation.equals(s.reference[1].rotation, 1e-6f), "the thigh turned to " + now[1].rotation);
        assertTrue(now[1].translation.distance(s.reference[1].translation) < 1e-4f);
        // and the knee did the bending
        float knee = new Quaternionf(now[2].rotation)
                .conjugate()
                .mul(s.reference[2].rotation)
                .angle();
        assertTrue(Math.toDegrees(knee) > 10.0, "the knee turned " + Math.toDegrees(knee));
    }

    /**
     * Position stiffness holds where a body is, the middle of its bone and the solved bone under it (here the root's
     * and the thigh's); the body may still turn about that middle, which moves the bone itself.
     */
    @Test
    void aBoneThatResistsBeingMovedMovesLessOrNotAtAll() {
        float[] stiffness = {0f, 0.5f, 1f};
        float[] moved = new float[stiffness.length];
        for (int i = 0; i < stiffness.length; i++) {
            Skeleton s = leg();
            PbikSolver solver = s.solver(0, 3);
            solver.boneSettings(0).positionStiffness = stiffness[i];
            PbikSolverSettings free = new PbikSolverSettings();
            free.rootBehavior = PbikRootBehavior.FREE;
            s.input(solver, s.reference);
            goal(solver, 0, new Vector3f(4f, -1f, 0f), s.reference[3].rotation);
            solver.solve(free);
            Vector3f middle = solver.boneGlobalTransform(0, new Trs())
                    .translation
                    .add(solver.boneGlobalTransform(1, new Trs()).translation)
                    .mul(0.5f);
            Vector3f was = new Vector3f(s.reference[0].translation)
                    .add(s.reference[1].translation)
                    .mul(0.5f);
            moved[i] = middle.distance(was);
        }
        assertTrue(moved[0] > 0.3f, "free to move, the root went after the goal: " + moved[0]);
        assertTrue(moved[1] > 1e-3f && moved[1] < moved[0], "half as stiff, it went less far: " + moved[1]);
        assertEquals(0f, moved[2], 1e-6f, "as stiff as can be, it stayed");
    }

    // ------------------------------------------------------------------------------------------- the goals

    /** The rotation between two, in degrees. */
    private static double degreesBetween(Quaternionf a, Quaternionf b) {
        return Math.toDegrees(new Quaternionf(a).conjugate().mul(b).normalize().angle()) % 360.0;
    }

    private static double shortDegrees(Quaternionf a, Quaternionf b) {
        double degrees = degreesBetween(a, b);
        return degrees > 180.0 ? 360.0 - degrees : degrees;
    }

    /**
     * Pinned part way, a goal's bone is turned that far from where its parent carries it to the goal's rotation: from
     * the parent as solved, not from the bone as it came in.
     */
    @Test
    void aRotationPinnedPartWayIsThatFarFromWhereTheParentCarriesItToTheGoal() {
        Skeleton s = leg();
        Quaternionf referenceLocal =
                new Quaternionf(s.reference[2].rotation).conjugate().mul(s.reference[3].rotation);
        Quaternionf turn = new Quaternionf(s.reference[3].rotation)
                .mul(new Quaternionf()
                        .rotationAxis((float) Math.toRadians(60.0), new Vector3f(1f, 1f, 0f).normalize()));
        // brought most of the way up to the hip: the knee bends, and the shin with it
        Vector3f at = new Vector3f(s.reference[3].translation).lerp(s.reference[1].translation, 0.6f);
        for (float pinned : new float[] {0f, 0.25f, 1f}) {
            PbikSolver solver = s.solver(0, 3);
            PbikEffectorSettings settings = new PbikEffectorSettings();
            settings.pinRotation = pinned;
            s.input(solver, s.reference);
            solver.setEffectorGoal(0, at, turn, settings);
            solver.solve(pinned());
            Trs[] now = pose(solver, 4);
            assertTrue(shortDegrees(now[2].rotation, s.reference[2].rotation) > 10.0, "the shin turned");
            Quaternionf carried = new Quaternionf(now[2].rotation).mul(referenceLocal);
            double whole = shortDegrees(carried, turn);
            double part = shortDegrees(carried, now[3].rotation);
            double rest = shortDegrees(now[3].rotation, turn);
            assertTrue(whole > 30.0, "far enough to tell: " + whole);
            if (pinned == 0f) {
                assertEquals(0.0, part, 1e-3, "not pinned: where its parent carries it");
            } else if (pinned == 1f) {
                assertEquals(0.0, rest, 1e-3, "pinned: the goal's");
            } else {
                assertTrue(part / whole > 0.2 && part / whole < 0.3, "a quarter of the way: " + part + " of " + whole);
                assertEquals(whole, part + rest, 1e-2, "on the way from one to the other");
            }
        }
    }

    /**
     * A goal of no strength pulls nothing; of half, it turns its chain half as far towards it before the solve as one
     * of full strength (no iterations, so the chain's pull is all that moves).
     */
    @Test
    void aGoalOfNoStrengthPullsNothingAndOfHalfTurnsItsChainHalfAsFar() {
        Skeleton s = leg();
        PbikSolver solver = s.solver(0, 3);
        PbikEffectorSettings none = new PbikEffectorSettings();
        none.strengthAlpha = 0f;
        s.input(solver, s.reference);
        solver.setEffectorGoal(0, new Vector3f(0.8f, -1.2f, 0.6f), s.reference[3].rotation, none);
        solver.solve(pinned());
        Trs[] still = pose(solver, 4);
        for (int i = 0; i < 4; i++) {
            assertTrue(still[i].translation.distance(s.reference[i].translation) < 1e-5f, "bone " + i);
            assertTrue(still[i].rotation.equals(s.reference[i].rotation, 1e-5f), "bone " + i);
        }

        // the goal as far from the hip as the end is, turned about the hip: the chain only turns
        Vector3f hip = s.reference[1].translation;
        Vector3f from = new Vector3f(s.reference[3].translation).sub(hip);
        Vector3f to = new Quaternionf()
                .rotationAxis((float) Math.toRadians(50.0), new Vector3f(0.3f, 0.2f, 1f).normalize())
                .transform(new Vector3f(from));
        Vector3f at = new Vector3f(hip).add(to);
        double whole = Math.toDegrees(from.angle(to));
        PbikSolverSettings preOnly = pinned();
        preOnly.iterations = 0;
        double[] turned = new double[2];
        float[] strengths = {1f, 0.5f};
        for (int i = 0; i < strengths.length; i++) {
            PbikEffectorSettings settings = new PbikEffectorSettings();
            settings.strengthAlpha = strengths[i];
            s.input(solver, s.reference);
            solver.setEffectorGoal(0, at, s.reference[3].rotation, settings);
            solver.solve(preOnly);
            Vector3f end = solver.boneGlobalTransform(3, new Trs()).translation.sub(hip);
            turned[i] = Math.toDegrees(end.angle(from));
        }
        assertTrue(whole > 30.0, "far enough to tell: " + whole);
        assertEquals(whole, turned[0], 0.05, "full strength: onto the goal");
        assertEquals(whole / 2.0, turned[1], 0.05, "half: half way round");
    }

    @Test
    void stretchingReachesPastTheLegsLengthAndOtherwiseEachBoneKeepsItsOwn() {
        Skeleton s = leg();
        Vector3f far = new Vector3f(1f, -1f, 0.3f).normalize().mul(3.5f);
        float[] reached = new float[2];
        for (int stretch = 0; stretch < 2; stretch++) {
            PbikSolver solver = s.solver(0, 3);
            PbikSolverSettings settings = pinned();
            settings.allowStretch = stretch == 1;
            settings.iterations = 30;
            s.input(solver, s.reference);
            goal(solver, 0, far, s.reference[3].rotation);
            solver.solve(settings);
            Trs[] now = pose(solver, 4);
            reached[stretch] = now[3].translation.length();
            float thigh = now[2].translation.distance(now[1].translation);
            float shin = now[3].translation.distance(now[2].translation);
            if (stretch == 0) {
                assertEquals(1f, thigh, 1e-3f, "the thigh as long as it is");
                assertEquals(1f, shin, 1e-3f, "the shin as long as it is");
            } else {
                assertTrue(thigh > 1.02f || shin > 1.02f, "stretched: " + thigh + ", " + shin);
            }
        }
        assertTrue(reached[0] <= 2.2f + 1e-3f, "not stretching, no further than the bones reach: " + reached[0]);
        assertTrue(reached[1] > 2.2f + 0.05f, "stretching, further: " + reached[1]);
    }

    /**
     * A goal on the root bone, free to move, puts the root there turned as the goal is: its body is the root's own,
     * and the bones under it, none of them solved, are carried along as they hang.
     */
    @Test
    void aGoalOnTheRootPutsTheRootThereAndCarriesTheRest() {
        Skeleton s = leg();
        PbikSolver solver = s.solver(0, 0);
        Quaternionf turned = new Quaternionf().rotationY((float) Math.toRadians(20.0));
        Vector3f rootAt = new Vector3f(s.reference[0].translation).add(0.3f, 0.1f, -0.2f);
        PbikSolverSettings free = new PbikSolverSettings();
        free.rootBehavior = PbikRootBehavior.FREE;
        s.input(solver, s.reference);
        goal(solver, 0, rootAt, turned);
        solver.solve(free);
        Trs root = solver.boneGlobalTransform(0, new Trs());
        assertTrue(root.translation.distance(rootAt) < 1e-5f, "the root at " + root.translation);
        assertTrue(root.rotation.equals(turned, 1e-5f), "turned as its goal: " + root.rotation);
        Vector3f endAt = turned.transform(new Vector3f(s.reference[3].translation).sub(s.reference[0].translation))
                .add(rootAt);
        Vector3f end = solver.boneGlobalTransform(3, new Trs()).translation;
        assertTrue(end.distance(endAt) < 1e-5f, "the end carried along to " + end);
    }

    /**
     * Sub-iterations solve the goal's chain alone, as deep as its chain depth says: every body outside it held still,
     * a joint limit of a body held still left alone too (here a knee coming in bent past its limit).
     */
    @Test
    void subIterationsMoveOnlyTheGoalsChainAndNoLimitOutsideIt() {
        Skeleton s = longLeg();
        Trs[] bent = s.copy();
        place(s, bent, 2, 150f);
        place(s, bent, 3, Float.NaN);
        place(s, bent, 4, Float.NaN);
        Vector3f at = new Vector3f(bent[4].translation).add(0.2f, 0.1f, 0f);
        PbikSolverSettings chainsOnly = pinned();
        chainsOnly.iterations = 0;
        chainsOnly.subIterations = 10;
        for (int depth = 1; depth <= 2; depth++) {
            PbikSolver solver = s.solver(0, 4);
            hinge(solver.boneSettings(2), -15f, 135f);
            PbikEffectorSettings settings = new PbikEffectorSettings();
            settings.chainDepth = depth;
            settings.pullChainAlpha = 0f;
            s.input(solver, bent);
            solver.setEffectorGoal(0, at, bent[4].rotation, settings);
            solver.solve(chainsOnly);
            Trs[] now = pose(solver, 5);
            assertTrue(now[1].translation.distance(bent[1].translation) < 1e-6f, "depth " + depth + ": the thigh held");
            assertTrue(now[1].rotation.equals(bent[1].rotation, 1e-6f), "depth " + depth + ": the thigh held");
            assertTrue(shortDegrees(now[3].rotation, bent[3].rotation) > 1.0, "depth " + depth + ": the foot turned");
            double knee = angleAboutX(s, now, 1, 2);
            if (depth == 1) {
                assertTrue(now[4].translation.distance(at) < bent[4].translation.distance(at), "towards the goal");
                assertTrue(now[2].rotation.equals(bent[2].rotation, 1e-6f), "depth 1: the shin held");
                assertEquals(150.0, knee, 1e-3, "and its limit not put on it");
            } else {
                assertTrue(knee <= 135.0 + 1e-3, "depth 2: the shin solved, within its limit: " + knee);
            }
        }
    }

    /**
     * A goal whose chain ends at the body that carries another goal (the first bone under the root has one, its child
     * the other) measures how squashed it is to that goal: brought to half as far from it, the bones above bend by
     * their preferred angles that much (the circular ease of a half squash, 0.866). No iterations, so the head start
     * is all that moves.
     */
    @Test
    void aChainEndingAtAnotherGoalsBodyIsSquashedTowardsThatGoal() {
        Skeleton s = new Skeleton(
                new int[] {-1, 0, 1},
                new Vector3f[] {new Vector3f(), new Vector3f(0f, -1f, 0f), new Vector3f(0f, -1f, 0f)},
                new Quaternionf[] {new Quaternionf(), new Quaternionf(), new Quaternionf()});
        PbikSolver solver = s.solver(0, 1, 2);
        PbikBoneSettings root = solver.boneSettings(0);
        root.usePreferredAngles = true;
        root.preferredX = 40f;
        PbikSolverSettings preOnly = pinned();
        preOnly.iterations = 0;
        for (float to : new float[] {1f, 0.5f}) {
            s.input(solver, s.reference);
            goal(solver, 0, s.reference[1].translation, s.reference[1].rotation);
            goal(solver, 1, new Vector3f(s.reference[1].translation).add(0f, -to, 0f), s.reference[2].rotation);
            solver.solve(preOnly);
            Quaternionf rootTurn = solver.boneGlobalTransform(0, new Trs()).rotation;
            double expected = to == 1f ? 0.0 : 40.0 * Math.sqrt(0.75);
            assertEquals(expected, shortDegrees(new Quaternionf(), rootTurn), 1e-2, "brought to " + to);
            Vector3f axis = new Vector3f(rootTurn.x, rootTurn.y, rootTurn.z);
            if (to != 1f) {
                assertTrue(Math.abs(axis.normalize().x) > 0.9999f, "about x: " + axis);
            }
        }
    }

    /**
     * Before the solve, a goal's chain is turned and stretched towards it from where its chain starts, which moves with
     * the goal its root body carries: here the goal's own (on the bone under that body), so the start is the chain's
     * root bone moved by the goal's own offset, as Unreal has it (PBIKSolver.cpp:455-461). Worked by hand: on a
     * straight chain root, a, b, c a block apart, with goals on a and on c, c's goal half a block out and half up from
     * c: the start at (0.5, -1.5), the chain turned 18.43 degrees about z and shortened 0.58 blocks, which leaves c on
     * its goal and b at (0.1838, -1.5513). No iterations, so that head start is all that moves.
     */
    @Test
    void aChainsPullStartsWhereItsRootBodysGoalMovedIt() {
        Skeleton s = new Skeleton(
                new int[] {-1, 0, 1, 2},
                new Vector3f[] {
                    new Vector3f(), new Vector3f(0f, -1f, 0f), new Vector3f(0f, -1f, 0f), new Vector3f(0f, -1f, 0f)
                },
                new Quaternionf[] {new Quaternionf(), new Quaternionf(), new Quaternionf(), new Quaternionf()});
        PbikSolver solver = s.solver(0, 1, 3);
        PbikSolverSettings preOnly = pinned();
        preOnly.iterations = 0;
        s.input(solver, s.reference);
        goal(solver, 0, s.reference[1].translation, s.reference[1].rotation);
        Vector3f at = new Vector3f(0.5f, -2.5f, 0f);
        goal(solver, 1, at, s.reference[3].rotation);
        solver.solve(preOnly);
        Vector3f b = solver.boneGlobalTransform(2, new Trs()).translation;
        Vector3f c = solver.boneGlobalTransform(3, new Trs()).translation;
        assertTrue(c.distance(at) < 1e-4f, "c on its goal: " + c);
        assertTrue(b.distance(0.1838f, -1.5513f, 0f) < 1e-3f, "b at " + b);
        assertTrue(solver.boneGlobalTransform(1, new Trs()).translation.distance(s.reference[1].translation) < 1e-6f);
    }

    // ---------------------------------------------------------------------------------------- setting up

    @Test
    void aSkeletonItCannotSolveIsRefused() {
        PbikSolver noGoal = new PbikSolver();
        noGoal.addBone(-1, new Vector3f(), new Quaternionf(), true);
        assertFalse(noGoal.initialize());

        PbikSolver twoRoots = new PbikSolver();
        twoRoots.addBone(-1, new Vector3f(), new Quaternionf(), true);
        twoRoots.addBone(0, new Vector3f(0f, 1f, 0f), new Quaternionf(), true);
        twoRoots.addEffector(1);
        assertFalse(twoRoots.initialize());

        PbikSolver childFirst = new PbikSolver();
        childFirst.addBone(1, new Vector3f(0f, 1f, 0f), new Quaternionf(), false);
        childFirst.addBone(-1, new Vector3f(), new Quaternionf(), true);
        childFirst.addEffector(0);
        assertFalse(childFirst.initialize());

        // a goal beside the root, not under it
        PbikSolver beside = new PbikSolver();
        beside.addBone(-1, new Vector3f(), new Quaternionf(), false);
        beside.addBone(0, new Vector3f(0f, 1f, 0f), new Quaternionf(), true);
        beside.addBone(0, new Vector3f(1f, 0f, 0f), new Quaternionf(), false);
        beside.addEffector(2);
        assertFalse(beside.initialize());
        assertFalse(beside.isReadyToSimulate());
        assertNull(beside.boneSettings(1));
        assertEquals(-1, beside.addEffector(7));
    }

    @Test
    void aSolveAllocatesNothing() {
        var threads = ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(threads instanceof com.sun.management.ThreadMXBean);
        var bean = (com.sun.management.ThreadMXBean) threads;
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        Skeleton s = longLeg();
        PbikSolver solver = s.solver(0, 4);
        hinge(solver.boneSettings(2), -15f, 135f);
        hinge(solver.boneSettings(3), -15f, 105f);
        solver.boneSettings(2).usePreferredAngles = true;
        solver.boneSettings(2).preferredX = 40f;
        solver.boneSettings(1).x = PbikLimitType.LOCKED;
        solver.boneSettings(1).y = PbikLimitType.LOCKED;
        solver.boneSettings(1).z = PbikLimitType.LOCKED;
        PbikSolverSettings settings = new PbikSolverSettings();
        settings.subIterations = 4;
        settings.prePullRotationAlpha = 0.5f;
        PbikEffectorSettings goal = new PbikEffectorSettings();
        goal.chainDepth = 2;
        goal.pinRotation = 0.5f;
        Vector3f at = new Vector3f();
        Trs out = new Trs();
        for (int frame = 0; frame < 2000; frame++) {
            solveOnce(s, solver, settings, goal, at, out, frame);
        }
        long id = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(id);
        for (int frame = 0; frame < 2000; frame++) {
            solveOnce(s, solver, settings, goal, at, out, frame);
        }
        long allocated = bean.getThreadAllocatedBytes(id) - before;
        assertTrue(allocated < 8192, "allocated " + allocated + " bytes over 2000 solves");
    }

    private static void solveOnce(
            Skeleton s,
            PbikSolver solver,
            PbikSolverSettings settings,
            PbikEffectorSettings goal,
            Vector3f at,
            Trs out,
            int frame) {
        s.input(solver, s.reference);
        float t = frame * 0.01f;
        at.set((float) Math.sin(t), -1.5f + 0.5f * (float) Math.cos(t * 1.3f), 0.3f * (float) Math.sin(t * 0.7f));
        solver.setEffectorGoal(0, at, s.reference[4].rotation, goal);
        solver.solve(settings);
        for (int i = 0; i < 5; i++) {
            solver.boneGlobalTransform(i, out);
        }
    }
}
