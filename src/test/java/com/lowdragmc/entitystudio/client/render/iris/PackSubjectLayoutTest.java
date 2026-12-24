package com.lowdragmc.entitystudio.client.render.iris;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.material.MaterialParam;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** The drawn object as Java lays it out for a shader pack's program, against the GLSL that reads it, which counts by hand. */
class PackSubjectLayoutTest {

    private static String include(String name) throws IOException {
        try (var in = PackSubjectLayoutTest.class.getResourceAsStream("/assets/es/shaders/include/" + name)) {
            assertNotNull(in, name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void theShaderHasRoomForAllCustomPrimitiveData() throws IOException {
        assertEquals(MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS, GraphSurfaceUniforms.CUSTOM_TEXELS * 4);
        assertTrue(include("es_pack_subject.glsl")
                .contains("uniform vec4 es_CustomData[" + GraphSurfaceUniforms.CUSTOM_TEXELS + "];"));
    }

    @Test
    void theShaderFindsItAfterTheTransform() throws IOException {
        assertTrue(include("es_pack_vertex.glsl")
                .contains("es_Subject * es_SubjectStride + " + IrisSubjectRows.TRANSFORM_TEXELS + " :"));
    }
}
