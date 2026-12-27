package com.lowdragmc.entitystudio.client.render.mesh;

/**
 * One submesh's place in the concatenated streams; one section is one draw.
 *
 * <p>Nothing in it says how the geometry came to be the shape it is, on purpose and as in Unreal: both its mesh
 * kinds fill the same {@code FMeshBatchElement}, and from there the renderer cannot tell whether it was skinned.
 *
 * @param index      its number in {@link MeshStreams#section(int)}: a submesh has one for each level of its mesh
 * @param baseVertex added to every index and to {@code gl_VertexID}: where this submesh's vertices start in each
 *                   stream
 * @param indexOffset where its indices start, counted in indices rather than bytes
 * @param skinned    whether it carries joint influences. Per section, not per mesh: a rigged model often carries a
 *                   prop submesh with no weights, and a pass that assumed otherwise would move it by whatever is in
 *                   joint 0
 */
public record MeshSection(
        int index,
        int materialSlot,
        int baseVertex,
        int vertexCount,
        int indexOffset,
        int indexCount,
        boolean skinned) {

    /** Where this section's indices start, in bytes — what {@code glDrawElements} wants. */
    public long indexByteOffset() {
        return (long) indexOffset * Integer.BYTES;
    }
}
