package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.testsupport.AssetsDir;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>An import may only ever overwrite its own output.</b>
 *
 * <p>The importer regenerates a default prefab whose format is older than {@link PrefabFile#VERSION}.
 * It used to decide that from the file's path alone, and a path cannot tell the import's output from
 * the prefab an author built on top of it under the same name — so the next version bump would have
 * overwritten every one of those, silently, the first time its model was opened.
 */
class PrefabFileTest {

    @TempDir
    Path dir;

    @AfterEach
    void restoreAssets() {
        AssetsDir.restore();
    }

    private PrefabFile file(String name) {
        return new PrefabFile(dir.resolve(name + PrefabFile.EXTENSION).toFile());
    }

    /** Rewrites a file's version in place, the way a file from an older build looks on disk. */
    private static void age(File file, int version) throws Exception {
        CompoundTag tag = NbtIo.read(file.toPath());
        tag.putInt("version", version);
        NbtIo.write(tag, file.toPath());
    }

    @Test
    void aFileThatDoesNotExistMayBeWritten() {
        assertTrue(file("absent").mayBeRegenerated());
    }

    @Test
    void anOldFileAPersonSavedIsNeverRegenerated() throws Exception {
        PrefabFile saved = file("character");
        assertTrue(saved.write(new ESObject("character")));
        age(saved.file(), 1);
        assertFalse(saved.isGenerated(), "a person's save carries no import mark");
        assertFalse(saved.mayBeRegenerated(),
                "however old it is, it may be the only copy of somebody's work");
    }

    @Test
    void anOldFileAnImportWroteMayBeRegenerated() throws Exception {
        PrefabFile generated = file("fox");
        assertTrue(generated.writeGenerated(new ESObject("fox")));
        assertTrue(generated.isGenerated());
        age(generated.file(), PrefabFile.VERSION - 1);
        assertTrue(generated.mayBeRegenerated(),
                "the importer can reproduce its own older output exactly, so it should");
    }

    @Test
    void aCurrentImportIsLeftAlone() {
        PrefabFile generated = file("fox");
        assertTrue(generated.writeGenerated(new ESObject("fox")));
        assertFalse(generated.mayBeRegenerated(), "nothing to gain from rewriting a current file");
    }

    /** The first save by a person is what takes a file out of the importer's hands. */
    @Test
    void savingAnImportTakesItOutOfTheImportersHands() throws Exception {
        PrefabFile prefab = file("fox");
        assertTrue(prefab.writeGenerated(new ESObject("fox")));
        assertTrue(prefab.write(new ESObject("fox, edited")));
        assertFalse(prefab.isGenerated());
        age(prefab.file(), 1);
        assertFalse(prefab.mayBeRegenerated());
    }

    /** The editor writes {@link PrefabFile#toTag}; if that ever carried the mark, every save would. */
    @Test
    void theDocumentFormatNeverCarriesTheMark() {
        assertFalse(PrefabFile.toTag(new ESObject("root")).contains("generated"));
    }

    // ---- import generations: what an import writes changing, apart from the format (doc 42 §8) ----

    /** Takes the generation out of a file, the way one an earlier import wrote looks on disk. */
    private static void fromAnEarlierGeneration(File file) throws Exception {
        CompoundTag tag = NbtIo.read(file.toPath());
        tag.remove("importGeneration");
        NbtIo.write(tag, file.toPath());
    }

    @Test
    void anImportOfAnEarlierGenerationMayBeRegenerated() throws Exception {
        PrefabFile generated = file("fox");
        assertTrue(generated.writeGenerated(new ESObject("fox")));
        fromAnEarlierGeneration(generated.file());
        assertEquals(PrefabFile.VERSION, generated.version(), "a current format");
        assertTrue(generated.mayBeRegenerated(),
                "but a copy of the model where an import now writes a variant of it — nobody's work, so written again");
    }

    @Test
    void aPersonsFileIsNotOfAnyGeneration() throws Exception {
        PrefabFile saved = file("fox");
        assertTrue(saved.writeGenerated(new ESObject("fox")));
        assertTrue(saved.write(new ESObject("fox, edited")));
        fromAnEarlierGeneration(saved.file());
        assertFalse(saved.mayBeRegenerated(), "a generation older than the import's is no reason to touch it");
    }

    @Test
    void theLoaderWritesAnEarlierGenerationAgainAtTheCurrentOne() throws Exception {
        AssetsDir.pointAt(dir);
        ResourceLocation id = PrefabLoader.defaultId("fox");
        assertTrue(PrefabLoader.writeGenerated(id, () -> new ESObject("a copy of the model")));
        fromAnEarlierGeneration(PrefabLoader.fileFor(id));

        assertTrue(PrefabLoader.writeGenerated(id, () -> new ESObject("a variant of it")));
        assertEquals("a variant of it", new PrefabFile(PrefabLoader.fileFor(id)).readTree().name());
        assertFalse(new PrefabFile(PrefabLoader.fileFor(id)).mayBeRegenerated(), "and then it is current");
    }

    // ---- the model prefab: an import's derived output (doc 42 §8) ----

    @Test
    void aModelPrefabSaysItIsOneAndWhatItWasImportedFrom() {
        CompoundTag model = PrefabFile.modelTag(new ESObject("fox"), "fox.glb");
        assertTrue(PrefabFile.isModel(model));
        assertEquals("fox.glb", PrefabFile.modelSource(model));
        assertEquals("fox", PrefabFile.fromTag(model).name(), "and reads as any prefab does");
    }

    /** Saving through the editor must not make a person's prefab look like an import's model. */
    @Test
    void theDocumentFormatIsNeverAModel() {
        CompoundTag saved = PrefabFile.toTag(new ESObject("fox"));
        assertFalse(PrefabFile.isModel(saved));
        assertNull(PrefabFile.modelSource(saved));
        assertFalse(PrefabFile.isModel(null));
    }

    @Test
    void aModelPrefabOnDiskIsOne() throws Exception {
        PrefabFile model = file("model_fox");
        NbtIo.write(PrefabFile.modelTag(new ESObject("fox"), "fox.glb"), model.file().toPath());
        PrefabFile variant = file("fox");
        assertTrue(variant.write(new ESObject("fox")));

        assertTrue(model.isModel());
        assertFalse(variant.isModel());
        assertFalse(file("absent").isModel());
    }

    // ---- the loader's end, which is what the importer actually calls ----

    @Test
    void theLoaderNeverBuildsOverAPersonsFile() throws Exception {
        AssetsDir.pointAt(dir);
        ResourceLocation id = PrefabLoader.defaultId("character");
        assertTrue(PrefabLoader.write(id, new ESObject("mine")));
        File file = PrefabLoader.fileFor(id);
        age(file, 1);
        byte[] before = Files.readAllBytes(file.toPath());

        AtomicInteger built = new AtomicInteger();
        boolean written = PrefabLoader.writeGenerated(id, () -> {
            built.incrementAndGet();
            return new ESObject("from the model");
        });

        assertFalse(written);
        assertEquals(0, built.get(), "an import that is not going to be written is not built either");
        assertArrayEquals(before, Files.readAllBytes(file.toPath()), "the person's file is untouched");
    }

    @Test
    void theLoaderWritesAMissingDefaultAndMarksIt() {
        AssetsDir.pointAt(dir);
        ResourceLocation id = PrefabLoader.defaultId("fox");
        assertTrue(PrefabLoader.writeGenerated(id, () -> new ESObject("fox")));
        PrefabFile written = new PrefabFile(PrefabLoader.fileFor(id));
        assertTrue(written.isGenerated());
        assertEquals("fox", written.readTree().name());
    }

    @Test
    void theLoaderRegeneratesItsOwnOldOutput() throws Exception {
        AssetsDir.pointAt(dir);
        ResourceLocation id = PrefabLoader.defaultId("fox");
        assertTrue(PrefabLoader.writeGenerated(id, () -> new ESObject("old fox")));
        age(PrefabLoader.fileFor(id), PrefabFile.VERSION - 1);

        assertTrue(PrefabLoader.writeGenerated(id, () -> new ESObject("new fox")));
        PrefabFile rewritten = new PrefabFile(PrefabLoader.fileFor(id));
        assertEquals("new fox", rewritten.readTree().name());
        assertEquals(PrefabFile.VERSION, rewritten.version());
        assertTrue(rewritten.isGenerated(), "still the import's, so the next bump may rewrite it too");
    }

    @Test
    void aSourceWithNothingToBuildWritesNothing() {
        AssetsDir.pointAt(dir);
        ResourceLocation id = PrefabLoader.defaultId("empty");
        assertFalse(PrefabLoader.writeGenerated(id, () -> null));
        assertFalse(PrefabLoader.fileFor(id).exists());
    }
}
