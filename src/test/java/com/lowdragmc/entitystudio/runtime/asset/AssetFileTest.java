package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.testsupport.AssetsDir;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link AssetFile}: the reference-to-file rule a server resolves montages, clips and scripts by,
 * and the timestamp cache that stands between it and the disk.
 *
 * <p>Every path through it goes to {@code LDLib2.getAssetsDir()}, which throws outside a launched game;
 * {@link AssetsDir} points it somewhere it can answer.
 */
class AssetFileTest {

    private static final String TYPE = "es_montage";

    private static CompoundTag data(String value) {
        CompoundTag tag = new CompoundTag();
        tag.putString("value", value);
        return tag;
    }

    private static String ref(String relative) {
        return "file(./ldlib2/assets/" + relative + ")";
    }

    @Test
    void aReferenceNamesAFileUnderTheAssetsFolderAndNothingOutsideIt(@TempDir Path assets) {
        AssetsDir.pointAt(assets);
        try {
            File named = AssetFile.fileFor(ref("es/Attack.es_montage.nbt"));
            assertNotNull(named);
            assertEquals(
                    assets.resolve("es")
                            .resolve("Attack.es_montage.nbt")
                            .toFile()
                            .getAbsolutePath(),
                    named.getAbsolutePath());
            assertEquals(ref("es/Attack.es_montage.nbt"), AssetFile.refFor(named), "refFor is its inverse");

            assertNull(AssetFile.fileFor(null));
            assertNull(AssetFile.fileFor(""));
            assertNull(AssetFile.fileFor("es:attack"), "a resource location is not a file");
            assertNull(AssetFile.fileFor("file(./elsewhere/Attack.nbt)"));
            assertNull(AssetFile.fileFor(ref("../secrets.nbt")), "no climbing out");
            assertNull(AssetFile.fileFor(ref("")));
            assertNull(
                    AssetFile.refFor(assets.getParent().resolve("outside.nbt").toFile()));
        } finally {
            AssetsDir.restore();
        }
    }

    /** The {@code type} check is what stops a clip file from loading as a montage. */
    @Test
    void anAssetOfAnotherTypeIsNotThisOne(@TempDir Path dir) throws Exception {
        File file = dir.resolve("Attack.nbt").toFile();
        assertTrue(AssetFile.write(file, TYPE, data("mine")));
        assertEquals(data("mine"), AssetFile.read(file, TYPE));
        assertNull(AssetFile.read(file, "es_clip"), "written as a montage, asked for as a clip");

        assertNull(AssetFile.read(dir.resolve("nope.nbt").toFile(), TYPE), "and a missing file is nothing");
        File broken = dir.resolve("broken.nbt").toFile();
        Files.writeString(broken.toPath(), "this is not nbt");
        assertNull(AssetFile.read(broken, TYPE), "as is one that does not decode");
    }

    /**
     * {@link AssetFile.Cache} decodes once and hands the same object back until the file's timestamp moves: an edit
     * saved while an integrated server runs is picked up, and a crowd of a thousand entities reads one file once.
     */
    @Test
    void theCacheDecodesOnceAndAgainOnlyWhenTheFileChanges(@TempDir Path assets) {
        AssetsDir.pointAt(assets);
        try {
            String ref = ref("Attack.es_montage.nbt");
            File file = AssetFile.fileFor(ref);
            assertNotNull(file);
            AssetFile.write(file, TYPE, data("first"));

            int[] decodes = {0};
            AssetFile.Cache<String> cache = new AssetFile.Cache<>(TYPE, tag -> {
                decodes[0]++;
                return tag.getString("value");
            });

            String first = cache.get(ref);
            assertEquals("first", first);
            assertSame(first, cache.get(ref), "unchanged: the same object, not decoded again");
            assertEquals(1, decodes[0]);

            AssetFile.write(file, TYPE, data("second"));
            assertTrue(
                    file.setLastModified(file.lastModified() + 2000L),
                    "the timestamp has to move, or this is not the case the test names");
            assertEquals("second", cache.get(ref));
            assertEquals(2, decodes[0], "the file changed under it: read and decoded again");

            cache.clear();
            cache.get(ref);
            assertEquals(3, decodes[0], "and clear forgets it outright");

            assertNull(cache.get(ref("Missing.es_montage.nbt")), "a reference naming no file is nothing");
            assertNull(cache.get("es:attack"), "and so is one that names no file at all");
            assertEquals(3, decodes[0], "neither of which reached the decoder");
        } finally {
            AssetsDir.restore();
        }
    }

    /** A file put back to an older version — an older timestamp — is read again, not mistaken for the newer one. */
    @Test
    void aFileRolledBackIsReadAgain(@TempDir Path assets) {
        AssetsDir.pointAt(assets);
        try {
            String ref = ref("Attack.es_montage.nbt");
            File file = AssetFile.fileFor(ref);
            assertNotNull(file);
            AssetFile.write(file, TYPE, data("newer"));
            AssetFile.Cache<String> cache = new AssetFile.Cache<>(TYPE, tag -> tag.getString("value"));
            assertEquals("newer", cache.get(ref));

            long newer = file.lastModified();
            AssetFile.write(file, TYPE, data("older"));
            assertTrue(file.setLastModified(newer - 60_000L));
            assertEquals("older", cache.get(ref));
        } finally {
            AssetsDir.restore();
        }
    }

    /** Readers racing for one file are handed one object. */
    @Test
    void readersAtOnceGetOneValue(@TempDir Path assets) throws Exception {
        AssetsDir.pointAt(assets);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            String ref = ref("Attack.es_montage.nbt");
            File file = AssetFile.fileFor(ref);
            assertNotNull(file);
            AssetFile.write(file, TYPE, data("one"));
            AssetFile.Cache<String> cache = new AssetFile.Cache<>(TYPE, tag -> new String(tag.getString("value")));
            CountDownLatch start = new CountDownLatch(1);
            List<Future<String>> read = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                read.add(pool.submit(() -> {
                    start.await();
                    return cache.get(ref);
                }));
            }
            start.countDown();
            String first = read.getFirst().get(10, TimeUnit.SECONDS);
            for (Future<String> each : read) {
                assertSame(first, each.get(10, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
            AssetsDir.restore();
        }
    }

    /**
     * A file cut short — read while the editor was still writing it — is unreadable, not a crash: vanilla reports a tag
     * cut short as an unchecked crash report, which went through the reader into the server's tick. Read once, not
     * again every tick, and read again once it is whole.
     */
    @Test
    void aFileCutShortIsUnreadableUntilItIsWhole(@TempDir Path assets) throws Exception {
        AssetsDir.pointAt(assets);
        try {
            String ref = ref("Attack.es_montage.nbt");
            File file = AssetFile.fileFor(ref);
            assertNotNull(file);
            CompoundTag big = data("whole");
            big.putIntArray("samples", new int[4096]);
            AssetFile.write(file, TYPE, big);
            byte[] whole = Files.readAllBytes(file.toPath());
            Files.write(file.toPath(), java.util.Arrays.copyOf(whole, whole.length / 2));

            assertNull(AssetFile.read(file, TYPE), "half a file is no asset");
            int[] decodes = {0};
            AssetFile.Cache<String> cache = new AssetFile.Cache<>(TYPE, tag -> {
                decodes[0]++;
                return tag.getString("value");
            });
            assertNull(cache.get(ref));
            assertNull(cache.get(ref), "and asked again, still nothing");

            Files.write(file.toPath(), whole);
            assertTrue(file.setLastModified(file.lastModified() + 2000L));
            assertEquals("whole", cache.get(ref), "written out in full: read again");
            assertEquals(1, decodes[0]);
        } finally {
            AssetsDir.restore();
        }
    }

    /** A file that is there but is of the wrong type is not cached, so fixing it is picked up. */
    @Test
    void anUndecodableFileIsNotRememberedAsNothing(@TempDir Path assets) {
        AssetsDir.pointAt(assets);
        try {
            String ref = ref("Attack.es_montage.nbt");
            File file = AssetFile.fileFor(ref);
            assertNotNull(file);
            AssetFile.write(file, "es_clip", data("wrong kind"));

            AssetFile.Cache<String> cache = new AssetFile.Cache<>(TYPE, tag -> tag.getString("value"));
            assertNull(cache.get(ref));

            AssetFile.write(file, TYPE, data("right kind"));
            assertEquals(
                    "right kind",
                    cache.get(ref),
                    "⚠️ if a failed read were remembered, an asset saved under the wrong type once "
                            + "would stay missing until the process restarted, however many times "
                            + "the author fixed it");
        } finally {
            AssetsDir.restore();
        }
    }
}
