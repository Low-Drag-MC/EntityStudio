package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/** Combine Static Meshes: which meshes merge, how, and a setting that leaves every earlier import as it was. */
class StaticMeshCombineTest {

    /** A triangle at {@code x}, in {@code slot}, with or without vertex colours. */
    private static SubMesh triangle(int slot, float x, byte[] colors) {
        return new SubMesh(
                slot,
                new float[] {x, 0, 0, x + 1, 0, 0, x, 1, 0},
                new float[] {0, 0, 1, 0, 0, 1, 0, 0, 1},
                new float[] {0, 0, 1, 0, 0, 1},
                colors,
                null,
                null,
                new int[] {0, 1, 2});
    }

    private static Mesh fixed(String name, SubMesh... submeshes) {
        return new Mesh(name, new String[0], new Matrix4f[0], submeshes);
    }

    private static final byte[] RED_VERTICES = {
        (byte) 0xFF, 0, 0, (byte) 0xFF, (byte) 0xFF, 0, 0, (byte) 0xFF, (byte) 0xFF, 0, 0, (byte) 0xFF
    };

    private static ImportResult result(List<Mesh> meshes, Map<String, List<String>> materials) {
        return new ImportResult(null, meshes, List.of(), List.of(), List.of(), materials, List.of());
    }

    @Test
    void piecesOfOneMaterialBecomeOneSlotInOrderOfFirstUse() {
        Mesh table = fixed("table", triangle(0, 0, null));
        Mesh chair = fixed("chair", triangle(0, 2, RED_VERTICES), triangle(1, 4, null));
        ImportResult combined = StaticMeshCombine.combine(
                result(List.of(table, chair), Map.of("table", List.of("wood"), "chair", List.of("cloth", "wood"))));

        assertEquals(1, combined.meshes().size());
        Mesh room = combined.meshes().getFirst();
        assertEquals("table", room.name(), "named after its first part");
        assertEquals(Map.of("table", List.of("wood", "cloth")), combined.meshMaterials(), "the merged names are gone");

        SubMesh wood = room.submesh(0);
        assertEquals(0, wood.materialSlot());
        assertEquals(6, wood.vertexCount(), "the table's triangle and the chair's second piece");
        assertEquals(4f, wood.positions()[9], "the chair's piece after the table's, where it was");
        assertArrayEquals(new int[] {0, 1, 2, 3, 4, 5}, wood.indices());
        assertNull(wood.colors(), "neither piece had colours");

        SubMesh cloth = room.submesh(1);
        assertEquals(1, cloth.materialSlot());
        assertArrayEquals(RED_VERTICES, cloth.colors());
    }

    @Test
    void aPieceWithoutColoursBesideOneWithIsWhite() {
        Mesh plain = fixed("plain", triangle(0, 0, null));
        Mesh painted = fixed("painted", triangle(0, 2, RED_VERTICES));
        ImportResult combined = StaticMeshCombine.combine(
                result(List.of(plain, painted), Map.of("plain", List.of("m"), "painted", List.of("m"))));

        byte[] colors = combined.meshes().getFirst().submesh(0).colors();
        for (int i = 0; i < 12; i++) {
            assertEquals((byte) 0xFF, colors[i], "the plain piece's channel " + i);
        }
        assertArrayEquals(RED_VERTICES, java.util.Arrays.copyOfRange(colors, 12, 24));
    }

    @Test
    void aSkinnedMeshAndOneWithShapesStayApartWhereTheyWere() {
        Mesh body = new Mesh("body", new String[] {"root"}, new Matrix4f[] {new Matrix4f()}, new SubMesh[] {
            new SubMesh(
                    0,
                    new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0},
                    new float[] {0, 0, 1, 0, 0, 1, 0, 0, 1},
                    new float[] {0, 0, 1, 0, 0, 1},
                    null,
                    new byte[12],
                    new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0},
                    new int[] {0, 1, 2})
        });
        Mesh face = fixed(
                "face",
                new SubMesh(
                        0,
                        new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0},
                        new float[] {0, 0, 1, 0, 0, 1, 0, 0, 1},
                        new float[] {0, 0, 1, 0, 0, 1},
                        null,
                        null,
                        null,
                        new int[] {0, 1, 2},
                        new MorphTarget[] {new MorphTarget("Smile", new int[] {0}, new float[] {0, 1, 0}, null)}));
        Mesh floor = fixed("floor", triangle(0, 0, null));
        Mesh wall = fixed("wall", triangle(0, 2, null));
        ImportResult combined = StaticMeshCombine.combine(result(
                List.of(body, floor, face, wall),
                Map.of(
                        "body", List.of("skin"),
                        "floor", List.of("stone"),
                        "face", List.of("skin"),
                        "wall", List.of("stone"))));

        assertEquals(
                List.of("body", "floor", "face"),
                combined.meshes().stream().map(Mesh::name).toList(),
                "the merged one where the first of its parts was");
        assertSame(body, combined.meshes().get(0));
        assertSame(face, combined.meshes().get(2));
        assertEquals(List.of("skin"), combined.meshMaterials().get("face"));
        assertEquals(List.of("stone"), combined.meshMaterials().get("floor"));
        assertEquals(6, combined.meshes().get(1).submesh(0).vertexCount(), "the floor and the wall");
    }

    @Test
    void oneStaticMeshIsLeftAsItWas() {
        ImportResult one = result(List.of(fixed("prop", triangle(0, 0, null))), Map.of("prop", List.of("m")));
        assertSame(one, StaticMeshCombine.combine(one));
    }

    /**
     * The merged mesh is one row, picked whole: unticking it, as the first part's row was named, leaves out every part
     * in it; ticking a part merged into it, by name, is ticking nothing listed.
     */
    @Test
    void theMergedMeshIsPickedWhole() {
        Mesh a = fixed("a", triangle(0, 0, null));
        Mesh b = fixed("b", triangle(0, 2, null));
        Mesh c = fixed("c", triangle(0, 4, null));
        ImportResult combined = StaticMeshCombine.combine(
                result(List.of(a, b, c), Map.of("a", List.of("m"), "b", List.of("m"), "c", List.of("m"))));
        assertEquals(List.of("a"), combined.meshes().stream().map(Mesh::name).toList());
        assertEquals(9, combined.meshes().getFirst().submesh(0).vertexCount(), "all three");

        List<String> rows = List.of("a");
        ImportSelection withoutA = ImportSelection.ALL.withItem(ImportedKind.MESH, "a", false, rows);
        assertEquals(List.of(), withoutA.apply(combined, "model").meshes(), "dropped whole");
        ImportSelection withoutB = ImportSelection.ALL.withItem(ImportedKind.MESH, "b", false, List.of("a", "b", "c"));
        assertEquals(
                9,
                withoutB.apply(combined, "model").meshes().getFirst().submesh(0).vertexCount(),
                "a part left out before combining was switched on is in the row, which is ticked");
    }

    // ---- the setting ----

    /**
     * What every cache imported before the setting existed is stamped with: the record's hash as it was with ten
     * components, taken before the eleventh was added. A stamp that moved would re-import every source in a library
     * the first time the editor looked, after an update that changed nothing about them.
     */
    @Test
    void offStampsAsCachesWereStampedBeforeIt() {
        assertEquals(1315089519, ImportSettings.DEFAULT.stamp());
        assertEquals(90352123, new ImportSettings(1f, false, true, false, 0f).stamp());
        assertEquals(
                -1092441169,
                ImportSettings.DEFAULT
                        .withPhysicsAssetCreated(true)
                        .withHelperJointsBaked(true)
                        .withScale(0.5f)
                        .stamp());
        assertEquals(
                1483459692,
                ImportSettings.DEFAULT
                        .withSelection(ImportSelection.only(List.of(ImportedKind.MESH)))
                        .stamp());
        assertNotEquals(
                ImportSettings.DEFAULT.stamp(),
                ImportSettings.DEFAULT.withStaticMeshesCombined(true).stamp(),
                "on, the cache is made again");
    }

    @Test
    void aSourceKeepsItAndOneSavedBeforeItReadsOff() {
        SourceModel source =
                new SourceModel("scene.gltf", "uuid", ImportSettings.DEFAULT.withStaticMeshesCombined(true));
        var tag = SourceModelResource.INSTANCE.serializeResource(source, null);
        assertEquals(source, SourceModelResource.INSTANCE.deserializeResource(tag, null));

        ((CompoundTag) tag).getCompound("settings").remove("combineStaticMeshes");
        assertFalse(SourceModelResource.INSTANCE
                .deserializeResource(tag, null)
                .settings()
                .combineStaticMeshes());
        assertTrue(ImportSettingsEditor.hasSettingsFor(java.util.EnumSet.of(ImportedKind.MESH)));
    }
}
