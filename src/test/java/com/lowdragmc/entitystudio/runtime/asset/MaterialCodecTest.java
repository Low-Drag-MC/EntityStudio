package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/** The material codec: the typed envelope, and what an old file reads as. */
class MaterialCodecTest {

    private static MaterialData roundTrip(MaterialData material) {
        return assertInstanceOf(MaterialData.class, MaterialCodec.read(MaterialCodec.write(material)));
    }

    /** An untextured, tinted, opaque, double-sided material — what a glTF import writes for one. */
    @Test
    void anUntexturedTintedOpaqueMaterialRoundTrips() {
        MaterialData material = MaterialData.defaultMaterial("M_Main")
                .withParam(BuiltinShaders.TINT, MaterialValue.color(0.8f, 0.4f, 0.04f, 1f))
                .withBlend(BlendMode.OPAQUE)
                .withTwoSided(true);
        MaterialData back = roundTrip(material);
        assertEquals(material, back);
        assertArrayEquals(new float[] {0.8f, 0.4f, 0.04f, 1f}, back.tint(), 0f);
        assertEquals(BlendMode.OPAQUE, back.blend());
        assertTrue(back.twoSided());
        assertNull(back.state().cutoff(), "the shader's own cutoff: agreement, not an override");
    }

    /** A texture by name, translucent. */
    @Test
    void aNamedTextureRoundTrips() {
        MaterialData material = MaterialData.defaultMaterial("hf_murasama")
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture("hf_murasama"))
                .withBlend(BlendMode.TRANSLUCENT);
        MaterialData back = roundTrip(material);
        assertEquals("hf_murasama", back.baseColor().ref());
        assertFalse(back.baseColor().isSource());
        assertEquals(BlendMode.TRANSLUCENT, back.blend());
    }

    /** A registered source, by its id. */
    @Test
    void aSourceRoundTrips() {
        MaterialData material = MaterialData.defaultMaterial("HfManSkin")
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.PLAYER_SKIN));
        MaterialData back = roundTrip(material);
        assertTrue(back.usesPlayerSkin());
        assertEquals(TextureBinding.PLAYER_SKIN, back.baseColor());
    }

    /** The envelope names the kind; the settings carry only what differs from the shader. */
    @Test
    void theEnvelopeNamesTheKindAndCarriesOnlyOverrides() {
        MaterialData material = MaterialData.defaultMaterial("tinted")
                .withParam(BuiltinShaders.TINT, MaterialValue.color(0.5f, 0.5f, 0.5f, 1f));
        CompoundTag written = MaterialCodec.write(material);
        assertEquals(MaterialCodec.VERSION, written.getInt("version"));
        assertEquals("es:shader", written.getString("type"));
        CompoundTag settings = written.getCompound("settings");
        assertEquals(BuiltinShaders.LIT_ID, settings.getString("shader"));
        assertTrue(settings.getCompound("params").contains(BuiltinShaders.TINT));
        assertFalse(settings.getCompound("params").contains(BuiltinShaders.BASE_COLOR), "only overrides are written");
    }

    /** A material that says nothing writes an empty parameter block and an empty state, and reads back as the default. */
    @Test
    void theDefaultMaterialCarriesNothingButItsNameAndShader() {
        CompoundTag written = MaterialCodec.write(MaterialData.defaultMaterial("plain"));
        assertTrue(written.getCompound("settings").getCompound("params").isEmpty());
        assertTrue(written.getCompound("settings").getCompound("state").isEmpty());
        assertEquals(MaterialData.defaultMaterial("plain"), MaterialCodec.read(written));
    }

    /**
     * An older file — version 2's inline shader settings, or the flat version-1 record — is not migrated:
     * it reads as the default material of its name, overrides and all left behind.
     */
    @Test
    void anOldFileReadsAsTheDefaultMaterialOfItsName() {
        CompoundTag v2 = MaterialCodec.write(MaterialData.defaultMaterial("old")
                        .withParam(BuiltinShaders.TINT, MaterialValue.color(0.25f, 0.5f, 1f, 1f)))
                .getCompound("settings");
        v2.putInt("version", 2);
        v2.putString("name", "old");
        assertEquals(MaterialData.defaultMaterial("old"), MaterialCodec.read(v2));

        CompoundTag v1 = new CompoundTag();
        v1.putString("name", "older");
        v1.putString("baseColorTex", "older");
        v1.putString("alphaMode", "BLEND");
        assertEquals(MaterialData.defaultMaterial("older"), MaterialCodec.read(v1));
    }

    /** A value kind or blend mode this build does not know is dropped with a warning, not fatal. */
    @Test
    void unknownKindsAreDroppedNotFatal() {
        CompoundTag written = MaterialCodec.write(MaterialData.defaultMaterial("odd")
                .withParam(BuiltinShaders.TINT, MaterialValue.color(0.5f, 0.5f, 0.5f, 1f)));
        CompoundTag future = new CompoundTag();
        future.putString("type", "MATRIX3");
        future.putIntArray("value", new int[] {1, 2, 3});
        written.getCompound("settings").getCompound("params").put("Warp", future);
        written.getCompound("settings").getCompound("state").putString("blend", "GLOW");

        Material read = MaterialCodec.read(written);
        MaterialData data = assertInstanceOf(MaterialData.class, read);
        assertFalse(data.overrides("Warp"), "the unknown kind is gone");
        assertArrayEquals(new float[] {0.5f, 0.5f, 0.5f, 1f}, data.tint(), 0f, "and the known one stayed");
        assertNull(data.state().blend(), "an unknown blend follows the shader");
        assertEquals(BlendMode.CUTOUT, data.blend());
    }
}
