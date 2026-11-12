package com.lowdragmc.entitystudio.core.mesh.obj;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Wavefront OBJ, which is older than most of the software that writes it and shows it.
 *
 * <p>Every test here is a form some exporter actually emits. The format has four ways to write a
 * face vertex, allows indices that count backwards, does not require normals, and lets a single file
 * mean several materials — and a parser that handles three of those four produces a model that is
 * subtly wrong rather than one that fails to load.
 */
class ObjParserTest {

    private static final float EPS = 1e-6f;

    @Test
    void aTriangleWithEverythingSpelledOut() {
        ObjMesh mesh = ObjParser.parse(
                """
                v 0 0 0
                v 1 0 0
                v 0 1 0
                vt 0 0
                vt 1 0
                vt 0 1
                vn 0 0 1
                usemtl stone
                f 1/1/1 2/2/1 3/3/1
                """,
                false);

        assertEquals(1, mesh.groups().size());
        ObjMesh.ObjGroup group = mesh.groups().get(0);
        assertEquals("stone", group.material());
        assertEquals(3, group.vertexCount());
        assertEquals(1, group.triangleCount());
        assertArrayEquals(new int[] {0, 1, 2}, group.indices());
        assertEquals(1f, group.positions()[3], EPS);
        assertEquals(1f, group.normals()[2], EPS);
        assertEquals(1f, group.uv0()[2], EPS);
    }

    @Test
    void everyWayOfWritingAFaceVertex() {
        ObjMesh mesh = ObjParser.parse(
                """
                v 0 0 0
                v 1 0 0
                v 0 1 0
                vt 0.5 0.5
                vn 0 1 0
                f 1 2 3
                f 1/1 2/1 3/1
                f 1//1 2//1 3//1
                f 1/1/1 2/1/1 3/1/1
                """,
                false);

        assertEquals(4, mesh.totalTriangles(), "v, v/vt, v//vn and v/vt/vn are all legal and all appear in the wild");
    }

    @Test
    void negativeIndicesCountBackFromHere() {
        ObjMesh mesh = ObjParser.parse(
                """
                v 9 9 9
                v 0 0 0
                v 1 0 0
                v 0 1 0
                f -3 -2 -1
                """,
                false);

        ObjMesh.ObjGroup group = mesh.groups().get(0);
        assertEquals(3, group.vertexCount());
        assertEquals(
                0f,
                group.positions()[0],
                EPS,
                "-3 of four vertices is the second, not the second from the start — reading them "
                        + "forwards silently builds a different model out of the right file");
        assertEquals(1f, group.positions()[3], EPS);
    }

    @Test
    void aQuadBecomesTwoTriangles() {
        ObjMesh mesh = ObjParser.parse(
                """
                v 0 0 0
                v 1 0 0
                v 1 1 0
                v 0 1 0
                f 1 2 3 4
                """,
                false);

        ObjMesh.ObjGroup group = mesh.groups().get(0);
        assertEquals(2, group.triangleCount());
        assertArrayEquals(
                new int[] {0, 1, 2, 0, 2, 3},
                group.indices(),
                "fanned from the first corner, which is what keeps the winding the file gave it");
        assertEquals(4, group.vertexCount(), "and the shared corners are not duplicated");
    }

    @Test
    void identicalFaceVerticesAreWeldedAndDifferingOnesAreNot() {
        ObjMesh mesh = ObjParser.parse(
                """
                v 0 0 0
                v 1 0 0
                v 0 1 0
                vt 0 0
                vt 1 1
                vn 0 0 1
                f 1/1/1 2/1/1 3/1/1
                f 1/2/1 2/1/1 3/1/1
                """,
                false);

        ObjMesh.ObjGroup group = mesh.groups().get(0);
        assertEquals(
                4,
                group.vertexCount(),
                "the same position with a different UV is a different vertex — welding those two "
                        + "would smear one face's texture across the other");
        assertEquals(2, group.triangleCount());
    }

    @Test
    void eachMaterialBecomesItsOwnGroup() {
        ObjMesh mesh = ObjParser.parse(
                """
                v 0 0 0
                v 1 0 0
                v 0 1 0
                v 0 0 1
                usemtl skin
                f 1 2 3
                usemtl cloth
                f 1 2 4
                usemtl skin
                f 1 3 4
                """,
                false);

        assertEquals(
                2,
                mesh.groups().size(),
                "two materials, not three — going back to one already used continues its group");
        assertEquals("skin", mesh.groups().get(0).material());
        assertEquals(2, mesh.groups().get(0).triangleCount());
        assertEquals("cloth", mesh.groups().get(1).material());
        assertEquals(1, mesh.groups().get(1).triangleCount());
    }

    @Test
    void facesBeforeAnyMaterialAreStillTheModel() {
        ObjMesh mesh = ObjParser.parse(
                """
                v 0 0 0
                v 1 0 0
                v 0 1 0
                f 1 2 3
                """,
                false);

        assertEquals(
                1,
                mesh.groups().size(),
                "a single-material export usually has no usemtl at all, and dropping its faces "
                        + "would import an empty model from a perfectly good file");
        assertEquals("", mesh.groups().get(0).material());
    }

    @Test
    void aFileWithoutNormalsGetsThemFromItsOwnFaces() {
        ObjMesh mesh = ObjParser.parse(
                """
                v 0 0 0
                v 1 0 0
                v 0 1 0
                f 1 2 3
                """,
                false);

        float[] normals = mesh.groups().get(0).normals();
        assertEquals(0f, normals[0], EPS);
        assertEquals(0f, normals[1], EPS);
        assertEquals(
                1f,
                normals[2],
                EPS,
                "the triangle's own plane. A constant 'up' would light the whole model one flat "
                        + "shade, which reads as a lighting bug rather than a missing input");
    }

    @Test
    void suppliedNormalsSurviveTheMissingNormalPass() {
        ObjMesh mesh = ObjParser.parse(
                """
                v 0 0 0
                v 1 0 0
                v 0 1 0
                v 0 0 1
                vn 1 0 0
                f 1//1 2//1 3//1
                f 1 2 4
                """,
                false);

        float[] normals = mesh.groups().get(0).normals();
        assertEquals(
                1f,
                normals[0],
                EPS,
                "the first face named its normal and the second did not; filling one must not "
                        + "overwrite the other");
    }

    @Test
    void theVFlipIsTheImportersChoiceAndIsHonoured() {
        String source =
                """
                v 0 0 0
                v 1 0 0
                v 0 1 0
                vt 0.25 0.75
                f 1/1 2/1 3/1
                """;
        assertEquals(0.75f, ObjParser.parse(source, false).groups().get(0).uv0()[1], EPS);
        assertEquals(
                0.25f,
                ObjParser.parse(source, true).groups().get(0).uv0()[1],
                EPS,
                "OBJ's origin is bottom-left and nothing in the file says which the author meant");
    }

    @Test
    void commentsBlankLinesAndUnknownKeywordsAreIgnored() {
        ObjMesh mesh = ObjParser.parse(
                """
                # exported by something
                o Cube

                s off
                g body
                v 0 0 0
                v 1 0 0
                v 0 1 0
                l 1 2
                f 1 2 3
                """,
                false);

        assertEquals(1, mesh.totalTriangles());
    }

    @Test
    void aMaterialNothingIsDrawnWithIsNotASlot() {
        ObjMesh mesh = ObjParser.parse(
                """
                v 0 0 0
                v 1 0 0
                v 0 1 0
                usemtl unused
                usemtl used
                f 1 2 3
                """,
                false);

        assertEquals(
                1,
                mesh.groups().size(),
                "an empty slot would make the renderer show a material row for triangles that do " + "not exist");
        assertEquals("used", mesh.groups().get(0).material());
    }

    // ============================================================ mtl

    @Test
    void theMaterialLibraryIsNamedAndItsMaterialsRead() {
        ObjMesh mesh = ObjParser.parse("mtllib thing.mtl\nv 0 0 0\n", false);
        assertEquals("thing.mtl", mesh.mtlLib());

        Map<String, ObjParser.ObjMaterial> materials = ObjParser.parseMtl(
                """
                newmtl skin
                Kd 0.8 0.6 0.5
                d 1.0
                map_Kd skin.png

                newmtl glass
                Kd 1 1 1
                Tr 0.75
                """);

        assertEquals(2, materials.size());
        assertArrayEquals(new float[] {0.8f, 0.6f, 0.5f}, materials.get("skin").diffuse(), EPS);
        assertEquals("skin.png", materials.get("skin").texture());
        assertEquals(1f, materials.get("skin").alpha(), EPS);
        assertEquals(
                0.25f,
                materials.get("glass").alpha(),
                EPS,
                "⚠️ Tr is the inverse of d. Reading it as d makes every transparent material solid "
                        + "and every solid one transparent, and both look deliberate");
    }

    @Test
    void aTextureLineMayCarryOptionsBeforeTheFilename() {
        Map<String, ObjParser.ObjMaterial> materials = ObjParser.parseMtl(
                """
                newmtl brick
                map_Kd -s 1 1 1 -o 0 0 0 brick.png
                """);

        assertEquals(
                "brick.png",
                materials.get("brick").texture(),
                "taking the rest of the line verbatim would look for a texture called '-s'");
    }

    @Test
    void aMaterialThatSaysNothingIsStillWhiteAndOpaque() {
        Map<String, ObjParser.ObjMaterial> materials = ObjParser.parseMtl("newmtl plain\n");

        assertArrayEquals(new float[] {1f, 1f, 1f}, materials.get("plain").diffuse(), EPS);
        assertEquals(1f, materials.get("plain").alpha(), EPS);
        assertNull(materials.get("plain").texture());
    }
}
