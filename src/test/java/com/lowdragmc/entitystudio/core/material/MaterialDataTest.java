package com.lowdragmc.entitystudio.core.material;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** A material is a shader plus what it overrides — and only what it overrides. */
class MaterialDataTest {

    @Test
    void aParameterReadsTheShaderDefaultUntilOverridden() {
        MaterialData plain = MaterialData.defaultMaterial("plain");
        assertEquals(BuiltinShaders.LIT, plain.shader());
        assertTrue(plain.baseColor().isEmpty());
        assertArrayEquals(new float[] {1f, 1f, 1f, 1f}, plain.tint(), 0f);
        assertFalse(plain.overrides(BuiltinShaders.TINT));

        MaterialData tinted = plain.withParam(BuiltinShaders.TINT, MaterialValue.color(1f, 0f, 0f, 1f));
        assertArrayEquals(new float[] {1f, 0f, 0f, 1f}, tinted.tint(), 0f);
        assertTrue(tinted.overrides(BuiltinShaders.TINT));
        assertArrayEquals(new float[] {1f, 1f, 1f, 1f}, plain.tint(), 0f, "the original is untouched");
    }

    /** Setting a parameter back to the shader's value removes the override rather than recording agreement. */
    @Test
    void anOverrideEqualToTheShaderDefaultIsNotStored() {
        MaterialData material = MaterialData.defaultMaterial("m")
                .withParam(BuiltinShaders.TINT, MaterialValue.color(0f, 1f, 0f, 1f))
                .withParam(BuiltinShaders.TINT, MaterialValue.color(1f, 1f, 1f, 1f));
        assertFalse(material.overrides(BuiltinShaders.TINT));
        assertEquals(MaterialData.defaultMaterial("m"), material);
        assertEquals(MaterialData.defaultMaterial("m"), material.withParam(BuiltinShaders.BASE_COLOR, null));
    }

    @Test
    void theRenderStateIsTheShaderDefaultUnderTheOverrides() {
        MaterialData material = MaterialData.defaultMaterial("m");
        assertEquals(BlendMode.CUTOUT, material.blend());
        assertFalse(material.twoSided());
        assertEquals(0.5f, material.cutoff(), 0f);
        assertTrue(material.state().isEmpty());

        assertFalse(material.backThenFront());

        MaterialData changed = material.withBlend(BlendMode.TRANSLUCENT)
                .withTwoSided(true)
                .withCutoff(0.3f)
                .withBackThenFront(true);
        assertEquals(BlendMode.TRANSLUCENT, changed.blend());
        assertTrue(changed.twoSided());
        assertEquals(0.3f, changed.cutoff(), 0f);
        assertTrue(changed.backThenFront());

        MaterialData agreed = changed.withBlend(BlendMode.CUTOUT)
                .withTwoSided(false)
                .withCutoff(0.5f)
                .withBackThenFront(false);
        assertTrue(agreed.state().isEmpty(), "back at the shader's values, nothing is overridden");
    }

    /** Re-parenting keeps the overrides, as Unreal does: they go inert, and come back with the shader that reads them. */
    @Test
    void switchingShadersKeepsOverridesInert() {
        MaterialData lit =
                MaterialData.defaultMaterial("m").withParam(BuiltinShaders.EMISSION, MaterialValue.texture("glow"));
        MaterialData unlit = lit.withShader(BuiltinShaders.UNLIT_ID);
        assertEquals(BuiltinShaders.UNLIT, unlit.shader());
        assertFalse(unlit.shader().declares(BuiltinShaders.EMISSION));
        assertTrue(unlit.overrides(BuiltinShaders.EMISSION), "still recorded");
        assertEquals("glow", unlit.withShader(BuiltinShaders.LIT_ID).emission().ref(), "and back");
    }

    @Test
    void anUnknownShaderResolvesToLitButIsRemembered() {
        MaterialData material = MaterialData.defaultMaterial("m").withShader("mymod:hologram");
        assertEquals("mymod:hologram", material.shaderRef());
        assertEquals(BuiltinShaders.LIT, material.shader(), "draws as an entity rather than not at all");
    }

    @Test
    void aTypeMismatchAgainstTheShaderIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> MaterialData.defaultMaterial("m")
                .withParam(BuiltinShaders.TINT, MaterialValue.texture("not a colour")));
        assertThrows(IllegalArgumentException.class, () -> MaterialData.defaultMaterial("m")
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.scalar(1f)));
    }

    @Test
    void thePlayerMaterialBindsTheWearersSkin() {
        MaterialData player = MaterialData.player();
        assertEquals(MaterialData.PLAYER, player.name());
        assertTrue(player.usesPlayerSkin());
        assertTrue(player.baseColor().isSource());
        assertEquals(BlendMode.CUTOUT, player.blend(), "the skin's transparent layer is cut, not blended");
        assertFalse(player.twoSided());
    }

    @Test
    void sameLookIgnoresTheNameAndNothingElse() {
        MaterialData a =
                MaterialData.defaultMaterial("a").withParam(BuiltinShaders.TINT, MaterialValue.color(0f, 0f, 1f, 1f));
        MaterialData b = a.withName("b");
        assertNotEquals(a, b);
        assertTrue(a.sameLook(b));
        assertFalse(a.sameLook(b.withBlend(BlendMode.ADDITIVE)));
        assertFalse(a.sameLook(b.withParam(BuiltinShaders.TINT, MaterialValue.color(0f, 1f, 1f, 1f))));
        assertFalse(a.sameLook(null));
    }

    @Test
    void valuesCompareByContent() {
        assertEquals(MaterialValue.color(1f, 0.5f, 0f, 1f), MaterialValue.color(new float[] {1f, 0.5f, 0f, 1f}));
        assertNotEquals(MaterialValue.texture("a"), MaterialValue.texture("b"));
        assertEquals(MaterialValue.texture(""), MaterialValue.texture(TextureBinding.NONE));
        assertThrows(
                IllegalArgumentException.class, () -> MaterialValue.numeric(MaterialParamType.VEC3, new float[] {1f}));
        assertThrows(
                IllegalArgumentException.class, () -> MaterialValue.numeric(MaterialParamType.TEXTURE, new float[0]));
        assertNull(Shaders.byId("nope"));
    }

    @Test
    void litShaderDeclaresLabPbrNormalAndSpecularMaps() {
        assertTrue(BuiltinShaders.LIT.declares(BuiltinShaders.NORMAL));
        assertTrue(BuiltinShaders.LIT.declares(BuiltinShaders.SPECULAR));

        MaterialData plain = MaterialData.defaultMaterial("pbr");
        assertTrue(plain.texture(BuiltinShaders.NORMAL).isEmpty());
        assertTrue(plain.texture(BuiltinShaders.SPECULAR).isEmpty());

        MaterialData withPbr = plain.withParam(BuiltinShaders.NORMAL, MaterialValue.texture("tex_n"))
                .withParam(BuiltinShaders.SPECULAR, MaterialValue.texture("tex_s"));
        assertEquals("tex_n", withPbr.texture(BuiltinShaders.NORMAL).ref());
        assertEquals("tex_s", withPbr.texture(BuiltinShaders.SPECULAR).ref());
        assertFalse(plain.sameLook(withPbr));

        // Inert when switched to unlit, restored when switched back to lit
        MaterialData unlit = withPbr.withShader(BuiltinShaders.UNLIT_ID);
        assertFalse(unlit.shader().declares(BuiltinShaders.NORMAL));
        assertEquals(
                "tex_n",
                unlit.withShader(BuiltinShaders.LIT_ID)
                        .texture(BuiltinShaders.NORMAL)
                        .ref());
        assertEquals(
                "tex_s",
                unlit.withShader(BuiltinShaders.LIT_ID)
                        .texture(BuiltinShaders.SPECULAR)
                        .ref());
    }
}
