package com.lowdragmc.entitystudio.client.render.mesh;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.jetbrains.annotations.Nullable;

/**
 * How a {@link Mesh}'s vertices are arranged for the GPU: <b>three streams, split by what changes
 * them</b>, plus one index buffer, with every submesh concatenated into each.
 *
 * <h2>Why three and not one</h2>
 *
 * <p>Because one of them gets replaced. A deformation pass — skinning, morph targets, anything
 * later — rewrites positions and normals and touches nothing else, so those two are
 * {@link #GEOMETRY_STRIDE the geometry stream} and everything else stays where it is. That is
 * Unreal's arrangement for the same reason: {@code FSkeletalMeshLODRenderData} embeds
 * {@code FStaticMeshVertexBuffers} verbatim and adds a skin-weight buffer beside it, and its GPU
 * skin cache writes only the position and tangent streams while UVs and colours keep pointing at
 * the original asset buffers.
 *
 * <p>The payoff is the one that matters for this whole refactor: <b>a deformed mesh and a static
 * mesh differ only in which buffer the geometry stream is bound to</b> — not in their shader, their
 * vertex layout, or the code that issues the draw.
 *
 * <p>⚠️ <b>We interleave position with the normal where Unreal keeps position alone.</b> Unreal
 * splits it because its depth-only and shadow passes bind a position-only stream and read half the
 * bytes. Minecraft has no depth prepass and no shadow pass, so that split would buy nothing here
 * and cost a second fetch in every shader that wants both.
 *
 * <pre>
 *   geometry  position 3 x float            12B    ← what a deform pass writes
 *             normal   3 x byte snorm + pad  4B
 *                                           ----
 *                                            16B   (one uvec4 in std430 — see the compute shaders)
 *
 *   static    uv0      2 x float             8B    ← never deformed, never copied per instance
 *             color    4 x ubyte             4B
 *                                           ----
 *                                            12B
 *
 *   skin      joints   4 x ubyte             4B    ← read by the deform pass, and by the
 *             weights  4 x ubyte             4B      vertex-shader fallback; never by a
 *                                           ----     draw that consumes deformed geometry
 *                                             8B
 * </pre>
 *
 * <p>36 bytes a vertex against the 44 of the single interleaved format this replaced — but the split
 * matters more than the saving: a deformed draw binds only the 12, since the other 16 come from the
 * deformation's output and the remaining 8 were only ever its input.
 *
 * <p><b>Pure.</b> No GL, no Minecraft rendering types — it arranges bytes, and
 * {@link MeshRenderData} uploads them. That is what lets every piece of arithmetic here be tested
 * without a graphics context, which for packing and quantisation is the difference between a test
 * and a screenshot.
 */
public final class MeshStreams {

    /** position (3 x float) + normal (3 x byte, normalised) + one byte of padding. */
    public static final int GEOMETRY_STRIDE = 16;
    /** uv0 (2 x float) + colour (4 x ubyte). */
    public static final int STATIC_STRIDE = 12;
    /** joint indices (4 x ubyte) + weights (4 x ubyte, read as integers and scaled in the shader). */
    public static final int SKIN_STRIDE = 8;

    // Where each attribute sits inside its stream. Here rather than in the code that sets up the
    // vertex pointers, because the writers below produce these offsets by construction and a second
    // copy of them somewhere else is a copy that can be edited on its own.
    public static final int POSITION_OFFSET = 0;
    public static final int NORMAL_OFFSET = 12;
    public static final int UV0_OFFSET = 0;
    public static final int COLOR_OFFSET = 8;
    public static final int JOINTS_OFFSET = 0;
    public static final int WEIGHTS_OFFSET = 4;

    /** What a weight quantises to when a vertex is fully held by one joint. */
    private static final int WEIGHT_ONE = 255;

    private final Mesh mesh;
    private final MeshSection[] sections;
    private final int vertexCount;
    private final int indexCount;
    private final boolean anySkinned;
    /** Lazily built by {@link #centroids()} — most meshes are never sorted. */
    @Nullable
    private float[] centroids;

    public MeshStreams(Mesh mesh) {
        this.mesh = mesh;
        this.sections = new MeshSection[mesh.submeshCount()];
        int baseVertex = 0;
        int indexOffset = 0;
        boolean skinned = false;
        for (int s = 0; s < mesh.submeshCount(); s++) {
            SubMesh submesh = mesh.submesh(s);
            sections[s] = new MeshSection(
                    s,
                    submesh.materialSlot(),
                    baseVertex,
                    submesh.vertexCount(),
                    indexOffset,
                    submesh.indices().length,
                    submesh.isSkinned());
            baseVertex += submesh.vertexCount();
            indexOffset += submesh.indices().length;
            skinned |= submesh.isSkinned();
        }
        this.vertexCount = baseVertex;
        this.indexCount = indexOffset;
        this.anySkinned = skinned;
    }

    /** One per submesh, in the mesh's own order, carrying where that submesh sits in the streams. */
    public MeshSection[] sections() {
        return sections.clone();
    }

    public MeshSection section(int index) {
        return sections[index];
    }

    public int sectionCount() {
        return sections.length;
    }

    /** Vertices across every submesh — the length of each stream. */
    public int vertexCount() {
        return vertexCount;
    }

    /** Indices across every submesh. Each section's are written relative to its own base vertex. */
    public int indexCount() {
        return indexCount;
    }

    /**
     * Triangle centroids in model space, three floats each, in index order across the whole mesh —
     * what a depth sort orders by.
     *
     * <p>Computed once and kept, because they do not change: a rigid mesh's vertices are the mesh's,
     * and the camera moving is handled by transforming the <i>camera</i> into this space rather than
     * these into the camera's. That is the difference between a matrix multiply per frame and one
     * per triangle per frame.
     *
     * <p>⚠️ Model space, so this is only the truth for geometry drawn as authored — which is what
     * sorting is offered on ({@code MeshRendererComponent}). A deformed subject's triangles have
     * moved and these would order the wrong thing.
     */
    public float[] centroids() {
        if (centroids == null) {
            centroids = computeCentroids();
        }
        return centroids;
    }

    private float[] computeCentroids() {
        float[] out = new float[indexCount / 3 * 3];
        int at = 0;
        for (int s = 0; s < sections.length; s++) {
            SubMesh submesh = mesh.submesh(s);
            float[] positions = submesh.positions();
            int[] indices = submesh.indices();
            for (int i = 0; i + 2 < indices.length; i += 3) {
                int a = indices[i] * 3;
                int b = indices[i + 1] * 3;
                int c = indices[i + 2] * 3;
                out[at] = (positions[a] + positions[b] + positions[c]) / 3f;
                out[at + 1] = (positions[a + 1] + positions[b + 1] + positions[c + 1]) / 3f;
                out[at + 2] = (positions[a + 2] + positions[b + 2] + positions[c + 2]) / 3f;
                at += 3;
            }
        }
        return out;
    }

    /**
     * Whether any submesh carries joint influences.
     *
     * <p>False means the skin stream is never written and never allocated — a static mesh does not
     * pay eight bytes a vertex to say it has no bones, which is exactly what the single format it
     * used to ride made it do (it pinned every vertex to joint 0 with full weight).
     */
    public boolean isSkinned() {
        return anySkinned;
    }

    public int geometryBytes() {
        return vertexCount * GEOMETRY_STRIDE;
    }

    public int staticBytes() {
        return vertexCount * STATIC_STRIDE;
    }

    public int skinBytes() {
        return anySkinned ? vertexCount * SKIN_STRIDE : 0;
    }

    public int indexBytes() {
        return indexCount * Integer.BYTES;
    }

    // ------------------------------------------------------------------ writing

    /**
     * Writes the geometry stream: every submesh's positions and normals, in section order.
     *
     * @param deformed when non-null, the positions and normals to write <b>in place of</b> the
     *                 submesh's own — a morph target's deformed copy, indexed by the submesh index.
     *                 An entry may be null, meaning that submesh is undeformed.
     */
    public void writeGeometry(ByteBuffer out, @Nullable Deformed[] deformed) {
        requireNativeOrder(out);
        for (int s = 0; s < sections.length; s++) {
            SubMesh submesh = mesh.submesh(s);
            Deformed override = deformed == null ? null : deformed[s];
            float[] positions = override == null ? submesh.positions() : override.positions();
            float[] normals = override == null ? submesh.normals() : override.normals();
            for (int v = 0; v < submesh.vertexCount(); v++) {
                int p = v * 3;
                out.putFloat(positions[p]).putFloat(positions[p + 1]).putFloat(positions[p + 2]);
                out.put(packNormal(normals[p]))
                        .put(packNormal(normals[p + 1]))
                        .put(packNormal(normals[p + 2]))
                        .put((byte) 0);
            }
        }
    }

    /**
     * Writes the static stream: UV and vertex colour.
     *
     * <p>⚠️ <b>The colour is new to the GPU path.</b> The old interleaved format had no room for it,
     * so {@code SubMesh.colors()} was applied by the CPU submission path and dropped by the GPU one
     * — the same model looked different depending on which path drew it, and the GPU path is the
     * one everybody is on. A mesh without colours writes opaque white, which is the identity for
     * the multiply the shader does.
     */
    public void writeStatic(ByteBuffer out) {
        requireNativeOrder(out);
        for (int s = 0; s < sections.length; s++) {
            SubMesh submesh = mesh.submesh(s);
            float[] uv0 = submesh.uv0();
            byte[] colors = submesh.colors();
            for (int v = 0; v < submesh.vertexCount(); v++) {
                out.putFloat(uv0[v * 2]).putFloat(uv0[v * 2 + 1]);
                if (colors == null) {
                    out.put((byte) 0xFF).put((byte) 0xFF).put((byte) 0xFF).put((byte) 0xFF);
                } else {
                    int c = v * 4;
                    out.put(colors[c]).put(colors[c + 1]).put(colors[c + 2]).put(colors[c + 3]);
                }
            }
        }
    }

    /**
     * Writes the skin stream, or nothing when {@link #isSkinned()} is false.
     *
     * <p>An unskinned submesh inside a skinned mesh writes joint 0 at full weight — it has to write
     * something, the stream is one array across the whole mesh, and "held rigidly by the first
     * joint" is what an unskinned vertex in a rigged model means.
     */
    public void writeSkin(ByteBuffer out) {
        if (!anySkinned) {
            return;
        }
        requireNativeOrder(out);
        byte[] quantised = new byte[4];
        for (int s = 0; s < sections.length; s++) {
            SubMesh submesh = mesh.submesh(s);
            byte[] joints = submesh.joints();
            float[] weights = submesh.weights();
            for (int v = 0; v < submesh.vertexCount(); v++) {
                if (joints == null) {
                    out.put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 0);
                    out.put((byte) WEIGHT_ONE).put((byte) 0).put((byte) 0).put((byte) 0);
                    continue;
                }
                int j = v * 4;
                out.put(joints[j]).put(joints[j + 1]).put(joints[j + 2]).put(joints[j + 3]);
                quantiseWeights(weights, j, quantised);
                out.put(quantised);
            }
        }
    }

    /**
     * Writes the index buffer, each section's indices relative to its own base vertex.
     *
     * <p>Indices stay submesh-local rather than being offset into the concatenated stream, because
     * the draw supplies the offset: {@code glDrawElementsBaseVertex} adds the section's base vertex
     * to every index <i>and</i> to {@code gl_VertexID}, so the attribute fetch and the shader's own
     * vertex id agree. Baking the offset in instead would make the two disagree the moment a shader
     * started pulling a stream by id, which is exactly what the deformed path does.
     */
    public void writeIndices(ByteBuffer out) {
        requireNativeOrder(out);
        for (int s = 0; s < sections.length; s++) {
            for (int index : mesh.submesh(s).indices()) {
                out.putInt(index);
            }
        }
    }

    /**
     * ⚠️ <b>The one mistake in this file that no test of the arithmetic would catch.</b>
     *
     * <p>GL reads a buffer in the machine's native byte order; {@link ByteBuffer}'s default — for
     * {@code allocate} <i>and</i> for {@code allocateDirect} — is big-endian. Getting it wrong does
     * not throw, does not corrupt memory and does not fail a unit test that reads the bytes back
     * with the same buffer: it produces a model whose vertices are at coordinates like 1e-41, which
     * on screen is nothing at all. LWJGL's {@code memAlloc} already hands back native order, so this
     * only ever fires for a caller that built its own buffer — which is every test.
     */
    private static void requireNativeOrder(ByteBuffer out) {
        if (out.order() != ByteOrder.nativeOrder()) {
            throw new IllegalArgumentException(
                    "vertex data has to be written in the machine's native byte order, and this " + "buffer is "
                            + out.order() + " — GL will read it as garbage");
        }
    }

    // ------------------------------------------------------------------ packing

    /**
     * A normal component as a signed byte over [-1, 1] — vanilla's own {@code NORMAL} convention,
     * and the precision Unreal ships by default ({@code FPackedNormal} is 8:8:8:8).
     */
    public static byte packNormal(float value) {
        return (byte) Math.round(Math.max(-1f, Math.min(1f, value)) * 127f);
    }

    /**
     * Four skin weights as unsigned bytes that sum to exactly 255 — <b>largest remainder</b>, not
     * independent rounding.
     *
     * <p>⚠️ Rounding each weight on its own is the obvious version and it is wrong in a way that
     * does not look wrong: four weights of 0.25 round to 64 each and sum to 256, and a vertex whose
     * weights sum to more than one is <i>inflated</i> away from every bone that holds it. The error
     * is under half a percent, so it reads as a soft, slightly swollen mesh rather than as a bug,
     * and it moves as the character does.
     *
     * <p>⚠️ A vertex whose weights are all zero stays all zero. That is what the old float path did,
     * and what it means downstream is that the vertex collapses to the rig's origin — wrong, but
     * pre-existing, and it belongs to whoever fixes the importer that let it through rather than to
     * the quantiser. No mesh in the asset cache has one.
     *
     * @param source four consecutive weights starting at {@code offset}
     * @param out    four bytes, written in full
     */
    public static void quantiseWeights(float[] source, int offset, byte[] out) {
        float total = 0f;
        for (int i = 0; i < 4; i++) {
            total += Math.max(0f, source[offset + i]);
        }
        if (total <= 0f) {
            out[0] = out[1] = out[2] = out[3] = 0;
            return;
        }
        int assigned = 0;
        // the fractional part each weight lost to truncation — whoever lost most gets the first
        // spare unit back, which is the only distribution whose total error is minimal
        float[] remainders = new float[4];
        for (int i = 0; i < 4; i++) {
            float exact = Math.max(0f, source[offset + i]) / total * WEIGHT_ONE;
            int floor = (int) exact;
            out[i] = (byte) floor;
            remainders[i] = exact - floor;
            assigned += floor;
        }
        for (int spare = WEIGHT_ONE - assigned; spare > 0; spare--) {
            int best = 0;
            for (int i = 1; i < 4; i++) {
                if (remainders[i] > remainders[best]) {
                    best = i;
                }
            }
            out[best] = (byte) ((out[best] & 0xFF) + 1);
            remainders[best] = -1f; // one unit each, so a weight cannot win twice
        }
    }

    /** Replacement positions and normals for one submesh — a morph target's deformed copy. */
    public record Deformed(float[] positions, float[] normals) {}
}
