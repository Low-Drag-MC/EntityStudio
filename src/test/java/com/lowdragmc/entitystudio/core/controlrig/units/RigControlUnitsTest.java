package com.lowdragmc.entitystudio.core.controlrig.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.CachedRigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchyListener;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.IntRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigColor;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

/**
 * The nodes that read and set a rig's controls, called as the methods they are from inside a rig's solve; the channel
 * nodes, which are families and have no method, run as a graph does. The rig: a root one up, and under it a control
 * of each kind, one of them a number kept between 0 and 10, one resting two above the root, one resting one along x
 * with channels under it.
 */
class RigControlUnitsTest {

    private static final float QUARTER = (float) (Math.PI / 2);

    private static Trs move(float x, float y, float z) {
        Trs t = new Trs();
        t.translation.set(x, y, z);
        return t;
    }

    private static void near(float x, float y, float z, Vector3fc actual) {
        assertTrue(
                actual.distance(x, y, z) < 1e-3f, () -> "expected (" + x + ", " + y + ", " + z + ") but was " + actual);
    }

    private static ControlRigDefinition.Builder controls() {
        return ControlRigDefinition.builder().hierarchy(h -> {
            var root = h.addBone("root", null, move(0f, 1f, 0f));
            h.addControl("flag", root, new RigControlSettings(RigControlType.BOOL), null, null, null);
            RigControlSettings dial = new RigControlSettings(RigControlType.FLOAT);
            dial.limitEnabled[0].set(true, true);
            dial.minimumValue.setFloat(0f);
            dial.maximumValue.setFloat(10f);
            h.addControl("dial", root, dial, null, null, null);
            h.addControl("count", root, new RigControlSettings(RigControlType.INTEGER), null, null, null);
            h.addControl("pad", root, new RigControlSettings(RigControlType.VECTOR2D), null, null, null);
            h.addControl("mover", root, new RigControlSettings(RigControlType.POSITION), null, move(0f, 2f, 0f), null);
            h.addControl("sizer", root, new RigControlSettings(RigControlType.SCALE), null, null, null);
            h.addControl("turner", root, new RigControlSettings(RigControlType.ROTATOR), null, null, null);
            var grip = h.addControl(
                    "grip", root, new RigControlSettings(RigControlType.EULER_TRANSFORM), null, move(1f, 0f, 0f), null);
            RigControlSettings open = new RigControlSettings(RigControlType.FLOAT);
            open.limitEnabled[0].set(true, true);
            open.minimumValue.setFloat(0f);
            open.maximumValue.setFloat(1f);
            h.addAnimationChannel("open", grip, open);
            h.addAnimationChannel("side", grip, new RigControlSettings(RigControlType.INTEGER));
            h.addAnimationChannel("on", grip, new RigControlSettings(RigControlType.BOOL));
            h.addAnimationChannel("spot", grip, new RigControlSettings(RigControlType.VECTOR2D));
            h.addAnimationChannel("aim", grip, new RigControlSettings(RigControlType.POSITION));
            h.addAnimationChannel("pose", grip, new RigControlSettings(RigControlType.EULER_TRANSFORM));
        });
    }

    private static ControlRig solving(Consumer<RigContext> solve) {
        ControlRig rig = new ControlRig(controls()
                .logic(() -> new RigLogic() {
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

    private static List<String> said(ControlRig rig) {
        return rig.context().messages().stream().map(RigContext.Message::text).toList();
    }

    private static RigArray names(String... names) {
        RigArray array = new RigArray(RigType.STRING);
        for (String name : names) {
            array.add(name);
        }
        return array;
    }

    private static float dial(RigContext context) {
        FloatRef value = new FloatRef();
        RigControlUnits.getFloat("dial", value, new FloatRef(), new FloatRef(), new RigControlUnits.Control(), context);
        return value.value;
    }

    // ---------------------------------------------------------------------------------------- one at a time

    @Test
    void numbersAreSetWithinTheirLimitsAndPartOfTheWay() {
        ControlRig rig = solving(context -> {
            RigControlUnits.Control state = new RigControlUnits.Control();
            assertFalse(RigControlUnits.getBool("flag", state, context));
            RigControlUnits.setBool("flag", true, state, context);
            assertTrue(RigControlUnits.getBool("flag", state, context));

            FloatRef value = new FloatRef();
            FloatRef least = new FloatRef();
            FloatRef most = new FloatRef();
            RigControlUnits.setFloat("dial", 1f, 4f, state, context);
            RigControlUnits.getFloat("dial", value, least, most, state, context);
            assertEquals(4f, value.value);
            assertEquals(0f, least.value);
            assertEquals(10f, most.value);
            RigControlUnits.setFloat("dial", 1f, 25f, state, context);
            assertEquals(10f, dial(context), "kept within its limits");
            RigControlUnits.setFloat("dial", 0.5f, 0f, state, context);
            assertEquals(5f, dial(context), "half the way from where it was");
            RigControlUnits.setFloat("dial", 0f, 0f, state, context);
            assertEquals(5f, dial(context), "no weight does nothing");

            IntRef whole = new IntRef();
            RigControlUnits.setInteger("count", 1f, 7, state, context);
            RigControlUnits.getInteger("count", whole, new IntRef(), new IntRef(), state, context);
            assertEquals(7, whole.value);
            // half the way from 7 to 10 is 8.5, and what is left over of a whole number is dropped
            RigControlUnits.setInteger("count", 0.5f, 10, state, context);
            RigControlUnits.getInteger("count", whole, new IntRef(), new IntRef(), state, context);
            assertEquals(8, whole.value);

            Vector2f two = new Vector2f();
            RigControlUnits.setVector2D("pad", 1f, new Vector2f(1f, 2f), state, context);
            RigControlUnits.setVector2D("pad", 0.5f, new Vector2f(3f, 4f), state, context);
            RigControlUnits.getVector2D("pad", two, new Vector2f(), new Vector2f(), state, context);
            assertEquals(new Vector2f(2f, 3f), two);

            // a name the rig has no control of is said once by the node it is on, reading or setting
            RigControlUnits.getFloat("nope", value, least, most, state, context);
            RigControlUnits.getFloat("nope", value, least, most, state, context);
            assertEquals(0f, value.value);
            RigControlUnits.setFloat("gone", 1f, 1f, new RigControlUnits.Control(), context);
        });
        assertEquals(
                List.of(
                        "Get Control Float: the rig has no control nope",
                        "Set Control Float: the rig has no control gone"),
                said(rig));
    }

    @Test
    void aControlIsMovedFromWhereItRestsOrInTheRigsSpace() {
        ControlRig rig = solving(context -> {
            RigHierarchy h = context.hierarchy();
            RigControlUnits.Control state = new RigControlUnits.Control();
            Vector3f at = new Vector3f();
            Vector3f least = new Vector3f();
            Vector3f most = new Vector3f();
            // it rests two above the root, which is one up
            RigControlUnits.setVector("mover", 1f, new Vector3f(1f, 0f, 0f), RigSpace.LOCAL, state, context);
            RigControlUnits.getVector("mover", RigSpace.LOCAL, at, least, most, state, context);
            near(1f, 0f, 0f, at);
            RigControlUnits.getVector("mover", RigSpace.GLOBAL, at, least, most, state, context);
            near(1f, 3f, 0f, at);
            RigControlUnits.setVector("mover", 1f, new Vector3f(5f, 5f, 5f), RigSpace.GLOBAL, state, context);
            RigControlUnits.getVector("mover", RigSpace.LOCAL, at, least, most, state, context);
            near(5f, 2f, 5f, at);
            RigControlUnits.setVector("mover", 0.5f, new Vector3f(7f, 5f, 5f), RigSpace.GLOBAL, state, context);
            RigControlUnits.getVector("mover", RigSpace.GLOBAL, at, least, most, state, context);
            near(6f, 5f, 5f, at);

            // a control that is a size is sized
            RigControlUnits.setVector("sizer", 1f, new Vector3f(2f, 3f, 4f), RigSpace.LOCAL, state, context);
            RigControlUnits.getVector("sizer", RigSpace.LOCAL, at, least, most, state, context);
            near(2f, 3f, 4f, at);
            near(2f, 3f, 4f, h.getLocalTransform(h.findControl("sizer"), new Trs()).scale);

            // a transform is moved and stays turned as it was
            RigControlUnits.setRotator("grip", 1f, new Vector3f(0f, 90f, 0f), RigSpace.LOCAL, state, context);
            RigControlUnits.setVector("grip", 1f, new Vector3f(0f, 1f, 0f), RigSpace.LOCAL, state, context);
            RigControlUnits.getRotator("grip", RigSpace.LOCAL, at, least, most, state, context);
            near(0f, 90f, 0f, at);
            Trs transform = new Trs();
            RigControlUnits.getTransform("grip", RigSpace.LOCAL, transform, new Trs(), new Trs(), state, context);
            near(0f, 1f, 0f, transform.translation);
            near(0f, 0f, -1f, transform.rotation.transform(new Vector3f(1f, 0f, 0f)));
            // one up for the root, one along for where it rests, one up for its value
            RigControlUnits.getTransform("grip", RigSpace.GLOBAL, transform, new Trs(), new Trs(), state, context);
            near(1f, 2f, 0f, transform.translation);

            RigControlUnits.setVector("flag", 1f, new Vector3f(1f, 1f, 1f), RigSpace.LOCAL, state, context);
            RigControlUnits.setRotator("mover", 1f, new Vector3f(0f, 90f, 0f), RigSpace.LOCAL, state, context);
        });
        assertEquals(
                List.of(
                        "Set Control Vector: flag is a BOOL, not a place or a size",
                        "Set Control Rotator: mover is a POSITION, not something that turns"),
                said(rig));
    }

    @Test
    void anglesAreKeptAsTheyWereSetMoreThanHalfATurnAndAll() {
        solving(context -> {
            RigHierarchy h = context.hierarchy();
            RigControlUnits.Control state = new RigControlUnits.Control();
            Vector3f angles = new Vector3f();
            Vector3f least = new Vector3f();
            Vector3f most = new Vector3f();
            RigControlUnits.setRotator("turner", 1f, new Vector3f(0f, 370f, 0f), RigSpace.LOCAL, state, context);
            RigControlUnits.getRotator("turner", RigSpace.LOCAL, angles, least, most, state, context);
            near(0f, 370f, 0f, angles);
            assertEquals(EulerRotationOrder.XYZ, RigControlUnits.getEulerAngles("turner", angles, state, context));
            near(0f, 370f, 0f, angles);
            // in the rig's space it is only which way it faces
            RigControlUnits.getRotator("turner", RigSpace.GLOBAL, angles, least, most, state, context);
            near(0f, 10f, 0f, angles);
            // blended as angles: half the way from 370 to 390
            RigControlUnits.setRotator("turner", 0.5f, new Vector3f(0f, 390f, 0f), RigSpace.LOCAL, state, context);
            RigControlUnits.getRotator("turner", RigSpace.LOCAL, angles, least, most, state, context);
            near(0f, 380f, 0f, angles);

            RigControlUnits.setRotator("turner", 1f, new Vector3f(0f, 90f, 0f), RigSpace.GLOBAL, state, context);
            Quaternionf facing = h.getGlobalTransform(h.findControl("turner"), new Trs()).rotation;
            near(0f, 0f, -1f, facing.transform(new Vector3f(1f, 0f, 0f)));
            // a control with no angles has none
            RigControlUnits.getEulerAngles("mover", angles, state, context);
            near(0f, 0f, 0f, angles);
        });
    }

    // ---------------------------------------------------------------------------------------- several at once

    @Test
    void severalControlsAreSetAtOnce() {
        ControlRig rig = solving(context -> {
            RigControlUnits.Controls state = new RigControlUnits.Controls();
            RigArray numbers = new RigArray(RigType.FLOAT);
            numbers.addFloat(3f);
            numbers.addFloat(4f);
            RigControlUnits.setFloats(names("dial", "nope"), numbers, 1f, state, context);
            assertEquals(3f, dial(context));
            // one value for two controls does nothing, and says so
            RigArray one = new RigArray(RigType.FLOAT);
            one.addFloat(9f);
            RigControlUnits.setFloats(names("dial", "nope"), one, 1f, state, context);
            assertEquals(3f, dial(context));

            RigArray flags = new RigArray(RigType.BOOL);
            flags.addInt(1);
            RigControlUnits.setBools(names("flag"), flags, new RigControlUnits.Controls(), context);
            assertTrue(RigControlUnits.getBool("flag", new RigControlUnits.Control(), context));

            RigArray wholes = new RigArray(RigType.INT);
            wholes.addInt(6);
            RigControlUnits.setIntegers(names("count"), wholes, 0.5f, new RigControlUnits.Controls(), context);
            IntRef whole = new IntRef();
            RigControlUnits.getInteger(
                    "count", whole, new IntRef(), new IntRef(), new RigControlUnits.Control(), context);
            assertEquals(3, whole.value, "half the way from nothing, as one at a time is");

            RigArray pairs = new RigArray(RigType.VECTOR2);
            pairs.add(new Vector2f(1f, 2f));
            RigControlUnits.setVector2Ds(names("pad"), pairs, 1f, new RigControlUnits.Controls(), context);
            Vector2f two = new Vector2f();
            RigControlUnits.getVector2D(
                    "pad", two, new Vector2f(), new Vector2f(), new RigControlUnits.Control(), context);
            assertEquals(new Vector2f(1f, 2f), two);

            RigArray turns = new RigArray(RigType.VECTOR3);
            turns.add(new Vector3f(0f, 45f, 0f));
            turns.add(new Vector3f(10f, 0f, 0f));
            RigControlUnits.setRotators(
                    names("turner", "grip"), turns, 1f, RigSpace.LOCAL, new RigControlUnits.Controls(), context);
            Vector3f angles = new Vector3f();
            RigControlUnits.getRotator(
                    "grip",
                    RigSpace.LOCAL,
                    angles,
                    new Vector3f(),
                    new Vector3f(),
                    new RigControlUnits.Control(),
                    context);
            near(10f, 0f, 0f, angles);
        });
        assertEquals(
                List.of(
                        "Set Control Float: the rig has no control nope",
                        "Set Multiple Controls Float: 1 values for 2 controls"),
                said(rig));
    }

    // ------------------------------------------------------------------------- where it rests, how it is drawn

    @Test
    void whereAControlRestsMovesItWithItsValue() {
        solving(context -> {
            RigHierarchy h = context.hierarchy();
            RigControlUnits.Control state = new RigControlUnits.Control();
            Trs offset = new Trs();
            RigControlUnits.getOffset("mover", RigSpace.LOCAL, offset, state, context);
            near(0f, 2f, 0f, offset.translation);
            RigControlUnits.getOffset("mover", RigSpace.GLOBAL, offset, state, context);
            near(0f, 3f, 0f, offset.translation);

            RigControlUnits.setVector("mover", 1f, new Vector3f(1f, 0f, 0f), RigSpace.LOCAL, state, context);
            RigControlUnits.setOffset("mover", move(0f, 5f, 0f), RigSpace.GLOBAL, state, context);
            var mover = h.findControl("mover");
            near(1f, 5f, 0f, h.getGlobalTransform(mover, new Trs()).translation);
            near(1f, 0f, 0f, h.getLocalTransform(mover, new Trs()).translation);
            // where it starts out rests there too
            near(0f, 5f, 0f, h.getInitialGlobalTransform(mover, new Trs()).translation);

            // turned a quarter about y where it rests, its one along x is one along minus z
            RigControlUnits.setRotationOffset(
                    "mover", new Quaternionf().rotationY(QUARTER), RigSpace.LOCAL, state, context);
            near(0f, 5f, -1f, h.getGlobalTransform(mover, new Trs()).translation);
            RigControlUnits.setScaleOffset("mover", new Vector3f(2f, 2f, 2f), RigSpace.LOCAL, state, context);
            near(0f, 5f, -2f, h.getGlobalTransform(mover, new Trs()).translation);
            RigControlUnits.setTranslationOffset("mover", new Vector3f(), RigSpace.LOCAL, state, context);
            near(0f, 1f, -2f, h.getGlobalTransform(mover, new Trs()).translation);
            near(1f, 0f, 0f, h.getLocalTransform(mover, new Trs()).translation);
        });
    }

    @Test
    void howAControlIsDrawn() {
        ControlRig rig = solving(context -> {
            RigHierarchy h = context.hierarchy();
            RigControlUnits.Control state = new RigControlUnits.Control();
            Trs shape = new Trs();
            RigControlUnits.setShapeTransform("mover", move(0f, 0f, 3f), state, context);
            RigControlUnits.getShapeTransform("mover", shape, state, context);
            near(0f, 0f, 3f, shape.translation);
            near(0f, 0f, 0f, h.getLocalTransform(h.findControl("mover"), new Trs()).translation);

            RigColor color = new RigColor();
            RigControlUnits.getColor("mover", color, state, context);
            assertEquals(new RigColor(1f, 0f, 0f, 1f), color);
            RigControlUnits.setColor("mover", new RigColor(0f, 1f, 0f, 1f), state, context);
            RigControlUnits.getColor("mover", color, state, context);
            assertEquals(new RigColor(0f, 1f, 0f, 1f), color);
            assertEquals(0xFF00FF00, h.findControl("mover").settings().shapeColor);

            CachedRigElement cache = new CachedRigElement();
            RigElementKey mover = RigElementKey.control("mover");
            assertTrue(RigControlUnits.getVisibility(mover, cache, context));
            RigControlUnits.setVisibility(mover, "", false, cache, context);
            assertFalse(RigControlUnits.getVisibility(mover, cache, context));
            assertFalse(RigControlUnits.getVisibility(RigElementKey.bone("root"), cache, context), "no control");
            // by what is in the name, with no one control named: dial, grip and side have an i, and a small letter
            // is not its capital
            RigControlUnits.setVisibility(RigElementKey.NONE, "i", false, cache, context);
            List<String> hidden = new ArrayList<>();
            for (var control :
                    h.elementsOfType(com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType.CONTROL)) {
                if (!((com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement) control)
                        .settings()
                        .shapeVisible) {
                    hidden.add(control.name());
                }
            }
            assertEquals(List.of("dial", "mover", "sizer", "grip", "side", "aim"), hidden);
            RigControlUnits.setVisibility(RigElementKey.NONE, "I", true, cache, context);
            assertFalse(RigControlUnits.getVisibility(RigElementKey.control("dial"), cache, context));
            RigControlUnits.setVisibility(RigElementKey.NONE, "", true, cache, context);
            assertFalse(RigControlUnits.getVisibility(RigElementKey.control("dial"), cache, context));

            // black for a control that is not there
            RigControlUnits.getColor("nope", color, state, context);
            assertEquals(new RigColor(0f, 0f, 0f, 1f), color);
        });
        assertEquals(List.of("Get Control Color: the rig has no control nope"), said(rig));
    }

    @Test
    void theControlsAControlDrives() {
        int[] told = {0};
        solving(context -> {
            RigHierarchy h = context.hierarchy();
            h.addListener((hierarchy, change, element) -> {
                if (change == RigHierarchyListener.Change.CONTROL_SETTINGS_CHANGED) {
                    told[0]++;
                }
            });
            RigControlUnits.Control state = new RigControlUnits.Control();
            RigArray driven = new RigArray(RigElementKey.TYPE);
            driven.add(RigElementKey.control("mover"));
            driven.add(RigElementKey.control("dial"));
            RigControlUnits.setDriven("grip", driven, state, context);
            // the same again every frame tells nobody
            RigControlUnits.setDriven("grip", driven, state, context);
            assertEquals(1, told[0]);
            assertEquals(
                    List.of(RigElementKey.control("mover"), RigElementKey.control("dial")),
                    h.findControl("grip").settings().drivenControls);
            RigArray read = new RigArray(RigElementKey.TYPE);
            RigControlUnits.getDriven("grip", read, state, context);
            assertTrue(read.sameAs(driven));
            RigControlUnits.getDriven("mover", read, state, context);
            assertEquals(0, read.size());
        });
    }

    // ---------------------------------------------------------------------------------------------- channels

    @Test
    void theNumbersThatHangUnderAControl() {
        RigGraphBuilder g = new RigGraphBuilder();
        // a node that reads is worked out once where it is first wanted, so each reading here is a node of its own
        var most = g.unit(RigControlUnits.GET_CHANNEL, RigType.FLOAT)
                .set("control", "grip")
                .set("channel", "open");
        var open = g.unit(RigControlUnits.GET_CHANNEL, RigType.FLOAT)
                .set("control", "grip")
                .set("channel", "open");
        var start = g.unit(RigControlUnits.GET_CHANNEL, RigType.FLOAT)
                .set("control", "grip")
                .set("channel", "open")
                .set("initial", true);
        var byKey =
                g.unit(RigControlUnits.GET_CHANNEL_FROM_ITEM, RigType.FLOAT).set("item", RigElementKey.control("open"));
        var side = g.unit(RigControlUnits.GET_CHANNEL, RigType.INT)
                .set("control", "grip")
                .set("channel", "side");
        var on = g.unit(RigControlUnits.GET_CHANNEL, RigType.BOOL)
                .set("control", "grip")
                .set("channel", "on");
        var spot = g.unit(RigControlUnits.GET_CHANNEL, RigType.VECTOR2)
                .set("control", "grip")
                .set("channel", "spot");
        var aim = g.unit(RigControlUnits.GET_CHANNEL_FROM_ITEM, RigType.VECTOR3)
                .set("item", RigElementKey.control("aim"));
        var pose = g.unit(RigControlUnits.GET_CHANNEL, RigType.TRANSFORM)
                .set("control", "grip")
                .set("channel", "pose");
        // a number asked for as a yes or no, a channel the control has not got, a control the rig has not got
        var wrong = g.unit(RigControlUnits.GET_CHANNEL, RigType.BOOL)
                .set("control", "grip")
                .set("channel", "open");
        var missing = g.unit(RigControlUnits.GET_CHANNEL, RigType.FLOAT)
                .set("control", "grip")
                .set("channel", "nope");
        var nowhere =
                g.unit(RigControlUnits.GET_CHANNEL_FROM_ITEM, RigType.FLOAT).set("item", RigElementKey.control("gone"));
        g.event(RigEvents.FORWARDS_SOLVE)
                // more than the most it may be
                .then(g.unit(RigControlUnits.SET_CHANNEL, RigType.FLOAT)
                        .set("control", "grip")
                        .set("channel", "open")
                        .set("value", 5f))
                .then(g.setVariable("Most").in("value", most.out("value")))
                .then(g.unit(RigControlUnits.SET_CHANNEL_FROM_ITEM, RigType.FLOAT)
                        .set("item", RigElementKey.control("open"))
                        .set("value", 0.75f))
                .then(g.setVariable("Open").in("value", open.out("value")))
                .then(g.setVariable("Start").in("value", start.out("value")))
                .then(g.setVariable("ByKey").in("value", byKey.out("value")))
                .then(g.unit(RigControlUnits.SET_CHANNEL, RigType.INT)
                        .set("control", "grip")
                        .set("channel", "side")
                        .set("value", 3))
                .then(g.setVariable("Side").in("value", side.out("value")))
                .then(g.unit(RigControlUnits.SET_CHANNEL, RigType.BOOL)
                        .set("control", "grip")
                        .set("channel", "on")
                        .set("value", true))
                .then(g.setVariable("On").in("value", on.out("value")))
                .then(g.unit(RigControlUnits.SET_CHANNEL, RigType.VECTOR2)
                        .set("control", "grip")
                        .set("channel", "spot")
                        .set("value", new Vector2f(1f, 2f)))
                .then(g.setVariable("Spot").in("value", spot.out("value")))
                .then(g.unit(RigControlUnits.SET_CHANNEL_FROM_ITEM, RigType.VECTOR3)
                        .set("item", RigElementKey.control("aim"))
                        .set("value", new Vector3f(1f, 2f, 3f)))
                .then(g.setVariable("Aim").in("value", aim.out("value")))
                .then(g.unit(RigControlUnits.SET_CHANNEL, RigType.TRANSFORM)
                        .set("control", "grip")
                        .set("channel", "pose")
                        .in("value", g.getVariable("Pose").out("value")))
                .then(g.setVariable("PoseOut").in("value", pose.out("value")))
                .then(g.setVariable("Wrong").in("value", wrong.out("value")))
                .then(g.setVariable("Missing").in("value", missing.out("value")))
                .then(g.setVariable("Nowhere").in("value", nowhere.out("value")));
        Trs given = move(4f, 5f, 6f);
        given.rotation.rotationY(QUARTER);
        ControlRigDefinition definition = controls()
                .variables(v -> v.input("Pose", RigType.TRANSFORM, given)
                        .output("Most", RigType.FLOAT)
                        .output("Open", RigType.FLOAT)
                        .output("Start", RigType.FLOAT)
                        .output("ByKey", RigType.FLOAT)
                        .output("Side", RigType.INT)
                        .output("On", RigType.BOOL)
                        .output("Spot", RigType.VECTOR2)
                        .output("Aim", RigType.VECTOR3)
                        .output("PoseOut", RigType.TRANSFORM)
                        .output("Wrong", RigType.BOOL)
                        .output("Missing", RigType.FLOAT)
                        .output("Nowhere", RigType.FLOAT))
                .graph(g.build())
                .build();
        assertEquals(List.of(), definition.graphMessages(), "the graph compiled clean");
        ControlRig rig = new ControlRig(definition);
        rig.evaluate();
        assertFalse(rig.hasFailed());
        var v = rig.variables();
        assertEquals(1f, v.getFloat(v.index("Most")), "kept within the channel's limits");
        assertEquals(0.75f, v.getFloat(v.index("Open")));
        assertEquals(0f, v.getFloat(v.index("Start")), "what it starts out with is not what it is set to");
        assertEquals(0.75f, v.getFloat(v.index("ByKey")));
        assertEquals(3, v.getInt(v.index("Side")));
        assertTrue(v.getBool(v.index("On")));
        assertEquals(new Vector2f(1f, 2f), v.<Vector2f>get(v.index("Spot")));
        assertEquals(new Vector3f(1f, 2f, 3f), v.<Vector3f>get(v.index("Aim")));
        Trs posed = v.get(v.index("PoseOut"));
        near(4f, 5f, 6f, posed.translation);
        near(0f, 0f, -1f, posed.rotation.transform(new Vector3f(1f, 0f, 0f)));
        assertFalse(v.getBool(v.index("Wrong")));
        assertEquals(0f, v.getFloat(v.index("Missing")));
        assertEquals(0f, v.getFloat(v.index("Nowhere")));
        assertEquals(
                List.of(
                        "Get Animation Channel: open is a FLOAT, not a bool",
                        "Get Animation Channel: the control grip has no channel nope",
                        "Get Animation Channel: the rig has no control gone"),
                said(rig));
        // the same again says nothing more
        rig.evaluate();
        assertEquals(3, said(rig).size());

        IllegalArgumentException refused = assertThrows(
                IllegalArgumentException.class,
                () -> RigUnits.resolve(RigControlUnits.GET_CHANNEL, List.of(RigType.STRING)));
        assertTrue(refused.getMessage().contains("a channel is"), refused.getMessage());
    }
}
