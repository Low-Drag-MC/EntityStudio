package com.lowdragmc.entitystudio.client.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.render.iris.GraphSurface;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledSurface;
import com.lowdragmc.kilagraph.rendertype.compiler.GlslType;
import com.lowdragmc.kilagraph.rendertype.compiler.MaterialUniformLayout;
import com.lowdragmc.kilagraph.rendertype.runtime.SurfaceValues;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** What a shader pack's program with a graph in it is given of a material: as our own programs are, by other names. */
class SurfaceMaterialValuesTest {

    private static final MaterialParam GLOW = param("Glow", MaterialParamType.COLOR, MaterialValue.color(1, 0, 0, 1));
    private static final MaterialParam COUNT = param("Count", MaterialParamType.INT, MaterialValue.integer(2));
    private static final MaterialParam ON = param("On", MaterialParamType.BOOL, MaterialValue.bool(false));
    private static final MaterialParam OURS = param("Ours", MaterialParamType.FLOAT, MaterialValue.scalar(1));

    private static MaterialParam param(String name, MaterialParamType type, MaterialValue value) {
        return new MaterialParam(name, type, value, 0f, 0f, null, "");
    }

    /** Reads Glow, Count and On, each under a name of its own, and not Ours. */
    private static GraphSurface surface() {
        MaterialUniformLayout layout = new MaterialUniformLayout();
        Map<String, MaterialUniformLayout.Field> fields = new LinkedHashMap<>();
        for (var field : List.of(
                new MaterialUniformLayout.Field("kg_Glow_1", GlslType.VEC4),
                new MaterialUniformLayout.Field("kg_Count", GlslType.INT),
                new MaterialUniformLayout.Field("kg_On", GlslType.BOOL))) {
            layout.addField(field.name(), field.type());
            fields.put(field.name().split("_")[1], field);
        }
        return new GraphSurface(new CompiledSurface(
                "",
                "",
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                layout,
                Map.of("kg_Glow_1", new float[] {1, 0, 0, 1}, "kg_Count", new float[] {2}, "kg_On", new float[] {0}),
                Map.of(),
                fields,
                Map.of(),
                RenderTypeGraph.Settings.defaults(),
                List.of(),
                List.of(),
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false));
    }

    private static SurfaceValues values(MaterialData material) {
        return new SurfaceMaterialValues(
                surface(), material, new MaterialParam[0], new ResolvedTexture[0], new MaterialParam[] {
                    GLOW, COUNT, ON, OURS
                });
    }

    @Test
    void whatTheMaterialSetsGoesUpInComponents() {
        SurfaceValues values = values(MaterialData.defaultMaterial("m")
                .withParam("Glow", MaterialValue.color(0.25f, 0.5f, 0.75f, 0.5f))
                .withParam("Count", MaterialValue.integer(7))
                .withParam("On", MaterialValue.bool(true)));
        assertArrayEquals(new float[] {0.25f, 0.5f, 0.75f, 0.5f}, values.value("kg_Glow_1"));
        assertArrayEquals(new float[] {7}, values.value("kg_Count"));
        assertArrayEquals(new float[] {1}, values.value("kg_On"));
    }

    @Test
    void whatItDoesNotSetIsTheGraphs() {
        SurfaceValues values = values(MaterialData.defaultMaterial("m"));
        assertArrayEquals(new float[] {1, 0, 0, 1}, values.value("kg_Glow_1"));
        assertArrayEquals(new float[] {2}, values.value("kg_Count"));
    }

    /** One kept from another shader: more or fewer components than the uniform has would go past its end. */
    @Test
    void aValueOfAnotherTypeIsTheParametersDefault() {
        SurfaceValues values = values(MaterialData.defaultMaterial("m")
                .withParam("Glow", MaterialValue.scalar(9))
                .withParam("Count", MaterialValue.color(9, 9, 9, 9)));
        assertArrayEquals(GLOW.defaultValue().floats(), values.value("kg_Glow_1"));
        assertArrayEquals(new float[] {2}, values.value("kg_Count"));
    }

    @Test
    void aParameterOnlyOurProgramReadsIsLeftOut() {
        MaterialData material = MaterialData.defaultMaterial("m").withParam("Ours", MaterialValue.scalar(9));
        assertEquals(9, material.param("Ours").asFloat());
        assertNull(values(material).value("Ours"));
        assertNull(values(material).value("kg_Ours"));
    }
}
