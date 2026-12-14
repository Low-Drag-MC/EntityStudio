package com.lowdragmc.entitystudio.gui.editor.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIGeometry;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

/**
 * The outline is the rim of the surface, whatever the shape.
 *
 * <p>The viewport tests hold the outline to the picture's bounds, which interior lines do not move: an outline that
 * drew every quad's four edges would pass them all and show a cylinder as a grid of sixteen panels. These count the
 * lines.
 */
class WorldUIGizmoTest {

    /** The pivot's two arms; a billboard has no front stalk. */
    private static final int CROSS = 2;

    private static WorldUIComponent billboard(WorldUIGeometry geometry) {
        WorldUIComponent component = new WorldUIComponent();
        component.setFacing(WorldUIFacing.BILLBOARD);
        component.setGeometry(geometry);
        return component;
    }

    @Test
    void aPlaneIsFourEdges() {
        assertEquals(
                4 + CROSS,
                WorldUIGizmo.edges(billboard(new WorldUIGeometry.Plane())).size());
    }

    /** Sixteen columns: two arcs of sixteen segments and the two ends — none of the fifteen seams. */
    @Test
    void aCylinderIsItsTwoArcsAndItsEnds() {
        assertEquals(
                16 * 2 + 2 + CROSS,
                WorldUIGizmo.edges(billboard(new WorldUIGeometry.Cylinder(120f)))
                        .size());
    }

    @Test
    void noSurfaceIsNoOutline() {
        assertEquals(
                CROSS, WorldUIGizmo.edges(billboard(new WorldUIGeometry.None())).size());
    }

    /** A panel facing along its object shows which way its front is. */
    @Test
    void aComponentPanelAddsItsFront() {
        WorldUIComponent component = billboard(new WorldUIGeometry.Plane());
        component.setFacing(WorldUIFacing.COMPONENT);
        assertEquals(4 + CROSS + 1, WorldUIGizmo.edges(component).size());
    }

    /**
     * A {@code component} panel is turned round to face its object's {@code -z} (doc 84), so the click box is too: a
     * canvas hanging right of its pivot is drawn on the object's left, and the box has to be there.
     */
    @Test
    void aComponentPanelsPickBoxIsWhereItIsDrawn() {
        WorldUIComponent component = billboard(new WorldUIGeometry.Plane());
        component.setFacing(WorldUIFacing.COMPONENT);
        component.setDrawSize(80, 40);
        component.setPixelsPerBlock(40f);
        component.setPivot(0f, 1f);
        AABB box = new WorldUIGizmo().pickShape(component).bounds();
        assertEquals(-2.0, box.minX, 1e-4);
        assertEquals(0.0, box.maxX, 1e-4);
        assertEquals(0.0, box.minY, 1e-4);
        assertEquals(1.0, box.maxY, 1e-4);
    }
}
