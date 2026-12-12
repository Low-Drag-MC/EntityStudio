package com.lowdragmc.entitystudio.client.material;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.RenderState;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * A plain shader's GLSL reading the drawn object's custom primitive data (design doc 77 §9.10): its declarations of the
 * parameters read become the import that defines them as reads, line for line, and nothing else in it changes.
 */
class CustomDataGlslTest {

    private static final String IMPORT = "#moj_import <" + CustomDataGlsl.INCLUDE + ">";

    @Test
    void aReadWithinOneTexelIsOneFetch() {
        assertEquals("es_customData(r, 1).xyzw", CustomDataGlsl.read("r", 4, "vec4", 4, 8));
        assertEquals("es_customData(r, 1).y", CustomDataGlsl.read("r", 5, "float", 1, 8));
        assertEquals("es_customData(r, 0).yzw", CustomDataGlsl.read("r", 1, "vec3", 3, 4));
    }

    @Test
    void aReadAcrossTexelsTakesEachFloat() {
        assertEquals("vec2(es_customData(r, 0).w, es_customData(r, 1).x)", CustomDataGlsl.read("r", 3, "vec2", 2, 8));
    }

    /** Past what the program declares reads 0, as Unreal reads a float past the last. */
    @Test
    void floatsPastTheLastReadZero() {
        assertEquals("vec3(0.0)", CustomDataGlsl.read("r", 8, "vec3", 3, 8));
        assertEquals(
                "vec4(es_customData(r, 8).z, es_customData(r, 8).w, 0.0, 0.0)",
                CustomDataGlsl.read("r", 34, "vec4", 4, MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS));
    }

    @Test
    void onlyTheParametersReadAreReplacedLineForLine() {
        String source = String.join(
                "\n",
                "#version 150",
                "uniform sampler2D BaseColor;",
                "uniform vec4 Glow; // the object's",
                "    uniform highp float Mask ;",
                "uniform vec4 Tint;",
                "uniform vec4 Other, Glow2;",
                "void main() { fragColor = Glow * Mask; }",
                "");
        Set<String> replaced = new HashSet<>();
        String made = CustomDataGlsl.declarationsReplaced(source, Set.of("Glow", "Mask", "Glow2", "Absent"), replaced);
        assertEquals(
                String.join(
                        "\n",
                        "#version 150",
                        "uniform sampler2D BaseColor;",
                        IMPORT,
                        IMPORT,
                        "uniform vec4 Tint;",
                        "uniform vec4 Other, Glow2;",
                        "void main() { fragColor = Glow * Mask; }",
                        ""),
                made);
        // one declaring two is not replaced: the build says so of Glow2 rather than lose Other
        assertEquals(Set.of("Glow", "Mask"), replaced);
    }

    /** Not a declaration of one alone: code after it on the line would be lost behind the import. */
    @Test
    void aDeclarationWithCodeAfterItIsLeft() {
        Set<String> replaced = new HashSet<>();
        String source = "uniform vec4 Glow; vec4 kept;\n";
        assertEquals(source, CustomDataGlsl.declarationsReplaced(source, Set.of("Glow"), replaced));
        assertTrue(replaced.isEmpty());
    }

    @Test
    void windowsLineEndsAreKept() {
        Set<String> replaced = new HashSet<>();
        String made = CustomDataGlsl.declarationsReplaced(
                "#version 150\r\nuniform vec4 Glow;\r\nvoid main() {}\r\n", Set.of("Glow"), replaced);
        assertEquals("#version 150\r\n" + IMPORT + "\r\nvoid main() {}\r\n", made);
        assertEquals(Set.of("Glow"), replaced);
    }

    @Test
    void theVertexStageIsToldTheCountAfterItsVersion() {
        assertEquals(
                "#version 150\n#define ES_CUSTOM_DATA_TEXELS 2\n\n#define ES_RIGID\n",
                CustomDataGlsl.vertexStage("#version 150\n\n#define ES_RIGID\n", 2));
        assertEquals(
                "#version 430\r\n#define ES_CUSTOM_DATA_TEXELS 9\n#define ES_DEFORMED\r\n",
                CustomDataGlsl.vertexStage("#version 430\r\n#define ES_DEFORMED\r\n", 9));
    }

    @Test
    void theIncludeDefinesEachParameterAsItsRead() {
        List<MaterialParam> params = List.of(
                MaterialParam.color("Glow", 0f, 0f, 0f, 1f).withCustomPrimitiveData(4),
                MaterialParam.scalar("Mask", 0f, 0f, 1f).withCustomPrimitiveData(3));
        assertEquals(
                String.join(
                        "\n",
                        "#define ES_CUSTOM_DATA_TEXELS 2",
                        "#define ES_CUSTOM_DATA_FRAGMENT",
                        "#define ES_RIGID_INSTANCED",
                        "#moj_import <es:es_custom_data.glsl>",
                        "flat in int es_customDataRow;",
                        "#define Glow (es_customData(es_customDataRow, 1).xyzw)",
                        "#define Mask (es_customData(es_customDataRow, 0).w)",
                        ""),
                CustomDataGlsl.fragmentInclude(2, "ES_RIGID_INSTANCED", params));
    }

    /** What the Java side says: a plain shader's description counts the texels as a graph's does. */
    @Test
    void aParameterSaidToReadTheDataIsCountedInTheShader() {
        MaterialParam glow = MaterialParam.color("Glow", 0f, 0f, 0f, 1f).withCustomPrimitiveData(5);
        assertTrue(glow.usesCustomPrimitiveData());
        assertEquals(5, glow.primitiveDataIndex());
        assertFalse(glow.withCustomPrimitiveData(-1).usesCustomPrimitiveData());
        ShaderDescription shader = new ShaderDescription(
                "es_test:plain_glow", List.of(glow), new RenderState(BlendMode.CUTOUT, false, 0.5f));
        // floats 5 to 8: three texels
        assertEquals(3, shader.customPrimitiveDataTexels());
        assertThrows(IllegalArgumentException.class, () -> MaterialParam.texture("Mask")
                .withCustomPrimitiveData(0));
        assertThrows(
                IllegalArgumentException.class,
                () -> glow.withCustomPrimitiveData(MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS));
    }

    /** Said to be the object's, the tint is that, like any other: not the draw's tint, its flag not dropped. */
    @Test
    void aTintReadFromTheDataIsTheObjectsNotTheDraws() {
        ShaderDescription shader = new ShaderDescription(
                "es_test:plain_tint",
                List.of(MaterialParam.color("Tint", 1f, 1f, 1f, 1f).withCustomPrimitiveData(0)),
                new RenderState(BlendMode.CUTOUT, false, 0.5f));
        assertNull(shader.tintParam());
        assertEquals(1, shader.customPrimitiveDataTexels());
    }
}
