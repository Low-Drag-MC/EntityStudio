package com.lowdragmc.entitystudio.client.render.mesh;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL15;
import org.lwjgl.system.MemoryUtil;

/**
 * Back-to-front triangle order, per subject: what a translucent model needs when it overlaps itself.
 *
 * <p>Only the index buffer changes; the three vertex streams stay shared, as for every other subject. Photon sorts its
 * particles the same way ({@code MeshDataSorter}), though it sorts a mesh it rebuilds every frame where ours is
 * uploaded once.
 *
 * <p>Per subject, so a sorted renderer cannot be instanced: two copies seen from different sides need different
 * orders, and instancing exists to share one.
 *
 * <p>The sort key is the camera transformed into model space (one matrix inverse per subject) rather than every
 * centroid transformed into the camera's. A rotating object then re-sorts for the same reason a moving camera does,
 * with no separate test for it.
 */
public final class SortedMeshes {

    /**
     * How far the camera may move in model space before the order is rebuilt, squared.
     *
     * <p>Not every frame: the order is stable under small movements, and vanilla re-sorts a translucent chunk on a
     * threshold for the same reason.
     */
    private static final float RESORT_DISTANCE_SQUARED = 0.25f * 0.25f;

    /** Frames a sorted copy survives without being drawn, before its buffer goes back. */
    private static final int KEEP_FRAMES = 60;

    private static final class Entry {
        private final int indexBuffer;
        private final Mesh mesh;
        private final Vector3f sortedFrom = new Vector3f(Float.NaN, Float.NaN, Float.NaN);
        private long usedInFrame;

        private Entry(int indexBuffer, Mesh mesh) {
            this.indexBuffer = indexBuffer;
            this.mesh = mesh;
        }
    }

    /** A buffer for each level: a draw of one may still be queued when the same subject is drawn at another. */
    private record Copy(Object owner, int level) {}

    private static final Map<Copy, Entry> COPIES = new HashMap<>();
    private static long frame;

    /** Scratch, reused: drawing is single-threaded and these are the whole mesh's worth. */
    private static int[] order = new int[0];

    private static float[] keys = new float[0];

    @Nullable
    private static ByteBuffer staging;

    private static final Matrix4f INVERSE = new Matrix4f();
    private static final Vector3f CAMERA = new Vector3f();

    private SortedMeshes() {}

    /**
     * The index buffer holding this subject's triangles back to front, sorting them again if the
     * view of it has changed enough.
     *
     * @param owner       identifies the subject across frames (the renderer component)
     * @param level       the level of the mesh it is drawn at: the only one in the buffer
     * @param modelMatrix this subject's transform, camera-relative
     * @return the buffer to draw with, or -1 when there is nothing to sort
     */
    public static int get(Object owner, Mesh mesh, int level, MeshRenderData data, Matrix4f modelMatrix) {
        RenderSystem.assertOnRenderThread();
        MeshStreams streams = data.streams();
        if (streams.indexCount() == 0) {
            return -1;
        }
        Copy copy = new Copy(owner, level);
        Entry entry = COPIES.get(copy);
        if (entry != null && entry.mesh != mesh) {
            // the subject changed model, so its order is about somebody else's triangles
            GlStateManager._glDeleteBuffers(entry.indexBuffer);
            COPIES.remove(copy);
            entry = null;
        }
        if (entry == null) {
            entry = new Entry(GlStateManager._glGenBuffers(), mesh);
            COPIES.put(copy, entry);
        }
        entry.usedInFrame = frame;

        // The camera is at the origin of the frame the model matrix maps into (world rendering hands
        // us a camera-relative stack), so its position in model space is where the inverse sends
        // the origin.
        modelMatrix.invert(INVERSE).transformPosition(CAMERA.set(0f, 0f, 0f));
        if (CAMERA.distanceSquared(entry.sortedFrom) <= RESORT_DISTANCE_SQUARED) {
            return entry.indexBuffer;
        }
        entry.sortedFrom.set(CAMERA);
        upload(entry, mesh, level, streams);
        return entry.indexBuffer;
    }

    /**
     * Sorts the triangles of every section of {@code level} and writes them where they are in the index buffer.
     *
     * <p>Section by section, each one's indices staying submesh-local: the layout has to match the shared buffer
     * exactly, because the sections' offsets and base vertices are the same either way. A sort that moved triangles
     * between sections would draw one material's geometry with another's.
     */
    private static void upload(Entry entry, Mesh mesh, int level, MeshStreams streams) {
        float[] centroids = streams.centroids(mesh);
        MeshSection last = streams.section(level, streams.submeshCount() - 1);
        long from = streams.section(level, 0).indexByteOffset();
        long to = last.indexByteOffset() + (long) last.indexCount() * Integer.BYTES;
        ByteBuffer out = scratch((int) (to - from));
        for (int s = 0; s < streams.submeshCount(); s++) {
            MeshSection section = streams.section(level, s);
            int[] indices = mesh.indices(level, s);
            int triangles = section.indexCount() / 3;
            if (order.length < triangles) {
                order = new int[triangles];
                keys = new float[triangles];
            }
            sortTriangles(centroids, section.indexOffset() / 3, triangles, CAMERA, order, keys);
            for (int t = 0; t < triangles; t++) {
                int at = order[t] * 3;
                out.putInt(indices[at]).putInt(indices[at + 1]).putInt(indices[at + 2]);
            }
        }
        out.flip();
        // GL_ARRAY_BUFFER, not GL_ELEMENT_ARRAY_BUFFER: the element binding is vertex-array state,
        // and writing through it here would rewrite whichever array is bound. A buffer object is
        // untyped, so the storage is the same either way.
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, entry.indexBuffer);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, to, GL15.GL_DYNAMIC_DRAW); // the coarser levels come after it
        GL15.glBufferSubData(GL15.GL_ARRAY_BUFFER, from, out);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
    }

    /** The staging buffer, grown and kept: a re-sorting subject comes back every few frames. */
    private static ByteBuffer scratch(int bytes) {
        if (staging == null || staging.capacity() < bytes) {
            if (staging != null) {
                MemoryUtil.memFree(staging);
            }
            staging = MemoryUtil.memAlloc(Math.max(bytes, 4096));
        }
        staging.clear();
        return staging;
    }

    /**
     * Fills {@code order} with one section's triangle indices, farthest from the camera first. Pure, so a test can
     * hold it to an exact answer.
     *
     * <p>Insertion sort rather than a comparator over {@code Integer[]}: boxing one object per triangle would cost
     * more than the sort, and between two sorts of the same object the order barely changes, which is where
     * insertion sort is linear.
     *
     * @param firstTriangle where this section's triangles start in {@code centroids}
     * @param order         filled with indices relative to the section, 0 .. {@code count}-1
     */
    static void sortTriangles(
            float[] centroids, int firstTriangle, int count, Vector3f camera, int[] order, float[] keys) {
        for (int t = 0; t < count; t++) {
            int c = (firstTriangle + t) * 3;
            order[t] = t;
            keys[t] = camera.distanceSquared(centroids[c], centroids[c + 1], centroids[c + 2]);
        }
        for (int i = 1; i < count; i++) {
            int value = order[i];
            float key = keys[value];
            int j = i - 1;
            while (j >= 0 && keys[order[j]] < key) {
                order[j + 1] = order[j];
                j--;
            }
            order[j + 1] = value;
        }
    }

    /** Ends the frame: anything not drawn for {@link #KEEP_FRAMES} frames gives its buffer back. */
    public static void endFrame() {
        frame++;
        if (COPIES.isEmpty()) {
            return;
        }
        Iterator<Entry> it = COPIES.values().iterator();
        while (it.hasNext()) {
            Entry entry = it.next();
            if (frame - entry.usedInFrame <= KEEP_FRAMES) {
                continue;
            }
            GlStateManager._glDeleteBuffers(entry.indexBuffer);
            it.remove();
        }
    }

    /** Frees every sorted copy and the staging buffer, through {@code ESRenderCaches}. */
    public static void releaseAll() {
        COPIES.values().forEach(entry -> GlStateManager._glDeleteBuffers(entry.indexBuffer));
        COPIES.clear();
        if (staging != null) {
            MemoryUtil.memFree(staging);
            staging = null;
        }
    }

    /** How many sorted copies there are: what a scenario asserts against. */
    public static int size() {
        return COPIES.size();
    }

    /** The camera position a subject was last sorted from as the mesh itself, in model space, or null; for a test. */
    @Nullable
    public static Vector3f sortedFrom(Object owner) {
        Entry entry = COPIES.get(new Copy(owner, 0));
        return entry == null ? null : new Vector3f(entry.sortedFrom);
    }
}
