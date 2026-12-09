package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.runtime.asset.AssetFolders;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import com.lowdragmc.lowdraglib2.utils.FileUtility;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Where scenes live, by id, as {@link PrefabLoader} keeps prefabs:
 *
 * <pre>{@code
 * es:arenas/wither  ->  <assets>/es/scenes/arenas/wither.esscene
 * }</pre>
 */
public final class SceneLoader {

    public static final String FOLDER = "scenes";

    public static final String DEFAULT_NAMESPACE = PrefabLoader.DEFAULT_NAMESPACE;

    private SceneLoader() {}

    /**
     * {@code id} when its file is inside its namespace's scene folder: an id's path may hold {@code ..}, and so may its
     * namespace ({@code ..:x} is a valid id), and one a client names must not reach past the assets.
     *
     * @throws IllegalArgumentException otherwise
     */
    public static ResourceLocation checkId(ResourceLocation id) {
        if (!isFolderName(id.getNamespace())) {
            throw new IllegalArgumentException("not a scene id: " + id);
        }
        for (String segment : id.getPath().split("/", -1)) {
            if (!isFolderName(segment)) {
                throw new IllegalArgumentException("not a scene id: " + id);
            }
        }
        return id;
    }

    private static boolean isFolderName(String segment) {
        return !segment.isEmpty() && !segment.equals(".") && !segment.equals("..");
    }

    public static File fileFor(ResourceLocation id) {
        return new File(folderFor(id.getNamespace()), id.getPath() + SceneFile.EXTENSION);
    }

    public static File folderFor(String namespace) {
        return new File(AssetFolders.of(namespace), FOLDER);
    }

    /** The id a file under a scene folder would have, or null when it is not one — a name nothing could load. */
    @Nullable
    public static ResourceLocation idFor(File file) {
        return AssetFolders.idFor(file, FOLDER, SceneFile.EXTENSION);
    }

    /** Whether nothing may write the scene an id names: it is only in the packs, what a mod or a resource pack ships. */
    public static boolean isReadOnly(ResourceLocation id) {
        return AssetFolders.isShipped(fileFor(id));
    }

    /** What a name has to look like, for the one place a human sees the refusal. */
    public static final String NAMING_RULE = PrefabLoader.NAMING_RULE.replace("a prefab name", "a scene name");

    /**
     * Every scene installed on this side, sorted, for a command's suggestions and the editor's import. Scanned, not
     * indexed, since an index could be stale; called when a human is choosing, never per tick.
     */
    public static List<ResourceLocation> list() {
        List<ResourceLocation> found = new ArrayList<>();
        AssetFolders.all().forEach((namespace, folder) -> {
            if (ResourceLocation.isValidNamespace(namespace)) {
                collect(new File(folder, FOLDER), namespace, "", found);
            }
        });
        found.sort(null);
        return found;
    }

    private static void collect(File dir, String namespace, String prefix, List<ResourceLocation> out) {
        for (FileUtility.DirEntry listed : AssetFiles.list(dir)) {
            File entry = listed.file();
            String name = entry.getName();
            if (listed.directory()) {
                collect(entry, namespace, prefix + name + "/", out);
            } else if (listed.regularFile() && name.endsWith(SceneFile.EXTENSION)) {
                String path = prefix + name.substring(0, name.length() - SceneFile.EXTENSION.length());
                if (ResourceLocation.isValidPath(path)) {
                    out.add(ResourceLocation.fromNamespaceAndPath(namespace, path));
                }
            }
        }
    }
}
