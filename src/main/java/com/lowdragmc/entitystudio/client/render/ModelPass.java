package com.lowdragmc.entitystudio.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * One render type's meshes kept on the GPU, each drawn under a model matrix of its own: the type's state and shader set up
 * once, then a matrix, a colour and a draw a mesh — for outlines drawn in hundreds of places a frame, where writing their
 * vertices again each frame was most of the frame.
 *
 * <p>⚠️ Drawn at once, not batched: what the buffer source holds must be drawn first ({@code endBatch}), or it lands on top.
 */
public final class ModelPass {

    private final RenderType type;
    private final ShaderInstance shader;
    private final Matrix4f view, modelView = new Matrix4f();

    private ModelPass(RenderType type, ShaderInstance shader) {
        this.type = type;
        this.shader = shader;
        view = new Matrix4f(RenderSystem.getModelViewMatrix());
        shader.setDefaultUniforms(
                type.mode(),
                view,
                RenderSystem.getProjectionMatrix(),
                Minecraft.getInstance().getWindow());
        shader.apply();
    }

    /** The pass, or null where the type's shader is missing. */
    @Nullable
    public static ModelPass begin(RenderType type) {
        type.setupRenderState();
        ShaderInstance shader = RenderSystem.getShader();
        if (shader == null || shader.MODEL_VIEW_MATRIX == null) {
            type.clearRenderState();
            return null;
        }
        return new ModelPass(type, shader);
    }

    /** @param argb what the mesh's own colours are multiplied by */
    public void draw(VertexBuffer mesh, Matrix4fc model, int argb) {
        modelView.set(view).mul(model);
        shader.MODEL_VIEW_MATRIX.set(modelView);
        shader.MODEL_VIEW_MATRIX.upload();
        if (shader.COLOR_MODULATOR != null) {
            shader.COLOR_MODULATOR.set(
                    (argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f, (argb >>> 24) / 255f);
            shader.COLOR_MODULATOR.upload();
        }
        mesh.bind();
        mesh.draw();
    }

    public void end() {
        VertexBuffer.unbind();
        shader.clear();
        type.clearRenderState();
    }

    /** A mesh of the type's format and mode, written by {@code write}; null when it wrote nothing. */
    @Nullable
    public static VertexBuffer upload(RenderType type, Consumer<VertexConsumer> write) {
        return upload(type.mode(), type.format(), write);
    }

    @Nullable
    public static VertexBuffer upload(VertexFormat.Mode mode, VertexFormat format, Consumer<VertexConsumer> write) {
        try (ByteBufferBuilder bytes = new ByteBufferBuilder(1 << 12)) {
            BufferBuilder builder = new BufferBuilder(bytes, mode, format);
            write.accept(builder);
            MeshData data = builder.build();
            if (data == null) {
                return null;
            }
            VertexBuffer mesh = new VertexBuffer(VertexBuffer.Usage.STATIC);
            mesh.bind();
            mesh.upload(data);
            VertexBuffer.unbind();
            return mesh;
        }
    }

    /**
     * Draws gathered while the buffer source is being written — a mesh, a matrix, a colour each — and made together after
     * it is drawn: a drawer that walks the world writing lines cannot also draw meshes in the middle of it.
     */
    public static final class Queue {
        private VertexBuffer[] meshes = new VertexBuffer[64];
        private Matrix4f[] models = new Matrix4f[64];
        private int[] colours = new int[64];
        private int count;

        public void add(VertexBuffer mesh, Matrix4fc model, int argb) {
            if (count == meshes.length) {
                meshes = java.util.Arrays.copyOf(meshes, count * 2);
                models = java.util.Arrays.copyOf(models, count * 2);
                colours = java.util.Arrays.copyOf(colours, count * 2);
            }
            if (models[count] == null) {
                models[count] = new Matrix4f();
            }
            meshes[count] = mesh;
            models[count].set(model);
            colours[count++] = argb;
        }

        public boolean isEmpty() {
            return count == 0;
        }

        /** Everything gathered, in {@code type}'s state; emptied either way. */
        public void flush(RenderType type) {
            if (count > 0) {
                ModelPass pass = begin(type);
                if (pass != null) {
                    for (int i = 0; i < count; i++) {
                        pass.draw(meshes[i], models[i], colours[i]);
                    }
                    pass.end();
                }
            }
            clear();
        }

        public void clear() {
            java.util.Arrays.fill(meshes, 0, count, null);
            count = 0;
        }
    }
}
