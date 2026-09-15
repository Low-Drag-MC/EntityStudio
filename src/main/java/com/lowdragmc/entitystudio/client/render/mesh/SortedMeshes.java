package com.lowdragmc.entitystudio.client.render.mesh;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL15;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Back-to-front triangle order, per subject — what a translucent model needs when it overlaps itself.
 *
 * <p>Alpha blending is order-dependent, so a translucent mesh drawn in the order its file lists
 * triangles shows whichever surface happened to come last. Sorting fixes it, and <b>only the index
 * buffer changes</b>: the three vertex streams stay shared, exactly as they are for every other
 * subject. Photon does the same thing for its particles ({@code MeshDataSorter}), though it can
 * afford to sort the mesh it rebuilds every frame while ours is uploaded once.
 *
 * <p>⚠️ <b>Per subject, so a sorted renderer cannot be instanced.</b> Two copies of a model seen
 * from different sides need different orders, and instancing exists to share one.
 *
 * <h2>The camera comes to the mesh</h2>
 *
 * <p>The sort key is the camera's position transformed into model space — one matrix inverse per
 * subject — rather than every centroid transformed into the camera's. It also means a rotating
 * object re-sorts for the same reason a moving camera does, with no separate test for it.
 */
public final class SortedMeshes {

    /**
     * How far the camera may move in model space before the order is rebuilt, squared.
     *
     * <p>⚠️ Not every frame. Vanilla re-sorts a translucent chunk on a movement threshold for the
     * same reason: the order is stable under small movements, and a sort plus an upload per subject
     * per frame is the cost this exists to avoid paying continuously.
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

    private static final Map<Object, Entry> COPIES = new HashMap<>();
    private static long frame;

    /** Scratch, reused: drawing is single-threaded and these are the whole mesh's worth. */
    private static int[] order = new int[0];
    private static float[] keys = new float[0];
    private static final Matrix4f INVERSE = new Matrix4f();
    private static final Vector3f CAMERA = new Vector3f();

    private SortedMeshes() {
    }

    /**
     * The index buffer holding this subject's triangles back to front, sorting them again if the
     * view of it has changed enough.
     *
     * @param owner       identifies the subject across frames — the renderer component
     * @param modelMatrix this subject's transform, camera-relative
     * @return the buffer to draw with, or -1 when there is nothing to sort
     */
    public static int get(Object owner, Mesh mesh, MeshRenderData data, Matrix4f modelMatrix) {
        RenderSystem.assertOnRenderThread();
        MeshStreams streams = data.streams();
        if (streams.indexCount() == 0) {
            return -1;
        }
        Entry entry = COPIES.get(owner);
        if (entry != null && entry.mesh != mesh) {
            // the subject changed model, so its order is about somebody else's triangles
            GlStateManager._glDeleteBuffers(entry.indexBuffer);
            COPIES.remove(owner);
            entry = null;
        }
        if (entry == null) {
            entry = new Entry(GlStateManager._glGenBuffers(), mesh);
            COPIES.put(owner, entry);
        }
        entry.usedInFrame = frame;

        // ⚠️ The camera is at the origin of the frame the model matrix maps INTO — world rendering
        // hands us a camera-relative stack — so its position in model space is where the inverse
        // sends the origin.
        modelMatrix.invert(INVERSE).transformPosition(CAMERA.set(0f, 0f, 0f));
        if (CAMERA.distanceSquared(entry.sortedFrom) <= RESORT_DISTANCE_SQUARED) {
            return entry.indexBuffer;
        }
        entry.sortedFrom.set(CAMERA);
        upload(entry, mesh, streams);
        return entry.indexBuffer;
    }

    /**
     * Sorts every section's triangles and writes the whole index buffer.
     *
     * <p>⚠️ Section by section, and each one's indices stay <b>submesh-local</b> — the layout has to
     * match the shared buffer exactly, because the sections' offsets and base vertices are the same
     * ones either way. A sort that moved triangles between sections would draw one material's
     * geometry with another's.
     */
    private static void upload(Entry entry, Mesh mesh, MeshStreams streams) {
        float[] centroids = streams.centroids();
        ByteBuffer out = MemoryUtil.memAlloc(streams.indexBytes());
        try {
            for (int s = 0; s < streams.sectionCount(); s++) {
                MeshSection section = streams.section(s);
                SubMesh submesh = mesh.submesh(s);
                int[] indices = submesh.indices();
                int triangles = section.indexCount() / 3;
                int firstTriangle = section.indexOffset() / 3;
                if (order.length < triangles) {
                    order = new int[triangles];
                    keys = new float[triangles];
                }
                sortTriangles(centroids, firstTriangle, triangles, CAMERA, order, keys);
                for (int t = 0; t < triangles; t++) {
                    int at = order[t] * 3;
                    out.putInt(indices[at]).putInt(indices[at + 1]).putInt(indices[at + 2]);
                }
            }
            out.flip();
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, entry.indexBuffer);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, out, GL15.GL_DYNAMIC_DRAW);
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        } finally {
            MemoryUtil.memFree(out);
        }
    }

    /**
     * Fills {@code order} with one section's triangle indices, <b>farthest from the camera first</b>.
     *
     * <p>Pure, and separated for that reason: this is the whole of what sorting means and none of it
     * needs a graphics context, so it is the part a test can hold to an exact answer.
     *
     * <p>⚠️ Insertion sort rather than a comparator over {@code Integer[]}: this runs over every
     * triangle of a mesh, and boxing one object per triangle would cost more than the sort. It also
     * suits the traffic — between two sorts of the same object the order barely changes, and
     * insertion sort is linear on nearly-sorted input.
     *
     * @param firstTriangle where this section's triangles start in {@code centroids}
     * @param order         filled with indices relative to the section, 0 .. {@code count}-1
     * @param keys          scratch, {@code count} long
     */
    static void sortTriangles(float[] centroids, int firstTriangle, int count, Vector3f camera,
                              int[] order, float[] keys) {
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
        Iterator<Map.Entry<Object, Entry>> it = COPIES.entrySet().iterator();
        while (it.hasNext()) {
            Entry entry = it.next().getValue();
            if (frame - entry.usedInFrame <= KEEP_FRAMES) {
                continue;
            }
            GlStateManager._glDeleteBuffers(entry.indexBuffer);
            it.remove();
        }
    }

    /** Frees every sorted copy — through {@code ESRenderCaches}. */
    public static void releaseAll() {
        COPIES.values().forEach(entry -> GlStateManager._glDeleteBuffers(entry.indexBuffer));
        COPIES.clear();
    }

    /** How many subjects hold a sorted copy — what a scenario asserts against. */
    public static int size() {
        return COPIES.size();
    }

    /** The order a subject was last sorted from, in model space, or null — for a test. */
    @Nullable
    public static Vector3f sortedFrom(Object owner) {
        Entry entry = COPIES.get(owner);
        return entry == null ? null : new Vector3f(entry.sortedFrom);
    }
}
