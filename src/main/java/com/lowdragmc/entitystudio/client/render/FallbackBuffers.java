package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.jetbrains.annotations.Nullable;

/**
 * Where the CPU fallback's vertices are written: into the pass's own buffers, beside every other entity's, up to
 * {@link #SHARED_VERTICES} a frame; a section there is no more room for, into one buffer here, drawn once it is written.
 *
 * <p>A pass keeps what it is given until it ends (a shader pack's shadow pass all of it), and {@link ByteBufferBuilder}
 * counts bytes in an int nothing checks: past 2 GB it writes outside its memory and the process dies.
 */
final class FallbackBuffers {

    /** About 57 MB of a shader pack's vertices, the widest there are. */
    static final int SHARED_VERTICES = 1 << 20;

    /** What the buffer here holds at most: whole triangles, four vertices each. */
    static final int OWN_TRIANGLES = 1 << 16;

    private static int frame;
    private static int shared;

    @Nullable
    private static ByteBufferBuilder bytes;

    @Nullable
    private static MultiBufferSource.BufferSource own;

    private static int ownFrame;

    private FallbackBuffers() {}

    /** Whether the pass's buffers take this many more; counted as written when they do. */
    static boolean share(long vertices) {
        return share(vertices, ESFrameDriver.drawnFrame());
    }

    static boolean share(long vertices, int now) {
        if (now != frame) {
            frame = now;
            shared = 0;
        }
        if (vertices > SHARED_VERTICES - shared) {
            return false;
        }
        shared += (int) vertices;
        return true;
    }

    /** For at most {@link #OWN_TRIANGLES}, then {@link #drawOwn}. */
    static VertexConsumer own(RenderType type) {
        if (own == null) {
            bytes = new ByteBufferBuilder(type.bufferSize());
            own = MultiBufferSource.immediate(bytes);
        }
        ownFrame = ESFrameDriver.drawnFrame();
        return own.getBuffer(type);
    }

    static void drawOwn(RenderType type) {
        own.endBatch(type);
    }

    static void sweep() {
        if (bytes != null && ESFrameDriver.drawnFrame() - ownFrame > ScratchCapacity.KEEP_FRAMES) {
            releaseAll();
        }
    }

    static void releaseAll() {
        if (bytes != null) {
            bytes.close();
            bytes = null;
            own = null;
        }
    }
}
