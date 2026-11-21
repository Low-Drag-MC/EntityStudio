package com.lowdragmc.entitystudio.core.controlrig.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlAnimationType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlVisibility;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementWeight;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigMultiParentElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformType;
import com.lowdragmc.entitystudio.core.controlrig.units.RigDynamicHierarchyUnits.SwitchParentMode;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.BoolRef;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigColor;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

/**
 * The nodes that change which elements a rig has and what hangs under what, called as the methods they are from
 * inside a rig's construction; the ones that make a control or a channel, which are families, run as a graph does.
 * The rig: a root one up with an arm one along x from it.
 */
class RigDynamicHierarchyUnitsTest {

    private static final RigElementKey ROOT = RigElementKey.bone("root");
    private static final RigElementKey ARM = RigElementKey.bone("arm");
    private static final RigElementKey MISSING = RigElementKey.bone("no such bone");
    private static final RigElementKey NONE = RigElementKey.NONE;

    private static Trs move(float x, float y, float z) {
        Trs t = new Trs();
        t.translation.set(x, y, z);
        return t;
    }

    private static void near(float x, float y, float z, Vector3fc actual) {
        assertTrue(
                actual.distance(x, y, z) < 1e-4f, () -> "expected (" + x + ", " + y + ", " + z + ") but was " + actual);
    }

    private static ControlRigDefinition.Builder arm() {
        return ControlRigDefinition.builder().hierarchy(h -> {
            var root = h.addBone("root", null, move(0f, 1f, 0f));
            h.addBone("arm", root, move(1f, 0f, 0f));
        });
    }

    private static ControlRig rig(
            ControlRigDefinition.Builder definition, Consumer<RigContext> construction, Consumer<RigContext> solve) {
        ControlRig rig = new ControlRig(definition
                .logic(() -> new RigLogic() {
                    @Override
                    public void construction(RigContext context) {
                        construction.accept(context);
                    }

                    @Override
                    public void forwardsSolve(RigContext context) {
                        solve.accept(context);
                    }
                })
                .build());
        rig.evaluate();
        assertFalse(rig.hasFailed());
        return rig;
    }

    private static ControlRig constructing(Consumer<RigContext> construction) {
        return rig(arm(), construction, context -> {});
    }

    private static Vector3f global(RigHierarchy h, RigElementKey key) {
        return new Vector3f(h.getGlobalTransform(h.findTransform(key), new Trs()).translation);
    }

    private static List<String> said(ControlRig rig) {
        return rig.context().messages().stream().map(RigContext.Message::text).toList();
    }

    private static RigArray keys(RigElementKey... keys) {
        RigArray array = new RigArray(RigElementKey.TYPE);
        for (RigElementKey key : keys) {
            array.add(key);
        }
        return array;
    }

    private static List<RigElementKey> list(RigArray array) {
        List<RigElementKey> list = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            list.add(array.get(i));
        }
        return list;
    }

    private static RigArray weights(float... each) {
        RigArray array = new RigArray(RigType.VECTOR3);
        for (float weight : each) {
            array.add(new Vector3f(weight));
        }
        return array;
    }

    // ------------------------------------------------------------------------------------------------ making

    @Test
    void elementsAreMadeWhileTheRigIsConstructedAndOnlyThen() {
        ControlRig rig = rig(
                arm(),
                context -> {
                    RigHierarchy h = context.hierarchy();
                    RigElementKey extra = RigDynamicHierarchyUnits.spawnBone(
                            ROOT, "extra", move(0f, 0f, 2f), RigSpace.LOCAL, context);
                    assertEquals(RigElementKey.bone("extra"), extra);
                    near(0f, 1f, 2f, global(h, extra));
                    // a name taken gets a number on the end
                    assertEquals(
                            RigElementKey.bone("extra_2"),
                            RigDynamicHierarchyUnits.spawnBone(ROOT, "extra", new Trs(), RigSpace.LOCAL, context));

                    RigElementKey goal = RigDynamicHierarchyUnits.spawnNull(
                            NONE, "goal", move(3f, 3f, 3f), RigSpace.GLOBAL, context);
                    assertEquals(RigElementKey.nul("goal"), goal);
                    near(3f, 3f, 3f, global(h, goal));
                    assertNull(h.findTransform(goal).firstParent());
                    // put in the rig's space under the arm, which is at (1, 1, 0)
                    RigElementKey tip =
                            RigDynamicHierarchyUnits.spawnNull(ARM, "tip", move(5f, 5f, 5f), RigSpace.GLOBAL, context);
                    near(5f, 5f, 5f, global(h, tip));
                    near(4f, 4f, 5f, h.getLocalTransform(h.findTransform(tip), new Trs()).translation);
                    assertSame(h.findTransform(ARM), h.findTransform(tip).firstParent());

                    RigElementKey grip = RigDynamicHierarchyUnits.spawnSocket(
                            ARM, "grip", move(0f, 1f, 0f), RigSpace.LOCAL, context);
                    assertEquals(RigElementKey.socket("grip"), grip);
                    near(1f, 2f, 0f, global(h, grip));

                    assertEquals(
                            NONE,
                            RigDynamicHierarchyUnits.spawnBone(MISSING, "lost", new Trs(), RigSpace.LOCAL, context));
                    assertFalse(h.contains(RigElementKey.bone("lost")));
                },
                context -> {
                    RigHierarchy h = context.hierarchy();
                    int size = h.size();
                    assertEquals(
                            NONE, RigDynamicHierarchyUnits.spawnBone(ROOT, "late", new Trs(), RigSpace.LOCAL, context));
                    assertEquals(
                            NONE, RigDynamicHierarchyUnits.spawnNull(ROOT, "late", new Trs(), RigSpace.LOCAL, context));
                    assertFalse(RigDynamicHierarchyUnits.removeItem(ARM, context));
                    RigDynamicHierarchyUnits.reset(context);
                    RigDynamicHierarchyUnits.setDefaultParent(ARM, RigElementKey.nul("goal"), context);
                    assertEquals(size, h.size());
                    assertTrue(h.contains(RigElementKey.nul("tip")), "what the construction made is still there");
                    assertSame(h.findTransform(ROOT), h.findTransform(ARM).firstParent());
                });
        assertEquals(
                List.of(
                        "Spawn Bone: the rig has no " + MISSING + " to hang it under",
                        "Spawn Bone: elements are only made while the rig is constructed",
                        "Spawn Null: elements are only made while the rig is constructed",
                        "Remove Item: elements are only made while the rig is constructed",
                        "Reset Hierarchy: elements are only made while the rig is constructed",
                        "Set Default Parent: elements are only made while the rig is constructed"),
                said(rig));
        // constructed again, the rig starts from what was authored and the same names are given
        rig.requestConstruction();
        rig.evaluate();
        assertTrue(rig.hierarchy().contains(RigElementKey.bone("extra_2")));
        assertFalse(rig.hierarchy().contains(RigElementKey.bone("extra_3")));
    }

    @Test
    void aConstructionMakesOnlySoManyElements() {
        List<RigElementKey> made = new ArrayList<>();
        ControlRig rig = rig(
                arm().proceduralElementLimit(3),
                context -> {
                    for (int i = 0; i < 5; i++) {
                        made.add(RigDynamicHierarchyUnits.spawnNull(ROOT, "n", new Trs(), RigSpace.LOCAL, context));
                    }
                },
                context -> {});
        assertEquals(
                List.of(RigElementKey.nul("n"), RigElementKey.nul("n_2"), RigElementKey.nul("n_3"), NONE, NONE), made);
        assertEquals(5, rig.hierarchy().size());
        assertEquals(List.of("Spawn Null: the construction has made as many elements as it may (3)"), said(rig));
    }

    @Test
    void elementsAreRemovedTheRigPutBackAndASkeletonsBonesTakenIn() {
        Joint[] joints = {new Joint("pelvis", -1), new Joint("spine", 0), new Joint("root", -1)};
        LocalPose bind = new LocalPose(3);
        bind.setTranslation(0, 0f, 2f, 0f);
        bind.setTranslation(1, 0f, 0.5f, 0f);
        bind.setTranslation(2, 0f, 7f, 0f);
        Skeleton skeleton = new Skeleton(joints, bind);
        List<RigElementKey> imported = new ArrayList<>();
        ControlRig rig = new ControlRig(arm().logic(() -> new RigLogic() {
                    @Override
                    public void construction(RigContext context) {
                        RigHierarchy h = context.hierarchy();
                        assertTrue(RigDynamicHierarchyUnits.removeItem(ARM, context));
                        assertFalse(RigDynamicHierarchyUnits.removeItem(ARM, context));
                        assertFalse(h.contains(ARM));
                        RigDynamicHierarchyUnits.spawnNull(ROOT, "made", new Trs(), RigSpace.LOCAL, context);
                        // back to how the construction found it: the arm again, and no null
                        RigDynamicHierarchyUnits.reset(context);
                        assertTrue(h.contains(ARM));
                        assertFalse(h.contains(RigElementKey.nul("made")));
                        assertEquals(2, h.size());

                        RigArray items = new RigArray(RigElementKey.TYPE);
                        RigDynamicHierarchyUnits.importSkeleton(items, context);
                        imported.clear();
                        imported.addAll(list(items));
                    }
                })
                .build());
        rig.evaluate();
        assertEquals(List.of(), imported, "no skeleton yet");
        assertEquals(List.of("Import Skeleton: the rig is not working on a skeleton"), said(rig));
        rig.bind(skeleton);
        rig.evaluate();
        assertFalse(rig.hasFailed());
        assertEquals(List.of(RigElementKey.bone("pelvis"), RigElementKey.bone("spine"), ROOT), imported);
        RigHierarchy h = rig.hierarchy();
        near(0f, 2.5f, 0f, global(h, RigElementKey.bone("spine")));
        // a bone the rig had already is put where the skeleton has it, and what hung under it still does
        near(0f, 7f, 0f, global(h, ROOT));
        near(1f, 7f, 0f, global(h, ARM));
        assertEquals(4, h.size());
    }

    // ---------------------------------------------------------------------------------------------- controls

    @Test
    void aControlIsMadeOfTheKindItsValueIsAndAsItsSettingsSay() {
        RigGraphBuilder g = new RigGraphBuilder();
        // a number kept between 0 and 10, resting two above the root
        var dialSettings = g.unit(RigControlSettingsUnits.LIMITS, RigType.FLOAT)
                .in(
                        "settings",
                        g.unit("control.settings.make")
                                .set("controlType", RigControlType.FLOAT)
                                .set("displayName", "Dial")
                                .out("settings"))
                .set("minimum", 0f)
                .set("maximum", 10f);
        var dial = g.unit(RigDynamicHierarchyUnits.SPAWN_CONTROL, RigType.FLOAT)
                .set("parent", ROOT)
                .set("name", "dial")
                .set("offsetTransform", move(0f, 2f, 0f))
                .set("initialValue", 4f)
                .in("settings", dialSettings.out("result"));
        // a place given in the rig's space, resting at a place given in the rig's space
        var aim = g.unit(RigDynamicHierarchyUnits.SPAWN_CONTROL, RigType.VECTOR3)
                .set("parent", ROOT)
                .set("name", "aim")
                .set("offsetTransform", move(5f, 5f, 5f))
                .set("offsetSpace", RigSpace.GLOBAL)
                .set("initialValue", new Vector3f(6f, 5f, 5f))
                .set("initialSpace", RigSpace.GLOBAL);
        // angles rather than a place, because its settings say so; turned in another order
        var turnSettings = g.unit("control.settings.rotation_order")
                .in(
                        "settings",
                        g.unit("control.settings.make")
                                .set("controlType", RigControlType.ROTATOR)
                                .out("settings"))
                .set("order", EulerRotationOrder.ZYX);
        var turn = g.unit(RigDynamicHierarchyUnits.SPAWN_CONTROL, RigType.VECTOR3)
                .set("name", "turn")
                .set("initialValue", new Vector3f(0f, 370f, 0f))
                .in("settings", turnSettings.out("result"));
        // a transform, drawn as a green box off to one side, only to look at, with one of its numbers limited
        var handSettings = g.unit("control.settings.limit_enabled")
                .in(
                        "settings",
                        g.unit("control.settings.shape")
                                .in(
                                        "settings",
                                        g.unit("control.settings.make")
                                                .set("animationType", RigControlAnimationType.VISUAL_CUE)
                                                .out("settings"))
                                .set("name", "Box")
                                .set("color", new RigColor(0f, 1f, 0f, 1f))
                                .out("result"))
                .set("component", 1)
                .set("minimum", true);
        var hand = g.unit(RigDynamicHierarchyUnits.SPAWN_CONTROL, RigType.TRANSFORM)
                .set("parent", ARM)
                .set("name", "hand")
                .set("initialValue", move(0f, 0f, 1f))
                .set("shapeTransform", move(0f, 0f, 2f))
                .in("settings", handSettings.out("result"));
        // settings of a kind that has no such value: the kind its value is
        var odd = g.unit(RigDynamicHierarchyUnits.SPAWN_CONTROL, RigType.FLOAT)
                .set("name", "odd")
                .in(
                        "settings",
                        g.unit("control.settings.make")
                                .set("controlType", RigControlType.POSITION)
                                .out("settings"));
        // one that drives others
        var proxySettings = g.unit("control.settings.proxy")
                .in(
                        "drivenControls",
                        g.arrayOf(RigElementKey.TYPE, RigElementKey.control("dial"))
                                .out("array"))
                .set("shapeVisibility", RigControlVisibility.USER_DEFINED);
        var proxy = g.unit(RigDynamicHierarchyUnits.SPAWN_CONTROL, RigType.BOOL)
                .set("name", "proxy")
                .in("settings", proxySettings.out("result"));
        var lost = g.unit(RigDynamicHierarchyUnits.SPAWN_CONTROL, RigType.FLOAT).set("parent", MISSING);
        g.event(RigEvents.CONSTRUCTION)
                .then(dial)
                .then(aim)
                .then(turn)
                .then(hand)
                .then(odd)
                .then(proxy)
                .then(lost)
                .then(g.setVariable("Hand").in("value", hand.out("item")))
                .then(g.setVariable("Lost").in("value", lost.out("item")));
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.unit("control.set_float").set("control", "dial").set("value", 25f));
        ControlRigDefinition definition = arm().variables(
                        v -> v.output("Hand", RigElementKey.TYPE).output("Lost", RigElementKey.TYPE))
                .graph(g.build())
                .build();
        assertEquals(List.of(), definition.graphMessages(), "the graph compiled clean");
        ControlRig rig = new ControlRig(definition);
        rig.constructIfRequired();
        RigHierarchy h = rig.hierarchy();
        RigControlValue value = new RigControlValue();

        RigControlElement made = h.findControl("dial");
        assertEquals(RigControlType.FLOAT, made.settings().controlType);
        assertEquals("Dial", made.displayName());
        assertEquals(
                4f, h.getControlValue(made, RigControlValueType.CURRENT, value).getFloat());
        assertEquals(
                4f, h.getControlValue(made, RigControlValueType.INITIAL, value).getFloat());
        assertEquals(10f, made.settings().maximumValue.getFloat());
        assertTrue(made.settings().limitEnabled[0].minimum && made.settings().limitEnabled[0].maximum);
        near(0f, 3f, 0f, h.getControlOffsetTransform(made, RigTransformType.CURRENT_GLOBAL, new Trs()).translation);
        assertSame(h.findBone("root"), made.firstParent());

        made = h.findControl("aim");
        assertEquals(RigControlType.POSITION, made.settings().controlType);
        near(5f, 5f, 5f, h.getControlOffsetTransform(made, RigTransformType.CURRENT_GLOBAL, new Trs()).translation);
        near(6f, 5f, 5f, global(h, made.key()));
        near(1f, 0f, 0f, h.getLocalTransform(made, new Trs()).translation);

        made = h.findControl("turn");
        assertEquals(RigControlType.ROTATOR, made.settings().controlType);
        assertEquals(EulerRotationOrder.ZYX, made.settings().rotationOrder());
        assertEquals(370f, h.getControlValue(made, RigControlValueType.CURRENT, value).values[1], 1e-3f);
        assertNull(made.firstParent());

        made = h.findControl("hand");
        assertEquals(
                RigElementKey.control("hand"),
                rig.variables().get(rig.variables().index("Hand")));
        assertEquals(RigControlType.EULER_TRANSFORM, made.settings().controlType);
        assertEquals(RigControlAnimationType.VISUAL_CUE, made.settings().animationType);
        assertEquals("Box", made.settings().shapeName);
        assertEquals(0xFF00FF00, made.settings().shapeColor);
        assertTrue(made.settings().limitEnabled[1].minimum);
        assertFalse(made.settings().limitEnabled[1].maximum);
        assertFalse(made.settings().limitEnabled[0].minimum);
        near(1f, 1f, 1f, global(h, made.key()));
        near(0f, 0f, 2f, h.getControlShapeTransform(made, RigTransformType.CURRENT_LOCAL, new Trs()).translation);

        assertEquals(RigControlType.FLOAT, h.findControl("odd").settings().controlType);

        made = h.findControl("proxy");
        assertEquals(RigControlType.BOOL, made.settings().controlType);
        assertEquals(RigControlAnimationType.PROXY_CONTROL, made.settings().animationType);
        assertEquals(List.of(RigElementKey.control("dial")), made.settings().drivenControls);
        assertEquals(RigControlVisibility.USER_DEFINED, made.settings().shapeVisibility);

        assertEquals(NONE, rig.variables().get(rig.variables().index("Lost")));
        assertNull(h.findControl("NewControl"));
        assertEquals(List.of("Spawn Control: the rig has no " + MISSING + " to hang it under"), said(rig));

        // and the limits the control was made with hold when the rig runs
        rig.evaluate();
        assertEquals(10f, rig.getControlFloat("dial", 0f));
    }

    @Test
    void aChannelIsMadeUnderAControl() {
        RigGraphBuilder g = new RigGraphBuilder();
        var grip = g.unit(RigDynamicHierarchyUnits.SPAWN_CONTROL, RigType.TRANSFORM)
                .set("name", "grip");
        var open = g.unit(RigDynamicHierarchyUnits.SPAWN_CHANNEL, RigType.FLOAT)
                .in("parent", grip.out("item"))
                .set("name", "open")
                .set("initialValue", 0.5f)
                .set("maximumValue", 1f)
                .set("limitsEnabled", true);
        // not kept between anything unless it is said to be
        var free = g.unit(RigDynamicHierarchyUnits.SPAWN_CHANNEL, RigType.FLOAT)
                .in("parent", grip.out("item"))
                .set("name", "free")
                .set("initialValue", 50f);
        var size = g.unit(RigDynamicHierarchyUnits.SPAWN_CHANNEL, RigType.VECTOR3)
                .in("parent", grip.out("item"))
                .set("name", "size")
                .set("initialValue", new Vector3f(1f, 2f, 3f))
                .in(
                        "settings",
                        g.unit("control.settings.make")
                                .set("controlType", RigControlType.SCALE)
                                .out("settings"));
        var nowhere =
                g.unit(RigDynamicHierarchyUnits.SPAWN_CHANNEL, RigType.FLOAT).set("parent", ROOT);
        g.event(RigEvents.CONSTRUCTION)
                .then(grip)
                .then(open)
                .then(free)
                .then(size)
                .then(nowhere);
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.unit(RigControlUnits.SET_CHANNEL, RigType.FLOAT)
                        .set("control", "grip")
                        .set("channel", "open")
                        .set("value", 5f));
        ControlRigDefinition definition = arm().graph(g.build()).build();
        assertEquals(List.of(), definition.graphMessages(), "the graph compiled clean");
        ControlRig rig = new ControlRig(definition);
        rig.constructIfRequired();
        RigHierarchy h = rig.hierarchy();
        RigControlValue value = new RigControlValue();
        RigControlElement channel = h.findControl("open");
        assertTrue(channel.isAnimationChannel());
        assertSame(h.findControl("grip"), channel.firstParent());
        assertEquals(RigControlType.FLOAT, channel.settings().controlType);
        assertEquals(
                0.5f,
                h.getControlValue(channel, RigControlValueType.CURRENT, value).getFloat());
        assertEquals(
                0.5f,
                h.getControlValue(channel, RigControlValueType.INITIAL, value).getFloat());
        assertEquals(
                50f,
                h.getControlValue(h.findControl("free"), RigControlValueType.CURRENT, value)
                        .getFloat());
        channel = h.findControl("size");
        assertEquals(RigControlType.SCALE, channel.settings().controlType);
        assertArrayEquals(
                new float[] {1f, 2f, 3f},
                java.util.Arrays.copyOf(h.getControlValue(channel, RigControlValueType.CURRENT, value).values, 3));
        assertEquals(List.of("Spawn Animation Channel: the rig has no control root to hang it under"), said(rig));
        rig.evaluate();
        assertEquals(1f, rig.getControlFloat("open", 0f), "kept below the most it was made with");
    }

    // ------------------------------------------------------------------------------------------------ parents

    @Test
    void anElementIsGivenParentsAndFollowsThemPartEach() {
        ControlRig rig = constructing(context -> {
            RigHierarchy h = context.hierarchy();
            RigElementKey space =
                    RigDynamicHierarchyUnits.spawnNull(NONE, "space", move(0f, 5f, 0f), RigSpace.GLOBAL, context);
            RigElementKey ctl = context.controller()
                    .addControl("ctl", h.findBone("root"), new RigControlSettings(), null, null, null)
                    .key();
            RigDynamicHierarchyUnits.addParent(ctl, space, "Space", context);
            RigMultiParentElement control = h.findControl("ctl");
            assertEquals(2, control.parentCount());
            assertEquals("Space", control.constraint(1).displayLabel());
            near(0f, 1f, 0f, global(h, ctl));

            RigArray weights = new RigArray(RigType.VECTOR3);
            RigArray parents = new RigArray(RigElementKey.TYPE);
            RigDynamicHierarchyUnits.getParentWeights(ctl, weights, parents, context);
            assertEquals(List.of(ROOT, space), list(parents));
            assertEquals(new Vector3f(1f), weights.<Vector3f>get(0));
            assertEquals(new Vector3f(0f), weights.<Vector3f>get(1));
            // a bone has the one parent, which counts for all of it
            RigDynamicHierarchyUnits.getParentWeights(ARM, weights, parents, context);
            assertEquals(List.of(ROOT), list(parents));
            assertEquals(new Vector3f(1f), weights.<Vector3f>get(0));
            RigDynamicHierarchyUnits.getParentWeights(ROOT, weights, parents, context);
            assertEquals(0, weights.size());

            // half each: halfway between the root, one up, and the null, five up
            RigDynamicHierarchyUnits.Weights state = new RigDynamicHierarchyUnits.Weights();
            RigDynamicHierarchyUnits.setParentWeights(ctl, weights(0.5f, 0.5f), state, context);
            near(0f, 3f, 0f, global(h, ctl));
            RigDynamicHierarchyUnits.setParentWeights(ctl, weights(1f), state, context);
            RigDynamicHierarchyUnits.setParentWeights(ARM, weights(1f), state, context);
            near(0f, 3f, 0f, global(h, ctl));

            // a bone has one parent, so another is that one changed, and it stays where it is
            RigDynamicHierarchyUnits.addParent(ARM, space, "", context);
            assertSame(h.findTransform(space), h.findTransform(ARM).firstParent());
            near(1f, 1f, 0f, global(h, ARM));
            RigDynamicHierarchyUnits.setDefaultParent(ARM, ROOT, context);
            assertSame(h.findTransform(ROOT), h.findTransform(ARM).firstParent());
            RigDynamicHierarchyUnits.setDefaultParent(ctl, space, context);
            assertEquals(1, control.parentCount());
            near(0f, 3f, 0f, global(h, ctl));
            RigDynamicHierarchyUnits.addParent(ctl, MISSING, "", context);
        });
        assertEquals(
                List.of(
                        "Set Parent Weights: 1 weights for the 2 parents of Control(ctl)",
                        "Set Parent Weights: Bone(arm) follows the one parent it has (only nulls and controls"
                                + " follow several)",
                        "Create Parent Relationship: the rig has no " + MISSING),
                said(rig));
    }

    @Test
    void whatParentsCountForWhileTheRigIsMadeIsHowItStartsOutAndLaterIsNot() {
        RigElementKey space = RigElementKey.nul("space");
        RigElementKey weighed = RigElementKey.control("weighed");
        RigElementKey switched = RigElementKey.control("switched");
        // a null five up, and two controls under the root, one up, that may follow the null as well
        Consumer<RigContext> making = context -> {
            RigHierarchy h = context.hierarchy();
            RigDynamicHierarchyUnits.spawnNull(NONE, "space", move(0f, 5f, 0f), RigSpace.GLOBAL, context);
            for (RigElementKey control : List.of(weighed, switched)) {
                context.controller()
                        .addControl(control.name(), h.findBone("root"), new RigControlSettings(), null, null, null);
                RigDynamicHierarchyUnits.addParent(control, space, "", context);
            }
        };
        Consumer<RigContext> setting = context -> {
            RigDynamicHierarchyUnits.setParentWeights(
                    weighed, weights(0.5f, 0.5f), new RigDynamicHierarchyUnits.Weights(), context);
            RigDynamicHierarchyUnits.switchParent(SwitchParentMode.PARENT_ITEM, switched, space, false, context);
        };

        // set while the rig is made: it is what the elements go back to
        ControlRig made = rig(arm(), making.andThen(setting), context -> {});
        RigHierarchy h = made.hierarchy();
        RigMultiParentElement control = h.findControl("weighed");
        RigMultiParentElement other = h.findControl("switched");
        for (int parent = 0; parent < 2; parent++) {
            assertTrue(
                    control.constraint(parent).weight(true).nearlyEquals(new RigElementWeight(0.5f)),
                    "parent " + parent + " starts out at "
                            + control.constraint(parent).weight(true));
        }
        assertTrue(other.constraint(0).weight(true).isAlmostZero());
        assertTrue(other.constraint(1).weight(true).nearlyEquals(new RigElementWeight(1f)));
        h.resetPoseToInitial(RigElementType.ALL);
        near(0f, 3f, 0f, global(h, weighed));
        assertSame(h.findTransform(space), h.activeParent(other));
        near(0f, 5f, 0f, global(h, switched));

        // set while it is solved: in force until the elements are put back
        ControlRig solved = rig(arm(), making, setting);
        h = solved.hierarchy();
        control = h.findControl("weighed");
        other = h.findControl("switched");
        near(0f, 3f, 0f, global(h, weighed));
        assertSame(h.findTransform(space), h.activeParent(other));
        assertTrue(control.constraint(0).weight(true).nearlyEquals(new RigElementWeight(1f)));
        assertTrue(control.constraint(1).weight(true).isAlmostZero());
        assertTrue(other.constraint(0).weight(true).nearlyEquals(new RigElementWeight(1f)));
        assertTrue(other.constraint(1).weight(true).isAlmostZero());
        h.resetPoseToInitial(RigElementType.ALL);
        near(0f, 1f, 0f, global(h, weighed));
        assertSame(h.findTransform(ROOT), h.activeParent(other));
        near(0f, 1f, 0f, global(h, switched));
    }

    @Test
    void whichParentAnElementFollowsIsSwitchedWhileTheRigRuns() {
        ControlRig rig = rig(
                arm(),
                context -> {
                    RigHierarchy h = context.hierarchy();
                    RigDynamicHierarchyUnits.spawnNull(NONE, "space", move(0f, 5f, 0f), RigSpace.GLOBAL, context);
                    context.controller()
                            .addControl(
                                    "ctl",
                                    h.findBone("root"),
                                    new RigControlSettings(RigControlType.POSITION),
                                    null,
                                    null,
                                    null);
                },
                context -> {
                    RigHierarchy h = context.hierarchy();
                    RigElementKey ctl = RigElementKey.control("ctl");
                    RigElementKey space = RigElementKey.nul("space");
                    RigControlElement control = h.findControl("ctl");
                    RigTransformElement root = h.findTransform(ROOT);
                    assertSame(root, h.activeParent(control));
                    // staying where it is: one up, which from the null five up is four down
                    RigDynamicHierarchyUnits.switchParent(SwitchParentMode.PARENT_ITEM, ctl, space, true, context);
                    assertSame(h.findTransform(space), h.activeParent(control));
                    near(0f, 1f, 0f, global(h, ctl));
                    near(0f, -4f, 0f, h.getLocalTransform(control, new Trs()).translation);
                    // keeping its value: it jumps to where that puts it under the root
                    RigDynamicHierarchyUnits.switchParent(SwitchParentMode.DEFAULT_PARENT, ctl, NONE, false, context);
                    assertSame(root, h.activeParent(control));
                    near(0f, -3f, 0f, global(h, ctl));
                    RigDynamicHierarchyUnits.switchParent(SwitchParentMode.WORLD, ctl, NONE, true, context);
                    assertEquals(
                            RigHierarchy.WORLD_SPACE, h.activeParent(control).key());
                    near(0f, -3f, 0f, global(h, ctl));
                    // one it does not have yet becomes its parent
                    RigDynamicHierarchyUnits.switchParent(SwitchParentMode.PARENT_ITEM, ctl, ARM, true, context);
                    assertSame(h.findTransform(ARM), h.activeParent(control));
                    near(0f, -3f, 0f, global(h, ctl));

                    RigDynamicHierarchyUnits.switchParent(SwitchParentMode.PARENT_ITEM, ARM, space, true, context);
                    RigDynamicHierarchyUnits.switchParent(SwitchParentMode.PARENT_ITEM, ctl, MISSING, true, context);
                    RigDynamicHierarchyUnits.switchParent(SwitchParentMode.PARENT_ITEM, MISSING, space, true, context);
                });
        assertEquals(
                List.of(
                        "Switch Parent: Bone(arm) follows the one parent it has (only nulls and controls switch)",
                        "Switch Parent: the rig has no " + MISSING),
                said(rig));
    }

    @Test
    void spacesAreOfferedAndAChannelListedUnderMoreControls() {
        ControlRig rig = constructing(context -> {
            RigHierarchy h = context.hierarchy();
            var controller = context.controller();
            RigControlElement first = controller.addControl("first", null, new RigControlSettings(), null, null, null);
            RigControlElement second =
                    controller.addControl("second", null, new RigControlSettings(), null, null, null);
            RigControlElement open =
                    controller.addAnimationChannel("open", first, new RigControlSettings(RigControlType.FLOAT));

            RigArray labels = new RigArray(RigType.STRING);
            labels.add("Arm");
            RigDynamicHierarchyUnits.addSpaces(first.key(), keys(ARM, ROOT, MISSING), labels, context);
            assertEquals(
                    List.of(new RigControlSettings.Space(ARM, "Arm"), new RigControlSettings.Space(ROOT, "")),
                    first.settings().availableSpaces);
            assertEquals(0, first.parentCount(), "and they are not its parents");
            RigDynamicHierarchyUnits.addSpaces(ARM, keys(ROOT), labels, context);

            RigDynamicHierarchyUnits.setChannelHosts(open.key(), keys(second.key(), ARM, open.key()), context);
            // it hangs where it hung, and the other control is one more of the places it is listed
            assertEquals(1, open.parentCount());
            assertSame(first, h.activeParent(open));
            assertEquals(List.of(new RigControlSettings.Space(second.key(), "")), open.settings().availableSpaces);
            List<RigControlElement> shown = new ArrayList<>();
            assertEquals(List.of(open), h.getAnimationChannels(first, true, shown));
            assertEquals(List.of(open), h.getAnimationChannels(first, false, shown));
            assertEquals(List.of(), h.getAnimationChannels(second, true, shown));
            assertEquals(List.of(open), h.getAnimationChannels(second, false, shown));
            // read and written by the name of the control it hangs under, and no other
            assertSame(open, new RigControlUnits.Channel().byName(h, "first", "open"));
            assertNull(new RigControlUnits.Channel().byName(h, "second", "open"));
            // again, and under the control it hangs under already: nothing more
            RigDynamicHierarchyUnits.setChannelHosts(open.key(), keys(second.key(), first.key()), context);
            assertEquals(1, open.settings().availableSpaces.size());
            assertTrue(controller.removeChannelHost(open, second));
            assertEquals(List.of(), h.getAnimationChannels(second, false, shown));
            assertFalse(controller.removeChannelHost(open, second));
            RigDynamicHierarchyUnits.setChannelHosts(second.key(), keys(first.key()), context);
        });
        assertEquals(
                List.of(
                        "Add Spaces: the rig has no " + MISSING,
                        "Add Spaces: the rig has no control arm",
                        "Set Channel Hosts: Bone(arm) is no control to list a channel under",
                        "Set Channel Hosts: Control(open) is no control to list a channel under",
                        "Set Channel Hosts: Control(second) is no animation channel"),
                said(rig));
    }

    // -------------------------------------------------------------------------------------------------- shape

    @Test
    void howAControlIsDrawnIsReadAndChanged() {
        ControlRig rig = constructing(context -> {
            RigHierarchy h = context.hierarchy();
            RigElementKey ctl = context.controller()
                    .addControl("ctl", null, new RigControlSettings(), null, null, move(0f, 0f, 1f))
                    .key();
            BoolRef visible = new BoolRef();
            RigColor color = new RigColor();
            Trs transform = new Trs();
            assertEquals("Default", RigDynamicHierarchyUnits.getShapeSettings(ctl, visible, color, transform, context));
            assertTrue(visible.value);
            assertEquals(new RigColor(1f, 0f, 0f, 1f), color);
            near(0f, 0f, 1f, transform.translation);

            RigDynamicHierarchyUnits.setShapeSettings(
                    ctl, false, "Box", new RigColor(0f, 0f, 1f, 1f), move(2f, 0f, 0f), context);
            assertEquals("Box", RigDynamicHierarchyUnits.getShapeSettings(ctl, visible, color, transform, context));
            assertFalse(visible.value);
            assertEquals(new RigColor(0f, 0f, 1f, 1f), color);
            near(2f, 0f, 0f, transform.translation);
            near(
                    2f,
                    0f,
                    0f,
                    h.getControlShapeTransform(h.findControl("ctl"), RigTransformType.CURRENT_LOCAL, new Trs())
                            .translation);

            RigDynamicHierarchyUnits.getShapeSettings(ROOT, visible, color, transform, context);
            RigDynamicHierarchyUnits.setShapeSettings(ROOT, true, "Box", color, transform, context);
        });
        assertEquals(
                List.of(
                        "Get Shape Settings: the rig has no control root",
                        "Set Shape Settings: the rig has no control root"),
                said(rig));
    }
}
