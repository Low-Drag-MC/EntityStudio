package com.lowdragmc.entitystudio.client.render.deform;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.light.LevelLightVolume;
import com.lowdragmc.lowdraglib2.client.shader.management.Shader;
import com.lowdragmc.lowdraglib2.client.shader.management.ShaderProgram;
import com.mojang.blaze3d.systems.RenderSystem;
import java.io.BufferedReader;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3fc;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL43;
import org.lwjgl.system.MemoryStack;

/**
 * One compute program, and the two calls nobody else has.
 *
 * <p>LDLib2 supplies almost all of this: {@code Shader} knows a {@code COMPUTE} stage, {@code ShaderProgram} links and
 * binds one, and {@code ShaderSSBO} does storage buffers including read-back. What neither it nor Minecraft nor
 * NeoForge has is {@code glDispatchCompute} and {@code glMemoryBarrier}. So this is thin on purpose: two LWJGL calls
 * and a uniform cache over somebody else's tested code.
 *
 * <p>Loading is allowed to fail and the caller is expected to cope. A context without the compute extensions has no
 * compute stage, and macOS is capped at 4.1 for ever, so that is not a transitional state. {@link #load} returns null
 * there rather than throwing, and every caller has a path that does not need it. Unreal builds the same expectation
 * into its deformer API, where enqueuing work carries a fallback delegate.
 */
public final class ComputeProgram implements AutoCloseable {

    /** Threads per group, matching {@code layout(local_size_x = 64)} in every one of our kernels. */
    public static final int GROUP_SIZE = 64;

    private final ResourceLocation source;
    private final ShaderProgram program;
    private final Map<String, Integer> uniforms = new HashMap<>();
    private boolean closed;

    private ComputeProgram(ResourceLocation source, ShaderProgram program) {
        this.source = source;
        this.program = program;
    }

    /**
     * Compiles and links the GLSL at {@code source}, or returns null when this context cannot run a
     * compute stage.
     *
     * <p>The location is used verbatim against the resource manager: no {@code shaders/} prefix and no extension are
     * added, whatever the shader type's own extension says. So the argument is the whole path:
     * {@code es:shaders/es_skin.comp}.
     */
    @Nullable
    public static ComputeProgram load(ResourceLocation source) {
        RenderSystem.assertOnRenderThread();
        if (!GlCaps.canDeformOnGpu()) {
            return null;
        }
        Shader shader = null;
        try {
            shader = Shader.loadShader(Shader.ShaderType.COMPUTE, withIncludes(source, new HashSet<>()));
            ShaderProgram program = new ShaderProgram();
            program.attach(shader);
            program.linkProgram();
            // Asking GL rather than trusting the absence of an exception: a driver hands back a
            // program whose link it refused, and every dispatch with it then fails silently with
            // GL_INVALID_OPERATION, which for a deformation is a character frozen in its bind pose.
            // ShaderInstance caught us the same way once.
            if (GL20.glGetProgrami(program.programId, GL20.GL_LINK_STATUS) != GL20.GL_TRUE) {
                EntityStudio.LOGGER.warn(
                        "[studio] compute shader '{}' did not link: {}",
                        source,
                        GL20.glGetProgramInfoLog(program.programId));
                program.delete();
                return null;
            }
            LevelLightVolume.pointSamplers(program.programId);
            EntityStudio.LOGGER.info("[studio] compute shader '{}' ready", source);
            return new ComputeProgram(source, program);
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("[studio] compute shader '{}' unavailable", source, e);
            return null;
        } finally {
            // The caller owns the shader object: LDLib2's ShaderProgram.delete() deletes only the
            // program, so nothing else would call glDeleteShader. Linking is its whole job, so it
            // goes on both paths.
            if (shader != null) {
                shader.deleteShader();
            }
        }
    }

    /**
     * The GLSL at {@code source} with each {@code #moj_import <namespace:path>} line replaced by that include, as vanilla
     * includes one into a shader of its own ({@code namespace:shaders/include/path}): a kernel shares a function with our
     * vertex stage rather than keeping a copy of it (the light lookup, doc 82). An include already in is not taken
     * again.
     */
    private static String withIncludes(ResourceLocation source, Set<ResourceLocation> included) throws IOException {
        var resource = Minecraft.getInstance().getResourceManager().getResource(source);
        if (resource.isEmpty()) {
            throw new IOException("found no resource with ID " + source);
        }
        StringBuilder text = new StringBuilder();
        try (BufferedReader reader = resource.get().openAsReader()) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.startsWith("#moj_import <") && trimmed.endsWith(">")) {
                    ResourceLocation include = ResourceLocation.parse(trimmed.substring(13, trimmed.length() - 1));
                    ResourceLocation path = include.withPrefix("shaders/include/");
                    if (included.add(path)) {
                        text.append(withIncludes(path, included));
                    }
                    continue;
                }
                text.append(line).append('\n');
            }
        }
        return text.toString();
    }

    /** The GL name of the program, for what binds to it by hand. */
    public int programId() {
        return program.programId;
    }

    /** Makes this the current program. Uniforms and buffer bindings apply to whatever is current. */
    public void use() {
        program.use();
    }

    public void release() {
        program.release();
    }

    /** Sets an int uniform, caching its location (a skinning dispatch sets three). */
    public void setInt(String name, int value) {
        int location = uniforms.computeIfAbsent(name, key -> GL20.glGetUniformLocation(program.programId, key));
        if (location >= 0) {
            GL20.glUniform1i(location, value);
        }
    }

    public void setFloat(String name, float value) {
        int location = uniforms.computeIfAbsent(name, key -> GL20.glGetUniformLocation(program.programId, key));
        if (location >= 0) {
            GL20.glUniform1f(location, value);
        }
    }

    public void setFloats(String name, float x, float y, float z) {
        int location = uniforms.computeIfAbsent(name, key -> GL20.glGetUniformLocation(program.programId, key));
        if (location >= 0) {
            GL20.glUniform3f(location, x, y, z);
        }
    }

    public void setInts(String name, int x, int y) {
        int location = uniforms.computeIfAbsent(name, key -> GL20.glGetUniformLocation(program.programId, key));
        if (location >= 0) {
            GL20.glUniform2i(location, x, y);
        }
    }

    public void setMatrix(String name, Matrix4fc value) {
        int location = uniforms.computeIfAbsent(name, key -> GL20.glGetUniformLocation(program.programId, key));
        if (location >= 0) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                GL20.glUniformMatrix4fv(location, false, value.get(stack.mallocFloat(16)));
            }
        }
    }

    public void setMatrix(String name, Matrix3fc value) {
        int location = uniforms.computeIfAbsent(name, key -> GL20.glGetUniformLocation(program.programId, key));
        if (location >= 0) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                GL20.glUniformMatrix3fv(location, false, value.get(stack.mallocFloat(9)));
            }
        }
    }

    /**
     * Runs the kernel over {@code items}, rounded up to whole groups.
     *
     * <p>The kernel has to check its own index against the real count: the last group runs up to 63 invocations past
     * the end, and a kernel that wrote anyway would walk off the output buffer. Every one of ours opens with that
     * check.
     */
    public void dispatch(int items) {
        dispatch(items, 1);
    }

    /**
     * Runs the kernel over {@code items} in x and {@code rows} in y.
     *
     * <p>The second dimension is how one dispatch covers many subjects of one mesh: x is the vertex and y the subject.
     * A dimension rather than a flat id the kernel divides, because an integer divide per invocation is tens of cycles
     * times millions of invocations and the dimension costs nothing. The guaranteed minimum for y is 65535 groups,
     * orders of magnitude above any crowd this renderer would draw.
     */
    public void dispatch(int items, int rows) {
        if (items <= 0 || rows <= 0) {
            return;
        }
        GL43.glDispatchCompute((items + GROUP_SIZE - 1) / GROUP_SIZE, rows, 1);
    }

    /**
     * Waits for every dispatch since the last barrier to become visible to vertex attribute reads and further buffer
     * reads.
     *
     * <p>The call that makes the scheme correct, and whose absence looks like nothing: without it a draw may read the
     * buffer while the compute pass is still writing it, which on a fast GPU with a small mesh usually gives the right
     * picture anyway. The failure is a character that flickers on somebody else's machine.
     *
     * <p>Once per frame for all of them, not once per dispatch: a barrier is a pipeline-wide ordering constraint, and
     * one per entity would serialise work that has no reason to be. Unreal goes further and brackets its whole batch
     * in UAV-overlap markers for the same reason.
     */
    public static void barrierBeforeDrawing() {
        GL43.glMemoryBarrier(GL43.GL_VERTEX_ATTRIB_ARRAY_BARRIER_BIT
                | GL43.GL_SHADER_STORAGE_BARRIER_BIT
                | GL43.GL_ELEMENT_ARRAY_BARRIER_BIT);
    }

    /**
     * Between two stages writing the same buffer in turn: the later dispatch reads what the earlier wrote. Not covered by
     * {@link #barrierBeforeDrawing()}, which orders the draws after both; and like it, invisible when missing on a fast
     * GPU with a small mesh.
     */
    public static void barrierBetweenStages() {
        GL43.glMemoryBarrier(GL43.GL_SHADER_STORAGE_BARRIER_BIT);
    }

    /** What it was loaded from — for a log line and for a failure message. */
    public ResourceLocation source() {
        return source;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        program.delete();
        uniforms.clear();
    }
}
