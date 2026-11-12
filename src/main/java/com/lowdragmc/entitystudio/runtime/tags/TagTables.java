package com.lowdragmc.entitystudio.runtime.tags;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.TagTableCodec;
import com.lowdragmc.lowdraglib2.LDLib2;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Reads every tag table in the asset library</b> and declares what they hold — what Unreal's
 * tags manager does with {@code Config/DefaultGameplayTags.ini} and every {@code Config/Tags/*.ini}
 * it finds ({@code GameplayTagsManager.cpp:682-683}).
 *
 * <p>Both sides, at startup, and again on the server before a level starts: the library on disk
 * is what both an integrated client and a dedicated server read (the same directory
 * {@code AssetFile} reads scripts and montages from), so neither depends on the other for its
 * vocabulary — a client that joins is then handed the server's table so the wire agrees
 * ({@link GameplayTagNetwork}).
 *
 * <p>A table is any file named {@code *.es_tags.nbt} under a namespace of the library. The walk
 * skips the derived {@code cache} and the {@code sources} folders, which hold no assets of ours
 * and are by far the largest.
 */
public final class TagTables {

    /** The file suffix a table is saved under; the resource name is {@link TagTableCodec#TYPE}. */
    public static final String SUFFIX = "." + TagTableCodec.TYPE + ".nbt";

    /**
     * The import cache and the model files, under the library root — generated and binary, never a table. Those
     * two folders and no other: a folder of an author's own that happens to be called {@code cache} is read.
     */
    private static final Set<String> SKIPPED = Set.of("entitystudio/cache", "entitystudio/sources");

    private TagTables() {}

    /** Reads and declares every table under the library root; returns how many were read. */
    public static int load() {
        File root;
        try {
            root = LDLib2.getAssetsDir();
        } catch (RuntimeException e) {
            // no game directory — a unit test, or a launcher that has not decided one
            return 0;
        }
        return load(root);
    }

    /** {@link #load()} against an explicit root, for tests. */
    public static int load(File root) {
        if (root == null || !root.isDirectory()) {
            return 0;
        }
        List<File> files = new ArrayList<>();
        File[] namespaces = root.listFiles(File::isDirectory);
        if (namespaces == null) {
            return 0;
        }
        for (File namespace : namespaces) {
            collect(root, namespace, files);
        }
        int read = 0;
        for (File file : files) {
            GameplayTagTable table = read(file);
            if (table != null) {
                // the source is what the picker shows beside a tag: the path under the library,
                // which needs no game directory to compute
                table.applyTo(root.toPath().relativize(file.toPath()).toString().replace('\\', '/'));
                read++;
            }
        }
        return read;
    }

    private static void collect(File root, File dir, List<File> into) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                if (!SKIPPED.contains(
                        root.toPath().relativize(child.toPath()).toString().replace('\\', '/'))) {
                    collect(root, child, into);
                }
            } else if (child.getName().endsWith(SUFFIX)) {
                into.add(child);
            }
        }
    }

    /** The table in a file, or null when it is not one. */
    @Nullable
    public static GameplayTagTable read(File file) {
        CompoundTag data = AssetFile.read(file, TagTableCodec.TYPE);
        return data == null ? null : TagTableCodec.read(data);
    }

    /** Writes a table in the library's envelope, so the editor's resource panel lists it. */
    public static boolean write(File file, GameplayTagTable table) {
        return AssetFile.write(file, TagTableCodec.TYPE, TagTableCodec.write(table));
    }

    /**
     * Declares a table that was just saved or edited in the editor, so a tag typed into a table
     * is pickable the moment it is written, without a restart.
     */
    public static void declare(File file, GameplayTagTable table) {
        String ref;
        try {
            ref = AssetFile.refFor(file);
        } catch (RuntimeException noGameDirectory) {
            ref = null;
        }
        table.applyTo(ref == null ? file.getName() : ref);
        EntityStudio.LOGGER.debug("[es] declared {} from {}", table, file.getName());
    }
}
