package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.client.render.mesh.MeshStreams;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;
import org.lwjgl.system.MemoryUtil;

/**
 * One mesh, arranged so a shader pack's own entity program can draw it.
 *
 * <p>Nothing is converted. Of the nine attributes of Iris's fixed entity format, position and normal come out of the
 * geometry stream (or a deformation pool slot, which has the same layout by construction) and UV and colour out of
 * the static stream; only {@link IrisExtraStream mc_midTexCoord and at_tangent} are new, and the remaining three are
 * per subject and so constant attributes at draw time.
 *
 * <p>That the pool can stand in for the geometry stream with no code knowing the difference is the property the
 * deformation pipeline was built around, and why this path is small: a compute-deformed mesh is a static mesh,
 * drawable by a program that has never heard of a bone. Unreal's passthrough vertex factory says the same by
 * inheriting from the static one.
 *
 * <p>But for a mesh drawn with one sprite of an atlas: its UVs are written out again where the sprite is ({@link
 * SpriteRect}), once for each sprite, and let go of when nothing has asked for them for a while.
 *
 * <p>The vertex array is keyed on the program. Attribute locations are assigned at link, and Iris relinks whenever the
 * pack, its options or the dimension change, so an array is only valid for the program it was built against. Rebuilt
 * rather than re-pointed, because a stale location is not detectable at the draw. For the same reason the arrays are
 * dropped when Iris deletes its programs ({@link IrisMeshCache#get}): GL reuses the names.
 */
public final class IrisMeshData implements AutoCloseable {

    /** What a pack reads as "which entity is this" — ours say "not one of vanilla's". */
    private static final int ENTITY_ID_NONE = 0;

    private static final long SPRITE_KEPT_NANOS = 30_000_000_000L;

    private final MeshRenderData data;
    private final int vertexCount;
    private final UvStreams own;
    private final Map<SpriteRect, UvStreams> sprites = new HashMap<>();

    private boolean closed;

    /** How many {@link #sprites} every mesh has together. */
    private static int spritesKept;

    /** The two streams with UVs in them, the mesh's static one and its {@link IrisExtraStream}. */
    static final class UvStreams {
        final int statics;
        final int extra;
        /** One vertex array per entity program they have been drawn with — see {@link #bind}. */
        private final Map<Integer, Bound> bound = new HashMap<>();

        private long asked;

        private UvStreams(int statics, int extra) {
            this.statics = statics;
            this.extra = extra;
        }

        private void forgetPrograms() {
            bound.values().forEach(entry -> GlStateManager._glDeleteVertexArrays(entry.array()));
            bound.clear();
        }
    }

    /**
     * Vertex arrays built this frame, across every mesh. A steady number above zero means arrays are being rebuilt
     * every frame rather than once per mesh and program.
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
     * Where each attribute lives in one linked program, resolved once rather than with {@code glGetAttribLocation}
     * per draw: that was driver round trips for every section of every subject, for values that cannot change while
     * the program does not.
     */
    static final class Locations {
        private static final Locations NONE = new Locations();

        final int position;
        final int normal;
        final int uv0;
        final int color;
        final int uv1;
        final int uv2;
        final int entityId;
        final int midTex;
        final int tangent;
        /** A graph's surface's own: the row its object's data is in, -1 for one drawn alone (es_pack_vertex.glsl). */
        final int subject;

        private Locations() {
            position = normal = uv0 = color = uv1 = uv2 = entityId = midTex = tangent = subject = -1;
        }

        Locations(int program) {
            position = IrisProgramAttributes.locate(program, "iris_Position", "Position", "vaPosition");
            normal = IrisProgramAttributes.locate(program, "iris_Normal", "Normal", "vaNormal");
            uv0 = IrisProgramAttributes.locate(program, "iris_UV0", "UV0", "vaUV0");
            color = IrisProgramAttributes.locate(program, "iris_Color", "Color", "vaColor");
            uv1 = IrisProgramAttributes.locate(program, "iris_UV1", "UV1", "vaUV1");
            uv2 = IrisProgramAttributes.locate(program, "iris_UV2", "UV2", "vaUV2");
            entityId = IrisProgramAttributes.locate(program, "iris_Entity", "mc_Entity");
            midTex = IrisProgramAttributes.locate(program, "mc_midTexCoord");
            tangent = IrisProgramAttributes.locate(program, "at_tangent");
            subject = IrisProgramAttributes.locate(program, "es_Subject");
        }
    }

    public IrisMeshData(Mesh mesh, MeshRenderData data) {
        RenderSystem.assertOnRenderThread();
        this.data = data;
        this.vertexCount = data.streams().vertexCount();
        this.own = new UvStreams(data.staticBuffer(), uploadExtra(mesh, null));
    }

    private int uploadExtra(Mesh mesh, @Nullable SpriteRect sprite) {
        return upload(IrisExtraStream.bytesFor(vertexCount), bytes -> {
            IrisExtraStream.write(mesh, bytes);
            bytes.flip();
            if (sprite != null) {
                sprite.moveExtra(bytes);
            }
        });
    }

    private int uploadStatic(Mesh mesh, SpriteRect sprite) {
        return upload(data.streams().staticBytes(), bytes -> {
            data.streams().writeStatic(mesh, bytes);
            bytes.flip();
            sprite.moveStatic(bytes);
        });
    }

    private static int upload(int size, Consumer<ByteBuffer> write) {
        int buffer = GlStateManager._glGenBuffers();
        ByteBuffer bytes = MemoryUtil.memAlloc(size);
        try {
            write.accept(bytes);
            // GL_ARRAY_BUFFER to create the storage, never GL_ELEMENT_ARRAY_BUFFER: that binding is
            // vertex-array state, and writing through it here would overwrite whichever array is
            // current. A buffer object is untyped, so the storage is the same either way.
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, buffer);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, bytes, GL15.GL_STATIC_DRAW);
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        } finally {
            MemoryUtil.memFree(bytes);
        }
        return buffer;
    }

    /** Bytes of VRAM the compatibility path adds on top of the mesh's own. */
    public long gpuBytes() {
        int extra = IrisExtraStream.bytesFor(vertexCount);
        return extra + sprites.size() * ((long) extra + data.streams().staticBytes());
    }

    /**
     * The streams a draw takes its UVs from, which a batched subject's stretch takes a copy of.
     *
     * @param mesh   the mesh this was built from, which is not held here
     * @param sprite the sprite the UVs are of, or null for the mesh's own
     */
    UvStreams streams(Mesh mesh, @Nullable SpriteRect sprite) {
        if (sprite == null) {
            return own;
        }
        UvStreams moved = sprites.get(sprite);
        if (moved == null) {
            moved = new UvStreams(uploadStatic(mesh, sprite), uploadExtra(mesh, sprite));
            sprites.put(sprite, moved);
            spritesKept++;
        }
        moved.asked = System.nanoTime();
        return moved;
    }

    static boolean anySprites() {
        return spritesKept > 0;
    }

    /** Lets go of the streams of every sprite not asked for lately. */
    void dropSprites(long now) {
        sprites.values().removeIf(moved -> {
            if (now - moved.asked < SPRITE_KEPT_NANOS) {
                return false;
            }
            delete(moved);
            return true;
        });
    }

    private static void delete(UvStreams moved) {
        moved.forgetPrograms();
        GlStateManager._glDeleteBuffers(moved.statics);
        GlStateManager._glDeleteBuffers(moved.extra);
        spritesKept--;
    }

    /**
     * Draws one section with a pack's program.
     *
     * @param uvs            the {@linkplain #streams streams} its UVs are in
     * @param program        the linked program of the {@code ShaderInstance} Iris handed us
     * @param geometrySource the buffer holding positions and normals — the mesh's own stream, or the
     *                       deformation pool
     * @param geometryVertex the first vertex of this subject inside {@code geometrySource}; 0 for the
     *                       mesh's own stream, the slot's offset for a pool
     * @param packedLight    vanilla's packed light, and {@code packedOverlay} its overlay — both per
     *                       subject, so both are constant attributes rather than vertex data
     * @param lightBuffer    a buffer holding each vertex's light instead ({@link IrisVertexLight}), or 0 for
     *                       {@code packedLight}; {@code lightOffset} is where the mesh's first vertex's is, in bytes
     * @param indexOverride  a depth-sorted index buffer, or -1 for the mesh's own
     * @param itemId         what the pack reads as the item being drawn ({@code currentRenderedItemId}) —
     *                       an armor piece's, as Iris sets around vanilla's; 0 for none
     */
    boolean draw(
            MeshSection section,
            UvStreams uvs,
            int program,
            int geometrySource,
            int geometryVertex,
            int packedLight,
            int lightBuffer,
            long lightOffset,
            int packedOverlay,
            int indexOverride,
            int itemId) {
        if (closed || section.indexCount() == 0) {
            return true;
        }
        Locations locations = bind(uvs, program);
        if (locations.position < 0) {
            return false;
        }
        // Re-specified per draw rather than baked into the array: for a deformed subject this names
        // that subject's slice of the pool, and one array per subject would be one per entity.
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
        if (lightBuffer != 0) {
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, lightBuffer);
            pointer(locations.uv2, VertexFormatElement.UV2, lightOffset, Integer.BYTES);
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        } else {
            constant(locations.uv2, packedLight & 0xFFFF, packedLight >> 16 & 0xFFFF, 0);
        }
        // (entityId, blockEntityId, currentRenderedItemId) — Iris's EntityPatcher reads the three
        constant(locations.entityId, ENTITY_ID_NONE, 0, itemId);
        constant(locations.subject, -1, 0, 0);
        GL32.glDrawElementsBaseVertex(
                GL15.GL_TRIANGLES,
                section.indexCount(),
                GL15.GL_UNSIGNED_INT,
                section.indexByteOffset(),
                section.baseVertex());
        if (geometrySource != data.geometryBuffer()) {
            // An array not bound when a buffer is deleted keeps that buffer's storage alive: left pointing at the
            // deformation pool, it would hold the pool's old buffer after the pool grows, shrinks or is freed.
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, data.geometryBuffer());
            pointer(
                    locations.position,
                    VertexFormatElement.POSITION,
                    MeshStreams.POSITION_OFFSET,
                    MeshStreams.GEOMETRY_STRIDE);
            pointer(
                    locations.normal,
                    VertexFormatElement.NORMAL,
                    MeshStreams.NORMAL_OFFSET,
                    MeshStreams.GEOMETRY_STRIDE);
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        }
        if (lightBuffer != 0) {
            // likewise, or the array holds the light buffer's storage once it is let go
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, data.staticBuffer());
            pointer(locations.uv2, VertexFormatElement.UV2, 0, MeshStreams.STATIC_STRIDE);
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
            constant(locations.uv2, packedLight & 0xFFFF, packedLight >> 16 & 0xFFFF, 0);
        }
        GlStateManager._glBindVertexArray(0);
        // or vanilla's next immediate draw in the format it bound last is issued against no array
        // (MeshRenderData.unbind)
        BufferUploader.invalidate();
        return true;
    }

    /**
     * Binds the vertex array over {@code uvs} for {@code program}, describing it on first use.
     *
     * <p>One array per program, not one per mesh. A pack has several entity programs (cutout, translucent, the shadow
     * pass's) and a mesh meets more than one in a frame; a single array keyed on the last program was rebuilt every
     * time the draw order crossed between them, measured at two rebuilds a frame with a single mesh resident. Three
     * arrays is the whole cost of not doing that.
     */
    private Locations bind(UvStreams uvs, int program) {
        Bound current = uvs.bound.get(program);
        if (current == null) {
            current = describe(uvs, program);
            uvs.bound.put(program, current);
        }
        GlStateManager._glBindVertexArray(current.array());
        return current.locations();
    }

    private Bound describe(UvStreams uvs, int program) {
        rebuilds++;
        int array = GlStateManager._glGenVertexArrays();
        IrisProgramAttributes.describeOnce(program);
        Locations locations = new Locations(program);
        if (locations.position < 0) {
            // Loud on purpose: skipping a missing attribute silently once meant that when the names
            // turned out to be iris_Position rather than Position nothing was bound, the draw still
            // went out, every counter said the path was taken, and the screen was empty. A program
            // with no position input cannot draw our geometry, and that has to say so.
            IrisCompat.degrade(
                    "no_position_attribute",
                    "the pack's entity program declares no "
                            + "recognised position input, so our meshes cannot be fed to it");
        }
        GlStateManager._glBindVertexArray(array);

        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, uvs.statics);
        pointer(
                locations.uv0, VertexFormatElement.UV0,
                MeshStreams.UV0_OFFSET, MeshStreams.STATIC_STRIDE);
        pointer(
                locations.color, VertexFormatElement.COLOR,
                MeshStreams.COLOR_OFFSET, MeshStreams.STATIC_STRIDE);

        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, uvs.extra);
        // Iris's own elements, with no vanilla constant to borrow, so the pointer is written out.
        // The byte tangent goes up unnormalised: packs read both through a normalize()
        // (`inversesqrt(dot(t, t))`), and that is how Iris registers it too.
        //
        // Often absent: Complementary's default profile declares neither, because the features
        // that read them (generated normals, POM, custom PBR) are off. Measured by asking a linked
        // program (IrisProgramAttributes).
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

    /** Deletes the vertex arrays built for programs that no longer exist; the streams stay. */
    void forgetPrograms() {
        RenderSystem.assertOnRenderThread();
        own.forgetPrograms();
        sprites.values().forEach(UvStreams::forgetPrograms);
    }

    /**
     * Vanilla's own {@code setupBufferState} for the attributes we share with it: it decides that a COLOR is
     * normalised and a non-float UV is an integer attribute, decisions that are invisible when wrong (as in
     * {@code MeshRenderData#buildVertexArray}).
     */
    static void pointer(int location, VertexFormatElement element, long offset, int stride) {
        if (location < 0) {
            return;
        }
        GlStateManager._enableVertexAttribArray(location);
        element.setupBufferState(location, offset, stride);
    }

    /**
     * A value the whole draw shares, set on a disabled attribute array (GL's "same for every vertex").
     *
     * <p>Light, overlay and the entity id belong to the subject, not a vertex. Writing them per vertex would force a
     * per-subject copy of the mesh, the cost this renderer exists to avoid; vanilla pays it because it rebuilds its
     * entity vertices every frame anyway.
     */
    static void constant(int location, int x, int y, int z) {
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
        own.forgetPrograms();
        GlStateManager._glDeleteBuffers(own.extra);
        sprites.values().forEach(IrisMeshData::delete);
        sprites.clear();
    }
}
