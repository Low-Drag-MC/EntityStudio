package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Which folders hold an import's data, never an author's asset tables: {@code es}'s own, and each mod's {@code es/}. */
class AssetFoldersTest {

    @Test
    void importDataIsTheImportFoldersOnly() {
        assertTrue(AssetFolders.isImportData("es/cache"));
        assertTrue(AssetFolders.isImportData("es/sources"));
        assertTrue(AssetFolders.isImportData("foo/es/cache"));
        assertTrue(AssetFolders.isImportData("foo/es/sources"));

        assertFalse(AssetFolders.isImportData("foo/cache"), "an author's own folder called cache");
        assertFalse(AssetFolders.isImportData("es/es/cache"));
        assertFalse(AssetFolders.isImportData("es/cache/uuid"));
        assertFalse(AssetFolders.isImportData("es"));
    }
}
