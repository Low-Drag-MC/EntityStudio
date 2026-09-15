package com.lowdragmc.entitystudio.client.render;

/**
 * Where the vertices a draw consumed came from — the one axis along which this renderer degrades.
 *
 * <p>⚠️ <b>Decided per draw, not once at startup</b>, and <b>the difference is never a picture</b>:
 * a client with compute shaders still draws a rigid prop as {@link #RIGID}, and a character the
 * deformation budget turned away still draws, as {@link #VERTEX_SKINNED}. Nothing about a screenshot
 * says which one you are looking at, which is why they are counted ({@link RenderPaths}) and why a
 * scenario can assert the tier it meant to exercise instead of asserting that <i>something</i> drew.
 */
public enum RenderPath {

    /**
     * Deformed by a compute pass into the pool, and drawn from the pool.
     *
     * <p>The deformation happened once however many times the mesh was rasterised this frame, and —
     * when the bones did not move — may not have happened at all.
     */
    COMPUTE_DEFORMED,

    /**
     * Deformed by the vertex shader from a bone palette, once per drawn vertex per pass.
     *
     * <p>The default ({@code DeformCacheUsage.AUTO}) and, measured, the cheaper one in an ordinary
     * single-pass frame. Also where a character lands when it asked for the cache and the pool was
     * full, or when this context has no compute shaders at all.
     */
    VERTEX_SKINNED,

    /**
     * Undeformed geometry drawn straight from the mesh's own GPU buffers.
     *
     * <p>Not a degradation: it is the whole of what a static mesh needs, and it is also what a
     * deformed mesh's draw reduces to once its vertices are in the pool.
     */
    RIGID,

    /**
     * Transformed on the CPU and re-submitted through a vanilla buffer, every frame.
     *
     * <p>⚠️ <b>Always a fault</b>, an order of magnitude slower than any of the above and entirely
     * silent — the picture is right. Scenarios assert this count stays at zero; a client that
     * genuinely cannot compile our shaders is the only honest reason to be here.
     */
    CPU,
}
