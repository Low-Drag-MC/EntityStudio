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
 * <p>The editor preview does not reach that flush — it draws inside a GUI — so it runs its own batch
 * of one immediately. Same code, same order, one subject.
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

    /** How many dispatches were skipped because nothing had moved — the win, counted. */
    private static int skippedThisFrame;
    private static int dispatchedThisFrame;
    private static int skippedLastFrame;
    private static int dispatchedLastFrame;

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
     */
    public static void runQueuedWork() {
        if (QUEUE.isEmpty()) {
            return;
        }
        SKINNING.uploadPalettes();
        for (Queued queued : QUEUE) {
            if (SKINNING.dispatch(queued.mesh, POOL, queued.slot, queued.paletteBase)) {
                queued.slot.markWritten(queued.version);
                dispatchedThisFrame++;
            }
        }
        QUEUE.clear();
        // one barrier for the whole batch, not one per subject
        ComputeProgram.barrierBeforeDrawing();
        SKINNING.beginFrame();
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
        skippedThisFrame = 0;
        dispatchedThisFrame = 0;
        POOL.endFrame();
    }

    /** Dispatches issued in the frame that finished most recently. */
    public static int dispatchedLastFrame() {
        return dispatchedLastFrame;
    }

    /** Subjects that needed no dispatch because nothing had moved, in that same frame. */
    public static int skippedLastFrame() {
        return skippedLastFrame;
    }

    /** Frees everything — resource reload and world unload, through {@code ESRenderCaches}. */
    public static void releaseAll() {
        QUEUE.clear();
        POOL.close();
        SKINNING.close();
        skippedThisFrame = 0;
        dispatchedThisFrame = 0;
    }
}
