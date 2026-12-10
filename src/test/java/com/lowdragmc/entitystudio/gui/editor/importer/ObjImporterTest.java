package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinTextureSources;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An {@code .obj} on disk becoming assets — the whole importer, on real files.
 *
 * <p>Here rather than in {@code ObjParserTest} is everything the parser deliberately does not know: where the
 * material library and textures are, what the import settings do to the vertices, and — the point — that what comes
 * out has no joint table, so the renderer and the prefab builder both treat it as the static geometry it is.
 */
class ObjImporterTest {

    private static final float EPS = 1e-5f;

    private static final ImportSettings PLAIN = new ImportSettings(1f, false, false, false, 0f);

    private static Path write(Path dir, String name, String content) throws IOException {
        Path file = dir.resolve(name);
        Files.writeString(file, content);
        return file;
    }

    private static final String CUBE_FACE =
            """
            mtllib thing.mtl
            v 0 0 0
            v 2 0 0
            v 0 4 0
            v 2 4 0
            vt 0 0
            vt 1 0
            vt 0 1
            vt 1 1
            usemtl body
            f 1/1 2/2 4/4
            usemtl trim
            f 1/1 4/4 3/3
            """;

    private static final String MTL =
            """
            newmtl body
            Kd 1 0.5 0.25
            map_Kd skin.png

            newmtl trim
            Kd 1 1 1
            d 0.5
            """;

    @Test
    void anObjBecomesOneMeshWithNoSkeletonAtAll(@TempDir Path dir) throws IOException {
        Path obj = write(dir, "prop.obj", CUBE_FACE);
        write(dir, "thing.mtl", MTL);
        Files.write(dir.resolve("skin.png"), new byte[] {(byte) 0x89, 'P', 'N', 'G'});

        ImportResult result = new ObjImporter().importModel(obj.toFile(), PLAIN);

        assertTrue(result.success(), result.issues().toString());
        assertNull(
                result.skeleton(),
                "OBJ has no rig, and inventing one is what the importer used "
                        + "to do by handing every model a skinned renderer");
        assertTrue(result.clips().isEmpty());
        assertEquals(1, result.meshes().size());
        Mesh mesh = result.meshes().get(0);
        assertEquals("prop", mesh.name());
        assertFalse(
                mesh.isSkinned(),
                "no joint table — which is what PrefabBuilder reads to pick MeshRendererComponent, "
                        + "and what MeshStreams reads to allocate no skin stream at all");
        assertEquals(0, mesh.skinJointCount());
    }

    @Test
    void eachMaterialIsItsOwnSlot(@TempDir Path dir) throws IOException {
        Path obj = write(dir, "prop.obj", CUBE_FACE);
        write(dir, "thing.mtl", MTL);
        Files.write(dir.resolve("skin.png"), new byte[] {(byte) 0x89, 'P', 'N', 'G'});

        ImportResult result = new ObjImporter().importModel(obj.toFile(), PLAIN);
        Mesh mesh = result.meshes().get(0);

        assertEquals(2, mesh.submeshCount());
        assertEquals(2, mesh.materialSlotCount());
        assertEquals(0, mesh.submesh(0).materialSlot());
        assertEquals(1, mesh.submesh(1).materialSlot());
        assertEquals(
                List.of("body", "trim"),
                result.meshMaterials().get("prop"),
                "slot order is the order the file first used each material, which is what the "
                        + "renderer's material rows are generated against");
    }

    @Test
    void theMaterialLibraryFillsInColourTextureAndTransparency(@TempDir Path dir) throws IOException {
        Path obj = write(dir, "prop.obj", CUBE_FACE);
        write(dir, "thing.mtl", MTL);
        Files.write(dir.resolve("skin.png"), new byte[] {(byte) 0x89, 'P', 'N', 'G'});

        ImportResult result = new ObjImporter().importModel(obj.toFile(), PLAIN);

        MaterialData body = result.materials().stream()
                .filter(m -> m.name().equals("body"))
                .findFirst()
                .orElseThrow();
        assertEquals("skin", body.baseColor().ref());
        assertArrayEquals(new float[] {1f, 0.5f, 0.25f, 1f}, body.tint(), EPS);
        assertEquals(BlendMode.CUTOUT, body.blend(), "an opaque Kd leaves the shader's own default");

        MaterialData trim = result.materials().stream()
                .filter(m -> m.name().equals("trim"))
                .findFirst()
                .orElseThrow();
        assertEquals(
                BlendMode.TRANSLUCENT,
                trim.blend(),
                "d 0.5 means half transparent, and OBJ has no way to say 'cut out' — guessing a "
                        + "threshold would turn a soft edge jagged with nothing to show why");
        assertEquals(0.5f, trim.tint()[3], EPS);
        assertTrue(
                trim.baseColor().isSourceOf(BuiltinTextureSources.WHITE),
                "a colour with no map is that colour: white under the tint, not the missing-texture checker an"
                        + " unbound base colour draws");
    }

    @Test
    void theTextureComesAcrossBesideTheModel(@TempDir Path dir) throws IOException {
        Path obj = write(dir, "prop.obj", CUBE_FACE);
        write(dir, "thing.mtl", MTL);
        Files.write(dir.resolve("skin.png"), new byte[] {(byte) 0x89, 'P', 'N', 'G'});

        ImportResult result = new ObjImporter().importModel(obj.toFile(), PLAIN);

        assertEquals(1, result.textures().size());
        assertEquals("skin", result.textures().get(0).name());
        assertEquals(4, result.textures().get(0).data().length);
    }

    @Test
    void aMissingLibraryIsSaidRatherThanIgnored(@TempDir Path dir) throws IOException {
        Path obj = write(dir, "prop.obj", CUBE_FACE);

        ImportResult result = new ObjImporter().importModel(obj.toFile(), PLAIN);

        assertTrue(result.success(), "the geometry is still perfectly good");
        assertTrue(
                result.issues().stream().anyMatch(i -> i.code().equals("mtl_missing")),
                "a model that silently imports white is a model somebody spends an hour on before "
                        + "finding out the mtl was never copied");
    }

    @Test
    void aMissingTextureIsSaidRatherThanIgnored(@TempDir Path dir) throws IOException {
        Path obj = write(dir, "prop.obj", CUBE_FACE);
        write(dir, "thing.mtl", MTL);

        ImportResult result = new ObjImporter().importModel(obj.toFile(), PLAIN);

        assertTrue(result.issues().stream().anyMatch(i -> i.code().equals("texture_missing")));
        MaterialData body = result.materials().stream()
                .filter(m -> m.name().equals("body"))
                .findFirst()
                .orElseThrow();
        assertTrue(
                body.baseColor().isEmpty(),
                "and the material is left with no texture rather than one that resolves to nothing");
    }

    @Test
    void theScaleIsBakedIntoTheVertices(@TempDir Path dir) throws IOException {
        Path obj = write(dir, "prop.obj", CUBE_FACE);
        write(dir, "thing.mtl", MTL);

        ImportResult result =
                new ObjImporter().importModel(obj.toFile(), new ImportSettings(0.5f, false, false, false, 0f));

        float[] positions = result.meshes().get(0).submesh(0).positions();
        assertEquals(
                1f,
                positions[3],
                EPS,
                "⚠️ into the VERTICES. A rigged import puts the factor on the root joint's bind "
                        + "scale because there is a joint to hold it; a static mesh has none, and "
                        + "writing it onto a prefab's root transform instead was tried and rejected");
    }

    @Test
    void fitHeightOverridesTheScaleAndMeansBlocks(@TempDir Path dir) throws IOException {
        Path obj = write(dir, "prop.obj", CUBE_FACE);
        write(dir, "thing.mtl", MTL);

        // the model is four units tall; asked to be two blocks, every Y halves
        ImportResult result =
                new ObjImporter().importModel(obj.toFile(), new ImportSettings(10f, false, false, false, 2f));

        float[] positions = result.meshes().get(0).submesh(0).positions();
        float highest = 0f;
        for (int i = 1; i < positions.length; i += 3) {
            highest = Math.max(highest, positions[i]);
        }
        assertEquals(2f, highest, EPS, "and the scale of ten is ignored, not multiplied in");
    }

    @Test
    void facingIsBakedTooAndTakesTheNormalsWithIt(@TempDir Path dir) throws IOException {
        Path obj = write(
                dir,
                "prop.obj",
                """
                v 1 0 0
                v 2 0 0
                v 1 1 0
                vn 0 0 1
                f 1//1 2//1 3//1
                """);

        ImportResult result =
                new ObjImporter().importModel(obj.toFile(), new ImportSettings(1f, true, false, false, 0f));

        var submesh = result.meshes().get(0).submesh(0);
        assertEquals(-1f, submesh.positions()[0], EPS, "turned about Y");
        assertEquals(
                -1f,
                submesh.normals()[2],
                EPS,
                "⚠️ and so is the normal — a rotation that moved the vertices and left the normals "
                        + "alone lights the model from the direction it used to face");
    }

    @Test
    void aFileWithNoFacesFailsRatherThanImportingNothing(@TempDir Path dir) throws IOException {
        Path obj = write(dir, "empty.obj", "v 0 0 0\nv 1 0 0\n");

        ImportResult result = new ObjImporter().importModel(obj.toFile(), PLAIN);

        assertFalse(result.success());
        assertTrue(result.issues().stream().anyMatch(i -> i.code().equals("obj_empty")));
    }

    @Test
    void theRegistryPicksTheRightImporterAndNamesFilesTheSameWay() {
        assertInstanceOf(ObjImporter.class, ModelImporter.forFile(new File("a/b/prop.OBJ")));
        assertInstanceOf(GltfImporter.class, ModelImporter.forFile(new File("a/b/hero.glb")));
        assertNull(ModelImporter.forFile(new File("a/b/notes.txt")));

        assertEquals("prop", ModelImporter.baseName("prop.obj"));
        assertEquals("hero", ModelImporter.baseName("hero.GLB"));
        assertEquals(
                "notes.txt",
                ModelImporter.baseName("notes.txt"),
                "⚠️ One place. Three call sites matched the extensions independently, so adding a "
                        + "format meant finding all three — and missing one names a cache folder "
                        + "'prop.obj' while the prefab looks for 'prop'");
    }
}
