package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothBuild;
import com.lowdragmc.entitystudio.core.cloth.ClothMask;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MeshReduction;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/** The levels of detail an import gives its meshes when asked (doc 99 §2.2): the file's own by name, the rest made. */
class ImportLodsTest {

    /** A square of side 4 at {@code x}, of {@code n} by {@code n} squares, bulging in the middle. */
    private static SubMesh sheet(int slot, int n, float x, MorphTarget... morphs) {
        int across = n + 1;
        float[] positions = new float[across * across * 3], normals = new float[positions.length];
        float[] uvs = new float[across * across * 2];
        for (int v = 0; v < across * across; v++) {
            float s = (float) (v % across) / n, t = (float) (v / across) / n;
            positions[v * 3] = x + s * 4;
            positions[v * 3 + 1] = (float) (Math.sin(s * Math.PI) * Math.sin(t * Math.PI));
            positions[v * 3 + 2] = t * 4;
            normals[v * 3 + 1] = 1;
            uvs[v * 2] = s;
            uvs[v * 2 + 1] = t;
        }
        int[] indices = new int[n * n * 6];
        for (int i = 0; i < n * n; i++) {
            int a = i / n * across + i % n;
            System.arraycopy(new int[] {a, a + across, a + 1, a + 1, a + across, a + across + 1}, 0, indices, i * 6, 6);
        }
        return new SubMesh(slot, positions, normals, uvs, null, null, null, indices, morphs);
    }

    private static Mesh fixed(String name, SubMesh... submeshes) {
        return new Mesh(name, new String[0], new Matrix4f[0], submeshes);
    }

    private static Mesh fixed(String name, int n) {
        return fixed(name, sheet(0, n, 0));
    }

    /** {@code sheet} on a skin of {@code joints}, wholly on the one at {@code joint}. */
    private static Mesh skin(String name, int n, int joint, String... joints) {
        SubMesh sheet = sheet(0, n, 0);
        byte[] on = new byte[sheet.vertexCount() * 4];
        float[] weights = new float[on.length];
        for (int v = 0; v < sheet.vertexCount(); v++) {
            on[v * 4] = (byte) joint;
            weights[v * 4] = 1;
        }
        Matrix4f[] inverseBind = new Matrix4f[joints.length];
        Arrays.setAll(inverseBind, j -> new Matrix4f().translation(0, -j, 0));
        return new Mesh(name, joints, inverseBind, new SubMesh[] {
            new SubMesh(0, sheet.positions(), sheet.normals(), sheet.uv0(), null, on, weights, sheet.indices())
        });
    }

    private static ImportResult result(Map<String, String> nodes, Map<String, MeshGroup> groups, Mesh... meshes) {
        Map<String, List<String>> materials = new HashMap<>();
        for (Mesh mesh : meshes) {
            materials.put(mesh.name(), List.of("stone", "moss"));
        }
        return new ImportResult(
                null, List.of(meshes), List.of(), List.of(), List.of(), materials, List.of(), null, groups, nodes);
    }

    private static ImportResult taken(Mesh... meshes) {
        return ImportLods.takeAuthored(result(Map.of(), Map.of(), meshes));
    }

    private static List<String> names(ImportResult result) {
        return result.meshes().stream()
                .map(mesh -> mesh.name() + ":" + mesh.lodCount())
                .toList();
    }

    private static List<String> left(ImportResult result) {
        return result.issues().stream()
                .filter(issue -> issue.code().equals("lod_not_taken"))
                .map(ImportIssue::message)
                .toList();
    }

    // ---- the file's own

    @Test
    void aMeshNamedAsALevelIsTakenIntoTheMeshItIsOf() {
        Mesh statue = fixed("Statue", 8), half = fixed("Statue_LOD1", 4), least = fixed("statue_lod2", 2);
        ImportResult taken = taken(least, statue, half, fixed("Tree", 3));
        assertEquals(List.of("Statue:2", "Tree:0"), names(taken));
        assertEquals(List.of(), left(taken));

        Mesh mesh = taken.meshes().getFirst();
        assertEquals(128, mesh.triangleCount(0));
        assertEquals(32, mesh.triangleCount(1));
        assertEquals(8, mesh.triangleCount(2));
        SubMesh all = mesh.submesh(0);
        assertEquals(81 + 25 + 9, all.vertexCount(), "each level's vertices behind the mesh's");
        assertArrayEquals(statue.submesh(0).indices(), all.indices());
        assertEquals(81, Arrays.stream(mesh.indices(1, 0)).min().orElseThrow());
        assertEquals(105, Arrays.stream(mesh.indices(1, 0)).max().orElseThrow());
        assertEquals(half.submesh(0).positions()[4 * 3], all.positions()[(81 + 4) * 3]);
        assertEquals(106, Arrays.stream(mesh.indices(2, 0)).min().orElseThrow());
        assertArrayEquals(
                statue.submesh(0).positions(), mesh.finest().submesh(0).positions());
    }

    /** Level 1 below 540 pixels from end to end, level 2 below half that, whatever is missing between. */
    @Test
    void whereALevelTakesOverIsBySizeOnTheScreen() {
        Mesh mesh = taken(fixed("Statue", 8), fixed("Statue_LOD1", 4), fixed("Statue_LOD3", 2))
                .meshes()
                .getFirst();
        double size = Math.sqrt(16 + 1 + 16);
        assertEquals(size / 540, mesh.lod(1).error(), 1e-5);
        assertEquals(size / 135, mesh.lod(2).error(), 1e-5);
    }

    /** A modelling tool shows the object's name; the mesh's own is often a leftover. */
    @Test
    void aNodesNameGoesBeforeItsMeshs() {
        Mesh statue = fixed("Cube.001", 8), half = fixed("Cube.002", 4);
        Map<String, String> nodes = Map.of("Cube.001", "Statue_LOD0", "Cube.002", "Statue_LOD1");
        assertEquals(List.of("Cube.001:1"), names(ImportLods.takeAuthored(result(nodes, Map.of(), statue, half))));
        // and the mesh's where the node's says nothing
        nodes = Map.of("Statue", "Object", "Statue_LOD1", "Object.001");
        ImportResult byMesh =
                ImportLods.takeAuthored(result(nodes, Map.of(), fixed("Statue", 8), fixed("Statue_LOD1", 4)));
        assertEquals(List.of("Statue:1"), names(byMesh));
    }

    /** A copy keeps the name of the mesh it was made from, a level's too. */
    @Test
    void aMeshsNameSaysNothingWhereANodesDoes() {
        Map<String, String> nodes = Map.of("Statue", "Shop_Statue", "Cube", "Statue", "Cube.001", "Statue_LOD1");
        ImportResult named = ImportLods.takeAuthored(
                result(nodes, Map.of(), fixed("Statue", 8), fixed("Cube", 8), fixed("Cube.001", 4)));
        assertEquals(List.of("Statue:0", "Cube:1"), names(named), left(named).toString());

        nodes = Map.of("Statue_LOD1.001", "Statue_LOD0", "Statue_LOD1", "Statue_LOD1");
        ImportResult finest =
                ImportLods.takeAuthored(result(nodes, Map.of(), fixed("Statue_LOD1.001", 8), fixed("Statue_LOD1", 4)));
        assertEquals(List.of("Statue_LOD1.001:1"), names(finest), left(finest).toString());
    }

    /** What a mesh is measured by to be made as high as asked: a level's vertices are not of it. */
    @Test
    void aMeshIsAsHighAsItIsWithoutItsLevels() {
        Mesh statue = fixed("Statue", 7), higher = fixed("Statue_LOD1", 4);
        assertTrue(PrefabBuilder.measureHeight(higher) > PrefabBuilder.measureHeight(statue) + 0.01f);
        Mesh both = taken(statue, higher).meshes().getFirst();
        assertEquals(1, both.lodCount());
        assertEquals(PrefabBuilder.measureHeight(statue), PrefabBuilder.measureHeight(both));
    }

    /** Blender names the copy of {@code Statue_LOD1} {@code Statue_LOD1.001}. */
    @Test
    void aCopysLevelIsTheCopys() {
        ImportResult taken = taken(
                fixed("Statue_LOD0", 8),
                fixed("Statue_LOD1", 4),
                fixed("Statue_LOD0.001", 8),
                fixed("Statue_LOD1.001", 2));
        assertEquals(List.of("Statue_LOD0:1", "Statue_LOD0.001:1"), names(taken));
        assertEquals(32, taken.meshes().get(0).triangleCount(1));
        assertEquals(8, taken.meshes().get(1).triangleCount(1));
    }

    @Test
    void ofTwoOfThatNameTheOneBesideIt() {
        MeshGroup left = MeshGroup.of(1, "Left", MeshGroup.ROOT), right = MeshGroup.of(2, "Right", MeshGroup.ROOT);
        Map<String, String> nodes =
                Map.of("Door", "Door", "Door_LOD1", "Door_LOD1", "Door_2", "Door", "Door_LOD1_2", "Door_LOD1");
        Mesh[] meshes = {fixed("Door", 8), fixed("Door_LOD1", 4), fixed("Door_2", 8), fixed("Door_LOD1_2", 2)};
        ImportResult taken = ImportLods.takeAuthored(
                result(nodes, Map.of("Door", left, "Door_LOD1", left, "Door_2", right, "Door_LOD1_2", right), meshes));
        assertEquals(List.of("Door:1", "Door_2:1"), names(taken));
        assertEquals(32, taken.meshes().get(0).triangleCount(1));
        assertEquals(8, taken.meshes().get(1).triangleCount(1));

        ImportResult together = ImportLods.takeAuthored(result(nodes, Map.of(), meshes));
        assertEquals(List.of("Door:0", "Door_LOD1:0", "Door_2:0", "Door_LOD1_2:0"), names(together));
        assertEquals(2, left(together).size(), "which door is not known: " + left(together));
    }

    @Test
    void oneThatCannotStandInStaysAMeshAndTheReportSaysWhy() {
        assertLeft("no mesh", fixed("Statue_LOD1", 4), fixed("Tree", 8));
        assertLeft("no fewer triangles", fixed("Statue", 4), fixed("Statue_LOD1", 4));
        assertLeft("not where", fixed("Statue", 8), fixed("Statue_LOD1", sheet(0, 4, 40)));
        assertLeft("not where", fixed("Statue", 8), fixed("Statue_LOD1", sheet(0, 4, 2.5f)));
        assertLeft("material 'moss'", fixed("Statue", 8), fixed("Statue_LOD1", sheet(1, 4, 0)));
        assertLeft("moves as it does", fixed("Statue", 8), skin("Statue_LOD1", 4, 0, "root"));
        assertLeft("no joint 'tail'", skin("Statue", 8, 0, "root"), skin("Statue_LOD1", 4, 1, "root", "tail"));

        ImportResult two = taken(fixed("Statue", 8), fixed("Statue_LOD1", 4), fixed("STATUE_LOD1", 2));
        assertEquals(List.of("Statue:1", "STATUE_LOD1:0"), names(two));
        assertTrue(
                left(two).getFirst().contains("'Statue_LOD1' is that level"),
                left(two).toString());
    }

    private static void assertLeft(String why, Mesh... meshes) {
        ImportResult taken = taken(meshes);
        assertEquals(List.of(meshes), taken.meshes(), why);
        assertEquals(1, left(taken).size(), why);
        assertTrue(left(taken).getFirst().contains(why), left(taken).toString());
    }

    @Test
    void aFileWithoutLevelsIsNotTouched() {
        ImportResult result = result(Map.of(), Map.of(), fixed("Statue", 8), fixed("Tree_LODGE", 4));
        assertSame(result, ImportLods.takeAuthored(result));
    }

    /** Its joints are its own table's; one no vertex of it is weighted to need not be there. */
    @Test
    void aSkinnedLevelMovesWithTheMeshsJoints() {
        ImportResult taken =
                taken(skin("Wolf", 8, 0, "root", "head", "tail"), skin("Wolf_LOD1", 4, 1, "extra", "tail"));
        assertEquals(List.of("Wolf:1"), names(taken), left(taken).toString());
        Mesh wolf = taken.meshes().getFirst();
        assertEquals(3, wolf.skinJointCount());
        assertEquals(-2, wolf.inverseBind(2).m31());
        SubMesh all = wolf.submesh(0);
        for (int v = 0; v < all.vertexCount(); v++) {
            assertEquals(v < 81 ? 0 : 2, all.joints()[v * 4], "vertex " + v);
            assertEquals(1f, all.weights()[v * 4]);
        }
    }

    /**
     * A part painted as cloth before its level was taken in has changed, as after any other import of another mesh; its
     * paint is carried over and stays where it is, both ways.
     */
    @Test
    void paintStaysWhereItIsAsAPartIsGivenALevel() {
        Mesh cape = skin("Cape", 8, 0, "root");
        ClothAsset cloth = new ClothAsset();
        cloth.renderSubmesh = 0;
        cloth.remapTo(cape);
        float[] painted = new float[cloth.particleCount()];
        cloth.skinBlend = new float[cape.submesh(0).vertexCount()];
        for (int i = 0; i < painted.length; i++) {
            painted[i] = i;
            cloth.skinBlend[i] = i / 100f;
        }
        cloth.masks.add(new ClothMask("far", ClothTarget.MAX_DISTANCE, true, painted.clone()));

        Mesh leveled = taken(cape, skin("Cape_LOD1", 4, 0, "root")).meshes().getFirst();
        assertEquals(1, leveled.lodCount());
        for (Mesh next : List.of(leveled, cape)) {
            assertTrue(cloth.isStale(next));
            assertEquals(0f, cloth.remapTo(next));
            assertFalse(cloth.isStale(next));
            assertArrayEquals(painted, cloth.masks.getFirst().values);
            for (int v = 0; v < 81; v++) {
                assertEquals(v / 100f, cloth.skinBlend[v], "vertex " + v);
            }
            assertEquals(
                    81, ClothBuild.of(cloth, next, null).particleCount(), "nothing hangs from the level's vertices");
        }
    }

    /** A shape moves a level's vertices as far as the level has one of its name. */
    @Test
    void aLevelsShapesJoinTheMeshsByName() {
        MorphTarget smile = new MorphTarget("smile", new int[] {3}, new float[] {0, 1, 0}, null);
        MorphTarget frown = new MorphTarget("frown", new int[] {4}, new float[] {0, 2, 0}, null);
        MorphTarget coarse = new MorphTarget(
                "smile", new int[] {1, 2}, new float[] {0, 3, 0, 0, 4, 0}, new float[] {1, 0, 0, 2, 0, 0});
        MorphTarget wink = new MorphTarget("wink", new int[] {0}, new float[] {0, 9, 0}, null);
        Mesh face = taken(fixed("Face", sheet(0, 8, 0, smile, frown)), fixed("Face_LOD1", sheet(0, 4, 0, coarse, wink)))
                .meshes()
                .getFirst();
        SubMesh all = face.submesh(0);
        assertEquals(2, all.morphTargetCount(), "none of the level's own: nothing drives it");
        MorphTarget joined = all.morphTarget(0);
        assertEquals("smile", joined.name());
        assertArrayEquals(new int[] {3, 82, 83}, joined.vertices());
        assertArrayEquals(new float[] {0, 1, 0, 0, 3, 0, 0, 4, 0}, joined.positionDeltas());
        assertArrayEquals(new float[] {0, 0, 0, 1, 0, 0, 2, 0, 0}, joined.normalDeltas());
        assertArrayEquals(new int[] {4}, all.morphTarget(1).vertices());
    }

    /** By what fills the slot, not by its number, as each mesh numbers its own. */
    @Test
    void aLevelsPartsGoToTheMeshsOfTheirMaterial() {
        Mesh gate = fixed("Gate", sheet(0, 8, 0), sheet(1, 4, 0)), coarse = fixed("Gate_LOD1", sheet(0, 2, 0));
        ImportResult result = result(Map.of(), Map.of(), gate, coarse);
        result.meshMaterials().put("Gate_LOD1", List.of("moss"));
        Mesh taken = ImportLods.takeAuthored(result).meshes().getFirst();
        assertEquals(1, taken.lodCount());
        assertEquals(0, taken.indices(1, 0).length, "nothing of it is stone");
        assertEquals(24, taken.indices(1, 1).length);
        assertEquals(81, taken.submesh(0).vertexCount());
        assertEquals(25 + 9, taken.submesh(1).vertexCount());
    }

    // ---- those made

    @Test
    void aMeshIsGivenThreeAndTheReportSaysHowMuch() {
        List<ImportIssue> issues = new ArrayList<>();
        ImportResult made = ImportLods.generate(result(Map.of(), Map.of(), fixed("Hill", 24), fixed("Peg", 4)), issues);
        assertEquals(List.of("Hill:3", "Peg:0"), names(made), "one of few triangles gains nothing");
        assertEquals(1, issues.size());
        assertEquals("lods_made", issues.getFirst().code());
        assertTrue(
                issues.getFirst().message().startsWith("1 of 2"),
                issues.getFirst().message());
        assertTrue(
                issues.getFirst().message().contains("1152"), issues.getFirst().message());

        issues.clear();
        ImportLods.generate(result(Map.of(), Map.of(), fixed("Peg", 4)), issues);
        assertTrue(
                issues.getFirst().message().startsWith("No mesh"),
                issues.getFirst().message());
        issues.clear();
        ImportLods.generate(result(Map.of(), Map.of()), issues);
        assertEquals(List.of(), issues, "a file without a mesh says nothing of them");
    }

    @Test
    void thoseTheFileIsShortOfAreMade() {
        Mesh hill = taken(fixed("Hill", 24), fixed("Hill_LOD1", 16)).meshes().getFirst();
        Mesh filled = ImportLods.withReduced(hill);
        assertEquals(MeshReduction.LEVELS, filled.lodCount());
        assertSame(hill.lod(1), filled.lod(1), "the author's stays");
        for (int level = 2; level <= 3; level++) {
            assertTrue(
                    filled.triangleCount(level) <= filled.triangleCount(level - 1) * MeshReduction.WORTH,
                    level + ": " + filled.triangleCount(level));
            assertTrue(
                    filled.lod(level).error() >= 2 * hill.lod(1).error(),
                    "the author's is seen for a while first: "
                            + filled.lod(level).error());
            assertTrue(
                    Arrays.stream(filled.indices(level, 0)).allMatch(index -> index < 25 * 25),
                    "made of the mesh, not of the author's level");
        }

        Mesh whole = hill.withLods(hill.lod(1), hill.lod(1), hill.lod(1));
        assertSame(whole, ImportLods.withReduced(whole), "none to make");
    }

    // ---- merged with the rest, picked, saved

    /** Else a mesh's level would be merged in as another part of the scene, and drawn with it. */
    @Test
    void levelsAreTakenBeforeMeshesAreMerged() {
        ImportSettings settings =
                ImportSettings.DEFAULT.withMeshesCombined(CombineMeshes.ALL).withLodsGenerated(true);
        ImportResult scene =
                result(Map.of(), Map.of(), fixed("Statue", 8), fixed("Statue_LOD1", 4), fixed("Tree", sheet(0, 3, 9)));
        Mesh merged = ModelImport.combined(scene, settings).meshes().getFirst();
        assertEquals(128 + 18, merged.triangleCount(0));
        assertEquals(1, merged.lodCount());
        assertEquals(32 + 18, merged.triangleCount(1), "the tree, which has none, as it is");
        assertEquals(
                128 + 32 + 18,
                ModelImport.combined(scene, settings.withLodsGenerated(false))
                        .meshes()
                        .getFirst()
                        .triangleCount(0),
                "off, a level is one more part");
    }

    /** The ground would stay whole at every level of the statue's. */
    @Test
    void aSceneIsNotHeldToTheLevelsOfOneSmallThingInIt() {
        ImportSettings settings =
                ImportSettings.DEFAULT.withMeshesCombined(CombineMeshes.ALL).withLodsGenerated(true);
        ImportResult scene = result(
                Map.of(), Map.of(), fixed("Ground", sheet(0, 24, 9)), fixed("Statue", 8), fixed("Statue_LOD1", 4));
        ImportResult merged = ModelImport.combined(scene, settings);
        Mesh all = merged.meshes().getFirst();
        assertEquals(1152 + 128, all.triangleCount(0));
        assertEquals(0, all.lodCount());
        assertEquals(25 * 25 + 81, all.submesh(0).vertexCount(), "none of the level's");
        Mesh made = ImportLods.generate(merged, new ArrayList<>()).meshes().getFirst();
        assertEquals(3, made.lodCount());
        assertTrue(made.triangleCount(1) <= 640, "half: " + made.triangleCount(1));
    }

    @Test
    void onlyWhatIsPickedIsGivenLevels() {
        ImportSelection withoutTree =
                ImportSelection.ALL.withItem(ImportedKind.MESH, "Tree", false, List.of("Hill", "Tree"));
        List<ImportIssue> issues = new ArrayList<>();
        ImportResult scene = result(Map.of(), Map.of(), fixed("Hill", 24), fixed("Tree", 24));
        ImportSettings on = ImportSettings.DEFAULT.withLodsGenerated(true);
        assertEquals(List.of("Hill:3"), names(ModelImport.picked(scene, on, withoutTree, "scene", issues)));
        assertTrue(
                issues.getFirst().message().startsWith("1 of 1"),
                issues.getFirst().message());
        issues.clear();
        ImportResult off = ModelImport.picked(scene, ImportSettings.DEFAULT, withoutTree, "scene", issues);
        assertEquals(List.of("Hill:0"), names(off));
        assertEquals(List.of(), issues);
    }

    @Test
    void aSourceKeepsItAndIsImportedAgainWhenItChanges() {
        ImportSettings on = ImportSettings.DEFAULT.withLodsGenerated(true);
        assertFalse(ImportSettings.DEFAULT.generateLods());
        assertNotEquals(ImportSettings.DEFAULT.stamp(), on.stamp());
        for (CombineMeshes mode : CombineMeshes.values()) {
            assertNotEquals(ImportSettings.DEFAULT.withMeshesCombined(mode).stamp(), on.stamp(), mode.name());
        }
        assertEquals(ImportSettings.DEFAULT.stamp(), on.withLodsGenerated(false).stamp());
        assertTrue(on.makesOtherAssetsThan(ImportSettings.DEFAULT));

        for (boolean generate : new boolean[] {false, true}) {
            SourceModel source = new SourceModel("scene.gltf", "uuid", on.withLodsGenerated(generate));
            CompoundTag tag = (CompoundTag) SourceModelResource.INSTANCE.serializeResource(source, null);
            assertEquals(generate, tag.getCompound("settings").contains("generateLods"));
            assertEquals(source, SourceModelResource.INSTANCE.deserializeResource(tag, null));
        }
    }

    /** Each keeps what the others set. */
    @Test
    void theOtherSettingsLeaveItAsItIs() {
        ImportSettings on = ImportSettings.DEFAULT.withLodsGenerated(true);
        for (ImportSettings changed : List.of(
                on.withRotateY180(!on.rotateY180()),
                on.withScale(2),
                on.withFitHeight(2),
                on.withDefaultLoop(!on.defaultLoop()),
                on.withRootMotion(!on.extractRootMotion()),
                on.withVerticalRootMotion(!on.extractVerticalRootMotion()),
                on.withRootMotionTurn(!on.extractRootMotionTurn()),
                on.withHelperJointsBaked(true),
                on.withPhysicsAssetCreated(true),
                on.withMeshesCombined(CombineMeshes.ALL),
                on.withSelection(ImportSelection.only(List.of(ImportedKind.MESH))))) {
            assertTrue(changed.generateLods());
            assertNotEquals(on, changed);
        }
    }
}
