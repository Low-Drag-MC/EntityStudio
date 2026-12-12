package com.lowdragmc.entitystudio.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL11;

/**
 * Which winding is a draw's front. Reversed where the whole transform mirrors (an object scaled by -1), so culling and a
 * two-sided material's back face go by the side seen: Unreal reverses both by the view's and the primitive's
 * determinant ({@code CullingSign * DeterminantSign}, doc 37 §10.5). A transform that mirrors twice, as a screen's
 * upside-down projection over a doll's flipped depth does, does not mirror.
 */
public final class Winding {

    private Winding() {}

    /** Whether {@code pose} mirrors, drawn under the projection and model-view set now. */
    public static boolean mirrored(Matrix4fc pose) {
        // a projection that does not mirror has a negative determinant, a perspective one and glOrtho's alike
        return (double) RenderSystem.getProjectionMatrix().determinant()
                        * RenderSystem.getModelViewMatrix().determinant3x3()
                        * pose.determinant3x3()
                > 0.0;
    }

    /** Makes the clockwise winding the front for a mirrored draw, until {@link #end}. */
    public static void begin(boolean mirrored) {
        if (mirrored) {
            GL11.glFrontFace(GL11.GL_CW);
        }
    }

    public static void end(boolean mirrored) {
        if (mirrored) {
            GL11.glFrontFace(GL11.GL_CCW);
        }
    }
}
