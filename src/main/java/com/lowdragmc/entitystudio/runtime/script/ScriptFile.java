package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.io.File;

/**
 * <b>A script asset as a file, for the side that has no resource library.</b>
 *
 * <p>The editor stores a script through LDLib2's file provider, which writes one {@code .nbt} per
 * asset under {@code ldlib2/assets/…} as {@code {data: <graph>, type: "es_script"}}
 * ({@code FileResourceProvider.serializeNBT}) and names it by a {@code file(./ldlib2/assets/…)}
 * reference. A client resolves that reference through the library; a server has no library and,
 * until scripts ran on both sides, answered null and was right to. A {@code ScriptComponent}
 * has {@code Begin Play} and {@code Tick} on the server (doc 24 §5.3), so the server now reads the
 * same file the reference names — and nothing else: a reference in any other form is not a
 * script the server can find, and answers null as before.
 *
 * <p>⚠️ <b>The layout is LDLib2's, copied rather than shared</b>, because the provider that writes
 * it is editor GUI code the server cannot load. {@link AssetFile} is that copy, for every kind of
 * asset a server reads; this class is only {@link AssetFile} with the type pinned to a script, so
 * that a caller cannot pass the wrong one. The three facts it depends on — the {@code file(…)}
 * prefix, the {@code data} key and the {@code type} check — are the whole contract, and
 * {@code ScriptFileTest} writes a file through this class and reads it back through the same three
 * facts so that a change on either side is a red test rather than a server that quietly finds no
 * scripts.
 */
public final class ScriptFile {

    /** LDLib2's resource type name for a script — {@code ScriptResource.getName()}. */
    public static final String TYPE = "es_script";
    /** The suffix the provider gives a script file. */
    public static final String EXTENSION = "." + TYPE + ".nbt";

    private ScriptFile() {
    }

    /**
     * The file a reference names, or null for a reference in any other form — an asset the server
     * cannot see, which is every kind of asset except the ones written as files.
     */
    @Nullable
    public static File fileFor(@Nullable String ref) {
        return AssetFile.fileFor(ref);
    }

    /** The reference that names a file under the assets directory — the inverse of {@link #fileFor}. */
    @Nullable
    public static String refFor(File file) {
        return AssetFile.refFor(file);
    }

    /** The graph a script file holds, or null when the file is not a script or cannot be read. */
    @Nullable
    public static CompoundTag read(File file) {
        return AssetFile.read(file, TYPE);
    }

    /** Writes a graph in the layout the editor's library reads. What a server-side fixture uses. */
    public static boolean write(File file, CompoundTag graph) {
        return AssetFile.write(file, TYPE, graph);
    }
}
