package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.LDLib2;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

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
 * it is editor GUI code the server cannot load. The three facts this depends on — the
 * {@code file(…)} prefix, the {@code data} key and the {@code type} check — are the whole contract,
 * and {@code ScriptFileTest} writes a file through this class and reads it back through the same
 * three facts so that a change on either side is a red test rather than a server that quietly
 * finds no scripts.
 */
public final class ScriptFile {

    /** What a file reference starts with, relative to the game directory. */
    private static final String FILE_PREFIX = "file(./ldlib2/assets/";
    private static final String FILE_SUFFIX = ")";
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
        if (ref == null || !ref.startsWith(FILE_PREFIX) || !ref.endsWith(FILE_SUFFIX)) {
            return null;
        }
        String relative = ref.substring(FILE_PREFIX.length(), ref.length() - FILE_SUFFIX.length());
        if (relative.isEmpty() || relative.contains("..")) {
            return null;
        }
        return new File(LDLib2.getAssetsDir(), relative);
    }

    /** The reference that names a file under the assets directory — the inverse of {@link #fileFor}. */
    @Nullable
    public static String refFor(File file) {
        String root = LDLib2.getAssetsDir().getAbsolutePath().replace('\\', '/');
        String path = file.getAbsolutePath().replace('\\', '/');
        if (!path.startsWith(root + "/")) {
            return null;
        }
        return FILE_PREFIX + path.substring(root.length() + 1) + FILE_SUFFIX;
    }

    /** The graph a script file holds, or null when the file is not a script or cannot be read. */
    @Nullable
    public static CompoundTag read(File file) {
        try {
            CompoundTag nbt = NbtIo.read(file.toPath());
            if (nbt == null || !TYPE.equals(nbt.getString("type"))) {
                return null;
            }
            return nbt.getCompound("data");
        } catch (IOException e) {
            EntityStudio.LOGGER.warn("[es] could not read the script {}", file, e);
            return null;
        }
    }

    /** Writes a graph in the layout the editor's library reads. What a server-side fixture uses. */
    public static boolean write(File file, CompoundTag graph) {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            EntityStudio.LOGGER.error("[es] could not create {}", parent);
            return false;
        }
        CompoundTag nbt = new CompoundTag();
        nbt.put("data", graph);
        nbt.putString("type", TYPE);
        try {
            NbtIo.write(nbt, file.toPath());
            return true;
        } catch (IOException e) {
            EntityStudio.LOGGER.error("[es] could not write the script {}", file, e);
            return false;
        }
    }

    /**
     * Parsed scripts by reference, re-read when the file's timestamp moves.
     *
     * <p>The same shape as {@code PrefabLoader.Cache}, and for the same reason the resolver contract
     * states: the tag handed back keeps its identity until the file changes, which is how a
     * component notices an edit without diffing anything.
     */
    public static final class Cache {

        private record Entry(long modified, CompoundTag graph) {
        }

        private final Map<String, Entry> parsed = new HashMap<>();

        @Nullable
        public synchronized CompoundTag graph(String ref) {
            File file = fileFor(ref);
            if (file == null || !file.isFile()) {
                return null;
            }
            long modified = file.lastModified();
            Entry known = parsed.get(ref);
            if (known != null && known.modified() == modified) {
                return known.graph();
            }
            CompoundTag graph = read(file);
            if (graph != null) {
                parsed.put(ref, new Entry(modified, graph));
            }
            return graph;
        }

        public synchronized void clear() {
            parsed.clear();
        }
    }
}
