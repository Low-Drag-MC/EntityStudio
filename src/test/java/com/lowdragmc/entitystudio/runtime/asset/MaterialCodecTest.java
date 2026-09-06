package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The material codec across its two versions. The version-1 fixtures are <b>real files</b> taken
 * from a working library on 2026-09-06 — two an import wrote into a source's cache and one the
 * sword example wrote — not tags built to match the reader.
 */
class MaterialCodecTest {

    private static CompoundTag fixture(String file) throws IOException {
        try (InputStream in = MaterialCodecTest.class.getResourceAsStream("/entitystudio/material_v1/" + file)) {
            assertNotNull(in, "fixture " + file);
            CompoundTag root = NbtIo.read(new DataInputStream(in));
            // the library wraps a payload as { type, data }
            return root.contains("data", Tag.TAG_COMPOUND) ? root.getCompound("data") : root;
        }
    }

    /** An untextured, tinted, opaque, double-sided material out of a glTF import. */
    @Test
    void anImportedUntexturedMaterialMigratesToItsOverrides() throws IOException {
        CompoundTag v1 = fixture("M_Main.es_material.nbt");
        assertFalse(v1.contains("version"), "the fixture is a version-1 file");

        MaterialData material = MaterialCodec.read(v1);
        assertEquals("M_Main", material.name());
        assertEquals(BuiltinShaders.LIT_ID, material.shaderRef());
        assertTrue(material.baseColor().isEmpty(), "no texture");
        assertFalse(material.overrides(BuiltinShaders.BASE_COLOR));
        float[] tint = material.tint();
        assertArrayEquals(new float[]{0.7990986f, 0.40197816f, 0.04231153f, 1f}, tint, 1e-6f, "the baseColor factor became the tint");
        assertTrue(material.overrides(BuiltinShaders.TINT));
        assertEquals(BlendMode.OPAQUE, material.blend(), "OPAQUE differs from the shader's CUTOUT, so it is an override");
        assertEquals(BlendMode.OPAQUE, material.state().blend());
        assertTrue(material.twoSided());
        assertEquals(Boolean.TRUE, material.state().twoSided());
        assertEquals(0.5f, material.cutoff(), 0f);
        assertNull(material.state().cutoff(), "0.5 is the shader's own cutoff: agreement, not an override");
        assertFalse(material.overrides(BuiltinShaders.EMISSION));
        assertFalse(material.overrides(BuiltinShaders.EMISSION_COLOR), "black emission is the default");
    }

    /** The katana: a named texture, glTF BLEND, double-sided. */
    @Test
    void anImportedTexturedTranslucentMaterialMigrates() throws IOException {
        MaterialData material = MaterialCodec.read(fixture("hf_murasama.es_material.nbt"));
        assertEquals("hf_murasama", material.baseColor().ref());
        assertFalse(material.baseColor().isEngineSource());
        assertFalse(material.overrides(BuiltinShaders.TINT), "white is the default");
        assertEquals(BlendMode.TRANSLUCENT, material.blend());
        assertTrue(material.twoSided());
    }

    /** The old player-skin sentinel is the engine source of the same id. */
    @Test
    void theOldPlayerSkinSentinelBecomesTheEngineSource() throws IOException {
        MaterialData material = MaterialCodec.read(fixture("HfManSkin.es_material.nbt"));
        assertEquals("HfManSkin", material.name());
        assertTrue(material.usesPlayerSkin());
        assertTrue(material.baseColor().isEngineSource());
        assertEquals(BlendMode.TRANSLUCENT, material.blend());
        assertFalse(material.twoSided());
        assertNull(material.state().twoSided(), "false is the shader's default");
    }

    /** Once read, a migrated material is written in the current shape and reads back the same. */
    @Test
    void aMigratedMaterialIsWrittenAsVersionTwoAndReadsBackEqual() throws IOException {
        MaterialData migrated = MaterialCodec.read(fixture("M_Main.es_material.nbt"));
        CompoundTag written = MaterialCodec.write(migrated);
        assertEquals(MaterialCodec.VERSION, written.getInt("version"));
        assertFalse(written.contains("baseColorTex"), "no version-1 field survives a write");
        assertFalse(written.contains("alphaMode"));
        assertEquals(BuiltinShaders.LIT_ID, written.getString("shader"));
        assertTrue(written.getCompound("params").contains(BuiltinShaders.TINT));
        assertFalse(written.getCompound("params").contains(BuiltinShaders.BASE_COLOR), "only overrides are written");
        assertEquals(migrated, MaterialCodec.read(written));
    }

    /** A material that says nothing writes an empty parameter block and an empty state, and reads back as the default. */
    @Test
    void theDefaultMaterialCarriesNothingButItsNameAndShader() {
        CompoundTag written = MaterialCodec.write(MaterialData.defaultMaterial("plain"));
        assertTrue(written.getCompound("params").isEmpty());
        assertTrue(written.getCompound("state").isEmpty());
        assertEquals(MaterialData.defaultMaterial("plain"), MaterialCodec.read(written));
    }

    /** A value kind or blend mode this build does not know is dropped with a warning, not fatal. */
    @Test
    void unknownKindsAreDroppedNotFatal() {
        CompoundTag written = MaterialCodec.write(MaterialData.defaultMaterial("odd")
                .withParam(BuiltinShaders.TINT, MaterialValue.color(0.5f, 0.5f, 0.5f, 1f)));
        CompoundTag future = new CompoundTag();
        future.putString("type", "MATRIX3");
        future.putIntArray("value", new int[]{1, 2, 3});
        written.getCompound("params").put("Warp", future);
        written.getCompound("state").putString("blend", "GLOW");

        MaterialData read = MaterialCodec.read(written);
        assertFalse(read.overrides("Warp"), "the unknown kind is gone");
        assertArrayEquals(new float[]{0.5f, 0.5f, 0.5f, 1f}, read.tint(), 0f, "and the known one stayed");
        assertNull(read.state().blend(), "an unknown blend follows the shader");
        assertEquals(BlendMode.CUTOUT, read.blend());
    }
}
