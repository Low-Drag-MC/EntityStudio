package com.lowdragmc.entitystudio.core.controlrig;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigNullElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** {@link ControlRig}: what runs when, what lasts between frames, and how a pose gets in and out. */
class ControlRigTest {

    private static final float EPS = 1e-4f;

    private static Trs move(float x, float y, float z) {
        Trs t = new Trs();
        t.translation.set(x, y, z);
        return t;
    }

    /** pelvis → spine → head, and pelvis → leg: enough to have a branch. */
    private static Skeleton skeleton() {
        Joint[] joints = {new Joint("pelvis", -1), new Joint("spine", 0), new Joint("head", 1), new Joint("leg", 0)};
        LocalPose bind = new LocalPose(4);
        bind.setTranslation(0, 0f, 1f, 0f);
        bind.setTranslation(1, 0f, 0.5f, 0f);
        bind.setTranslation(2, 0f, 0.4f, 0f);
        bind.setTranslation(3, 0.2f, -0.5f, 0f);
        return new Skeleton(joints, bind);
    }

    /** Writes down every event it is given. */
    private static class Recorder implements RigLogic {
        final List<String> events;

        Recorder(List<String> events) {
            this.events = events;
        }

        @Override
        public void construction(RigContext context) {
            events.add(context.event());
        }

        @Override
        public void postConstruction(RigContext context) {
            events.add(context.event());
        }

        @Override
        public void preForwardsSolve(RigContext context) {
            events.add(context.event());
        }

        @Override
        public void forwardsSolve(RigContext context) {
            events.add(context.event() + "@" + context.deltaTime());
        }

        @Override
        public void postForwardsSolve(RigContext context) {
            events.add(context.event());
        }

        @Override
        public void backwardsSolve(RigContext context) {
            events.add(context.event());
        }

        @Override
        public void interaction(RigContext context) {
            events.add(context.event());
        }

        @Override
        public boolean userEvent(String name, RigContext context) {
            if (name.equals("Reload")) {
                events.add(name);
                return true;
            }
            return false;
        }
    }

    @Test
    void anEvaluationConstructsOnceThenSolvesEveryFrame() {
        List<String> events = new ArrayList<>();
        ControlRig rig = new ControlRig(
                ControlRigDefinition.builder().logic(() -> new Recorder(events)).build());
        rig.setDeltaTime(0.05f);
        rig.evaluate();
        assertEquals(
                List.of(
                        "Construction",
                        "PostConstruction",
                        "Pre Forwards Solve",
                        "Forwards Solve@0.05",
                        "Post Forwards Solve"),
                events);
        events.clear();
        rig.setDeltaTime(0.05f);
        rig.evaluate();
        assertEquals(List.of("Pre Forwards Solve", "Forwards Solve@0.05", "Post Forwards Solve"), events);
        assertEquals(0.1f, rig.absoluteTime(), EPS, "the clock moves once an evaluation, not once an event");

        // a second evaluation without a step sees none: a drag re-solving the rig does not move its simulation on
        events.clear();
        rig.evaluate();
        assertEquals("Forwards Solve@0.0", events.get(1));
        assertEquals(0.1f, rig.absoluteTime(), EPS);
    }

    @Test
    void theQueueIsTheHostsToSet() {
        List<String> events = new ArrayList<>();
        ControlRig rig = new ControlRig(
                ControlRigDefinition.builder().logic(() -> new Recorder(events)).build());
        rig.evaluate();
        events.clear();
        rig.setEventQueue(RigEvents.BACKWARDS_SOLVE, "Reload", "Nonsense");
        rig.evaluate();
        assertEquals(List.of("Backwards Solve", "Reload"), events);
        rig.setEventQueue();
        events.clear();
        assertTrue(rig.execute("Reload"));
        assertFalse(rig.execute("Nonsense"));
        assertEquals(List.of("Reload"), events);

        rig.beginInteraction();
        events.clear();
        rig.evaluate();
        assertEquals("Interaction", events.get(0), "while a control is dragged, before the solve");
        rig.endInteraction();
        events.clear();
        rig.evaluate();
        assertEquals("Pre Forwards Solve", events.get(0));
    }

    @Test
    void anEventTheRigDoesNotHaveIsLeftOut() {
        List<String> events = new ArrayList<>();
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .logic(() -> new Recorder(events) {
                    @Override
                    public boolean supports(String event) {
                        return event.equals(RigEvents.FORWARDS_SOLVE);
                    }
                })
                .build());
        rig.evaluate();
        assertEquals(List.of("Forwards Solve@0.0"), events);
        assertFalse(rig.supportsEvent(RigEvents.BACKWARDS_SOLVE));
        assertFalse(rig.execute(RigEvents.BACKWARDS_SOLVE));
    }

    /** Adds a null per construction and counts its own solves. */
    private static final class Counting implements RigLogic {
        int solves;

        @Override
        public void construction(RigContext context) {
            context.controller().addNull("made", null, null, false);
            // the rig as authored is shared by every instance and is nobody's to add to
            assertThrows(
                    IllegalStateException.class,
                    () -> context.rig().definition().hierarchy().controller().addNull("stray", null, null, false));
        }

        @Override
        public void forwardsSolve(RigContext context) {
            solves++;
            assertThrows(IllegalStateException.class, context::controller);
            int counter = context.variables().index("Solves");
            context.variables().setInt(counter, solves);
        }
    }

    @Test
    void aConstructionRunsOnceHoweverItIsAskedFor() {
        int[] constructions = {0};
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .logic(() -> new RigLogic() {
                    @Override
                    public void construction(RigContext context) {
                        constructions[0]++;
                    }
                })
                .build());
        // a host that needs the rig's bones before it evaluates constructs ahead of the evaluation
        assertTrue(rig.constructIfRequired());
        assertEquals(1, constructions[0]);
        assertFalse(rig.constructIfRequired(), "none due any more");
        rig.evaluate();
        assertEquals(1, constructions[0], "and the evaluation does not construct again");

        // by name while one is due is still one construction
        rig.requestConstruction();
        assertTrue(rig.execute(RigEvents.CONSTRUCTION));
        assertEquals(2, constructions[0]);
        // and by name when none is due is one more
        assertTrue(rig.execute(RigEvents.CONSTRUCTION));
        assertEquals(3, constructions[0]);

        rig.requestInit();
        assertTrue(rig.constructIfRequired(), "starting over is a construction too");
        assertEquals(4, constructions[0]);
    }

    @Test
    void whatLastsBetweenFramesAndWhatAConstructionStartsOver() {
        Counting[] made = new Counting[1];
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .hierarchy(h -> {
                    RigBoneElement bone = h.addBone("arm", null, move(0f, 1f, 0f));
                    h.addControl("hand", bone, new RigControlSettings(RigControlType.POSITION), null, null, null);
                })
                .variables(v -> v.input("Reach", RigType.FLOAT, 0.5f)
                        .output("Solves", RigType.INT)
                        .local("Remembered", RigType.FLOAT, 7f))
                .logic(() -> made[0] = new Counting())
                .build();
        ControlRig rig = new ControlRig(definition);
        rig.evaluate();
        Counting first = made[0];
        assertEquals(1, first.solves);
        RigHierarchy h = rig.hierarchy();
        assertNotNull(h.findNull("made"));
        assertFalse(h.isControllerEnabled());
        assertNull(definition.hierarchy().findNull("made"), "an instance works on its own copy");

        assertTrue(rig.setControlVector("hand", 1f, 2f, 3f));
        rig.variables().setFloat(rig.variables().index("Reach"), 0.9f);
        rig.evaluate();
        assertEquals(2, rig.variables().getInt(rig.variables().index("Solves")));
        Trs hand = new Trs();
        assertTrue(rig.getControlGlobalTransform("hand", hand));
        assertEquals(1f, hand.translation.x, EPS, "a control keeps its value from frame to frame");
        assertEquals(3f, hand.translation.y, EPS);
        assertEquals(0.9f, rig.variables().getFloat(rig.variables().index("Reach")), EPS);

        // a construction starts from the rig as authored: one null, not two, and the control back at rest
        rig.requestConstruction();
        rig.evaluate();
        RigNullElement nul = rig.hierarchy().findNull("made");
        assertNotNull(nul);
        assertNull(rig.hierarchy().findNull("made_2"));
        assertTrue(rig.getControlGlobalTransform("hand", hand));
        assertEquals(0f, hand.translation.x, EPS);
        assertSame(first, made[0], "the logic and what it remembers outlive a construction");
        assertEquals(0.9f, rig.variables().getFloat(rig.variables().index("Reach")), EPS);

        // an init starts the rig over: its logic, its clock and its own variables. What a host set stays set.
        rig.variables().setFloat(rig.variables().index("Remembered"), 99f);
        rig.requestInit();
        rig.evaluate();
        assertNotSame(first, made[0]);
        assertEquals(1, made[0].solves);
        assertEquals(7f, rig.variables().getFloat(rig.variables().index("Remembered")), EPS, "the rig's own");
        assertEquals(0.9f, rig.variables().getFloat(rig.variables().index("Reach")), EPS, "the host's");
        assertEquals(0f, rig.absoluteTime());
    }

    @Test
    void aControlSetFromOutsideTellsItsListeners() {
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .hierarchy(h -> {
                    RigControlSettings settings = new RigControlSettings(RigControlType.FLOAT);
                    settings.limitEnabled[0].set(true, true);
                    settings.maximumValue.setFloat(1f);
                    h.addControl("blend", null, settings, null, null, null);
                })
                .build());
        rig.evaluate();
        List<String> heard = new ArrayList<>();
        rig.addControlModifiedListener((r, control, context) -> heard.add(control.name() + ":" + context.setKey()));
        RigControlElement blend = rig.hierarchy().findControl("blend");
        rig.setControlValue(blend, new RigControlValue().setFloat(5f), RigControlModifiedContext.DEFAULT);
        assertEquals(List.of("blend:DO_NOT_CARE"), heard);
        assertEquals(1f, rig.getControlFloat("blend", -1f), EPS, "clamped by the control's limits");
        assertTrue(rig.setControlFloat("blend", 0.25f));
        assertEquals(1, heard.size(), "a host feeding a value every frame tells nobody");
        assertEquals(0.25f, rig.getControlFloat("blend", -1f), EPS);
        assertFalse(rig.setControlFloat("missing", 1f));
        assertEquals(-1f, rig.getControlFloat("missing", -1f));
    }

    @Test
    void aRigThatThrowsStopsWithoutTakingTheFrameWithIt() {
        int[] solves = {0};
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .logic(() -> new RigLogic() {
                    @Override
                    public void forwardsSolve(RigContext context) {
                        solves[0]++;
                        throw new IllegalStateException("boom");
                    }
                })
                .build());
        rig.evaluate();
        assertTrue(rig.hasFailed());
        rig.evaluate();
        rig.evaluate();
        assertEquals(1, solves[0], "stopped: not run again to throw again");
        assertEquals(1, rig.context().messages().size(), "said once, not every frame");
        assertEquals(RigContext.Severity.ERROR, rig.context().messages().get(0).severity());
        assertTrue(rig.context().messages().get(0).text().contains("boom"));
        rig.requestInit();
        assertFalse(rig.hasFailed(), "asked to start over, it is not stopped");
        rig.evaluate();
        // counted, because the message alone cannot tell: the same complaint said again is still one message
        assertEquals(2, solves[0], "an init tries again");
        assertTrue(rig.hasFailed());
        assertEquals(1, rig.context().messages().size(), "and the old complaint was cleared for the new one");
    }

    // ------------------------------------------------------------------------------------------------- poses

    private static LocalPose pose(Skeleton skeleton) {
        LocalPose pose = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(pose);
        return pose;
    }

    private static Matrix4f model(Skeleton skeleton, LocalPose pose, int joint) {
        ModelPose model = new ModelPose(skeleton.jointCount());
        model.computeFrom(skeleton, pose);
        return new Matrix4f(model.matrix(joint));
    }

    private static void assertMatrix(Matrix4f expected, Trs actual) {
        float[] e = expected.get(new float[16]);
        float[] a = actual.toMatrix(new Matrix4f()).get(new float[16]);
        for (int i = 0; i < 16; i++) {
            assertEquals(e[i], a[i], EPS);
        }
    }

    @Test
    void aRigTakesItsBonesFromTheSkeletonItIsBoundTo() {
        Skeleton skeleton = skeleton();
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .importBonesOnBind()
                .hierarchy(h -> h.addControl("root_ctrl", null, new RigControlSettings(), null, null, null))
                .build());
        assertNull(rig.hierarchy().findBone("head"));
        rig.bind(skeleton);
        rig.evaluate();
        RigBoneElement head = rig.hierarchy().findBone("head");
        assertNotNull(head);
        assertNotNull(rig.hierarchy().findControl("root_ctrl"));
        assertMatrix(model(skeleton, pose(skeleton), 2), rig.hierarchy().getInitialGlobalTransform(head, new Trs()));
        assertNull(rig.definition().hierarchy().findBone("head"), "the definition is not the one that grew bones");
    }

    @Test
    void aPoseGoesInAndComesBackOutChangedOnlyWhereTheRigChangedIt() {
        Skeleton skeleton = skeleton();
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .importBonesOnBind()
                .logic(() -> new RigLogic() {
                    private final Trs scratch = new Trs();

                    @Override
                    public void forwardsSolve(RigContext context) {
                        RigBoneElement head = context.hierarchy().findBone("head");
                        context.hierarchy().getGlobalTransform(head, scratch);
                        scratch.translation.add(0f, 0f, 2f);
                        context.hierarchy().setGlobalTransform(head, scratch, true);
                    }
                })
                .build());
        rig.bind(skeleton);
        rig.evaluate();
        RigPoseMapping mapping = new RigPoseMapping();
        assertTrue(mapping.isStale(rig.hierarchy(), skeleton));
        mapping.rebuild(rig.hierarchy(), skeleton);
        assertFalse(mapping.isStale(rig.hierarchy(), skeleton));
        assertEquals(4, mapping.mappedCount());

        LocalPose in = pose(skeleton);
        in.setRotation(1, 0f, (float) Math.sin(0.3), 0f, (float) Math.cos(0.3));
        in.setTranslation(3, 1f, 1f, 1f);
        Matrix4f headIn = model(skeleton, in, 2);
        Matrix4f legIn = model(skeleton, in, 3);
        for (int frame = 0; frame < 3; frame++) {
            mapping.input(in, true);
            rig.evaluate();
            LocalPose out = pose(skeleton);
            mapping.output(out);
            Matrix4f expectedHead = new Matrix4f().translation(0f, 0f, 2f).mul(headIn);
            assertMatrix(expectedHead, new Trs().set(model(skeleton, out, 2)));
            assertMatrix(legIn, new Trs().set(model(skeleton, out, 3)));
            assertEquals(in.rx(1), out.rx(1), EPS);
            assertEquals(in.ry(1), out.ry(1), EPS);
        }
    }

    @Test
    void aBoneTheRigHungElsewhereCrossesInRigSpace() {
        Skeleton skeleton = skeleton();
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .importBonesOnBind()
                .logic(() -> new RigLogic() {
                    @Override
                    public void construction(RigContext context) {
                        RigHierarchy h = context.hierarchy();
                        RigNullElement space = context.controller().addNull("space", h.findBone("pelvis"), null, false);
                        context.controller().setParent(h.findBone("leg"), space, true);
                    }
                })
                .build());
        rig.bind(skeleton);
        rig.evaluate();
        RigPoseMapping mapping = new RigPoseMapping();
        mapping.rebuild(rig.hierarchy(), skeleton);

        LocalPose in = pose(skeleton);
        in.setTranslation(0, 3f, 1f, 0f);
        in.setRotation(0, 0f, (float) Math.sin(0.4), 0f, (float) Math.cos(0.4));
        in.setTranslation(3, 0.5f, -0.25f, 0.75f);
        Matrix4f legIn = model(skeleton, in, 3);
        mapping.input(in, true);
        assertMatrix(legIn, rig.hierarchy().getGlobalTransform(rig.hierarchy().findBone("leg"), new Trs()));
        rig.evaluate();
        LocalPose out = pose(skeleton);
        mapping.output(out);
        assertMatrix(legIn, new Trs().set(model(skeleton, out, 3)));
        assertEquals(0.5f, out.tx(3), EPS, "back in the skeleton's parent's frame, not the rig's");
    }

    /**
     * The skeleton's root has no parent joint and may still have a parent in the rig: a root bone under a control
     * is the first thing a rig is given. It crosses in rig space like any other bone hung elsewhere.
     */
    @Test
    void aRootBoneHungUnderSomethingInTheRigCrossesInRigSpaceToo() {
        Skeleton skeleton = skeleton();
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .importBonesOnBind()
                .logic(() -> new RigLogic() {
                    private final Trs scratch = new Trs();

                    @Override
                    public void construction(RigContext context) {
                        Trs raised = move(0f, 5f, 0f);
                        RigNullElement mover = context.controller().addNull("mover", null, raised, false);
                        context.controller().setParent(context.hierarchy().findBone("pelvis"), mover, true);
                    }

                    @Override
                    public void forwardsSolve(RigContext context) {
                        RigNullElement mover = context.hierarchy().findNull("mover");
                        context.hierarchy().getGlobalTransform(mover, scratch);
                        scratch.translation.x = 10f;
                        context.hierarchy().setGlobalTransform(mover, scratch, true);
                    }
                })
                .build());
        rig.bind(skeleton);
        rig.constructIfRequired();
        RigPoseMapping mapping = new RigPoseMapping();
        mapping.rebuild(rig.hierarchy(), skeleton);

        LocalPose in = pose(skeleton);
        in.setTranslation(0, 0f, 2f, 0f);
        Matrix4f pelvisIn = model(skeleton, in, 0);
        Matrix4f headIn = model(skeleton, in, 2);
        mapping.input(in, true);
        RigHierarchy h = rig.hierarchy();
        assertMatrix(pelvisIn, h.getGlobalTransform(h.findBone("pelvis"), new Trs()));
        rig.evaluate();
        LocalPose out = pose(skeleton);
        mapping.output(out);
        // the mover went ten along x from where it was, and took the root and everything under it along
        Matrix4f carried = new Matrix4f().translation(10f, 0f, 0f);
        assertMatrix(new Matrix4f(carried).mul(pelvisIn), new Trs().set(model(skeleton, out, 0)));
        assertMatrix(new Matrix4f(carried).mul(headIn), new Trs().set(model(skeleton, out, 2)));
    }

    @Test
    void initialTransformsCanComeFromTheSkeleton() {
        Skeleton skeleton = skeleton();
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .hierarchy(h -> {
                    RigBoneElement pelvis = h.addBone("pelvis", null, move(0f, 9f, 0f));
                    h.addBone("spine", pelvis, move(0f, 9f, 0f));
                    h.addBone("tail", pelvis, move(0f, 0f, -1f));
                })
                .build());
        rig.evaluate();
        Trs spine = new Trs();
        rig.hierarchy().getInitialGlobalTransform(rig.hierarchy().findBone("spine"), spine);
        assertEquals(18f, spine.translation.y, EPS);
        rig.setInitialTransformsFromSkeleton(skeleton);
        rig.evaluate();
        rig.hierarchy().getInitialGlobalTransform(rig.hierarchy().findBone("spine"), spine);
        assertEquals(1.5f, spine.translation.y, EPS);
        Trs tail = rig.hierarchy().getInitialLocalTransform(rig.hierarchy().findBone("tail"), new Trs());
        assertEquals(-1f, tail.translation.z, EPS, "a bone the skeleton does not have keeps the rig's own");
    }

    @Test
    void aConstructionCanLeaveTheCurrentPoseAlone() {
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .hierarchy(h -> h.addBone("arm", null, move(0f, 1f, 0f)))
                .build());
        rig.evaluate();
        RigHierarchy h = rig.hierarchy();
        h.setLocalTransform(h.findBone("arm"), move(5f, 5f, 5f), true);
        rig.setKeepCurrentTransformsThroughConstruction(true);
        rig.requestConstruction();
        rig.evaluate();
        assertEquals(5f, h.getLocalTransform(h.findBone("arm"), new Trs()).translation.x, EPS);
        rig.setKeepCurrentTransformsThroughConstruction(false);
        rig.requestConstruction();
        rig.evaluate();
        assertEquals(0f, h.getLocalTransform(h.findBone("arm"), new Trs()).translation.x, EPS);
    }

    /**
     * What is left alone is what somebody put into the rig: bones, the values of controls, curves. Where a
     * construction puts a null or a control's offset is the construction's business, and keeping the pose must not
     * put them back where they were before it ran.
     */
    @Test
    void whatAConstructionPlacesIsNotUndoneByKeepingThePose() {
        float[] place = {1f};
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .hierarchy(h -> {
                    h.addBone("arm", null, move(0f, 1f, 0f));
                    h.addNull("target", null, move(0f, 0f, 0f), false);
                    h.addControl("grip", null, new RigControlSettings(RigControlType.POSITION), null, null, null);
                    h.addCurve("Reach", 0f);
                })
                .logic(() -> new RigLogic() {
                    @Override
                    public void construction(RigContext context) {
                        RigHierarchy h = context.hierarchy();
                        h.setLocalTransform(h.findNull("target"), move(place[0], 0f, 0f), true);
                        h.setControlOffsetTransform(
                                h.findControl("grip"), RigTransformType.CURRENT_LOCAL, move(0f, place[0], 0f), true);
                    }
                })
                .build());
        rig.setKeepCurrentTransformsThroughConstruction(true);
        rig.evaluate();
        RigHierarchy h = rig.hierarchy();
        Trs read = new Trs();
        assertEquals(1f, h.getLocalTransform(h.findNull("target"), read).translation.x, EPS);

        // set from outside, as a host and an animator do
        h.setLocalTransform(h.findBone("arm"), move(5f, 5f, 5f), true);
        assertTrue(rig.setControlVector("grip", 0.5f, 0f, 0f));
        h.setCurveValue(h.findCurve("Reach"), 0.25f);
        place[0] = 2f;
        rig.requestConstruction();
        rig.evaluate();

        assertEquals(5f, h.getLocalTransform(h.findBone("arm"), read).translation.x, EPS, "the bone is kept");
        assertEquals(0.25f, h.getCurveValue(h.findCurve("Reach")), EPS, "and the curve");
        assertEquals(
                0.5f, h.getLocalTransform(h.findControl("grip"), read).translation.x, EPS, "and the control's value");
        assertEquals(
                2f,
                h.getLocalTransform(h.findNull("target"), read).translation.x,
                EPS,
                "the null is where this construction put it, not where the last one had");
        h.getControlOffsetTransform(h.findControl("grip"), RigTransformType.CURRENT_LOCAL, read);
        assertEquals(2f, read.translation.y, EPS, "and so is the control's offset");
    }

    // --------------------------------------------------------------------------------------------- the world

    @Test
    void rigSpaceAndWorldSpaceConvertBothWays() {
        ControlRig rig = new ControlRig(ControlRigDefinition.builder().build());
        RigContext context = rig.context();
        Trs stand = new Trs();
        stand.translation.set(10f, 64f, -5f);
        stand.rotation.rotateY((float) Math.toRadians(90f));
        stand.scale.set(2f);
        context.setToWorldTransform(stand);
        Matrix4f toWorld = stand.toMatrix(new Matrix4f());

        Vector3f p = new Vector3f(1f, 0f, 0f);
        Vector3f expected = toWorld.transformPosition(new Vector3f(p));
        assertEquals(0f, expected.distance(context.toWorldPosition(new Vector3f(p))), EPS);
        assertEquals(0f, p.distance(context.toRigPosition(context.toWorldPosition(new Vector3f(p)))), EPS);

        Vector3f d = context.toWorldDirection(new Vector3f(1f, 0f, 0f));
        assertEquals(0f, d.distance(new Vector3f(0f, 0f, -1f)), EPS, "a direction is turned and nothing else");
        assertEquals(0f, new Vector3f(1f, 0f, 0f).distance(context.toRigDirection(d)), EPS);

        Trs local = move(0f, 1f, 0f);
        local.rotation.rotateX(0.3f);
        Trs world = context.toWorld(local, new Trs());
        assertMatrix(new Matrix4f(toWorld).mul(local.toMatrix(new Matrix4f())), world);
        assertTrue(local.nearlyEquals(context.toRig(world, new Trs()), EPS));

        Quaternionf q = new Quaternionf().rotateX(0.3f);
        Quaternionf back = context.toRigRotation(context.toWorldRotation(new Quaternionf(q)));
        assertEquals(1f, Math.abs(q.dot(back)), EPS);
    }

    @Test
    void aFlatWorldStopsASphereOnItsFloor() {
        RigWorld world = RigWorld.flat(64f);
        RigWorld.Hit hit = new RigWorld.Hit();
        assertTrue(world.sweepSphere(new Vector3f(2f, 66f, 3f), new Vector3f(4f, 62f, 3f), 0.5f, hit));
        // the sphere's lowest point starts at 65.5 and ends at 61.5: it meets 64 three eighths of the way along
        assertEquals(64f, hit.location.y, EPS);
        assertEquals(2.75f, hit.location.x, EPS);
        assertEquals(1f, hit.normal.y, EPS);
        assertFalse(world.sweepSphere(new Vector3f(0f, 70f, 0f), new Vector3f(0f, 66f, 0f), 0.5f, hit), "stops short");
        assertFalse(world.sweepSphere(new Vector3f(0f, 60f, 0f), new Vector3f(0f, 70f, 0f), 0f, hit), "from below");
        assertFalse(RigWorld.NONE.sweepSphere(new Vector3f(0f, 70f, 0f), new Vector3f(0f, 0f, 0f), 0f, hit));
    }

    @Test
    void whatARigDrawsIsThereUntilTheNextEvaluation() {
        ControlRig rig = new ControlRig(ControlRigDefinition.builder()
                .logic(() -> new RigLogic() {
                    @Override
                    public void forwardsSolve(RigContext context) {
                        context.draw().line(new Vector3f(0f, 0f, 0f), new Vector3f(1f, 2f, 3f), 0xFF00FF00, 2f);
                        context.draw().point(new Vector3f(4f, 5f, 6f), 0xFFFF0000, 6f);
                    }
                })
                .build());
        rig.evaluate();
        rig.evaluate();
        RigDrawInterface draw = rig.context().draw();
        assertEquals(2, draw.instructionCount(), "cleared before each evaluation, not piling up");
        assertEquals(RigDrawInterface.Primitive.LINES, draw.primitive(0));
        assertEquals(2, draw.vertexCount(0));
        assertEquals(0xFF00FF00, draw.color(0));
        assertEquals(RigDrawInterface.Primitive.POINTS, draw.primitive(1));
        assertEquals(2, draw.firstVertex(1));
        assertEquals(5f, draw.vertices()[draw.firstVertex(1) * 3 + 1], EPS);
        draw.setEnabled(false);
        rig.evaluate();
        assertEquals(0, draw.instructionCount());
    }

    @Test
    void variablesAreTypedAndOwnTheirValues() {
        RigVariables.Layout layout = new RigVariables.Builder()
                .input("Speed", RigType.FLOAT, 2f)
                .input("Grounded", RigType.BOOL, true)
                .input("Target", RigType.VECTOR3, new Vector3f(1f, 2f, 3f))
                .input("Bone", ControlRigTypes.ELEMENT_KEY, RigElementKey.bone("head"))
                .local("Count", RigType.INT, null)
                .build();
        RigVariables variables = new RigVariables(layout);
        assertEquals(2f, variables.getFloat(variables.index("Speed")));
        assertTrue(variables.getBool(variables.index("Grounded")));
        assertEquals(0, variables.getInt(variables.index("Count")));
        Vector3f mine = new Vector3f(9f, 9f, 9f);
        int target = variables.index("Target");
        variables.set(target, mine);
        mine.set(0f);
        assertEquals(9f, variables.<Vector3f>get(target).x, "set by value: the caller's object is not kept");
        assertEquals(RigElementKey.bone("head"), variables.get(variables.index("Bone")));
        assertThrows(IllegalArgumentException.class, () -> variables.getFloat(target));
        assertThrows(IllegalArgumentException.class, () -> variables.set(target, "text"));
        assertEquals(-1, variables.index("Missing"));
        variables.reset();
        assertEquals(1f, variables.<Vector3f>get(target).x);
        assertFalse(layout.variables().get(4).isPublic());
        assertThrows(IllegalArgumentException.class, () -> new RigVariables.Builder()
                .input("A", RigType.FLOAT, null)
                .input("A", RigType.INT, null)
                .build());
    }
}
