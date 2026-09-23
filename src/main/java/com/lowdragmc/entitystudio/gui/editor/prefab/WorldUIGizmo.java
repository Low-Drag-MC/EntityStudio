package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.WorldUIDrawer;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>What a World UI covers in the viewport</b>: the outline of its canvas, where the picture is and
 * in the shape it is, and a mark where the object's origin — the pivot — sits on it.
 *
 * <p>The component's size is two numbers in interface pixels divided by a third, and its position is
 * an alignment rather than an offset; none of the three says anything in blocks until it is drawn.
 * The picture does not answer it either: a canvas that is mostly transparent (a health bar's track
 * is) shows the part the interface drew, not the part the settings describe. This does. Unity draws
 * a world-space Canvas's rect the same way, for the same reason.
 *
 * <h2>The picture's own geometry, not a second copy of it</h2>
 *
 * <p>Turned by {@link WorldUIDrawer#applyFacing} and made of the quads the component's geometry
 * emits for {@link WorldUIDrawer#canvas} — the ones the picture is drawn with. The outline is their
 * boundary (an edge two quads share is inside the surface) and the pick box their bounds, so a shape
 * registered in Java is outlined and clickable with no code of its own here.
 *
 * <p>Drawn with no template too: where an interface will go is worth seeing before there is one.
 */
public class WorldUIGizmo implements IComponentGizmo<WorldUIComponent> {

    /** The kind's name in the viewport's gizmo menu. */
    public static final String KIND = "es.gizmo.world_ui";

    /** Half an arm of the pivot's cross, in blocks — and half the pick box of a UI with no surface. */
    static final float PIVOT_MARK = 0.08f;
    /** How far the front stalk of a {@code component} panel reaches, in blocks. */
    static final float FRONT_MARK = 0.25f;
    /** Half the thickness of a flat panel's pick box — a plane has none, and could not be hit. */
    private static final float PICK_DEPTH = 0.05f;

    /**
     * The colour every gizmo is while its object is selected, so the menu reads as one family.
     * Public for {@code es_world_ui_editor}, which finds the outline on screen by it.
     */
    public static final int SELECTED = 0xFFFFC83C;
    private static final int IDLE = 0xFFB48CF0;

    @Override
    public void draw(WorldUIComponent component, ESObject owner, GizmoContext context) {
        PoseStack poseStack = context.poseStack();
        poseStack.pushPose();
        try {
            WorldUIDrawer.applyFacing(component, poseStack);
            RenderBufferUtils.drawEdges(poseStack, context.lines(), edges(component),
                    context.selected() ? SELECTED : IDLE);
        } finally {
            poseStack.popPose();
        }
    }

    /**
     * The surface's outline, the pivot's cross and — for a panel that faces where its object points —
     * which way that is, all in canvas orientation ({@code +y} down, as {@link WorldUIDrawer#applyFacing}
     * leaves the basis).
     */
    static List<Pair<Vector3f, Vector3f>> edges(WorldUIComponent component) {
        List<Pair<Vector3f, Vector3f>> edges = boundary(quads(component));
        // The object's origin, which is where the pivot puts the canvas: at (0.5, 1) this sits on
        // the middle of the bottom edge.
        edges.add(new Pair<>(new Vector3f(-PIVOT_MARK, 0f, 0f), new Vector3f(PIVOT_MARK, 0f, 0f)));
        edges.add(new Pair<>(new Vector3f(0f, -PIVOT_MARK, 0f), new Vector3f(0f, PIVOT_MARK, 0f)));
        // Only a panel that does not turn to the camera has a front worth pointing at — a billboard's
        // is always towards the viewer, and a stalk pointing straight at the eye is a dot.
        if (component.facing() == WorldUIFacing.COMPONENT) {
            edges.add(new Pair<>(new Vector3f(0f, 0f, 0f), new Vector3f(0f, 0f, FRONT_MARK)));
        }
        return edges;
    }

    /**
     * The volume the surface can be in, in the object's space.
     *
     * <p>⚠️ Only a {@code component} panel has one orientation to box. A billboard is turned by the
     * camera, which a click does not know about, so its box holds every way it can turn: round the
     * vertical axis for {@code billboard_y}, and a cube as wide as the farthest corner for
     * {@code billboard}. A larger target than the picture, never a smaller one — a click on what is
     * drawn has to land.
     */
    @Override
    public VoxelShape pickShape(WorldUIComponent component) {
        List<Vector3f[]> quads = quads(component);
        if (quads.isEmpty()) {
            // no surface of its own: the pivot's cross is all there is to click
            return Shapes.box(-PIVOT_MARK, -PIVOT_MARK, -PIVOT_MARK, PIVOT_MARK, PIVOT_MARK, PIVOT_MARK);
        }
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        float reachXZ = PICK_DEPTH;
        float reach = PICK_DEPTH;
        for (Vector3f[] quad : quads) {
            for (Vector3f corner : quad) {
                // canvas y runs down, the object's up
                float y = -corner.y;
                minX = Math.min(minX, corner.x);
                maxX = Math.max(maxX, corner.x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                minZ = Math.min(minZ, corner.z);
                maxZ = Math.max(maxZ, corner.z);
                reachXZ = Math.max(reachXZ, (float) Math.sqrt(corner.x * corner.x + corner.z * corner.z));
                reach = Math.max(reach, corner.length());
            }
        }
        return switch (component.facing()) {
            case COMPONENT -> Shapes.box(minX, minY, minZ - PICK_DEPTH, maxX, maxY, maxZ + PICK_DEPTH);
            case BILLBOARD_Y -> Shapes.box(-reachXZ, minY, -reachXZ, reachXZ, maxY, reachXZ);
            case BILLBOARD -> Shapes.box(-reach, -reach, -reach, reach, reach, reach);
        };
    }

    /** The geometry's quads for the canvas the picture has, four corners each. */
    private static List<Vector3f[]> quads(WorldUIComponent component) {
        List<Vector3f[]> quads = new ArrayList<>();
        Vector3f[][] open = {new Vector3f[4]};
        int[] corners = {0};
        component.geometry().emit(WorldUIDrawer.canvas(component), (x, y, z, u, v) -> {
            open[0][corners[0]++] = new Vector3f(x, y, z);
            if (corners[0] == 4) {
                quads.add(open[0]);
                open[0] = new Vector3f[4];
                corners[0] = 0;
            }
        });
        return quads;
    }

    /** The edges only one quad has — the rim of the surface, whatever shape it is. */
    private static List<Pair<Vector3f, Vector3f>> boundary(List<Vector3f[]> quads) {
        Map<Edge, Pair<Vector3f, Vector3f>> firstSeen = new LinkedHashMap<>();
        Map<Edge, Integer> uses = new LinkedHashMap<>();
        for (Vector3f[] quad : quads) {
            for (int i = 0; i < 4; i++) {
                Vector3f a = quad[i];
                Vector3f b = quad[(i + 1) % 4];
                Edge edge = Edge.of(a, b);
                firstSeen.putIfAbsent(edge, new Pair<>(a, b));
                uses.merge(edge, 1, Integer::sum);
            }
        }
        List<Pair<Vector3f, Vector3f>> rim = new ArrayList<>();
        uses.forEach((edge, count) -> {
            if (count == 1) {
                rim.add(firstSeen.get(edge));
            }
        });
        return rim;
    }

    /**
     * An edge by its ends, either way round, to a tenth of a millimetre: neighbouring quads compute
     * their shared corner separately, so it matches to rounding rather than exactly.
     */
    private record Edge(Corner a, Corner b) {

        static Edge of(Vector3f from, Vector3f to) {
            Corner p = Corner.of(from);
            Corner q = Corner.of(to);
            return p.compareTo(q) <= 0 ? new Edge(p, q) : new Edge(q, p);
        }
    }

    private record Corner(int x, int y, int z) implements Comparable<Corner> {

        static Corner of(Vector3f v) {
            return new Corner(Math.round(v.x * 1e4f), Math.round(v.y * 1e4f), Math.round(v.z * 1e4f));
        }

        @Override
        public int compareTo(Corner o) {
            int c = Integer.compare(x, o.x);
            if (c == 0) {
                c = Integer.compare(y, o.y);
            }
            return c != 0 ? c : Integer.compare(z, o.z);
        }
    }
}
