package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.render.ClothDebugLines.View;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * The cloths in the world under F3+B (doc 72 §5), in the Cloth view of F3+V and in All: the cloth editor's debug views
 * ({@link ClothDebugLines}) over every cloth that stepped this frame, where the step left it. The simulated surface and
 * the colliders it meets to start with; the rest — how far each point may move, the backstops, the pull back to the
 * animation, the tethers, the wind, the facings — added and taken away by {@code /es cloth show} and {@code hide}, for
 * this session.
 *
 * <p>The cloths are the ones prepared this frame ({@link ClothInstance#listPrepared}), listed only while this is drawn:
 * with F3+B off a cloth pays nothing, with it on one add a frame. Nothing here allocates.
 */
public final class ClothOutlines {

    /** What is drawn to start with: the surface and what it hits */
    public static final int DEFAULT_VIEWS = ClothDebugLines.bits(View.SIMULATION_MESH, View.COLLIDERS);

    private static int views = DEFAULT_VIEWS;

    private static final ClothDebugLines LINES = new ClothDebugLines();
    private static final Matrix4f TO_CAMERA = new Matrix4f();

    private static int lastCloths;
    private static int lastLines;

    private ClothOutlines() {}

    /** Whether F3+B draws a view of the cloths. */
    public static boolean shows(View view) {
        return (views & view.bit()) != 0;
    }

    /** Adds a view to what F3+B draws over the cloths, or takes it away. */
    public static void show(View view, boolean on) {
        views = on ? views | view.bit() : views & ~view.bit();
    }

    /** The views drawn, a {@link View#bit} each. */
    public static int views() {
        return views;
    }

    /** Back to the surface and its colliders. */
    public static void resetViews() {
        views = DEFAULT_VIEWS;
    }

    /**
     * Whether the cloths are listed for drawing: on while F3+B shows them, so that the frame after it is turned on has
     * them. Every frame, before anything returns early.
     */
    static void listing(boolean on) {
        ClothInstance.listPrepared(on);
        if (!on) {
            lastCloths = 0;
            lastLines = 0;
        }
    }

    /**
     * Every cloth of the client's level that stepped this frame, into a lines buffer in level space with the camera taken
     * out. After the frame's workers are joined.
     */
    static void draw(VertexConsumer buffer, Matrix4f pose, Vec3 camera, Minecraft minecraft) {
        lastCloths = 0;
        lastLines = 0;
        Level level = minecraft.level;
        List<ClothInstance> cloths = ClothInstance.prepared();
        for (int i = 0; i < cloths.size(); i++) {
            ClothInstance cloth = cloths.get(i);
            ClothSimulation simulation = cloth.simulation();
            // an editor's preview cloth is prepared on this thread too, in no level
            if (simulation == null || !cloth.hasResult() || cloth.level() != level) {
                continue;
            }
            // the simulation's origin less the camera's, in doubles, then narrowed: precise however far out
            TO_CAMERA
                    .set(pose)
                    .translate(
                            (float) (simulation.originX() - camera.x),
                            (float) (simulation.originY() - camera.y),
                            (float) (simulation.originZ() - camera.z));
            lastLines += LINES.draw(buffer, cloth, TO_CAMERA, views);
            lastCloths++;
        }
        ClothInstance.clearPrepared();
    }

    /** How many cloths the last frame drew — for a test. */
    public static int lastCloths() {
        return lastCloths;
    }

    /** How many lines the last frame drew over them — for a test. */
    public static int lastLines() {
        return lastLines;
    }
}
