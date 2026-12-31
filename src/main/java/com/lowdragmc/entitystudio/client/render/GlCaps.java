package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.mojang.blaze3d.systems.RenderSystem;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.ARBInstancedArrays;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL33;
import org.lwjgl.opengl.GLCapabilities;

/**
 * What this client's OpenGL context can actually do, asked once, in one place.
 *
 * <p>Ask the extension, never the version. Minecraft asks GLFW for a 3.2 core context ({@code blaze3d/platform/Window})
 * and desktop drivers treat that as a floor, so the version string reports how the window was created, not what the
 * driver will do. Measured: with FML's early window disabled the context reports {@code 3.2.0} and
 * {@code OpenGL33 == false}, yet still advertises {@code GL_ARB_compute_shader}, compiles {@code #version 430} and
 * dispatches with bit-for-bit the same results as the 4.6 context.
 *
 * <p>macOS is capped at 4.1 and exposes neither extension, which is why the vertex-shader fallback is a permanent part
 * of the design rather than a transitional one.
 *
 * <p>The expressions below are the ones LDLib2's {@code LDLibShaders.supportComputeShader()} uses, so the two cannot
 * drift apart. Decided once per {@link GLCapabilities} instance, cached by identity: LWJGL builds one per context, so a
 * changed identity is the only signal that the answers might have changed.
 */
public final class GlCaps {

    @Nullable
    private static GLCapabilities decidedFor;

    private static boolean computeShaders;
    private static boolean shaderStorageBuffers;
    private static boolean indirectInstances;
    private static int maxBufferTexels;
    private static String description = "(not yet asked)";

    private GlCaps() {}

    /** Whether a compute shader can be dispatched. Needed by the deformation pipeline and nothing else. */
    public static boolean computeShaders() {
        decide();
        return computeShaders;
    }

    /**
     * Whether shader storage buffers are usable.
     *
     * <p>Asked separately from {@link #computeShaders()} even though real drivers have both, because LDLib2 guards
     * them separately: {@code ShaderSSBO}'s constructor crashes the client when its own check fails, so ours has to be
     * the same question rather than a proxy for it.
     */
    public static boolean shaderStorageBuffers() {
        decide();
        return shaderStorageBuffers;
    }

    /**
     * Whether geometry can be deformed by a compute pass and kept in a buffer: both of the above. The halves stay
     * separate so a driver with one and not the other is reported as such in the log rather than as "no compute".
     */
    public static boolean canDeformOnGpu() {
        return computeShaders() && shaderStorageBuffers();
    }

    /**
     * Whether draws can be read from a buffer, each with a base instance for its instanced attributes to start from
     * ({@link #attributeDivisor}): what a pack's batch tells its subjects apart by.
     */
    public static boolean indirectInstances() {
        decide();
        return indirectInstances;
    }

    /** {@code glVertexAttribDivisor}, core only since 3.3: from the extension where the context is Minecraft's 3.2. */
    public static void attributeDivisor(int location, int divisor) {
        if (GL.getCapabilities().OpenGL33) {
            GL33.glVertexAttribDivisor(location, divisor);
        } else {
            ARBInstancedArrays.glVertexAttribDivisorARB(location, divisor);
        }
    }

    /** The most texels a shader can read from one buffer texture: 65536 is all a driver must have. */
    public static int maxBufferTexels() {
        decide();
        return maxBufferTexels;
    }

    /** A line for the log and for Display Info: the context's own account of itself. */
    public static String description() {
        decide();
        return description;
    }

    /**
     * Reads the answers off the current context, at most once per context.
     *
     * <p>{@link GL#getCapabilities()} is thread-local: LWJGL binds it to the thread that made the context current,
     * and asking from another thread throws. The assert says so up front rather than in a deeper stack trace.
     */
    private static void decide() {
        RenderSystem.assertOnRenderThread();
        GLCapabilities caps = GL.getCapabilities();
        if (caps == decidedFor) {
            return;
        }
        decidedFor = caps;
        computeShaders = caps.GL_ARB_compute_shader;
        shaderStorageBuffers = caps.GL_ARB_shader_storage_buffer_object;
        indirectInstances = caps.GL_ARB_multi_draw_indirect
                && caps.GL_ARB_base_instance
                && (caps.OpenGL33 || caps.GL_ARB_instanced_arrays);
        maxBufferTexels = GL11.glGetInteger(GL31.GL_MAX_TEXTURE_BUFFER_SIZE);
        // ASCII only: this line is meant to be found by a grep in a build log, and the log is not
        // UTF-8 on every platform (an em dash came back as a replacement character).
        description = GL11.glGetString(GL11.GL_VERSION) + " on " + GL11.glGetString(GL11.GL_RENDERER);
        EntityStudio.LOGGER.info(
                "[studio] GL context: {} | compute={} ssbo={} indirect={}",
                description,
                computeShaders,
                shaderStorageBuffers,
                indirectInstances);
        if (!computeShaders) {
            // Loud, because the symptom is not an error but a number: characters still draw, they
            // just cost what they cost before.
            EntityStudio.LOGGER.warn("[studio] no compute shaders on this context — the deformation "
                    + "cache is unavailable and skinning runs in the vertex shader. Expected on "
                    + "macOS, where 4.1 is the ceiling; anywhere else this is worth reporting.");
        }
    }
}
