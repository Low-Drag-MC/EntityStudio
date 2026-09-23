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
import java.util.List;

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
 * <h2>The picture's own numbers, not a second copy of them</h2>
 *
 * <p>Turned by {@link WorldUIDrawer#applyFacing} and shaped by {@link WorldUIDrawer#surface}, so a
 * billboard's outline faces the camera the picture faces, a cylinder's bends the way the picture
 * bends, and the size is {@link WorldUIComponent#currentDrawWidth()} — the canvas the interface got,
 * which under {@code drawAtDesiredSize} is not the one typed into the Inspector.
 *
 * <p>Drawn with no template too: where an interface will go is worth seeing before there is one.
 */
public class WorldUIGizmo implements IComponentGizmo<WorldUIComponent> {

    /** The kind's name in the viewport's gizmo menu. */
    public static final String KIND = "es.gizmo.world_ui";

    /** Half an arm of the pivot's cross, in blocks. */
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
     * The outline, the pivot's cross and — for a panel that faces where its object points — which way
     * that is, all in canvas orientation ({@code +y} down, as {@link WorldUIDrawer#applyFacing} leaves
     * the basis).
     */
    static List<Pair<Vector3f, Vector3f>> edges(WorldUIComponent component) {
        WorldUIDrawer.Surface surface = WorldUIDrawer.surface(component,
                component.currentDrawWidth(), component.currentDrawHeight());
        float[] x = surface.x();
        float[] z = surface.z();
        float top = surface.top();
        float bottom = surface.bottom();
        int columns = surface.columns();

        List<Pair<Vector3f, Vector3f>> edges = new ArrayList<>(columns * 2 + 5);
        for (int i = 0; i < columns; i++) {
            edges.add(new Pair<>(new Vector3f(x[i], top, z[i]), new Vector3f(x[i + 1], top, z[i + 1])));
            edges.add(new Pair<>(new Vector3f(x[i], bottom, z[i]), new Vector3f(x[i + 1], bottom, z[i + 1])));
        }
        edges.add(new Pair<>(new Vector3f(x[0], top, z[0]), new Vector3f(x[0], bottom, z[0])));
        edges.add(new Pair<>(new Vector3f(x[columns], top, z[columns]),
                new Vector3f(x[columns], bottom, z[columns])));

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
     * The volume the panel can be in, in the object's space.
     *
     * <p>⚠️ Only a {@code component} panel has one orientation to box. A billboard is turned by the
     * camera, which a click does not know about, so its box holds every way it can turn: round the
     * vertical axis for {@code billboard_y}, and a cube as wide as the farthest corner for
     * {@code billboard}. A larger target than the picture, never a smaller one — a click on what is
     * drawn has to land.
     */
    @Override
    public VoxelShape pickShape(WorldUIComponent component) {
        WorldUIDrawer.Surface surface = WorldUIDrawer.surface(component,
                component.currentDrawWidth(), component.currentDrawHeight());
        float[] x = surface.x();
        float[] z = surface.z();
        // canvas y runs down, the object's up
        float minY = -surface.bottom();
        float maxY = -surface.top();
        switch (component.facing()) {
            case COMPONENT -> {
                float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
                float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
                for (int i = 0; i < x.length; i++) {
                    minX = Math.min(minX, x[i]);
                    maxX = Math.max(maxX, x[i]);
                    minZ = Math.min(minZ, z[i]);
                    maxZ = Math.max(maxZ, z[i]);
                }
                return Shapes.box(minX, minY, minZ - PICK_DEPTH, maxX, maxY, maxZ + PICK_DEPTH);
            }
            case BILLBOARD_Y -> {
                float reach = PICK_DEPTH;
                for (int i = 0; i < x.length; i++) {
                    reach = Math.max(reach, (float) Math.sqrt(x[i] * x[i] + z[i] * z[i]));
                }
                return Shapes.box(-reach, minY, -reach, reach, maxY, reach);
            }
            default -> {
                float highest = Math.max(minY * minY, maxY * maxY);
                float reach = PICK_DEPTH;
                for (int i = 0; i < x.length; i++) {
                    reach = Math.max(reach, (float) Math.sqrt(x[i] * x[i] + z[i] * z[i] + highest));
                }
                return Shapes.box(-reach, -reach, -reach, reach, reach, reach);
            }
        }
    }
}
