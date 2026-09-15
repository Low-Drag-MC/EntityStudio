package com.lowdragmc.entitystudio.client.render.deform;

import com.lowdragmc.entitystudio.client.render.ESShaders;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>When deformation happens, relative to drawing.</b>
 *
 * <p>Two facts decide the whole shape of this class. A dispatch's output is not visible to a draw
 * until a memory barrier, and <b>a barrier is a pipeline-wide ordering constraint</b> — issuing one
 * per subject would serialise work that has no reason to be serialised. So every subject's
 * deformation is queued during the entity pass and the whole batch runs at once, followed by exactly
 * one barrier, before anything is drawn.
 *
 * <p>That fits the renderer that was already here: instanced drawing already deferred to the end of
 * the entity pass, because grouping a crowd needs the whole crowd first. The deformation slots into
 * the same gap.
 *
 * <p>The editor preview draws inside a GUI, after that flush has already run for the frame, so it
 * calls {@link #runQueuedWork()} itself. ⚠️ That is a <b>latency</b> fix rather than the only flush:
 * the level still renders behind an open screen, so anything the viewport queues would go out on the
 * next frame's pass anyway — one frame late. Same code, same order, one subject.
 *
 * <h2>What is deliberately not here</h2>
 *
 * <p>No frustum culling and no visibility set. Which subjects deform is decided by which subjects
 * were <i>asked to draw</i>, because the caller is the draw. Adding a second opinion about
 * visibility would mean two answers to one question, and the one that is already right is the one
 * the renderer is acting on.
 */
public final class DeformScheduler {

    /** One subject waiting to be deformed. */
    private record Queued(MeshRenderData mesh, DeformPool.Slot slot, int paletteBase, int version) {
    }

    private static final DeformPool POOL = new DeformPool();
    private static final SkinDeform SKINNING = new SkinDeform();
    private static final List<Queued> QUEUE = new ArrayList<>();

    /**
     * The queue sorted into one run per mesh, and where each run starts in the subject table.
     *
     * <p>Kept between frames and cleared rather than rebuilt: a scene draws the same few models every
     * frame, so these end up the right size within a frame of starting and never allocate again.
     */
    private static final List<MeshRenderData> GROUP_MESHES = new ArrayList<>();
    private static final List<List<Queued>> GROUP_SUBJECTS = new ArrayList<>();
    private static int[] groupBases = new int[16];

    /** How many dispatches were skipped because nothing had moved — the win, counted. */
    private static int skippedThisFrame;
    private static int dispatchedThisFrame;
    private static int dispatchCallsThisFrame;
    private static int skippedLastFrame;
    private static int dispatchedLastFrame;
    private static int dispatchCallsLastFrame;

    private DeformScheduler() {
    }

    /** Whether this client can deform on the GPU and draw the result. */
    public static boolean isAvailable() {
        return GlCaps.canDeformOnGpu() && ESShaders.canDrawDeformed() && SKINNING.isAvailable();
    }

    /**
     * Asks for this subject's vertices to be deformed into the pool this frame.
     *
     * @param owner   identifies the subject across frames — the renderer component. Its slot is
     *                found again by identity, which is what lets an unmoved subject keep its
     *                vertices and skip the work entirely.
     * @return where its vertices are, or null when it should be drawn the other way — the pool was
     *         full, or this client cannot do it at all. <b>Null is an ordinary answer.</b>
     */
    @Nullable
    public static DeformPool.Slot request(Object owner, MeshRenderData mesh, SkinPalette palette) {
        if (!isAvailable()) {
            return null;
        }
        int vertices = mesh.streams().vertexCount();
        DeformPool.Slot slot = POOL.acquire(owner, vertices);
        if (slot == null) {
            return null;
        }
        if (slot.isCurrent(palette.version())) {
            // ⚠️ Nothing has moved, so the pool already holds the right vertices and the dispatch is
            // skipped outright. This is where the compute path's largest saving comes from — a room
            // full of idle characters costs nothing at all — and it is only possible because slots
            // persist across frames.
            skippedThisFrame++;
            return slot;
        }
        QUEUE.add(new Queued(mesh, slot, SKINNING.addPalette(palette), palette.version()));
        return slot;
    }

    /**
     * Runs everything queued and makes it visible to drawing.
     *
     * <p>Called once per frame before the batched draws, and again by the editor preview for its
     * batch of one. Safe and free when nothing is queued.
     *
     * <p>⚠️ <b>One dispatch per mesh, not per subject.</b> Every copy of a model reads the same two
     * input buffers and differs only in where it writes and which palette it reads, so the subjects
     * of a mesh go out as one dispatch with the subject on the y axis. A crowd of 1497 was 1497
     * dispatches of nine GL calls each before this — thirteen thousand driver calls a frame, more
     * than the entire GPU cost of the skinning — and it made the compute path lose to the vertex
     * shader it replaces. The whole of instanced drawing already groups by mesh for the same reason;
     * this is that argument applied one stage earlier.
     */
    public static void runQueuedWork() {
        if (QUEUE.isEmpty()) {
            return;
        }
        int groups = group();
        // laid out first and in group order, because the kernel addresses this table by its own y
        // index: a mesh's subjects have to be contiguous in it
        for (int g = 0; g < groups; g++) {
            List<Queued> subjects = GROUP_SUBJECTS.get(g);
            for (int s = 0; s < subjects.size(); s++) {
                Queued queued = subjects.get(s);
                int index = SKINNING.addSubject(queued.slot.offset(), queued.paletteBase);
                if (s == 0) {
                    groupBases[g] = index;
                }
            }
        }
        SKINNING.uploadPalettes();
        for (int g = 0; g < groups; g++) {
            List<Queued> subjects = GROUP_SUBJECTS.get(g);
            if (!SKINNING.dispatchGroup(GROUP_MESHES.get(g), POOL, groupBases[g], subjects.size())) {
                continue;
            }
            for (Queued queued : subjects) {
                queued.slot.markWritten(queued.version);
            }
            dispatchedThisFrame += subjects.size();
            dispatchCallsThisFrame++;
        }
        QUEUE.clear();
        // one barrier for the whole batch, not one per group
        ComputeProgram.barrierBeforeDrawing();
        SKINNING.beginFrame();
    }

    /**
     * Sorts the queue into one run per mesh, held by identity.
     *
     * <p>A linear scan for the mesh, because what it scans is the number of <i>distinct models</i> on
     * screen — a handful, while the queue behind it is the whole crowd. A hash map keyed on identity
     * would be the same work with an allocation per frame.
     *
     * @return how many groups the front of the two lists holds
     */
    private static int group() {
        GROUP_MESHES.clear();
        for (List<Queued> subjects : GROUP_SUBJECTS) {
            subjects.clear();
        }
        for (Queued queued : QUEUE) {
            int index = -1;
            for (int g = 0; g < GROUP_MESHES.size(); g++) {
                if (GROUP_MESHES.get(g) == queued.mesh) {
                    index = g;
                    break;
                }
            }
            if (index < 0) {
                index = GROUP_MESHES.size();
                GROUP_MESHES.add(queued.mesh);
                if (GROUP_SUBJECTS.size() <= index) {
                    GROUP_SUBJECTS.add(new ArrayList<>());
                }
            }
            GROUP_SUBJECTS.get(index).add(queued);
        }
        if (groupBases.length < GROUP_MESHES.size()) {
            groupBases = new int[GROUP_MESHES.size()];
        }
        return GROUP_MESHES.size();
    }

    /** The buffer every deformed draw reads. */
    public static int poolBufferId() {
        return POOL.bufferId();
    }

    public static DeformPool pool() {
        return POOL;
    }

    /** Ends the frame: rolls the counters and lets go of slots nobody asked for. */
    public static void endFrame() {
        // anything still queued was never flushed — the editor drew without reaching a flush, or a
        // frame was abandoned. Dropping it is right: next frame asks again.
        QUEUE.clear();
        SKINNING.beginFrame();
        skippedLastFrame = skippedThisFrame;
        dispatchedLastFrame = dispatchedThisFrame;
        dispatchCallsLastFrame = dispatchCallsThisFrame;
        skippedThisFrame = 0;
        dispatchedThisFrame = 0;
        dispatchCallsThisFrame = 0;
        POOL.endFrame();
    }

    /** Subjects deformed in the frame that finished most recently. */
    public static int dispatchedLastFrame() {
        return dispatchedLastFrame;
    }

    /**
     * Dispatch <i>calls</i> those subjects took — one per mesh, so the two numbers diverging is the
     * merge working.
     */
    public static int dispatchCallsLastFrame() {
        return dispatchCallsLastFrame;
    }

    /** Subjects that needed no dispatch because nothing had moved, in that same frame. */
    public static int skippedLastFrame() {
        return skippedLastFrame;
    }

    /** Frees everything — resource reload and world unload, through {@code ESRenderCaches}. */
    public static void releaseAll() {
        QUEUE.clear();
        GROUP_MESHES.clear();
        GROUP_SUBJECTS.clear();
        POOL.close();
        SKINNING.close();
        skippedThisFrame = 0;
        dispatchedThisFrame = 0;
        dispatchCallsThisFrame = 0;
    }
}
