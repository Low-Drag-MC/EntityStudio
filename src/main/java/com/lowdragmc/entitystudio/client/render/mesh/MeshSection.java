package com.lowdragmc.entitystudio.client.render.mesh;

/**
 * One submesh's place in the concatenated streams — <b>one section is one draw</b>.
 *
 * <p>This is the whole of what a draw needs, and nothing in it says how the geometry came to be the
 * shape it is. That is deliberate and it is Unreal's arrangement: both its mesh kinds fill the same
 * descriptor ({@code FMeshBatchElement}), and from there the renderer cannot tell whether what it is
 * drawing was skinned.
 *
 * @param baseVertex added to every index <b>and to {@code gl_VertexID}</b>: where this submesh's
 *                   vertices start in each stream
 * @param indexOffset where its indices start, counted in indices rather than bytes
 * @param skinned    whether it carries joint influences. ⚠️ Per <b>section</b>, not per mesh: a
 *                   rigged model routinely carries a prop submesh with no weights, and a pass that
 *                   assumed otherwise would move it by whatever happened to be in joint 0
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
