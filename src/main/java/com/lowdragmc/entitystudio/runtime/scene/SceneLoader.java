package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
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
     * namespace — {@code ..:x} is a valid id — and one a client names must not reach past the assets.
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
        return new File(PrefabLoader.assetsRoot(), namespace + "/" + FOLDER);
    }

    /** The id a file under a scene folder would have, or null when it is not one — a name nothing could load. */
    @Nullable
    public static ResourceLocation idFor(File file) {
        String root = PrefabLoader.assetsRoot().getAbsolutePath().replace('\\', '/');
        String path = file.getAbsolutePath().replace('\\', '/');
        if (!path.startsWith(root + "/") || !path.endsWith(SceneFile.EXTENSION)) {
            return null;
        }
        String relative = path.substring(root.length() + 1, path.length() - SceneFile.EXTENSION.length());
        int folder = relative.indexOf('/' + FOLDER + '/');
        if (folder < 0) {
            return null;
        }
        String namespace = relative.substring(0, folder);
        String id = relative.substring(folder + FOLDER.length() + 2);
        return ResourceLocation.isValidNamespace(namespace) && ResourceLocation.isValidPath(id)
                ? ResourceLocation.fromNamespaceAndPath(namespace, id)
                : null;
    }

    /** What a name has to look like, for the one place a human sees the refusal. */
    public static final String NAMING_RULE = PrefabLoader.NAMING_RULE.replace("a prefab name", "a scene name");

    /**
     * Every scene installed on this side, sorted: for a command's suggestions and the editor's import. Scans rather than
     * indexes, since an index could be stale; called when a human is choosing, never per tick.
     */
    public static List<ResourceLocation> list() {
        List<ResourceLocation> found = new ArrayList<>();
        File[] namespaces = PrefabLoader.assetsRoot().listFiles(File::isDirectory);
        if (namespaces != null) {
            for (File namespace : namespaces) {
                if (ResourceLocation.isValidNamespace(namespace.getName())) {
                    collect(new File(namespace, FOLDER), namespace.getName(), "", found);
                }
            }
        }
        found.sort(null);
        return found;
    }

    private static void collect(File dir, String namespace, String prefix, List<ResourceLocation> out) {
        File[] entries = dir.listFiles();
        if (entries == null) {
            return;
        }
        for (File entry : entries) {
            String name = entry.getName();
            if (entry.isDirectory()) {
                collect(entry, namespace, prefix + name + "/", out);
            } else if (name.endsWith(SceneFile.EXTENSION)) {
                String path = prefix + name.substring(0, name.length() - SceneFile.EXTENSION.length());
                if (ResourceLocation.isValidPath(path)) {
                    out.add(ResourceLocation.fromNamespaceAndPath(namespace, path));
                }
            }
        }
    }
}
