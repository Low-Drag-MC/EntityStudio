package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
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
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Writing a model's contents as separate assets: only what is picked, under free names or over the
 * old ones, and each material with its textures beside it.
 */
class ModelImportTest {

    @TempDir
    Path folder;

    private static final byte[] PAINT = {1, 2, 3};

    private static ModelImport.Scan scan() {
        MaterialData painted = MaterialData.defaultMaterial("Painted")
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture("paint"));
        ImportResult result = new ImportResult(
                null,
                List.of(mesh("Body")),
                List.of(painted),
                List.of(new ImportedTexture("paint", "image/png", PAINT)),
                List.of(clip("Walk"), clip("Run")),
                Map.of("Body", List.of("Painted")),
                List.of());
        return new ModelImport.Scan(new File("model.glb"), ImportSettings.DEFAULT, result, "model", result);
    }

    /**
     * What a material names its texture by here. In the game it is LDLib2's {@code file(...)} path
     * reference, which a unit test cannot build — the registry behind it needs a loaded mod list.
     */
    private static final String REF = "texture:";

    private List<ModelImport.Written> write(ImportSelection selection, ModelImport.OnConflict onConflict) {
        List<ImportIssue> issues = new ArrayList<>();
        var written = ModelImport.writeAssets(
                scan(), selection, folder.toFile(), onConflict, file -> REF + file.getAbsolutePath(), issues);
        assertTrue(issues.isEmpty(), "issues: " + issues);
        return written;
    }

    @Test
    void writesWhatIsPickedAsTheResourceFilesItsTypesRead() throws IOException {
        write(
                ImportSelection.only(List.of(ImportedKind.ANIMATION))
                        .withItem(ImportedKind.ANIMATION, "Run", false, List.of("Walk", "Run")),
                ModelImport.OnConflict.KEEP_BOTH);

        File walk = folder.resolve("Walk" + ImportedKind.ANIMATION.extension()).toFile();
        assertTrue(walk.isFile());
        assertFalse(
                folder.resolve("Run" + ImportedKind.ANIMATION.extension())
                        .toFile()
                        .exists(),
                "Run was left out");
        assertFalse(
                folder.resolve("Body" + ImportedKind.MESH.extension()).toFile().exists(), "meshes were not picked");
        // FileResourceProvider's own wrapper, so every reader in the library takes it
        CompoundTag wrapper = NbtIo.read(walk.toPath());
        assertEquals(ImportedKind.ANIMATION.resource().getName(), wrapper.getString("type"));
        assertEquals("Walk", ((Clip) ImportedKind.ANIMATION.decode(wrapper.getCompound("data"))).name());
    }

    @Test
    void keepingBothWritesBesideTheOneThereAndReplacingWritesOverIt() throws IOException {
        ImportSelection clips = ImportSelection.only(List.of(ImportedKind.ANIMATION));
        write(clips, ModelImport.OnConflict.KEEP_BOTH);
        long firstStamp = folder.resolve("Walk" + ImportedKind.ANIMATION.extension())
                .toFile()
                .length();

        var again = write(clips, ModelImport.OnConflict.KEEP_BOTH);
        assertTrue(
                folder.resolve("Walk_1" + ImportedKind.ANIMATION.extension())
                        .toFile()
                        .isFile(),
                "kept both");
        assertTrue(again.stream().noneMatch(ModelImport.Written::replaced));
        assertEquals(
                new File(folder.toFile(), "Walk_2" + ImportedKind.ANIMATION.extension()),
                ModelImport.target(folder.toFile(), ImportedKind.ANIMATION, "Walk", ModelImport.OnConflict.KEEP_BOTH),
                "and the next free name is the one after");

        var replaced = write(clips, ModelImport.OnConflict.REPLACE);
        assertTrue(replaced.stream().allMatch(ModelImport.Written::replaced), "written over: " + replaced);
        assertFalse(
                folder.resolve("Walk_2" + ImportedKind.ANIMATION.extension())
                        .toFile()
                        .exists(),
                "replacing makes no new name");
        assertEquals(
                firstStamp,
                folder.resolve("Walk" + ImportedKind.ANIMATION.extension())
                        .toFile()
                        .length());
    }

    /**
     * A material written out on its own has to find its texture. Inside a cache the texture is
     * found by name among the caches; out here that would draw untextured, so the material names
     * the file written beside it.
     */
    @Test
    void aMaterialIsWrittenWithItsTextureBesideItAndBoundToThatFile() throws IOException {
        write(ImportSelection.only(List.of(ImportedKind.MATERIAL)), ModelImport.OnConflict.KEEP_BOTH);

        File texture = folder.resolve("paint.png").toFile();
        assertTrue(texture.isFile(), "the texture is beside the material");
        assertArrayEquals(PAINT, Files.readAllBytes(texture.toPath()));
        assertEquals(
                texture.getCanonicalFile(),
                fileOf(readMaterial("Painted").baseColor().ref()));
    }

    /** Importing a model's materials twice does not leave a copy of each texture behind. */
    @Test
    void theSamePictureIsNotWrittenAgain() throws IOException {
        ImportSelection materials = ImportSelection.only(List.of(ImportedKind.MATERIAL));
        write(materials, ModelImport.OnConflict.KEEP_BOTH);
        var again = write(materials, ModelImport.OnConflict.KEEP_BOTH);

        assertFalse(folder.resolve("paint_1.png").toFile().exists(), "the file there already has these bytes");
        assertTrue(again.stream().noneMatch(one -> one.kind() == null), "no texture was written: " + again);
        assertEquals(
                folder.resolve("paint.png").toFile().getCanonicalFile(),
                fileOf(readMaterial("Painted_1").baseColor().ref()),
                "the second material uses the first one's texture");
    }

    /** A different picture under a taken name is a conflict like any other. */
    @Test
    void aDifferentPictureUnderATakenNameKeepsBoth() throws IOException {
        Files.write(folder.resolve("paint.png"), new byte[] {9});
        write(ImportSelection.only(List.of(ImportedKind.MATERIAL)), ModelImport.OnConflict.KEEP_BOTH);

        assertArrayEquals(new byte[] {9}, Files.readAllBytes(folder.resolve("paint.png")), "the old one is untouched");
        assertArrayEquals(PAINT, Files.readAllBytes(folder.resolve("paint_1.png")));
        assertEquals(
                folder.resolve("paint_1.png").toFile().getCanonicalFile(),
                fileOf(readMaterial("Painted").baseColor().ref()));
    }

    /** The file a material's texture reference names — see {@link #REF}. */
    private static File fileOf(String ref) throws IOException {
        assertTrue(ref.startsWith(REF), "bound to the file, not by name: " + ref);
        return new File(ref.substring(REF.length())).getCanonicalFile();
    }

    /** A finding made once per channel is one line that says how many times. */
    @Test
    void theReportFoldsRepeatsIntoOneLine() {
        var lines = ImportReport.fold(List.of(
                ImportIssue.warning("anim_target_skipped", "'Walk': channel targets a non-joint node; skipped."),
                ImportIssue.info("no_uv", "TEXCOORD_0 missing; zero UVs assigned."),
                ImportIssue.warning("anim_target_skipped", "'Run': channel targets a non-joint node; skipped."),
                ImportIssue.warning("anim_target_skipped", "'Jump': channel targets a non-joint node; skipped.")));
        assertEquals(2, lines.size());
        assertEquals(3, lines.get(0).count());
        assertTrue(lines.get(0).text().contains("×3"), lines.get(0).text());
        assertTrue(
                lines.get(0).text().contains("'Walk'"),
                "the first one's words: " + lines.get(0).text());
        assertEquals("no_uv", lines.get(1).code());
        assertFalse(lines.get(1).text().contains("×"), "a finding made once says so once");
    }

    private MaterialData readMaterial(String name) throws IOException {
        CompoundTag wrapper = NbtIo.read(folder.resolve(name + ImportedKind.MATERIAL.extension()));
        return (MaterialData) ImportedKind.MATERIAL.decode(wrapper.getCompound("data"));
    }

    private static Mesh mesh(String name) {
        return new Mesh(name, new String[0], new Matrix4f[0], new SubMesh[] {
            new SubMesh(0, new float[9], new float[9], new float[6], null, null, null, new int[] {0, 1, 2})
        });
    }

    private static Clip clip(String name) {
        return new Clip(name, 1f, true, new Track[0], Clip.NO_NOTIFIES, null);
    }
}
