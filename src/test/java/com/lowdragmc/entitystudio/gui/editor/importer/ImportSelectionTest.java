package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/**
 * What an import writes: a switch per kind, and single assets left out by name.
 */
class ImportSelectionTest {

    private static final List<String> CLIPS = List.of("Walk", "Run", "Jump");

    @Test
    void aKindSwitchedOffLeavesOutWhatTheFileGainsLater() {
        ImportSelection selection = ImportSelection.ALL.withKind(ImportedKind.ANIMATION, false);
        assertFalse(selection.includes(ImportedKind.ANIMATION, "Walk"));
        assertFalse(selection.includes(ImportedKind.ANIMATION, "Swim"), "a clip the file gains later stays out");
        assertTrue(selection.includes(ImportedKind.MESH, "Body"), "the other kinds are untouched");
    }

    @Test
    void anAssetLeftOutKeepsItsSiblingsAndLetsNewcomersIn() {
        ImportSelection selection = ImportSelection.ALL.withItem(ImportedKind.ANIMATION, "Walk", false, CLIPS);
        assertFalse(selection.includes(ImportedKind.ANIMATION, "Walk"));
        assertTrue(selection.includes(ImportedKind.ANIMATION, "Run"));
        assertTrue(
                selection.includes(ImportedKind.ANIMATION, "Swim"),
                "a clip the file gains later comes in the way its siblings did");
    }

    /** Emptied by hand, the kind is off — or the next clip the file gained would arrive unasked. */
    @Test
    void takingTheLastAssetOutSwitchesTheKindOff() {
        ImportSelection selection = ImportSelection.ALL;
        for (String clip : CLIPS) {
            selection = selection.withItem(ImportedKind.ANIMATION, clip, false, CLIPS);
        }
        assertFalse(selection.includesKind(ImportedKind.ANIMATION));
        assertFalse(selection.includes(ImportedKind.ANIMATION, "Swim"));
        assertTrue(selection.excluded().isEmpty(), "and a kind that is off keeps no list: " + selection);
    }

    @Test
    void tickingOneInAKindThatIsOffTakesOnlyThatOne() {
        ImportSelection selection = ImportSelection.ALL
                .withKind(ImportedKind.ANIMATION, false)
                .withItem(ImportedKind.ANIMATION, "Run", true, CLIPS);
        assertTrue(selection.includesKind(ImportedKind.ANIMATION));
        assertTrue(selection.includes(ImportedKind.ANIMATION, "Run"));
        assertFalse(selection.includes(ImportedKind.ANIMATION, "Walk"));
        assertFalse(selection.includes(ImportedKind.ANIMATION, "Jump"));
    }

    @Test
    void onlyTakesTheNamedKinds() {
        ImportSelection selection = ImportSelection.only(List.of(ImportedKind.MATERIAL));
        assertTrue(selection.includes(ImportedKind.MATERIAL, "Paint"));
        for (ImportedKind kind : List.of(ImportedKind.SKELETON, ImportedKind.MESH, ImportedKind.ANIMATION)) {
            assertFalse(selection.includesKind(kind), kind + " is off");
        }
    }

    /** What is written is the selection; a texture goes where a material that is written names it. */
    @Test
    void applyingKeepsTheSelectionAndOnlyTheTexturesItsMaterialsUse() {
        MaterialData painted = MaterialData.defaultMaterial("Painted")
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture("paint"));
        MaterialData glass = MaterialData.defaultMaterial("Glass")
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture("glass"));
        ImportResult result = new ImportResult(
                null,
                List.of(mesh("Body"), mesh("Sword")),
                List.of(painted, glass),
                List.of(
                        new ImportedTexture("paint", "image/png", new byte[] {1}),
                        new ImportedTexture("glass", "image/png", new byte[] {2})),
                List.of(clip("Walk"), clip("Run")),
                Map.of("Body", List.of("Painted"), "Sword", List.of("Glass")),
                List.of());

        ImportSelection selection = ImportSelection.ALL
                .withItem(ImportedKind.MATERIAL, "Glass", false, List.of("Painted", "Glass"))
                .withItem(ImportedKind.MESH, "Sword", false, List.of("Body", "Sword"))
                .withKind(ImportedKind.ANIMATION, false);
        ImportResult written = selection.apply(result, "model");

        assertEquals(List.of("Body"), written.meshes().stream().map(Mesh::name).toList());
        assertEquals(
                List.of("Painted"),
                written.materials().stream().map(MaterialData::name).toList());
        assertEquals(
                List.of("paint"),
                written.textures().stream().map(ImportedTexture::name).toList(),
                "the glass texture belongs to a material that is not written");
        assertTrue(written.clips().isEmpty());
        assertEquals(Map.of("Body", List.of("Painted")), written.meshMaterials());
    }

    @Test
    void itReadsBackWhatItWrote() {
        ImportSelection selection = ImportSelection.ALL
                .withKind(ImportedKind.SKELETON, false)
                .withItem(ImportedKind.ANIMATION, "Walk", false, CLIPS)
                .withItem(ImportedKind.ANIMATION, "走路", false, List.of("Walk", "走路", "Run"));
        assertEquals(selection, ImportSelection.fromTag(selection.toTag()));
        assertEquals(
                ImportSelection.ALL, ImportSelection.fromTag(new CompoundTag()), "nothing written reads as everything");
    }

    /**
     * The selection is part of the key a cached import is checked against. An enum's own hash is its identity, a
     * different number every launch, and would re-import the whole library every time the game started. This number
     * is what the names hash to, in any game.
     */
    @Test
    void theHashIsTheSameInEveryGame() {
        ImportSelection selection =
                new ImportSelection(Set.of(ImportedKind.ANIMATION), Map.of(ImportedKind.MESH, Set.of("Sword")));
        assertEquals(-587288236, selection.hashCode());
    }

    /** The source record carries it, so a re-import writes what was chosen the first time. */
    @Test
    void aSourceModelKeepsItsSelection() {
        ImportSettings settings = ImportSettings.DEFAULT.withSelection(
                ImportSelection.ALL.withItem(ImportedKind.ANIMATION, "Run", false, CLIPS));
        SourceModel source = new SourceModel("model.glb", "uuid", settings);
        var tag = SourceModelResource.INSTANCE.serializeResource(source, null);
        assertEquals(source, SourceModelResource.INSTANCE.deserializeResource(tag, null));
    }

    private static Mesh mesh(String name) {
        return new Mesh(name, new String[0], new Matrix4f[0], new SubMesh[] {
            new SubMesh(0, new float[9], new float[9], new float[6], null, null, null, new int[] {0, 1, 2})
        });
    }

    /**
     * Select All, Select None and Invert over the rows a filter shows: each row as ticking it would put it, the rows
     * not shown as they were, and the kind switched off when nothing is left and on when something is.
     */
    @Test
    void severalAssetsAtOnceAsTickingEachWould() {
        List<String> all = List.of("Walk", "Run", "Jump", "Swim");
        List<String> shown = List.of("Run", "Jump");
        ImportSelection walkOut = ImportSelection.ALL.withItem(ImportedKind.ANIMATION, "Walk", false, all);

        ImportSelection none = walkOut.withItems(ImportedKind.ANIMATION, shown, name -> false, all);
        assertEquals(Set.of("Swim"), included(none, all), "the shown ones out, the hidden ones as they were");
        assertEquals(
                walkOut.withItem(ImportedKind.ANIMATION, "Run", false, all)
                        .withItem(ImportedKind.ANIMATION, "Jump", false, all),
                none,
                "as unticking them one at a time");

        ImportSelection off = none.withItems(ImportedKind.ANIMATION, List.of("Swim"), name -> false, all);
        assertFalse(off.includesKind(ImportedKind.ANIMATION), "nothing left: the kind is off");
        assertEquals(ImportSelection.ALL.withKind(ImportedKind.ANIMATION, false), off);

        ImportSelection some = off.withItems(ImportedKind.ANIMATION, shown, name -> true, all);
        assertEquals(Set.of("Run", "Jump"), included(some, all), "on again with only those");
        assertTrue(some.includesKind(ImportedKind.ANIMATION));

        ImportSelection inverted = walkOut.withItems(
                ImportedKind.ANIMATION, all, name -> !walkOut.includes(ImportedKind.ANIMATION, name), all);
        assertEquals(Set.of("Walk"), included(inverted, all), "every tick turned over");
        assertEquals(walkOut, walkOut.withItems(ImportedKind.ANIMATION, List.of(), name -> false, all), "none shown");
        assertEquals(
                ImportSelection.ALL,
                ImportSelection.ALL.withItems(ImportedKind.ANIMATION, shown, name -> true, all),
                "ticking the ticked changes nothing, so the rows hand nothing on");
    }

    private static Set<String> included(ImportSelection selection, List<String> all) {
        Set<String> in = new java.util.HashSet<>();
        for (String name : all) {
            if (selection.includes(ImportedKind.ANIMATION, name)) {
                in.add(name);
            }
        }
        return in;
    }

    /** The import list's filter: plain text anywhere, in any case; a regular expression found anywhere, in any case. */
    @Test
    void theFilterMatchesTheGroupAndTheName() {
        String key = "House / Roof" + MeshGroup.SEPARATOR + "Iron.001";
        assertTrue(ImportSettingsEditor.matcher("", false).test(key));
        assertTrue(ImportSettingsEditor.matcher("roof", false).test(key), "the group, in another case");
        assertTrue(ImportSettingsEditor.matcher("IRON", false).test(key));
        assertFalse(ImportSettingsEditor.matcher("iron.0012", false).test(key));
        assertTrue(ImportSettingsEditor.matcher("roof / iron", false).test(key), "the group and the name together");
        assertFalse(ImportSettingsEditor.matcher("i.on", false).test(key), "plain text is not a pattern");
        assertTrue(ImportSettingsEditor.matcher("i.on", true).test(key));
        assertTrue(ImportSettingsEditor.matcher("^house / r", true).test(key), "found from the start of the group");
        assertTrue(ImportSettingsEditor.matcher("\\.\\d+$", true).test(key));
        assertFalse(ImportSettingsEditor.matcher("^iron", true).test(key));
        assertTrue(ImportSettingsEditor.matcher("屋", false).test("主屋 / 铁"), "any script");
        assertEquals(null, ImportSettingsEditor.matcher("iron(", true), "one that does not compile");
        assertTrue(ImportSettingsEditor.matcher("iron(", false).test("iron(1)"), "as plain text it is fine");
    }

    private static Clip clip(String name) {
        return new Clip(name, 1f, true, new Track[0], Clip.NO_NOTIFIES, null);
    }
}
