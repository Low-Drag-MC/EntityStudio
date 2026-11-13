package com.lowdragmc.entitystudio.client.render.mesh;

import com.lowdragmc.entitystudio.client.render.ESShaders;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphDeformer;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * A private copy of a mesh for each renderer whose morph weights are not all zero (design doc 31 §3.3).
 *
 * <p>This is morph's real cost: geometry deformed per entity cannot be the geometry shared by every entity, so a
 * renderer with a weight set leaves {@link MeshRenderCache}'s shared buffers, and with them the instanced path. Unreal
 * pays the same kind of price. A renderer whose weights are all zero keeps the shared copy and costs nothing, which is
 * why the map is keyed on the renderer and not on the mesh.
 *
 * <p>One copy per renderer, not per submesh: a whole GPU mesh per submesh duplicated the UVs and indices, which a
 * morph target cannot change. Morph is not a stage of the compute deformation pipeline; as one it would write only the
 * geometry stream and a morphed entity would share everything else.
 *
 * <p>The deformation itself is on the CPU ({@link MorphDeformer}) and happens only when the weights change, not per
 * frame: weights move on the tick, and the deltas are sparse.
 */
public final class MorphedMeshes {

    /** One entry per renderer that is actually being deformed. */
    private record Key(int rendererId, Mesh mesh) {}

    private static final class Entry {
        private final MeshRenderData data;
        private int version = Integer.MIN_VALUE;
        /** The frame this was last drawn in — what {@link #endFrame} evicts on. */
        private long usedInFrame;

        private Entry(MeshRenderData data) {
            this.data = data;
        }
    }

    private static final Map<Key, Entry> COPIES = new HashMap<>();
    private static long frame;
    /** Deformation scratch, reused across every renderer — one mesh is deformed at a time. */
    private static float[] positions = new float[0];

    private static float[] normals = new float[0];

    private MorphedMeshes() {}

    /**
     * Whether this renderer is deforming any of the mesh's shapes right now.
     *
     * <p>Asked before {@link #get}, and of the renderer rather than the mesh: a model with fifty shapes whose weights
     * are all zero is the shared mesh, the case almost every entity is in almost all of the time.
     */
    public static boolean isMorphed(MeshRendererBase renderer, Mesh mesh) {
        for (int s = 0; s < mesh.submeshCount(); s++) {
            if (renderer.morphWeightsFor(mesh.submesh(s)) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * This renderer's deformed copy, re-deforming it when the weights have moved since it was built.
     *
     * @return the copy, or null when no shader of ours loaded and the caller must take the CPU path
     */
    @Nullable
    public static MeshRenderData get(MeshRendererBase renderer, Mesh mesh) {
        if (!ESShaders.isAvailable()) {
            return null;
        }
        Key key = new Key(System.identityHashCode(renderer), mesh);
        Entry entry = COPIES.get(key);
        if (entry != null) {
            entry.usedInFrame = frame;
            if (entry.version == renderer.morphVersion()) {
                return entry.data;
            }
        }
        MeshStreams.Deformed[] deformed = deform(renderer, mesh);
        if (entry == null) {
            entry = new Entry(new MeshRenderData(mesh, deformed));
            COPIES.put(key, entry);
        } else {
            entry.data.updateGeometry(mesh, deformed);
        }
        entry.version = renderer.morphVersion();
        entry.usedInFrame = frame;
        return entry.data;
    }

    /** Runs the deformer over every submesh that has a weight, leaving the rest null. */
    private static MeshStreams.Deformed[] deform(MeshRendererBase renderer, Mesh mesh) {
        MeshStreams.Deformed[] deformed = new MeshStreams.Deformed[mesh.submeshCount()];
        for (int s = 0; s < mesh.submeshCount(); s++) {
            SubMesh submesh = mesh.submesh(s);
            float[] weights = renderer.morphWeightsFor(submesh);
            if (weights == null) {
                continue;
            }
            int floats = submesh.vertexCount() * 3;
            if (positions.length < floats) {
                positions = new float[floats];
                normals = new float[floats];
            }
            MorphDeformer.deform(submesh, weights, positions, normals);
            // copied out of the scratch, because the next submesh overwrites it and the upload
            // happens after the whole array is built
            deformed[s] = new MeshStreams.Deformed(Arrays.copyOf(positions, floats), Arrays.copyOf(normals, floats));
        }
        return deformed;
    }

    /**
     * Ends the frame: anything not drawn for {@link #KEEP_FRAMES} frames is released.
     *
     * <p>The only thing that frees them during a session, and it has to be: a renderer whose weights all went back to
     * zero draws the shared mesh again and never asks for its copy, and a despawned entity never asks for anything.
     * Releasing on the component's teardown would mean common code reaching into a client-only cache, and would
     * still miss the first case, the shape this project has leaked a GPU buffer through twice before.
     *
     * <p>A grace period rather than one frame, because "not drawn this frame" is also true of an entity that walked
     * behind a wall, and re-uploading its face when it walks back out is the more expensive answer.
     */
    public static void endFrame() {
        frame++;
        if (COPIES.isEmpty()) {
            return;
        }
        COPIES.entrySet().removeIf(entry -> {
            if (frame - entry.getValue().usedInFrame <= KEEP_FRAMES) {
                return false;
            }
            entry.getValue().data.close();
            return true;
        });
    }

    /** Frames a deformed copy survives without being drawn — about a second at 60 fps. */
    private static final int KEEP_FRAMES = 60;

    /** Releases every copy, through {@code ESRenderCaches} as the shared cache does. */
    public static void releaseAll() {
        COPIES.values().forEach(entry -> entry.data.close());
        COPIES.clear();
    }

    /** How many deformed copies exist: the number Display Info shows and a test asserts on. */
    public static int size() {
        return COPIES.size();
    }
}
