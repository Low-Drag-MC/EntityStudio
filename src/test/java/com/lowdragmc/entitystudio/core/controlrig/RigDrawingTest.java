package com.lowdragmc.entitystudio.core.controlrig;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * A rig as lines ({@link RigDrawing}): what its nodes asked to have drawn and its controls' shapes come out where
 * the rig stands in the world, which is what both the editor's viewport and the game draw from.
 */
class RigDrawingTest {

    private static final float EPS = 1e-4f;

    /** What a drawing came to: every segment as its two ends and its colour, every point. */
    private static final class Drawn implements RigDrawing.Sink {
        final List<float[]> segments = new ArrayList<>();
        final List<float[]> points = new ArrayList<>();
        final List<Integer> colors = new ArrayList<>();

        @Override
        public void segment(Vector3f from, Vector3f to, int argb) {
            segments.add(new float[] {from.x, from.y, from.z, to.x, to.y, to.z});
            colors.add(argb);
        }

        @Override
        public void point(Vector3f at, float size, int argb) {
            points.add(new float[] {at.x, at.y, at.z, size});
            colors.add(argb);
        }
    }

    private static Trs at(float x, float y, float z) {
        Trs trs = new Trs();
        trs.translation.set(x, y, z);
        return trs;
    }

    @Test
    void whatTheNodesAskedToHaveDrawnComesOutInTheWorld() {
        RigGraphBuilder g = new RigGraphBuilder();
        g.event(RigEvents.FORWARDS_SOLVE).then(g.unit("debug.draw_point").set("position", new Vector3f(1f, 2f, 3f)));
        ControlRigDefinition definition =
                ControlRigDefinition.builder().graph(g.build()).build();
        assertEquals(List.of(), definition.graphMessages());
        ControlRig rig = new ControlRig(definition);
        // the rig stands ten along x and five up
        rig.context().setToWorldTransform(at(10f, 5f, 0f));
        rig.evaluate();

        Drawn drawn = new Drawn();
        RigDrawing.drawn(rig, drawn);
        assertEquals(1, drawn.points.size(), "the one point the graph draws");
        assertEquals(0, drawn.segments.size());
        assertArrayEquals(new float[] {11f, 7f, 3f}, java.util.Arrays.copyOf(drawn.points.get(0), 3), EPS);

        // lines, each kind joined as it says: pairs, and each to the next
        RigDrawInterface draw = rig.context().draw();
        draw.reset();
        draw.line(new Vector3f(0f, 0f, 0f), new Vector3f(1f, 0f, 0f), 0xFF112233, 1f);
        draw.begin(RigDrawInterface.Primitive.LINE_STRIP, 0xFF445566, 1f);
        draw.vertex(0f, 0f, 0f);
        draw.vertex(0f, 1f, 0f);
        draw.vertex(0f, 1f, 1f);
        drawn = new Drawn();
        RigDrawing.drawn(rig, drawn);
        assertEquals(3, drawn.segments.size(), "one line, and a strip of three points which is two more");
        assertArrayEquals(new float[] {10f, 5f, 0f, 11f, 5f, 0f}, drawn.segments.get(0), EPS);
        assertArrayEquals(new float[] {10f, 5f, 0f, 10f, 6f, 0f}, drawn.segments.get(1), EPS);
        assertArrayEquals(new float[] {10f, 6f, 0f, 10f, 6f, 1f}, drawn.segments.get(2), EPS);
        assertEquals(List.of(0xFF112233, 0xFF445566, 0xFF445566), drawn.colors);

        // switched off, nothing is recorded and nothing comes out
        draw.setEnabled(false);
        rig.evaluate();
        drawn = new Drawn();
        RigDrawing.drawn(rig, drawn);
        assertEquals(0, drawn.points.size() + drawn.segments.size());
    }

    @Test
    void theControlsThatAreToBeSeenAreDrawnAsTheirShapesWhereTheyAre() {
        RigControlSettings seen = new RigControlSettings(RigControlType.EULER_TRANSFORM);
        seen.shapeName = "Square";
        seen.shapeColor = 0x00FF00;
        RigControlSettings hidden = new RigControlSettings(RigControlType.EULER_TRANSFORM);
        hidden.shapeVisible = false;
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .hierarchy(h -> {
                    h.addControl("seen", null, seen, null, at(0f, 1f, 0f), null);
                    h.addControl("hidden", null, hidden, null, at(0f, 2f, 0f), null);
                })
                .build();
        ControlRig rig = new ControlRig(definition);
        rig.context().setToWorldTransform(at(10f, 0f, 0f));
        rig.evaluate();

        Drawn drawn = new Drawn();
        RigDrawing.controls(rig, drawn);
        float[] shape = RigShapeLibrary.get("Square").lines();
        assertEquals(shape.length / 6, drawn.segments.size(), "the control that is to be seen, and not the hidden one");
        // the square's first line, moved to where the control is and the rig stands
        assertArrayEquals(
                new float[] {
                    shape[0] + 10f, shape[1] + 1f, shape[2], shape[3] + 10f, shape[4] + 1f, shape[5],
                },
                drawn.segments.get(0),
                EPS);
        assertEquals(0xFF00FF00, drawn.colors.get(0), "in the control's own colour");
    }
}
