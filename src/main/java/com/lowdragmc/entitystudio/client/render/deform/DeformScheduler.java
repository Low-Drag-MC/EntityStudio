package com.lowdragmc.entitystudio.client.render.deform;

import com.lowdragmc.entitystudio.client.render.ESShaders;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.StorageBindings;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * When deformation happens, relative to drawing.
 *
 * <p>A dispatch's output is not visible to a draw until a memory barrier, and a barrier is a pipeline-wide ordering
 * constraint: one per subject would serialise work that has no reason to be. So every subject's deformation is queued
 * during the entity pass and the whole batch runs at once, followed by exactly one barrier, before anything is drawn.
 * That is the same gap instanced drawing already deferred to, because grouping a crowd needs the whole crowd first.
 *
 * <p>The editor preview draws inside a GUI, after that flush has run for the frame, so it calls
 * {@link #runQueuedWork()} itself. That is a latency fix rather than the only flush: the level still renders behind an
 * open screen, so anything the viewport queues would go out on the next frame's pass anyway, one frame late.
 *
 * <p>No frustum culling and no visibility set: which subjects deform is decided by which were asked to draw, because
 * the caller is the draw. A second opinion about visibility would be two answers to one question.
 */
public final class DeformScheduler {

    /** One subject waiting to be deformed. */
    private record Queued(MeshRenderData mesh, DeformPool.Slot slot, int paletteBase, long version) {}

    private static final DeformPool POOL = new DeformPool();
    private static final SkinDeform SKINNING = new SkinDeform();
    /** The stage after skinning, for the subjects wearing a cloth (doc 72 §4.7). */
    private static final ClothDeform CLOTH = new ClothDeform();

    private static final List<Queued> QUEUE = new ArrayList<>();

    /**
     * The queue sorted into one run per mesh, and where each run starts in the subject table.
     *
     * <p>Kept between frames and cleared rather than rebuilt: a scene draws the same few models every frame, so these
     * reach the right size within a frame and stop allocating.
     */
    private static final List<MeshRenderData> GROUP_MESHES = new ArrayList<>();

    private static final List<List<Queued>> GROUP_SUBJECTS = new ArrayList<>();
    private static int[] groupBases = new int[16];

    /** How many dispatches were skipped because nothing had moved: the win, counted. */
    private static int skippedThisFrame;

    private static int dispatchedThisFrame;
    private static int dispatchCallsThisFrame;
    private static int skippedLastFrame;
    private static int dispatchedLastFrame;
    private static int dispatchCallsLastFrame;

    private DeformScheduler() {}

    /** Whether this client can deform on the GPU and draw the result. */
    public static boolean isAvailable() {
        return GlCaps.canDeformOnGpu() && ESShaders.canDrawDeformed() && SKINNING.isAvailable();
    }

    /**
     * Asks for this subject's vertices to be deformed into the pool this frame.
     *
     * @param owner identifies the subject across frames (the renderer component). Its slot is found again by
     *              identity, which lets an unmoved subject keep its vertices and skip the work.
     * @return where its vertices are, or null when it should be drawn the other way (the pool was full, or this
     *         client cannot do it at all). Null is an ordinary answer.
     */
    @Nullable
    public static DeformPool.Slot request(Object owner, MeshRenderData mesh, SkinPalette palette) {
        return request(owner, mesh, palette, null);
    }

    /**
     * The same, with a cloth blended into its section after the skinning.
     *
     * @param cloth null for none, or for a frame its part is drawn skinned (from inside the body)
     * @return null also when the cloth cannot be blended on this client: its section is then drawn on the CPU
     */
    @Nullable
    public static DeformPool.Slot request(
            Object owner, MeshRenderData mesh, SkinPalette palette, @Nullable ClothInstance cloth) {
        if (!isAvailable() || (cloth != null && !CLOTH.isAvailable())) {
            return null;
        }
        int vertices = mesh.streams().vertexCount();
        DeformPool.Slot slot = POOL.acquire(owner, vertices);
        if (slot == null) {
            return null;
        }
        long version = cloth == null ? palette.version() : clothVersion(palette.version(), cloth.version());
        if (slot.isCurrent(mesh, version)) {
            // Nothing has moved, so the pool already holds the right vertices and the dispatch is
            // skipped: the compute path's largest saving (a room of idle characters costs nothing),
            // possible only because slots persist across frames.
            skippedThisFrame++;
            return slot;
        }
        QUEUE.add(new Queued(mesh, slot, SKINNING.addPalette(palette), version));
        if (cloth != null) {
            // skinned again whenever the cloth moved, too: the blend reads the skinned vertex it writes over
            CLOTH.add(
                    cloth,
                    slot.offset()
                            + mesh.streams().section(cloth.renderSubmesh()).baseVertex());
        }
        return slot;
    }

    /**
     * A subject's version with its cloth's in it: changes when either does, and never equals a version without one
     * (the high half is never zero or all ones), so a frame drawn without the cloth is never taken for one with it.
     */
    static long clothVersion(int paletteVersion, int clothVersion) {
        return (((clothVersion & 0x7FFFFFFFL) + 1) << 32) | (paletteVersion & 0xFFFFFFFFL);
    }

    /**
     * Runs everything queued and makes it visible to drawing.
     *
     * <p>Called once per frame before the batched draws, and again by the editor preview for its batch of one. Free
     * when nothing is queued.
     *
     * <p>One dispatch per mesh, not per subject (measurements on {@link SkinDeform#dispatchGroup}). Instanced drawing
     * groups by mesh for the same reason; this is that argument one stage earlier.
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
        int[] bindings = StorageBindings.save(SkinDeform.STORAGE_BINDINGS);
        try {
            for (int g = 0; g < groups; g++) {
                List<Queued> subjects = GROUP_SUBJECTS.get(g);
                if (!SKINNING.dispatchGroup(GROUP_MESHES.get(g), POOL, groupBases[g], subjects.size())) {
                    continue;
                }
                for (Queued queued : subjects) {
                    queued.slot.markWritten(queued.mesh, queued.version);
                }
                dispatchedThisFrame += subjects.size();
                dispatchCallsThisFrame++;
            }
            QUEUE.clear();
            if (CLOTH.hasWork()) {
                // the cloth reads what the skinning just wrote
                ComputeProgram.barrierBetweenStages();
                CLOTH.run(POOL);
                CLOTH.beginFrame();
            }
        } finally {
            StorageBindings.restore(bindings);
            // a mesh whose last subject is gone must not stay held until some other mesh is deformed
            releaseGroups();
        }
        // one barrier for the whole batch, not one per group
        ComputeProgram.barrierBeforeDrawing();
        SKINNING.beginFrame();
    }

    /**
     * Sorts the queue into one run per mesh, held by identity.
     *
     * <p>A linear scan for the mesh, because it scans the distinct models on screen (a handful), not the crowd. A
     * hash map keyed on identity would be the same work with an allocation per frame.
     *
     * @return how many groups the front of the two lists holds
     */
    private static int group() {
        releaseGroups();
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

    private static void releaseGroups() {
        GROUP_MESHES.clear();
        for (List<Queued> subjects : GROUP_SUBJECTS) {
            subjects.clear();
        }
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
        // anything still queued was never flushed (the editor drew without reaching a flush, or a
        // frame was abandoned); dropping it is right, as next frame asks again
        QUEUE.clear();
        SKINNING.beginFrame();
        SKINNING.endFrame();
        CLOTH.beginFrame();
        CLOTH.endFrame();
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

    /** Dispatch calls those subjects took, one per mesh: the two numbers diverging is the merge working. */
    public static int dispatchCallsLastFrame() {
        return dispatchCallsLastFrame;
    }

    /** Subjects that needed no dispatch because nothing had moved, in that same frame. */
    public static int skippedLastFrame() {
        return skippedLastFrame;
    }

    /** Frees everything, through {@code ESRenderCaches}. */
    public static void releaseAll() {
        QUEUE.clear();
        GROUP_MESHES.clear();
        GROUP_SUBJECTS.clear();
        POOL.close();
        SKINNING.close();
        CLOTH.close();
        skippedThisFrame = 0;
        dispatchedThisFrame = 0;
        dispatchCallsThisFrame = 0;
    }
}
