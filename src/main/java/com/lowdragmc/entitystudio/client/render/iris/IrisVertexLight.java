package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.StorageBindings;
import com.lowdragmc.entitystudio.client.render.deform.ComputeProgram;
import com.lowdragmc.entitystudio.client.render.light.LevelLightVolume;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.Util;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL43;

/**
 * Each vertex's light for a subject a shader pack draws on its own ({@link IrisDrawCall}) and lit where its vertices
 * are (doc 82). A batched subject has it written beside the vertices its kernel poses; one drawn alone keeps the mesh's
 * vertices, so its light goes into a buffer of the frame's that the pack's program reads as UV2.
 *
 * <p>One dispatch for the whole mesh, read by every section and pass of the subject: they are drawn one after another,
 * so only the last subject written is remembered. Render thread only.
 */
public final class IrisVertexLight {

    /** Shader storage binding points the kernel borrows: the geometry and the light. */
    private static final int STORAGE_BINDINGS = 2;

    private static final long MIN_BYTES = 64 * 1024;
    private static final long IDLE_MS = 10_000;

    @Nullable
    private static ComputeProgram program;

    private static boolean attempted;
    private static int buffer;
    private static long capacity;
    private static long used;
    /** Written this frame, across any growth: what the next frame is sized by. */
    private static long frameBytes;

    private static int frame = Integer.MIN_VALUE;
    private static long writtenAt;

    // the subject written last, and where its light went
    private static int lastSource;
    private static int lastVertex;
    private static int lastCount;
    private static int lastLight;
    private static final Matrix4f LAST_POSE = new Matrix4f();
    private static long lastOffset = -1;

    private IrisVertexLight() {}

    static int buffer() {
        return buffer;
    }

    /** The bytes held on the GPU. */
    public static long capacity() {
        return capacity;
    }

    /**
     * Writes the light at each of a subject's vertices, where its geometry is now.
     *
     * @param geometrySource the buffer holding the subject's positions and normals, in the geometry layout
     * @param geometryVertex the subject's first vertex in it
     * @param pose           camera-relative
     * @param packedLight    marked {@link LevelLightVolume#PER_VERTEX}: what a vertex with nothing kept around it gets
     * @return where the light of the mesh's first vertex is in {@link #buffer()}, in bytes; -1 when it cannot be had,
     *     and the subject is then lit with its one light
     */
    static long write(
            int geometrySource, int geometryVertex, int vertexCount, Matrix4f pose, Matrix3f normal, int packedLight) {
        int now = ESFrameDriver.frame();
        if (now != frame) {
            startFrame(now);
        }
        if (lastOffset >= 0
                && lastSource == geometrySource
                && lastVertex == geometryVertex
                && lastCount == vertexCount
                && lastLight == packedLight
                && LAST_POSE.equals(pose)) {
            return lastOffset;
        }
        if (vertexCount <= 0 || !load()) {
            return -1;
        }
        long bytes = (long) vertexCount * Integer.BYTES;
        if (used + bytes > capacity) {
            // what was written this frame is drawn already: the new storage starts empty
            allocate(grown(capacity, bytes));
        }
        long offset = used;
        ComputeProgram kernel = program;
        kernel.use();
        int[] bindings = StorageBindings.save(STORAGE_BINDINGS);
        boolean bound = LevelLightVolume.bindCompute(kernel);
        try {
            if (!bound) {
                return -1;
            }
            GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 0, geometrySource);
            GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 1, buffer);
            kernel.setInt("GeometryBase", geometryVertex);
            kernel.setInt("OutputBase", (int) (offset / Integer.BYTES));
            kernel.setInt("VertexCount", vertexCount);
            int fallback = packedLight & ~LevelLightVolume.PER_VERTEX;
            kernel.setInts("Fallback", fallback & 0xFFFF, fallback >> 16 & 0xFFFF);
            kernel.setMatrix("Pose", pose);
            kernel.setMatrix("NormalPose", normal);
            kernel.dispatch(vertexCount);
        } finally {
            LevelLightVolume.unbindCompute();
            StorageBindings.restore(bindings);
            kernel.release();
        }
        // drawn from straight after, so not left for the frame's one barrier
        GL43.glMemoryBarrier(GL43.GL_VERTEX_ATTRIB_ARRAY_BARRIER_BIT);
        used = offset + bytes;
        frameBytes += bytes;
        lastSource = geometrySource;
        lastVertex = geometryVertex;
        lastCount = vertexCount;
        lastLight = packedLight;
        LAST_POSE.set(pose);
        lastOffset = offset;
        return offset;
    }

    /** Orphans the buffer, which last frame's draws may still be reading, at the size last frame called for. */
    private static void startFrame(int now) {
        frame = now;
        writtenAt = Util.getMillis();
        long lastFrame = frameBytes;
        frameBytes = 0;
        if (buffer != 0) {
            allocate(sized(capacity, lastFrame));
        }
    }

    /** Room for a frame that wrote {@code lastFrame}; no more than four times it, so one busy frame is not held. */
    static long sized(long capacity, long lastFrame) {
        if (lastFrame > capacity) {
            return Math.max(capacity * 2, lastFrame);
        }
        return lastFrame * 4 < capacity ? Math.max(lastFrame * 2, MIN_BYTES) : capacity;
    }

    static long grown(long capacity, long bytes) {
        return Math.max(capacity * 2, Math.max(bytes, MIN_BYTES));
    }

    private static void allocate(long bytes) {
        if (buffer == 0) {
            buffer = GlStateManager._glGenBuffers();
        }
        capacity = bytes;
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, buffer);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, capacity, GL15.GL_STREAM_DRAW);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        used = 0;
        lastOffset = -1;
    }

    private static boolean load() {
        if (!attempted) {
            attempted = true;
            program = ComputeProgram.load(
                    ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "shaders/es_iris_light.comp"));
        }
        return program != null;
    }

    /** Lets the buffer go once nothing has been written for a while. Once a frame. */
    public static void sweep() {
        if (buffer != 0 && Util.getMillis() - writtenAt > IDLE_MS) {
            freeBuffer();
        }
    }

    public static void releaseAll() {
        freeBuffer();
        frame = Integer.MIN_VALUE;
        if (program != null) {
            program.close();
            program = null;
        }
        attempted = false;
    }

    private static void freeBuffer() {
        if (buffer != 0) {
            GlStateManager._glDeleteBuffers(buffer);
            buffer = 0;
        }
        capacity = 0;
        used = 0;
        frameBytes = 0;
        lastOffset = -1;
    }
}
