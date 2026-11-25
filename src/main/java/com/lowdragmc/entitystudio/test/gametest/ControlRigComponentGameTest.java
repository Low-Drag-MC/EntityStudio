package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.FkRig;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.asset.Skeletons;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigComponent;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigLayer;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigs;
import com.lowdragmc.entitystudio.runtime.controlrig.RigMapping;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A Control Rig run by its component, with no blueprint (doc 70 §13.12), on a real entity driven as a frame drives
 * it: the bones posed, objects tied to elements both ways, lazy evaluation, the six events in their order, what a
 * script reads and sets, a rig that breaks, a rig swapped, and what goes back when it is switched off.
 *
 * <p>The entity is a server's, as every GameTest's is, and a test pumps its frame pass by hand: the rig runs here
 * because a frame was run, which no server does in the game. Where the test is that a server makes no rig, no frame is
 * run.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ControlRigComponentGameTest {

    private static final float EPS = 1e-3f;
    private static final int SPINE = 1;
    private static final ResourceLocation RIG =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "test/component_tracker");

    private ControlRigComponentGameTest() {}

    /**
     * Lifts the spine by its Lift variable and its Raise control, puts Holder a block over Target, counts its solves,
     * and on its own event Wave says it waved. With Break set it throws.
     */
    private static final class Tracker implements RigLogic {
        private final Trs scratch = new Trs();
        private final RigControlValue value = new RigControlValue();

        @Override
        public void forwardsSolve(RigContext context) {
            RigHierarchy hierarchy = context.hierarchy();
            RigVariables variables = context.variables();
            if (variables.getBool(variables.index("Break"))) {
                throw new IllegalStateException("asked to break");
            }
            RigBoneElement spine = hierarchy.findBone("spine");
            hierarchy.getLocalTransform(spine, scratch);
            RigControlElement raise = hierarchy.findControl("Raise");
            scratch.translation.y += variables.getFloat(variables.index("Lift"))
                    + hierarchy
                            .getControlValue(raise, RigControlValueType.CURRENT, value)
                            .getFloat();
            hierarchy.setLocalTransform(spine, scratch, true);
            hierarchy.getGlobalTransform(hierarchy.findNull("Target"), scratch);
            scratch.translation.y += 1f;
            hierarchy.setGlobalTransform(hierarchy.findNull("Holder"), scratch, true);
            int solves = variables.index("Solves");
            variables.setInt(solves, variables.getInt(solves) + 1);
        }

        @Override
        public boolean userEvent(String name, RigContext context) {
            if (!"Wave".equals(name)) {
                return false;
            }
            context.variables().setBool(context.variables().index("Waved"), true);
            return true;
        }
    }

    private static ControlRigDefinition tracker() {
        return ControlRigDefinition.builder()
                .importBonesOnBind()
                .hierarchy(controller -> {
                    controller.addNull("Target", null, null, false);
                    controller.addNull("Holder", null, null, false);
                    controller.addControl(
                            "Raise", null, new RigControlSettings(RigControlType.FLOAT), null, null, null);
                    controller.addControl(
                            "Aim", null, new RigControlSettings(RigControlType.POSITION), null, null, null);
                })
                .variables(declare -> declare.input("Lift", RigType.FLOAT, 0f)
                        .input("Break", RigType.BOOL, false)
                        .output("Solves", RigType.INT)
                        .output("Waved", RigType.BOOL))
                .userEvents("Wave")
                .logic(Tracker::new)
                .build();
    }

    private static void registerTracker() {
        if (ControlRigs.get(RIG.toString()) == null) {
            ControlRigs.register(RIG, tracker());
        }
    }

    /** What a test's prefab has: its root's component, and its objects by name. */
    private record Body(Pig pig, PrefabInstance tree, ControlRigComponent rig) {
        ESObject object(String name) {
            ESObject found = find(tree.root(), name);
            if (found == null) {
                throw new IllegalStateException("no object " + name);
            }
            return found;
        }

        private static ESObject find(ESObject from, String name) {
            if (name.equals(from.name())) {
                return from;
            }
            for (ESObject child : from.childObjects()) {
                ESObject found = find(child, name);
                if (found != null) {
                    return found;
                }
            }
            return null;
        }
    }

    /**
     * A pig carrying a prefab whose root runs the tracker on skeleton3's three bones (objects {@code root → spine →
     * arm} under it, the root bone named as such), and three objects beside them: {@code target} three blocks out,
     * {@code held} at the root and {@code half} a block behind it — not at the rig's origin, so that "where it would
     * be" cannot be mistaken for nothing. {@code rows} adds the mappings, by the objects' names.
     */
    private static Body body(GameTestHelper helper, Consumer<Template> rows) {
        registerTracker();
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        PrefabInstance tree = MoverPrefabs.giveBody(pig, ESMountFlags.CONTROL_ONLY, clipLibrary(), () -> {
            ESObject root = new ESObject();
            root.setName("prefab");
            ESObject rootBone = child(root, "root");
            ESObject spine = child(rootBone, "spine");
            ESObject arm = child(spine, "arm");
            ESObject target = child(root, "target");
            target.transform().localPosition(3f, 0f, 0f);
            child(root, "held");
            child(root, "half").transform().localPosition(0f, 0f, -1f);
            ControlRigComponent component = new ControlRigComponent();
            component.setControlRigRef(AssetRef.of(RIG.toString()));
            component.setSkeletonRef("s");
            root.addComponent(component);
            component.setBones(new ESObject[] {rootBone, spine, arm});
            component.setRootBone(rootBone);
            rows.accept(new Template(root, component));
            return root;
        });
        return new Body(pig, tree, tree.root().getComponent(ControlRigComponent.class));
    }

    private record Template(ESObject root, ControlRigComponent component) {
        void map(String object, RigElementKey element, RigMapping.Direction direction, Consumer<RigMapping> more) {
            RigMapping row = new RigMapping(Body.find(root, object), element, direction);
            more.accept(row);
            component.addMapping(row);
        }
    }

    private static ESObject child(ESObject parent, String name) {
        ESObject made = new ESObject();
        made.setName(name);
        parent.addChild(made);
        return made;
    }

    private static Vector3f inTree(ESObject object) {
        return object.transform().localToWorld().getTranslation(new Vector3f());
    }

    /** With no blueprint the rig poses the bones, taking what a script sets on it, and the bone objects follow. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRigRunsWithNoBlueprintAndPosesTheBones(GameTestHelper helper) {
        Body body = body(helper, rows -> {});
        frameThenTick(body.pig());
        ControlRig rig = body.rig().controlRig();
        assertTrue(helper, "the frame made the rig", rig != null);
        assertTrue(helper, "and it solved", body.rig().hasSolved());
        assertTrue(helper, "it poses the skeleton it names", body.rig().poseSkeleton() != null);
        assertTrue(
                helper,
                "with its bones imported from the skeleton",
                body.rig().doesElementExist("spine", RigElementType.BONE));
        body.rig().setVariableFloat("Lift", 2f);
        frameThenTick(body.pig());
        Matrix4f spine = body.rig().modelPose().matrix(SPINE);
        assertEq(helper, "the rig's work is in the pose", 2f, spine.m31(), EPS);
        assertTrue(
                helper,
                "the bone object is the pose's",
                body.object("spine").transform().isDrivenByPose());
        assertEq(helper, "and is drawn where the rig put it", 2f, inTree(body.object("spine")).y, EPS);
        assertEq(helper, "a bone it did not move stands where it did", 2f, inTree(body.object("arm")).y, EPS);
        helper.succeed();
    }

    /**
     * An input hands an element where an object is, an output puts an object where an element is (its offset in the
     * element's frame, a weight blending it from where it stands), and clearing the rows hands the objects back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void mappingsTieObjectsToElementsBothWays(GameTestHelper helper) {
        Body body = body(helper, template -> {
            template.map("target", RigElementKey.nul("Target"), RigMapping.Direction.INPUT, row -> {});
            template.map(
                    "held",
                    RigElementKey.nul("Holder"),
                    RigMapping.Direction.OUTPUT,
                    row -> row.setOffset(new Vector3f(0f, 0f, 0.5f), new Quaternionf(), new Vector3f(1f, 1f, 1f)));
            template.map("half", RigElementKey.nul("Holder"), RigMapping.Direction.OUTPUT, row -> row.setWeight(0.5f));
        });
        frameThenTick(body.pig());
        Vector3f held = inTree(body.object("held"));
        assertEq(helper, "the held object is a block over the target", 3f, held.x, EPS);
        assertEq(helper, "over it", 1f, held.y, EPS);
        assertEq(helper, "and out by its offset", 0.5f, held.z, EPS);
        Vector3f half = inTree(body.object("half"));
        assertEq(helper, "half the weight goes half way, from where it stands", 1.5f, half.x, EPS);
        assertEq(helper, "half way up", 0.5f, half.y, EPS);
        assertEq(helper, "and half way in from a block behind", -0.5f, half.z, EPS);
        assertTrue(
                helper,
                "an output object is posed, as a bone is",
                body.object("held").transform().isDrivenByPose());
        assertTrue(
                helper,
                "but not as one of the skeleton's",
                body.object("held").transform().jointSource() != body.rig());

        body.object("target").transform().localPosition(5f, 0f, 0f);
        frameThenTick(body.pig());
        assertEq(helper, "the input moved, and the output with it", 5f, inTree(body.object("held")).x, EPS);
        ControlRigComponent.ElementTransform target =
                body.rig().getSpaceTransform("Target", ControlRigComponent.Space.RIG);
        assertEq(helper, "the element is where the object is", 5f, target.location().x, EPS);

        body.rig().clearMappedElements();
        assertTrue(
                helper,
                "cleared, nothing poses it",
                !body.object("held").transform().isBoundToJoint());
        assertEq(helper, "and it is where its own transform says", 0f, inTree(body.object("held")).x, EPS);
        helper.succeed();
    }

    private static Body bodyWithRefusals(GameTestHelper helper) {
        return body(helper, template -> {
            template.map("prefab", RigElementKey.nul("Holder"), RigMapping.Direction.OUTPUT, row -> {});
            template.map("spine", RigElementKey.nul("Holder"), RigMapping.Direction.OUTPUT, row -> {});
            template.map("held", RigElementKey.nul("Holder"), RigMapping.Direction.OUTPUT, row -> {});
            template.map(
                    "held",
                    RigElementKey.nul("Holder"),
                    RigMapping.Direction.OUTPUT,
                    row -> row.setOffset(new Vector3f(9f, 9f, 9f), new Quaternionf(), new Vector3f(1f, 1f, 1f)));
            template.map("half", RigElementKey.nul("NoSuchNull"), RigMapping.Direction.OUTPUT, row -> {});
        });
    }

    /**
     * What an output cannot move is left alone: the object the rig stands on, a bone the skeleton poses, an object a
     * row above already moves; and a row naming an element the rig has not got moves nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anOutputLeavesAloneWhatItCannotMove(GameTestHelper helper) {
        Body body = bodyWithRefusals(helper);
        frameThenTick(body.pig());
        assertTrue(
                helper,
                "not the object the rig stands on",
                !body.tree().root().transform().isBoundToJoint());
        assertTrue(
                helper,
                "not a bone the skeleton poses",
                body.object("spine").transform().jointSource() == body.rig());
        assertEq(helper, "the first row moving an object wins", 0f, inTree(body.object("held")).x, EPS);
        assertEq(helper, "its own row's place", 1f, inTree(body.object("held")).y, EPS);
        assertEq(
                helper,
                "a row with no such element leaves its object where it stands",
                0f,
                inTree(body.object("half")).distance(0f, 0f, -1f),
                EPS);
        assertTrue(
                helper,
                "and the rig says so",
                body.rig().controlRig().context().messages().stream()
                        .anyMatch(message -> message.text().contains("NoSuchNull")));
        helper.succeed();
    }

    /**
     * A lazy rig solves when an input moved past a threshold since it last solved — a creep that adds up counts —
     * or when something was set on it, and not otherwise.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLazyRigSolvesWhenSomethingMoved(GameTestHelper helper) {
        Body body = body(helper, template -> {
            template.component().setLazyEvaluation(true);
            template.map("target", RigElementKey.nul("Target"), RigMapping.Direction.INPUT, row -> {});
        });
        int[] solves = {0};
        ControlRigComponent.ON_POST_FORWARDS_SOLVE.listen(body.rig(), heard -> solves[0]++);
        frameThenTick(body.pig());
        assertEq(helper, "it solves the first time", 1, solves[0]);
        frameThenTick(body.pig());
        assertEq(helper, "nothing moved, so it does not again", 1, solves[0]);
        ESObject target = body.object("target");
        target.transform().localPosition(3.0006f, 0f, 0f);
        frameThenTick(body.pig());
        assertEq(helper, "under the threshold it waits", 1, solves[0]);
        target.transform().localPosition(3.0012f, 0f, 0f);
        frameThenTick(body.pig());
        assertEq(helper, "a creep past it since the last solve counts", 2, solves[0]);
        body.rig().setControlFloat("Raise", 1f);
        frameThenTick(body.pig());
        assertEq(helper, "a script setting a control has it solve", 3, solves[0]);
        frameThenTick(body.pig());
        assertEq(helper, "once", 3, solves[0]);
        helper.succeed();
    }

    /**
     * A rig laid over this one's pose (doc 70 §13.13) is in the pose every frame, its keys changing, and out of it once
     * taken off; a lazy rig itself rests all the while, only the layer running.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLayerOverALazyRigIsPosedEveryFrameItIsOn(GameTestHelper helper) {
        Body body = body(helper, template -> template.component().setLazyEvaluation(true));
        int[] solves = {0};
        ControlRigComponent.ON_POST_FORWARDS_SOLVE.listen(body.rig(), heard -> solves[0]++);
        frameThenTick(body.pig());
        frameThenTick(body.pig());
        assertEq(helper, "lazy: once", 1, solves[0]);

        Skeleton skeleton = body.rig().poseSkeleton();
        ControlRigLayer layer =
                new ControlRigLayer(FkRig.definition(skeleton), skeleton, ControlRigLayer.Blend.ADDITIVE, 0);
        body.rig().addRigLayer(layer);
        float nan = Float.NaN;
        for (int frame = 1; frame <= 3; frame++) {
            layer.frame(new Trs(), RigWorld.NONE, 1f / 60f, 1f);
            layer.key("spine", new float[] {frame, nan, nan, nan, nan, nan, nan, nan, nan});
            frameThenTick(body.pig());
            assertEq(
                    helper,
                    "⭐ the layer's keys in the pose, frame by frame",
                    frame,
                    body.rig().modelPose().matrix(SPINE).m30(),
                    EPS);
            assertEq(helper, "and the bone object follows", frame, inTree(body.object("spine")).x, EPS);
        }
        assertEq(helper, "⭐ the rig itself rests while the layer runs", 1, solves[0]);

        body.rig().removeRigLayer(layer);
        frameThenTick(body.pig());
        assertEq(
                helper,
                "⭐ taken off, the rig's own pose again",
                0f,
                body.rig().modelPose().matrix(SPINE).m30(),
                EPS);
        frameThenTick(body.pig());
        assertEq(helper, "and not for taking it off either", 1, solves[0]);
        helper.succeed();
    }

    /** A rig not updated every frame still has a layer laid over its pose shown, and taken off. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLayerOverARigNotUpdatedEveryFrameIsShownAndTakenOff(GameTestHelper helper) {
        Body body = body(helper, rows -> {});
        frameThenTick(body.pig());
        body.rig().setUpdateRigOnTick(false);
        Skeleton skeleton = body.rig().poseSkeleton();
        ControlRigLayer layer =
                new ControlRigLayer(FkRig.definition(skeleton), skeleton, ControlRigLayer.Blend.ADDITIVE, 0);
        body.rig().addRigLayer(layer);
        float nan = Float.NaN;
        layer.frame(new Trs(), RigWorld.NONE, 1f / 60f, 1f);
        layer.key("spine", new float[] {2f, nan, nan, nan, nan, nan, nan, nan, nan});
        frameThenTick(body.pig());
        assertEq(helper, "⭐ laid on", 2f, body.rig().modelPose().matrix(SPINE).m30(), EPS);
        body.rig().removeRigLayer(layer);
        frameThenTick(body.pig());
        assertEq(helper, "⭐ taken off", 0f, body.rig().modelPose().matrix(SPINE).m30(), EPS);
        helper.succeed();
    }

    /** The six events, in the order of a frame; then a frame's two alone; then a start over's four. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itsEventsGoOutInTheOrderOfAFrame(GameTestHelper helper) {
        Body body = body(helper, rows -> {});
        List<String> heard = new ArrayList<>();
        for (var event : ControlRigComponent.events()) {
            event.listen(
                    body.rig(),
                    component -> heard.add(event.id().substring(event.id().indexOf('/') + 1)));
        }
        frameThenTick(body.pig());
        assertEq(
                helper,
                "a first frame",
                List.of(
                        "pre_initialize",
                        "post_initialize",
                        "pre_construction",
                        "post_construction",
                        "pre_forwards_solve",
                        "post_forwards_solve"),
                heard);
        heard.clear();
        frameThenTick(body.pig());
        assertEq(helper, "a frame", List.of("pre_forwards_solve", "post_forwards_solve"), heard);
        heard.clear();
        body.rig().initialize();
        assertEq(helper, "started over", List.of("pre_initialize", "post_initialize"), heard);
        heard.clear();
        frameThenTick(body.pig());
        assertEq(
                helper,
                "and built again before it solves",
                List.of("pre_construction", "post_construction", "pre_forwards_solve", "post_forwards_solve"),
                heard);
        helper.succeed();
    }

    /** What a script reads and sets on the rig, through the component, in each space. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptReadsAndSetsTheRig(GameTestHelper helper) {
        Body body = body(helper, template -> {
            template.component().setResetTransformBeforeTick(false);
            template.map("target", RigElementKey.nul("Target"), RigMapping.Direction.INPUT, row -> {});
        });
        frameThenTick(body.pig());
        ControlRigComponent rig = body.rig();
        assertTrue(
                helper,
                "its elements by kind",
                rig.getElementNames(RigElementType.NULL).containsAll(List.of("Target", "Holder"))
                        && rig.getElementNames(RigElementType.BONE).containsAll(List.of("root", "spine", "arm")));
        assertTrue(helper, "and none it has not got", !rig.doesElementExist("Nothing", RigElementType.NULL));

        rig.setControlFloat("Raise", 1.5f);
        assertEq(helper, "a float control", 1.5f, rig.getControlFloat("Raise"), EPS);
        assertEq(helper, "read as another type, nothing", 0, rig.getControlInt("Raise"));
        rig.setControlBool("Raise", true);
        assertEq(helper, "set as another type, untouched", 1.5f, rig.getControlFloat("Raise"), EPS);

        rig.setControlPosition("Aim", new Vector3f(1f, 2f, 3f), ControlRigComponent.Space.LOCAL);
        assertEq(
                helper,
                "a position control",
                2f,
                rig.getControlPosition("Aim", ControlRigComponent.Space.LOCAL).y,
                EPS);
        rig.setControlOffset(
                "Aim",
                new Vector3f(0f, 1f, 0f),
                new Vector3f(),
                new Vector3f(1f, 1f, 1f),
                ControlRigComponent.Space.RIG);
        assertEq(
                helper,
                "moved with its offset in the rig",
                3f,
                rig.getControlPosition("Aim", ControlRigComponent.Space.RIG).y,
                EPS);
        assertEq(
                helper,
                "its value as it was",
                2f,
                rig.getControlPosition("Aim", ControlRigComponent.Space.LOCAL).y,
                EPS);
        assertEq(
                helper,
                "the offset as set",
                1f,
                rig.getControlOffset("Aim", ControlRigComponent.Space.RIG).location().y,
                EPS);
        rig.setControlPosition("Aim", new Vector3f(0f, 5f, 0f), ControlRigComponent.Space.RIG);
        assertEq(
                helper,
                "set in the rig's space, it is there",
                5f,
                rig.getControlPosition("Aim", ControlRigComponent.Space.RIG).y,
                EPS);
        assertEq(
                helper,
                "its value is what puts it there",
                4f,
                rig.getControlPosition("Aim", ControlRigComponent.Space.LOCAL).y,
                EPS);

        rig.setVariableFloat("Lift", 2f);
        assertEq(helper, "an input variable", 2f, rig.getVariableFloat("Lift"), EPS);
        int solves = rig.getVariableInt("Solves");
        assertTrue(helper, "an output variable is read", solves >= 1);
        rig.setVariableInt("Solves", 99);
        assertEq(helper, "and not set from outside", solves, rig.getVariableInt("Solves"));

        assertTrue(helper, "its own event runs", rig.executeEvent("Wave"));
        assertTrue(helper, "and did its work", rig.getVariableBool("Waved"));
        assertTrue(helper, "an event it has not got does not", !rig.executeEvent("NoSuchEvent"));

        rig.setBoneTransform(
                "arm",
                new Vector3f(0f, 0f, 4f),
                new Vector3f(),
                new Vector3f(1f, 1f, 1f),
                ControlRigComponent.Space.LOCAL,
                0.5f,
                true);
        assertEq(
                helper,
                "a bone set at half weight goes half way",
                2f,
                rig.getBoneTransform("arm", ControlRigComponent.Space.LOCAL).location().z,
                EPS);
        var world = rig.getBoneTransform("root", ControlRigComponent.Space.WORLD);
        var prefab = rig.getBoneTransform("root", ControlRigComponent.Space.PREFAB);
        assertEq(helper, "a bone in the prefab is where the root is", 0f, prefab.location().y, EPS);
        assertEq(
                helper,
                "and in the world where the body stands",
                (float) body.pig().position().y,
                world.location().y,
                0.05f);

        assertEq(
                helper,
                "a null in the rig's space",
                3f,
                rig.getSpaceTransform("Target", ControlRigComponent.Space.RIG).location().x,
                EPS);
        rig.setInitialSpaceTransform(
                "Holder",
                new Vector3f(7f, 0f, 0f),
                new Vector3f(),
                new Vector3f(1f, 1f, 1f),
                ControlRigComponent.Space.RIG);
        assertEq(
                helper,
                "and where one starts out",
                7f,
                rig.getInitialSpaceTransform("Holder", ControlRigComponent.Space.RIG)
                        .location()
                        .x,
                EPS);

        frameThenTick(body.pig());
        assertEq(
                helper,
                "the rig solved with what was set",
                3.5f,
                rig.modelPose().matrix(SPINE).m31(),
                0.05f);
        assertTrue(helper, "and its clock runs", rig.getAbsoluteTime() > 0f);
        helper.succeed();
    }

    /** A rig that throws stops, the pose as it was; started over with the cause gone, it runs again. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRigThatBreaksStopsUntilItIsStartedOver(GameTestHelper helper) {
        Body body = body(helper, rows -> {});
        int[] solves = {0};
        ControlRigComponent.ON_POST_FORWARDS_SOLVE.listen(body.rig(), heard -> solves[0]++);
        frameThenTick(body.pig());
        body.rig().setVariableFloat("Lift", 1f);
        frameThenTick(body.pig());
        assertEq(helper, "it ran", 2, solves[0]);
        body.rig().setVariableBool("Break", true);
        body.rig().setVariableFloat("Lift", 5f);
        frameThenTick(body.pig());
        assertTrue(helper, "it broke", body.rig().controlRig().hasFailed());
        assertEq(helper, "and said nothing of a solve", 2, solves[0]);
        assertEq(
                helper,
                "the pose is the one before",
                1f,
                body.rig().modelPose().matrix(SPINE).m31(),
                EPS);
        frameThenTick(body.pig());
        assertEq(helper, "it stays stopped", 2, solves[0]);
        body.rig().setVariableBool("Break", false);
        body.rig().initialize();
        frameThenTick(body.pig());
        assertEq(helper, "started over, it runs", 3, solves[0]);
        assertEq(
                helper,
                "with what was set on it kept",
                5f,
                body.rig().modelPose().matrix(SPINE).m31(),
                EPS);
        helper.succeed();
    }

    /** Another rig named is made new; one nobody registered moves nothing; switched off, everything goes back. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anotherRigIsMadeNewAndSwitchedOffEverythingGoesBack(GameTestHelper helper) {
        Body body = body(
                helper,
                template -> template.map("held", RigElementKey.nul("Holder"), RigMapping.Direction.OUTPUT, row -> {}));
        frameThenTick(body.pig());
        ControlRig first = body.rig().controlRig();
        body.rig().setControlRigAsset("es:test/no_such_rig");
        frameThenTick(body.pig());
        assertTrue(helper, "a rig nobody registered is none", body.rig().controlRig() == null);
        body.rig().setControlRigAsset(RIG.toString());
        frameThenTick(body.pig());
        ControlRig again = body.rig().controlRig();
        assertTrue(helper, "named again, it is made new", again != null && again != first);

        body.rig().setEnabled(false);
        assertTrue(
                helper,
                "switched off, the bones are its no more",
                !body.object("spine").transform().isBoundToJoint());
        assertTrue(
                helper,
                "nor the objects it moved",
                !body.object("held").transform().isBoundToJoint());
        body.rig().setEnabled(true);
        assertTrue(
                helper,
                "and back on, they are again",
                body.object("held").transform().isBoundToJoint());
        helper.succeed();
    }

    /**
     * A server makes no rig: with no frame pass, nothing is made for a script to read or set, while the bones and the
     * output objects are bound as every pose source binds them there.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aServerMakesNoRigOfItsOwn(GameTestHelper helper) {
        Body body = body(
                helper,
                template -> template.map("held", RigElementKey.nul("Holder"), RigMapping.Direction.OUTPUT, row -> {}));
        body.rig().setControlFloat("Raise", 3f);
        assertEq(helper, "nothing set", 0f, body.rig().getControlFloat("Raise"), EPS);
        assertTrue(
                helper,
                "nothing listed",
                body.rig().getElementNames(RigElementType.BONE).isEmpty());
        assertTrue(helper, "no rig made", body.rig().controlRig() == null);
        assertTrue(
                helper, "the bones are bound", body.object("spine").transform().isBoundToJoint());
        assertTrue(
                helper, "and the output object", body.object("held").transform().isBoundToJoint());
        assertTrue(
                helper,
                "with nothing posing them",
                !body.object("held").transform().isDrivenByPose());
        helper.succeed();
    }

    /** A row is saved and read back whole, and a copy with new ids points its rows at its own objects. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRowIsSavedWholeAndACopyPointsAtItsOwnObjects(GameTestHelper helper) {
        RigMapping row = new RigMapping(null, RigElementKey.control("Hand"), RigMapping.Direction.INPUT)
                .setOffset(new Vector3f(1f, 2f, 3f), new Quaternionf().rotateY(0.5f), new Vector3f(2f, 2f, 2f))
                .setWeight(0.25f);
        RigMapping back = RigMapping.CODEC
                .parse(
                        JsonOps.INSTANCE,
                        RigMapping.CODEC.encodeStart(JsonOps.INSTANCE, row).getOrThrow())
                .getOrThrow();
        assertEq(helper, "its element", RigElementKey.control("Hand"), back.element());
        assertEq(helper, "its direction", RigMapping.Direction.INPUT, back.direction());
        assertEq(helper, "its offset", 2f, back.offsetPosition().y(), EPS);
        assertEq(
                helper,
                "turned",
                row.offsetRotation().y(),
                back.offsetRotation().y(),
                EPS);
        assertEq(helper, "scaled", 2f, back.offsetScale().x(), EPS);
        assertEq(helper, "its weight", 0.25f, back.weight(), EPS);

        Body body = body(
                helper,
                template -> template.map("held", RigElementKey.nul("Holder"), RigMapping.Direction.OUTPUT, row2 -> {}));
        ESObject copy = body.tree().root().copyWithNewIds();
        ControlRigComponent copied = copy.getComponent(ControlRigComponent.class);
        ESObject held = Body.find(copy, "held");
        assertTrue(helper, "the copy has the row", copied.mappings().size() == 1);
        assertTrue(
                helper,
                "pointing at its own object, not the original's",
                copied.mappings().getFirst().object().resolve(copy) == held && held != body.object("held"));
        helper.succeed();
    }

    /**
     * Each event's handler may use the component as its event is for — read the rig, set its initial transforms, take
     * the skeleton's — and a call that would go round (Update in a solve event, Initialize in an initialize event) is
     * refused rather than recursing until the stack gives out.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void handlersUseTheComponentAndNothingGoesRound(GameTestHelper helper) {
        Body body = body(helper, rows -> {});
        ControlRigComponent rig = body.rig();
        int[] heard = new int[6];
        ControlRigComponent.ON_PRE_INITIALIZE.listen(rig, c -> {
            heard[0]++;
            c.setBoneInitialTransformsFromSkeleton();
            c.getElementNames(RigElementType.BONE);
        });
        ControlRigComponent.ON_POST_INITIALIZE.listen(rig, c -> {
            heard[1]++;
            c.initialize();
        });
        ControlRigComponent.ON_PRE_CONSTRUCTION.listen(rig, c -> {
            heard[2]++;
            c.setInitialSpaceTransform(
                    "Holder",
                    new Vector3f(7f, 0f, 0f),
                    new Vector3f(),
                    new Vector3f(1f, 1f, 1f),
                    ControlRigComponent.Space.RIG);
            c.getControlFloat("Raise");
        });
        ControlRigComponent.ON_POST_CONSTRUCTION.listen(rig, c -> heard[3]++);
        ControlRigComponent.ON_PRE_FORWARDS_SOLVE.listen(rig, c -> {
            heard[4]++;
            c.update(0f);
            c.setVariableFloat("Lift", 3f);
        });
        ControlRigComponent.ON_POST_FORWARDS_SOLVE.listen(rig, c -> {
            heard[5]++;
            c.update(0f);
        });
        frameThenTick(body.pig());
        assertEq(
                helper,
                "each event once",
                List.of(1, 1, 1, 1, 1, 1),
                List.of(heard[0], heard[1], heard[2], heard[3], heard[4], heard[5]));
        assertTrue(helper, "the rig was made and solved", rig.hasSolved());
        assertEq(
                helper,
                "an initial transform set before the construction is what it built from",
                7f,
                rig.getInitialSpaceTransform("Holder", ControlRigComponent.Space.RIG)
                        .location()
                        .x,
                EPS);
        assertEq(
                helper,
                "what the Pre Forwards Solve handler set, this solve used",
                3f,
                rig.modelPose().matrix(SPINE).m31(),
                EPS);
        assertTrue(
                helper, "the skeleton's initial transforms are taken from now on", rig.initialTransformsFromSkeleton());
        helper.succeed();
    }

    /** A Pre Forwards Solve handler setting the rig every frame does not keep a lazy rig solving when nothing moves. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatASolveEventSetsIsForThatSolve(GameTestHelper helper) {
        Body body = body(helper, template -> template.component().setLazyEvaluation(true));
        int[] solves = {0};
        ControlRigComponent.ON_PRE_FORWARDS_SOLVE.listen(body.rig(), c -> c.setControlFloat("Raise", 1f));
        ControlRigComponent.ON_POST_FORWARDS_SOLVE.listen(body.rig(), c -> solves[0]++);
        frameThenTick(body.pig());
        frameThenTick(body.pig());
        frameThenTick(body.pig());
        assertEq(helper, "solved once, the handler's value with it", 1, solves[0]);
        assertEq(
                helper, "raised by it", 1f, body.rig().modelPose().matrix(SPINE).m31(), EPS);
        helper.succeed();
    }

    /**
     * Review R1: with the bones reset every frame (the default), what a Pre Forwards Solve handler sets is what the
     * rig solves from: a bone the rig does not drive stays where the handler put it, and a control an input also
     * writes holds the handler's value, as the reset and the inputs come before the event.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatAPreSolveHandlerSetsIsNotResetOrOverwritten(GameTestHelper helper) {
        Body body = body(
                helper,
                template ->
                        template.map("target", RigElementKey.control("Raise"), RigMapping.Direction.INPUT, row -> {}));
        ControlRigComponent rig = body.rig();
        assertTrue(helper, "the bones are reset every frame", rig.resetsTransformBeforeTick());
        frameThenTick(body.pig());
        assertEq(helper, "the input alone raises the spine by the target's x", 3f, spineY(body), EPS);

        ControlRigComponent.ON_PRE_FORWARDS_SOLVE.listen(rig, c -> {
            c.setBoneTransform(
                    "arm",
                    new Vector3f(0f, 0f, 4f),
                    new Vector3f(),
                    new Vector3f(1f, 1f, 1f),
                    ControlRigComponent.Space.LOCAL,
                    1f,
                    true);
            c.setControlFloat("Raise", 1f);
        });
        frameThenTick(body.pig());
        assertEq(
                helper,
                "⭐ the bone the handler set is where it put it",
                4f,
                rig.getBoneTransform("arm", ControlRigComponent.Space.LOCAL).location().z,
                EPS);
        assertEq(helper, "and posed there", 4f, rig.modelPose().matrix(2).m32(), EPS);
        assertEq(helper, "⭐ the rig solved with the handler's value, not the input's", 1f, spineY(body), EPS);
        helper.succeed();
    }

    private static float spineY(Body body) {
        return body.rig().modelPose().matrix(SPINE).m31();
    }

    private static final ResourceLocation OTHER_RIG =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "test/component_tracker_other");

    /**
     * Review R2: Initialize on a rig not made yet makes it, which sends the two initialize events, and sends them no
     * second time.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void initializeOnARigNotMadeYetSaysSoOnce(GameTestHelper helper) {
        if (ControlRigs.get(OTHER_RIG.toString()) == null) {
            ControlRigs.register(OTHER_RIG, tracker());
        }
        Body body = body(helper, rows -> {});
        frameThenTick(body.pig());
        ControlRig first = body.rig().controlRig();
        int[] heard = new int[2];
        ControlRigComponent.ON_PRE_INITIALIZE.listen(body.rig(), c -> heard[0]++);
        ControlRigComponent.ON_POST_INITIALIZE.listen(body.rig(), c -> heard[1]++);
        body.rig().setControlRigAsset(OTHER_RIG.toString());
        body.rig().initialize();
        ControlRig made = body.rig().currentRig();
        assertTrue(helper, "the rig named was made by it", made != null && made != first);
        assertEq(helper, "⭐ each initialize event once", List.of(1, 1), List.of(heard[0], heard[1]));
        body.rig().initialize();
        assertEq(helper, "and once more for a rig already made", List.of(2, 2), List.of(heard[0], heard[1]));
        helper.succeed();
    }

    /** With no rig any more, the bones go back to the reference pose and the output objects to their own places. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withNoRigWhatItPosedGoesBack(GameTestHelper helper) {
        Body body = body(
                helper,
                template -> template.map("held", RigElementKey.nul("Holder"), RigMapping.Direction.OUTPUT, row -> {}));
        frameThenTick(body.pig());
        body.rig().setVariableFloat("Lift", 2f);
        frameThenTick(body.pig());
        assertEq(helper, "posed by the rig", 2f, inTree(body.object("spine")).y, EPS);
        assertEq(helper, "and the output put by it", 1f, inTree(body.object("held")).y, EPS);
        body.rig().setControlRigAsset("");
        frameThenTick(body.pig());
        assertTrue(helper, "no rig", body.rig().controlRig() == null);
        assertEq(helper, "the bone back in the reference pose", 0f, inTree(body.object("spine")).y, EPS);
        assertEq(helper, "the output object back where it stands", 0f, inTree(body.object("held")).y, EPS);
        helper.succeed();
    }

    private static final String SKELETON_B = "estest:rig_component/reversed";

    /**
     * Another skeleton named finds the bones again by the new one's joints, under the root bone — not by the skeleton
     * the frame resolved before, whose joint order the bones would otherwise be saved in.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anotherSkeletonFindsTheBonesByItsOwnJoints(GameTestHelper helper) {
        Skeletons.unregister(SKELETON_B);
        Skeletons.register(
                SKELETON_B,
                new Skeleton(
                        new Joint[] {new Joint("root", -1), new Joint("arm", 0), new Joint("spine", 0)},
                        new LocalPose(3)));
        Body body = body(helper, rows -> {});
        frameThenTick(body.pig());
        assertTrue(helper, "the frame resolved the first skeleton", body.rig().poseSkeleton() != null);
        body.rig().setSkeletonRef(SKELETON_B);
        ESObject second = body.rig().bones()[1].resolve(body.tree().root());
        assertTrue(
                helper,
                "joint 1 is the new skeleton's arm, not the old one's spine: "
                        + (second == null ? null : second.name()),
                second == body.object("arm"));
        Skeletons.unregister(SKELETON_B);
        helper.succeed();
    }
}
