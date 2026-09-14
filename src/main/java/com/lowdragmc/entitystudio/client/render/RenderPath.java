package com.lowdragmc.entitystudio.client.render;

/**
 * Where the vertices a draw consumed came from — the one axis along which this renderer degrades.
 *
 * <p>Four answers, ordered best to worst, and <b>which one a given submesh got is decided per draw
 * rather than once at startup</b>: a client with compute shaders still draws a rigid prop as
 * {@link #RIGID}, and an entity the deformation budget turned away still draws, as
 * {@link #VERTEX_SKINNED}. That is the whole point of naming them — the difference between the
 * tiers is a number, never a picture, so nothing about a screenshot can tell you which one you are
 * looking at.
 *
 * <p>Counted by {@link RenderPaths}, which is what lets a scenario assert the tier it meant to
 * exercise instead of asserting that <i>something</i> was drawn.
 */
public enum RenderPath {

    /**
     * Deformed by a compute pass into a buffer, and drawn from that buffer.
     *
     * <p>The deformation happened once regardless of how many times the mesh was rasterised this
     * frame, and — when the bones did not move — may not have happened at all.
     */
    COMPUTE_DEFORMED,

    /**
     * Deformed by the vertex shader from a bone palette, once per drawn vertex per pass.
     *
     * <p>Correct and fast; it is what every client got before the compute path existed and what a
     * client without GL 4.3 still gets. Also what an entity gets when it is too small on screen, or
     * too far down the memory budget, to be worth a deformed copy of its geometry.
     */
    VERTEX_SKINNED,

    /**
     * Undeformed geometry drawn straight from the mesh's own GPU buffers.
     *
     * <p>Not a degradation — it is the whole of what a static mesh needs, and it is also what a
     * deformed mesh's draw reduces to once its vertices are in a buffer. That those two are the
     * same case is the reason the deformation seam is a buffer substitution rather than a second
     * kind of renderer.
     */
    RIGID,

    /**
     * Transformed on the CPU and re-submitted through a vanilla buffer, every frame.
     *
     * <p>⚠️ <b>Always a fault.</b> It is an order of magnitude slower than any of the above and
     * entirely silent — the picture is right. Scenarios assert this count stays at zero; a client
     * that genuinely cannot compile our shaders is the only honest reason to be here.
     */
    CPU,
}
