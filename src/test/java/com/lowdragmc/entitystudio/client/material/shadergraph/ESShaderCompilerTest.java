package com.lowdragmc.entitystudio.client.material.shadergraph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.format.VertexFormatPresets;
import org.junit.jupiter.api.Test;

class ESShaderCompilerTest {

    private static final String MINIMAL_MANIFEST =
            "{\"vertex\":\"kg:test\",\"fragment\":\"kg:test\",\"samplers\":[],\"uniforms\":[]}";

    @Test
    void augmentManifestAddsEsVertexUniformsAndDeformedPoolBase() {
        String rigid = ESShaderGraphRuntime.augmentManifest(MINIMAL_MANIFEST, false, "void main(){}");
        assertTrue(rigid.contains("\"ModelMat\""));
        assertTrue(rigid.contains("\"VertexColor\""));
        assertTrue(rigid.contains("\"LightCoord\""));
        assertTrue(rigid.contains("\"OverlayCoord\""));
        assertFalse(rigid.contains("\"PoolBase\""));
        assertFalse(rigid.contains("\"InstanceStride\""));
        assertFalse(rigid.contains(ESShaderCompiler.SCENE_COLOR));
        assertFalse(rigid.contains(ESShaderCompiler.SCENE_DEPTH));

        String deformed = ESShaderGraphRuntime.augmentManifest(
                MINIMAL_MANIFEST, true, "uniform sampler2D ES_SceneColor; uniform sampler2D ES_SceneDepth;");
        assertTrue(deformed.contains("\"PoolBase\""));
        assertTrue(deformed.contains(ESShaderCompiler.SCENE_COLOR));
        assertTrue(deformed.contains(ESShaderCompiler.SCENE_DEPTH));
    }

    @Test
    void augmentManifestForInstancedDeclaresInstanceStrideOnly() {
        String instanced = ESShaderGraphRuntime.augmentManifest(MINIMAL_MANIFEST, false, true, "void main(){}");
        assertTrue(instanced.contains("\"InstanceStride\""));
        assertFalse(instanced.contains("\"ModelMat\""));
        assertFalse(instanced.contains("\"LightCoord\""));
        assertFalse(instanced.contains("\"PoolBase\""));
    }

    @Test
    void renderStateMappingsMatchGraphSettings() {
        var opaque = new RenderTypeGraph.Settings(
                VertexFormatPresets.ENTITY,
                RenderTypeGraph.Settings.VertexFormatMode.TRIANGLES,
                RenderTypeGraph.Settings.BlendMode.OPAQUE,
                RenderTypeGraph.Settings.DepthTest.LEQUAL,
                true,
                true,
                RenderTypeGraph.Settings.OutputTarget.MAIN,
                false,
                false);
        var additive = new RenderTypeGraph.Settings(
                VertexFormatPresets.ENTITY,
                RenderTypeGraph.Settings.VertexFormatMode.TRIANGLES,
                RenderTypeGraph.Settings.BlendMode.ADDITIVE,
                RenderTypeGraph.Settings.DepthTest.ALWAYS,
                false,
                false,
                RenderTypeGraph.Settings.OutputTarget.MAIN,
                false,
                false);
        assertEquals(BlendMode.OPAQUE, ShaderGraphPasses.defaultBlend(opaque));
        assertEquals(ShaderDescription.DepthTest.LEQUAL, ShaderGraphPasses.defaultDepthTest(opaque));
        assertEquals(BlendMode.ADDITIVE, ShaderGraphPasses.defaultBlend(additive));
        assertEquals(ShaderDescription.DepthTest.ALWAYS, ShaderGraphPasses.defaultDepthTest(additive));
    }
}
