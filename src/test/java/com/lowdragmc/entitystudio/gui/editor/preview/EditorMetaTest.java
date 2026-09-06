package com.lowdragmc.entitystudio.gui.editor.preview;

import com.lowdragmc.entitystudio.testsupport.AssetsDir;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The library sidecar that remembers a preview choice for an asset that cannot be written — a
 * clip in an import's {@code cache/} folder. What it promises: set once, found again after the
 * cache in memory is dropped, and gone when cleared.
 *
 * <p>Keyed by the string an {@code IResourcePath} answers for {@code getPathWithType()} — the path
 * type itself cannot be built outside a launched game (its codec touches the registries), so the
 * string overloads are what a plain JVM can exercise, and the path overloads are one call on top.
 */
class EditorMetaTest {

    private static String cachedClip(Path assets, String name) {
        return "file(" + new File(assets.toFile(), "entitystudio/cache/1234/clip/" + name + ".es_clip.nbt").getPath() + ")";
    }

    @Test
    void aRecordedPreviewIsFoundAgainAfterTheInMemoryCopyIsDropped(@TempDir Path assets) {
        AssetsDir.pointAt(assets);
        EditorMeta.reload();
        try {
            String walk = cachedClip(assets, "walk");
            String run = cachedClip(assets, "run");
            assertFalse(EditorMeta.has(walk));
            assertEquals(PreviewSubject.NONE, EditorMeta.previewSubject(walk));

            EditorMeta.setPreview(walk, PreviewSubject.prefab("entitystudio:hfman"), "file(./ldlib2/assets/rig.es_skeleton)");
            EditorMeta.setPreview(run, PreviewSubject.source("file(./ldlib2/assets/hf_man.es_source)"), "");

            EditorMeta.reload();   // the next read has to come from the file

            assertTrue(EditorMeta.has(walk));
            assertEquals(PreviewSubject.prefab("entitystudio:hfman"), EditorMeta.previewSubject(walk));
            assertEquals("file(./ldlib2/assets/rig.es_skeleton)", EditorMeta.previewSkeleton(walk));
            assertEquals(PreviewSubject.source("file(./ldlib2/assets/hf_man.es_source)"), EditorMeta.previewSubject(run));
            assertEquals("", EditorMeta.previewSkeleton(run), "one asset's skeleton does not leak onto another");
            assertTrue(new File(assets.toFile(), EditorMeta.FILE).isFile(), "it lives beside the library, not in the cache");
        } finally {
            EditorMeta.reload();
            AssetsDir.restore();
        }
    }

    /** Clearing both halves forgets the asset — the sidecar does not grow a tombstone per clip ever opened. */
    @Test
    void clearingThePreviewForgetsTheAsset(@TempDir Path assets) {
        AssetsDir.pointAt(assets);
        EditorMeta.reload();
        try {
            String walk = cachedClip(assets, "walk");
            EditorMeta.setPreview(walk, PreviewSubject.prefab("entitystudio:hfman"), "");
            assertTrue(EditorMeta.has(walk));

            // a skeleton alone is still a choice worth keeping
            EditorMeta.setPreview(walk, PreviewSubject.NONE, "file(./ldlib2/assets/rig.es_skeleton)");
            EditorMeta.reload();
            assertTrue(EditorMeta.has(walk));
            assertEquals(PreviewSubject.NONE, EditorMeta.previewSubject(walk));
            assertEquals("file(./ldlib2/assets/rig.es_skeleton)", EditorMeta.previewSkeleton(walk));

            EditorMeta.setPreview(walk, PreviewSubject.NONE, "");
            EditorMeta.reload();
            assertFalse(EditorMeta.has(walk));
            assertEquals("", EditorMeta.previewSkeleton(walk));
        } finally {
            EditorMeta.reload();
            AssetsDir.restore();
        }
    }

    /** No path, no record — and no exception either, because a freshly created asset has none yet. */
    @Test
    void aNullPathIsNothingRatherThanAnError(@TempDir Path assets) {
        AssetsDir.pointAt(assets);
        EditorMeta.reload();
        try {
            EditorMeta.setPreview((String) null, PreviewSubject.prefab("entitystudio:hfman"), "");
            EditorMeta.setPreview("", PreviewSubject.prefab("entitystudio:hfman"), "");
            assertFalse(EditorMeta.has((String) null));
            assertFalse(EditorMeta.has(""));
            assertEquals(PreviewSubject.NONE, EditorMeta.previewSubject((String) null));
            assertFalse(new File(assets.toFile(), EditorMeta.FILE).exists(), "nothing was written for nothing");
        } finally {
            EditorMeta.reload();
            AssetsDir.restore();
        }
    }
}
