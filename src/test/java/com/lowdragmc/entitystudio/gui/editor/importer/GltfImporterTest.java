package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.BuiltinTextureSources;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import javax.imageio.ImageIO;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end importer test on a hand-constructed glTF: 2-joint skeleton (Root -> Child at
 * (0,1,0)), one skinned triangle (v2 on Child), one LINEAR rotation animation on Child.
 * The binary buffer is built at runtime and embedded as a data URI, so the test asset is
 * fully readable in code.
 */
class GltfImporterTest {
    private static final float EPS = 1e-5f;

    @TempDir
    Path tempDir;

    private Path writeTestGltf() throws IOException {
        return writeTestGltf(json -> json);
    }

    /** A replacement that has to land: a fixture edit that silently matches nothing tests nothing. */
    private static String mustReplace(String json, String from, String to) {
        if (!json.contains(from)) {
            throw new IllegalStateException("fixture edit found nothing to replace: " + from);
        }
        return json.replace(from, to);
    }

    /** The same file after {@code edit} has rewritten its JSON — for a variant of the scene. */
    private Path writeTestGltf(UnaryOperator<String> edit) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(272).order(ByteOrder.LITTLE_ENDIAN);
        // positions @0: (0,0,0) (1,0,0) (0,1,0)
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0);
        // JOINTS_0 @36 (u8 x4): v0,v1 -> joint0; v2 -> joint1
        buffer.put(new byte[] {0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0});
        // WEIGHTS_0 @48: (1,0,0,0) x3
        for (int v = 0; v < 3; v++) {
            buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        }
        // indices @96 (u16): 0,1,2 + 2 bytes padding
        buffer.putShort((short) 0).putShort((short) 1).putShort((short) 2).putShort((short) 0);
        // inverse bind @104: identity; translate(0,-1,0) — column-major
        buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
        buffer.putFloat(0).putFloat(-1).putFloat(0).putFloat(1);
        // animation input @232: 0, 1
        buffer.putFloat(0).putFloat(1);
        // animation output @240: identity, rotZ(90deg)
        float s = (float) Math.sin(Math.PI / 4), c = (float) Math.cos(Math.PI / 4);
        buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        buffer.putFloat(0).putFloat(0).putFloat(s).putFloat(c);

        String b64 = Base64.getEncoder().encodeToString(buffer.array());
        String json =
                """
                {
                  "asset": {"version": "2.0"},
                  "scene": 0,
                  "scenes": [{"nodes": [0, 2]}],
                  "nodes": [
                    {"name": "Root", "children": [1]},
                    {"name": "Child", "translation": [0, 1, 0]},
                    {"name": "MeshNode", "mesh": 0, "skin": 0}
                  ],
                  "skins": [{"joints": [0, 1], "inverseBindMatrices": 4}],
                  "meshes": [{"primitives": [{
                    "attributes": {"POSITION": 0, "JOINTS_0": 1, "WEIGHTS_0": 2},
                    "indices": 3
                  }]}],
                  "animations": [{
                    "name": "turn",
                    "channels": [{"sampler": 0, "target": {"node": 1, "path": "rotation"}}],
                    "samplers": [{"input": 5, "interpolation": "LINEAR", "output": 6}]
                  }],
                  "accessors": [
                    {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3",
                     "min": [0, 0, 0], "max": [1, 1, 0]},
                    {"bufferView": 1, "componentType": 5121, "count": 3, "type": "VEC4"},
                    {"bufferView": 2, "componentType": 5126, "count": 3, "type": "VEC4"},
                    {"bufferView": 3, "componentType": 5123, "count": 3, "type": "SCALAR"},
                    {"bufferView": 4, "componentType": 5126, "count": 2, "type": "MAT4"},
                    {"bufferView": 5, "componentType": 5126, "count": 2, "type": "SCALAR",
                     "min": [0], "max": [1]},
                    {"bufferView": 6, "componentType": 5126, "count": 2, "type": "VEC4"}
                  ],
                  "bufferViews": [
                    {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 36, "byteLength": 12},
                    {"buffer": 0, "byteOffset": 48, "byteLength": 48},
                    {"buffer": 0, "byteOffset": 96, "byteLength": 6},
                    {"buffer": 0, "byteOffset": 104, "byteLength": 128},
                    {"buffer": 0, "byteOffset": 232, "byteLength": 8},
                    {"buffer": 0, "byteOffset": 240, "byteLength": 32}
                  ],
                  "buffers": [{"byteLength": 272, "uri": "data:application/octet-stream;base64,$B64$"}]
                }
                """
                        .replace("$B64$", b64);
        Path file = tempDir.resolve("test.gltf");
        Files.writeString(file, edit.apply(json));
        return file;
    }

    /**
     * The scene as an animator leaves it: the character, a floor beside the armature, a mesh on a
     * joint node itself and a reference cube parented under that joint (rigid attachments — a
     * helmet's shape). The floor is the animator's, the other two are the character's.
     *
     * <p>Before this rule every mesh in the file came in, and a character imported from a Blender scene arrived
     * standing on its own 15×15 floor.
     */
    @Test
    void aSkeletalImportLeavesSceneOutButKeepsWhatHangsUnderAJoint() throws IOException {
        Path file = writeTestGltf(json -> mustReplace(
                mustReplace(
                        mustReplace(
                                mustReplace(
                                        json,
                                        "\"scenes\": [{\"nodes\": [0, 2]}]",
                                        "\"scenes\": [{\"nodes\": [0, 2, 3]}]"),
                                "{\"name\": \"Child\", \"translation\": [0, 1, 0]},",
                                // the joint carries a mesh of its own as well as a child that carries one
                                "{\"name\": \"Child\", \"translation\": [0, 1, 0], \"mesh\": 1, \"children\": [4]},"),
                        "{\"name\": \"MeshNode\", \"mesh\": 0, \"skin\": 0}",
                        "{\"name\": \"MeshNode\", \"mesh\": 0, \"skin\": 0},\n"
                                + "{\"name\": \"Floor\", \"mesh\": 1},\n"
                                + "{\"name\": \"Helmet\", \"mesh\": 1}"),
                "}]}],\n  \"animations\"",
                // the second mesh uses a material of its own — the file's SECOND material — so a
                // slot numbered across the file would be 1 and a slot numbered per mesh is 0
                "}]},\n  {\"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"indices\": 3, \"material\": 0}]}],\n"
                        + "  \"materials\": [{\"name\": \"Paint\"}],\n  \"animations\""));
        ImportResult result =
                new GltfImporter().importModel(file.toFile(), new ImportSettings(1f, false, true, false, 0f));

        assertTrue(result.success(), "issues: " + result.issues());
        var names = result.meshes().stream().map(Mesh::name).toList();
        assertTrue(
                names.stream().anyMatch(n -> n.startsWith("MeshNode") || n.startsWith("mesh_")),
                "the skinned body is imported: " + names);
        assertEquals(
                3, result.meshes().size(), "the body, the joint's own mesh and the helmet, not the floor: " + names);
        // the two rigid ones are bound to the joint they hang from. They once came in as static meshes frozen at the
        // bind pose, standing still in the game while the head turned under the helmet.
        for (Mesh mesh : result.meshes()) {
            assertTrue(mesh.isSkinned(), mesh.name() + " moves with the rig");
        }
        assertEquals(
                2,
                result.meshes().stream()
                        .filter(m ->
                                m.skinJointCount() == 1 && m.skinJointName(0).equals("Child"))
                        .count(),
                "and exactly two of them ride on one joint — on the joint and under it");
        assertTrue(
                result.issues().stream()
                        .anyMatch(issue -> issue.code().equals("scene_prop_skipped")
                                && issue.message().contains("Floor")),
                "and the floor is reported, not silently dropped: " + result.issues());

        // Slots are each mesh's own. The helmet is painted with the file's second material; numbered across the file
        // its one slot was 1, and every renderer carrying the helmet grew a phantom first slot nothing filled.
        for (Mesh mesh : result.meshes()) {
            assertEquals(1, mesh.materialSlotCount(), mesh.name() + " has exactly the one slot its primitive uses");
            assertEquals(0, mesh.submesh(0).materialSlot(), mesh.name() + "'s slot is numbered from zero");
        }
        assertEquals(2, result.materials().size(), "the file's materials: the default and Paint");
        assertEquals(List.of("Paint"), result.meshMaterials().get("Helmet"), "the helmet's one slot is Paint");
        assertEquals(List.of("default"), result.meshMaterials().get("MeshNode"), "the body's one slot is the default");
    }

    /**
     * A colour and no image, what Blender writes for a Principled BSDF with nothing in Base Color: glTF's base colour
     * is the factor times a texture that is white when none is named. Left unbound it drew the missing-texture checker.
     */
    @Test
    void aColourOnlyMaterialIsThatColourNotTheMissingChecker() throws IOException {
        Path file = writeTestGltf(json -> mustReplace(
                mustReplace(
                        json,
                        "\"attributes\": {\"POSITION\": 0, \"JOINTS_0\": 1, \"WEIGHTS_0\": 2},",
                        "\"attributes\": {\"POSITION\": 0, \"JOINTS_0\": 1, \"WEIGHTS_0\": 2}, \"material\": 0,"),
                "\"animations\": [{",
                "\"materials\": [{\"name\": \"Paint\","
                        + " \"pbrMetallicRoughness\": {\"baseColorFactor\": [0.8, 0.1, 0.1, 1]}}],\n"
                        + "\"animations\": [{"));
        ImportResult result =
                new GltfImporter().importModel(file.toFile(), new ImportSettings(1f, false, true, false, 0f));

        assertTrue(result.success(), "issues: " + result.issues());
        MaterialData paint = result.materials().stream()
                .filter(m -> m.name().equals("Paint"))
                .findFirst()
                .orElseThrow();
        assertTrue(paint.baseColor().isSourceOf(BuiltinTextureSources.WHITE), "white: " + paint.baseColor());
        assertArrayEquals(
                new float[] {0.9063f, 0.3492f, 0.3492f, 1f},
                paint.tint(),
                1e-4f,
                "the file's linear colour as it is shown, alpha as it is");
    }

    /** The test scene with its triangle painted with {@code material}, a glTF material's JSON. */
    private File writeTestGltfWithMaterial(String material) throws IOException {
        Path file = writeTestGltf(json -> mustReplace(
                mustReplace(
                        json,
                        "\"attributes\": {\"POSITION\": 0, \"JOINTS_0\": 1, \"WEIGHTS_0\": 2},",
                        "\"attributes\": {\"POSITION\": 0, \"JOINTS_0\": 1, \"WEIGHTS_0\": 2}, \"material\": 0,"),
                "\"animations\": [{",
                "\"materials\": [" + material + "],\n\"animations\": [{"));
        return file.toFile();
    }

    private static MaterialData material(ImportResult result, String name) {
        return result.materials().stream()
                .filter(m -> m.name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    /** The first texel of the LabPBR specular map the importer packed for {@code material}, as ARGB. */
    private static int specularTexel(ImportResult result, MaterialData material) throws IOException {
        String name = material.param(BuiltinShaders.SPECULAR).asTexture().ref();
        ImportedTexture texture = result.textures().stream()
                .filter(t -> t.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no packed texture " + name));
        BufferedImage image = LabPbrPacker.decode(texture.data());
        assertNotNull(image, name);
        return image.getRGB(0, 0);
    }

    /**
     * A material that leaves its metallic factor out is metal, glTF's default and how Blender and Unreal read it.
     * Blender writes no factor when it is 1, so a car's metal paint came with none and was imported as plastic.
     */
    @Test
    void aMaterialThatLeavesItsMetallicOutIsMetal() throws IOException {
        ImportResult result = new GltfImporter()
                .importModel(
                        writeTestGltfWithMaterial("{\"name\": \"Paint\", \"pbrMetallicRoughness\":"
                                + " {\"baseColorFactor\": [0.8, 0.1, 0.1, 1], \"roughnessFactor\": 0.25}}"),
                        new ImportSettings(1f, false, true, false, 0f));

        assertTrue(result.success(), "issues: " + result.issues());
        int texel = specularTexel(result, material(result, "Paint"));
        assertEquals(255, (texel >> 8) & 0xFF, "metal, tinted by its colour");
        assertEquals(191, (texel >> 16) & 0xFF, "smooth as the file says: 1 - 0.25");
    }

    @Test
    void aMaterialThatSaysItIsNotMetalStaysNotMetal() throws IOException {
        ImportResult result = new GltfImporter()
                .importModel(
                        writeTestGltfWithMaterial("{\"name\": \"Rubber\", \"pbrMetallicRoughness\":"
                                + " {\"metallicFactor\": 0, \"roughnessFactor\": 0.5}}"),
                        new ImportSettings(1f, false, true, false, 0f));

        assertTrue(result.success(), "issues: " + result.issues());
        int texel = specularTexel(result, material(result, "Rubber"));
        assertEquals(10, (texel >> 8) & 0xFF, "a dielectric's reflectance, 4%");
        assertEquals(128, (texel >> 16) & 0xFF, "smoothness 1 - 0.5");
    }

    /** A glow's colour is linear in the file too, and shown as its display value. */
    @Test
    void anEmissiveColourIsShownAsTheFileMeansIt() throws IOException {
        ImportResult result = new GltfImporter()
                .importModel(
                        writeTestGltfWithMaterial(
                                "{\"name\": \"Lamp\", \"emissiveFactor\": [0.5, 0.2, 0], \"pbrMetallicRoughness\":"
                                        + " {\"metallicFactor\": 0}}"),
                        new ImportSettings(1f, false, true, false, 0f));

        assertTrue(result.success(), "issues: " + result.issues());
        assertArrayEquals(
                new float[] {0.7354f, 0.4845f, 0f, 1f},
                material(result, "Lamp").param(BuiltinShaders.EMISSION_COLOR).floats(),
                1e-4f);
    }

    /** Vertex colours, linear in the file as every glTF colour is, are shown as their display values. */
    @Test
    void vertexColoursAreShownAsTheFileMeansThem() throws IOException {
        Path file = writeTestGltf(json -> withVertexColours(json, 0.5f));
        ImportResult result =
                new GltfImporter().importModel(file.toFile(), new ImportSettings(1f, false, true, false, 0f));

        assertTrue(result.success(), "issues: " + result.issues());
        byte[] rgba = result.meshes().get(0).submesh(0).colors();
        assertNotNull(rgba, "the vertex colours were read");
        assertEquals(188, rgba[0] & 0xFF, "red 0.5 is shown at 0.735");
        assertEquals(124, rgba[1] & 0xFF, "green 0.2 at 0.485");
        assertEquals(0, rgba[2] & 0xFF);
        assertEquals(128, rgba[3] & 0xFF, "alpha is not a colour and stays 0.5");
    }

    /** The test scene's three vertices coloured (0.5, 0.2, 0) with {@code alpha}, read from a second buffer. */
    private static String withVertexColours(String json, float alpha) {
        ByteBuffer colours = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN);
        for (int v = 0; v < 3; v++) {
            colours.putFloat(0.5f).putFloat(0.2f).putFloat(0f).putFloat(alpha);
        }
        String b64 = Base64.getEncoder().encodeToString(colours.array());
        return mustReplace(
                mustReplace(
                        mustReplace(
                                mustReplace(json, "\"WEIGHTS_0\": 2", "\"WEIGHTS_0\": 2, \"COLOR_0\": 7"),
                                "{\"bufferView\": 6, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC4\"}",
                                "{\"bufferView\": 6, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC4\"},"
                                        + " {\"bufferView\": 7, \"componentType\": 5126, \"count\": 3, \"type\":"
                                        + " \"VEC4\"}"),
                        "{\"buffer\": 0, \"byteOffset\": 240, \"byteLength\": 32}",
                        "{\"buffer\": 0, \"byteOffset\": 240, \"byteLength\": 32},"
                                + " {\"buffer\": 1, \"byteOffset\": 0, \"byteLength\": 48}"),
                "\"}]\n}",
                "\"}, {\"byteLength\": 48, \"uri\": \"data:application/octet-stream;base64," + b64 + "\"}]\n}");
    }

    /**
     * The test scene painted with a material marked BLEND and two-sided, as Blender writes any material whose
     * texture's alpha is wired in, its base colour {@code texture} and {@code factor} the rest of its
     * {@code pbrMetallicRoughness} (empty or starting with a comma).
     */
    private File writeTestGltfWithBlendTexture(BufferedImage texture, String factor, UnaryOperator<String> edit)
            throws IOException {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(texture, "png", png);
        String uri = "data:image/png;base64," + Base64.getEncoder().encodeToString(png.toByteArray());
        Path file = writeTestGltf(json -> edit.apply(mustReplace(
                mustReplace(
                        json,
                        "\"attributes\": {\"POSITION\": 0, \"JOINTS_0\": 1, \"WEIGHTS_0\": 2},",
                        "\"attributes\": {\"POSITION\": 0, \"JOINTS_0\": 1, \"WEIGHTS_0\": 2}, \"material\": 0,"),
                "\"animations\": [{",
                "\"materials\": [{\"name\": \"Skin\", \"alphaMode\": \"BLEND\", \"doubleSided\": true,"
                        + " \"pbrMetallicRoughness\": {\"baseColorTexture\": {\"index\": 0}" + factor + "}}],\n"
                        + "\"textures\": [{\"source\": 0}],\n"
                        + "\"images\": [{\"uri\": \"" + uri + "\"}],\n"
                        + "\"animations\": [{")));
        return file.toFile();
    }

    /** A 20×20 sheet: {@code clear} fully clear texels, then {@code half} at alpha 128, the rest solid. */
    private static BufferedImage sheet(int clear, int half) {
        BufferedImage image = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < 400; i++) {
            int alpha = i < clear ? 0 : i < clear + half ? 128 : 255;
            image.setRGB(i % 20, i / 20, alpha << 24 | 0x806040);
        }
        return image;
    }

    private MaterialData importedBlend(BufferedImage texture, String factor, UnaryOperator<String> edit)
            throws IOException {
        ImportResult result = new GltfImporter()
                .importModel(
                        writeTestGltfWithBlendTexture(texture, factor, edit),
                        new ImportSettings(1f, false, true, false, 0f));
        assertTrue(result.success(), "issues: " + result.issues());
        MaterialData skin = material(result, "Skin");
        assertEquals(
                skin.blend() != BlendMode.TRANSLUCENT,
                result.issues().stream().anyMatch(issue -> issue.code().equals("blend_as_drawn")),
                "the report says so exactly when the file's BLEND was not taken: " + result.issues());
        return skin;
    }

    /**
     * Blender marks a character BLEND whenever its texture's alpha is wired to the shader, cut-out texels or not.
     * Imported translucent it wrote no depth and, two-sided, showed its inside through its front (0.0.4).
     */
    @Test
    void aBlendMaterialWhoseTextureIsOnlyCutComesInAsACutout() throws IOException {
        MaterialData skin = importedBlend(sheet(200, 1), "", json -> json);

        assertEquals(BlendMode.CUTOUT, skin.blend(), "clear or solid, bar one soft texel on a cut edge");
        assertTrue(skin.twoSided(), "two-sided as the file says");
        assertEquals(0.5f, skin.cutoff(), "glTF's cutoff");
    }

    @Test
    void aBlendMaterialWhoseTextureIsAllSolidComesInOpaque() throws IOException {
        assertEquals(
                BlendMode.OPAQUE, importedBlend(sheet(0, 0), "", json -> json).blend());
    }

    @Test
    void aBlendMaterialWithHalfClearTexelsStaysTranslucent() throws IOException {
        assertEquals(
                BlendMode.TRANSLUCENT,
                importedBlend(sheet(200, 40), "", json -> json).blend());
    }

    @Test
    void aBlendMaterialWithASeeThroughFactorStaysTranslucent() throws IOException {
        assertEquals(
                BlendMode.TRANSLUCENT,
                importedBlend(sheet(200, 0), ", \"baseColorFactor\": [1, 1, 1, 0.5]", json -> json)
                        .blend());
    }

    @Test
    void aBlendMaterialWithSeeThroughVertexColoursStaysTranslucent() throws IOException {
        assertEquals(
                BlendMode.TRANSLUCENT,
                importedBlend(sheet(200, 0), "", json -> withVertexColours(json, 0.5f))
                        .blend());
        assertEquals(
                BlendMode.CUTOUT,
                importedBlend(sheet(200, 0), "", json -> withVertexColours(json, 1f))
                        .blend(),
                "solid vertex colours change nothing");
    }

    @Test
    void aBlendMaterialSeeThroughOnlyOnALaterPrimitiveStaysTranslucent() throws IOException {
        assertEquals(
                BlendMode.TRANSLUCENT,
                importedBlend(sheet(200, 0), "", json -> withSolidPrimitiveFirst(withVertexColours(json, 0.5f)))
                        .blend());
    }

    /** A primitive without vertex colours in the same material put before the test scene's own one. */
    private static String withSolidPrimitiveFirst(String json) {
        return mustReplace(
                json,
                "\"meshes\": [{\"primitives\": [{",
                "\"meshes\": [{\"primitives\": [{\"attributes\": {\"POSITION\": 0, \"JOINTS_0\": 1, \"WEIGHTS_0\": 2},"
                        + " \"material\": 0, \"indices\": 3}, {");
    }

    @Test
    void aBlendMaterialWithATextureWithoutAlphaComesInOpaque() throws IOException {
        assertEquals(
                BlendMode.OPAQUE,
                importedBlend(new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB), "", json -> json)
                        .blend());
    }

    @Test
    void aBlendMaterialWhoseTextureCannotBeReadStaysTranslucent() throws IOException {
        assertEquals(
                BlendMode.TRANSLUCENT,
                importedBlend(
                                sheet(200, 1),
                                "",
                                json -> json.replaceAll(
                                        "\"images\": \\[\\{\"uri\": \"[^\"]*\"}]",
                                        "\"images\": [{\"uri\": \"data:image/png;base64,AAAA\"}]"))
                        .blend());
    }

    /** Four half-clear texels of 400 visible are the 1% a cut edge may have; a fifth is glass. */
    @Test
    void aCutoutMayHaveOnePercentOfItsVisibleTexelsHalfClear() throws IOException {
        assertEquals(
                BlendMode.CUTOUT, importedBlend(sheet(0, 4), "", json -> json).blend());
        assertEquals(
                BlendMode.TRANSLUCENT,
                importedBlend(sheet(0, 5), "", json -> json).blend());
    }

    @Test
    void twoBlendMaterialsSharingATextureAreBothReadFromIt() throws IOException {
        ImportResult result = new GltfImporter()
                .importModel(
                        writeTestGltfWithBlendTexture(
                                sheet(200, 1),
                                "",
                                json -> mustReplace(
                                        mustReplace(
                                                json,
                                                "{\"baseColorTexture\": {\"index\": 0}}}],",
                                                "{\"baseColorTexture\": {\"index\": 0}}}, {\"name\": \"Cape\","
                                                        + " \"alphaMode\": \"BLEND\", \"pbrMetallicRoughness\":"
                                                        + " {\"baseColorTexture\": {\"index\": 0}}}],"),
                                        "\"meshes\": [{\"primitives\": [{",
                                        "\"meshes\": [{\"primitives\": [{\"attributes\": {\"POSITION\": 0, \"JOINTS_0\": 1,"
                                                + " \"WEIGHTS_0\": 2}, \"material\": 1, \"indices\": 3}, {")),
                        new ImportSettings(1f, false, true, false, 0f));

        assertTrue(result.success(), "issues: " + result.issues());
        assertEquals(BlendMode.CUTOUT, material(result, "Skin").blend());
        assertEquals(BlendMode.CUTOUT, material(result, "Cape").blend());
    }

    @Test
    void importsSkeletonMeshAndAnimation() throws IOException {
        ImportResult result = new GltfImporter()
                .importModel(writeTestGltf().toFile(), new ImportSettings(1f, false, true, false, 0f));

        assertTrue(result.success(), "issues: " + result.issues());

        // skeleton
        assertNotNull(result.skeleton());
        assertEquals(2, result.skeleton().jointCount());
        assertEquals(0, result.skeleton().indexOf("Root"));
        assertEquals(1, result.skeleton().indexOf("Child"));
        assertEquals(0, result.skeleton().joint(1).parent());
        LocalPose bind = new LocalPose(2);
        result.skeleton().copyBindPoseTo(bind);
        Vector3f v = new Vector3f();
        bind.getTranslation(1, v);
        assertEquals(1f, v.y, EPS);

        // mesh: skinned, joint table in topo order, invBind carried over, joints remapped
        assertEquals(1, result.meshes().size());
        Mesh mesh = result.meshes().get(0);
        assertTrue(mesh.isSkinned());
        assertEquals(2, mesh.skinJointCount());
        assertEquals("Child", mesh.skinJointName(1));
        mesh.inverseBind(1).getTranslation(v);
        assertEquals(-1f, v.y, EPS);
        var submesh = mesh.submesh(0);
        assertEquals(3, submesh.vertexCount());
        assertEquals(1, submesh.joints()[8]); // v2 -> joint 1
        assertEquals(1f, submesh.weights()[0], EPS);
        assertEquals(0f, submesh.normals()[0], EPS); // rebuilt flat normal (0,0,1)
        assertEquals(1f, submesh.normals()[2], EPS);
        assertTrue(result.issues().stream().anyMatch(issue -> issue.code().equals("no_normals")));

        // default material assigned
        assertEquals(1, result.materials().size());
        assertEquals(0, submesh.materialSlot());

        // animation: LINEAR rotation on Child; nlerp midpoint == exact 45 deg
        assertEquals(1, result.clips().size());
        Clip clip = result.clips().get(0);
        assertEquals("turn", clip.name());
        assertEquals(1f, clip.duration(), EPS);
        assertEquals(1, clip.trackCount());
        assertEquals("Child", clip.track(0).jointName());

        LocalPose pose = new LocalPose(2);
        result.skeleton().copyBindPoseTo(pose);
        clip.sample(0.5f, ClipBinding.bind(clip, result.skeleton()), pose, new SampleCursors(clip));
        Quaternionf q = new Quaternionf();
        pose.getRotation(1, q);
        assertEquals(Math.sin(Math.PI / 8), q.z, 1e-4);
        assertEquals(Math.cos(Math.PI / 8), q.w, 1e-4);
    }

    private static final String SKIN = "\"skins\": [{\"joints\": [0, 1], \"inverseBindMatrices\": 4}],";
    private static final String SKINNED_NODE = "{\"name\": \"MeshNode\", \"mesh\": 0, \"skin\": 0}";

    /**
     * An armature and its takes, with no skinned mesh beside it, still imports its clips. When the skeleton only came
     * from a skin, this file — the usual shape of an animation exported on its own — imported as a static model and
     * dropped every clip, saying so in one warning among the rest of the report.
     */
    @Test
    void aFileWithNoSkinTakesItsSkeletonFromTheNodesItAnimates() throws IOException {
        Path file = writeTestGltf(json -> mustReplace(
                mustReplace(mustReplace(json, SKIN, ""), SKINNED_NODE, "{\"name\": \"MeshNode\"}"),
                "\"scenes\": [{\"nodes\": [0, 2]}]",
                "\"scenes\": [{\"nodes\": [0]}]"));
        ImportResult result =
                new GltfImporter().importModel(file.toFile(), new ImportSettings(1f, false, true, false, 0f));

        assertTrue(result.success(), "issues: " + result.issues());
        assertNotNull(result.skeleton(), "the animated node is the skeleton");
        assertEquals(1, result.skeleton().jointCount(), "Child, which the clip turns; Root above it is folded in");
        assertEquals(-1, result.skeleton().indexOf("Root"));
        assertEquals(-1, result.skeleton().indexOf("MeshNode"), "a node nothing animates is not a joint");
        assertTrue(
                result.issues().stream().anyMatch(issue -> issue.code().equals("skeleton_from_nodes")),
                "and the report says where the skeleton came from: " + result.issues());
        assertTrue(
                result.issues().stream().noneMatch(issue -> issue.code().equals("anim_no_skeleton")),
                "no clip is dropped: " + result.issues());

        assertEquals(1, result.clips().size(), "the clip comes in");
        Clip clip = result.clips().get(0);
        assertEquals("Child", clip.track(0).jointName());
        LocalPose pose = new LocalPose(1);
        result.skeleton().copyBindPoseTo(pose);
        clip.sample(0.5f, ClipBinding.bind(clip, result.skeleton()), pose, new SampleCursors(clip));
        Quaternionf q = new Quaternionf();
        pose.getRotation(result.skeleton().indexOf("Child"), q);
        assertEquals(Math.sin(Math.PI / 8), q.z, 1e-4, "and plays on the skeleton it came with");
    }

    /**
     * A model of rigid parts that the file animates node by node — Blockbench's shape: no skin, a part under a node
     * that turns, and a part that nothing moves.
     *
     * <p>The part under the animated node is bound to it whole, so it turns with it (it once came in frozen at its
     * bind position). The part nothing moves stays a static mesh, and is not taken for a scene prop: without a skin
     * there is no armature for it to be beside.
     */
    @Test
    void aRigidPartUnderAnAnimatedNodeIsBoundToItAndAStillPartStays() throws IOException {
        Path file = writeTestGltf(json -> {
            String edited = mustReplace(json, SKIN, "");
            edited = mustReplace(
                    edited,
                    "{\"name\": \"Child\", \"translation\": [0, 1, 0]},",
                    "{\"name\": \"Child\", \"translation\": [0, 1, 0], \"children\": [3]},");
            edited = mustReplace(
                    edited,
                    SKINNED_NODE,
                    "{\"name\": \"Ground\", \"mesh\": 1},\n"
                            + "{\"name\": \"Part\", \"translation\": [0.5, 0, 0], \"mesh\": 1}");
            return mustReplace(
                    edited,
                    "}]}],\n  \"animations\"",
                    "}]},\n  {\"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"indices\": 3}]}],\n  \"animations\"");
        });
        ImportResult result =
                new GltfImporter().importModel(file.toFile(), new ImportSettings(1f, false, true, false, 0f));

        assertTrue(result.success(), "issues: " + result.issues());
        Mesh part = result.meshes().stream()
                .filter(mesh -> mesh.name().equals("Part"))
                .findFirst()
                .orElseThrow();
        Mesh ground = result.meshes().stream()
                .filter(mesh -> mesh.name().equals("Ground"))
                .findFirst()
                .orElseThrow();

        assertFalse(ground.isSkinned(), "the part nothing moves is static geometry");
        assertTrue(part.isSkinned(), "the part under the animated node rides on it");
        assertEquals(1, part.skinJointCount());
        assertEquals("Child", part.skinJointName(0));
        var submesh = part.submesh(0);
        for (int v = 0; v < submesh.vertexCount(); v++) {
            assertEquals(0, submesh.joints()[v * 4], "every vertex on the one joint");
            assertEquals(1f, submesh.weights()[v * 4], EPS, "fully");
        }
        // baked where the file puts it — Child at y=1, the part half a block along x — and the
        // inverse bind undoes exactly the joint's bind, so at rest skinning moves nothing
        Vector3f first = new Vector3f(submesh.positions()[0], submesh.positions()[1], submesh.positions()[2]);
        assertEquals(0.5f, first.x, EPS);
        assertEquals(1f, first.y, EPS);
        LocalPose bind = new LocalPose(result.skeleton().jointCount());
        result.skeleton().copyBindPoseTo(bind);
        var model = new ModelPose(result.skeleton().jointCount());
        model.computeFrom(result.skeleton(), bind);
        Vector3f atRest = new Matrix4f(model.matrix(result.skeleton().indexOf("Child")))
                .mul(part.inverseBind(0))
                .transformPosition(new Vector3f(first));
        assertEquals(first.x, atRest.x, EPS);
        assertEquals(first.y, atRest.y, EPS);
        assertEquals(first.z, atRest.z, EPS);

        assertTrue(
                result.issues().stream().noneMatch(issue -> issue.code().equals("scene_prop_skipped")),
                "nothing is dropped as scenery: " + result.issues());
    }

    /**
     * Combine Meshes: All takes the parts nothing moves into one mesh named after the first, each where the file puts
     * it, and leaves the part riding on a joint, alone on it, as it was.
     */
    @Test
    void combiningStaticMeshesMergesThePartsNothingMovesAndLeavesTheRidingOne() throws IOException {
        Path file = writeGroundPartShelf();
        ImportSettings settings = new ImportSettings(1f, false, true, false, 0f);
        ImportResult apart = new GltfImporter().importModel(file.toFile(), settings);
        ImportResult combined =
                new GltfImporter().importModel(file.toFile(), settings.withMeshesCombined(CombineMeshes.ALL));

        assertTrue(combined.success(), "issues: " + combined.issues());
        assertEquals(
                List.of("Ground", "Part", "Shelf"),
                apart.meshes().stream().map(Mesh::name).toList(),
                "off, every node's mesh is its own");
        assertEquals(
                List.of("Ground", "Part"),
                combined.meshes().stream().map(Mesh::name).toList(),
                "named after its first part, whichever file it is read from");

        Mesh scene = combined.meshes().get(0);
        assertFalse(scene.isSkinned());
        assertEquals(1, scene.submeshCount(), "one material, one slot");
        assertEquals(
                apart.meshMaterials().get("Ground"), combined.meshMaterials().get("Ground"));
        SubMesh merged = scene.submesh(0);
        assertEquals(6, merged.vertexCount());
        // the shelf's corner two blocks along z, where its node puts it, after the ground's three
        assertEquals(0f, merged.positions()[9], EPS);
        assertEquals(2f, merged.positions()[11], EPS);
        assertArrayEquals(new int[] {0, 1, 2, 3, 4, 5}, merged.indices());

        Mesh part = combined.meshes().get(1);
        assertTrue(part.isSkinned(), "the part under the animated node still rides on it");
        assertEquals("Child", part.skinJointName(0));
        assertEquals(apart.meshMaterials().get("Part"), combined.meshMaterials().get("Part"));
        assertTrue(
                combined.issues().stream().anyMatch(issue -> issue.code().equals("meshes_combined")),
                "and the report says so: " + combined.issues());
    }

    /**
     * Two parts riding on the animated Child merge into one, by group and with everything merged: named after the
     * joint, still on it with the inverse bind they had, every vertex wholly on it, each part where the file puts it.
     * The static Ground and Shelf merge apart from them.
     */
    @Test
    void partsRidingOnOneJointMergeOntoIt() throws IOException {
        Path file = writeTestGltf(json -> {
            String edited = mustReplace(json, SKIN, "");
            edited = mustReplace(
                    edited,
                    "{\"name\": \"Child\", \"translation\": [0, 1, 0]},",
                    "{\"name\": \"Child\", \"translation\": [0, 1, 0], \"children\": [3, 5]},");
            edited = mustReplace(
                    edited,
                    SKINNED_NODE,
                    "{\"name\": \"Ground\", \"mesh\": 1},\n"
                            + "{\"name\": \"Part\", \"translation\": [0.5, 0, 0], \"mesh\": 1},\n"
                            + "{\"name\": \"Shelf\", \"translation\": [0, 0, 2], \"mesh\": 1},\n"
                            + "{\"name\": \"Blade\", \"translation\": [0, 2, 0], \"mesh\": 1}");
            edited = mustReplace(edited, "\"scenes\": [{\"nodes\": [0, 2]}]", "\"scenes\": [{\"nodes\": [0, 2, 4]}]");
            return mustReplace(
                    edited,
                    "}]}],\n  \"animations\"",
                    "}]},\n  {\"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"indices\": 3}]}],\n  \"animations\"");
        });
        ImportSettings settings = new ImportSettings(1f, false, true, false, 0f);
        ImportResult apart = new GltfImporter().importModel(file.toFile(), settings);
        assertEquals(List.of("Ground", "Part", "Shelf", "Blade"), meshNames(apart));
        Mesh part = apart.meshes().get(1);

        for (CombineMeshes mode : List.of(CombineMeshes.BY_GROUP, CombineMeshes.ALL)) {
            ImportResult combined = new GltfImporter().importModel(file.toFile(), settings.withMeshesCombined(mode));
            assertTrue(combined.success(), "issues: " + combined.issues());
            assertEquals(List.of("Ground", "Child"), meshNames(combined), mode.name());
            assertEquals(6, combined.meshes().getFirst().submesh(0).vertexCount(), mode + ": the ground and the shelf");
            Mesh riding = combined.meshes().get(1);
            assertEquals(1, riding.skinJointCount());
            assertEquals("Child", riding.skinJointName(0));
            assertEquals(part.inverseBind(0), riding.inverseBind(0));
            SubMesh piece = riding.submesh(0);
            assertEquals(6, piece.vertexCount(), mode + ": the part and the blade");
            for (int v = 0; v < piece.vertexCount(); v++) {
                assertEquals(0, piece.joints()[v * 4], "vertex " + v + " on the joint");
                assertEquals(1f, piece.weights()[v * 4], EPS, "vertex " + v + " wholly");
            }
            assertEquals(0.5f, piece.positions()[0], EPS, "the part half a block along");
            assertEquals(3f, piece.positions()[10], EPS, "the blade two above the joint, which is one up");
        }
    }

    /**
     * The level of detail a file has of its own, named so on its node, is its mesh's when levels are asked for, however
     * the import gets there: converted, switched on in the dialog, merged before a height is fitted.
     */
    @Test
    void aFilesOwnLevelOfDetailIsKnownByItsNode() throws IOException {
        String triangle = "{\"attributes\": {\"POSITION\": 0}, \"indices\": 3}";
        File file = writeTestGltf(json -> {
                    String edited = mustReplace(
                            mustReplace(json, SKIN, ""),
                            SKINNED_NODE,
                            "{\"name\": \"Statue\", \"mesh\": 1},\n"
                                    + "{\"name\": \"Statue_LOD1\", \"translation\": [0, 0.2, 0], \"mesh\": 2}");
                    edited = mustReplace(
                            edited, "\"scenes\": [{\"nodes\": [0, 2]}]", "\"scenes\": [{\"nodes\": [0, 2, 3]}]");
                    return mustReplace(
                            edited,
                            "}]}],\n  \"animations\"",
                            "}]},\n  {\"name\": \"Cube.001\", \"primitives\": [" + triangle + ", " + triangle
                                    + "]},\n  {\"name\": \"Cube.002\", \"primitives\": [" + triangle
                                    + "]}],\n  \"animations\"");
                })
                .toFile();
        ImportSettings off = new ImportSettings(1f, false, true, false, 0f);
        ModelImport.Scan apart = ModelImport.scan(file, off);
        assertEquals(List.of("Cube.001", "Cube.002"), meshNames(apart.result()), "off, two meshes");

        ModelImport.Scan on = ModelImport.rescan(apart, off.withLodsGenerated(true));
        assertSame(apart.converted(), on.converted(), "not converted again");
        ImportSettings fitted =
                off.withFitHeight(2f).withMeshesCombined(CombineMeshes.ALL).withLodsGenerated(true);
        for (ImportResult result :
                List.of(on.result(), asTheCacheMakesIt(file, on.settings()), asTheCacheMakesIt(file, fitted))) {
            assertEquals(List.of("Cube.001"), meshNames(result), "issues: " + result.issues());
            Mesh statue = result.meshes().getFirst();
            assertEquals(1, statue.lodCount());
            assertEquals(2, statue.triangleCount(0));
            assertEquals(1, statue.triangleCount(1));
        }
        Mesh asHighAsAsked = asTheCacheMakesIt(file, fitted).meshes().getFirst();
        assertEquals(2f, PrefabBuilder.measureHeight(asHighAsAsked), EPS, "and not with the level, which is higher up");
        assertSame(apart.converted(), ModelImport.rescan(on, off).result(), "and off again, as it was converted");
    }

    /** Ground and Shelf, which nothing moves, and Part riding on the animated Child. */
    private Path writeGroundPartShelf() throws IOException {
        return writeTestGltf(json -> {
            String edited = mustReplace(json, SKIN, "");
            edited = mustReplace(
                    edited,
                    "{\"name\": \"Child\", \"translation\": [0, 1, 0]},",
                    "{\"name\": \"Child\", \"translation\": [0, 1, 0], \"children\": [3]},");
            edited = mustReplace(
                    edited,
                    SKINNED_NODE,
                    "{\"name\": \"Ground\", \"mesh\": 1},\n"
                            + "{\"name\": \"Part\", \"translation\": [0.5, 0, 0], \"mesh\": 1},\n"
                            + "{\"name\": \"Shelf\", \"translation\": [0, 0, 2], \"mesh\": 1}");
            edited = mustReplace(edited, "\"scenes\": [{\"nodes\": [0, 2]}]", "\"scenes\": [{\"nodes\": [0, 2, 4]}]");
            return mustReplace(
                    edited,
                    "}]}],\n  \"animations\"",
                    "}]},\n  {\"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"indices\": 3}]}],\n  \"animations\"");
        });
    }

    /**
     * Switching Combine Meshes in the import dialog combines what the file converted to, rather than converting
     * it again, and comes out as converting with it on does; picking parts, on or off, changes nothing listed.
     */
    @Test
    void switchingCombiningCombinesWhatWasConverted() throws IOException {
        File file = writeGroundPartShelf().toFile();
        ImportSettings off = new ImportSettings(1f, false, true, false, 0f);
        ImportSettings on = off.withMeshesCombined(CombineMeshes.ALL);
        ModelImport.Scan apart = ModelImport.scan(file, off);
        ModelImport.Scan combined = ModelImport.rescan(apart, on);

        assertSame(apart.converted(), combined.converted(), "not converted again");
        assertSameAs(asTheCacheMakesIt(file, on), combined.result());
        assertSameAs(
                ImportPhysics.withPhysics(new GltfImporter().importModel(file, on), on),
                combined.result(),
                "as the importer combines on its own, with a height to fit");
        ModelImport.Scan backApart = ModelImport.rescan(combined, off);
        assertSame(apart.converted(), backApart.converted(), "and back apart, not converted again");
        assertEquals(meshNames(apart.result()), meshNames(backApart.result()));

        ImportSettings withoutShelf = on.withSelection(
                ImportSelection.ALL.withItem(ImportedKind.MESH, "Shelf", false, meshNames(apart.result())));
        assertSame(
                combined.result(),
                ModelImport.rescan(combined, withoutShelf).result(),
                "a part unticked before combining is in the combined row");
        assertSameAs(asTheCacheMakesIt(file, withoutShelf), combined.result());

        ImportSettings apartWithoutShelf = withoutShelf.withMeshesCombined(CombineMeshes.NONE);
        assertSame(
                apart.result(),
                ModelImport.rescan(apart, apartWithoutShelf).result(),
                "picking parts that are not combined changes nothing converted");
    }

    /**
     * With a height to fit, switching combining converts again: the height is measured on what is combined. Picking
     * parts does not: the combined mesh is the same whatever is ticked.
     */
    @Test
    void switchingCombiningWithAHeightToFitConvertsAgain() throws IOException {
        File file = writeGroundPartShelf().toFile();
        ImportSettings fitted = new ImportSettings(1f, false, true, false, 1.5f);
        ModelImport.Scan apart = ModelImport.scan(file, fitted);
        ImportSettings on = fitted.withMeshesCombined(CombineMeshes.ALL);
        ModelImport.Scan combined = ModelImport.rescan(apart, on);

        assertNotSame(apart.converted(), combined.converted());
        assertSameAs(asTheCacheMakesIt(file, on), combined.result());

        ImportSettings withoutGround = on.withSelection(
                on.selection().withItem(ImportedKind.MESH, "Ground", false, meshNames(combined.result())));
        assertSame(
                combined.result(), ModelImport.rescan(combined, withoutGround).result());
    }

    /**
     * Unticking the combined row leaves out every part in it, rather than combining the ones after the first into a
     * mesh no row showed: as separate assets, and in what a source's cache is made of.
     */
    @Test
    void untickingTheCombinedRowWritesNoneOfItsParts() throws IOException {
        File file = writeGroundPartShelf().toFile();
        ImportSettings on = new ImportSettings(1f, false, true, false, 0f).withMeshesCombined(CombineMeshes.ALL);
        ModelImport.Scan listed = ModelImport.scan(file, on);
        assertEquals(List.of("Ground", "Part"), meshNames(listed.result()), "Ground and Shelf listed as one row");

        ImportSettings unticked = on.withSelection(
                on.selection().withItem(ImportedKind.MESH, "Ground", false, meshNames(listed.result())));
        ModelImport.Scan written = ModelImport.rescan(listed, unticked);
        assertEquals(List.of("Ground", "Part"), meshNames(written.result()), "still one row, under the same name");
        assertEquals(
                List.of("Part"),
                meshNames(unticked.selection().apply(asTheCacheMakesIt(file, unticked), "model")),
                "a source's cache: nothing of the row");
        assertEquals(List.of("Part"), writtenMeshes(written, unticked.selection()), "as separate assets");
    }

    /**
     * A tick after the rows were listed writes what the rows showed: the rows are not listed again on a tick, so which
     * parts are combined cannot follow the ticks. Listed with every mesh unticked, then the combined row ticked: the
     * whole of it, not the first part alone. Listed after a part was unticked with combining off: that part is in the
     * combined row, and goes with it.
     */
    @Test
    void ticksAfterListingWriteWhatTheRowsShowed() throws IOException {
        File file = writeGroundPartShelf().toFile();
        ImportSettings on = new ImportSettings(1f, false, true, false, 0f).withMeshesCombined(CombineMeshes.ALL);

        ImportSettings noMeshes = on.withSelection(on.selection().withKind(ImportedKind.MESH, false));
        ModelImport.Scan listed = ModelImport.scan(file, noMeshes);
        assertEquals(List.of("Ground", "Part"), meshNames(listed.result()), "combined, though nothing is ticked");
        ImportSettings groundTicked = noMeshes.withSelection(
                noMeshes.selection().withItem(ImportedKind.MESH, "Ground", true, meshNames(listed.result())));
        ModelImport.Scan ticked = ModelImport.rescan(listed, groundTicked);
        assertSame(listed.result(), ticked.result());
        assertEquals(List.of("Ground"), writtenMeshes(ticked, groundTicked.selection()));
        List<Mesh> cached = groundTicked
                .selection()
                .apply(asTheCacheMakesIt(file, groundTicked), "model")
                .meshes();
        assertEquals(List.of("Ground"), cached.stream().map(Mesh::name).toList());
        assertEquals(6, cached.getFirst().submesh(0).vertexCount(), "Ground and Shelf");

        ImportSettings off = on.withMeshesCombined(CombineMeshes.NONE);
        ModelImport.Scan apart = ModelImport.scan(file, off);
        ImportSettings withoutShelf = off.withSelection(
                off.selection().withItem(ImportedKind.MESH, "Shelf", false, meshNames(apart.result())));
        ModelImport.Scan relisted = ModelImport.rescan(
                ModelImport.rescan(apart, withoutShelf), withoutShelf.withMeshesCombined(CombineMeshes.ALL));
        assertEquals(List.of("Ground", "Part"), meshNames(relisted.result()), "no Shelf row: it is in Ground's");
        assertEquals(
                List.of("Ground", "Part"),
                writtenMeshes(relisted, relisted.settings().selection()));
        assertEquals(6, relisted.result().meshes().getFirst().submesh(0).vertexCount());
    }

    /** The meshes {@code scan} writes as separate assets with {@code selection}, into a fresh folder. */
    private List<String> writtenMeshes(ModelImport.Scan scan, ImportSelection selection) throws IOException {
        List<ImportIssue> issues = new ArrayList<>();
        List<String> meshes = ModelImport.writeAssets(
                        scan,
                        selection,
                        Files.createTempDirectory(tempDir, "assets").toFile(),
                        ModelImport.OnConflict.KEEP_BOTH,
                        File::getAbsolutePath,
                        issues)
                .stream()
                .filter(one -> one.kind() == ImportedKind.MESH)
                .map(ModelImport.Written::name)
                .toList();
        assertTrue(
                issues.stream().noneMatch(issue -> issue.severity() == ImportIssue.Severity.ERROR),
                "issues: " + issues);
        return meshes;
    }

    /** The scale and the facing are part of converting: switching either in the dialog converts the file again. */
    @Test
    void switchingScaleOrFacingConvertsAgain() throws IOException {
        File file = writeGroundPartShelf().toFile();
        ImportSettings on = new ImportSettings(1f, false, true, false, 0f).withMeshesCombined(CombineMeshes.ALL);
        ModelImport.Scan listed = ModelImport.scan(file, on);

        ImportSettings doubled = on.withScale(2f);
        ModelImport.Scan scaled = ModelImport.rescan(listed, doubled);
        assertNotSame(listed.converted(), scaled.converted());
        assertSameAs(asTheCacheMakesIt(file, doubled), scaled.result());
        float[] before = listed.result().meshes().getFirst().submesh(0).positions();
        float[] after = scaled.result().meshes().getFirst().submesh(0).positions();
        for (int i = 0; i < before.length; i++) {
            assertEquals(before[i] * 2f, after[i], 1e-5f, "position " + i);
        }

        ImportSettings turned = on.withRotateY180(!on.rotateY180());
        ModelImport.Scan facing = ModelImport.rescan(listed, turned);
        assertNotSame(listed.converted(), facing.converted());
        assertSameAs(asTheCacheMakesIt(file, turned), facing.result());
    }

    /** What a source's cache is written from: {@code SourceCache.parse} converts as the dialog does. */
    private static ImportResult asTheCacheMakesIt(File file, ImportSettings settings) {
        return ModelImport.scan(file, settings).result();
    }

    private static List<String> meshNames(ImportResult result) {
        return result.meshes().stream().map(Mesh::name).toList();
    }

    /** The same meshes, where the same vertices are, the same materials, and the same said about them. */
    private static void assertSameAs(ImportResult expected, ImportResult actual) {
        assertSameAs(expected, actual, "");
    }

    private static void assertSameAs(ImportResult expected, ImportResult actual, String what) {
        assertEquals(meshNames(expected), meshNames(actual), what);
        for (int i = 0; i < expected.meshes().size(); i++) {
            Mesh want = expected.meshes().get(i);
            Mesh got = actual.meshes().get(i);
            assertEquals(want.submeshCount(), got.submeshCount(), what);
            for (int s = 0; s < want.submeshCount(); s++) {
                assertArrayEquals(want.submesh(s).positions(), got.submesh(s).positions(), what);
                assertArrayEquals(want.submesh(s).indices(), got.submesh(s).indices(), what);
            }
        }
        assertEquals(expected.meshMaterials(), actual.meshMaterials(), what);
        assertEquals(
                expected.issues().stream().map(ImportIssue::message).toList(),
                actual.issues().stream().map(ImportIssue::message).toList());
    }

    /**
     * A house exported a part at a time: tiles under Roof, bricks under Walls, and a Door group inside Walls, under one
     * House node; a lamp and a post under none. Every mesh is the same unit triangle.
     */
    private Path writeHouse() throws IOException {
        return writeHouse(json -> json);
    }

    private Path writeHouse(UnaryOperator<String> edit) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0);
        buffer.putShort((short) 0).putShort((short) 1).putShort((short) 2).putShort((short) 0);
        String json =
                """
                {
                  "asset": {"version": "2.0"},
                  "scene": 0,
                  "scenes": [{"nodes": [0, 10, 11]}],
                  "nodes": [
                    {"name": "House", "children": [1, 4]},
                    {"name": "Roof", "children": [2, 3]},
                    {"name": "Tile", "mesh": 0, "translation": [0, 3, 0]},
                    {"name": "Tile.001", "mesh": 0, "translation": [1, 3, 0]},
                    {"name": "Walls", "children": [5, 6, 7]},
                    {"name": "Brick", "mesh": 0},
                    {"name": "Brick.001", "mesh": 0, "translation": [2, 0, 0]},
                    {"name": "Door", "children": [8, 9]},
                    {"name": "Handle", "mesh": 0},
                    {"name": "Hinge", "mesh": 0},
                    {"name": "Lamp", "mesh": 0, "translation": [5, 0, 0]},
                    {"name": "Post", "mesh": 0, "translation": [6, 0, 0]}
                  ],
                  "meshes": [{"primitives": [{"attributes": {"POSITION": 0}, "indices": 1, "material": 0}]}],
                  "materials": [{"name": "Stone"}],
                  "accessors": [
                    {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3",
                     "min": [0, 0, 0], "max": [1, 1, 0]},
                    {"bufferView": 1, "componentType": 5123, "count": 3, "type": "SCALAR"}
                  ],
                  "bufferViews": [
                    {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 36, "byteLength": 6}
                  ],
                  "buffers": [{"byteLength": 44, "uri": "data:application/octet-stream;base64,$B64$"}]
                }
                """
                        .replace("$B64$", Base64.getEncoder().encodeToString(buffer.array()));
        Path file = tempDir.resolve("house.gltf");
        Files.writeString(file, edit.apply(json));
        return file;
    }

    /**
     * Each mesh knows the node it sits under, by index, by name, by the names down to it, and the group that node is
     * in. A node with no name is called by its index.
     */
    @Test
    void meshesKnowTheGroupTheySitIn() throws IOException {
        ImportResult result =
                new GltfImporter().importModel(writeHouse().toFile(), new ImportSettings(1f, false, true, false, 0f));

        assertTrue(result.success(), "issues: " + result.issues());
        MeshGroup house = MeshGroup.of(0, "House", MeshGroup.ROOT);
        MeshGroup walls = MeshGroup.of(4, "Walls", house);
        assertEquals(MeshGroup.of(1, "Roof", house), result.groupOf("Tile"));
        assertEquals(MeshGroup.of(1, "Roof", house), result.groupOf("Tile.001"));
        assertEquals(walls, result.groupOf("Brick.001"));
        assertEquals(MeshGroup.of(7, "Door", walls), result.groupOf("Hinge"));
        assertEquals("House / Walls / Door", result.groupOf("Hinge").path());
        assertEquals(MeshGroup.ROOT, result.groupOf("Lamp"));

        ImportResult unnamed = new GltfImporter()
                .importModel(
                        writeHouse(json -> mustReplace(json, "{\"name\": \"Walls\", ", "{"))
                                .toFile(),
                        new ImportSettings(1f, false, true, false, 0f));
        assertEquals("House / node_4 / Door", unnamed.groupOf("Hinge").path());
        assertEquals(
                Map.of(
                        "Tile", "House / Roof",
                        "Tile.001", "House / Roof",
                        "Brick", "House / Walls",
                        "Brick.001", "House / Walls",
                        "Handle", "House / Walls / Door",
                        "Hinge", "House / Walls / Door"),
                ModelImport.groupPaths(result));
    }

    /**
     * By group: the tiles, the bricks and the door's parts each a mesh named after their node, the door's apart from
     * the walls it is inside, the lamp and the post one mesh named after the lamp; every part where the file puts it,
     * and each merged group in the group its node was in.
     */
    @Test
    void combiningByGroupMergesEachNodesMeshes() throws IOException {
        File file = writeHouse().toFile();
        ImportSettings byGroup =
                new ImportSettings(1f, false, true, false, 0f).withMeshesCombined(CombineMeshes.BY_GROUP);
        ImportResult combined = new GltfImporter().importModel(file, byGroup);

        assertTrue(combined.success(), "issues: " + combined.issues());
        assertEquals(List.of("Roof", "Walls", "Door", "Lamp"), meshNames(combined));
        for (Mesh mesh : combined.meshes()) {
            assertEquals(6, mesh.submesh(0).vertexCount(), mesh.name() + ": two parts");
        }
        float[] roof = combined.meshes().getFirst().submesh(0).positions();
        assertEquals(1f, roof[9], EPS, "the second tile one along");
        assertEquals(3f, roof[10], EPS, "and three up");
        assertEquals(6f, combined.meshes().get(3).submesh(0).positions()[9], EPS, "the post, beside the lamp");
        assertEquals(
                Map.of("Roof", "House", "Walls", "House", "Door", "House / Walls"), ModelImport.groupPaths(combined));

        ModelImport.Scan scanned = ModelImport.scan(file, byGroup);
        assertSameAs(combined, scanned.result());
        assertEquals(ModelImport.groupPaths(combined), scanned.meshGroupPaths());

        ImportResult all = new GltfImporter()
                .importModel(
                        file, new ImportSettings(1f, false, true, false, 0f).withMeshesCombined(CombineMeshes.ALL));
        assertEquals(List.of("Tile"), meshNames(all));
        assertEquals(24, all.meshes().getFirst().submesh(0).vertexCount(), "all eight");
        assertEquals(Map.of(), ModelImport.groupPaths(all), "one mesh across every group is in none");
    }

    /** Fit Height measures what will be built: combined, the whole scene is fitted, not its tallest part. */
    @Test
    void fitHeightWithCombiningFitsTheWholeScene() throws IOException {
        Path file = writeTestGltf(json -> {
            String edited = mustReplace(json, SKIN, "");
            edited = mustReplace(
                    edited,
                    SKINNED_NODE,
                    "{\"name\": \"Ground\", \"mesh\": 1},\n"
                            + "{\"name\": \"Roof\", \"translation\": [0, 2, 0], \"mesh\": 1}");
            edited = mustReplace(edited, "\"scenes\": [{\"nodes\": [0, 2]}]", "\"scenes\": [{\"nodes\": [0, 2, 3]}]");
            return mustReplace(
                    edited,
                    "}]}],\n  \"animations\"",
                    "}]},\n  {\"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"indices\": 3}]}],\n  \"animations\"");
        });
        ImportSettings fitted = new ImportSettings(1f, false, true, false, 1.5f);
        ImportResult apart = new GltfImporter().importModel(file.toFile(), fitted);
        ImportResult combined =
                new GltfImporter().importModel(file.toFile(), fitted.withMeshesCombined(CombineMeshes.ALL));

        assertTrue(combined.success(), "issues: " + combined.issues());
        assertEquals(1.5f, PrefabBuilder.measureHeight(apart.meshes().getFirst()), EPS, "apart, each part");
        assertEquals(1, combined.meshes().size());
        assertEquals(1.5f, PrefabBuilder.measureHeight(combined.meshes().getFirst()), EPS, "combined, the scene");
    }

    /**
     * By group, the scene is fitted as a whole too, though it comes out as several meshes: the roof's tiles three up
     * and the walls on the ground are one house as tall as asked, not a house whose tallest group is.
     */
    @Test
    void fitHeightByGroupFitsTheWholeScene() throws IOException {
        File file = writeHouse().toFile();
        ImportSettings fitted = new ImportSettings(1f, false, true, false, 1.5f);
        ImportResult apart = new GltfImporter().importModel(file, fitted);
        ImportResult byGroup = new GltfImporter().importModel(file, fitted.withMeshesCombined(CombineMeshes.BY_GROUP));

        assertTrue(byGroup.success(), "issues: " + byGroup.issues());
        assertEquals(1.5f, PrefabBuilder.measureHeight(apart.meshes().getFirst()), EPS, "apart, each part");
        assertEquals(4, byGroup.meshes().size());
        assertEquals(1.5f, PrefabBuilder.measureHeightTogether(byGroup.meshes()), EPS, "by group, the house");
        assertEquals(
                1.5f / 4,
                PrefabBuilder.measureHeight(byGroup.meshes().get(1)),
                EPS,
                "the walls a quarter of it, as in the file");
    }

    /** No skin and nothing animated is still what it always was: a static model with no skeleton. */
    @Test
    void aFileWithNoSkinAndNothingAnimatedIsStatic() throws IOException {
        Path file = writeTestGltf(json -> mustReplace(
                mustReplace(mustReplace(json, SKIN, ""), SKINNED_NODE, "{\"name\": \"MeshNode\", \"mesh\": 0}"),
                "\"channels\": [{\"sampler\": 0, \"target\": {\"node\": 1, \"path\": \"rotation\"}}]",
                "\"channels\": []"));
        ImportResult result =
                new GltfImporter().importModel(file.toFile(), new ImportSettings(1f, false, true, false, 0f));

        assertTrue(result.success(), "issues: " + result.issues());
        assertNull(result.skeleton());
        assertEquals(1, result.meshes().size());
        assertFalse(result.meshes().get(0).isSkinned());
        assertTrue(result.issues().stream().anyMatch(issue -> issue.code().equals("no_skin")));
    }

    /**
     * A node scaled by -1 (Blender's mirror) is baked into the vertices, and its faces are turned back round with it:
     * left as wound, every face would show its back where it faces out, culled one-sided and lit from behind two-sided.
     */
    @Test
    void aMirroredNodesFacesStillFaceOutwards() throws IOException {
        for (String scale : new String[] {"[1, 1, 1]", "[-1, 1, 1]", "[-1, -1, 1]"}) {
            Path file = writeTestGltf(json -> mustReplace(
                    mustReplace(
                            mustReplace(json, SKIN, ""),
                            SKINNED_NODE,
                            "{\"name\": \"MeshNode\", \"mesh\": 0, \"scale\": " + scale + "}"),
                    "\"channels\": [{\"sampler\": 0, \"target\": {\"node\": 1, \"path\": \"rotation\"}}]",
                    "\"channels\": []"));
            ImportResult result =
                    new GltfImporter().importModel(file.toFile(), new ImportSettings(1f, false, true, false, 0f));

            assertTrue(result.success(), "issues: " + result.issues());
            SubMesh triangle = result.meshes().get(0).submesh(0);
            float[] p = triangle.positions();
            int[] at = triangle.indices();
            Vector3f a = new Vector3f(p[at[0] * 3], p[at[0] * 3 + 1], p[at[0] * 3 + 2]);
            Vector3f ab = new Vector3f(p[at[1] * 3], p[at[1] * 3 + 1], p[at[1] * 3 + 2]).sub(a);
            Vector3f ac = new Vector3f(p[at[2] * 3], p[at[2] * 3 + 1], p[at[2] * 3 + 2]).sub(a);
            Vector3f wound = ab.cross(ac);
            float[] n = triangle.normals();
            assertTrue(
                    wound.dot(n[0], n[1], n[2]) > 0f,
                    "scale " + scale + ": wound towards " + wound + ", the normal is " + n[0] + ", " + n[1] + ", "
                            + n[2]);
        }
    }

    /**
     * The scale goes through the rig; the facing goes on the root.
     *
     * <p>This once asserted the opposite about the scale (the root joint carried it, non-root locals untouched), and
     * that bake made every length downstream a conversion away from meaning anything: a bone eighteen exporter units
     * long beside a collider radius in blocks. Unreal's {@code ImportUniformScale} goes into the geometry and the
     * skeleton, which is why a UE skeleton's bones are in centimetres rather than a hundred on a scaled root. The
     * facing stays on the root: a rotation is only meaningful once, at the top.
     */
    @Test
    void bakesScaleThroughTheRigAndFacingIntoTheRootJoint() throws IOException {
        ImportResult result =
                new GltfImporter().importModel(writeTestGltf().toFile(), new ImportSettings(2f, true, true, false, 0f));

        assertTrue(result.success(), "issues: " + result.issues());
        LocalPose bind = new LocalPose(2);
        result.skeleton().copyBindPoseTo(bind);

        Vector3f scale = new Vector3f();
        bind.getScale(0, scale);
        assertEquals(1f, scale.x, EPS, "no scale is left on the root joint");

        Quaternionf rotation = new Quaternionf();
        bind.getRotation(0, rotation);
        assertEquals(1f, Math.abs(rotation.y), 1e-4); // ~180 deg around Y
        assertEquals(0f, Math.abs(rotation.w), 1e-4);

        Vector3f childT = new Vector3f();
        bind.getTranslation(1, childT);
        assertEquals(2f, childT.y, EPS, "a non-root bone is a real distance, doubled");
    }

    /**
     * The fit is the scale, worked out from the model instead of typed.
     *
     * <p>Unity's Scale Factor and Unreal's {@code ImportUniformScale} are a number the author has to know; glTF carries
     * no unit convention, so for most files they do not. Asked for a height instead, the importer measures what it
     * converted and converts it again at the factor that lands on it — reaching the geometry, not just the skeleton,
     * which is what the second assertion is for.
     */
    @Test
    void fitsTheModelToAHeightInBlocks() throws IOException {
        var file = writeTestGltf().toFile();
        ImportResult raw = new GltfImporter().importModel(file, new ImportSettings(1f, false, true, false, 0f));
        assertTrue(raw.success(), "issues: " + raw.issues());
        float rawHeight = height(raw);
        assertTrue(rawHeight > EPS, "the fixture has to have some height to fit: " + rawHeight);

        ImportResult fitted = new GltfImporter().importModel(file, new ImportSettings(1f, false, true, false, 4f));
        assertTrue(fitted.success(), "issues: " + fitted.issues());

        // the geometry itself, because the fit reaches it now
        assertEquals(4f, height(fitted), 1e-3f, "the mesh is brought to the asked-for height");
        // …and the rig with it, nothing left on the root. A fit that moved the vertices and left the bind pose behind
        // is a model at the right size whose skinning is eighty times out: a collapsed mess, not a wrong number.
        LocalPose bind = new LocalPose(fitted.skeleton().jointCount());
        fitted.skeleton().copyBindPoseTo(bind);
        Vector3f scale = new Vector3f();
        bind.getScale(0, scale);
        assertEquals(1f, scale.y, 1e-4f, "and no scale is left on the root joint");

        LocalPose raw2 = new LocalPose(raw.skeleton().jointCount());
        raw.skeleton().copyBindPoseTo(raw2);
        Vector3f before = new Vector3f();
        Vector3f after = new Vector3f();
        raw2.getTranslation(1, before);
        bind.getTranslation(1, after);
        assertEquals(before.y * (4f / rawHeight), after.y, 1e-3f, "the bind pose is scaled by the same factor");
    }

    /** The tallest converted mesh, in whatever units it came out in. */
    private static float height(ImportResult result) {
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (var mesh : result.meshes()) {
            for (int s = 0; s < mesh.submeshCount(); s++) {
                float[] positions = mesh.submesh(s).positions();
                for (int i = 1; i < positions.length; i += 3) {
                    min = Math.min(min, positions[i]);
                    max = Math.max(max, positions[i]);
                }
            }
        }
        return max > min ? max - min : 0f;
    }

    /**
     * A game rig: {@code IK} sits at the top level beside {@code Root}, carries no skin weight and
     * is animated in every clip, as IK targets are. The character's travel is Root's.
     *
     * <p>Under the rule this replaced, the IK target made the animated joints "not one hierarchy" and no clip of such a
     * rig ever got its root motion — silently.
     */
    private Path writeIkRigGltf() throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(352).order(ByteOrder.LITTLE_ENDIAN);
        // positions @0
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0);
        // JOINTS_0 @36: every vertex on skin joint 2 (Child) — IK (0) and Root (1) carry nothing
        buffer.put(new byte[] {2, 0, 0, 0, 2, 0, 0, 0, 2, 0, 0, 0});
        // WEIGHTS_0 @48
        for (int v = 0; v < 3; v++) {
            buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        }
        // indices @96 + padding
        buffer.putShort((short) 0).putShort((short) 1).putShort((short) 2).putShort((short) 0);
        // inverse bind @104: three identities
        for (int j = 0; j < 3; j++) {
            buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
            buffer.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
            buffer.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
            buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        }
        // animation input @296: 0, 1
        buffer.putFloat(0).putFloat(1);
        // Root translation @304: (0,0,0) -> (2,0,0)
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(2).putFloat(0).putFloat(0);
        // IK translation @328: (0,0,0) -> (0,0,5) — a target that flies about, as they do
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(5);

        String b64 = Base64.getEncoder().encodeToString(buffer.array());
        String json =
                """
                {
                  "asset": {"version": "2.0"},
                  "scene": 0,
                  "scenes": [{"nodes": [0, 1, 3]}],
                  "nodes": [
                    {"name": "IK"},
                    {"name": "Root", "children": [2]},
                    {"name": "Child", "translation": [0, 1, 0]},
                    {"name": "MeshNode", "mesh": 0, "skin": 0}
                  ],
                  "skins": [{"joints": [0, 1, 2], "inverseBindMatrices": 4}],
                  "meshes": [{"primitives": [{
                    "attributes": {"POSITION": 0, "JOINTS_0": 1, "WEIGHTS_0": 2},
                    "indices": 3
                  }]}],
                  "animations": [{
                    "name": "lunge",
                    "channels": [
                      {"sampler": 0, "target": {"node": 1, "path": "translation"}},
                      {"sampler": 1, "target": {"node": 0, "path": "translation"}}
                    ],
                    "samplers": [
                      {"input": 5, "interpolation": "LINEAR", "output": 6},
                      {"input": 5, "interpolation": "LINEAR", "output": 7}
                    ]
                  }],
                  "accessors": [
                    {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3",
                     "min": [0, 0, 0], "max": [1, 1, 0]},
                    {"bufferView": 1, "componentType": 5121, "count": 3, "type": "VEC4"},
                    {"bufferView": 2, "componentType": 5126, "count": 3, "type": "VEC4"},
                    {"bufferView": 3, "componentType": 5123, "count": 3, "type": "SCALAR"},
                    {"bufferView": 4, "componentType": 5126, "count": 3, "type": "MAT4"},
                    {"bufferView": 5, "componentType": 5126, "count": 2, "type": "SCALAR",
                     "min": [0], "max": [1]},
                    {"bufferView": 6, "componentType": 5126, "count": 2, "type": "VEC3"},
                    {"bufferView": 7, "componentType": 5126, "count": 2, "type": "VEC3"}
                  ],
                  "bufferViews": [
                    {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 36, "byteLength": 12},
                    {"buffer": 0, "byteOffset": 48, "byteLength": 48},
                    {"buffer": 0, "byteOffset": 96, "byteLength": 6},
                    {"buffer": 0, "byteOffset": 104, "byteLength": 192},
                    {"buffer": 0, "byteOffset": 296, "byteLength": 8},
                    {"buffer": 0, "byteOffset": 304, "byteLength": 24},
                    {"buffer": 0, "byteOffset": 328, "byteLength": 24}
                  ],
                  "buffers": [{"byteLength": 352, "uri": "data:application/octet-stream;base64,$B64$"}]
                }
                """
                        .replace("$B64$", b64);
        Path file = tempDir.resolve("ik_rig.gltf");
        Files.writeString(file, json);
        return file;
    }

    @Test
    void anIkTargetBesideTheRootDoesNotStopTheRootsTravelBeingExtracted() throws IOException {
        ImportResult result = new GltfImporter()
                .importModel(writeIkRigGltf().toFile(), new ImportSettings(1f, false, false, true, 0f));
        assertTrue(result.success(), "issues: " + result.issues());
        assertEquals(1, result.clips().size());
        var clip = result.clips().get(0);
        assertNotNull(clip.rootMotion(), "the lunge has root motion");
        assertEquals(
                "Root",
                clip.rootMotion().jointName(),
                "from the joint that heads the weighted hierarchy, not the IK target");
        Vector3f travel = clip.rootMotion().deltaBetween(0f, 1f, false, new Vector3f());
        assertEquals(2f, travel.x, 1e-4f, "Root's two units, not the target's five");
        assertEquals(0f, travel.z, 1e-4f);
    }

    /**
     * A Blender export: the armature object is itself a joint above the real root, and one clip
     * gives it a static rotation channel. It heads the whole weighted hierarchy, so a rule that
     * looked only at that would pick it — and having no translation, lift nothing.
     */
    private Path writeArmatureRigGltf() throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(448).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0);
        // JOINTS_0 @36: every vertex on skin joint 3 (Child)
        buffer.put(new byte[] {3, 0, 0, 0, 3, 0, 0, 0, 3, 0, 0, 0});
        for (int v = 0; v < 3; v++) {
            buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        }
        buffer.putShort((short) 0).putShort((short) 1).putShort((short) 2).putShort((short) 0);
        // inverse bind @104: four identities
        for (int j = 0; j < 4; j++) {
            buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
            buffer.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
            buffer.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
            buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        }
        // input @360
        buffer.putFloat(0).putFloat(1);
        // Root translation @368: (0,0,0) -> (2,0,0)
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(2).putFloat(0).putFloat(0);
        // IK translation @392
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(5);
        // Armature rotation @416: identity, identity — a channel that turns nothing
        buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1);

        String b64 = Base64.getEncoder().encodeToString(buffer.array());
        String json =
                """
                {
                  "asset": {"version": "2.0"},
                  "scene": 0,
                  "scenes": [{"nodes": [0, 4]}],
                  "nodes": [
                    {"name": "Armature", "children": [1, 2]},
                    {"name": "IK"},
                    {"name": "Root", "children": [3]},
                    {"name": "Child", "translation": [0, 1, 0]},
                    {"name": "MeshNode", "mesh": 0, "skin": 0}
                  ],
                  "skins": [{"joints": [0, 1, 2, 3], "inverseBindMatrices": 4}],
                  "meshes": [{"primitives": [{
                    "attributes": {"POSITION": 0, "JOINTS_0": 1, "WEIGHTS_0": 2},
                    "indices": 3
                  }]}],
                  "animations": [{
                    "name": "lunge",
                    "channels": [
                      {"sampler": 0, "target": {"node": 2, "path": "translation"}},
                      {"sampler": 1, "target": {"node": 1, "path": "translation"}},
                      {"sampler": 2, "target": {"node": 0, "path": "rotation"}}
                    ],
                    "samplers": [
                      {"input": 5, "interpolation": "LINEAR", "output": 6},
                      {"input": 5, "interpolation": "LINEAR", "output": 7},
                      {"input": 5, "interpolation": "LINEAR", "output": 8}
                    ]
                  }],
                  "accessors": [
                    {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3",
                     "min": [0, 0, 0], "max": [1, 1, 0]},
                    {"bufferView": 1, "componentType": 5121, "count": 3, "type": "VEC4"},
                    {"bufferView": 2, "componentType": 5126, "count": 3, "type": "VEC4"},
                    {"bufferView": 3, "componentType": 5123, "count": 3, "type": "SCALAR"},
                    {"bufferView": 4, "componentType": 5126, "count": 4, "type": "MAT4"},
                    {"bufferView": 5, "componentType": 5126, "count": 2, "type": "SCALAR",
                     "min": [0], "max": [1]},
                    {"bufferView": 6, "componentType": 5126, "count": 2, "type": "VEC3"},
                    {"bufferView": 7, "componentType": 5126, "count": 2, "type": "VEC3"},
                    {"bufferView": 8, "componentType": 5126, "count": 2, "type": "VEC4"}
                  ],
                  "bufferViews": [
                    {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 36, "byteLength": 12},
                    {"buffer": 0, "byteOffset": 48, "byteLength": 48},
                    {"buffer": 0, "byteOffset": 96, "byteLength": 6},
                    {"buffer": 0, "byteOffset": 104, "byteLength": 256},
                    {"buffer": 0, "byteOffset": 360, "byteLength": 8},
                    {"buffer": 0, "byteOffset": 368, "byteLength": 24},
                    {"buffer": 0, "byteOffset": 392, "byteLength": 24},
                    {"buffer": 0, "byteOffset": 416, "byteLength": 32}
                  ],
                  "buffers": [{"byteLength": 448, "uri": "data:application/octet-stream;base64,$B64$"}]
                }
                """
                        .replace("$B64$", b64);
        Path file = tempDir.resolve("armature_rig.gltf");
        Files.writeString(file, json);
        return file;
    }

    @Test
    void anArmatureJointAboveTheRootWithOnlyARotationDoesNotTakeTheRootsPlace() throws IOException {
        ImportResult result = new GltfImporter()
                .importModel(writeArmatureRigGltf().toFile(), new ImportSettings(1f, false, false, true, 0f));
        assertTrue(result.success(), "issues: " + result.issues());
        var clip = result.clips().get(0);
        assertNotNull(clip.rootMotion(), "the lunge has root motion");
        assertEquals(
                "Root",
                clip.rootMotion().jointName(),
                "from the joint the clip moves, not the armature it merely turns — which has no travel to lift");
        assertEquals(2f, clip.rootMotion().deltaBetween(0f, 1f, false, new Vector3f()).x, 1e-4f);
    }

    private static final String TURN_ON_CHILD = "\"target\": {\"node\": 1, \"path\": \"rotation\"}";
    private static final String TURN_ON_ROOT = "\"target\": {\"node\": 0, \"path\": \"rotation\"}";

    /** The fixture with its turn on Root, the top of the skin. */
    private Path rootTurning() throws IOException {
        return writeTestGltf(json -> mustReplace(json, TURN_ON_CHILD, TURN_ON_ROOT));
    }

    /**
     * The same under an armature object, node 3, as Blender exports one: {@code armature} is the rest of its JSON
     * after its name and children, and {@code edit} anything more.
     */
    private Path rootTurningUnder(String armature, UnaryOperator<String> edit) throws IOException {
        return writeTestGltf(json -> edit.apply(mustReplace(
                mustReplace(
                        mustReplace(json, TURN_ON_CHILD, TURN_ON_ROOT),
                        "\"scenes\": [{\"nodes\": [0, 2]}]",
                        "\"scenes\": [{\"nodes\": [3, 2]}]"),
                SKINNED_NODE,
                SKINNED_NODE + ",\n{\"name\": \"Armature\", \"children\": [0]" + armature + "}")));
    }

    private static LocalPose sampled(ImportResult result, float time) {
        LocalPose pose = new LocalPose(result.skeleton().jointCount());
        result.skeleton().copyBindPoseTo(pose);
        Clip clip = result.clips().get(0);
        clip.sample(time, ClipBinding.bind(clip, result.skeleton()), pose, new SampleCursors(clip));
        return pose;
    }

    /**
     * A rig exported from Blender has the armature object over its root bone; one written without it (the built-in
     * player's) starts at the root. Both are the same skeleton, and a take from either keys the same root. With the
     * armature object made a joint, the import's turn went onto it instead of the root, and a take from one file
     * turned a body from the other round.
     */
    @Test
    void anArmatureObjectOverTheRootIsNotAJoint() throws IOException {
        ImportResult bare = new GltfImporter().importModel(rootTurning().toFile(), ImportSettings.DEFAULT);
        ImportResult wrapped = new GltfImporter()
                .importModel(rootTurningUnder("", json -> json).toFile(), ImportSettings.DEFAULT);
        assertTrue(bare.success(), "issues: " + bare.issues());
        assertTrue(wrapped.success(), "issues: " + wrapped.issues());

        assertEquals(2, wrapped.skeleton().jointCount());
        assertEquals(-1, wrapped.skeleton().indexOf("Armature"));
        assertEquals(0, wrapped.skeleton().indexOf("Root"));
        for (float time : new float[] {0f, 0.5f, 1f}) {
            LocalPose a = sampled(bare, time), b = sampled(wrapped, time);
            for (int joint = 0; joint < 2; joint++) {
                Quaternionf qa = a.getRotation(joint, new Quaternionf()), qb = b.getRotation(joint, new Quaternionf());
                assertEquals(1f, Math.abs(qa.dot(qb)), EPS, "joint " + joint + " at " + time + ": " + qa + " vs " + qb);
                assertTrue(
                        a.getTranslation(joint, new Vector3f()).equals(b.getTranslation(joint, new Vector3f()), EPS),
                        "joint " + joint + " at " + time);
            }
        }
    }

    /**
     * Mixamo's Armature turns and scales what is under it. Folded into the root, in its bind pose and every key, the
     * rig is drawn where the file puts it, posed and at rest, with no joint for it.
     */
    @Test
    void aTurnedScaledArmatureIsFoldedIntoTheRoot() throws IOException {
        Path file = rootTurningUnder(
                ", \"translation\": [0, 0, 2], \"rotation\": [-0.70710677, 0, 0, 0.70710677],"
                        + " \"scale\": [0.01, 0.01, 0.01]",
                json -> json);
        ImportResult result =
                new GltfImporter().importModel(file.toFile(), new ImportSettings(1f, false, true, false, 0f));
        assertTrue(result.success(), "issues: " + result.issues());
        assertEquals(-1, result.skeleton().indexOf("Armature"));

        Matrix4f armature =
                new Matrix4f().translate(0, 0, 2).rotateX((float) -Math.PI / 2).scale(0.01f);
        int child = result.skeleton().indexOf("Child");
        // the clip loops, so its end is its start; halfway, its two keys' blend is exactly half the turn
        for (float time : new float[] {0f, 0.5f}) {
            ModelPose model = new ModelPose(2);
            model.computeFrom(result.skeleton(), sampled(result, time));
            Matrix4f expected =
                    new Matrix4f(armature).rotateZ((float) Math.PI / 2 * time).translate(0, 1, 0);
            Vector3f at = model.matrix(child).getTranslation(new Vector3f());
            assertTrue(at.equals(expected.getTranslation(new Vector3f()), EPS), time + ": " + at);
        }
        // and the skin draws where glTF does: the joint's global, armature included, times the inverse bind
        ModelPose bind = new ModelPose(2);
        LocalPose rest = new LocalPose(2);
        result.skeleton().copyBindPoseTo(rest);
        bind.computeFrom(result.skeleton(), rest);
        Mesh mesh = result.meshes().get(0);
        Vector3f vertex =
                new Matrix4f(bind.matrix(child)).mul(mesh.inverseBind(1)).transformPosition(new Vector3f(0, 1, 0));
        assertTrue(vertex.equals(armature.transformPosition(new Vector3f(0, 1, 0)), EPS), "" + vertex);
    }

    /** Roots side by side under one node have it as their one root, the node made a joint. */
    @Test
    void rootsSideBySideShareTheirParentAsTheRoot() throws IOException {
        Path file = rootTurningUnder(
                "",
                json -> mustReplace(
                        mustReplace(json, "\"children\": [0]}", "\"children\": [0, 4]},\n{\"name\": \"Other\"}"),
                        "\"skins\": [{\"joints\": [0, 1], \"inverseBindMatrices\": 4}]",
                        "\"skins\": [{\"joints\": [0, 1, 4]}]"));
        ImportResult result =
                new GltfImporter().importModel(file.toFile(), new ImportSettings(1f, false, true, false, 0f));
        assertTrue(result.success(), "issues: " + result.issues());
        assertEquals(0, result.skeleton().indexOf("Armature"));
        assertEquals(
                0, result.skeleton().joint(result.skeleton().indexOf("Root")).parent());
        assertEquals(
                0, result.skeleton().joint(result.skeleton().indexOf("Other")).parent());
    }

    /** A mesh on the armature object beside the bones is the model's and stays, still; one beside it is the scene. */
    @Test
    void aMeshUnderTheArmatureBesideTheBonesStays() throws IOException {
        Path file = rootTurningUnder(
                "",
                json -> mustReplace(
                        mustReplace(
                                json,
                                "\"children\": [0]}",
                                "\"children\": [0, 4]},\n{\"name\": \"Prop\", \"mesh\": 1}"),
                        "}]}],\n  \"animations\"",
                        "}]},\n  {\"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"indices\": 3}]}],\n  \"animations\""));
        ImportResult result =
                new GltfImporter().importModel(file.toFile(), new ImportSettings(1f, false, true, false, 0f));
        assertTrue(result.success(), "issues: " + result.issues());
        Mesh prop = result.meshes().stream()
                .filter(mesh -> mesh.name().equals("Prop"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Prop left out: " + result.issues()));
        assertFalse(prop.isSkinned(), "nothing moves it");
    }

    /**
     * Blender's Always Sample Animations keys the armature object in every take, holding it where it stands: that is
     * left out without a word. A take that does move it says so: only where it stands is in the root.
     */
    @Test
    void aChannelOnTheArmatureObjectIsLeftOut() throws IOException {
        UnaryOperator<String> held = json -> mustReplace(
                mustReplace(
                        mustReplace(
                                mustReplace(
                                        json,
                                        "\"channels\": [{\"sampler\": 0, ",
                                        "\"channels\": [{\"sampler\": 1, \"target\": {\"node\": 3, \"path\": "
                                                + "\"rotation\"}}, {\"sampler\": 0, "),
                                "\"samplers\": [{\"input\": 5, \"interpolation\": \"LINEAR\", \"output\": 6}]",
                                "\"samplers\": [{\"input\": 5, \"interpolation\": \"LINEAR\", \"output\": 6},"
                                        + " {\"input\": 7, \"interpolation\": \"LINEAR\", \"output\": 8}]"),
                        "{\"bufferView\": 6, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC4\"}",
                        "{\"bufferView\": 6, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC4\"},"
                                + " {\"bufferView\": 7, \"componentType\": 5126, \"count\": 1, \"type\": \"SCALAR\","
                                + " \"min\": [0], \"max\": [0]},"
                                + " {\"bufferView\": 8, \"componentType\": 5126, \"count\": 1, \"type\": \"VEC4\"}"),
                "{\"buffer\": 0, \"byteOffset\": 240, \"byteLength\": 32}",
                "{\"buffer\": 0, \"byteOffset\": 240, \"byteLength\": 32},"
                        + " {\"buffer\": 0, \"byteOffset\": 232, \"byteLength\": 4},"
                        + " {\"buffer\": 0, \"byteOffset\": 240, \"byteLength\": 16}");
        ImportResult still = new GltfImporter()
                .importModel(rootTurningUnder("", held).toFile(), new ImportSettings(1f, false, true, false, 0f));
        assertTrue(still.success(), "issues: " + still.issues());
        assertEquals(1, still.clips().get(0).trackCount(), "Root's turn alone");
        assertTrue(
                still.issues().stream().noneMatch(issue -> issue.code().startsWith("anim_")),
                "nothing to say: " + still.issues());

        UnaryOperator<String> turned = json -> mustReplace(
                json,
                "\"channels\": [{\"sampler\": 0, ",
                "\"channels\": [{\"sampler\": 0, \"target\": {\"node\": 3, \"path\": \"rotation\"}}, {\"sampler\": 0, ");
        ImportResult moving = new GltfImporter()
                .importModel(rootTurningUnder("", turned).toFile(), new ImportSettings(1f, false, true, false, 0f));
        assertTrue(moving.success(), "issues: " + moving.issues());
        assertEquals(1, moving.clips().get(0).trackCount());
        assertTrue(
                moving.issues().stream().anyMatch(issue -> issue.code().equals("anim_above_skeleton")),
                "" + moving.issues());
    }
}
