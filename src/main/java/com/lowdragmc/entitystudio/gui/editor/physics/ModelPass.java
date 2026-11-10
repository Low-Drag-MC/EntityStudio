package com.lowdragmc.entitystudio.gui.editor.physics;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.function.Consumer;

/**
 * One render type's meshes kept on the GPU, each drawn under a model matrix of its own: the type's state and shader set up
 * once, then a matrix, a colour and a draw a mesh — what an editor drawing the same shapes in hundreds of places a frame
 * needs, where writing their vertices again each frame was most of the frame.
 */
final class ModelPass {

    private final RenderType type;
    private final ShaderInstance shader;
    private final Matrix4f view, modelView = new Matrix4f();

    private ModelPass(RenderType type, ShaderInstance shader) {
        this.type = type;
        this.shader = shader;
        view = new Matrix4f(RenderSystem.getModelViewMatrix());
        shader.setDefaultUniforms(type.mode(), view, RenderSystem.getProjectionMatrix(), Minecraft.getInstance().getWindow());
        shader.apply();
    }

    /** The pass, or null where the type's shader is missing. */
    @Nullable
    static ModelPass begin(RenderType type) {
        type.setupRenderState();
        ShaderInstance shader = RenderSystem.getShader();
        if (shader == null || shader.MODEL_VIEW_MATRIX == null) {
            type.clearRenderState();
            return null;
        }
        return new ModelPass(type, shader);
    }

    /** @param argb what the mesh's own colours are multiplied by */
    void draw(VertexBuffer mesh, Matrix4f model, int argb) {
        modelView.set(view).mul(model);
        shader.MODEL_VIEW_MATRIX.set(modelView);
        shader.MODEL_VIEW_MATRIX.upload();
        if (shader.COLOR_MODULATOR != null) {
            shader.COLOR_MODULATOR.set((argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f,
                    (argb >>> 24) / 255f);
            shader.COLOR_MODULATOR.upload();
        }
        mesh.bind();
        mesh.draw();
    }

    void end() {
        VertexBuffer.unbind();
        shader.clear();
        type.clearRenderState();
    }

    /** A mesh of the type's format and mode, written by {@code write}; null when it wrote nothing. */
    @Nullable
    static VertexBuffer upload(RenderType type, Consumer<VertexConsumer> write) {
        return upload(type.mode(), type.format(), write);
    }

    @Nullable
    static VertexBuffer upload(VertexFormat.Mode mode, VertexFormat format, Consumer<VertexConsumer> write) {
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
}
