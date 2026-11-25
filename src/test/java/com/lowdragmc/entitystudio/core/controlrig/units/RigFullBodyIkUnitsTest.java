package com.lowdragmc.entitystudio.core.controlrig.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigDrawInterface;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.ik.pbik.PbikLimitType;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigAxis;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigValueText;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import com.lowdragmc.entitystudio.core.rigvm.units.RigTransformUnits;
import com.lowdragmc.entitystudio.runtime.asset.ControlRigCodec;
import java.lang.management.ManagementFactory;
import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * The Full Body IK node in a rig, on a leg hanging from a root: {@code root} two blocks up, {@code thigh} under it,
 * {@code twist} part way down the thigh, {@code shin} (the knee, bent 15 degrees as made), {@code end} at the foot
 * with {@code toe} hanging off it, and {@code tail} hanging off the root beside the leg.
 */
class RigFullBodyIkUnitsTest {

    private static final RigElementKey ROOT = RigElementKey.bone("root");
    private static final RigElementKey END = RigElementKey.bone("end");
    private static final String KNEE_TEXT = "bone=Bone(shin); x=LIMITED; minX=-15; maxX=135; y=LOCKED; z=LOCKED";
    /** The knee's setting as the one element of an array: its own separators escaped. */
    private static final String KNEES = "[" + RigValueText.escape(KNEE_TEXT) + "]";

    private static Trs at(float x, float y, float z, float turnX, float turnY) {
        Trs t = new Trs();
        t.translation.set(x, y, z);
        t.rotation.rotationXYZ((float) Math.toRadians(turnX), (float) Math.toRadians(turnY), 0f);
        return t;
    }

    private static ControlRigDefinition.Builder leg() {
        return ControlRigDefinition.builder()
                .hierarchy(h -> {
                    var root = h.addBone("root", null, at(0f, 2f, 0f, 0f, 0f));
                    var thigh = h.addBone("thigh", root, at(0.1f, -0.1f, 0f, 0f, 20f));
                    var twist = h.addBone("twist", thigh, at(0f, -0.4f, 0f, 0f, 30f));
                    var shin = h.addBone("shin", twist, at(0f, -0.5f, 0f, 15f, 0f));
                    var end = h.addBone("end", shin, at(0f, -0.9f, 0f, 0f, 0f));
                    h.addBone("toe", end, at(0f, -0.05f, 0.2f, 0f, 0f));
                    h.addBone("tail", root, at(0f, 0f, -0.5f, 0f, 0f));
                })
                .variables(v -> v.input("Target", RigType.VECTOR3, new Vector3f(0.3f, 0.6f, 0.4f)));
    }

    /** A rig that each frame starts from its initial pose and reaches the foot for a goal, in Java. */
    private static final class Reach implements RigLogic {
        final RigFullBodyIkUnits.Work work = new RigFullBodyIkUnits.Work();
        final RigArray effectors = new RigArray(FullBodyIkEffector.TYPE);
        final RigArray boneSettings =
                RigType.arrayOf(FullBodyIkBoneSetting.TYPE).parse(KNEES);
        final RigArray excluded = new RigArray(RigElementKey.TYPE);
        final FullBodyIkSettings settings = new FullBodyIkSettings().rootBehavior(FullBodyIkRootBehavior.PIN_TO_INPUT);
        RigElementKey root = ROOT;
        boolean draw;
        /** How far the pose coming in turns the twist about its own length from its initial pose, in degrees. */
        float twistTurn;

        Reach() {
            effectors.add(new FullBodyIkEffector().bone(END));
        }

        FullBodyIkEffector goal() {
            return effectors.get(0);
        }

        @Override
        public void forwardsSolve(RigContext context) {
            RigHierarchy h = context.hierarchy();
            h.resetPoseToInitial(RigElementType.BONE.mask);
            if (twistTurn != 0f) {
                var twist = h.findBone("twist");
                Trs turned = h.getInitialLocalTransform(twist, new Trs());
                turned.rotation.rotateY((float) Math.toRadians(twistTurn));
                h.setLocalTransform(twist, turned, true);
            }
            goal().transform.translation.set(context.variables().<Vector3f>get(0));
            RigFullBodyIkUnits.fullBodyIk(root, effectors, boneSettings, excluded, settings, work, context);
            if (draw) {
                work.drawLimits(context.draw());
            }
        }
    }

    private static ControlRig rig(Reach reach) {
        return new ControlRig(leg().logic(() -> reach).build());
    }

    private static Trs global(ControlRig rig, String bone) {
        RigHierarchy h = rig.hierarchy();
        return h.getGlobalTransform(h.findBone(bone), new Trs());
    }

    private static Trs local(ControlRig rig, String bone) {
        RigHierarchy h = rig.hierarchy();
        return h.getLocalTransform(h.findBone(bone), new Trs());
    }

    private static Trs initialLocal(ControlRig rig, String bone) {
        RigHierarchy h = rig.hierarchy();
        return h.getInitialLocalTransform(h.findBone(bone), new Trs());
    }

    private static void sameTransform(Trs expected, Trs actual, float tolerance, String what) {
        assertTrue(expected.translation.distance(actual.translation) < tolerance, what + ": " + actual.translation);
        assertTrue(Math.abs(Math.abs(expected.rotation.dot(actual.rotation)) - 1f) < tolerance, what + " turned");
    }

    private static void target(ControlRig rig, float x, float y, float z) {
        rig.variables().set(rig.variables().index("Target"), new Vector3f(x, y, z));
    }

    // ------------------------------------------------------------------------------------------- reaching

    @Test
    void theFootReachesAnExcludedBoneIsCarriedAndWhatHangsOffIsCarriedToo() {
        Reach reach = new Reach();
        reach.excluded.add(RigElementKey.bone("twist"));
        ControlRig rig = rig(reach);
        target(rig, 0.6f, 0.7f, 0.5f);
        rig.evaluate();
        assertFalse(rig.hasFailed());
        assertEquals(List.of(), rig.context().messages());
        assertTrue(
                global(rig, "end").translation.distance(0.6f, 0.7f, 0.5f) < 0.01f,
                "the foot at " + global(rig, "end").translation);
        // the excluded bone is not bent: it keeps its place under the thigh, which did turn
        sameTransform(initialLocal(rig, "twist"), local(rig, "twist"), 1e-5f, "the excluded twist");
        assertFalse(global(rig, "thigh")
                .rotation
                .equals(
                        rig.hierarchy()
                                .getInitialGlobalTransform(rig.hierarchy().findBone("thigh"), new Trs())
                                .rotation,
                        1e-3f));
        // the toe hangs off the foot as it was made to, and the tail off the root, which is pinned
        sameTransform(initialLocal(rig, "toe"), local(rig, "toe"), 1e-5f, "the toe");
        sameTransform(initialLocal(rig, "tail"), local(rig, "tail"), 1e-5f, "the tail");
        sameTransform(
                rig.hierarchy().getInitialGlobalTransform(rig.hierarchy().findBone("root"), new Trs()),
                global(rig, "root"),
                1e-5f,
                "the root");
        // the foot took on the goal's rotation
        assertTrue(global(rig, "end").rotation.equals(new Quaternionf(), 1e-5f));

        // without it excluded, the twist bone is bent along with the rest
        Reach bent = new Reach();
        ControlRig other = rig(bent);
        target(other, 0.6f, 0.7f, 0.5f);
        other.evaluate();
        assertFalse(local(other, "twist").rotation.equals(initialLocal(other, "twist").rotation, 1e-3f));
    }

    @Test
    void theKneeKeepsWithinItsLimitsFromItsBoneSetting() {
        Reach reach = new Reach();
        ControlRig rig = rig(reach);
        RigFullBodyIkUnits.Work work = reach.work;
        for (int i = 0; i < 40; i++) {
            float t = i * 0.3f;
            target(rig, (float) Math.sin(t), 0.2f + 0.8f * (float) Math.cos(t * 0.7f), (float) Math.cos(t * 1.3f));
            rig.evaluate();
            double angle = work.solver().jointAngles(knee(work), new org.joml.Vector3d()).x;
            assertTrue(angle >= -15.0 - 1e-3 && angle <= 135.0 + 1e-3, "frame " + i + ": " + angle);
        }
        // a narrower limit is a number of the setting: taken the next frame, with no new set up
        int rebuilds = work.rebuilds;
        reach.boneSettings.<FullBodyIkBoneSetting>get(0).maxX = 10f;
        target(rig, 0.2f, 1.2f, 0.4f);
        rig.evaluate();
        assertTrue(work.solver().jointAngles(knee(work), new org.joml.Vector3d()).x <= 10.0 + 1e-3);
        assertEquals(rebuilds, work.rebuilds);
    }

    private static int knee(RigFullBodyIkUnits.Work work) {
        for (int j = 0; j < work.solver().jointCount(); j++) {
            if (work.solver().jointSettings(j).x == PbikLimitType.LIMITED) {
                return j;
            }
        }
        throw new AssertionError("no limited joint");
    }

    /**
     * How far the shin is turned about the x axis of its joint, from the rig's initial pose as it is now: the twist's
     * rotation times the shin's initial rotation relative to it, the right-hand way, from dot products.
     */
    private static double kneeFromInitialPose(ControlRig rig, Quaternionf shinInitial) {
        RigHierarchy h = rig.hierarchy();
        Quaternionf twistInitial = h.getInitialGlobalTransform(h.findBone("twist"), new Trs()).rotation;
        Quaternionf frame = new Quaternionf(global(rig, "twist").rotation)
                .mul(new Quaternionf(twistInitial).conjugate().mul(shinInitial));
        Vector3f fy = frame.transform(new Vector3f(0f, 1f, 0f));
        Vector3f fz = frame.transform(new Vector3f(0f, 0f, 1f));
        Vector3f cz = global(rig, "shin").rotation.transform(new Vector3f(0f, 0f, 1f));
        return Math.toDegrees(Math.atan2(-cz.dot(fy), cz.dot(fz)));
    }

    @Test
    void theLimitsFollowTheRigsInitialPoseWhenItChanges() {
        Reach reach = new Reach();
        reach.boneSettings.<FullBodyIkBoneSetting>get(0).limit(RigAxis.X, -5f, 5f);
        ControlRig rig = rig(reach);
        rig.evaluate();
        RigHierarchy h = rig.hierarchy();
        var shin = h.findBone("shin");
        Quaternionf before = new Quaternionf(h.getInitialGlobalTransform(shin, new Trs()).rotation);

        // the knee made 40 degrees more bent, and the goal where its foot is now: nothing is set up again, and the
        // knee is held near its new initial angle, not its old one
        Trs initial = h.getInitialLocalTransform(shin, new Trs());
        initial.rotation.rotateX((float) Math.toRadians(40.0));
        h.setInitialLocalTransform(shin, initial, true);
        Vector3f foot = h.getInitialGlobalTransform(h.findBone("end"), new Trs()).translation;
        target(rig, foot.x, foot.y, foot.z);
        rig.evaluate();
        assertEquals(1, reach.work.rebuilds);
        Quaternionf after = h.getInitialGlobalTransform(shin, new Trs()).rotation;
        double knee = kneeFromInitialPose(rig, after);
        assertTrue(knee >= -5.0 - 1e-3 && knee <= 5.0 + 1e-3, "from the new initial pose, the knee at " + knee);
        double fromBefore = kneeFromInitialPose(rig, before);
        assertTrue(fromBefore > 30.0, "from the old initial pose, the knee at " + fromBefore);
    }

    /**
     * An excluded bone between a limited joint and the bone above it is measured where the pose coming in has it: with
     * the twist turned 40 degrees about its own length, the knee's hinge still turns the shin about its own x as it
     * hangs from the twist, not as it would hang from the twist where it starts out.
     */
    @Test
    void aJointUnderAnExcludedBoneIsMeasuredFromWhereThatBoneIsNow() {
        Reach reach = new Reach();
        reach.excluded.add(RigElementKey.bone("twist"));
        reach.twistTurn = 40f;
        ControlRig rig = rig(reach);
        target(rig, 0.3f, 0.9f, 0.4f);
        rig.evaluate();
        assertFalse(rig.hasFailed());
        Quaternionf local =
                new Quaternionf(global(rig, "twist").rotation).conjugate().mul(global(rig, "shin").rotation);
        Quaternionf bend =
                new Quaternionf(initialLocal(rig, "shin").rotation).conjugate().mul(local);
        assertTrue(Math.abs(bend.x) > 0.05f, "the knee bent: " + bend);
        assertEquals(0f, bend.y, 1e-3f, "and turned about its x alone: " + bend);
        assertEquals(0f, bend.z, 1e-3f, "and turned about its x alone: " + bend);
    }

    // --------------------------------------------------------------------------------------- set up again

    @Test
    void theSolverIsSetUpAgainOnlyWhenWhatItIsBuiltFromChanges() {
        Reach reach = new Reach();
        ControlRig rig = rig(reach);
        RigFullBodyIkUnits.Work work = reach.work;
        rig.evaluate();
        assertEquals(1, work.rebuilds);

        // numbers: the goal, its alphas, the settings, a bone setting's limits
        target(rig, 0.1f, 0.5f, 0.2f);
        reach.goal().positionAlpha(0.5f).chainDepth(2).pinRotation(0.3f);
        reach.settings.iterations(5).rootBehavior(FullBodyIkRootBehavior.FREE).maxAngle(10f);
        reach.boneSettings.<FullBodyIkBoneSetting>get(0).minX = -5f;
        rig.evaluate();
        rig.evaluate();
        assertEquals(1, work.rebuilds);

        // a bone setting for another bone is looked up again, not set up again
        reach.boneSettings.<FullBodyIkBoneSetting>get(0).bone = RigElementKey.bone("thigh");
        rig.evaluate();
        assertEquals(1, work.rebuilds);
        reach.boneSettings.add(
                new FullBodyIkBoneSetting().bone(RigElementKey.bone("shin")).lock(RigAxis.X));
        rig.evaluate();
        assertEquals(1, work.rebuilds);

        reach.root = RigElementKey.bone("thigh");
        rig.evaluate();
        assertEquals(2, work.rebuilds, "a new root");
        rig.evaluate();
        assertEquals(2, work.rebuilds);

        reach.goal().bone = RigElementKey.bone("shin");
        rig.evaluate();
        assertEquals(3, work.rebuilds, "a goal on another bone");

        reach.effectors.add(new FullBodyIkEffector().bone(END));
        rig.evaluate();
        assertEquals(4, work.rebuilds, "another goal");

        reach.excluded.add(RigElementKey.bone("twist"));
        rig.evaluate();
        assertEquals(5, work.rebuilds, "a bone excluded");
        rig.evaluate();
        assertEquals(5, work.rebuilds);

        RigHierarchy h = rig.hierarchy();
        h.setControllerEnabled(true);
        h.controller().addBone("fin", h.findBone("tail"), null);
        h.setControllerEnabled(false);
        rig.evaluate();
        assertEquals(6, work.rebuilds, "the rig's elements changed");
        assertFalse(rig.hasFailed());

        // the same node on another rig: one memory between two rigs is set up for each in turn
        ControlRig twin = rig(reach);
        twin.evaluate();
        assertEquals(7, work.rebuilds, "another rig");
        rig.evaluate();
        assertEquals(8, work.rebuilds);
    }

    @Test
    void whatItCannotFindItSaysOnceAndSolvesTheRest() {
        Reach reach = new Reach();
        reach.effectors.add(new FullBodyIkEffector().bone(RigElementKey.bone("tail")));
        reach.effectors.add(new FullBodyIkEffector().bone(RigElementKey.bone("nowhere")));
        reach.root = RigElementKey.bone("thigh");
        reach.settings.rootBehavior(FullBodyIkRootBehavior.FREE);
        ControlRig rig = rig(reach);
        target(rig, 0.6f, 0.7f, 0.5f);
        for (int i = 0; i < 3; i++) {
            rig.evaluate();
        }
        assertEquals(1, reach.work.rebuilds);
        List<String> said =
                rig.context().messages().stream().map(RigContext.Message::text).toList();
        assertEquals(2, said.size(), said.toString());
        assertTrue(said.get(0).contains("Bone(tail) does not hang under Bone(thigh)"), said.toString());
        assertTrue(said.get(1).contains("no bone Bone(nowhere)"), said.toString());
        assertTrue(reach.work.solver().isReadyToSimulate());
        assertTrue(global(rig, "end").translation.distance(0.6f, 0.7f, 0.5f) < 0.01f);

        Reach rootless = new Reach();
        rootless.root = RigElementKey.bone("nowhere");
        ControlRig none = rig(rootless);
        none.evaluate();
        none.evaluate();
        assertEquals(1, none.context().messages().size());
        assertFalse(rootless.work.solver().isReadyToSimulate());
        assertFalse(none.hasFailed());
    }

    // ------------------------------------------------------------------------------------------- drawing

    @Test
    void theLimitsAreDrawnAsTheSolveMeasuresThem() {
        Reach reach = new Reach();
        reach.draw = true;
        reach.boneSettings.<FullBodyIkBoneSetting>get(0).preferredAngles(40f, 0f, 0f);
        ControlRig rig = rig(reach);
        target(rig, 0.4f, 0.9f, 0.3f);
        rig.evaluate();
        RigDrawInterface draw = rig.context().draw();
        // the knee: a fan for x, the angle it is at and its preferred angle, then a tick for each locked axis
        assertEquals(5, draw.instructionCount());
        assertEquals(RigDrawInterface.Primitive.LINE_STRIP, draw.primitive(0));
        assertEquals(0xFFFF5050, draw.color(0));
        assertEquals(0xFFFF5050, draw.color(1));
        assertEquals(0xFFFFE040, draw.color(2));
        assertEquals(0xFF50E050, draw.color(3));
        assertEquals(0xFF5080FF, draw.color(4));

        Trs shin = global(rig, "shin");
        Vector3f knee = shin.translation;
        float radius = 0.35f * 0.5f;
        float[] v = draw.vertices();
        int first = draw.firstVertex(0);
        assertTrue(knee.distance(v[first * 3], v[first * 3 + 1], v[first * 3 + 2]) < 1e-5f, "the fan starts there");
        for (int k = 1; k < draw.vertexCount(0) - 1; k++) {
            int at = (first + k) * 3;
            assertEquals(radius, knee.distance(v[at], v[at + 1], v[at + 2]), 1e-4f, "the arc");
        }
        // the angle it is at lies along the shin's own z, the axis the angle about x is measured by
        int line = draw.firstVertex(1) + 1;
        Vector3f along = new Vector3f(v[line * 3], v[line * 3 + 1], v[line * 3 + 2])
                .sub(knee)
                .normalize();
        Vector3f shinZ = shin.rotation.transform(new Vector3f(0f, 0f, 1f));
        assertTrue(along.distance(shinZ) < 1e-4f, along + " against " + shinZ);
    }

    // -------------------------------------------------------------------------------- as a graph, and saved

    /** The leg reaching for the variable, as a graph: the goal made each run, the rest typed. */
    private static RigGraphBuilder graph() {
        RigGraphBuilder g = new RigGraphBuilder();
        var transform = g.unit("math.transform.make")
                .in("translation", g.getVariable("Target").out("value"));
        var goal = g.unit("ik.full_body_effector")
                .set("bone", END)
                .in("transform", transform.out("result"))
                .set("pullChainAlpha", 0.5f);
        var settings = g.unit("ik.full_body_settings").set("iterations", 30);
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.unit("ik.full_body")
                        .set("root", ROOT)
                        .in(
                                "effectors",
                                g.makeArray(FullBodyIkEffector.TYPE, 1)
                                        .in("0", goal.out("effector"))
                                        .out("array"))
                        .set("boneSettings", KNEES)
                        .set("excludedBones", "[Bone(twist)]")
                        .in("settings", settings.out("settings")));
        return g;
    }

    /** The same rig in Java: the same calls, in the same order. */
    private static final class SameInJava implements RigLogic {
        final RigFullBodyIkUnits.Work work = new RigFullBodyIkUnits.Work();
        final Trs transform = new Trs();
        final FullBodyIkEffector effector = new FullBodyIkEffector();
        final RigArray effectors = new RigArray(FullBodyIkEffector.TYPE);
        final RigArray boneSettings =
                RigType.arrayOf(FullBodyIkBoneSetting.TYPE).parse(KNEES);
        final RigArray excluded = RigType.arrayOf(RigElementKey.TYPE).parse("[Bone(twist)]");
        final FullBodyIkSettings settings = new FullBodyIkSettings();
        final Vector3f one = new Vector3f(1f, 1f, 1f);
        final Quaternionf none = new Quaternionf();

        SameInJava() {
            RigFullBodyIkUnits.makeSettings(
                    30,
                    0,
                    1f,
                    false,
                    FullBodyIkRootBehavior.PRE_PULL,
                    0f,
                    1f,
                    1f,
                    1f,
                    1f,
                    1f,
                    1f,
                    1f,
                    1f,
                    30f,
                    1.3f,
                    settings);
        }

        @Override
        public void forwardsSolve(RigContext context) {
            RigTransformUnits.makeTransform(context.variables().<Vector3f>get(0), none, one, transform);
            RigFullBodyIkUnits.makeEffector(END, transform, 1f, 1f, 1f, 0, 0.5f, 1f, effector);
            effectors.resize(1);
            effectors.set(0, effector);
            RigFullBodyIkUnits.fullBodyIk(ROOT, effectors, boneSettings, excluded, settings, work, context);
        }
    }

    @Test
    void asAGraphItMovesTheBonesExactlyAsCallingItFromJavaDoes() {
        ControlRigDefinition graphed = leg().graph(graph().build()).build();
        assertEquals(List.of(), graphed.graphMessages());
        ControlRig graph = new ControlRig(graphed);
        ControlRig java = new ControlRig(leg().logic(SameInJava::new).build());
        String[] bones = {"root", "thigh", "twist", "shin", "end", "toe", "tail"};
        for (int frame = 0; frame < 60; frame++) {
            float t = frame * 0.15f;
            for (ControlRig rig : new ControlRig[] {graph, java}) {
                target(rig, 0.8f * (float) Math.sin(t), 0.5f + 0.6f * (float) Math.cos(t * 0.8f), 0.5f);
                rig.evaluate();
                assertFalse(rig.hasFailed());
            }
            for (String bone : bones) {
                Trs a = global(graph, bone);
                Trs b = global(java, bone);
                String at = "frame " + frame + ", " + bone;
                assertEquals(b.translation, a.translation, at);
                assertEquals(b.rotation, a.rotation, at);
                assertEquals(b.scale, a.scale, at);
            }
        }
        assertEquals(List.of(), graph.context().messages());
        assertTrue(global(graph, "end").translation.distance(global(java, "end").translation) == 0f);
    }

    @Test
    void aRigWithItSavedAndReadBackIsTheSameRig() {
        ControlRigAsset asset = new ControlRigAsset().setGraph(graph().build());
        asset.variables()
                .addAll(new RigVariables.Builder()
                        .input("Target", RigType.VECTOR3, new Vector3f(0.3f, 0.6f, 0.4f))
                        .local(
                                "Goals",
                                RigType.arrayOf(FullBodyIkEffector.TYPE),
                                RigType.arrayOf(FullBodyIkEffector.TYPE)
                                        .parse("[bone\\=Bone(a\\\\\\;b)\\; chainDepth\\=2; ]"))
                        .local("Settings", FullBodyIkSettings.TYPE, new FullBodyIkSettings().iterations(7))
                        .build()
                        .variables());
        ControlRigAsset read = ControlRigCodec.readAsset(ControlRigCodec.write(asset));
        assertEquals(asset.graph().nodes(), read.graph().nodes());
        RigVariables.Variable goals = read.variables().get(1);
        RigArray readGoals = (RigArray) goals.defaultValue();
        assertEquals(2, readGoals.size());
        assertEquals(RigElementKey.bone("a;b"), readGoals.<FullBodyIkEffector>get(0).bone);
        assertEquals(2, readGoals.<FullBodyIkEffector>get(0).chainDepth);
        assertEquals(7, ((FullBodyIkSettings) read.variables().get(2).defaultValue()).iterations);
        ControlRigDefinition definition = leg().graph(read.graph()).build();
        assertEquals(List.of(), definition.graphMessages());
    }

    // ---------------------------------------------------------------------------------------- allocation

    @Test
    void aFrameAllocatesNothingDrawingIncluded() {
        var threads = ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(threads instanceof com.sun.management.ThreadMXBean);
        var bean = (com.sun.management.ThreadMXBean) threads;
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        Reach reach = new Reach();
        reach.draw = true;
        reach.excluded.add(RigElementKey.bone("twist"));
        reach.boneSettings.<FullBodyIkBoneSetting>get(0).preferredAngles(30f, 0f, 0f);
        reach.settings.rootBehavior(FullBodyIkRootBehavior.PRE_PULL);
        ControlRig rig = rig(reach);
        Vector3f goal = new Vector3f();
        int index = rig.variables().index("Target");
        for (int frame = 0; frame < 4000; frame++) {
            if (frame == 2000) {
                long id = Thread.currentThread().getId();
                long before = bean.getThreadAllocatedBytes(id);
                for (int again = 2000; again < 4000; again++) {
                    frame(rig, goal, index, again);
                }
                long allocated = bean.getThreadAllocatedBytes(id) - before;
                assertFalse(rig.hasFailed());
                assertTrue(allocated < 8192, "allocated " + allocated + " bytes over 2000 frames");
                return;
            }
            frame(rig, goal, index, frame);
        }
    }

    private static void frame(ControlRig rig, Vector3f goal, int index, int frame) {
        float t = frame * 0.02f;
        goal.set(0.6f * (float) Math.sin(t), 0.6f + 0.4f * (float) Math.cos(t), 0.4f);
        rig.variables().set(index, goal);
        rig.evaluate();
    }
}
