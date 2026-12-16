package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/** Combine Meshes: which meshes merge, how, and a setting that leaves every earlier import as it was. */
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

    /** A triangle at {@code x} hung under {@code joint}, as the importer makes a mesh a joint moves. */
    private static Mesh rigid(String name, String joint, float x) {
        return new Mesh(
                name, new String[] {joint}, new Matrix4f[] {new Matrix4f().translation(-1, -2, 0)}, new SubMesh[] {
                    new SubMesh(
                            0,
                            new float[] {x, 0, 0, x + 1, 0, 0, x, 1, 0},
                            new float[] {0, 0, 1, 0, 0, 1, 0, 0, 1},
                            new float[] {0, 0, 1, 0, 0, 1},
                            null,
                            new byte[12],
                            new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0},
                            new int[] {0, 1, 2})
                });
    }

    private static final byte[] RED_VERTICES = {
        (byte) 0xFF, 0, 0, (byte) 0xFF, (byte) 0xFF, 0, 0, (byte) 0xFF, (byte) 0xFF, 0, 0, (byte) 0xFF
    };

    private static final MeshGroup HOUSE = MeshGroup.of(0, "House", MeshGroup.ROOT);
    private static final MeshGroup ROOF = MeshGroup.of(3, "Roof", HOUSE);
    private static final MeshGroup WALLS = MeshGroup.of(5, "Walls", HOUSE);
    private static final MeshGroup DOOR = MeshGroup.of(6, "Door", WALLS);
    private static final MeshGroup CHIMNEY = MeshGroup.of(8, "Chimney", HOUSE);

    private static ImportResult result(List<Mesh> meshes, Map<String, List<String>> materials) {
        return new ImportResult(null, meshes, List.of(), List.of(), List.of(), materials, List.of());
    }

    /** {@code meshes}, all on material {@code m}, each in the group given. */
    private static ImportResult grouped(List<Mesh> meshes, Map<String, MeshGroup> groups) {
        Map<String, List<String>> materials = new LinkedHashMap<>();
        for (Mesh mesh : meshes) {
            materials.put(mesh.name(), List.of("m"));
        }
        return new ImportResult(null, meshes, List.of(), List.of(), List.of(), materials, List.of(), null, groups);
    }

    private static List<String> names(ImportResult result) {
        return result.meshes().stream().map(Mesh::name).toList();
    }

    @Test
    void piecesOfOneMaterialBecomeOneSlotInOrderOfFirstUse() {
        Mesh table = fixed("table", triangle(0, 0, null));
        Mesh chair = fixed("chair", triangle(0, 2, RED_VERTICES), triangle(1, 4, null));
        ImportResult combined = StaticMeshCombine.combine(
                result(List.of(table, chair), Map.of("table", List.of("wood"), "chair", List.of("cloth", "wood"))),
                CombineMeshes.ALL);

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
                result(List.of(plain, painted), Map.of("plain", List.of("m"), "painted", List.of("m"))),
                CombineMeshes.ALL);

        byte[] colors = combined.meshes().getFirst().submesh(0).colors();
        for (int i = 0; i < 12; i++) {
            assertEquals((byte) 0xFF, colors[i], "the plain piece's channel " + i);
        }
        assertArrayEquals(RED_VERTICES, java.util.Arrays.copyOfRange(colors, 12, 24));
    }

    /** A skin of two joints, one triangle weighted across both. */
    private static Mesh skin(String name) {
        return new Mesh(
                name, new String[] {"root", "spine"}, new Matrix4f[] {new Matrix4f(), new Matrix4f()}, new SubMesh[] {
                    new SubMesh(
                            0,
                            new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0},
                            new float[] {0, 0, 1, 0, 0, 1, 0, 0, 1},
                            new float[] {0, 0, 1, 0, 0, 1},
                            null,
                            new byte[] {0, 1, 0, 0, 0, 1, 0, 0, 1, 0, 0, 0},
                            new float[] {0.5f, 0.5f, 0, 0, 0.5f, 0.5f, 0, 0, 1, 0, 0, 0},
                            new int[] {0, 1, 2})
                });
    }

    @Test
    void aSkinAndOneWithShapesStayApartWhereTheyWere() {
        Mesh body = skin("body");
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
        Mesh other = skin("other");
        for (CombineMeshes mode : List.of(CombineMeshes.ALL, CombineMeshes.BY_GROUP)) {
            ImportResult combined = StaticMeshCombine.combine(
                    result(
                            List.of(body, floor, face, other, wall),
                            Map.of(
                                    "body", List.of("skin"),
                                    "floor", List.of("stone"),
                                    "face", List.of("skin"),
                                    "other", List.of("skin"),
                                    "wall", List.of("stone"))),
                    mode);

            assertEquals(
                    List.of("body", "floor", "face", "other"),
                    names(combined),
                    mode + ": the merged one where the first of its parts was");
            assertSame(body, combined.meshes().get(0), "a skin of two joints, even beside one of the same");
            assertSame(face, combined.meshes().get(2));
            assertSame(other, combined.meshes().get(3));
            assertEquals(List.of("skin"), combined.meshMaterials().get("face"));
            assertEquals(List.of("stone"), combined.meshMaterials().get("floor"));
            assertEquals(6, combined.meshes().get(1).submesh(0).vertexCount(), "the floor and the wall");
        }
    }

    @Test
    void nothingToMergeIsLeftAsItWas() {
        ImportResult one = result(List.of(fixed("prop", triangle(0, 0, null))), Map.of("prop", List.of("m")));
        assertSame(one, StaticMeshCombine.combine(one, CombineMeshes.ALL));
        assertSame(one, StaticMeshCombine.combine(one, CombineMeshes.BY_GROUP));
        ImportResult two = grouped(
                List.of(fixed("a", triangle(0, 0, null)), fixed("b", triangle(0, 2, null))),
                Map.of("a", ROOF, "b", WALLS));
        assertSame(two, StaticMeshCombine.combine(two, CombineMeshes.NONE));
        assertSame(two, StaticMeshCombine.combine(two, CombineMeshes.BY_GROUP), "a mesh a group");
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
                result(List.of(a, b, c), Map.of("a", List.of("m"), "b", List.of("m"), "c", List.of("m"))),
                CombineMeshes.ALL);
        assertEquals(List.of("a"), names(combined));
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

    // ---- by group ----

    /**
     * The meshes side by side under one node merge, named after it, where the first of them was; a group inside a group
     * merges on its own; the meshes under no node are one group, named after their first; a group of one mesh is left
     * as it was. A merged group is in the group its node was in, so its row says where it is and the filter finds it
     * by the same words as before.
     */
    @Test
    void byGroupMergesWhatSitsSideBySideUnderOneNode() {
        Map<String, MeshGroup> groups = new HashMap<>();
        groups.put("tile_1", ROOF);
        groups.put("tile_2", ROOF);
        groups.put("brick_1", WALLS);
        groups.put("handle", DOOR);
        groups.put("hinge", DOOR);
        groups.put("brick_2", WALLS);
        groups.put("lamp", MeshGroup.ROOT);
        groups.put("stack", CHIMNEY);
        ImportResult combined = StaticMeshCombine.combine(
                grouped(
                        List.of(
                                fixed("tile_1", triangle(0, 0, null)),
                                fixed("tile_2", triangle(0, 2, null)),
                                fixed("brick_1", triangle(0, 4, null)),
                                fixed("handle", triangle(0, 6, null)),
                                fixed("hinge", triangle(0, 8, null)),
                                fixed("brick_2", triangle(0, 10, null)),
                                fixed("lamp", triangle(0, 12, null)),
                                fixed("post", triangle(0, 14, null)),
                                fixed("stack", triangle(0, 16, null))),
                        groups),
                CombineMeshes.BY_GROUP);

        assertEquals(List.of("Roof", "Walls", "Door", "lamp", "stack"), names(combined));
        for (int i = 0; i < 4; i++) {
            assertEquals(
                    6,
                    combined.meshes().get(i).submesh(0).vertexCount(),
                    names(combined).get(i));
        }
        assertEquals(10f, combined.meshes().get(1).submesh(0).positions()[9], "the second brick, where it was");
        assertEquals(
                Map.of(
                        "Roof", "House",
                        "Walls", "House",
                        "Door", "House / Walls",
                        "stack", "House / Chimney"),
                ModelImport.groupPaths(combined));
        assertEquals(MeshGroup.ROOT, combined.groupOf("lamp"), "the lamp and the post were under no node");
        assertEquals(List.of("m"), combined.meshMaterials().get("Door"));
    }

    /**
     * A group's name taken by a mesh left as it was, in any case, or by another group of that name, is numbered: on
     * Windows two files differing in case only are one. One no file can be named is made one.
     */
    @Test
    void aGroupNameTakenIsNumbered() {
        MeshGroup otherRoof = MeshGroup.of(9, "Roof", MeshGroup.of(7, "Barn", MeshGroup.ROOT));
        MeshGroup bad = MeshGroup.of(11, "Shed: back?", MeshGroup.ROOT);
        Map<String, MeshGroup> groups = new HashMap<>();
        groups.put("a", ROOF);
        groups.put("b", ROOF);
        groups.put("roof", WALLS);
        groups.put("c", otherRoof);
        groups.put("d", otherRoof);
        groups.put("e", bad);
        groups.put("f", bad);
        ImportResult combined = StaticMeshCombine.combine(
                grouped(
                        List.of(
                                fixed("a", triangle(0, 0, null)),
                                fixed("b", triangle(0, 2, null)),
                                fixed("roof", triangle(0, 4, null)),
                                fixed("c", triangle(0, 6, null)),
                                fixed("d", triangle(0, 8, null)),
                                fixed("e", triangle(0, 10, null)),
                                fixed("f", triangle(0, 12, null))),
                        groups),
                CombineMeshes.BY_GROUP);

        assertEquals(List.of("Roof_2", "roof", "Roof_3", "Shed_ back_"), names(combined));
        assertEquals(combined.meshes().size(), combined.meshMaterials().size(), "a material list each, by its name");
    }

    /**
     * Meshes a joint moves merge only with the others on that joint, keeping it, and its inverse bind, and the weights
     * that hold every vertex to it; by group, only within the group. With everything merged they are named after the
     * joint. One alone on its joint is left as it was.
     */
    @Test
    void meshesOnOneBoneMergeKeepingTheBone() {
        Mesh sword = rigid("sword", "hand", 0);
        Mesh guard = rigid("guard", "hand", 2);
        Mesh boot = rigid("boot", "foot", 4);
        Mesh shield = fixed("shield", triangle(0, 6, null));
        Mesh helm = fixed("helm", triangle(0, 8, null));
        Mesh dagger = rigid("dagger", "hand", 10);
        Map<String, MeshGroup> groups = new HashMap<>();
        for (String name : List.of("sword", "guard", "boot", "shield", "helm")) {
            groups.put(name, ROOF);
        }
        groups.put("dagger", WALLS);
        ImportResult input = grouped(List.of(sword, guard, boot, shield, helm, dagger), groups);

        ImportResult byGroup = StaticMeshCombine.combine(input, CombineMeshes.BY_GROUP);
        assertEquals(List.of("Roof", "boot", "Roof_2", "dagger"), names(byGroup));
        assertSame(boot, byGroup.meshes().get(1));
        assertSame(dagger, byGroup.meshes().get(3), "the same joint, in another group");
        assertOnHand(byGroup.meshes().getFirst(), sword);
        assertEquals(0, byGroup.meshes().get(2).skinJointCount(), "the shield and the helm stay static");

        ImportResult all = StaticMeshCombine.combine(input, CombineMeshes.ALL);
        assertEquals(List.of("hand", "boot", "shield"), names(all));
        Mesh hand = all.meshes().getFirst();
        assertOnHand(hand, sword);
        assertEquals(9, hand.submesh(0).vertexCount(), "the sword, the guard and the dagger");
        assertEquals(10f, hand.submesh(0).positions()[18], "the dagger after them, where it was");
    }

    private static void assertOnHand(Mesh merged, Mesh first) {
        assertEquals(1, merged.skinJointCount());
        assertEquals("hand", merged.skinJointName(0));
        assertEquals(first.inverseBind(0), merged.inverseBind(0));
        assertNotSame(first.inverseBind(0), merged.inverseBind(0), "a copy: the meshes do not share a matrix");
        SubMesh piece = merged.submesh(0);
        assertTrue(piece.isSkinned());
        for (int v = 0; v < piece.vertexCount(); v++) {
            assertEquals(0, piece.joints()[v * 4], "vertex " + v + " on the joint");
            assertEquals(1f, piece.weights()[v * 4], "vertex " + v + " wholly");
        }
    }

    // ---- the setting ----

    /**
     * What every cache imported before the setting existed is stamped with: the record's hash as it was with ten
     * components, taken before the eleventh was added. A stamp that moved would re-import every source in a library
     * the first time the editor looked, after an update that changed nothing about them. The modes' stamps are
     * literals too, so renaming or reordering them changes no cache.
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
        assertEquals(
                2113070656,
                ImportSettings.DEFAULT.withMeshesCombined(CombineMeshes.ALL).stamp());
        assertEquals(
                2113069427,
                ImportSettings.DEFAULT
                        .withMeshesCombined(CombineMeshes.BY_GROUP)
                        .stamp());
    }

    @Test
    void aSourceKeepsItAndOneSavedBeforeItReadsNone() {
        for (CombineMeshes mode : CombineMeshes.values()) {
            SourceModel source = new SourceModel("scene.gltf", "uuid", ImportSettings.DEFAULT.withMeshesCombined(mode));
            var tag = SourceModelResource.INSTANCE.serializeResource(source, null);
            assertEquals(source, SourceModelResource.INSTANCE.deserializeResource(tag, null), mode.name());
        }

        var tag = SourceModelResource.INSTANCE.serializeResource(
                new SourceModel("scene.gltf", "uuid", ImportSettings.DEFAULT.withMeshesCombined(CombineMeshes.ALL)),
                null);
        ((CompoundTag) tag).getCompound("settings").remove("combineMeshes");
        assertEquals(
                CombineMeshes.NONE,
                SourceModelResource.INSTANCE
                        .deserializeResource(tag, null)
                        .settings()
                        .combineMeshes());
        assertEquals(CombineMeshes.NONE, CombineMeshes.ofKey("by_layer"), "a mode this version does not know");
        assertEquals(CombineMeshes.BY_GROUP, CombineMeshes.ofKey(CombineMeshes.BY_GROUP.key()));
        assertTrue(ImportSettingsEditor.hasSettingsFor(java.util.EnumSet.of(ImportedKind.MESH)));
    }
}
