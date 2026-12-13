package com.lowdragmc.entitystudio.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.GL11;

/**
 * A two-sided pass that blends, drawn a side at a time: its back faces, then its front faces, so a closed shell's near
 * side is blended over its far side whatever order its triangles were authored in (doc 77 §8.15.2; HDRP's "back then
 * front rendering"). A blending pass writes no depth ({@link DrawMaterial#depthWrite()}), so its own triangles do not
 * hide one another, and drawn at once a far face authored after a near one is painted over it. Two draws and twice the
 * vertex work for such a pass, the same pixels.
 *
 * <p>Not for a mesh whose triangles are sorted back to front already: split by side, a near back face would go out
 * before a far front face. Not a cure for a folded or crossed mesh either, whose front faces overlap one another.
 *
 * <p>The side is chosen by which faces are culled, not by turning the winding round as {@code PackBackFaces} has to for
 * a pack's program: {@code gl_FrontFacing} stays true to the face, which our programs light a back face by, and a
 * mirrored draw ({@link Winding}) culls by its own front.
 */
public final class BackThenFront {

    private BackThenFront() {}

    public static boolean splits(DrawMaterial pass, boolean sorted) {
        return pass.twoSided() && pass.blends() && !sorted;
    }

    /** The front faces culled, for the back ones to be drawn. */
    public static void back() {
        RenderSystem.enableCull();
        GL11.glCullFace(GL11.GL_FRONT);
    }

    /** The back faces culled, for the front ones. */
    public static void front() {
        GL11.glCullFace(GL11.GL_BACK);
    }

    /** Two-sided again, as the pass's state has it ({@link DrawMaterial#applyState()}). */
    public static void end() {
        RenderSystem.disableCull();
    }
}
