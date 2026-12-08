package com.lowdragmc.entitystudio.runtime.tags;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.AssetFolders;
import com.lowdragmc.entitystudio.runtime.asset.TagTableCodec;
import java.io.File;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * Reads every tag table in the asset library and declares what they hold — what Unreal's tags manager does with
 * {@code Config/DefaultGameplayTags.ini} and every {@code Config/Tags/*.ini} it finds
 * ({@code ConstructGameplayTagTree}).
 *
 * <p>Both sides, at startup, and again on the server before a level starts: the library on disk is what both an
 * integrated client and a dedicated server read (the same directory {@code AssetFile} reads scripts and montages from),
 * so neither depends on the other for its vocabulary — a client that joins is then handed the server's table so the
 * wire agrees ({@link GameplayTagNetwork}).
 *
 * <p>A table is any file named {@code *.es_tags.nbt} under a namespace of the library. The walk skips the derived
 * {@code cache} and the {@code sources} folders, which hold no assets of ours and are by far the largest.
 */
public final class TagTables {

    /** The file suffix a table is saved under; the resource name is {@link TagTableCodec#TYPE}. */
    public static final String SUFFIX = "." + TagTableCodec.TYPE + ".nbt";

    private TagTables() {}

    /** Reads and declares every table in the library, mods' included ({@link AssetFolders}); returns how many. */
    public static int load() {
        Map<String, File> namespaces;
        try {
            namespaces = AssetFolders.all();
        } catch (RuntimeException e) {
            // no game directory — a unit test, or a launcher that has not decided one
            return 0;
        }
        return load(namespaces);
    }

    /** {@link #load()} against an explicit root laid out as the assets directory is, for tests. */
    public static int load(@Nullable File root) {
        return load(AssetFolders.under(root));
    }

    private static int load(Map<String, File> namespaces) {
        int read = 0;
        for (Map.Entry<String, File> file :
                AssetFolders.collect(namespaces, SUFFIX).entrySet()) {
            GameplayTagTable table = read(file.getValue());
            if (table != null) {
                // the source is what the picker shows beside a tag: the path under the library, which needs no game
                // directory to compute
                table.applyTo(file.getKey());
                read++;
            }
        }
        return read;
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
     * Declares a table that was just saved or edited in the editor, so a tag typed into a table is pickable the moment
     * it is written, without a restart.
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
