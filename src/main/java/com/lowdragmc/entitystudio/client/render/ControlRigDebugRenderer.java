package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.RigDrawing;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigComponent;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;

/**
 * The Control Rigs the debugger is looking at, drawn where they are in the world: each control's shape in its
 * colour, and whatever the rig's own nodes asked to have drawn (a foot's marker, a line to an aim). Through the
 * body, since a rig is inside one.
 *
 * <p>A rig is drawn for as long as somebody goes on saying they are looking at it ({@link #show}), and stops being
 * drawn a moment after they stop: the debugger's surfaces say so every frame they describe it, and have no other
 * moment to say they have stopped (a card on {@code F3 + E} has no closing).
 *
 * @implNote Unreal keeps a rig's draw interface in the game only under {@code ControlRig.EnableDrawInterfaceInGame}
 *     ({@code ControlRig.cpp:70, 1068-1075}), off by default, and a rig there records nothing otherwise. Here a rig
 *     records what its nodes draw whether or not anybody looks (into arrays it keeps, so nothing is allocated), and
 *     it is only the drawing of it that waits for somebody to look.
 */
public final class ControlRigDebugRenderer {

    /** How long a rig goes on being drawn after it was last said to be looked at, in nanoseconds. */
    private static final long KEPT = 250_000_000L;

    /** The least half a point's square is, in blocks: a point under the eye's nose is still a mark. */
    private static final float MIN_POINT = 0.004f;

    private static final Map<ControlRig, Long> SHOWN = new WeakHashMap<>();

    private ControlRigDebugRenderer() {}

    /** Says a rig is being looked at now. Asked every frame it is; on the render thread. */
    public static void show(ControlRig rig) {
        SHOWN.put(rig, System.nanoTime());
    }

    /** Whether a rig is being drawn: for a test. */
    public static boolean isShown(ControlRig rig) {
        Long at = SHOWN.get(rig);
        return at != null && System.nanoTime() - at <= KEPT;
    }

    /**
     * Draws them, after the whole world ({@code RenderLevelStageEvent.Stage.AFTER_LEVEL}) and not with the other
     * outlines after the entities: a body's meshes are drawn after that stage, and lines drawn at it are under the
     * very body they are of. By then the world's renderer has taken the camera's turn off the model-view, so it is
     * put back for as long as this draws (as the Game view's handle does, {@code GameGizmo.draw}).
     *
     * @param cameraTurn the stage's model-view matrix
     */
    public static void render(Matrix4f cameraTurn, MultiBufferSource.BufferSource bufferSource, Camera camera) {
        List<ControlRigComponent> asked = ControlRigComponent.drawnWithin(KEPT);
        if (SHOWN.isEmpty() && asked.isEmpty()) {
            return;
        }
        // Joined before a rig is read: its drawing is cleared and filled again as it runs (read then, it is some of
        // its points), and its elements work their transforms out as they are asked for, which is writing to them.
        // The frame's backstop has not run yet on a frame nothing with a mount was drawn in.
        ESAnimParallel.await();
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        try {
            modelView.mul(cameraTurn);
            RenderSystem.applyModelViewMatrix();
            draw(new PoseStack().last().pose(), bufferSource, camera, asked);
        } finally {
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    private static void draw(
            Matrix4f pose,
            MultiBufferSource.BufferSource bufferSource,
            Camera camera,
            List<ControlRigComponent> asked) {
        long now = System.nanoTime();
        Vec3 eye = camera.getPosition();
        VertexConsumer lines = bufferSource.getBuffer(ESRenderTypes.levelXrayLines());
        Vector3f a = new Vector3f();
        Vector3f b = new Vector3f();
        Minecraft minecraft = Minecraft.getInstance();
        // how many blocks one pixel is at one block away, and how many of the screen's pixels one of the GUI's is:
        // a point's size is said in the GUI's, as a line's thickness in a graph is
        double pixelAtOne = 2.0
                * Math.tan(Math.toRadians(minecraft.options.fov().get()) / 2.0)
                / Math.max(1, minecraft.getWindow().getHeight());
        double guiScale = Math.max(1.0, minecraft.getWindow().getGuiScale());
        Vector3f left = camera.getLeftVector();
        Vector3f up = camera.getUpVector();
        RigDrawing.Sink sink = new RigDrawing.Sink() {
            @Override
            public void segment(Vector3f from, Vector3f to, int argb) {
                // the rig's world is the level's; what is drawn is from the eye
                a.set((float) (from.x - eye.x), (float) (from.y - eye.y), (float) (from.z - eye.z));
                b.set((float) (to.x - eye.x), (float) (to.y - eye.y), (float) (to.z - eye.z));
                ColliderOutlines.segment(lines, pose, a, b, argb);
            }

            @Override
            public void point(Vector3f at, float size, int argb) {
                float x = (float) (at.x - eye.x);
                float y = (float) (at.y - eye.y);
                float z = (float) (at.z - eye.z);
                // Sized on screen, as the node asks for it in pixels and as every other point drawn for
                // debugging here is (DebugDrawRenderer): a square facing the eye, crossed, since a line pass
                // fills nothing.
                float distance = (float) Math.sqrt(x * x + y * y + z * z);
                float half = Math.max(MIN_POINT, (float) (distance * pixelAtOne * Math.max(1f, size) * guiScale / 2.0));
                float lx = left.x * half, ly = left.y * half, lz = left.z * half;
                float ux = up.x * half, uy = up.y * half, uz = up.z * half;
                ColliderOutlines.segment(
                        lines,
                        pose,
                        a.set(x + lx + ux, y + ly + uy, z + lz + uz),
                        b.set(x - lx + ux, y - ly + uy, z - lz + uz),
                        argb);
                ColliderOutlines.segment(
                        lines,
                        pose,
                        a.set(x - lx + ux, y - ly + uy, z - lz + uz),
                        b.set(x - lx - ux, y - ly - uy, z - lz - uz),
                        argb);
                ColliderOutlines.segment(
                        lines,
                        pose,
                        a.set(x - lx - ux, y - ly - uy, z - lz - uz),
                        b.set(x + lx - ux, y + ly - uy, z + lz - uz),
                        argb);
                ColliderOutlines.segment(
                        lines,
                        pose,
                        a.set(x + lx - ux, y + ly - uy, z + lz - uz),
                        b.set(x + lx + ux, y + ly + uy, z + lz + uz),
                        argb);
                ColliderOutlines.segment(
                        lines,
                        pose,
                        a.set(x + lx + ux, y + ly + uy, z + lz + uz),
                        b.set(x - lx - ux, y - ly - uy, z - lz - uz),
                        argb);
                ColliderOutlines.segment(
                        lines,
                        pose,
                        a.set(x - lx + ux, y - ly + uy, z - lz + uz),
                        b.set(x + lx - ux, y + ly - uy, z + lz - uz),
                        argb);
            }
        };
        for (Iterator<Map.Entry<ControlRig, Long>> each = SHOWN.entrySet().iterator(); each.hasNext(); ) {
            Map.Entry<ControlRig, Long> entry = each.next();
            if (now - entry.getValue() > KEPT) {
                each.remove();
                continue;
            }
            ControlRig rig = entry.getKey();
            RigDrawing.controls(rig, sink);
            RigDrawing.drawn(rig, sink);
        }
        // what a Control Rig component's own switches ask for, for as long as it goes on solving
        for (ControlRigComponent component : asked) {
            ControlRig rig = component.currentRig();
            if (rig == null) {
                continue;
            }
            if (component.drawsBones()) {
                RigDrawing.bones(rig, sink);
            }
            if (component.showsDebugDrawing() && !isShown(rig)) {
                RigDrawing.drawn(rig, sink);
            }
        }
        bufferSource.endBatch(ESRenderTypes.levelXrayLines());
    }
}
