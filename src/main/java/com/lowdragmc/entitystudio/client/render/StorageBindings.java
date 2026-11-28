package com.lowdragmc.entitystudio.client.render;

import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL43;

/**
 * Shader storage buffer binding points a dispatch or a draw of ours borrows, put back after it.
 *
 * <p>The points are shared with everything else in the frame, and a shader pack keeps its own buffers on them for the
 * whole frame: Iris binds a pack's storage buffers once ({@code ShaderStorageBufferHolder.setupBuffers}, by
 * {@code glBindBufferBase}) and every program after reads them where it left them. iterationRP keeps its exposure and
 * other frame-wide values at point 0; the skinning left a mesh's vertices there, and the pack's entity program read
 * them as its settings and discarded every pixel of whatever it drew next (doc 37 §8).
 */
public final class StorageBindings {

    private StorageBindings() {}

    /** What is bound at points {@code 0..count-1}. */
    public static int[] save(int count) {
        int[] saved = new int[count];
        for (int i = 0; i < count; i++) {
            saved[i] = GL30.glGetIntegeri(GL43.GL_SHADER_STORAGE_BUFFER_BINDING, i);
        }
        return saved;
    }

    /** Binds back what {@link #save} found. */
    public static void restore(int[] saved) {
        for (int i = 0; i < saved.length; i++) {
            GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, i, saved[i]);
        }
    }

    /** What is bound at one point. */
    public static int at(int index) {
        return GL30.glGetIntegeri(GL43.GL_SHADER_STORAGE_BUFFER_BINDING, index);
    }
}
