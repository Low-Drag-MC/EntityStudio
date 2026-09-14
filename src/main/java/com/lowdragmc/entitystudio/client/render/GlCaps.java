package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.mojang.blaze3d.systems.RenderSystem;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GLCapabilities;

/**
 * What this client's OpenGL context can actually do — asked once, in one place.
 *
 * <p><b>The context is not the graphics card.</b> Minecraft asks GLFW for a 3.2 core
 * forward-compatible context ({@code blaze3d/platform/Window}); desktop drivers treat that as a
 * floor and hand back 4.6, but nothing guarantees it. Two things in this project's own history turn
 * on that distinction:
 *
 * <ul>
 *   <li>FML's early window is what asks for 4.6, and Minecraft inherits its context. Turn the early
 *       window off — which the headless test harness does when it finds no monitor — and the game
 *       creates its own window with its own 3.2 hints, and LWJGL loads no entry point above 3.2.
 *       An RTX 4080 then reports {@code OpenGL33 == false}.
 *   <li><b>macOS is capped at 4.1 for ever.</b> Compute shaders and SSBOs are GL 4.3. There is no
 *       version of this mod on macOS that gets the compute path, which is why the fallback is a
 *       permanent part of the design rather than a transitional one.
 * </ul>
 *
 * <p>So every answer here is a question about <i>this context</i>, and the honest form of it is an
 * extension flag rather than a version number: {@code GL_ARB_compute_shader} is exactly what LWJGL
 * sets when the entry points are loadable, and it is the same expression LDLib2's
 * {@code LDLibShaders.supportComputeShader()} uses, so the two cannot drift apart.
 *
 * <p>Decided once per {@link GLCapabilities} instance and cached by reference identity — the pattern
 * Photon's {@code GlInstancing} uses, for the same reason: LWJGL builds one of these per context, so
 * a changed identity is the only signal that the answers might have changed, and a pointer compare
 * is what a per-draw question should cost.
 */
public final class GlCaps {

    /** The capabilities object the answers below were derived from; null until first asked. */
    @Nullable
    private static GLCapabilities decidedFor;

    private static boolean computeShaders;
    private static boolean shaderStorageBuffers;
    private static String description = "(not yet asked)";

    /**
     * What a test or a troubleshooting user has pretended the driver cannot do; null to tell the
     * truth. See {@link #pretendComputeIsUnavailable}.
     */
    @Nullable
    private static Boolean computeOverride;

    private GlCaps() {
    }

    /**
     * Whether a compute shader can be dispatched — {@code GL_ARB_compute_shader}, i.e. GL 4.3.
     *
     * <p>Needed by the deformation pipeline and by nothing else: every draw path works without it.
     */
    public static boolean computeShaders() {
        if (computeOverride != null) {
            return computeOverride;
        }
        decide();
        return computeShaders;
    }

    /**
     * Whether shader storage buffers are usable — {@code GL_ARB_shader_storage_buffer_object}, also
     * GL 4.3.
     *
     * <p>Asked separately from {@link #computeShaders()} even though the two arrive together in
     * every real driver, because they are two extensions and LDLib2 guards them separately:
     * {@code ShaderSSBO}'s constructor crashes the client when its own check fails, so ours has to
     * be the same question and not a proxy for it.
     */
    public static boolean shaderStorageBuffers() {
        if (computeOverride != null && !computeOverride) {
            return false;
        }
        decide();
        return shaderStorageBuffers;
    }

    /**
     * Whether geometry can be deformed by a compute pass and kept in a buffer — both of the above.
     *
     * <p>The one question the renderer asks. The two halves are separate above so that a driver
     * that has one and not the other is reported honestly in the log rather than silently rounded
     * to "no compute".
     */
    public static boolean canDeformOnGpu() {
        return computeShaders() && shaderStorageBuffers();
    }

    /** A line for the log and for Display Info: the context's own account of itself. */
    public static String description() {
        decide();
        return description;
    }

    /**
     * Makes {@link #computeShaders()} answer {@code false} (and with it every dependent question),
     * or restores the truth with {@code null}.
     *
     * <p><b>This exists so the fallback path is actually run.</b> A path taken only by clients this
     * machine does not have is a path that rots, and the way it rots is silently: it keeps
     * compiling. A scenario that forces this off and asserts the picture is still right is the only
     * thing standing between "works on my 4080" and "works".
     *
     * <p>⚠️ Only the compute answers are overridable. Pretending the driver has a capability it
     * lacks would crash rather than degrade, and nothing wants that.
     */
    public static void pretendComputeIsUnavailable(@Nullable Boolean pretend) {
        computeOverride = pretend == null ? null : !pretend;
    }

    /** Whether an override is in force — what a report says instead of quoting a fake capability. */
    public static boolean isOverridden() {
        return computeOverride != null;
    }

    /**
     * Reads the answers off the current context, at most once per context.
     *
     * <p>⚠️ {@link GL#getCapabilities()} is thread-local: LWJGL binds a capabilities object to the
     * thread that made the context current, and asking from another thread throws. Every caller of
     * this class is on the render thread, and the assert says so rather than leaving the next one to
     * find out from a stack trace three frames deep.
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
        // ⚠️ ASCII only. The log file is not written as UTF-8 on every platform, and this line's
        // whole job is to be found by a grep in a build log — the first version used an em dash and
        // came back as a replacement character.
        description = GL11.glGetString(GL11.GL_VERSION) + " on " + GL11.glGetString(GL11.GL_RENDERER);
        EntityStudio.LOGGER.info("[studio] GL context: {} | compute={} ssbo={}",
                description, computeShaders, shaderStorageBuffers);
        if (!computeShaders) {
            // Loud, because the usual cause is fixable and the symptom is not an error but a number:
            // the character still draws, it just costs what it cost before.
            EntityStudio.LOGGER.warn("[studio] no compute shaders on this context — deformation will "
                    + "run in the vertex shader. On Windows/Linux this usually means FML's early "
                    + "window was disabled, which drops the context from 4.6 to Minecraft's own 3.2 "
                    + "hints; on macOS 4.1 is the ceiling and this is permanent.");
        }
    }

    /**
     * Forgets the cached answers — for a test that changes what it wants to be true.
     *
     * <p>Not called in production: a context is made current once and lives as long as the window.
     */
    public static void forget() {
        decidedFor = null;
        computeOverride = null;
    }
}
