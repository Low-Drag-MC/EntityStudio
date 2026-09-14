package com.lowdragmc.entitystudio.client.render.deform;

/**
 * Which parts of a vertex a deformation stage writes — <b>declared before it runs</b>.
 *
 * <p>Straight from Unreal's {@code EMeshDeformerOutputBuffer}, and for its reason: the draw side has
 * to know which streams to take from the deformation and which to take from the mesh, and it has to
 * know that while it is still deciding what to bind. Asking afterwards is too late, and asking the
 * stage what it did would make every new stage a change to the renderer.
 *
 * <p>A bitmask rather than an enum because a stage writes several, and because the combination is
 * what the draw acts on.
 */
public final class DeformOutput {

    /** Vertex positions. Every stage writes these; a stage that did not would not be a deformation. */
    public static final int POSITION = 1;

    /** Vertex normals, renormalised. */
    public static final int NORMAL = 1 << 1;

    /**
     * Tangents.
     *
     * <p>Declared and produced by nothing yet: our lighting is vanilla's entity lighting, which has
     * no tangent frame to feed. It is named here because the <i>question</i> already exists — Unreal
     * recomputes tangents as a second compute pass over the same buffer — and a stage that starts
     * writing them should be adding a flag rather than teaching the draw path a new concept.
     */
    public static final int TANGENT = 1 << 2;

    /** Vertex colours. Same status as {@link #TANGENT}: the slot exists, nothing fills it. */
    public static final int COLOR = 1 << 3;

    private DeformOutput() {
    }

    public static boolean has(int outputs, int flag) {
        return (outputs & flag) != 0;
    }
}
