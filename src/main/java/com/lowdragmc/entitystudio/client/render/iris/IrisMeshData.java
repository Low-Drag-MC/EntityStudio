package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.client.render.mesh.MeshStreams;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;
import org.lwjgl.system.MemoryUtil;

/**
 * One mesh, arranged so a shader pack's own entity program can draw it.
 *
 * <p><b>Nothing is converted.</b> Iris compiles every entity program against a fixed vertex format,
 * and six of its nine attributes are bytes we already have on the GPU: position and normal come out
 * of the geometry stream — <i>or out of a deformation pool slot, which has the same layout by
 * construction</i> — and UV and colour out of the static stream. Only
 * {@link IrisExtraStream mc_midTexCoord and at_tangent} are new, and the last three are per subject
 * rather than per vertex and so are constant attributes at draw time.
 *
 * <p>⭐ That the pool can be substituted for the geometry stream here, with no code that knows the
 * difference, is the same property the deformation pipeline was built around and the reason this
 * compatibility path is small: a compute-deformed mesh is a static mesh, so it is drawable by a
 * program that has never heard of a bone. Unreal's passthrough vertex factory says the same thing by
 * inheriting from the static one.
 *
 * <p>⚠️ <b>The vertex array is keyed on the program.</b> Attribute locations are assigned when a
 * program is linked, and Iris relinks its programs whenever the pack, its options or the dimension
 * change — so a cached array is only valid for the program it was built against. Rebuilt rather than
 * merely re-pointed, because a stale location is not detectable at the draw.
 */
public final class IrisMeshData implements AutoCloseable {

    /** What a pack reads as "which entity is this" — ours say "not one of vanilla's". */
    private static final int ENTITY_ID_NONE = 0;

    private final MeshRenderData data;
    private final int vertexCount;
    private final int extraBuffer;

    /** One vertex array per entity program this mesh has been drawn with — see {@link #bind}. */
    private final Map<Integer, Bound> bound = new HashMap<>();

    private boolean closed;

    /**
     * Vertex arrays rebuilt this frame and last, across every mesh.
     *
     * <p>⚠️ One array is kept per mesh, keyed on the program it was described for — and a pack has
     * more than one entity program (cutout, translucent, and the shadow pass's). A mesh drawn under
     * two of them in a frame therefore rebuilds, and a steady number above zero here means that is
     * happening every frame rather than once.
     */
    private static int rebuilds;

    private static int rebuildsLastFrame;

    /** Vertex arrays rebuilt in the frame that finished most recently; a steady non-zero is churn. */
    public static int rebuildsLastFrame() {
        return rebuildsLastFrame;
    }

    /** Rolls the counter, from the same place the other per-frame render tallies roll. */
    public static void endFrame() {
        rebuildsLastFrame = rebuilds;
        rebuilds = 0;
    }

    /**
     * Where each attribute lives in one linked program, resolved once.
     *
     * <p>⚠️ Resolved once rather than queried per draw, and that is not only speed: the first
     * version asked {@code glGetAttribLocation} three times inside every draw of every section of
     * every subject, which is three driver round trips a section for values that cannot change while
     * the program does not.
     */
    private static final class Locations {
        private static final Locations NONE = new Locations();

        private final int position;
        private final int normal;
        private final int uv0;
        private final int color;
        private final int uv1;
        private final int uv2;
        private final int entityId;
        private final int midTex;
        private final int tangent;

        private Locations() {
            position = normal = uv0 = color = uv1 = uv2 = entityId = midTex = tangent = -1;
        }

        private Locations(int program) {
            position = IrisProgramAttributes.locate(program, "iris_Position", "Position", "vaPosition");
            normal = IrisProgramAttributes.locate(program, "iris_Normal", "Normal", "vaNormal");
            uv0 = IrisProgramAttributes.locate(program, "iris_UV0", "UV0", "vaUV0");
            color = IrisProgramAttributes.locate(program, "iris_Color", "Color", "vaColor");
            uv1 = IrisProgramAttributes.locate(program, "iris_UV1", "UV1", "vaUV1");
            uv2 = IrisProgramAttributes.locate(program, "iris_UV2", "UV2", "vaUV2");
            entityId = IrisProgramAttributes.locate(program, "iris_Entity", "mc_Entity");
            midTex = IrisProgramAttributes.locate(program, "mc_midTexCoord");
            tangent = IrisProgramAttributes.locate(program, "at_tangent");
        }
    }

    public IrisMeshData(Mesh mesh, MeshRenderData data) {
        RenderSystem.assertOnRenderThread();
        this.data = data;
        this.vertexCount = data.streams().vertexCount();
        this.extraBuffer = upload(mesh, vertexCount);
    }

    private static int upload(Mesh mesh, int vertexCount) {
        int buffer = GlStateManager._glGenBuffers();
        ByteBuffer bytes = MemoryUtil.memAlloc(IrisExtraStream.bytesFor(vertexCount));
        try {
            IrisExtraStream.write(mesh, bytes);
            bytes.flip();
            // ⚠️ GL_ARRAY_BUFFER to create the storage, never GL_ELEMENT_ARRAY_BUFFER: that binding
            // is vertex-array state and writing through it here would erase whichever array happens
            // to be current. A buffer object is untyped, so the storage is the same either way.
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, buffer);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, bytes, GL15.GL_STATIC_DRAW);
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        } finally {
            MemoryUtil.memFree(bytes);
        }
        return buffer;
    }

    /** Bytes of VRAM the compatibility path adds on top of the mesh's own. */
    public int gpuBytes() {
        return IrisExtraStream.bytesFor(vertexCount);
    }

    /**
     * Draws one section with a pack's program.
     *
     * @param program        the linked program of the {@code ShaderInstance} Iris handed us
     * @param geometrySource the buffer holding positions and normals — the mesh's own stream, or the
     *                       deformation pool
     * @param geometryVertex the first vertex of this subject inside {@code geometrySource}; 0 for the
     *                       mesh's own stream, the slot's offset for a pool
     * @param packedLight    vanilla's packed light, and {@code packedOverlay} its overlay — both per
     *                       subject, so both are constant attributes rather than vertex data
     * @param indexOverride  a depth-sorted index buffer, or -1 for the mesh's own
     * @param itemId         what the pack reads as the item being drawn ({@code currentRenderedItemId}) —
     *                       an armor piece's, as Iris sets around vanilla's; 0 for none
     */
    public boolean draw(
            MeshSection section,
            int program,
            int geometrySource,
            int geometryVertex,
            int packedLight,
            int packedOverlay,
            int indexOverride,
            int itemId) {
        if (closed || section.indexCount() == 0) {
            return true;
        }
        Locations locations = bind(program);
        if (locations.position < 0) {
            return false;
        }
        // ⚠️ Re-specified per draw rather than baked into the array, because for a deformed subject
        // this names the slice of the pool belonging to THAT subject — one array per subject would
        // be one array per entity in the world.
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, geometrySource);
        long base = (long) geometryVertex * MeshStreams.GEOMETRY_STRIDE;
        pointer(
                locations.position,
                VertexFormatElement.POSITION,
                base + MeshStreams.POSITION_OFFSET,
                MeshStreams.GEOMETRY_STRIDE);
        pointer(
                locations.normal,
                VertexFormatElement.NORMAL,
                base + MeshStreams.NORMAL_OFFSET,
                MeshStreams.GEOMETRY_STRIDE);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);

        GlStateManager._glBindBuffer(
                GL15.GL_ELEMENT_ARRAY_BUFFER, indexOverride >= 0 ? indexOverride : data.indexBuffer());
        constant(locations.uv1, packedOverlay & 0xFFFF, packedOverlay >> 16 & 0xFFFF, 0);
        constant(locations.uv2, packedLight & 0xFFFF, packedLight >> 16 & 0xFFFF, 0);
        // (entityId, blockEntityId, currentRenderedItemId) — Iris's EntityPatcher reads the three
        constant(locations.entityId, ENTITY_ID_NONE, 0, itemId);
        GL32.glDrawElementsBaseVertex(
                GL15.GL_TRIANGLES,
                section.indexCount(),
                GL15.GL_UNSIGNED_INT,
                section.indexByteOffset(),
                section.baseVertex());
        GlStateManager._glBindVertexArray(0);
        return true;
    }

    /**
     * Binds this mesh's vertex array for {@code program}, describing it on first use.
     *
     * <p>⚠️⚠️ <b>One array per program, not one per mesh.</b> A pack has several entity programs —
     * cutout, translucent, and the shadow pass's — and a mesh meets more than one of them in a
     * frame, so a single array keyed on "the last program" was deleted and rebuilt every time the
     * draw order crossed between them. Measured before this was a map: <b>two rebuilds a frame with
     * a single mesh resident</b>, for ever. Three arrays is the whole cost of not doing that.
     */
    private Locations bind(int program) {
        Bound current = bound.get(program);
        if (current == null) {
            current = describe(program);
            bound.put(program, current);
        }
        GlStateManager._glBindVertexArray(current.array());
        return current.locations();
    }

    private Bound describe(int program) {
        rebuilds++;
        int array = GlStateManager._glGenVertexArrays();
        IrisProgramAttributes.describeOnce(program);
        Locations locations = new Locations(program);
        if (locations.position < 0) {
            // ⚠️⚠️⚠️ Loud, and the reason is the whole of this class's history: the first version
            // treated every missing attribute as "fine, skip it", so when the names turned out to be
            // iris_Position rather than Position, NOTHING was bound, the draw still went out, every
            // counter said the path was taken, and the screen was empty. A pack whose entity program
            // has no position input cannot draw our geometry, and that has to say so.
            IrisCompat.degrade(
                    "no_position_attribute",
                    "the pack's entity program declares no "
                            + "recognised position input, so our meshes cannot be fed to it");
        }
        GlStateManager._glBindVertexArray(array);

        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, data.staticBuffer());
        pointer(
                locations.uv0, VertexFormatElement.UV0,
                MeshStreams.UV0_OFFSET, MeshStreams.STATIC_STRIDE);
        pointer(
                locations.color, VertexFormatElement.COLOR,
                MeshStreams.COLOR_OFFSET, MeshStreams.STATIC_STRIDE);

        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, extraBuffer);
        // ⚠️ These two are Iris's own elements and there is no vanilla constant to borrow, so the
        // pointer is written out. Both are read through a normalize() in every pack that uses them
        // (`inversesqrt(dot(t, t))`), which is why the byte tangent goes up UNnormalised — that is
        // also how Iris registers it, and agreeing with Iris is the point.
        //
        // ⚠️ Routinely absent: Complementary's default profile declares neither, because the
        // features that read them (generated normals, POM, custom PBR) are off. Measured, by asking
        // a linked program — see IrisProgramAttributes.
        if (locations.midTex >= 0) {
            GlStateManager._enableVertexAttribArray(locations.midTex);
            GL20.glVertexAttribPointer(
                    locations.midTex, 2, GL20.GL_FLOAT, false, IrisExtraStream.STRIDE, IrisExtraStream.MID_TEX_OFFSET);
        }
        if (locations.tangent >= 0) {
            GlStateManager._enableVertexAttribArray(locations.tangent);
            GL20.glVertexAttribPointer(
                    locations.tangent, 4, GL20.GL_BYTE, false, IrisExtraStream.STRIDE, IrisExtraStream.TANGENT_OFFSET);
        }

        GlStateManager._glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, data.indexBuffer());
        GlStateManager._glBindVertexArray(0);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        return new Bound(array, locations);
    }

    /** One described vertex array, and where that program put each attribute. */
    private record Bound(int array, Locations locations) {}

    /**
     * ⚠️ Vanilla's own {@code setupBufferState} for the four attributes we share with it. It is what
     * decides that a COLOR is normalised and a non-float UV is an integer attribute, and those are
     * exactly the decisions that are invisible when wrong — the same reasoning as
     * {@code MeshRenderData#buildVertexArray}.
     */
    private static void pointer(int location, VertexFormatElement element, long offset, int stride) {
        if (location < 0) {
            return;
        }
        GlStateManager._enableVertexAttribArray(location);
        element.setupBufferState(location, offset, stride);
    }

    /**
     * A value the whole draw shares, set on a <b>disabled</b> attribute array — the GL way of saying
     * "this attribute is the same for every vertex".
     *
     * <p>Light, overlay and the entity id are properties of the subject, not of a vertex. Writing
     * them per vertex is what forces a per-subject copy of the mesh, which is the cost this whole
     * renderer exists to avoid; vanilla pays it because its entity vertices are rebuilt every frame
     * anyway, and we do not.
     */
    private static void constant(int location, int x, int y, int z) {
        if (location < 0) {
            return;
        }
        GlStateManager._disableVertexAttribArray(location);
        // integer attributes: every one of these three is a non-float UV usage, which vanilla and
        // Iris both feed through glVertexAttribIPointer, so the constant has to be the integer form
        GL30.glVertexAttribI4i(location, x, y, z, 0);
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        RenderSystem.assertOnRenderThread();
        closed = true;
        GlStateManager._glDeleteBuffers(extraBuffer);
        bound.values().forEach(entry -> GlStateManager._glDeleteVertexArrays(entry.array()));
        bound.clear();
    }
}
