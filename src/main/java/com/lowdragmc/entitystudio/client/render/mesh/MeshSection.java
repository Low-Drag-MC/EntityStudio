package com.lowdragmc.entitystudio.client.render.mesh;

/**
 * One submesh's place in the concatenated streams — <b>one section is one draw</b>.
 *
 * <p>A plain record on purpose, and the reason is Unreal's: its two mesh kinds never unified their
 * section structs ({@code FStaticMeshSection} and {@code FSkelMeshRenderSection} carry the same
 * fields under different names to this day), but both <i>fill the same descriptor</i> —
 * {@code FMeshBatchElement} — and from there the renderer has no idea whether what it is drawing was
 * skinned. Converging at a struct rather than at a class is what keeps one draw path honest.
 *
 * <p>So this is the whole of what a draw needs, and nothing here says how the geometry got to be
 * the shape it is.
 *
 * @param index        the submesh's index in its {@code Mesh}, so a caller can get back to it
 * @param materialSlot which material slot fills it — the mesh partitions triangles, the renderer
 *                     component decides what dresses them
 * @param baseVertex   added to every index and to {@code gl_VertexID}: where this submesh's
 *                     vertices start in each stream
 * @param vertexCount  vertices in this submesh
 * @param indexOffset  where its indices start, counted in indices rather than bytes
 * @param indexCount   indices in this submesh, always a multiple of three
 * @param skinned      whether it carries joint influences. ⚠️ Asked <b>per section</b>, not per
 *                     mesh: a rigged model routinely carries a prop submesh with no weights, and a
 *                     deformation pass that assumed otherwise would move it by whatever happened to
 *                     be in joint 0
 */
public record MeshSection(int index, int materialSlot, int baseVertex, int vertexCount,
                          int indexOffset, int indexCount, boolean skinned) {

    /** Where this section's indices start, in bytes — what {@code glDrawElements} wants. */
    public long indexByteOffset() {
        return (long) indexOffset * Integer.BYTES;
    }
}
