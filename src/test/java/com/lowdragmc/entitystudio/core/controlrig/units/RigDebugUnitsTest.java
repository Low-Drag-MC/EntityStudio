package com.lowdragmc.entitystudio.core.controlrig.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigDrawInterface;
import com.lowdragmc.entitystudio.core.controlrig.RigDrawInterface.Primitive;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementFilter;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigPose;
import com.lowdragmc.entitystudio.core.controlrig.units.RigDebugUnits.TransformMode;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.BoolRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigBox;
import com.lowdragmc.entitystudio.core.rigvm.RigColor;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import java.util.List;
import java.util.function.Consumer;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The drawing and saying nodes and the traces, called as the methods they are from inside a rig's solve, and what
 * they left in the rig's drawing afterwards. The rig: a root at the origin with a child one along x.
 */
class RigDebugUnitsTest {

    private static final RigColor GREEN = new RigColor(0f, 1f, 0f, 1f);
    private static final Trs NO_OFFSET = new Trs();

    private static Trs move(float x, float y, float z) {
        Trs t = new Trs();
        t.translation.set(x, y, z);
        return t;
    }

    private static ControlRigDefinition.Builder bones() {
        return ControlRigDefinition.builder().hierarchy(h -> {
            var root = h.addBone("root", null, null);
            h.addBone("child", root, move(1f, 0f, 0f));
        });
    }

    private static ControlRig drawing(Consumer<RigContext> solve) {
        ControlRig rig = new ControlRig(bones().logic(() -> new RigLogic() {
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

    /** An instruction's vertices, as text to compare: whole numbers written without a point. */
    private static String vertices(RigDrawInterface draw, int instruction) {
        StringBuilder text = new StringBuilder();
        float[] v = draw.vertices();
        for (int i = 0; i < draw.vertexCount(instruction); i++) {
            int at = (draw.firstVertex(instruction) + i) * 3;
            text.append(i == 0 ? "" : " ")
                    .append('(')
                    .append(number(v[at]))
                    .append(',')
                    .append(number(v[at + 1]))
                    .append(',')
                    .append(number(v[at + 2]))
                    .append(')');
        }
        return text.toString();
    }

    private static String number(float value) {
        float rounded = Math.round(value * 1000f) / 1000f;
        return rounded == Math.rint(rounded) ? Integer.toString((int) rounded) : Float.toString(rounded);
    }

    private static void instruction(
            RigDrawInterface draw, int at, Primitive primitive, int color, float thickness, String vertices) {
        assertEquals(primitive, draw.primitive(at), "instruction " + at);
        assertEquals(Integer.toHexString(color), Integer.toHexString(draw.color(at)), "instruction " + at);
        assertEquals(thickness, draw.thickness(at), "instruction " + at);
        assertEquals(vertices, vertices(draw, at), "instruction " + at);
    }

    @Test
    void pointsLinesAndShapesAreDrawnWhereTheyAreTold() {
        RigDrawInterface draw = drawing(context -> {
                    RigDebugUnits.Pen pen = new RigDebugUnits.Pen();
                    RigDebugUnits.drawPoint(new Vector3f(1f, 2f, 3f), GREEN, 4f, move(10f, 0f, 0f), true, pen, context);
                    RigDebugUnits.drawPoint(new Vector3f(1f, 2f, 3f), GREEN, 4f, NO_OFFSET, false, pen, context);
                    RigDebugUnits.drawLine(
                            new Vector3f(), new Vector3f(1f, 0f, 0f), GREEN, 2f, NO_OFFSET, true, pen, context);
                    RigArray points = new RigArray(RigType.VECTOR3);
                    points.add(new Vector3f(0f, 0f, 0f));
                    RigDebugUnits.drawLineStrip(points, GREEN, 1f, NO_OFFSET, true, pen, context);
                    points.add(new Vector3f(0f, 1f, 0f));
                    points.add(new Vector3f(1f, 1f, 0f));
                    RigDebugUnits.drawLineStrip(points, GREEN, 1f, NO_OFFSET, true, pen, context);
                    // a square of side two, flat in x and y, its middle one up
                    RigDebugUnits.drawRectangle(move(0f, 1f, 0f), GREEN, 2f, 1f, NO_OFFSET, true, pen, context);
                    // a quarter of a circle of two, in two pieces
                    RigDebugUnits.drawArc(NO_OFFSET, GREEN, 2f, 0f, 90f, 1f, 2, NO_OFFSET, true, pen, context);
                })
                .context()
                .draw();
        assertEquals(5, draw.instructionCount());
        instruction(draw, 0, Primitive.POINTS, 0xFF00FF00, 4f, "(11,2,3)");
        instruction(draw, 1, Primitive.LINES, 0xFF00FF00, 2f, "(0,0,0) (1,0,0)");
        instruction(draw, 2, Primitive.LINE_STRIP, 0xFF00FF00, 1f, "(0,0,0) (0,1,0) (1,1,0)");
        instruction(draw, 3, Primitive.LINE_STRIP, 0xFF00FF00, 1f, "(-1,0,0) (1,0,0) (1,2,0) (-1,2,0) (-1,0,0)");
        instruction(draw, 4, Primitive.LINE_STRIP, 0xFF00FF00, 1f, "(2,0,0) (1.414,1.414,0) (0,2,0)");
    }

    @Test
    void boxesAndTransformsAreDrawn() {
        RigDrawInterface draw = drawing(context -> {
                    RigDebugUnits.Pen pen = new RigDebugUnits.Pen();
                    RigBox box = new RigBox().set(new Vector3f(0f, 0f, 0f), new Vector3f(1f, 2f, 3f));
                    RigDebugUnits.drawBox(box, GREEN, 1f, NO_OFFSET, true, pen, context);
                    RigDebugUnits.drawBox(new RigBox(), GREEN, 1f, NO_OFFSET, true, pen, context);
                    RigDebugUnits.drawTransform(
                            move(1f, 1f, 1f), TransformMode.AXES, GREEN, 1f, 2f, NO_OFFSET, true, pen, context);
                    RigDebugUnits.drawTransform(
                            move(1f, 1f, 1f), TransformMode.POINT, GREEN, 5f, 2f, NO_OFFSET, true, pen, context);
                    RigDebugUnits.drawTransform(
                            move(1f, 1f, 1f), TransformMode.BOX, GREEN, 1f, 2f, NO_OFFSET, true, pen, context);
                })
                .context()
                .draw();
        assertEquals(6, draw.instructionCount());
        // twelve edges, every corner used three times
        assertEquals(Primitive.LINES, draw.primitive(0));
        assertEquals(24, draw.vertexCount(0));
        String edges = vertices(draw, 0);
        for (String corner :
                List.of("(0,0,0)", "(1,0,0)", "(0,2,0)", "(1,2,0)", "(0,0,3)", "(1,0,3)", "(0,2,3)", "(1,2,3)")) {
            assertEquals(3, edges.split(java.util.regex.Pattern.quote(corner), -1).length - 1, corner);
        }
        // the three axes in their colours
        instruction(draw, 1, Primitive.LINES, 0xFFFF0000, 1f, "(1,1,1) (3,1,1)");
        instruction(draw, 2, Primitive.LINES, 0xFF00FF00, 1f, "(1,1,1) (1,3,1)");
        instruction(draw, 3, Primitive.LINES, 0xFF0000FF, 1f, "(1,1,1) (1,1,3)");
        instruction(draw, 4, Primitive.POINTS, 0xFF00FF00, 5f, "(1,1,1)");
        assertEquals(24, draw.vertexCount(5));
        assertTrue(vertices(draw, 5).startsWith("(0,0,0) (2,0,0)"), vertices(draw, 5));
    }

    @Test
    void theRigAndAPoseOfItAreDrawn() {
        RigDrawInterface draw = drawing(context -> {
                    RigDebugUnits.Pen pen = new RigDebugUnits.Pen();
                    RigArray none = new RigArray(RigElementKey.TYPE);
                    RigDebugUnits.drawHierarchy(none, 1f, GREEN, 1f, NO_OFFSET, true, pen, context);
                    // the pose as it is now, drawn after the child has been moved, and five up
                    RigPose pose = new RigPose();
                    context.hierarchy().getPose(false, RigElementFilter.ALL.mask, null, pose);
                    var child = context.hierarchy().findBone("child");
                    context.hierarchy().setGlobalTransform(child, move(9f, 9f, 9f), true);
                    RigArray only = new RigArray(RigElementKey.TYPE);
                    only.add(RigElementKey.bone("child"));
                    RigDebugUnits.drawPose(pose, only, 1f, GREEN, 1f, move(0f, 5f, 0f), true, pen, context);

                    RigArray transforms = new RigArray(RigType.TRANSFORM);
                    transforms.add(move(0f, 0f, 0f));
                    transforms.add(move(0f, 0f, 4f));
                    RigArray parents = new RigArray(RigType.INT);
                    parents.addInt(-1);
                    parents.addInt(0);
                    RigDebugUnits.drawTransformArray(
                            transforms, parents, TransformMode.POINT, GREEN, 1f, 1f, NO_OFFSET, true, pen, context);
                })
                .context()
                .draw();
        // the root's axes; the child's axes and the line to it from the root
        instruction(draw, 0, Primitive.LINES, 0xFFFF0000, 1f, "(0,0,0) (1,0,0)");
        instruction(draw, 3, Primitive.LINES, 0xFFFF0000, 1f, "(1,0,0) (2,0,0)");
        instruction(draw, 6, Primitive.LINES, 0xFF00FF00, 1f, "(0,0,0) (1,0,0)");
        // the pose's child where it was, five up, and the line from where the root was
        instruction(draw, 7, Primitive.LINES, 0xFFFF0000, 1f, "(1,5,0) (2,5,0)");
        instruction(draw, 10, Primitive.LINES, 0xFF00FF00, 1f, "(0,5,0) (1,5,0)");
        // two points and the line between them
        instruction(draw, 11, Primitive.POINTS, 0xFF00FF00, 1f, "(0,0,0)");
        instruction(draw, 12, Primitive.POINTS, 0xFF00FF00, 1f, "(0,0,4)");
        instruction(draw, 13, Primitive.LINES, 0xFF00FF00, 1f, "(0,0,0) (0,0,4)");
        assertEquals(14, draw.instructionCount());
    }

    @Test
    void nothingIsDrawnWhenNobodyIsLooking() {
        ControlRig rig = new ControlRig(bones().logic(() -> new RigLogic() {
                    @Override
                    public void forwardsSolve(RigContext context) {
                        RigDebugUnits.Pen pen = new RigDebugUnits.Pen();
                        RigDebugUnits.drawLine(
                                new Vector3f(), new Vector3f(1f, 0f, 0f), GREEN, 2f, NO_OFFSET, true, pen, context);
                        RigDebugUnits.drawHierarchy(
                                new RigArray(RigElementKey.TYPE), 1f, GREEN, 1f, NO_OFFSET, true, pen, context);
                    }
                })
                .build());
        rig.context().draw().setEnabled(false);
        rig.evaluate();
        assertEquals(0, rig.context().draw().instructionCount());
        rig.context().draw().setEnabled(true);
        rig.evaluate();
        assertEquals(8, rig.context().draw().instructionCount());
        // and each evaluation starts its drawing afresh
        rig.evaluate();
        assertEquals(8, rig.context().draw().instructionCount());
    }

    @Test
    void aValueIsSaidWithWordsBeforeIt() {
        RigGraphBuilder g = new RigGraphBuilder();
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.unit(RigDebugUnits.PRINT, RigType.FLOAT)
                        .set("prefix", "reach = ")
                        .set("value", 1.5f))
                .then(g.unit(RigDebugUnits.PRINT, RigType.BOOL)
                        .set("prefix", "on: ")
                        .set("value", true))
                .then(g.unit(RigDebugUnits.PRINT, RigElementKey.TYPE).set("value", RigElementKey.bone("root")))
                .then(g.unit(RigDebugUnits.PRINT, RigType.FLOAT)
                        .set("prefix", "never ")
                        .set("value", 2f)
                        .set("enabled", false))
                .then(g.unit("debug.report").set("text", "said"));
        ControlRigDefinition definition = bones().graph(g.build()).build();
        assertEquals(List.of(), definition.graphMessages());
        ControlRig rig = new ControlRig(definition);
        rig.evaluate();
        rig.evaluate();
        List<RigContext.Message> messages = rig.context().messages();
        assertEquals(
                List.of("reach = 1.5", "on: true", "Bone(root)", "said"),
                messages.stream().map(RigContext.Message::text).toList());
        assertEquals(RigContext.Severity.INFO, messages.get(0).severity());
        assertEquals(RigContext.Severity.WARNING, messages.get(3).severity());
        IllegalArgumentException refused = assertThrows(
                IllegalArgumentException.class, () -> RigUnits.resolve(RigDebugUnits.PRINT, List.of(RigPose.TYPE)));
        assertTrue(refused.getMessage().contains("text"), refused.getMessage());
    }

    // -------------------------------------------------------------------------------------------- the world

    @Test
    void aBallOrALineThroughTheWorldSaysWhereItTouches() {
        ControlRig rig = new ControlRig(bones().build());
        rig.evaluate();
        RigContext context = rig.context();
        RigSolveUnits.Trace state = new RigSolveUnits.Trace();
        BoolRef hit = new BoolRef();
        Vector3f where = new Vector3f();
        Vector3f normal = new Vector3f();
        // no world: nothing is ever touched
        RigSolveUnits.lineTrace(
                new Vector3f(0f, 2f, 0f), new Vector3f(0f, -2f, 0f), hit, where, normal, state, context);
        assertFalse(hit.value);
        assertEquals(new Vector3f(0f, 1f, 0f), normal);

        // a floor at nothing
        context.setWorld(RigWorld.flat(0f));
        RigSolveUnits.lineTrace(
                new Vector3f(1f, 2f, 3f), new Vector3f(1f, -2f, 3f), hit, where, normal, state, context);
        assertTrue(hit.value);
        assertEquals(new Vector3f(1f, 0f, 3f), where);
        assertEquals(new Vector3f(0f, 1f, 0f), normal);
        RigSolveUnits.lineTrace(new Vector3f(1f, 2f, 3f), new Vector3f(1f, 1f, 3f), hit, where, normal, state, context);
        assertFalse(hit.value, "it stops short of the floor");
        assertEquals(new Vector3f(), where);
        // a ball touches sooner than its middle would
        RigSolveUnits.sphereTrace(
                new Vector3f(0f, 2f, 0f), new Vector3f(0f, 0.25f, 0f), 0.5f, hit, where, normal, state, context);
        assertTrue(hit.value);
        assertEquals(new Vector3f(0f, 0f, 0f), where);

        // the rig standing ten up and twice as big in the world: the floor is five below it in its own units,
        // and its ball of a half is a ball of one there
        Trs stand = move(0f, 10f, 0f);
        stand.scale.set(2f);
        context.setToWorldTransform(stand);
        RigSolveUnits.lineTrace(
                new Vector3f(1f, 0f, 0f), new Vector3f(1f, -8f, 0f), hit, where, normal, state, context);
        assertTrue(hit.value);
        assertEquals(new Vector3f(1f, -5f, 0f), where);
        RigSolveUnits.sphereTrace(
                new Vector3f(0f, 0f, 0f), new Vector3f(0f, -4.75f, 0f), 0.5f, hit, where, normal, state, context);
        assertTrue(hit.value, "the middle stops a quarter short, in the rig's units, and the ball is a half");
        RigSolveUnits.sphereTrace(
                new Vector3f(0f, 0f, 0f), new Vector3f(0f, -4.25f, 0f), 0.5f, hit, where, normal, state, context);
        assertFalse(hit.value);
    }
}
