package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * One submesh, uploaded to the GPU once (design doc 08 §2).
 *
 * <p>This is the change the bench asked for. Measured on the CPU path, re-submitting a 1728-vertex
 * mesh cost <b>22µs per entity per frame</b> — 61% of the whole rendering cost, and every byte of
 * it re-sending data that had not changed since the model loaded. Skinning on the CPU cost another
 * 13µs. Both disappear here: the geometry is uploaded once, and the only thing that varies per
 * frame is a bone palette handed to the vertex shader.
 *
 * <p>Driven with plain GL rather than {@code BufferBuilder}/{@code VertexBuffer}: those are built
 * around rebuilding geometry every frame and their typed vertex API has no way to write custom
 * elements like joint indices, so using them here would mean fighting the very assumption this
 * class exists to break.
 */
public final class GpuSkinnedMesh implements AutoCloseable {

    private final int vao;
    private final int vbo;
    private final int ebo;
    private final int indexCount;
    private boolean closed;

    public GpuSkinnedMesh(SubMesh submesh) {
        int stride = ESVertexFormats.SKINNED.getVertexSize();
        int vertices = submesh.vertexCount();
        indexCount = submesh.indices().length;

        ByteBuffer vertexData = MemoryUtil.memAlloc(vertices * stride);
        ByteBuffer indexData = MemoryUtil.memAlloc(indexCount * Integer.BYTES);
        try {
            writeVertices(submesh, vertexData, stride);
            for (int index : submesh.indices()) {
                indexData.putInt(index);
            }
            vertexData.flip();
            indexData.flip();

            vao = GlStateManager._glGenVertexArrays();
            vbo = GlStateManager._glGenBuffers();
            ebo = GlStateManager._glGenBuffers();

            GlStateManager._glBindVertexArray(vao);
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, vertexData, GL15.GL_STATIC_DRAW);
            // the format knows its own offsets, so the attribute wiring stays in one place
            ESVertexFormats.SKINNED.setupBufferState();
            GlStateManager._glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, ebo);
            GL15.glBufferData(GL15.GL_ELEMENT_ARRAY_BUFFER, indexData, GL15.GL_STATIC_DRAW);
            GlStateManager._glBindVertexArray(0);
        } finally {
            MemoryUtil.memFree(vertexData);
            MemoryUtil.memFree(indexData);
        }
    }

    private static void writeVertices(SubMesh submesh, ByteBuffer out, int stride) {
        float[] positions = submesh.positions();
        float[] normals = submesh.normals();
        float[] uv0 = submesh.uv0();
        byte[] joints = submesh.joints();
        float[] weights = submesh.weights();
        for (int v = 0; v < submesh.vertexCount(); v++) {
            int base = v * stride;
            int p = v * 3;
            int j = v * 4;
            out.position(base);
            out.putFloat(positions[p]).putFloat(positions[p + 1]).putFloat(positions[p + 2]);
            out.put(normalByte(normals[p])).put(normalByte(normals[p + 1])).put(normalByte(normals[p + 2]));
            out.put((byte) 0);   // padding declared by the format
            out.putFloat(uv0 == null ? 0f : uv0[v * 2]).putFloat(uv0 == null ? 0f : uv0[v * 2 + 1]);
            if (joints == null) {
                // an unskinned submesh still rides this format: pin it to bone 0 with full weight
                out.put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 0);
                out.putFloat(1f).putFloat(0f).putFloat(0f).putFloat(0f);
            } else {
                out.put(joints[j]).put(joints[j + 1]).put(joints[j + 2]).put(joints[j + 3]);
                out.putFloat(weights[j]).putFloat(weights[j + 1])
                        .putFloat(weights[j + 2]).putFloat(weights[j + 3]);
            }
        }
        out.position(submesh.vertexCount() * stride);
    }

    /** Vanilla's NORMAL element is a signed byte normalised to [-1, 1]. */
    private static byte normalByte(float value) {
        return (byte) Math.round(Math.max(-1f, Math.min(1f, value)) * 127f);
    }

    /** Issues the draw. The caller has already bound the shader and set the palette. */
    public void draw() {
        if (closed) {
            return;
        }
        GlStateManager._glBindVertexArray(vao);
        RenderSystem.drawElements(GL15.GL_TRIANGLES, indexCount, GL15.GL_UNSIGNED_INT);
        unbind();
    }

    /** Draws {@code count} instances; the shader reads their per-instance data from a buffer. */
    public void drawInstanced(int count) {
        if (closed || count <= 0) {
            return;
        }
        GlStateManager._glBindVertexArray(vao);
        org.lwjgl.opengl.GL31.glDrawElementsInstanced(
                GL15.GL_TRIANGLES, indexCount, GL15.GL_UNSIGNED_INT, 0L, count);
        unbind();
    }

    /**
     * Puts the vertex array binding back to none — <b>and tells vanilla so</b>.
     *
     * <p>⚠️ {@code BufferUploader} remembers which of its immediate-mode {@code VertexBuffer}s it
     * bound last and skips the bind when the next draw wants the same one. Binding our own array and
     * then array 0 behind its back leaves that memory stale, so the next vanilla immediate draw with
     * the <i>same vertex format</i> as the last one before us is issued against array 0 and draws
     * nothing. That is exactly one line batch: the editor's ground grid is flushed before the body,
     * so the skeleton editor's bone lines — same {@code POSITION_COLOR_NORMAL} format, flushed after
     * it — vanished without an error, while the transform gizmo, which alternates two formats and
     * so always re-binds, kept working and made the loss look like anything but this.
     */
    private static void unbind() {
        GlStateManager._glBindVertexArray(0);
        BufferUploader.invalidate();
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        GlStateManager._glDeleteBuffers(vbo);
        GlStateManager._glDeleteBuffers(ebo);
        GL30.glDeleteVertexArrays(vao);
    }
}
