package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.core.mesh.MorphDeformer;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * One GPU buffer per <b>(renderer, submesh)</b> whose morph weights are not all zero — design doc
 * 31 §3.3.
 *
 * <p>⚠️⚠️ <b>This is morph's real cost, and it is stated rather than hidden</b>: geometry deformed
 * per entity cannot be the geometry shared by every entity, so a renderer with a weight set leaves
 * {@link SkinnedMeshBuffers}' shared buffer — and with it the instanced path. Unreal pays the same
 * kind of price. Every renderer whose weights are all zero keeps the shared buffer and costs nothing,
 * which is why the map is keyed on the renderer and not on the mesh.
 *
 * <p>The deformation itself is on the CPU ({@link MorphDeformer}) and happens only when the weights
 * change, not per frame: weights move on the tick, and the deltas are sparse.
 */
public final class MorphedMeshBuffers {

    /** One entry per (renderer, submesh) pair that is actually being deformed. */
    private record Key(int rendererId, SubMesh submesh) {
    }

    private static final class Entry {
        private final GpuSkinnedMesh mesh;
        private int version = Integer.MIN_VALUE;
        /** The frame this was last drawn in — what {@link #endFrame} evicts on. */
        private long usedInFrame;

        private Entry(GpuSkinnedMesh mesh) {
            this.mesh = mesh;
        }
    }

    private static final Map<Key, Entry> BUFFERS = new HashMap<>();
    private static long frame;
    /** Deformation scratch, reused across every renderer — one mesh is deformed at a time. */
    private static float[] positions = new float[0];
    private static float[] normals = new float[0];

    private MorphedMeshBuffers() {
    }

    /**
     * The buffer for this renderer's copy of {@code submesh}, deformed by {@code weights} and
     * re-uploaded when {@code version} says the weights have moved since it was built.
     *
     * @param rendererId a number identifying the renderer — what makes this copy <i>its</i> copy
     * @param version    the renderer's {@code morphVersion()}
     * @return the deformed buffer, or null when the shaders are unavailable (the caller falls back)
     */
    @Nullable
    public static GpuSkinnedMesh get(int rendererId, SubMesh submesh, float[] weights, int version) {
        if (!ESShaders.isAvailable()) {
            return null;
        }
        Key key = new Key(rendererId, submesh);
        Entry entry = BUFFERS.get(key);
        if (entry != null) {
            entry.usedInFrame = frame;
            if (entry.version == version) {
                return entry.mesh;
            }
        }
        int floats = submesh.vertexCount() * 3;
        if (positions.length < floats) {
            positions = new float[floats];
            normals = new float[floats];
        }
        MorphDeformer.deform(submesh, weights, positions, normals);
        if (entry == null) {
            entry = new Entry(new GpuSkinnedMesh(submesh, positions, normals));
            BUFFERS.put(key, entry);
        } else {
            entry.mesh.updateVertices(submesh, positions, normals);
        }
        entry.version = version;
        entry.usedInFrame = frame;
        return entry.mesh;
    }

    /**
     * Ends the frame: anything not drawn for {@link #KEEP_FRAMES} frames is released.
     *
     * <p>⚠️⚠️ <b>This is the only thing that frees them</b>, and it has to be: a renderer whose
     * weights all went back to zero draws the shared buffer again and never asks for its copy, and a
     * despawned entity never asks for anything. Releasing on the component's teardown instead would
     * mean common code reaching into a client-only cache, and would still miss the first case — the
     * shape this project has leaked a GPU buffer through twice before
     * ({@code entitystudio-lifecycle-ownership}).
     *
     * <p>A few frames of grace rather than one, because "not drawn this frame" is also true of an
     * entity that walked behind a wall, and re-uploading its face when it walks back out is the more
     * expensive answer.
     */
    public static void endFrame() {
        frame++;
        if (BUFFERS.isEmpty()) {
            return;
        }
        BUFFERS.entrySet().removeIf(entry -> {
            if (frame - entry.getValue().usedInFrame <= KEEP_FRAMES) {
                return false;
            }
            entry.getValue().mesh.close();
            return true;
        });
    }

    /** Frames a deformed copy survives without being drawn — about a second at 60 fps. */
    private static final int KEEP_FRAMES = 60;

    /** Releases every buffer — resource reload and world unload, as the shared cache does. */
    public static void releaseAll() {
        BUFFERS.values().forEach(entry -> entry.mesh.close());
        BUFFERS.clear();
    }

    /** How many deformed buffers exist — the number Display Info shows and a test asserts on. */
    public static int size() {
        return BUFFERS.size();
    }
}
