package com.lowdragmc.entitystudio.client.render.mesh;

import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.runtime.ESViewMetrics;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Which level of a mesh is drawn (doc 99 §2.2): the coarsest whose difference from the mesh spans no more than
 * {@link #PIXELS} of the screen where the mesh is, in the middle of the screen: by how far it is, which does not change
 * as the camera turns, so toward the corners of a wide view it may span two or three. So nothing is kept from one frame
 * to the next, and little is seen as a mesh goes from one level to another. Render thread.
 *
 * @implNote Unreal's {@code CalculateViewDistance} turns the same measure into a distance per level, at eight pixels:
 *     its measure is a reduction's mean error, ours the furthest any part of the level is off.
 */
public final class MeshLevels {

    public static final float PIXELS = 1f;

    private static final Matrix4f VIEW = new Matrix4f();
    private static final Vector3f MIDDLE = new Vector3f();
    private static final Vector3f AT = new Vector3f();

    private MeshLevels() {}

    /**
     * The level to draw {@code mesh} at under {@code pose}, 0 for the mesh itself.
     *
     * @param palette the skinning it is drawn with: a skinned mesh is posed at its tree's root, so where its object and
     *                its bones put it is in the palette
     */
    public static int pick(Mesh mesh, Matrix4f pose, @Nullable SkinPalette palette) {
        if (mesh.lodCount() == 0) {
            return 0;
        }
        double scale = scaleOf(pose, palette);
        return pick(mesh, pixelsPerBlock(mesh, pose, palette, scale) * scale);
    }

    /** The coarsest level that is off by no more than {@link #PIXELS} where a unit of the mesh is {@code pixels} long. */
    static int pick(Mesh mesh, double pixels) {
        int level = mesh.lodCount();
        while (level > 0 && !(mesh.lod(level).error() * pixels <= PIXELS)) {
            level--;
        }
        return level;
    }

    /** How far off a level is drawn from in the level, in blocks, for a mesh of its own size. */
    public static double from(Mesh mesh, int level) {
        return level == 0 ? 0 : mesh.lod(level).error() * worldPixels() / PIXELS;
    }

    /** The largest axis scale of the pose, times the largest of the skinning matrices'. */
    public static double scaleOf(Matrix4f pose, @Nullable SkinPalette palette) {
        double scaleSq = largestAxisSq(pose);
        if (palette != null && palette.size() > 0) {
            float joints = 0f;
            for (int i = 0; i < palette.size(); i++) {
                joints = Math.max(joints, largestAxisSq(palette.matrix(i)));
            }
            scaleSq *= joints;
        }
        return Math.sqrt(scaleSq);
    }

    private static float largestAxisSq(Matrix4f m) {
        float x = m.m00() * m.m00() + m.m01() * m.m01() + m.m02() * m.m02();
        float y = m.m10() * m.m10() + m.m11() * m.m11() + m.m12() * m.m12();
        float z = m.m20() * m.m20() + m.m21() * m.m21() + m.m22() * m.m22();
        return Math.max(x, Math.max(y, z));
    }

    /** How many pixels a block is long at the part of the mesh nearest the camera. */
    private static double pixelsPerBlock(Mesh mesh, Matrix4f pose, @Nullable SkinPalette palette, double scale) {
        double atOneBlock;
        if (IrisCompat.isShadowPass()) {
            // as the camera sees it, not the sun: what casts a shadow is what takes it
            atOneBlock = worldPixels();
            if (atOneBlock == 0) {
                return Double.POSITIVE_INFINITY; // not known yet
            }
            IrisCompat.poseView(VIEW).invert();
        } else {
            Matrix4f projection = RenderSystem.getProjectionMatrix();
            atOneBlock = Math.abs(projection.m11()) * GlStateManager.Viewport.height() / 2;
            if (projection.m23() == 0f) {
                return atOneBlock; // no nearer, no larger
            }
            VIEW.set(RenderSystem.getModelViewMatrix());
        }
        float[] box = mesh.bounds();
        double around = Math.sqrt(square(box[3] - box[0]) + square(box[4] - box[1]) + square(box[5] - box[2])) / 2;
        MIDDLE.set((box[0] + box[3]) / 2, (box[1] + box[4]) / 2, (box[2] + box[5]) / 2);
        double nearest = Double.POSITIVE_INFINITY;
        int joints = palette == null ? 0 : palette.size();
        for (int i = 0; i < Math.max(1, joints); i++) {
            AT.set(MIDDLE);
            if (joints > 0) {
                palette.matrix(i).transformPosition(AT);
            }
            nearest = Math.min(
                    nearest, VIEW.transformPosition(pose.transformPosition(AT)).length());
        }
        return atOneBlock / Math.max(1e-3, nearest - around * scale);
    }

    /** How many pixels a block is long one block from the level's camera; 0 before the first frame of a level. */
    private static double worldPixels() {
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        return ESViewMetrics.screenMultiple() * (double) Math.min(main.width, main.height);
    }

    private static double square(double x) {
        return x * x;
    }
}
