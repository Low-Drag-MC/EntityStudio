package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.FloatBuffer;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;

/**
 * A two-sided pass the pack's entity program lights, drawn a side at a time so its back faces are lit with their
 * normals turned round (doc 37 §10), as our own programs light them by {@code gl_FrontFacing}. A pack's program cannot
 * be told to, so its back faces are drawn first as if they were its front: the other winding taken for the front, the
 * front culled, under a negated {@code gl_NormalMatrix}; then the front faces. Every face drawn is a front face to the
 * program, which a program that turns the normal round on a back face itself (Complementary's "Inverted Normal
 * Workaround", 5 of the 22 packs read the facing) would otherwise turn back. Back first, so a see-through pass blends
 * its near side over its far one. A graph's code in the program is told which side it is drawing, as the facing no
 * longer says ({@code es_BackFaces}).
 *
 * <p>Drawn once, as it is: into a shadow map, which lights nothing, and in a sorted order, as what blends writes depth
 * under a pack, and split by side, a near back face of a crossed or folded mesh would hide the far front faces the order
 * draws before it. Its back faces are lit as they face.
 */
final class PackBackFaces {

    /** {@code gl_NormalMatrix}, which Iris fills as the program is applied. */
    private static final String NORMAL_MATRIX = "NormalMat";

    private final Uniform normalMatrix;

    @Nullable
    private final GraphSurfaceUniforms surface;

    private final boolean mirrored;

    private PackBackFaces(Uniform normalMatrix, @Nullable GraphSurfaceUniforms surface, boolean mirrored) {
        this.normalMatrix = normalMatrix;
        this.surface = surface;
        this.mirrored = mirrored;
    }

    /**
     * With the pass's program applied, sets up the back faces of one lit on both sides; {@link #front} is called once
     * they are drawn. Null for a pass drawn once, as it is.
     *
     * @param surface  the graph's surface the program draws, or null for the pack's own program
     * @param mirrored whether the draw's front winding is already the clockwise one ({@code Winding})
     */
    @Nullable
    static PackBackFaces back(
            DrawMaterial material,
            ShaderInstance shader,
            @Nullable GraphSurfaceUniforms surface,
            boolean shadowPass,
            boolean sorted,
            boolean mirrored) {
        if (!material.twoSided() || !material.litByPack() || shadowPass || sorted) {
            return null;
        }
        Uniform normalMatrix = shader.getUniform(NORMAL_MATRIX);
        if (normalMatrix == null) {
            return null;
        }
        PackBackFaces split = new PackBackFaces(normalMatrix, surface, mirrored);
        RenderSystem.enableCull();
        split.turn(true);
        return split;
    }

    /** Sets up the front faces after the back ones. */
    void front() {
        turn(false);
    }

    /** Sets up the back faces after the front ones, for the next body drawn in the same pass. */
    void next() {
        turn(true);
    }

    private void turn(boolean back) {
        negate(normalMatrix);
        GL11.glFrontFace(mirrored == back ? GL11.GL_CCW : GL11.GL_CW);
        if (surface != null) {
            surface.backFaces(back);
        }
    }

    private static void negate(Uniform uniform) {
        FloatBuffer values = uniform.getFloatBuffer();
        for (int i = 0; i < uniform.getCount(); i++) {
            values.put(i, -values.get(i));
        }
        uniform.upload();
    }
}
