package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceProgram;
import java.nio.FloatBuffer;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL20;
import org.lwjgl.system.MemoryStack;

/**
 * What {@code es_pack_vertex.glsl} and {@code es_pack_fragment.glsl} read of a draw in one of a pack's programs with a
 * graph's surface in it, beside the material's values. Kept with the program, which looks the uniforms up once. Set
 * after {@code PackSurfaceProgram.bind}, which makes the program the current one. Render thread.
 */
final class GraphSurfaceUniforms {

    /** What the shaders size {@code es_CustomData} for. */
    static final int CUSTOM_TEXELS = MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS / 4;

    private final int modelMat;
    private final int customData;
    private final int stride;
    private final int alphaCutoff;
    private final int blends;
    private final int backFaces;

    private GraphSurfaceUniforms(PackSurfaceProgram program) {
        modelMat = program.uniformLocation("es_ModelMat");
        customData = program.uniformLocation("es_CustomData");
        stride = program.uniformLocation("es_SubjectStride");
        alphaCutoff = program.uniformLocation("es_AlphaCutoff");
        blends = program.uniformLocation("es_Blends");
        backFaces = program.uniformLocation("es_BackFaces");
    }

    static GraphSurfaceUniforms of(PackSurfaceProgram program) {
        return program.hostState(GraphSurfaceUniforms::new);
    }

    void material(DrawMaterial material) {
        GL20.glUniform1f(alphaCutoff, material.cutoff());
        GL20.glUniform1i(blends, material.baseBlends() ? 1 : 0);
        GL20.glUniform1i(backFaces, 0);
    }

    /**
     * One object, drawn alone.
     *
     * @param objectToCamera where it stands, camera-relative, with no view of the pass's in it
     * @param data           its custom primitive data, 0 past its end, or null for none
     */
    void alone(Matrix4f objectToCamera, @Nullable float[] data) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            if (modelMat >= 0) {
                GL20.glUniformMatrix4fv(modelMat, false, objectToCamera.get(stack.mallocFloat(16)));
            }
            if (customData >= 0) {
                FloatBuffer texels = stack.callocFloat(CUSTOM_TEXELS * 4);
                if (data != null) {
                    texels.put(0, data, 0, Math.min(data.length, CUSTOM_TEXELS * 4));
                }
                GL20.glUniform4fv(customData, texels);
            }
        }
    }

    /** Many, each reading its own row of {@code texels} texels. */
    void batched(int texels) {
        GL20.glUniform1i(stride, texels);
    }

    /** Whether the back faces are being drawn, as if they were front ones ({@link PackBackFaces}). */
    void backFaces(boolean on) {
        GL20.glUniform1i(backFaces, on ? 1 : 0);
    }
}
