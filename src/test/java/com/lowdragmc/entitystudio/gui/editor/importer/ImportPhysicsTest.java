package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.test.gametest.PhysicsTestModels;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A physics asset made with a model when the import is asked to (Unreal's Create Physics Asset, off here by default): for a
 * skeleton with something skinned to it, only.
 */
class ImportPhysicsTest {

    private static final ImportSettings ASKED = ImportSettings.DEFAULT.withPhysicsAssetCreated(true);

    @TempDir
    Path folder;

    private static ImportResult humanoid() {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        return new ImportResult(model.skeleton(), model.meshes(), List.of(), List.of(), List.of(), Map.of(), List.of());
    }

    @Test
    void offByDefaultNoneIsMade() {
        assertFalse(ImportSettings.DEFAULT.createPhysicsAsset());
        assertNull(ImportPhysics.withPhysics(humanoid(), ImportSettings.DEFAULT).physics());
        assertTrue(
                ASKED.withScale(2).withSelection(ImportSelection.ALL).createPhysicsAsset(),
                "kept through the other choices");
    }

    @Test
    void aSkinnedModelHasItsBodiesAndJointsMade() {
        ImportResult made = ImportPhysics.withPhysics(humanoid(), ASKED);
        assertNotNull(made.physics());
        assertFalse(made.physics().bodies.isEmpty(), "bodies on its bones");
        assertFalse(made.physics().constraints.isEmpty(), "and joints between them");
        assertEquals(List.of("humanoid"), ImportedKind.PHYSICS.names(made, "humanoid"), "named as the skeleton is");
    }

    @Test
    void noSkeletonOrNothingSkinnedMakesNone() {
        Mesh still = new Mesh("Still", new String[0], new Matrix4f[0], new SubMesh[] {
            new SubMesh(0, new float[9], new float[9], new float[6], null, null, null, new int[] {0, 1, 2})
        });
        ImportResult prop =
                new ImportResult(null, List.of(still), List.of(), List.of(), List.of(), Map.of(), List.of());
        assertNull(ImportPhysics.withPhysics(prop, ASKED).physics(), "a prop has no skeleton");
        ImportResult rigOnly = new ImportResult(
                humanoid().skeleton(), List.of(still), List.of(), List.of(), List.of(), Map.of(), List.of());
        assertNull(
                ImportPhysics.withPhysics(rigOnly, ASKED).physics(), "nothing skinned to the skeleton: nothing to fit");
    }

    @Test
    void theSelectionKeepsItOrLeavesItOut() {
        ImportResult made = ImportPhysics.withPhysics(humanoid(), ASKED);
        assertNotNull(ImportSelection.ALL.apply(made, "humanoid").physics(), "kept with everything");
        ImportSelection without = ImportSelection.ALL.withKind(ImportedKind.PHYSICS, false);
        assertNull(without.apply(made, "humanoid").physics(), "left out with its kind");
    }

    @Test
    void writtenAsAFileItReadsBackTheSame() throws Exception {
        ImportResult made = ImportPhysics.withPhysics(humanoid(), ASKED);
        ModelImport.Scan scan =
                new ModelImport.Scan(new File("humanoid.glb"), ImportSettings.DEFAULT, made, "humanoid");
        List<ImportIssue> issues = new ArrayList<>();
        List<ModelImport.Written> written = ModelImport.writeAssets(
                scan,
                ImportSelection.ALL,
                folder.toFile(),
                ModelImport.OnConflict.KEEP_BOTH,
                file -> "texture:" + file,
                issues);
        assertTrue(issues.isEmpty(), "issues: " + issues);
        ModelImport.Written physics = written.stream()
                .filter(w -> w.kind() == ImportedKind.PHYSICS)
                .findFirst()
                .orElseThrow();
        assertTrue(physics.file().getName().endsWith(ImportedKind.PHYSICS.extension()));
        var wrapper = net.minecraft.nbt.NbtIo.read(physics.file().toPath());
        PhysicsAsset back = (PhysicsAsset) ImportedKind.PHYSICS.decode(wrapper.getCompound("data"));
        assertEquals(made.physics(), back);
    }

    @Test
    void itIsShapedBySizeAndFacing() {
        Set<ImportedKind> physicsOnly = EnumSet.of(ImportedKind.PHYSICS);
        assertTrue(ImportSettingsEditor.hasSettingsFor(physicsOnly), "the bodies are fitted to the scaled, turned rig");
    }

    /** The source record keeps it ticked, so its cache is made again with one. */
    @Test
    void aSourceModelKeepsItTicked() {
        SourceModel source = new SourceModel("model.glb", "uuid", ASKED.withScale(2));
        var tag = com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource.INSTANCE.serializeResource(
                source, null);
        SourceModel back =
                com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource.INSTANCE.deserializeResource(
                        tag, null);
        assertEquals(source, back);
        assertTrue(back.settings().createPhysicsAsset());
        assertTrue(ASKED.hashCode() != ImportSettings.DEFAULT.hashCode(), "a cache stamped unticked is made again");
    }
}
